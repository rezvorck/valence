package ru.rezvorck.valence.ui.room;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.matrix.model.PowerLevels;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.RoomNotifications;
import ru.rezvorck.valence.ui.home.MainActivity;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.security.MembersActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public class RoomSettingsActivity extends BaseActivity {
	private static final String TAG = "Room";
	private static final String EXTRA_ROOM = "room";
	private static final int REQUEST_AVATAR = 1;

	private static final String[] VISIBILITIES = {"shared", "invited", "joined", "world_readable"};
	private static final int[] VISIBILITY_NAMES = {R.string.history_shared, R.string.history_invited, R.string.history_joined, R.string.history_world_readable};

	private String roomId;

	private String selfUserId;

	private volatile String creator;

	private boolean switching;

	private volatile String forum;
	private RoomEntity room;
	private RoomApi rooms;
	private ImageLoader images;
	private AvatarView avatar;

	private volatile String avatarUrl;
	private JsonObject powerLevels;

	private volatile List<String> forumsIn = new ArrayList<>();

	public static Intent intent(Context context, String roomId) {
		return new Intent(context, RoomSettingsActivity.class).putExtra(EXTRA_ROOM, roomId);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_room_settings);
		header(R.string.room_settings_title);
		AppContainer container = container();
		roomId = getIntent().getStringExtra(EXTRA_ROOM);
		selfUserId = container.sessions().get() == null ? null : container.sessions().get().userId();
		rooms = container.api() == null ? null : new RoomApi(container.api());
		images = new ImageLoader(this, container.executors(), container.api());
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		avatar = findViewById(R.id.avatar);

		avatar.setOnClickListener(view -> {
			if (avatarUrl != null) {
				startActivity(ImageViewerActivity.intent(this, avatarUrl, null, room == null || room.name == null ? roomId : room.name));
			}
		});

		findViewById(R.id.avatar_badge).setOnClickListener(view -> require("m.room.avatar", this::pickAvatar));

		int[][] icons = {
				{R.id.name_row, R.drawable.ic_edit_outline}, {R.id.topic_row, R.drawable.ic_info}, {R.id.address_row, R.drawable.ic_format_link},
				{R.id.access_row, R.drawable.ic_lock}, {R.id.directory_row, R.drawable.ic_campaign}, {R.id.share_row, R.drawable.ic_share},
				{R.id.pinned_row, R.drawable.ic_pin_outline}, {R.id.notifications_row, R.drawable.ic_notifications}, {R.id.encryption_row, R.drawable.ic_key},
				{R.id.history_row, R.drawable.ic_history}, {R.id.members_row, R.drawable.ic_group}, {R.id.rights_row, R.drawable.ic_shield},
				{R.id.space_rooms_row, R.drawable.ic_forum}, {R.id.in_forums_row, R.drawable.ic_forum}, {R.id.type_row, R.drawable.ic_info},
				{R.id.id_row, R.drawable.ic_info}, {R.id.version_row, R.drawable.ic_info}, {R.id.creator_row, R.drawable.ic_profile},
				{R.id.created_row, R.drawable.ic_clock}, {R.id.algorithm_row, R.drawable.ic_key}, {R.id.aliases_row, R.drawable.ic_format_link},
				{R.id.predecessor_row, R.drawable.ic_history}, {R.id.replaced_row, R.drawable.ic_history}, {R.id.acl_row, R.drawable.ic_lock},
				{R.id.retention_row, R.drawable.ic_database}, {R.id.leave_row, R.drawable.ic_logout},
				{R.id.favourite_switch, R.drawable.ic_star_outline}, {R.id.direct_switch, R.drawable.ic_chat}, {R.id.guest_switch, R.drawable.ic_group}, {R.id.channel_switch, R.drawable.ic_campaign}};
		for (int[] pair : icons) {
			Screens.icon(findViewById(pair[0]), pair[1]);
		}

		row(R.id.name_row, R.string.room_name, () -> require("m.room.name", () -> editInline(R.id.name_row, R.string.room_name_hint, room == null ? "" : room.name, false, 0, text -> putState("m.room.name", Json.object().put("name", text), R.string.profile_saved))));
		row(R.id.topic_row, R.string.room_topic, () -> require("m.room.topic", () -> editInline(R.id.topic_row, R.string.room_topic_hint, room == null ? "" : room.topic, true, 0, text -> putState("m.room.topic", Json.object().put("topic", text), R.string.profile_saved))));

		row(R.id.address_row, R.string.room_address, () -> require("m.room.canonical_alias", this::pickAddress));

		row(R.id.access_row, R.string.room_access, () -> require("m.room.join_rules", this::pickAccess));

		row(R.id.directory_row, R.string.room_directory_row, () -> require("m.room.canonical_alias", this::toggleDirectory));
		row(R.id.share_row, R.string.room_share, this::share);
		row(R.id.pinned_row, R.string.pinned_title, () -> startActivity(PinnedActivity.intent(this, roomId)));

		row(R.id.notifications_row, R.string.notify_title, () -> RoomNotifications.pick(this, container, room == null ? RoomEntity.create(roomId) : room));
		switchRow(R.id.favourite_switch, R.string.room_favourite_switch, 0, checked -> {
			container.executors().network.execute(() -> {
				try {
					RoomNotifications.setTag(container, roomId, RoomApi.TAG_FAVOURITE, checked);
					Logger.i(TAG, "the room " + roomId + " is " + (checked ? "a favourite now" : "no favourite now"));
				} catch (Exception e) {
					Logger.w(TAG, "the favourite could not be changed", e);
					container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
				}
			});
		}, null);
		switchRow(R.id.direct_switch, R.string.new_group_direct, R.string.room_direct_help, checked -> setDirect(checked), null);

		row(R.id.encryption_row, R.string.room_encryption, () -> require("m.room.encryption", this::pickEncryption));
		row(R.id.history_row, R.string.room_history, () -> require("m.room.history_visibility", this::pickVisibility));
		switchRow(R.id.guest_switch, R.string.room_guests_switch, R.string.room_guests_help, checked -> require("m.room.guest_access", () -> putState("m.room.guest_access", Json.object().put("guest_access", checked ? "can_join" : "forbidden"), checked ? R.string.room_guests_on : R.string.room_guests_off)), null);
		switchRow(R.id.channel_switch, R.string.channel, R.string.channel_help, checked -> require("m.room.power_levels", () -> setChannel(checked)), null);

		row(R.id.members_row, R.string.room_action_members, () -> startActivity(MembersActivity.intent(this, roomId)));
		row(R.id.rights_row, R.string.room_rights_row, () -> startActivity(RolesActivity.intent(this, roomId)));

		row(R.id.space_rooms_row, R.string.space_rooms_row, () -> require("m.space.child", () -> startActivity(SpaceRoomsActivity.intent(this, roomId))));
		row(R.id.in_forums_row, R.string.room_in_forums_row, this::pickForums);

		row(R.id.type_row, R.string.room_type_row, () -> copyRow(R.id.type_row));
		row(R.id.id_row, R.string.room_id_row, () -> copyRow(R.id.id_row));
		row(R.id.version_row, R.string.room_version_row, () -> copyRow(R.id.version_row));
		row(R.id.creator_row, R.string.room_creator_row, () -> copyRow(R.id.creator_row));
		row(R.id.created_row, R.string.room_created_row, () -> copyRow(R.id.created_row));
		row(R.id.algorithm_row, R.string.room_algorithm_row, () -> copyRow(R.id.algorithm_row));
		row(R.id.aliases_row, R.string.room_aliases_row, () -> copyRow(R.id.aliases_row));
		row(R.id.predecessor_row, R.string.room_predecessor_row, () -> copyRow(R.id.predecessor_row));
		row(R.id.replaced_row, R.string.room_replaced_row, () -> copyRow(R.id.replaced_row));
		row(R.id.acl_row, R.string.room_acl_row, () -> copyRow(R.id.acl_row));
		row(R.id.retention_row, R.string.room_retention_row, () -> copyRow(R.id.retention_row));
		View leave = findViewById(R.id.leave_row);
		((TextView) leave.findViewById(android.R.id.text1)).setText(R.string.room_action_leave);
		((TextView) leave.findViewById(android.R.id.text1)).setTextColor(getColor(R.color.error));
		leave.setOnClickListener(view -> confirmLeave());
		load();

		watcher = tick -> load();
		container().db().watch("rooms").observe(watcher);
	}

	private volatile String predecessor;

	private volatile String replacement;
	private volatile JsonObject accessRules;
	private volatile Long retentionMs;
	private volatile int pinned;
	private volatile List<String> aliases = new ArrayList<>();
	private volatile String algorithm;
	private volatile JsonObject creation;
	private volatile long createdAt;
	private volatile String guestAccess;

	private ru.rezvorck.valence.util.Live.Observer<Long> watcher;

	@Override
	protected void onDestroy() {
		if (watcher != null) {
			ValenceApp.container(this).db().watch("rooms").removeObserver(watcher);
		}
		super.onDestroy();
	}

	@Override
	protected void onResume() {
		super.onResume();
		readNotifications();
	}

	private void load() {
		AppContainer container = container();
		container.executors().db.execute(() -> {
			RoomEntity entity = roomId == null ? null : container.database().rooms().get(roomId);
			room = entity;

			RoomPreview.Title info = entity == null ? null : RoomPreview.title(entity, container.database().roomMembers().ofRoom(roomId), selfUserId);
			String title = info == null ? "" : info.name();
			String topic = entity == null || entity.topic == null ? "" : entity.topic;
			String avatarUrl = info == null ? null : info.avatarUrl();
			boolean encrypted = entity != null && entity.isEncrypted;
			String visibility = entity == null || entity.historyVisibility == null ? "shared" : entity.historyVisibility;
			boolean isSpace = entity != null && "m.space".equals(entity.roomType);
			String joinRule = entity == null ? null : entity.joinRule;
			int children = isSpace ? SpaceRoomsActivity.childrenOf(container, roomId).size() : 0;
			String parent = isSpace ? null : SpaceRoomsActivity.parentForum(container, roomId);

			Map<String, EventEntity> latest = new LinkedHashMap<>();
			for (EventEntity event : container.database().events().stateEvents(roomId)) {
				if (event.stateKey != null && !event.redacted) {
					latest.put(event.type + "\n" + event.stateKey, event);
				}
			}
			JsonObject created = null;
			long createdTs = 0;
			String algo = null;
			List<String> addresses = new ArrayList<>();
			int pins = 0;
			JsonObject rules = null;
			Long retention = null;
			String guests = "forbidden";
			List<String> parents = new ArrayList<>();
			String who = null;
			for (EventEntity event : latest.values()) {
				JsonObject content;
				try {
					content = Json.parse(event.content).asObject();
				} catch (RuntimeException e) {
					continue;
				}
				switch (event.type) {
					case "m.room.create" -> {
						if (event.stateKey.isEmpty()) {
							created = content;
							createdTs = event.originServerTs;

							who = event.sender != null ? event.sender : content.stringOr("creator", null);
						}
					}
					case "m.room.encryption" -> algo = content.stringOr("algorithm", null);
					case "m.room.aliases" -> addresses.addAll(content.arrayOr("aliases", Json.array()).strings());
					case "m.room.pinned_events" -> pins = content.arrayOr("pinned", Json.array()).size();
					case "m.room.server_acl" -> {
						if (event.stateKey.isEmpty()) {
							rules = content;
						}
					}
					case "m.room.retention" -> retention = content.longOr("max_lifetime", null);
					case "m.room.guest_access" -> guests = content.stringOr("guest_access", "forbidden");
					case "m.room.space.parent" -> {
						if (content.has("via")) {
							parents.add(event.stateKey);
						}
					}
					default -> {}
				}
			}

			List<String> forumNames = new ArrayList<>();
			for (String id : parents) {
				RoomEntity forumRoom = container.database().rooms().get(id);
				if (forumRoom == null) {
					forumNames.add(id);
					continue;
				}
				RoomPreview.Title name = RoomPreview.title(forumRoom, container.database().roomMembers().ofRoom(id), selfUserId);
				forumNames.add(name == null ? id : name.name());
			}
			JsonObject creationContent = created;
			long createdAtValue = createdTs;
			String algorithmValue = algo;
			List<String> aliasesValue = addresses;
			int pinnedValue = pins;
			JsonObject rulesValue = rules;
			Long retentionValue = retention;
			String guestsValue = guests;
			List<String> parentsValue = parents;
			String previous = created == null || created.objectOr("predecessor", null) == null ? null : created.objectOr("predecessor", null).stringOr("room_id", null);
			String replacedBy = null;
			if (entity != null && entity.tombstone != null) {
				try {
					replacedBy = Json.parse(entity.tombstone).asObject().stringOr("replacement_room", null);
				} catch (RuntimeException e) {
					Logger.w(TAG, "the room's tombstone is unreadable", e);
				}
			}
			String replacedByValue = replacedBy;
			final String creatorFromState = who;
			container.executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				if (creatorFromState != null && creator == null) {
					creator = creatorFromState;
					value(R.id.creator_row, creatorFromState);
					if (powerLevels != null) {
						applyRights();
					}
				}
				creation = creationContent;
				createdAt = createdAtValue;
				algorithm = algorithmValue;
				aliases = aliasesValue;
				pinned = pinnedValue;
				accessRules = rulesValue;
				retentionMs = retentionValue;
				guestAccess = guestsValue;
				forumsIn = parentsValue;
				predecessor = previous;
				replacement = replacedByValue;
				forum = parent;
				((TextView) findViewById(R.id.title)).setText(title);
				RoomSettingsActivity.this.avatarUrl = avatarUrl;
				avatar.bind(images, avatarUrl, title);
				value(R.id.members_row, entity == null || entity.joinedCount <= 0 ? "" : getResources().getQuantityString(R.plurals.room_members_count, entity.joinedCount, entity.joinedCount));
				value(R.id.name_row, entity == null || entity.name == null ? getString(R.string.room_name_none) : entity.name);
				value(R.id.topic_row, topic.isEmpty() ? getString(R.string.room_topic_none) : topic);
				value(R.id.address_row, entity == null || entity.canonicalAlias == null ? getString(R.string.room_no_address) : entity.canonicalAlias);
				value(R.id.access_row, getString(accessLabel(joinRule)));

				value(R.id.encryption_row, getString(encrypted ? R.string.encryption_on : R.string.encryption_off));
				value(R.id.history_row, getString(nameOf(visibility)));
				value(R.id.space_rooms_row, getResources().getQuantityString(R.plurals.space_rooms_count, children, children));
				findViewById(R.id.space_rooms_row).setVisibility(isSpace ? View.VISIBLE : View.GONE);
				findViewById(R.id.in_forums_row).setVisibility(isSpace ? View.GONE : View.VISIBLE);
				value(R.id.in_forums_row, forumsIn.isEmpty() ? getString(R.string.room_value_none) : String.join(", ", forumNames));
				value(R.id.pinned_row, pinned == 0 ? getString(R.string.room_value_none) : String.valueOf(pinned));
				switching = true;
				((android.widget.Switch) findViewById(R.id.favourite_switch).findViewById(R.id.switch_view)).setChecked(entity != null && entity.isFavorite);
				((android.widget.Switch) findViewById(R.id.direct_switch).findViewById(R.id.switch_view)).setChecked(entity != null && entity.isDirect);
				((android.widget.Switch) findViewById(R.id.guest_switch).findViewById(R.id.switch_view)).setChecked("can_join".equals(guestAccess));
				switching = false;

				value(R.id.type_row, getString(isSpace ? R.string.room_directory_yes : R.string.room_value_none));
				value(R.id.id_row, roomId == null ? "" : roomId);
				findViewById(R.id.version_row).setVisibility(creation == null ? View.GONE : View.VISIBLE);
				value(R.id.version_row, creation == null ? "" : creation.stringOr("room_version", "1"));
				findViewById(R.id.created_row).setVisibility(createdAt <= 0 ? View.GONE : View.VISIBLE);
				value(R.id.created_row, createdAt <= 0 ? "" : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(createdAt)));
				findViewById(R.id.algorithm_row).setVisibility(algorithm == null ? View.GONE : View.VISIBLE);
				value(R.id.algorithm_row, algorithm == null ? "" : algorithm);
				findViewById(R.id.aliases_row).setVisibility(aliases.isEmpty() ? View.GONE : View.VISIBLE);
				value(R.id.aliases_row, String.join(", ", aliases));
				findViewById(R.id.predecessor_row).setVisibility(predecessor == null ? View.GONE : View.VISIBLE);
				value(R.id.predecessor_row, predecessor == null ? "" : predecessor);
				boolean replaced = replacement != null && !replacement.isEmpty();
				findViewById(R.id.replaced_row).setVisibility(replaced ? View.VISIBLE : View.GONE);
				value(R.id.replaced_row, replaced ? replacement : "");
				findViewById(R.id.acl_row).setVisibility(accessRules == null ? View.GONE : View.VISIBLE);
				value(R.id.acl_row, accessRules == null ? "" : getString(R.string.room_acl_count, accessRules.arrayOr("deny", Json.array()).size()));
				findViewById(R.id.retention_row).setVisibility(retentionMs == null || retentionMs <= 0 ? View.GONE : View.VISIBLE);
				value(R.id.retention_row, retentionMs == null || retentionMs <= 0 ? "" : getString(R.string.room_retention_days, retentionMs / 86400000L));
				if (entity != null && entity.historyVisibility != null) {
					room = entity;
				}
			});
		});
		container.executors().network.execute(() -> {
			try {
				powerLevels = rooms.powerLevels(roomId);
				if (creator == null && creation == null) {
					try {
						creator = rooms.creator(roomId);
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the room's create event could not be read", e);
					}
				}
				final String creatorId = creator;
				String listing = null;
				try {
					listing = rooms.directoryVisibility(roomId);
				} catch (IOException | RuntimeException e) {
					Logger.i(TAG, "the directory listing of the room is not readable (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ")");
				}
				long eventsDefault = powerLevels.longOr("events_default", 0L);
				final boolean channel = eventsDefault >= 50;
				final String listed = listing;
				container.executors().postToMain(() -> {
					if (isDestroyed() || isFinishing()) {
						return;
					}
					switching = true;
					((android.widget.Switch) findViewById(R.id.channel_switch).findViewById(R.id.switch_view)).setChecked(channel);
					switching = false;
					value(R.id.creator_row, creatorId == null ? (creation == null ? "" : creation.stringOr("creator", "")) : creatorId);
					findViewById(R.id.directory_row).setVisibility(listed == null ? View.GONE : View.VISIBLE);
					value(R.id.directory_row, getString("public".equals(listed) ? R.string.room_directory_yes : R.string.room_value_none));
					applyRights();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the power levels could not be read", e);
			}
		});
	}

	private static int accessLabel(String joinRule) {
		if ("public".equals(joinRule)) {
			return R.string.room_access_public;
		}
		if ("restricted".equals(joinRule)) {
			return R.string.room_access_forum;
		}
		if ("knock".equals(joinRule)) {
			return R.string.room_access_knock;
		}
		if ("knock_restricted".equals(joinRule)) {
			return R.string.room_access_knock_restricted;
		}
		return R.string.room_access_private;
	}

	private void readNotifications() {
		AppContainer container = container();
		if (container.api() == null || roomId == null) {
			return;
		}
		RoomNotifications.read(this, container, room == null ? RoomEntity.create(roomId) : room, mode -> value(R.id.notifications_row, getString(RoomNotifications.label(mode))), true);
	}

	private final java.util.Map<Integer, Runnable> taps = new java.util.HashMap<>();

	private void row(int id, int titleRes, Runnable onClick) {
		View view = findViewById(id);
		taps.put(id, onClick);
		((TextView) view.findViewById(android.R.id.text1)).setText(titleRes);
		view.setOnClickListener(v -> {
			if (onClick != null) {
				onClick.run();
			}
		});
		if (onClick == null) {
			view.setBackgroundColor(android.graphics.Color.TRANSPARENT);
		}
	}

	private void switchRow(int id, int titleRes, int helpRes, java.util.function.Consumer<Boolean> onChange, Runnable onTap) {
		View view = findViewById(id);
		((TextView) view.findViewById(android.R.id.text1)).setText(titleRes);
		TextView help = view.findViewById(android.R.id.text2);
		if (helpRes != 0) {
			help.setText(helpRes);
		} else {
			help.setVisibility(View.GONE);
		}
		((android.widget.Switch) view.findViewById(R.id.switch_view)).setOnCheckedChangeListener((button, checked) -> {
			if (switching) {
				return;
			}
			onChange.accept(checked);
		});
	}

	private void value(int id, String text) {
		((TextView) findViewById(id).findViewById(android.R.id.text2)).setText(text);
	}

	private boolean may(String eventType) {
		return powerLevels == null || PowerLevels.level(powerLevels, creator, selfUserId) >= PowerLevels.sendLevel(powerLevels, eventType, true);
	}

	private void require(String eventType, Runnable action) {
		if (may(eventType)) {
			action.run();
			return;
		}
		long needed = PowerLevels.sendLevel(powerLevels, eventType, true);
		Toast.makeText(this, needed > PowerLevels.MODERATOR ? R.string.rights_need_admin : R.string.rights_need_moderator, Toast.LENGTH_SHORT).show();
	}

	private void applyRights() {
		gated(R.id.name_row, "m.room.name");
		gated(R.id.topic_row, "m.room.topic");
		gated(R.id.address_row, "m.room.canonical_alias");
		gated(R.id.access_row, "m.room.join_rules");
		gated(R.id.directory_row, "m.room.canonical_alias");
		gated(R.id.encryption_row, "m.room.encryption");
		gated(R.id.history_row, "m.room.history_visibility");
		gated(R.id.space_rooms_row, "m.space.child");
		gated(R.id.in_forums_row, "m.space.parent");

		findViewById(R.id.avatar_badge).setVisibility(may("m.room.avatar") ? View.VISIBLE : View.GONE);
		boolean guests = may("m.room.guest_access");
		findViewById(R.id.guest_switch).setAlpha(guests ? 1f : 0.45f);
		((android.widget.Switch) findViewById(R.id.guest_switch).findViewById(R.id.switch_view)).setEnabled(guests);
		boolean levels = may("m.room.power_levels");
		findViewById(R.id.channel_switch).setAlpha(levels ? 1f : 0.45f);
		((android.widget.Switch) findViewById(R.id.channel_switch).findViewById(R.id.switch_view)).setEnabled(levels);
	}

	private void gated(int id, String eventType) {
		View view = findViewById(id);
		boolean allowed = may(eventType);
		view.setEnabled(allowed);
		view.setAlpha(allowed ? 1f : 0.45f);
	}

	private void pickAddress() {
		if (rooms == null) {
			return;
		}
		String current = "";
		if (room != null && room.canonicalAlias != null && room.canonicalAlias.startsWith("#")) {
			int colon = room.canonicalAlias.indexOf(':');
			current = room.canonicalAlias.substring(1, colon < 0 ? room.canonicalAlias.length() : colon);
		}
		editInline(R.id.address_row, R.string.group_address_hint, current, false, android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI, text -> publishAddress(RoomApi.suggestAddress(text)));
	}

	private void publishAddress(String local) {
		if (local.isEmpty()) {
			Toast.makeText(this, R.string.room_no_address, Toast.LENGTH_SHORT).show();
			return;
		}
		AppContainer container = container();
		String alias = RoomApi.address(local, selfUserId);
		container.executors().network.execute(() -> {
			try {
				rooms.setAlias(alias, roomId);
				rooms.setState(roomId, "m.room.canonical_alias", "", Json.object().put("alias", alias));
				Logger.i(TAG, "the room's address is set (" + alias.length() + " chars)");
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_address_saved, alias), Toast.LENGTH_SHORT).show());
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the room's address could not be published", e);
				boolean taken = e instanceof ru.rezvorck.valence.net.ApiException api && "M_ROOM_IN_USE".equals(api.errcode);
				container.executors().postToMain(() -> Toast.makeText(this, taken ? getString(R.string.group_address_taken) : getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	private void pickAccess() {
		boolean open = room != null && "public".equals(room.joinRule);
		boolean restricted = room != null && "restricted".equals(room.joinRule);
		if (forum != null) {
			String[] items = {getString(R.string.room_access_public), getString(R.string.room_access_forum), getString(R.string.room_access_private)};
			new android.app.AlertDialog.Builder(this)
					.setTitle(R.string.room_access)
					.setSingleChoiceItems(items, open ? 0 : restricted ? 1 : 2, (dialog, which) -> {
						dialog.dismiss();
						if ((which == 0 && !open) || (which == 1 && !restricted) || (which == 2 && (open || restricted))) {
							setAccess(which);
						}
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
			return;
		}
		String[] items = {getString(R.string.room_access_public), getString(R.string.room_access_private)};
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.room_access)
				.setSingleChoiceItems(items, open ? 0 : 1, (dialog, which) -> {
					dialog.dismiss();
					if ((which == 0) != open) {
						setAccess(which == 0 ? ACCESS_PUBLIC : ACCESS_INVITE);
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static final int ACCESS_PUBLIC = 0;
	private static final int ACCESS_FORUM = 1;
	private static final int ACCESS_INVITE = 2;

	private void setAccess(int which) {
		AppContainer container = container();
		String parent = forum;
		container.executors().network.execute(() -> {
			try {
				RoomApi rooms = new RoomApi(container.api());
				if (which == ACCESS_PUBLIC) {
					rooms.setState(roomId, "m.room.join_rules", "", Json.object().put("join_rule", "public"));
					try {
						rooms.setDirectoryVisibility(roomId, "public");
					} catch (ru.rezvorck.valence.net.ApiException e) {
						Logger.i(TAG, "the room is public, the directory refused: " + e.getMessage());
						final Exception refused = e;
						container.executors().postToMain(() -> Toast.makeText(this, publishFailure(refused, room), Toast.LENGTH_LONG).show());
					}
				} else if (which == ACCESS_FORUM && parent != null) {
					rooms.setDirectoryVisibility(roomId, "private");
					rooms.setState(roomId, "m.room.join_rules", "", Json.object().put("join_rule", "restricted").put("allow", Json.array().add(Json.object().put("type", "m.room_membership").put("room_id", parent))));
				} else {
					rooms.setDirectoryVisibility(roomId, "private");
					rooms.setState(roomId, "m.room.join_rules", "", Json.object().put("join_rule", "invite"));
				}
				Logger.i(TAG, which == ACCESS_PUBLIC ? "the room is public now" : which == ACCESS_FORUM ? "the room is open to the forum's members now" : "the room is private now");
				container.executors().postToMain(this::load);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the access of the room could not be changed", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	private void toggleDirectory() {
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				RoomApi api = new RoomApi(container.api());
				boolean listed = "public".equals(api.directoryVisibility(roomId));
				api.setDirectoryVisibility(roomId, listed ? "private" : "public");
				Logger.i(TAG, "the room is " + (listed ? "out of the directory now" : "in the directory now"));
				container.executors().postToMain(() -> {
					Toast.makeText(this, listed ? R.string.room_directory_off : R.string.room_directory_on, Toast.LENGTH_SHORT).show();
					load();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the directory listing could not be changed", e);
				container.executors().postToMain(() -> Toast.makeText(this, publishFailure(e, room), Toast.LENGTH_LONG).show());
			}
		});
	}

	private String publishFailure(Exception e, RoomEntity target) {
		if (e instanceof ru.rezvorck.valence.net.ApiException api && api.status == 403 && (api.getMessage() == null || api.getMessage().contains("publish"))) {
			return getString(target != null && target.canonicalAlias != null ? R.string.room_publish_refused : R.string.room_publish_needs_address);
		}
		return getString(R.string.room_request_failed, e.getMessage());
	}

	private void pickForums() {
		AppContainer container = container();
		container.executors().db.execute(() -> {
			List<RoomEntity> joined = new ArrayList<>();
			for (RoomEntity candidate : container.database().rooms().joinedOrInvited()) {
				if ("m.space".equals(candidate.roomType) && Membership.JOIN.equals(candidate.membership) && !candidate.roomId.equals(roomId)) {
					joined.add(candidate);
				}
			}
			List<String> names = new ArrayList<>();
			List<String> ids = new ArrayList<>();
			for (RoomEntity candidate : joined) {
				RoomPreview.Title name = RoomPreview.title(candidate, container.database().roomMembers().ofRoom(candidate.roomId), selfUserId);
				names.add(name == null ? candidate.roomId : name.name());
				ids.add(candidate.roomId);
			}
			boolean[] checked = new boolean[ids.size()];
			for (int i = 0; i < ids.size(); i++) {
				checked[i] = forumsIn.contains(ids.get(i));
			}
			boolean[] wanted = checked.clone();
			container.executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				new android.app.AlertDialog.Builder(this)
						.setTitle(R.string.room_in_forums_row)
						.setMultiChoiceItems(names.toArray(new String[0]), wanted, (dialog, which, isChecked) -> wanted[which] = isChecked)
						.setPositiveButton(R.string.action_save, (dialog, which) -> saveForums(ids, checked, wanted))
						.setNegativeButton(android.R.string.cancel, null)
						.show();
			});
		});
	}

	private void saveForums(List<String> ids, boolean[] before, boolean[] wanted) {
		AppContainer container = container();
		String server = Spaces.serverOf(selfUserId);
		container.executors().network.execute(() -> {
			int failed = 0;
			for (int i = 0; i < ids.size(); i++) {
				if (wanted[i] == before[i]) {
					continue;
				}
				try {
					if (wanted[i]) {
						Spaces.add(container, ids.get(i), roomId, server, true);
					} else {
						Spaces.remove(container, ids.get(i), roomId, true);
					}
				} catch (IOException | RuntimeException e) {
					failed++;
					Logger.w(TAG, "the room could not be " + (wanted[i] ? "added to" : "removed from") + " the forum " + ids.get(i), e);
				}
			}
			Logger.i(TAG, "the forums of the room " + roomId + ": " + (failed == 0 ? "changed" : failed + " refused"));
			int count = failed;
			container.executors().postToMain(() -> {
				if (count > 0) {
					Toast.makeText(this, getString(R.string.space_rooms_failed, count), Toast.LENGTH_LONG).show();
				}
				load();
			});
		});
	}

	private void setDirect(boolean direct) {
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				if (direct) {
					for (RoomMemberEntity member : container.executors().db.submit(() -> container.database().roomMembers().ofRoom(roomId)).get()) {
						if (Membership.JOIN.equals(member.membership) && !member.userId.equals(selfUserId)) {
							NewChatActivity.markDirect(container, member.userId, roomId);
						}
					}
				} else {
					NewChatActivity.unmarkDirect(container, roomId);
				}
				Logger.i(TAG, "the room " + roomId + " is " + (direct ? "a direct chat now" : "no direct chat now"));
			} catch (Exception e) {
				Logger.w(TAG, "the direct flag could not be changed", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	private static int nameOf(String visibility) {
		for (int i = 0; i < VISIBILITIES.length; i++) {
			if (VISIBILITIES[i].equals(visibility)) {
				return VISIBILITY_NAMES[i];
			}
		}
		return VISIBILITY_NAMES[0];
	}

	private void putState(String type, JsonObject content, int successRes) {
		if (rooms == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				rooms.setState(roomId, type, "", content);
				container.executors().postToMain(() -> Toast.makeText(this, successRes, Toast.LENGTH_SHORT).show());
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the room could not be changed (" + type + ")", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	private void editInline(int id, int hintRes, String current, boolean multiline, int inputType, java.util.function.Consumer<String> save) {
		View row = findViewById(id);
		ru.rezvorck.valence.ui.InlineEdit.start(this, (ViewGroup) row, new View[] {row.findViewById(android.R.id.text1), row.findViewById(android.R.id.text2)}, taps.get(id), hintRes, current, multiline, inputType, new int[] {8, 4, 4, 4}, false, save);
	}

	private void pickAvatar() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("image/*");
		startActivityForResult(intent, REQUEST_AVATAR);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == REQUEST_AVATAR && resultCode == RESULT_OK && data != null && data.getData() != null) {
			AppContainer container = container();
			Uri uri = data.getData();
			container.executors().io.execute(() -> {
				try {
					File file = new File(getCacheDir(), "room-avatar-" + System.currentTimeMillis());
					String mime = getContentResolver().getType(uri);
					try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(file)) {
						byte[] buffer = new byte[64 * 1024];
						int read;
						while ((read = in.read(buffer)) > 0) {
							out.write(buffer, 0, read);
						}
					}
					String mxc = Json.parse(container.api().upload(MediaApi.uploadPath("avatar"), file, mime == null ? "image/jpeg" : mime).body()).asObject().string("content_uri");
					file.delete();
					Logger.i(TAG, "the room picture was uploaded: " + mxc);
					putState("m.room.avatar", Json.object().put("url", mxc), R.string.profile_saved);
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "the room picture could not be uploaded", e);
					container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
				}
			});
		}
	}

	private void pickEncryption() {
		boolean encrypted = room != null && room.isEncrypted;
		String[] items = {getString(R.string.encryption_on), getString(R.string.encryption_off)};
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.room_encryption)
				.setSingleChoiceItems(items, encrypted ? 0 : 1, (dialog, which) -> {
					dialog.dismiss();
					if (which == 0 && !encrypted) {
						enableEncryption();
					} else if (which == 1 && encrypted) {
						Toast.makeText(this, R.string.encryption_off_refused, Toast.LENGTH_SHORT).show();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void enableEncryption() {
		putState("m.room.encryption", Json.object().put("algorithm", "m.megolm.v1.aes-sha2"), R.string.encryption_enabled);
	}

	private void pickVisibility() {
		String[] items = new String[VISIBILITIES.length];
		for (int i = 0; i < items.length; i++) {
			items[i] = getString(VISIBILITY_NAMES[i]);
		}
		String current = room == null || room.historyVisibility == null ? "shared" : room.historyVisibility;
		int checked = 0;
		for (int i = 0; i < VISIBILITIES.length; i++) {
			if (VISIBILITIES[i].equals(current)) {
				checked = i;
			}
		}
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.room_history)
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					putState("m.room.history_visibility", Json.object().put("history_visibility", VISIBILITIES[which]), R.string.profile_saved);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void setChannel(boolean channel) {
		if (powerLevels == null) {
			return;
		}
		JsonObject levels = Json.parse(powerLevels.write()).asObject();
		levels.put("events_default", channel ? 50L : 0L);
		saveLevels(levels, channel ? R.string.channel_on : R.string.channel_off);
	}

	private void saveLevels(JsonObject levels, int successRes) {
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				rooms.setState(roomId, "m.room.power_levels", "", levels);
				powerLevels = levels;
				final boolean channel = levels.longOr("events_default", 0L) >= 50;
				container.executors().postToMain(() -> {
					switching = true;
					((android.widget.Switch) findViewById(R.id.channel_switch).findViewById(R.id.switch_view)).setChecked(channel);
					switching = false;
					applyRights();
					Toast.makeText(this, successRes, Toast.LENGTH_SHORT).show();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the power levels could not be changed", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}

	private void share() {
		String link = "https://matrix.to/#/" + (room != null && room.canonicalAlias != null ? room.canonicalAlias : roomId);
		Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link);
		startActivity(Intent.createChooser(intent, getString(R.string.room_share)));
	}

	private void copyRow(int id) {
		CharSequence value = ((TextView) findViewById(id).findViewById(android.R.id.text2)).getText();
		String text = value == null ? "" : value.toString().trim();
		if (id == R.id.acl_row && accessRules != null) {
			List<String> lines = new ArrayList<>();
			lines.add(getString(R.string.room_acl_allow) + " " + String.join(", ", accessRules.arrayOr("allow", Json.array()).strings()));
			lines.add(getString(R.string.room_acl_deny) + " " + String.join(", ", accessRules.arrayOr("deny", Json.array()).strings()));
			lines.add(getString(R.string.room_acl_ip) + " " + getString(accessRules.boolOr("allow_ip_literals", true) ? R.string.room_acl_yes : R.string.room_value_none));
			text = String.join("\n", lines);
		}
		if (text.isEmpty()) {
			return;
		}
		ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
		clipboard.setPrimaryClip(ClipData.newPlainText(((TextView) findViewById(id).findViewById(android.R.id.text1)).getText(), text));
		Toast.makeText(this, R.string.message_copied, Toast.LENGTH_SHORT).show();
	}

	private void confirmLeave() {
		RoomEntity target = room;
		if (target == null || rooms == null) {
			return;
		}
		int colon = selfUserId == null ? -1 : selfUserId.indexOf(':');
		String domain = colon < 0 ? "" : selfUserId.substring(colon + 1);
		boolean address = target.joinedCount <= 1 && target.canonicalAlias != null && target.canonicalAlias.endsWith(":" + domain);
		String question = getString(R.string.leave_confirm, target.name == null ? target.roomId : target.name) + (address ? "\n\n" + getString(R.string.leave_confirm_address, target.canonicalAlias) : "");
		new android.app.AlertDialog.Builder(this)
				.setMessage(question)
				.setPositiveButton(R.string.room_action_leave, (dialog, which) -> {
					AppContainer container = container();
					container.executors().network.execute(() -> {
						try {
							if (address) {
								try {
									rooms.deleteAlias(target.canonicalAlias);
									Logger.i(TAG, "the address " + target.canonicalAlias + " is removed: the room is left alone");
								} catch (IOException | RuntimeException e) {
									Logger.w(TAG, "the address could not be removed", e);
								}
							}
							rooms.leave(target.roomId);
							Logger.i(TAG, "the room " + target.roomId + " is left");

							container.executors().postToMain(() -> startActivity(new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
						} catch (IOException | RuntimeException e) {
							Logger.w(TAG, "leave failed", e);
							container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
						}
					});
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}
}
