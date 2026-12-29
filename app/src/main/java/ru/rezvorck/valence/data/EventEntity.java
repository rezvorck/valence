package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

@Entity(tableName = "events",
		primaryKeys = {"roomId", "eventId"},
		indices = {@Index(value = {"roomId", "serverOrder"}), @Index(value = {"roomId", "type"})})
public class EventEntity {
	public static final int DECRYPTION_NONE = 0;
	public static final int DECRYPTION_OK = 1;
	public static final int DECRYPTION_ERROR = 2;

	public static final int DECRYPTION_TOO_LATE = 4;

	public static boolean locked(int status) {
		return status == DECRYPTION_WAITING || status == DECRYPTION_ERROR || status == DECRYPTION_TOO_LATE;
	}
	public static final int DECRYPTION_WAITING = 3;

	@NonNull
	public String roomId = "";
	@NonNull
	public String eventId = "";
	public long serverOrder;
	@NonNull
	public String sender = "";
	@NonNull
	public String type = "";
	public String stateKey;
	public long originServerTs;

	@NonNull
	public String content = "{}";

	public String unsignedJson;
	public String transactionId;

	public String sendState;
	public int decryptionStatus = DECRYPTION_NONE;
	public boolean redacted;
	public String threadRoot;

	public static EventEntity stored(String roomId, JsonObject json, long serverOrder) {
		EventEntity entity = new EventEntity();
		entity.roomId = roomId;
		entity.eventId = json.stringOr("event_id", null);
		entity.serverOrder = serverOrder;
		entity.sender = json.stringOr("sender", "");
		entity.type = json.stringOr("type", "");
		entity.stateKey = json.stringOr("state_key", null);
		Long ts = json.longOr("origin_server_ts", 0L);
		entity.originServerTs = ts == null ? 0 : ts;
		entity.content = json.objectOr("content", Json.object()).write();
		JsonObject unsignedJson = json.objectOr("unsigned", null);
		entity.unsignedJson = unsignedJson == null ? null : unsignedJson.write();
		entity.redacted = unsignedJson != null && unsignedJson.has("redacted_because");
		return entity;
	}

	public void waitForDecryption() {
		if ("m.room.encrypted".equals(type) && !redacted && decryptionStatus == DECRYPTION_NONE) {
			decryptionStatus = DECRYPTION_WAITING;
		}
	}
}
