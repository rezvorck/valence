package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "to_device")
public class ToDeviceEntity {
	@PrimaryKey(autoGenerate = true)
	public long id;
	@NonNull
	public String sender = "";
	@NonNull
	public String type = "";
	@NonNull
	public String content = "{}";
}
