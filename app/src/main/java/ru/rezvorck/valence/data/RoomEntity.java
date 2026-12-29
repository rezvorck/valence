package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

import ru.rezvorck.valence.matrix.model.Membership;

@Entity(tableName = "rooms", indices = {@Index(value = {"membership", "lastEventTs"})})
public class RoomEntity {
	@PrimaryKey
	@NonNull
	public String roomId = "";

	@NonNull
	public String membership = Membership.LEAVE;

	public String name;
	public String canonicalAlias;
	public String topic;
	public String avatarUrl;

	public String roomType;

	public boolean isDirect;
	public boolean isEncrypted;
	public boolean isFavorite;
	public boolean isLowPriority;

	public int notificationCount;
	public int highlightCount;
	public int joinedCount;
	public String inviter;

	public String joinRule;
	public String historyVisibility;

	public String tombstone;

	public long lastEventTs;
	public String lastEventId;
	public String fullyRead;

	public String messagesToken;

	public static RoomEntity create(String roomId) {
		RoomEntity room = new RoomEntity();
		room.roomId = roomId;
		return room;
	}

	public boolean isDm() {
		return isDirect || isEncrypted && joinedCount == 2;
	}
}
