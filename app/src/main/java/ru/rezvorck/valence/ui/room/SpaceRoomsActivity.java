package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ListView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.util.Logger;

public final class SpaceRoomsActivity extends BaseActivity {
	private static final String TAG = "Room";
	public static final String EXTRA_SPACE = "space";

	private String spaceId;
	private String selfUserId;
	private AppContainer container;
	private final Map<String, RoomEntity> candidates = new LinkedHashMap<>();
	private final Set<String> children = new LinkedHashSet<>();

	private final Set<String> outside = new LinkedHashSet<>();

	private final List<String> failures = new ArrayList<>();
	private boolean busy;

	public static Intent intent(Context context, String spaceId) {
		return new Intent(context, SpaceRoomsActivity.class).putExtra(EXTRA_SPACE, spaceId);
	}

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		spaceId = getIntent().getStringExtra(EXTRA_SPACE);
		container = container();
		if (spaceId == null || container == null) {
			finish();
			return;
		}
		selfUserId = container.sessions().get() == null ? null : container.sessions().get().userId();
		setContentView(R.layout.activity_space_rooms);
		header(R.string.space_rooms_row);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		findViewById(R.id.button_save).setOnClickListener(view -> save());

		createRow(R.id.create_channel_row, R.string.menu_new_channel, NewGroupActivity.KIND_CHANNEL);
		createRow(R.id.create_group_row, R.string.menu_new_group, NewGroupActivity.KIND_GROUP);
		createRow(R.id.create_forum_row, R.string.menu_new_forum, NewGroupActivity.KIND_FORUM);
		createRow(R.id.create_room_row, R.string.menu_new_room, NewGroupActivity.KIND_ROOM);
		load();
	}

	private void createRow(int id, int title, int kind) {
		View create = findViewById(id);
		((android.widget.TextView) create.findViewById(android.R.id.text1)).setText(title);
		create.setOnClickListener(view -> startActivity(NewGroupActivity.intent(this, kind).putExtra(NewGroupActivity.EXTRA_PARENT_SPACE, spaceId)));
	}

	private void load() {
		container.executors().db.execute(() -> {
			RoomEntity space = container.database().rooms().get(spaceId);
			List<RoomEntity> joined = container.database().rooms().joinedOrInvited();
			Set<String> current = childrenOf(container, spaceId);
			List<RoomEntity> list = new ArrayList<>();
			Set<String> seen = new LinkedHashSet<>();
			for (RoomEntity room : joined) {
				if (Membership.JOIN.equals(room.membership) && !room.roomId.equals(spaceId)) {
					list.add(room);
					seen.add(room.roomId);
				}
			}

			outside.clear();
			for (String id : current) {
				if (seen.contains(id) || id.equals(spaceId)) {
					continue;
				}
				RoomEntity room = container.database().rooms().get(id);
				if (room == null) {
					room = new RoomEntity();
					room.roomId = id;
					room.membership = Membership.LEAVE;
				}
				list.add(room);
				outside.add(id);
			}
			Map<String, String> titles = new LinkedHashMap<>();
			for (RoomEntity room : list) {
				RoomPreview.Title title = RoomPreview.title(room, container.database().roomMembers().ofRoom(room.roomId), selfUserId);
				String label = title == null ? room.roomId : title.name();
				titles.put(room.roomId, outside.contains(room.roomId) ? label + " · " + getString(room.name == null ? R.string.space_room_unknown : R.string.space_room_left) : label);
			}
			container.executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				((android.widget.TextView) findViewById(R.id.title)).setText(space == null || space.name == null ? getString(R.string.space_rooms_row) : space.name);
				children.clear();
				children.addAll(current);
				candidates.clear();
				List<String> names = new ArrayList<>();
				for (RoomEntity room : list) {
					candidates.put(room.roomId, room);
					names.add(titles.get(room.roomId));
				}
				ListView listView = findViewById(R.id.list);
				ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_multiple_choice, names);
				listView.setAdapter(adapter);
				int position = 0;
				for (String id : candidates.keySet()) {
					listView.setItemChecked(position++, children.contains(id));
				}
			});
		});
	}

	private void save() {
		if (busy) {
			return;
		}
		ListView listView = findViewById(R.id.list);
		Map<String, Boolean> wanted = new LinkedHashMap<>();
		int position = 0;
		for (String id : candidates.keySet()) {
			boolean checked = listView.isItemChecked(position++);
			if (checked != children.contains(id)) {
				wanted.put(id, checked);
			}
		}
		if (wanted.isEmpty()) {
			finish();
			return;
		}
		busy = true;
		findViewById(R.id.button_save).setEnabled(false);
		container.executors().network.execute(() -> {
			String server = Spaces.serverOf(selfUserId);
			int added = 0, removed = 0, failed = 0;
			failures.clear();
			for (Map.Entry<String, Boolean> change : wanted.entrySet()) {
				String child = change.getKey();
				boolean in = change.getValue();
				try {
					if (in) {
						Spaces.add(container, spaceId, child, server, !outside.contains(child));
					} else {
						Spaces.remove(container, spaceId, child, !outside.contains(child));
					}
					if (in) {
						added++;
					} else {
						removed++;
					}
				} catch (IOException | RuntimeException e) {
					failed++;
					failures.add(e.getMessage());
					Logger.w(TAG, "the room " + child + " could not be " + (in ? "added to" : "removed from") + " the space", e);
				}
			}
			Logger.i(TAG, "the rooms of the space " + spaceId + ": +" + added + ", -" + removed + (failed > 0 ? ", " + failed + " failed" : ""));
			int count = failed;
			List<String> said = new ArrayList<>(failures);
			container.executors().postToMain(() -> {
				if (count > 0) {
					Toast.makeText(this, getString(R.string.space_rooms_failed, count) + (said.isEmpty() ? "" : " (" + String.join("; ", said) + ")"), Toast.LENGTH_LONG).show();
				}
				finish();
			});
		});
	}

	public static String parentForum(AppContainer container, String roomId) {
		Map<String, EventEntity> latest = new LinkedHashMap<>();
		for (EventEntity event : container.database().events().stateEvents(roomId)) {
			if ("m.space.parent".equals(event.type) && event.stateKey != null && !event.redacted) {
				latest.put(event.stateKey, event);
			}
		}
		for (EventEntity event : latest.values()) {
			try {
				if (Json.parse(event.content).asObject().has("via")) {
					return event.stateKey;
				}
			} catch (RuntimeException e) {
			}
		}
		return null;
	}

	public static boolean isForum(ru.rezvorck.valence.data.AppDatabase database, String roomId) {
		for (EventEntity event : database.events().stateEventsOf(roomId, "m.room.create")) {
			JsonObject creation = Json.parse(event.content).asObject();
			if ("m.space".equals(creation.objectOr("creation_content", Json.object()).stringOr("type", null)) || "m.space".equals(creation.stringOr("type", null))) {
				return true;
			}
		}
		return false;
	}

	public static Set<String> listedRooms(ru.rezvorck.valence.data.AppDatabase database, String spaceId) {
		Map<String, String> latest = new LinkedHashMap<>();
		for (EventEntity event : database.events().stateEventsOf(spaceId, "m.space.child")) {
			if (event.stateKey != null) {
				latest.put(event.stateKey, event.content);
			}
		}
		Set<String> listed = new java.util.HashSet<>();
		for (String child : latest.keySet()) {
			try {
				if (Json.parse(latest.get(child)).asObject().has("via")) {
					listed.add(child);
				}
			} catch (RuntimeException e) {
			}
		}
		return listed;
	}

	public static Set<String> childrenOf(AppContainer container, String spaceId) {
		Map<String, EventEntity> latest = new LinkedHashMap<>();
		for (EventEntity event : container.database().events().stateEvents(spaceId)) {
			if ("m.space.child".equals(event.type) && event.stateKey != null && !event.redacted) {
				latest.put(event.stateKey, event);
			}
		}
		Set<String> out = new LinkedHashSet<>();
		for (EventEntity event : latest.values()) {
			try {
				if (Json.parse(event.content).asObject().has("via")) {
					out.add(event.stateKey);
				}
			} catch (RuntimeException e) {
			}
		}
		return out;
	}
}
