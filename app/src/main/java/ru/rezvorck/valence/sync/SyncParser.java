package ru.rezvorck.valence.sync;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public final class SyncParser {
	public SyncBatch parse(JsonObject response) {
		SyncBatch batch = new SyncBatch();
		batch.nextBatch = response.stringOr("next_batch", null);
		JsonObject rooms = response.objectOr("rooms", null);
		if (rooms != null) {
			readRooms(rooms.objectOr("join", null), batch.join, Membership.JOIN);
			readRooms(rooms.objectOr("invite", null), batch.invite, Membership.INVITE);
			readRooms(rooms.objectOr("leave", null), batch.leave, Membership.LEAVE);
		}
		addEvents(response.objectOr("account_data", null), batch.accountData);
		addEvents(response.objectOr("to_device", null), batch.toDevice);
		readDeviceLists(response.objectOr("device_lists", null), batch);
		JsonObject counts = response.objectOr("device_one_time_keys_count", null);
		if (counts != null) {
			for (String algorithm : counts.keys()) {
				Long count = counts.longOr(algorithm, null);
				if (count != null) {
					batch.oneTimeKeyCounts.put(algorithm, count);
				}
			}
		}
		return batch;
	}

	private static void readDeviceLists(JsonObject deviceLists, SyncBatch batch) {
		if (deviceLists == null) {
			return;
		}
		deviceListsChanged(deviceLists.arrayOr("changed", null), batch.deviceListsChanged);
		deviceListsChanged(deviceLists.arrayOr("left", null), batch.deviceListsLeft);
	}

	private static void deviceListsChanged(JsonArray users, List<String> out) {
		if (users != null) {
			out.addAll(users.strings());
		}
	}

	private void readRooms(JsonObject section, Map<String, SyncBatch.RoomUpdate> out, String membership) {
		if (section == null) {
			return;
		}
		for (String roomId : section.keys()) {
			Json roomJson = section.get(roomId);
			if (!roomJson.isObject()) {
				continue;
			}
			JsonObject room = roomJson.asObject();
			SyncBatch.RoomUpdate update = new SyncBatch.RoomUpdate();
			update.roomId = roomId;
			update.membership = membership;
			JsonObject state = room.objectOr("state", null);
			if (state == null) {
				state = room.objectOr("invite_state", null);
			}
			if (state != null) {
				update.state = eventsOf(state);
			}

			Json stickyRaw = room.get("org.matrix.msc4354.sticky_events");
			if (stickyRaw == null) {
				stickyRaw = room.get("unstable_sticky_events");
			}
			if (stickyRaw != null) {
				SyncBatch.SyncEvent[] sticky = eventsOf(stickyRaw.isObject() ? stickyRaw.asObject() : Json.object().put("events", stickyRaw));
				if (sticky.length > 0) {
					SyncBatch.SyncEvent[] all = java.util.Arrays.copyOf(update.state, update.state.length + sticky.length);
					System.arraycopy(sticky, 0, all, update.state.length, sticky.length);
					update.state = all;
				}
			}
			JsonObject timeline = room.objectOr("timeline", null);
			if (timeline != null) {
				update.timeline = eventsOf(timeline);
				update.limited = timeline.boolOr("limited", false);
				update.prevBatch = timeline.stringOr("prev_batch", null);
			}
			update.ephemeral = eventsOf(room.objectOr("ephemeral", null));
			update.accountData = eventsOf(room.objectOr("account_data", null));
			JsonObject unread = room.objectOr("unread_notifications", null);
			if (unread != null) {
				update.notificationCount = toInt(unread.longOr("notification_count", null));
				update.highlightCount = toInt(unread.longOr("highlight_count", null));
			}
			JsonObject summary = room.objectOr("summary", null);
			if (summary != null) {
				update.joinedCount = toInt(summary.longOr("m.joined_member_count", null));
			}
			out.put(roomId, update);
		}
	}

	private static SyncBatch.SyncEvent[] eventsOf(JsonObject block) {
		if (block == null) {
			return new SyncBatch.SyncEvent[0];
		}
		JsonArray events = block.arrayOr("events", null);
		if (events == null) {
			return new SyncBatch.SyncEvent[0];
		}
		List<SyncBatch.SyncEvent> out = new ArrayList<>(events.size());
		for (Json item : events.values()) {
			if (item.isObject()) {
				out.add(event(item.asObject()));
			}
		}
		return out.toArray(new SyncBatch.SyncEvent[0]);
	}

	private static void addEvents(JsonObject block, List<SyncBatch.SyncEvent> out) {
		if (block == null) {
			return;
		}
		JsonArray events = block.arrayOr("events", null);
		if (events == null) {
			return;
		}
		for (Json item : events.values()) {
			if (item.isObject()) {
				out.add(event(item.asObject()));
			}
		}
	}

	private static SyncBatch.SyncEvent event(JsonObject json) {
		SyncBatch.SyncEvent event = new SyncBatch.SyncEvent();
		event.eventId = json.stringOr("event_id", null);
		event.sender = json.stringOr("sender", null);
		event.type = json.stringOr("type", null);
		event.stateKey = json.stringOr("state_key", null);
		event.originServerTs = json.longOr("origin_server_ts", 0L);
		event.content = json.objectOr("content", Json.object());
		event.unsignedJson = json.objectOr("unsigned", null);
		event.transactionId = json.stringOr("transaction_id", null);
		event.redacts = json.stringOr("redacts", null);
		if (event.transactionId == null && event.unsignedJson != null) {
			event.transactionId = event.unsignedJson.stringOr("transaction_id", null);
		}
		return event;
	}

	private static Integer toInt(Long value) {
		return value == null ? null : (int) Math.max(0, Math.min(Integer.MAX_VALUE, value));
	}
}
