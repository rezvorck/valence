package ru.rezvorck.valence.sync;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class SyncBatch {
	public static final class SyncEvent {
		public String eventId;
		public String sender;
		public String type;
		public String stateKey;
		public long originServerTs;
		public JsonObject content = Json.object();
		public JsonObject unsignedJson;

		public String transactionId;
		public String redacts;

		public boolean isState() {
			return stateKey != null;
		}
	}

	public static final class RoomUpdate {
		public String roomId;
		public String membership;
		public SyncEvent[] state = new SyncEvent[0];
		public SyncEvent[] timeline = new SyncEvent[0];
		public boolean limited;
		public String prevBatch;
		public SyncEvent[] ephemeral = new SyncEvent[0];
		public SyncEvent[] accountData = new SyncEvent[0];
		public Integer notificationCount;
		public Integer highlightCount;
		public Integer joinedCount;
	}

	public String nextBatch;

	public boolean initial;
	public final Map<String, RoomUpdate> join = new LinkedHashMap<>();
	public final Map<String, RoomUpdate> invite = new LinkedHashMap<>();
	public final Map<String, RoomUpdate> leave = new LinkedHashMap<>();
	public final List<SyncEvent> accountData = new ArrayList<>();
	public final List<SyncEvent> toDevice = new ArrayList<>();

	public final List<String> deviceListsChanged = new ArrayList<>();
	public final List<String> deviceListsLeft = new ArrayList<>();

	public final Map<String, List<String>> membershipChanges = new LinkedHashMap<>();

	public final java.util.Map<String, Long> oneTimeKeyCounts = new java.util.LinkedHashMap<>();

	public List<RoomUpdate> rooms() {
		List<RoomUpdate> all = new ArrayList<>(join.size() + invite.size() + leave.size());
		all.addAll(join.values());
		all.addAll(invite.values());
		all.addAll(leave.values());
		return all;
	}
}
