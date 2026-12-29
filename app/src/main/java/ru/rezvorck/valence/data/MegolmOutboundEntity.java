package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "megolm_outbound")
public class MegolmOutboundEntity {
	@PrimaryKey
	@androidx.annotation.NonNull
	public String roomId = "";
	public byte[] pickle;
	public String sharedWith = "[]";
}
