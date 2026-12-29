package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "megolm_inbound", indices = {@Index(value = {"roomId"})})
public class MegolmInboundEntity {
	@PrimaryKey
	@androidx.annotation.NonNull
	public String sessionId = "";

	public String senderKey = "";
	public String roomId = "";
	public byte[] pickle;
}
