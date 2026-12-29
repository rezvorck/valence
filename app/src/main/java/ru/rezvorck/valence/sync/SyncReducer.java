package ru.rezvorck.valence.sync;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.data.AccountDataEntity;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.Db;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.ReceiptEntity;
import ru.rezvorck.valence.data.RoomAccountDataEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.matrix.model.DirectChats;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.ToDeviceEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public final class SyncReducer {
	private static final String TYPE_RECEIPT = "m.receipt";
	private static final String TYPE_FULLY_READ = "m.fully_read";
	private static final String TYPE_TAG = "m.tag";
	private static final String TYPE_DIRECT = "m.direct";

	private final AppDatabase database;
	private final Db changes;
	private final SyncStateWriter syncStateWriter;

	public interface SyncStateWriter {
		boolean complete(SyncBatch batch);
	}

	public SyncReducer(AppDatabase database, Db changes, SyncStateWriter syncStateWriter) {
		this.database = database;
		this.changes = changes;
		this.syncStateWriter = syncStateWriter;
	}

	public boolean apply(SyncBatch batch, String selfUserId) {
		boolean[] initialDone = new boolean[1];
		Map<String, List<String>> membershipChanges = batch.membershipChanges;
		database.runInTransaction(() -> {
			for (SyncBatch.RoomUpdate update : batch.rooms()) {
				switch (update.membership) {
					case Membership.INVITE -> applyInvite(update, selfUserId, membershipChanges);
					default -> applyRoom(update, selfUserId, membershipChanges);
				}
			}
			for (SyncBatch.SyncEvent event : batch.accountData) {
				applyAccountData(event);
			}
			for (SyncBatch.SyncEvent event : batch.toDevice) {
				ToDeviceEntity entity = new ToDeviceEntity();
				entity.sender = event.sender == null ? "" : event.sender;
				entity.type = event.type == null ? "" : event.type;
				entity.content = event.content.write();
				database.toDevice().insert(entity);
			}
			initialDone[0] = syncStateWriter.complete(batch);
		});
		changes.touch("rooms", "events", "receipts", "account_data", "to_device", "outbox");
		return initialDone[0];
	}

	private void applyRoom(SyncBatch.RoomUpdate update, String selfUserId, Map<String, List<String>> membershipChanges) {
		RoomEntity room = roomOf(update.roomId);
		room.membership = update.membership;
		if (update.notificationCount != null) {
			room.notificationCount = update.notificationCount;
		}
		if (update.highlightCount != null) {
			room.highlightCount = update.highlightCount;
		}
		if (update.joinedCount != null) {
			room.joinedCount = update.joinedCount;
		}
		List<EventEntity> encryptedState = new ArrayList<>();
		List<EventEntity> stateLines = new ArrayList<>();
		for (SyncBatch.SyncEvent event : update.state) {
			applyState(room, event, selfUserId, membershipChanges);
			if (event.eventId == null || event.stateKey == null) {
				continue;
			}
			if ("m.room.encrypted".equals(event.type)) {
				encryptedState.add(entity(update.roomId, event, 0));
			} else if ("m.beacon".equals(event.type) || "org.matrix.msc3401.call.member".equals(event.type)) {
				stateLines.add(entity(update.roomId, event, 0));
			}
		}
		long order = database.events().maxServerOrder(room.roomId);
		for (EventEntity line : stateLines) {
			line.serverOrder = ++order;
		}
		List<EventEntity> events = new ArrayList<>(update.timeline.length);
		List<String[]> redactions = new ArrayList<>();
		for (SyncBatch.SyncEvent event : update.timeline) {
			if (event.eventId == null) {
				continue;
			}
			if (event.transactionId != null) {
				database.outbox().delete(event.transactionId);
				if (!"m.room.encrypted".equals(event.type)) {
					database.events().deleteByTransaction(update.roomId, event.transactionId);
				}
			}

			database.events().mergeServerCopy(update.roomId, event.eventId, event.unsignedJson == null ? null : event.unsignedJson.write(), event.originServerTs);
			events.add(entity(update.roomId, event, ++order));
			if ("m.room.redaction".equals(event.type)) {
				String redacts = event.redacts != null ? event.redacts : event.content.stringOr("redacts", null);
				if (redacts != null) {
					redactions.add(new String[] {update.roomId, redacts});
				}
			}
			if (event.isState()) {
				applyState(room, event, selfUserId, membershipChanges);
			}
		}
		database.events().insertAll(events);
		database.events().insertAll(stateLines);
		database.events().insertAll(encryptedState);
		for (String[] redaction : redactions) {
			database.events().markRedacted(redaction[0], redaction[1]);
		}
		if (update.timeline.length > 0) {
			SyncBatch.SyncEvent last = update.timeline[update.timeline.length - 1];
			room.lastEventTs = last.originServerTs;
			room.lastEventId = last.eventId;
		}
		if (update.prevBatch != null && room.messagesToken == null) {
			room.messagesToken = update.prevBatch;
		}
		for (SyncBatch.SyncEvent event : update.ephemeral) {
			if (TYPE_RECEIPT.equals(event.type)) {
				applyReceipts(room.roomId, event);
			}
		}
		for (SyncBatch.SyncEvent event : update.accountData) {
			applyRoomAccountData(room, event);
		}
		database.rooms().upsert(room);
	}

	private void applyInvite(SyncBatch.RoomUpdate update, String selfUserId, Map<String, List<String>> membershipChanges) {
		RoomEntity room = roomOf(update.roomId);
		room.membership = Membership.INVITE;
		for (SyncBatch.SyncEvent event : update.state) {
			applyState(room, event, selfUserId, membershipChanges);
		}
		database.rooms().upsert(room);
	}

	private void applyState(RoomEntity room, SyncBatch.SyncEvent event, String selfUserId, Map<String, List<String>> membershipChanges) {
		if ("m.room.member".equals(event.type)) {
			applyMember(room, event, selfUserId, membershipChanges);
			return;
		}
		summarize(room, event.type, event.content);
	}

	private static void summarize(RoomEntity room, String type, JsonObject content) {
		switch (type == null ? "" : type) {
			case "m.room.name" -> room.name = emptyToNull(content.stringOr("name", null));
			case "m.room.topic" -> room.topic = emptyToNull(content.stringOr("topic", null));
			case "m.room.avatar" -> room.avatarUrl = emptyToNull(content.stringOr("url", null));
			case "m.room.canonical_alias" -> room.canonicalAlias = emptyToNull(content.stringOr("alias", null));
			case "m.room.create" -> room.roomType = emptyToNull(content.stringOr("type", null));
			case "m.room.encryption" -> room.isEncrypted = true;
			case "m.room.join_rules" -> room.joinRule = content.stringOr("join_rule", null);
			case "m.room.history_visibility" -> room.historyVisibility = content.stringOr("history_visibility", null);
			case "m.room.tombstone" -> room.tombstone = content.write();
			default -> {
			}
		}
	}

	public static int applyMembers(AppDatabase database, String roomId, JsonArray chunk) {
		int stored = 0;
		for (Json one : chunk.values()) {
			JsonObject event = one.asObject();
			String userId = event.stringOr("state_key", null);
			JsonObject content = event.objectOr("content", null);
			String membership = content == null ? null : content.stringOr("membership", null);
			if (userId == null || membership == null) {
				continue;
			}
			RoomMemberEntity member = new RoomMemberEntity();
			member.roomId = roomId;
			member.userId = userId;
			member.membership = membership;
			member.displayName = emptyToNull(content.stringOr("displayname", null));
			member.avatarUrl = emptyToNull(content.stringOr("avatar_url", null));
			database.roomMembers().upsert(member);
			storeUser(database, userId, member.displayName, member.avatarUrl);
			stored++;
		}
		return stored;
	}

	public static void storeUser(AppDatabase database, String userId, String displayName, String avatarUrl) {
		UserEntity known = database.users().get(userId);
		UserEntity user = new UserEntity();
		user.userId = userId;
		user.displayName = displayName != null ? displayName : known == null ? null : known.displayName;
		user.avatarUrl = avatarUrl != null ? avatarUrl : known == null ? null : known.avatarUrl;
		database.users().upsertAll(Collections.singletonList(user));
	}

	public static void applyDecryptedState(AppDatabase database, String roomId, String type, JsonObject content) {
		RoomEntity room = database.rooms().get(roomId);
		if (room == null) {
			return;
		}
		summarize(room, type, content);
		database.rooms().upsert(room);
	}

	private void applyMember(RoomEntity room, SyncBatch.SyncEvent event, String selfUserId, Map<String, List<String>> membershipChanges) {
		JsonObject content = event.content;
		String membership = content.stringOr("membership", null);
		if (membership == null || event.stateKey == null) {
			return;
		}
		if (event.stateKey.equals(selfUserId) && Membership.INVITE.equals(membership)) {
			room.inviter = event.sender;
		}
		RoomMemberEntity known = database.roomMembers().get(room.roomId, event.stateKey);
		RoomMemberEntity member = new RoomMemberEntity();
		member.roomId = room.roomId;
		member.userId = event.stateKey;
		member.membership = membership;
		member.displayName = emptyToNull(content.stringOr("displayname", null));
		member.avatarUrl = emptyToNull(content.stringOr("avatar_url", null));
		database.roomMembers().upsert(member);
		if (known == null || !membership.equals(known.membership)) {
			membershipChanges.computeIfAbsent(room.roomId, id -> new ArrayList<>())
					.add(event.stateKey + ": " + (known == null ? "-" : known.membership) + " -> " + membership);
		}
		storeUser(database, event.stateKey, member.displayName, member.avatarUrl);
	}

	private void applyReceipts(String roomId, SyncBatch.SyncEvent event) {
		List<ReceiptEntity> receipts = new ArrayList<>();
		for (String eventId : event.content.keys()) {
			JsonObject eventReceipts = event.content.objectOr(eventId, null);

			for (String type : new String[] {"m.read", "m.read.private"}) {
				JsonObject read = eventReceipts == null ? null : eventReceipts.objectOr(type, null);
				if (read == null) {
					continue;
				}
				for (String userId : read.keys()) {
					JsonObject receipt = read.objectOr(userId, null);
					ReceiptEntity entity = new ReceiptEntity();
					entity.roomId = roomId;
					entity.userId = userId;
					entity.eventId = eventId;
					entity.threadId = receipt == null ? "" : receipt.stringOr("thread_id", "");
					entity.ts = receipt == null ? 0 : receipt.longOr("ts", 0L);
					receipts.add(entity);
				}
			}
		}
		database.receipts().upsertAll(receipts);
	}

	private void applyRoomAccountData(RoomEntity room, SyncBatch.SyncEvent event) {
		RoomAccountDataEntity entity = new RoomAccountDataEntity();
		entity.roomId = room.roomId;
		entity.type = event.type == null ? "" : event.type;
		entity.content = event.content.write();
		database.roomAccountData().upsert(entity);
		if (TYPE_FULLY_READ.equals(event.type)) {
			room.fullyRead = event.content.stringOr("event_id", null);
		} else if (TYPE_TAG.equals(event.type)) {
			JsonObject tags = event.content.objectOr("tags", null);
			room.isFavorite = tags != null && tags.has("m.favourite");
			room.isLowPriority = tags != null && tags.has("m.lowpriority");
		}
	}

	private void applyAccountData(SyncBatch.SyncEvent event) {
		if (event.type == null) {
			return;
		}
		storeAccountData(database, event.type, event.content);
	}

	public static void storeAccountData(AppDatabase database, String type, JsonObject content) {
		AccountDataEntity entity = new AccountDataEntity();
		entity.type = type;
		entity.content = content.write();
		database.accountData().upsert(entity);
		if (TYPE_DIRECT.equals(type)) {
			for (RoomEntity room : database.rooms().all()) {
				room.isDirect = DirectChats.lists(content, room.roomId);
				database.rooms().upsert(room);
			}
		}
	}

	private RoomEntity roomOf(String roomId) {
		RoomEntity room = database.rooms().get(roomId);
		if (room != null) {
			return room;
		}
		RoomEntity created = RoomEntity.create(roomId);

		AccountDataEntity stored = database.accountData().get(TYPE_DIRECT);
		if (stored != null && stored.content != null) {
			try {
				created.isDirect = DirectChats.lists(Json.parse(stored.content).asObject(), roomId);
			} catch (RuntimeException e) {
			}
		}
		return created;
	}

	private static EventEntity entity(String roomId, SyncBatch.SyncEvent event, long order) {
		EventEntity entity = new EventEntity();
		entity.roomId = roomId;
		entity.eventId = event.eventId;
		entity.serverOrder = order;
		entity.sender = event.sender == null ? "" : event.sender;
		entity.type = event.type == null ? "" : event.type;
		entity.stateKey = event.stateKey;
		entity.originServerTs = event.originServerTs;
		entity.content = event.content.write();
		entity.unsignedJson = event.unsignedJson == null ? null : event.unsignedJson.write();
		entity.transactionId = event.transactionId;
		entity.redacted = event.unsignedJson != null && event.unsignedJson.has("redacted_because");
		entity.waitForDecryption();
		return entity;
	}

	private static String emptyToNull(String value) {
		return value == null || value.isEmpty() ? null : value;
	}
}
