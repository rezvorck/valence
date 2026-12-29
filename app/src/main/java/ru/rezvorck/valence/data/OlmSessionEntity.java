package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "olm_sessions", indices = {@Index(value = {"senderKey"})})
public class OlmSessionEntity {
	@PrimaryKey
	@androidx.annotation.NonNull
	public String sessionId = "";
	public String senderKey = "";
	public byte[] pickle;
	public long lastUsed;
}
