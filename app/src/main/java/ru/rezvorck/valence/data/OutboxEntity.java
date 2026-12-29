package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "outbox")
public class OutboxEntity {
	public static final String STATE_SENDING = "SENDING";
	public static final String STATE_SENT = "SENT";
	public static final String STATE_FAILED = "FAILED";

	public static final String STATE_REFUSED = "REFUSED";

	@PrimaryKey
	@NonNull
	public String transactionId = "";
	@NonNull
	public String roomId = "";
	@NonNull
	public String type = "";
	@NonNull
	public String content = "{}";
	@NonNull
	public String state = STATE_SENDING;
	public int attempts;
	public long createdTs;
	public String error;
}
