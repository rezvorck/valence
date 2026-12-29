package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;

@Entity(tableName = "room_account_data", primaryKeys = {"roomId", "type"})
public class RoomAccountDataEntity {
	@NonNull
	public String roomId = "";
	@NonNull
	public String type = "";
	@NonNull
	public String content = "{}";
}
