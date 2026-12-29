package ru.rezvorck.valence.ui.security;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.AccountDataApi;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.IgnoredUsers;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.matrix.model.PowerLevels;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Menus;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public class MembersActivity extends BaseActivity {
	private static final String TAG = "Members";
	private static final String ROOM = "room";

	private AppContainer container;
	private LinearLayout list;
	private View progress;
	private android.widget.EditText search;
	private String roomId;
	private String selfUserId;
	private ImageLoader images;

	private JsonObject powerLevels;

	private volatile String creator;

	private long levelsTriedAt;


	private Loaded loaded;
	private int shown;
	private boolean bannedShown;
	private String query = "";
	private static final int PAGE = 60;

	private final java.util.concurrent.atomic.AtomicBoolean loading = new java.util.concurrent.atomic.AtomicBoolean();
	private volatile boolean again;

	private volatile long ignoredAskedAt;
	private volatile long membersFetchedAt;
	private final ru.rezvorck.valence.util.Live.Observer<Long> roomsWatcher = changed -> load();

	private record Member(String userId, String name, String avatar, boolean self, long level, boolean ignored) {}

	private record Loaded(List<Member> joined, List<Member> banned, boolean encrypted, String failure, java.util.Set<String> verified) {}

	public static Intent intent(Context context, String roomId) {
		return new Intent(context, MembersActivity.class).putExtra(ROOM, roomId);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		roomId = getIntent().getStringExtra(ROOM);
		if (roomId == null || container.sessions().get() == null) {
			finish();
			return;
		}
		selfUserId = container.sessions().get().userId();
		images = new ImageLoader(this, container.executors(), container.api());
		setContentView(R.layout.activity_members);
		list = findViewById(R.id.member_list);
		progress = findViewById(R.id.progress);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());

		findViewById(R.id.invite).setOnClickListener(view -> startActivityForResult(ru.rezvorck.valence.ui.room.NewChatActivity.pickIntent(this), 1));

		search = findViewById(R.id.member_search);
		search.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {}

			@Override
			public void afterTextChanged(android.text.Editable s) {
				String next = s.toString().trim();
				if (!next.equals(query)) {
					query = next;
					renderRows(true);
				}
			}
		});
		findViewById(R.id.button_search).setOnClickListener(view -> {
			boolean open = search.getVisibility() != View.VISIBLE;
			search.setVisibility(open ? View.VISIBLE : View.GONE);
			if (open) {
				search.requestFocus();
				((android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(search, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
			} else if (!query.isEmpty()) {
				search.setText("");
			}
		});
		View scroll = findViewById(R.id.member_scroll);
		scroll.getViewTreeObserver().addOnScrollChangedListener(() -> {
			if (loaded == null || shown >= filtered().size()) {
				return;
			}
			android.widget.ScrollView scrollView = (android.widget.ScrollView) scroll;
			View child = scrollView.getChildAt(0);
			if (child != null && scrollView.getScrollY() >= child.getHeight() - scrollView.getHeight() - Screens.dp(this, 400)) {
				renderRows(false);
			}
		});

		container.db().watch("rooms").observe(roomsWatcher);
		load();
	}

	@Override
	protected void onDestroy() {
		if (container != null) {
			container.db().watch("rooms").removeObserver(roomsWatcher);
		}
		super.onDestroy();
	}

	private void load() {
		if (!loading.compareAndSet(false, true)) {
			again = true;
			return;
		}
		AppContainer dependencies = container;
		String room = roomId;
		String self = selfUserId;
		if (list.getChildCount() == 0) {
			progress.setVisibility(View.VISIBLE);
		}
		dependencies.executors().io.execute(() -> {
			List<Member> joined = new ArrayList<>();
			List<Member> banned = new ArrayList<>();
			boolean encrypted = false;
			String failure = null;
			JsonObject levels = powerLevels;
			try {
				RoomApi api = new RoomApi(dependencies.api());
				if (levels == null && System.currentTimeMillis() - levelsTriedAt > 30_000) {
					levelsTriedAt = System.currentTimeMillis();
					levels = api.powerLevels(room);
					creator = api.creator(room);
				}
				Set<String> ignored = ignoredUsers(dependencies);
				RoomEntity row = dependencies.executors().db.submit(() -> dependencies.database().rooms().get(room)).get();
				encrypted = row != null && row.isEncrypted;
				List<RoomMemberEntity> members = dependencies.executors().db.submit(() -> dependencies.database().roomMembers().ofRoom(room)).get();
				members = completeMembers(dependencies, room, row, members);
				for (RoomMemberEntity member : members) {
					if (!Membership.JOIN.equals(member.membership) && !Membership.BAN.equals(member.membership)) {
						continue;
					}
					UserEntity user = dependencies.executors().db.submit(() -> dependencies.database().users().get(member.userId)).get();
					String name = RoomPreview.displayName(user == null ? member.displayName : user.displayName, member.userId);
					String avatar = user == null || user.avatarUrl == null ? member.avatarUrl : user.avatarUrl;
					Member entry = new Member(member.userId, name, avatar, member.userId.equals(self), PowerLevels.level(levels, creator, member.userId), ignored.contains(member.userId));
					if (Membership.BAN.equals(member.membership)) {
						banned.add(entry);
					} else {
						joined.add(entry);
					}
				}
				joined.sort(Comparator.comparing(Member::self).reversed().thenComparing(Member::name, String.CASE_INSENSITIVE_ORDER));
				banned.sort(Comparator.comparing(Member::name, String.CASE_INSENSITIVE_ORDER));
			} catch (RuntimeException | java.util.concurrent.ExecutionException | InterruptedException e) {
				Logger.w(TAG, "the members could not be read", e);
				failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			} catch (IOException e) {
				Logger.w(TAG, "the power levels could not be read", e);
			}
			powerLevels = levels;
			java.util.Set<String> verified = new java.util.HashSet<>();
			ru.rezvorck.valence.crypto.CryptoEngine crypto = dependencies.crypto();
			if (crypto != null) {
				for (Member member : joined) {
					if (crypto.userVerified(member.userId())) {
						verified.add(member.userId());
					}
				}
			}
			Loaded loaded = new Loaded(joined, banned, encrypted, failure, verified);
			dependencies.executors().postToMain(() -> {
				loading.set(false);
				if (isDestroyed()) {
					return;
				}
				render(loaded);
				if (again) {
					again = false;
					load();
				}
			});
		});
	}

	private void render(Loaded loaded) {
		progress.setVisibility(View.GONE);

		findViewById(R.id.invite).setVisibility(PowerLevels.canInvite(powerLevels, creator, selfUserId) ? View.VISIBLE : View.GONE);
		this.loaded = loaded;
		renderRows(true);
	}

	private List<Member> filtered() {
		if (query.isEmpty()) {
			return loaded.joined();
		}
		String needle = query.toLowerCase(java.util.Locale.ROOT);
		List<Member> out = new ArrayList<>();
		for (Member member : loaded.joined()) {
			if (member.name().toLowerCase(java.util.Locale.ROOT).contains(needle) || member.userId().toLowerCase(java.util.Locale.ROOT).contains(needle)) {
				out.add(member);
			}
		}
		return out;
	}

	private void renderRows(boolean reset) {
		Loaded current = loaded;
		if (current == null) {
			return;
		}
		if (reset) {
			list.removeAllViews();
			shown = 0;
			bannedShown = false;
		}
		List<Member> joined = filtered();
		if (joined.isEmpty()) {
			TextView note = new TextView(this);
			note.setText(!query.isEmpty() ? getString(R.string.members_search_none) : current.failure() != null ? current.failure() : getString(R.string.devices_none));
			note.setGravity(Gravity.CENTER);
			note.setPadding(0, Screens.dp(this, 24), 0, 0);
			list.addView(note);
		}
		int end = Math.min(joined.size(), shown + PAGE);
		for (; shown < end; shown++) {
			Member member = joined.get(shown);
			list.addView(memberRow(member, current.verified().contains(member.userId())));
		}
		if (shown >= joined.size() && !bannedShown) {
			bannedShown = true;
			if (!current.banned().isEmpty()) {
				TextView title = new TextView(this);
				title.setText(R.string.members_banned);
				title.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
				title.setTextColor(Screens.textColorSecondary(this));
				title.setPadding(0, Screens.dp(this, 20), 0, Screens.dp(this, 4));
				list.addView(title);
				for (Member member : current.banned()) {
					list.addView(bannedRow(member));
				}
			}
		}
	}

	private List<RoomMemberEntity> completeMembers(AppContainer dependencies, String room, RoomEntity row, List<RoomMemberEntity> stored)
			throws java.util.concurrent.ExecutionException, InterruptedException, IOException {
		if (row == null || row.joinedCount <= 0 || System.currentTimeMillis() - membersFetchedAt < 300_000) {
			return stored;
		}
		int joined = 0;
		for (RoomMemberEntity member : stored) {
			if (Membership.JOIN.equals(member.membership)) {
				joined++;
			}
		}
		if (joined >= row.joinedCount) {
			return stored;
		}
		membersFetchedAt = System.currentTimeMillis();
		JsonArray chunk = new RoomApi(dependencies.api()).members(room);
		int came = dependencies.executors().db.submit(() -> ru.rezvorck.valence.sync.SyncReducer.applyMembers(dependencies.database(), room, chunk)).get();
		Logger.i(TAG, "the members were read from the server: " + joined + " joined stored, " + row.joinedCount + " by the server's count, " + came + " event(s) came");
		return dependencies.executors().db.submit(() -> dependencies.database().roomMembers().ofRoom(room)).get();
	}

	private Set<String> ignoredUsers(AppContainer dependencies) throws java.util.concurrent.ExecutionException, InterruptedException, IOException {
		ru.rezvorck.valence.data.AccountDataEntity stored = dependencies.executors().db.submit(() -> dependencies.database().accountData().get(IgnoredUsers.TYPE)).get();
		if (stored != null) {
			try {
				return IgnoredUsers.of(ru.rezvorck.valence.json.Json.parse(stored.content).asObject());
			} catch (ru.rezvorck.valence.json.JsonParseException e) {
			}
		}
		long now = System.currentTimeMillis();
		if (now - ignoredAskedAt < 300_000) {
			return Set.of();
		}
		ignoredAskedAt = now;
		return IgnoredUsers.of(new AccountDataApi(dependencies.api(), selfUserId).get(IgnoredUsers.TYPE));
	}

	private View memberRow(Member member, boolean verified) {
		LinearLayout row = row(16);
		AvatarView avatar = new AvatarView(this, null);
		row.addView(avatar, new LinearLayout.LayoutParams(Screens.dp(this, 36), Screens.dp(this, 36)));
		LinearLayout texts = texts();
		TextView name = text(member.name(), android.R.attr.textColorPrimary, android.R.style.TextAppearance_Material_Medium);
		name.setCompoundDrawablePadding(verified ? Screens.dp(this, 4) : 0);
		name.setCompoundDrawablesWithIntrinsicBounds(verified ? R.drawable.ic_star : 0, 0, 0, 0);
		texts.addView(name);
		TextView detail = text(detail(member), android.R.attr.textColorSecondary, android.R.style.TextAppearance_Material_Small);
		texts.addView(detail);
		row.addView(texts);
		avatar.bind(images, member.avatar, member.name());
		Screens.foregroundRipple(row);
		boolean menu = !member.self();
		row.setOnClickListener(view -> UserProfileActivity.open(this, member.userId()));
		if (menu) {
			row.setLongClickable(true);
			row.setOnLongClickListener(view -> {
				memberMenu(row, member);
				return true;
			});
		}
		return row;
	}

	private View bannedRow(Member member) {
		LinearLayout row = row(16);
		AvatarView avatar = new AvatarView(this, null);
		row.addView(avatar, new LinearLayout.LayoutParams(Screens.dp(this, 36), Screens.dp(this, 36)));
		LinearLayout texts = texts();
		texts.addView(text(member.name(), android.R.attr.textColorPrimary, android.R.style.TextAppearance_Material_Medium));
		texts.addView(text(member.userId(), android.R.attr.textColorSecondary, android.R.style.TextAppearance_Material_Small));
		row.addView(texts);
		avatar.bind(images, member.avatar, member.name());
		if (canUnban()) {
			TextView pill = new TextView(this);
			pill.setText(R.string.member_unban);
			pill.setBackgroundResource(R.drawable.bg_pill);
			pill.setTextColor(Screens.accentColor(this));
			int padding = Screens.dp(this, 12);
			pill.setPadding(padding, padding / 2, padding, padding / 2);
			pill.setOnClickListener(view -> confirm(R.string.member_unban_confirm, member, () -> unban(member)));
			row.addView(pill);
		}
		return row;
	}

	private String detail(Member member) {
		StringBuilder detail = new StringBuilder(member.userId());
		if (powerLevels != null) {
			long level = member.level();
			if (level >= PowerLevels.ADMIN) {
				detail.append(" · ").append(getString(R.string.level_admin));
			} else if (level >= PowerLevels.MODERATOR) {
				detail.append(" · ").append(getString(R.string.level_moderator));
			} else if (level < PowerLevels.MEMBER) {
				detail.append(" · ").append(getString(R.string.level_muted));
			}
		}
		if (member.ignored()) {
			detail.append(" · ").append(getString(R.string.member_ignored_mark));
		}
		return detail.toString();
	}

	private void memberMenu(View anchor, Member member) {
		List<Menus.Item> items = new ArrayList<>();

		items.add(new Menus.Item(R.drawable.ic_chats, getString(R.string.member_write), () -> ru.rezvorck.valence.ui.room.NewChatActivity.write(this, member.userId())));
		JsonObject levels = powerLevels;
		if (levels != null && PowerLevels.canChangeLevelOf(levels, creator, selfUserId, member.userId()) && PowerLevels.levelsOffered(levels, creator, selfUserId).length > 0) {
			items.add(new Menus.Item(R.drawable.ic_settings, getString(R.string.member_power), () -> pickLevel(member)));
		}
		if (levels != null && PowerLevels.canKick(levels, creator, selfUserId, member.userId())) {
			items.add(new Menus.Item(R.drawable.ic_logout, getString(R.string.member_kick), () -> confirm(R.string.member_kick_confirm, member, () -> kick(member))));
		}
		if (levels != null && PowerLevels.canBan(levels, creator, selfUserId, member.userId())) {
			items.add(new Menus.Item(R.drawable.ic_delete, getString(R.string.member_ban), () -> confirm(R.string.member_ban_confirm, member, () -> ban(member))));
		}
		items.add(member.ignored()
				? new Menus.Item(R.drawable.ic_muted, getString(R.string.member_unignore), () -> ignore(member, false))
				: new Menus.Item(R.drawable.ic_muted, getString(R.string.member_ignore), () -> ignore(member, true)));
		Menus.dropdown(this, anchor, items);
	}

	private boolean canUnban() {
		return powerLevels != null && PowerLevels.canUnban(powerLevels, creator, selfUserId);
	}

	private void confirm(int question, Member member, Runnable action) {
		new android.app.AlertDialog.Builder(this)
				.setMessage(getString(question, member.name()))
				.setPositiveButton(android.R.string.ok, (dialog, which) -> action.run())
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void kick(Member member) {
		change(R.string.member_kicked, member, api -> api.kick(roomId, member.userId(), ""));
	}

	private void ban(Member member) {
		change(R.string.member_banned, member, api -> api.ban(roomId, member.userId(), ""));
	}

	private void unban(Member member) {
		change(R.string.member_unbanned, member, api -> api.unban(roomId, member.userId(), ""));
	}

	private static int levelName(long level) {
		if (level >= PowerLevels.ADMIN) {
			return R.string.level_admin;
		}
		if (level >= PowerLevels.MODERATOR) {
			return R.string.level_moderator;
		}
		return level < PowerLevels.MEMBER ? R.string.level_muted : R.string.level_member;
	}

	private interface MembershipWrite {
		void run(RoomApi api) throws IOException;
	}

	private void change(int done, Member member, MembershipWrite write) {
		AppContainer dependencies = container;
		dependencies.executors().network.execute(() -> {
			try {
				write.run(new RoomApi(dependencies.api()));
				Logger.i(TAG, getString(done, member.userId()));
				dependencies.executors().postToMain(() -> {
					if (!isDestroyed()) {
						Toast.makeText(this, getString(done, member.name()), Toast.LENGTH_SHORT).show();
					}
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the membership could not be changed", e);
				dependencies.executors().postToMain(() -> {
					if (!isDestroyed()) {
						Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
					}
				});
			}
		});
	}

	private void ignore(Member member, boolean ignored) {
		ru.rezvorck.valence.ui.Screens.setUserIgnored(container, this, member.userId(), member.name(), ignored, this::load);
	}

	private void pickLevel(Member member) {
		JsonObject levels = powerLevels;
		long[] offered = PowerLevels.levelsOffered(levels, creator, selfUserId);
		String[] items = new String[offered.length];
		for (int i = 0; i < offered.length; i++) {
			items[i] = getString(levelName(offered[i]));
		}
		AppContainer dependencies = container;
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.member_power)
				.setItems(items, (dialog, which) -> dependencies.executors().network.execute(() -> {
					try {
						long chosen = offered[which];
						JsonObject updated = PowerLevels.withLevel(levels, member.userId(), chosen == PowerLevels.MEMBER ? levels.longOr("users_default", 0L) : chosen);
						new RoomApi(dependencies.api()).setState(roomId, "m.room.power_levels", "", updated);
						Logger.i(TAG, member.userId() + " is now " + chosen + " in " + roomId);
						dependencies.executors().postToMain(() -> {
							if (!isDestroyed()) {
								Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
								powerLevels = updated;
								load();
							}
						});
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the power levels could not be changed", e);
						dependencies.executors().postToMain(() -> {
							if (!isDestroyed()) {
								Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
							}
						});
					}
				}))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private LinearLayout row(int paddingDp) {
		LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		int padding = Screens.dp(this, paddingDp);
		row.setPadding(padding, padding, padding, padding);
		row.setBackgroundResource(R.drawable.bg_input);
		Screens.glassField(row, this);
		LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		margins.bottomMargin = Screens.dp(this, 10);
		row.setLayoutParams(margins);
		return row;
	}

	private LinearLayout texts() {
		LinearLayout texts = new LinearLayout(this);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.setPadding(Screens.dp(this, 12), 0, 0, 0);
		texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		return texts;
	}

	private TextView text(String value, int colourAttribute, int appearance) {
		TextView view = new TextView(this);
		view.setText(value);
		view.setTextAppearance(appearance);
		view.setTextColor(Screens.resolveColor(this, colourAttribute));
		view.setPadding(0, Screens.dp(this, 2), 0, 0);
		return view;
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode != 1 || resultCode != RESULT_OK || data == null || roomId == null) {
			return;
		}
		java.util.List<String> users = data.getStringArrayListExtra(ru.rezvorck.valence.ui.room.NewChatActivity.EXTRA_USERS);
		if (users == null) {
			String one = data.getStringExtra(ru.rezvorck.valence.ui.room.NewChatActivity.EXTRA_USER);
			users = one == null ? java.util.List.of() : java.util.List.of(one);
		}
		for (String user : users) {
			invite(user);
		}
	}

	private void invite(String user) {
		ru.rezvorck.valence.app.AppContainer container = ru.rezvorck.valence.app.ValenceApp.container(this);
		if (container.api() == null) {
			return;
		}
		container.executors().network.execute(() -> {
			try {
				new ru.rezvorck.valence.matrix.api.RoomApi(container.api()).invite(roomId, user);
				Logger.i(TAG, user + " is invited to " + roomId);
				container.executors().postToMain(() -> android.widget.Toast.makeText(this, getString(R.string.members_invited, user), android.widget.Toast.LENGTH_SHORT).show());
			} catch (java.io.IOException | RuntimeException e) {
				Logger.w(TAG, "the invitation could not be sent", e);
				String text = inviteFailure(e);
				container.executors().postToMain(() -> android.widget.Toast.makeText(this, text, android.widget.Toast.LENGTH_LONG).show());
			}
		});
	}

	private String inviteFailure(Exception e) {
		String text = e instanceof ru.rezvorck.valence.net.ApiException api && api.error != null ? api.error : String.valueOf(e.getMessage());
		String lower = text.toLowerCase(java.util.Locale.ROOT);
		if (lower.contains("already in the room")) {
			return getString(R.string.members_invite_already);
		}
		if (lower.contains("banned")) {
			return getString(R.string.members_invite_banned);
		}
		if (lower.contains("permission") || lower.contains("not allowed") || lower.contains("not permitted")) {
			return getString(R.string.members_invite_no_right);
		}
		return getString(R.string.room_request_failed, e.getMessage());
	}
}
