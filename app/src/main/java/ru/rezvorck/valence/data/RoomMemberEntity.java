package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;

@Entity(tableName = "room_members", primaryKeys = {"roomId", "userId"})
public class RoomMemberEntity {
	@NonNull
	public String roomId = "";
	@NonNull
	public String userId = "";
	@NonNull
	public String membership = "";
	public String displayName;
	public String avatarUrl;
	public int powerLevel;
}
