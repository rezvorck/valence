package ru.rezvorck.valence.ui.home;

import android.app.AlertDialog;

import java.io.File;
import java.io.FileOutputStream;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.SpannableString;
import android.text.TextWatcher;
import android.text.style.StyleSpan;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.ReceiptEntity;
import ru.rezvorck.valence.data.RoomAccountDataEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.sync.SyncEngine;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Router;
import ru.rezvorck.valence.ui.Menus;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.security.DeviceVerification;
import ru.rezvorck.valence.ui.security.IdentityActivity;
import ru.rezvorck.valence.ui.security.KeyFiles;
import ru.rezvorck.valence.util.CrashLog;
import ru.rezvorck.valence.ui.SearchText;
import ru.rezvorck.valence.ui.room.RoomActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Live;
import ru.rezvorck.valence.util.Logger;

public class MainActivity extends BaseActivity {
	private static final String TAG = "Home";
	private static final String STATE_TAB = "tab";

	private static final int PREVIEW_LOOKBACK = 100;

	private static final int REQUEST_NOTIFICATIONS = 31;

	private enum Filter { ALL, UNREAD, PEOPLE, FAVOURITES, ROOMS }

	private enum Tab { CHATS, CONTACTS, SETTINGS, PROFILE }

	private record Snapshot(List<RoomEntity> rooms, Map<String, String> previews, Map<String, Long> timestamps, Map<String, String> names,
			Map<String, Boolean> mine, Map<String, Boolean> read, java.util.Set<String> matched, Map<String, RoomPreview.Title> titles,
			java.util.Set<String> muted, java.util.Set<String> mentions, java.util.Set<String> inForums) {}

	private abstract static class Row {}

	private static final class HeaderRow extends Row {
		final int titleRes;

		HeaderRow(int titleRes) {
			this.titleRes = titleRes;
		}
	}

	private static final class RoomRow extends Row {
		final RoomEntity room;
		final String preview;
		final long timestamp;
		final String typingUser;
		final boolean typingMany;
		final boolean mine;
		final boolean read;

		final RoomPreview.Title info;

		final boolean muted;
		final boolean mentions;

		RoomRow(RoomEntity room, String preview, long timestamp, String typingUser, boolean typingMany, boolean mine, boolean read, RoomPreview.Title info, boolean muted, boolean mentions) {
			this.room = room;
			this.muted = muted;
			this.mentions = mentions;
			this.preview = preview;
			this.timestamp = timestamp;
			this.typingUser = typingUser;
			this.typingMany = typingMany;
			this.mine = mine;
			this.read = read;
			this.info = info;
		}
	}


	private final Live<Snapshot> snapshot = new Live<>();

	private static volatile Snapshot lastSnapshot;
	private String lastSummary;
	private final RoomListAdapter adapter;
	private final RoomListAdapter.Listener listener = new RoomActions();
	private final ContactsAdapter contactsAdapter;
	private Toolbar toolbar;
	private TextView empty;
	private TextView contactsEmpty;
	private final List<TextView> chipViews = new ArrayList<>();
	private final List<TextView> chipBadges = new ArrayList<>();
	private final List<View> chipRoots = new ArrayList<>();
	private TextView navChatsBadge;
	private AvatarView navProfileAvatar;
	private View navProfileIcon;

	private static final int[] NAV_ICONS = {R.drawable.ic_nav_chats, R.drawable.ic_nav_contacts, R.drawable.ic_nav_settings, R.drawable.ic_profile};
	private static final int[] NAV_ICONS_CHOSEN = {R.drawable.ic_nav_chats_fill, R.drawable.ic_nav_contacts_fill, R.drawable.ic_nav_settings_fill, R.drawable.ic_profile};
	private final List<View> tabViews = new ArrayList<>();
	private final List<View> navItems = new ArrayList<>();
	private final List<View> navIcons = new ArrayList<>();
	private final List<TextView> navLabels = new ArrayList<>();
	private Map<String, List<String>> typing = Collections.emptyMap();
	private Filter filter = Filter.ALL;
	private volatile String query = "";
	private Tab tab = Tab.CHATS;
	private String selfUserId;
	private RoomApi roomApi;

	private final java.util.Set<String> serverMatched = new java.util.HashSet<>();
	private int serverQuery;

	private void searchServer(String term) {
		final int seq = ++serverQuery;
		final RoomApi api = roomApi;
		serverMatched.clear();
		if (term.length() < 3 || api == null) {
			return;
		}
		final String needle = SearchText.normalize(term);
		container().executors().network.execute(() -> {
			java.util.Set<String> rooms = new java.util.HashSet<>();
			try {
				for (ru.rezvorck.valence.matrix.api.SearchApi.Hit hit : new ru.rezvorck.valence.matrix.api.SearchApi(container().api()).search(needle, null).hits()) {
					if (hit.roomId() != null && hit.eventId() != null && !"m.room.encrypted".equals(hit.type())) {
						rooms.add(hit.roomId());
					}
				}
			} catch (java.io.IOException | RuntimeException e) {
				Logger.w(TAG, "the server's search failed", e);
			}
			container().executors().postToMain(() -> {
				if (seq != serverQuery || isDestroyed()) {
					return;
				}
				serverMatched.addAll(rooms);
				rebuild();
				Logger.i(TAG, "the server's search names " + rooms.size() + " room(s)");
			});
		});
	}
	private ImageLoader images;
	private Live.Observer<Long> roomsWatcher;

	private Live.Observer<Long> pushWatcher;
	private Live.Observer<Long> eventsWatcher;
	private Live.Observer<Map<String, List<String>>> typingWatcher;
	private Live.Observer<Session> sessionWatcher;
	private Live.Observer<SyncEngine.State> syncWatcher;

	public MainActivity() {
		adapter = new RoomListAdapter(listener);
		contactsAdapter = new ContactsAdapter();
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		Logger.i(TAG, "created");
		setContentView(R.layout.activity_main);
		AppContainer container = container();
		Session session = container.sessions().get();
		selfUserId = session != null ? session.userId() : null;
		ApiClient api = container.api();
		images = new ImageLoader(this, container.executors(), api);
		adapter.images = images;
		contactsAdapter.images = images;
		roomApi = api != null ? new RoomApi(api) : null;

		toolbar = findViewById(R.id.toolbar);
		toolbar.inflateMenu(R.menu.main);
		toolbar.setOnMenuItemClickListener(this::onMenuItem);
		search = findViewById(R.id.search);

		Screens.glassField(search, this);
		search.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				query = s == null ? "" : s.toString().trim();

				rebuild();
				reload();
				searchServer(query);
			}

			@Override
			public void afterTextChanged(Editable s) {
				searchClear.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
			}
		});
		searchClear = findViewById(R.id.search_clear);
		searchClear.setOnClickListener(view -> search.setText(""));
		search.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
				search.clearFocus();
				hideKeyboard(search);
				return true;
			}
			return false;
		});

		LinearLayout chips = findViewById(R.id.chips);
		for (Filter value : Filter.values()) {
			View chip = getLayoutInflater().inflate(R.layout.chip, chips, false);
			((TextView) chip.findViewById(R.id.label)).setText(filterName(value));
			chip.setOnClickListener(view -> {
				filter = value;
				updateChips();
				rebuild();
			});
			chips.addView(chip);
			chipViews.add(chip.findViewById(R.id.label));
			chipBadges.add(chip.findViewById(R.id.badge));
			chipRoots.add(chip);
		}
		updateChips();
		navChatsBadge = findViewById(R.id.nav_chats_badge);
		navProfileAvatar = findViewById(R.id.nav_profile_avatar);
		navProfileIcon = findViewById(R.id.nav_profile_icon);

		empty = findViewById(R.id.empty);
		contactsEmpty = findViewById(R.id.contacts_empty);
		fab = findViewById(R.id.fab);
		fab.setOnClickListener(view -> startActivity(new android.content.Intent(this, ru.rezvorck.valence.ui.room.NewChatActivity.class)));
		ru.rezvorck.valence.ui.Motion.press(fab);
		findViewById(R.id.profile_sign_out).setOnClickListener(view -> confirmSignOut());
		RecyclerView list = findViewById(R.id.list);

		fabHidden = false;
		list.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@androidx.annotation.NonNull RecyclerView recyclerView, int dx, int dy) {
				if (tab != Tab.CHATS) {
					return;
				}
				if (dy > 4 && !fabHidden) {
					fabHidden = true;
					ru.rezvorck.valence.ui.Motion.fab(fab, false);
				} else if (dy < -4 && fabHidden) {
					fabHidden = false;
					ru.rezvorck.valence.ui.Motion.fab(fab, true);
				}
			}
		});

		androidx.swiperefreshlayout.widget.SwipeRefreshLayout refresh = findViewById(R.id.refresh);
		android.util.TypedValue accentValue = new android.util.TypedValue();
		getTheme().resolveAttribute(android.R.attr.colorAccent, accentValue, true);
		refresh.setColorSchemeResources(accentValue.resourceId != 0 ? accentValue.resourceId : android.R.color.holo_blue_dark);
		float density = getResources().getDisplayMetrics().density;
		refresh.setProgressViewOffset(false, -Math.round(40 * density), Math.round(54 * density));
		refresh.setOnRefreshListener(() -> {
			Logger.i(TAG, "a refresh is asked for");
			container.syncEngine().refresh(() -> container.executors().postToMain(() -> {
				if (!isDestroyed()) {
					refresh.setRefreshing(false);
				}
			}));

			refresh.postDelayed(() -> {
				if (refresh.isRefreshing()) {
					refresh.setRefreshing(false);
				}
			}, 45000);
		});
		LinearLayoutManager layoutManager = new LinearLayoutManager(this);
		list.setLayoutManager(layoutManager);
		list.setAdapter(adapter);

		snapshot.observe(loaded -> rebuild());
		RecyclerView contacts = findViewById(R.id.contacts_list);
		contacts.setLayoutManager(new LinearLayoutManager(this));
		contacts.setAdapter(contactsAdapter);

		Screens.buildSettings(this, container, findViewById(R.id.settings_list));
		DeviceVerification.watch(container);

		Collections.addAll(tabViews, findViewById(R.id.tab_chats), findViewById(R.id.tab_contacts), findViewById(R.id.tab_settings), findViewById(R.id.tab_profile));
		Collections.addAll(navItems, findViewById(R.id.nav_chats), findViewById(R.id.nav_contacts), findViewById(R.id.nav_settings), findViewById(R.id.nav_profile));

		android.graphics.drawable.GradientDrawable navGlass = new android.graphics.drawable.GradientDrawable();
		navGlass.setCornerRadius(Screens.dp(this, 28));
		navGlass.setColor(getColor(R.color.bar_glass));
		findViewById(R.id.nav_pill).setBackground(navGlass);
		Collections.addAll(navIcons, findViewById(R.id.nav_chats_icon), findViewById(R.id.nav_contacts_icon), findViewById(R.id.nav_settings_icon), findViewById(R.id.nav_profile_icon));
		for (View item : navItems) {
			navLabels.add((TextView) ((ViewGroup) item).getChildAt(1));
		}
		for (int i = 0; i < navItems.size(); i++) {
			Tab target = Tab.values()[i];
			navItems.get(i).setOnClickListener(view -> selectTab(target));
		}

		container.startSync();
		container.applyBackgroundSyncSetting();

		SyncEngine engine = container.syncEngine();
		syncWatcher = this::onSyncState;
		typingWatcher = users -> {
			typing = users == null ? Collections.emptyMap() : users;
			rebuild();
		};
		if (engine != null) {
			engine.state.observe(syncWatcher);
			engine.typing.observe(typingWatcher);
		}

		roomsWatcher = tick -> {
			reload();
			loadContacts();
			loadProfile();
		};
		eventsWatcher = tick -> {
			reload();
			loadContacts();
		};
		container.db().watch("rooms").observe(roomsWatcher);
		container.db().watch("events").observe(eventsWatcher);
		pushWatcher = tick -> ru.rezvorck.valence.ui.Screens.refreshPushRow(this, container(), findViewById(R.id.settings_list));
		container.db().watch("push").observe(pushWatcher);
		reload();
		loadContacts();
		loadProfile();
		refreshSelfProfile();
		editProfile();

		sessionWatcher = s -> {
			if (s == null) {
				Router.login(this);
			}
		};
		container.sessions().current.observe(sessionWatcher);

		Tab restore = savedInstanceState == null ? Tab.CHATS : Tab.values()[Math.min(savedInstanceState.getInt(STATE_TAB, 0), Tab.values().length - 1)];
		selectTab(restore);

		String link = getIntent().getStringExtra(EXTRA_LINK);
		if (link != null) {
			getIntent().removeExtra(EXTRA_LINK);
			handleLink(link);
		}
	}

	public static final String EXTRA_LINK = "link";

	private void handleLink(String text) {
		ru.rezvorck.valence.matrix.model.MatrixLink.Link link = ru.rezvorck.valence.matrix.model.MatrixLink.parse(text);
		if (link.kind() == ru.rezvorck.valence.matrix.model.MatrixLink.Kind.UNKNOWN) {
			Toast.makeText(this, R.string.link_unknown, Toast.LENGTH_LONG).show();
			return;
		}
		if (link.kind() == ru.rezvorck.valence.matrix.model.MatrixLink.Kind.USER) {
			startActivity(new android.content.Intent(this, ru.rezvorck.valence.ui.room.NewChatActivity.class).putExtra(ru.rezvorck.valence.ui.room.NewChatActivity.EXTRA_USER, link.id()));
			return;
		}
		AppContainer container = container();
		container.executors().db.execute(() -> {
			RoomEntity known = link.id().startsWith("!") ? container.database().rooms().get(link.id()) : null;
			if (known == null && link.id().startsWith("#")) {
				for (RoomEntity candidate : container.database().rooms().all()) {
					if (link.id().equals(candidate.canonicalAlias)) {
						known = candidate;
						break;
					}
				}
			}
			final RoomEntity room = known;
			container.executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				if (room != null && (Membership.JOIN.equals(room.membership) || Membership.INVITE.equals(room.membership))) {
					startActivity(RoomActivity.intent(this, room.roomId));
				} else {
					joinLink(link.id(), link.vias());
				}
			});
		});
	}

	private void joinLink(String address, java.util.List<String> vias) {
		Toast.makeText(this, R.string.link_joining, Toast.LENGTH_SHORT).show();
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				String roomId = new RoomApi(container.api()).join(address, vias);
				Logger.i(TAG, "the link is joined: " + roomId);
				ru.rezvorck.valence.ui.room.NewChatActivity.openWhenStored(container, roomId, () -> startActivity(RoomActivity.intent(this, roomId)),
						() -> Toast.makeText(this, R.string.new_chat_created_open_later, Toast.LENGTH_LONG).show());
			} catch (java.io.IOException | RuntimeException e) {
				Logger.w(TAG, "the link could not be joined", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.link_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_TAB, tab.ordinal());
	}

	@Override
	protected void onDestroy() {
		AppContainer container = container();
		container.db().watch("rooms").removeObserver(roomsWatcher);
		container.db().watch("push").removeObserver(pushWatcher);
		container.db().watch("events").removeObserver(eventsWatcher);
		SyncEngine engine = container.syncEngine();
		if (engine != null) {
			engine.state.removeObserver(syncWatcher);
			engine.typing.removeObserver(typingWatcher);
		}
		container.sessions().current.removeObserver(sessionWatcher);
		snapshot.removeObservers();
		super.onDestroy();
	}

	private boolean reloadPending;
	private android.widget.ImageButton searchClear;
	private EditText search;
	private boolean clearSearchOnResume;

	private void selectTab(Tab target) {
		tab = target;
		for (int i = 0; i < tabViews.size(); i++) {
			tabViews.get(i).setVisibility(i == target.ordinal() ? View.VISIBLE : View.GONE);
		}
		boolean chats = target == Tab.CHATS;
		findViewById(R.id.chips_scroll).setVisibility(chats ? View.VISIBLE : View.GONE);
		findViewById(R.id.search_row).setVisibility(chats ? View.VISIBLE : View.GONE);

		MenuItem more = toolbar.getMenu().findItem(R.id.action_more);
		if (more != null) {
			more.setVisible(chats);
		}
		ru.rezvorck.valence.ui.Motion.fab(fab, chats && !fabHidden);
		toolbar.setTitle(getString(switch (target) {
			case CONTACTS -> R.string.tab_contacts;
			case SETTINGS -> R.string.tab_settings;
			case PROFILE -> R.string.tab_profile;
			default -> R.string.home_title;
		}));
		int accent = Screens.accentColor(this);
		int secondary = Screens.textColorSecondary(this);
		for (int i = 0; i < navItems.size(); i++) {
			boolean selected = i == target.ordinal();

			if (selected) {
				android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
				pill.setCornerRadius(Screens.dp(this, 20));

				int base = getColor(R.color.bar_glass) & 0x00FFFFFF;
				pill.setColor(0xFF000000 | Screens.mix(base, accent, 0.12f));
				navItems.get(i).setBackground(pill);
			} else {
				navItems.get(i).setBackgroundResource(android.R.color.transparent);
			}

			((ImageView) navIcons.get(i)).setImageResource(selected ? NAV_ICONS_CHOSEN[i] : NAV_ICONS[i]);
			((ImageView) navIcons.get(i)).setImageTintList(android.content.res.ColorStateList.valueOf(selected ? accent : secondary));
			navLabels.get(i).setTextColor(selected ? accent : secondary);
		}
		updateToolbarSubtitle(container().syncEngine());
	}

	@Override
	public void onBackPressed() {
		if (ru.rezvorck.valence.ui.Menus.isShown()) {
			ru.rezvorck.valence.ui.Menus.dismissShown();
			return;
		}
		if (ru.rezvorck.valence.ui.InlineEdit.finishCurrent()) {
			return;
		}

		if (tab != Tab.CHATS) {
			selectTab(Tab.CHATS);
			return;
		}
		if (!closeSearch()) {
			super.onBackPressed();
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @androidx.annotation.Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);

		KeyFiles.onActivityResult(this, container(), requestCode, resultCode, data);
		if (requestCode == Screens.REQUEST_BACKGROUND && resultCode == RESULT_OK) {
			Screens.chatBackgroundPicked(this, data);
		}
		if (requestCode == Screens.REQUEST_BATTERY) {
			Screens.refreshBatteryRow(this, findViewById(R.id.settings_list));
		}
		if (requestCode == REQUEST_AVATAR && resultCode == RESULT_OK && data != null && data.getData() != null) {
			saveAvatar(data.getData());
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		showLastCrash();

		Screens.askPushAgain(this, container(), "the settings are shown again");
		if (clearSearchOnResume) {
			clearSearchOnResume = false;
			closeSearch();
		}

		ViewGroup settings = findViewById(R.id.settings_list);
		View translate = settings.findViewWithTag(Screens.TRANSLATE_ROW);
		if (translate != null) {
			((android.widget.TextView) translate.findViewById(android.R.id.text2)).setText(Screens.translateDescription(this));
		}
		Screens.refreshCallsRow(this, container(), settings);
	}

	private boolean crashShown;

	private void showLastCrash() {
		if (crashShown) {
			return;
		}
		crashShown = true;
		String crash = CrashLog.lastCrash(getApplication());
		if (crash == null) {
			return;
		}
		CrashLog.clear(getApplication());
		AlertDialog dialog = new AlertDialog.Builder(this)
				.setTitle(R.string.crash_title)
				.setMessage(crash)
				.setPositiveButton(R.string.crash_copy, (d, which) -> {
					android.content.ClipboardManager clipboard = getSystemService(android.content.ClipboardManager.class);
					if (clipboard != null) {
						clipboard.setPrimaryClip(android.content.ClipData.newPlainText("crash", crash));
						android.widget.Toast.makeText(this, R.string.message_copied, android.widget.Toast.LENGTH_SHORT).show();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		android.widget.TextView text = dialog.findViewById(android.R.id.message);
		if (text != null) {
			text.setTextIsSelectable(true);
		}
	}

	private boolean closeSearch() {
		if (search.length() == 0 && !search.hasFocus()) {
			return false;
		}
		search.setText("");
		search.clearFocus();
		hideKeyboard(search);
		return true;
	}

	private void hideKeyboard(View view) {
		((android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE))
				.hideSoftInputFromWindow(view.getWindowToken(), 0);
	}

	private void reload() {
		AppContainer container = container();
		container.executors().db.execute(() -> {
			try {
				loadSnapshot(container);
			} catch (Throwable e) {
				Logger.w(TAG, "room lookup failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, SyncEngine.describe(e))));
			}
		});
	}

	private void loadSnapshot(AppContainer container) {
		{
			List<RoomEntity> rooms = container.database().rooms().joinedOrInvited();

			String self = container.sessions().get() == null ? null : container.sessions().get().userId();
			for (RoomEntity room : rooms) {
				room.notificationCount = ru.rezvorck.valence.data.UnreadCounts.of(container.database(), room, self, container.settings());
			}

			ru.rezvorck.valence.ui.RoomNotifications.Modes modes = ru.rezvorck.valence.ui.RoomNotifications.modes(container.database());
			Set<String> mutedRooms = modes.muted();
			Set<String> mentionsRooms = modes.mentions();

			java.util.Set<String> inForums = new java.util.HashSet<>();
			for (RoomEntity room : rooms) {
				if (ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(room.membership) && ru.rezvorck.valence.ui.room.SpaceRoomsActivity.isForum(container.database(), room.roomId)) {
					inForums.addAll(ru.rezvorck.valence.ui.room.SpaceRoomsActivity.listedRooms(container.database(), room.roomId));
				}
			}
			int hidden = 0;
			for (RoomEntity room : rooms) {
				if (ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(room.membership) && inForums.contains(room.roomId) && !room.isFavorite) {
					hidden++;
				}
			}
			Map<String, String> previews = new HashMap<>();
			Map<String, Long> timestamps = new HashMap<>();
			Map<String, String> names = new HashMap<>();
			Map<String, Boolean> mine = new HashMap<>();
			Map<String, Boolean> read = new HashMap<>();

			Map<String, RoomPreview.Title> titles = new HashMap<>();
			Set<String> ignored = ru.rezvorck.valence.data.Ignored.users(container.database());
			for (RoomEntity room : rooms) {
				try {
					titles.put(room.roomId, RoomPreview.title(room, container.database().roomMembers().ofRoom(room.roomId), selfUserId));
					for (EventEntity event : container.database().events().latest(room.roomId, PREVIEW_LOOKBACK)) {
						if (!RoomPreview.previewable(event) || (event.sender != null && ignored.contains(event.sender))) {
							continue;
						}
						UserEntity sender = event.sender == null ? null : container.database().users().get(event.sender);
						String senderName = sender == null ? null : sender.displayName;
						String text = RoomPreview.text(this, event, selfUserId, senderName, mentioned -> {
							UserEntity u = container.database().users().get(mentioned);
							if (u != null && u.displayName != null && !u.displayName.isBlank()) {
								return u.displayName;
							}

							RoomMemberEntity member = container.database().roomMembers().get(room.roomId, mentioned);
							return member == null ? null : member.displayName;
						});
						if (text == null) {
							continue;
						}
						previews.put(room.roomId, text);
						timestamps.put(room.roomId, event.originServerTs);
						boolean own = event.sender != null && event.sender.equals(selfUserId);
						mine.put(room.roomId, own);
						boolean readByOthers = false;
						if (own) {
							for (ReceiptEntity receipt : container.database().receipts().ofRoom(room.roomId)) {
								if (event.eventId.equals(receipt.eventId) && !receipt.userId.equals(selfUserId)) {
									readByOthers = true;
									break;
								}
							}
						}
						read.put(room.roomId, readByOthers);
						if (event.sender != null) {
							names.put(event.sender, RoomPreview.displayName(senderName, event.sender));
						}
						break;
					}
				} catch (RuntimeException e) {
					Logger.w(TAG, "the preview of " + room.roomId + " could not be built", e);
				}
			}

			java.util.Set<String> matched = new java.util.HashSet<>();
			String needle = SearchText.normalize(query);
			if (!needle.isEmpty()) {
				Map<String, List<EventEntity>> byRoom = new HashMap<>();
				for (EventEntity event : container.database().events().allMessageEvents()) {
					byRoom.computeIfAbsent(event.roomId, key -> new ArrayList<>()).add(event);
				}
				for (Map.Entry<String, List<EventEntity>> entry : byRoom.entrySet()) {
					List<EventEntity> roomEvents = entry.getValue();
					roomEvents.sort((a, b) -> Long.compare(a.serverOrder, b.serverOrder));
					Map<String, String> edits = SearchText.latestEdits(roomEvents);
					for (EventEntity event : roomEvents) {
						if (SearchText.matches(SearchText.shown(SearchText.effective(event, edits)), needle)) {
							matched.add(event.roomId);
						}
					}
				}
			}
			String summary = "snapshot: " + rooms.size() + " rooms, " + matched.size() + " matched" + (hidden > 0 ? ", " + hidden + " in forums" : "") + ", query=" + (query.isEmpty() ? "none" : "typed (" + query.length() + " chars)");
			if (!summary.equals(lastSummary)) {
				lastSummary = summary;
				Logger.i(TAG, summary);
			}
			Snapshot fresh = new Snapshot(rooms, previews, timestamps, names, mine, read, matched, titles, mutedRooms, mentionsRooms, inForums);
			lastSnapshot = fresh;
			snapshot.post(fresh);
		}
	}

	public static void forgetRooms() {
		lastSnapshot = null;
	}

	private boolean fabHidden;

	private View fab;

	private void rebuild() {
		Snapshot current = snapshot.get() != null ? snapshot.get() : lastSnapshot;
		List<Row> rows = new ArrayList<>();
		if (current != null) {
			List<RoomEntity> selected = new ArrayList<>();
			for (RoomEntity room : current.rooms()) {
				if (matches(room, current)) {
					selected.add(room);
				}
			}
			addSection(rows, selected, current, R.string.section_invites, Membership.INVITE, false, false);

			addSection(rows, selected, current, 0, Membership.JOIN, true, false);
			addSection(rows, selected, current, 0, Membership.JOIN, false, false);
		}
		adapter.submitRows(rows);
		updateChipBadges(current);
		if (rows.isEmpty()) {
			Logger.i(TAG, "empty list: snapshot=" + (current == null ? "none" : current.rooms().size() + " rooms") + " query=" + (query.isEmpty() ? "none" : "typed") + " filter=" + filter);
		}
		if (current == null) {
			findViewById(R.id.loading).setVisibility(View.VISIBLE);
			empty.setVisibility(View.GONE);
			if (!reloadPending) {
				reloadPending = true;
				empty.post(() -> {
					reloadPending = false;
					if (snapshot.get() == null) {
						Logger.w(TAG, "no snapshot yet, reloading");
						reload();
					}
				});
			}
			return;
		}
		findViewById(R.id.loading).setVisibility(View.GONE);
		String hint = query.isEmpty() ? syncStateHint() : null;
		empty.setText(hint != null ? hint : getString(query.isEmpty() ? R.string.home_empty : R.string.home_no_results));
		empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
	}

	private void updateChipBadges(@androidx.annotation.Nullable Snapshot current) {
		int all = 0, unread = 0, people = 0, favourites = 0, rooms = 0;
		if (current != null) {
			for (RoomEntity room : current.rooms()) {
				if (room.notificationCount <= 0 && room.highlightCount <= 0 && !Membership.INVITE.equals(room.membership)) {
					continue;
				}
				if (current.inForums().contains(room.roomId) && !room.isFavorite) {
					continue;
				}
				all++;
				unread++;
				if (room.isFavorite) {
					favourites++;
				}
				if (room.isDm()) {
					people++;
				} else {
					rooms++;
				}
			}
		}
		int[] counts = {all, unread, people, favourites, rooms};
		for (int i = 0; i < chipBadges.size(); i++) {
			TextView badge = chipBadges.get(i);
			badge.setVisibility(counts[i] > 0 ? View.VISIBLE : View.GONE);
			badge.setText(counts[i] > 99 ? "99+" : String.valueOf(counts[i]));
		}
		navChatsBadge.setVisibility(all > 0 ? View.VISIBLE : View.GONE);
		navChatsBadge.setText(all > 99 ? "99+" : String.valueOf(all));
	}

	private void addSection(List<Row> rows, List<RoomEntity> selected, Snapshot current, int titleRes, String membership, boolean favourite, boolean lowPriority) {
		List<RoomEntity> section = new ArrayList<>();
		for (RoomEntity room : selected) {
			if (membership.equals(room.membership) && room.isFavorite == favourite) {
				section.add(room);
			}
		}
		if (section.isEmpty()) {
			return;
		}
		if (titleRes != 0) {
			rows.add(new HeaderRow(titleRes));
		}
		for (RoomEntity room : section) {
			List<String> typingHere = typing.get(room.roomId);
			String preview = current.previews().get(room.roomId);
			long timestamp = current.timestamps().getOrDefault(room.roomId, room.lastEventTs);
			if (Membership.INVITE.equals(room.membership)) {
				preview = room.inviter != null
						? getString(R.string.invite_from, RoomPreview.displayName(null, room.inviter))
						: getString(R.string.invite_generic);
			}
			String typingUser = typingHere == null || typingHere.isEmpty() ? null
					: current.names().getOrDefault(typingHere.get(0), RoomPreview.displayName(null, typingHere.get(0)));
			boolean mine = !Membership.INVITE.equals(room.membership) && Boolean.TRUE.equals(current.mine().get(room.roomId));
			rows.add(new RoomRow(room, preview, timestamp, typingUser, typingHere != null && typingHere.size() > 1, mine,
					Boolean.TRUE.equals(current.read().get(room.roomId)), current.titles().getOrDefault(room.roomId,
						new RoomPreview.Title(room.name != null ? room.name : room.canonicalAlias != null ? room.canonicalAlias : room.roomId, room.avatarUrl)),
					current.muted().contains(room.roomId), current.mentions().contains(room.roomId)));
		}
	}

	private boolean matches(RoomEntity room, Snapshot current) {
		if (current.inForums().contains(room.roomId) && !(filter == Filter.FAVOURITES && room.isFavorite)) {
			return false;
		}
		switch (filter) {
			case UNREAD -> {
				if (room.notificationCount <= 0 && room.highlightCount <= 0 && !Membership.INVITE.equals(room.membership)) {
					return false;
				}
			}
			case PEOPLE -> {
				if (!room.isDm()) {
					return false;
				}
			}
			case FAVOURITES -> {
				if (!room.isFavorite) {
					return false;
				}
			}
			case ROOMS -> {
				if (room.isDm()) {
					return false;
				}
			}
			default -> {
			}
		}
		if (query.isEmpty()) {
			return true;
		}
		if ((current != null && current.matched().contains(room.roomId)) || serverMatched.contains(room.roomId)) {
			return true;
		}
		String haystack = ((room.name == null ? "" : room.name) + " " + (room.canonicalAlias == null ? "" : room.canonicalAlias) + " " + room.roomId)
				.toLowerCase(Locale.ROOT);
		return haystack.contains(query.toLowerCase(Locale.ROOT));
	}

	private String filterName(Filter value) {
		return getString(switch (value) {
			case UNREAD -> R.string.filter_unread;
			case PEOPLE -> R.string.filter_people;
			case FAVOURITES -> R.string.filter_favourites;
			case ROOMS -> R.string.filter_rooms;
			default -> R.string.filter_all;
		});
	}

	private void updateChips() {
		Filter[] values = Filter.values();
		int accent = Screens.accentColor(this);
		for (int i = 0; i < chipViews.size(); i++) {
			boolean selected = values[i] == filter;
			chipRoots.get(i).setSelected(selected);
			chipViews.get(i).setTextColor(selected ? Color.WHITE : accent);
		}
	}

	private String syncLabel(SyncEngine.State state) {
		return switch (state) {
			case INITIAL -> getString(R.string.sync_state_initial);
			case OFFLINE -> getString(R.string.sync_state_offline);
			case ERROR -> getString(R.string.sync_state_error);
			default -> null;
		};
	}

	private void updateToolbarSubtitle(SyncEngine engine) {
		SyncEngine.State state = engine == null ? null : engine.state.get();
		String label = state == null ? null : syncLabel(state);
		if (tab != Tab.CHATS && (state == SyncEngine.State.INITIAL || state == SyncEngine.State.IDLE || state == SyncEngine.State.LIVE)) {
			label = null;
		}
		toolbar.setSubtitle(label);
	}

	private String syncStateHint() {
		SyncEngine engine = container().syncEngine();
		SyncEngine.State state = engine == null ? null : engine.state.get();
		if (state == SyncEngine.State.INITIAL || state == SyncEngine.State.OFFLINE || state == SyncEngine.State.ERROR) {
			return syncLabel(state);
		}
		return null;
	}

	private void onSyncState(SyncEngine.State state) {
		SyncEngine engine = container().syncEngine();
		updateToolbarSubtitle(engine);
		rebuild();
		View syncRow = findViewById(R.id.settings_list).findViewWithTag(Screens.SYNC_ROW);
		if (syncRow != null) {
			((TextView) syncRow.findViewById(android.R.id.text2)).setText(Screens.syncStateText(this, engine));
		}
		if (state == SyncEngine.State.LIVE) {
			offerKeyRestore();
			askNotificationPermission();
		}
	}

	private void askNotificationPermission() {
		if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU || container().settings().notificationsAsked()) {
			return;
		}
		container().settings().setNotificationsAsked(true);
		requestPermissions(new String[] {android.Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
	}

	private boolean keyRestoreOffered;

	private void offerKeyRestore() {
		AppContainer container = container();
		if (keyRestoreOffered || !container.takeFreshSignIn()) {
			return;
		}
		keyRestoreOffered = true;
		IdentityActivity.keysNeeded(container, needed -> {
			if (needed && !isFinishing() && !isDestroyed()) {
				startActivity(IdentityActivity.intent(this));
			}
		});
	}

	public record Contact(String userId, String displayName, String avatarUrl, String roomId) {}

	public static List<Contact> contacts(AppContainer container, String selfUserId) {
		Map<String, Contact> people = new LinkedHashMap<>();
		for (String saved : ru.rezvorck.valence.data.SavedContacts.users(container.database())) {
			UserEntity user = container.database().users().get(saved);
			String name = user == null ? null : user.displayName;
			String avatar = user == null ? null : user.avatarUrl;
			people.put(saved, new Contact(saved, RoomPreview.displayName(name, saved), avatar, ru.rezvorck.valence.ui.room.NewChatActivity.directWith(container, selfUserId, saved)));
		}
		for (RoomEntity room : container.database().rooms().all()) {
			if (!room.isDm() || !Membership.JOIN.equals(room.membership)) {
				continue;
			}
			for (RoomMemberEntity member : container.database().roomMembers().ofRoom(room.roomId)) {
				if (member.userId.equals(selfUserId) || !Membership.JOIN.equals(member.membership)) {
					continue;
				}
				UserEntity user = container.database().users().get(member.userId);
				String name = user != null && user.displayName != null ? user.displayName : member.displayName;
				String avatar = user != null && user.avatarUrl != null ? user.avatarUrl : member.avatarUrl;
				Contact known = people.get(member.userId);
				if (known == null || (known.displayName == null && name != null)) {
					people.put(member.userId, new Contact(member.userId, RoomPreview.displayName(name, member.userId), avatar, room.roomId));
				}
			}
		}
		List<Contact> sorted = new ArrayList<>(people.values());
		sorted.sort((a, b) -> a.displayName().compareToIgnoreCase(b.displayName()));
		return sorted;
	}

	private void loadContacts() {
		AppContainer container = container();
		container.executors().db.execute(() -> {
			List<Contact> sorted = contacts(container, selfUserId);
			container.executors().postToMain(() -> {
				contactsAdapter.submit(sorted);
				contactsEmpty.setVisibility(sorted.isEmpty() ? View.VISIBLE : View.GONE);
			});
		});
	}

	private static final int REQUEST_AVATAR = 32;

	private String profileAvatarUrl;

	private void editProfile() {
		findViewById(R.id.profile_name).setOnClickListener(view -> editName());
		findViewById(R.id.profile_id).setOnClickListener(view -> editName());

		findViewById(R.id.profile_avatar).setOnClickListener(view -> {
			if (profileAvatarUrl != null) {
				startActivity(ru.rezvorck.valence.ui.room.ImageViewerActivity.intent(this, profileAvatarUrl, null, ((TextView) findViewById(R.id.profile_name)).getText().toString()));
			} else {
				pickAvatar();
			}
		});
		findViewById(R.id.profile_avatar_badge).setOnClickListener(view -> pickAvatar());
		findViewById(R.id.profile_manage_account).setOnClickListener(view -> manageAccount());
	}

	private void manageAccount() {
		Screens.openAccountManagement(this, container(), null, null);
	}

	private void editName() {
		AppContainer container = container();
		String self = selfUserId;
		View name = findViewById(R.id.profile_name);
		container.executors().db.execute(() -> {
			UserEntity user = self == null ? null : container.database().users().get(self);
			String current = user == null || user.displayName == null ? "" : user.displayName;

			container.executors().postToMain(() -> ru.rezvorck.valence.ui.InlineEdit.start(this, (ViewGroup) name.getParent(), new View[] {name}, this::editName, R.string.profile_name_hint, current, false, 0, new int[] {16, 8, 16, 0}, true, this::saveName));
		});
	}

	private void saveName(String name) {
		AppContainer container = container();
		String self = selfUserId;
		if (self == null || name.isEmpty()) {
			return;
		}
		container.executors().network.execute(() -> {
			try {
				new ru.rezvorck.valence.matrix.api.ProfileApi(container.api()).setDisplayname(self, name);
				updateSelf(container, self, name, null);
			} catch (java.io.IOException | RuntimeException e) {
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void pickAvatar() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("image/*");
		startActivityForResult(intent, REQUEST_AVATAR);
	}

	private void saveAvatar(android.net.Uri uri) {
		AppContainer container = container();
		String self = selfUserId;
		if (self == null) {
			return;
		}
		Logger.i("Profile", "a picture was picked: " + uri);
		container.executors().io.execute(() -> {
			try {
				File file = new File(getCacheDir(), "avatar-" + System.currentTimeMillis());
				String mime = getContentResolver().getType(uri);
				try (java.io.InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(file)) {
					byte[] buffer = new byte[64 * 1024];
					int read;
					while ((read = in.read(buffer)) > 0) {
						out.write(buffer, 0, read);
					}
				}
				String mxc = Json.parse(container.api().upload(ru.rezvorck.valence.matrix.api.MediaApi.uploadPath("avatar"), file, mime == null ? "image/jpeg" : mime).body()).asObject().string("content_uri");
				file.delete();
				Logger.i("Profile", "the avatar was uploaded: " + mxc);
				new ru.rezvorck.valence.matrix.api.ProfileApi(container.api()).setAvatarUrl(self, mxc);
				updateSelf(container, self, null, mxc);
			} catch (java.io.IOException | RuntimeException e) {
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void updateSelf(AppContainer container, String self, String name, String avatar) {
		container.executors().db.execute(() -> {
			UserEntity known = container.database().users().get(self);
			UserEntity user = new UserEntity();
			user.userId = self;
			user.displayName = name != null ? name : known == null ? null : known.displayName;
			user.avatarUrl = avatar != null ? avatar : known == null ? null : known.avatarUrl;
			container.database().users().upsertAll(Collections.singletonList(user));
			container.db().touch("rooms");
			container.executors().postToMain(() -> {
				loadProfile();
				Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
			});
		});
	}

	private static boolean selfProfileRefreshed;

	private void refreshSelfProfile() {
		AppContainer container = container();
		String self = selfUserId;
		if (self == null || selfProfileRefreshed) {
			return;
		}
		selfProfileRefreshed = true;
		container.executors().network.execute(() -> {
			try {
				ru.rezvorck.valence.json.JsonObject profile = new ru.rezvorck.valence.matrix.api.ProfileApi(container.api()).profile(self);
				String name = profile.stringOr("displayname", null);
				String avatar = profile.stringOr("avatar_url", null);
				container.executors().db.execute(() -> {
					ru.rezvorck.valence.sync.SyncReducer.storeUser(container.database(), self, name == null || name.isBlank() ? null : name, avatar == null || avatar.isEmpty() ? null : avatar);
					container.db().touch("rooms", "events");
				});
				Logger.i(TAG, "the own profile is read from the server: " + (name == null ? "no name" : "named") + (avatar == null ? ", no photo" : ", a photo"));
				container.executors().postToMain(this::loadProfile);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the own profile could not be read from the server", e);
			}
		});
	}

	private void loadProfile() {
		AppContainer container = container();
		container.executors().db.execute(() -> {
			UserEntity user = selfUserId == null ? null : container.database().users().get(selfUserId);
			String name = RoomPreview.displayName(user == null ? null : user.displayName, selfUserId);
			container.executors().postToMain(() -> {
				((TextView) findViewById(R.id.profile_name)).setText(name);
				((TextView) findViewById(R.id.profile_id)).setText(selfUserId == null ? "" : selfUserId);
				profileAvatarUrl = user == null ? null : user.avatarUrl;
		((AvatarView) findViewById(R.id.profile_avatar)).bind(images, profileAvatarUrl, name);
			if (user != null && (user.avatarUrl != null || user.displayName != null)) {
				navProfileAvatar.bind(images, user.avatarUrl, name);
				navProfileAvatar.setVisibility(View.VISIBLE);
				navProfileIcon.setVisibility(View.GONE);
			}
			});
		});
	}

	private boolean onMenuItem(MenuItem item) {
		if (item.getItemId() == R.id.action_more) {
			showOverflow(toolbar);
			return true;
		}
		return false;
	}

	private void showOverflow(View anchor) {
		List<Menus.Item> items = new ArrayList<>();
		items.add(new Menus.Item(R.drawable.ic_campaign, getString(R.string.menu_new_channel), () -> startActivity(ru.rezvorck.valence.ui.room.NewGroupActivity.intent(this, ru.rezvorck.valence.ui.room.NewGroupActivity.KIND_CHANNEL))));
		items.add(new Menus.Item(R.drawable.ic_group, getString(R.string.menu_new_group), () -> startActivity(ru.rezvorck.valence.ui.room.NewGroupActivity.intent(this, ru.rezvorck.valence.ui.room.NewGroupActivity.KIND_GROUP))));
		items.add(new Menus.Item(R.drawable.ic_forum, getString(R.string.menu_new_forum), () -> startActivity(ru.rezvorck.valence.ui.room.NewGroupActivity.intent(this, ru.rezvorck.valence.ui.room.NewGroupActivity.KIND_FORUM))));
		items.add(new Menus.Item(R.drawable.ic_chat, getString(R.string.menu_new_room), () -> startActivity(ru.rezvorck.valence.ui.room.NewGroupActivity.intent(this, ru.rezvorck.valence.ui.room.NewGroupActivity.KIND_ROOM))));
		Menus.dropdown(this, anchor, items);
	}

	private void confirmSignOut() {
		Session session = container().sessions().get();
		new AlertDialog.Builder(this)
				.setMessage(getString(R.string.sign_out_confirm, session != null ? session.userId() : ""))
				.setPositiveButton(R.string.action_sign_out, (dialog, which) -> Screens.signOut(this, container(), () -> { }))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private String roomTitleFast(RoomEntity room) {
		RoomRow row = adapter.rowOf(room.roomId);
		return row != null ? row.info.name() : room.name != null ? room.name : room.canonicalAlias != null ? room.canonicalAlias : room.roomId;
	}

	private final class RoomActions implements RoomListAdapter.Listener {
		@Override
		public void onClick(RoomRow row) {
			Snapshot current = snapshot.get() != null ? snapshot.get() : lastSnapshot;
			boolean byMessage = !SearchText.normalize(query).isEmpty() && current != null && (current.matched().contains(row.room.roomId) || serverMatched.contains(row.room.roomId));

			startActivity(RoomActivity.intent(MainActivity.this, row.room.roomId, byMessage ? query : null));
			if (!SearchText.normalize(query).isEmpty()) {
				clearSearchOnResume = true;
			}
		}

		@Override
		public boolean onLongClick(RoomRow row) {
			if (Membership.INVITE.equals(row.room.membership)) {
				new AlertDialog.Builder(MainActivity.this)
						.setTitle(row.info.name())
						.setItems(new String[] { getString(R.string.invite_accept), getString(R.string.room_decline) }, (dialog, which) -> {
							if (which == 0) {
								accept(row.room);
							} else {
								decline(row.room);
							}
						})
						.show();
				return true;
			}
			if (!Membership.JOIN.equals(row.room.membership)) {
				return false;
			}
			showRoomMenu(row.room, row.muted);
			return true;
		}
	}

	private void decline(RoomEntity room) {
		if (roomApi == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				roomApi.leave(room.roomId);
				roomApi.forget(room.roomId);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "decline failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void accept(RoomEntity room) {
		if (roomApi == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				roomApi.join(room.roomId);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "accept failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void showRoomMenu(RoomEntity room, boolean muted) {
		String title = roomTitleFast(room);
		String[] items = {
				getString(room.isFavorite ? R.string.room_action_unfavourite : R.string.room_action_favourite),
				getString(muted ? R.string.room_action_unmute : R.string.room_action_mute),
				getString(R.string.room_action_leave),
		};
		new AlertDialog.Builder(this)
				.setTitle(title)
				.setItems(items, (dialog, which) -> {
					if (which == 0) {
						setTag(room, RoomApi.TAG_FAVOURITE, !room.isFavorite);
					} else if (which == 1) {
						ru.rezvorck.valence.ui.RoomNotifications.toggleMute(this, container(), room);
					} else {
						confirmLeave(room, title);
					}
				})
				.show();
	}

	private void setTag(RoomEntity room, String tag, boolean enabled) {
		if (roomApi == null || selfUserId == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				JsonObject tags = container.executors().db.submit(() -> {
					RoomAccountDataEntity stored = container.database().roomAccountData().get(room.roomId, "m.tag");
					try {
						return stored == null ? Json.object() : Json.parse(stored.content).asObject().objectOr("tags", Json.object());
					} catch (JsonParseException e) {
						return Json.object();
					}
				}).get();
				JsonObject updated = Json.object();
				for (String key : tags.keys()) {
					if (!key.equals(tag)) {
						updated.put(key, tags.get(key));
					}
				}
				if (enabled) {
					updated.put(tag, Json.object().put("order", "0.5"));
				}
				roomApi.setTags(selfUserId, room.roomId, updated);
			} catch (Exception e) {
				Logger.w(TAG, "tag update failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void confirmLeave(RoomEntity room, String title) {
		new AlertDialog.Builder(this)
				.setMessage(getString(R.string.leave_confirm, title))
				.setPositiveButton(R.string.room_action_leave, (dialog, which) -> {
					if (roomApi == null) {
						return;
					}
					AppContainer container = container();
					container.executors().network.execute(() -> {
						try {
							roomApi.leave(room.roomId);
							try {
								roomApi.forget(room.roomId);
							} catch (IOException | RuntimeException e) {
								Logger.w(TAG, "forget failed (harmless)", e);
							}
							container.executors().db.execute(() -> {
								container.database().rooms().delete(room.roomId);
								container.db().touch("rooms");
							});
						} catch (IOException | RuntimeException e) {
							Logger.w(TAG, "leave failed", e);
							container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
						}
					});
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	static final class RoomListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		interface Listener {
			void onClick(RoomRow row);

			boolean onLongClick(RoomRow row);
		}

		private static final int TYPE_HEADER = 0;
		private static final int TYPE_ROOM = 1;

		private final Listener listener;
		ImageLoader images;
		private List<Row> rows = Collections.emptyList();

		RoomRow rowOf(String roomId) {
			for (Row row : rows) {
				if (row instanceof RoomRow roomRow && roomRow.room.roomId.equals(roomId)) {
					return roomRow;
				}
			}
			return null;
		}

		RoomListAdapter(Listener listener) {
			this.listener = listener;
		}

		void submitRows(List<Row> next) {
			rows = next;
			notifyDataSetChanged();
		}

		@Override
		public int getItemViewType(int position) {
			return rows.get(position) instanceof HeaderRow ? TYPE_HEADER : TYPE_ROOM;
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			LayoutInflater inflater = LayoutInflater.from(parent.getContext());
			if (viewType == TYPE_HEADER) {
				return new HeaderHolder(inflater.inflate(R.layout.item_header, parent, false));
			}
			return new RoomHolder(inflater.inflate(R.layout.item_room, parent, false));
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
			Row row = rows.get(position);
			if (holder instanceof HeaderHolder header && row instanceof HeaderRow headerRow) {
				header.title.setText(headerRow.titleRes);
			} else if (holder instanceof RoomHolder roomHolder && row instanceof RoomRow roomRow) {
				bindRoom(roomHolder, roomRow);
			}
		}

		private void bindRoom(RoomHolder holder, RoomRow row) {
			Context context = holder.itemView.getContext();
			RoomEntity room = row.room;
			String title = row.info.name();
			holder.title.setText(title);
			holder.avatar.bind(images, row.info.avatarUrl(), title);

			int accent = Screens.accentColor(context);
			int secondary = Screens.textColorSecondary(context);
			boolean unread = room.notificationCount > 0 || room.highlightCount > 0;
			boolean invite = Membership.INVITE.equals(room.membership);
			holder.title.setTypeface(null, unread || invite ? Typeface.BOLD : Typeface.NORMAL);
			holder.time.setText(Screens.time(row.timestamp));

			holder.pin.setVisibility(room.isFavorite ? View.VISIBLE : View.GONE);
			holder.pin.setImageTintList(android.content.res.ColorStateList.valueOf(unread ? accent : secondary));
			android.view.ViewGroup.MarginLayoutParams timeMargins = (android.view.ViewGroup.MarginLayoutParams) holder.time.getLayoutParams();
			timeMargins.setMarginStart(ru.rezvorck.valence.ui.Screens.dp(context, room.isFavorite ? 4 : 8));
			holder.time.setLayoutParams(timeMargins);
			holder.muted.setVisibility(row.muted || row.mentions ? View.VISIBLE : View.GONE);
			boolean mentionsOnly = row.mentions && !row.muted;
			((android.widget.ImageView) holder.muted).setImageResource(mentionsOnly ? R.drawable.ic_mentions : R.drawable.ic_muted);
			holder.muted.setContentDescription(holder.itemView.getContext().getString(mentionsOnly ? R.string.room_mentions_only : R.string.room_muted));
			holder.time.setTextColor(unread ? accent : secondary);

			if (row.typingUser != null) {
				holder.preview.setText(row.typingMany ? context.getString(R.string.typing_many) : context.getString(R.string.typing_one, row.typingUser));
				holder.preview.setTextColor(accent);
			} else {
				String preview = row.preview == null ? context.getString(R.string.preview_none) : row.preview;

				holder.preview.setText(row.mine ? preview : colouredSender(preview, accent));
				holder.preview.setTextColor(secondary);
			}

			if (invite || unread) {
				holder.badge.setVisibility(View.VISIBLE);
				holder.badge.setText(invite ? "?" : String.valueOf(room.notificationCount));
				holder.badge.setBackgroundResource(room.highlightCount > 0 || invite ? R.drawable.bg_badge_highlight : R.drawable.bg_badge);
			} else {
				holder.badge.setVisibility(View.GONE);
			}

			holder.itemView.setOnClickListener(view -> listener.onClick(row));
			holder.itemView.setOnLongClickListener(view -> listener.onLongClick(row));
		}

		private static CharSequence colouredSender(String preview, int accent) {
			int colon = preview.indexOf(": ");
			if (colon <= 0 || colon > 40) {
				return preview;
			}
			SpannableString spans = new SpannableString(preview);
			spans.setSpan(new ForegroundColorSpan(accent), 0, colon, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			spans.setSpan(new StyleSpan(Typeface.BOLD), 0, colon, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			return spans;
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}

		static final class HeaderHolder extends RecyclerView.ViewHolder {
			final TextView title;

			HeaderHolder(View itemView) {
				super(itemView);
				title = itemView.findViewById(android.R.id.text1);
			}
		}

		static final class RoomHolder extends RecyclerView.ViewHolder {
			final AvatarView avatar;
			final TextView title;
			final TextView preview;
			final TextView time;
			final ImageView pin;
			final android.view.View muted;
			final TextView badge;

			RoomHolder(View itemView) {
				super(itemView);
				avatar = itemView.findViewById(R.id.avatar);
				title = itemView.findViewById(android.R.id.text1);
				preview = itemView.findViewById(android.R.id.text2);
				time = itemView.findViewById(R.id.time);
				pin = itemView.findViewById(R.id.pin);
				muted = itemView.findViewById(R.id.muted);
				badge = itemView.findViewById(R.id.badge);
			}
		}
	}

	final class ContactsAdapter extends RecyclerView.Adapter<ContactsAdapter.Holder> {
		ImageLoader images;
		private List<Contact> items = Collections.emptyList();

		void submit(List<Contact> next) {
			items = next;
			notifyDataSetChanged();
		}

		@NonNull
		@Override
		public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_contact, parent, false));
		}

		@Override
		public void onBindViewHolder(@NonNull Holder holder, int position) {
			Contact contact = items.get(position);
			holder.name.setText(contact.displayName());
			holder.id.setText(contact.userId());
			holder.avatar.bind(images, contact.avatarUrl(), contact.displayName());
			holder.itemView.setOnClickListener(view -> ru.rezvorck.valence.ui.security.UserProfileActivity.open(MainActivity.this, contact.userId()));
		}

		@Override
		public int getItemCount() {
			return items.size();
		}

		final class Holder extends RecyclerView.ViewHolder {
			final AvatarView avatar;
			final TextView name;
			final TextView id;

			Holder(View itemView) {
				super(itemView);
				avatar = itemView.findViewById(R.id.avatar);
				name = itemView.findViewById(android.R.id.text1);
				id = itemView.findViewById(android.R.id.text2);
			}
		}
	}
}
