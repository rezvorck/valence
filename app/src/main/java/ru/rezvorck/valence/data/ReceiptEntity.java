package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;

@Entity(tableName = "receipts", primaryKeys = {"roomId", "userId", "threadId"})
public class ReceiptEntity {
	@NonNull
	public String roomId = "";
	@NonNull
	public String userId = "";
	@NonNull
	public String threadId = "";
	@NonNull
	public String eventId = "";
	public long ts;
}
