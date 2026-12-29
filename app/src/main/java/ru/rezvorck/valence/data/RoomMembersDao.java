package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface RoomMembersDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(RoomMemberEntity member);

	@Query("SELECT * FROM room_members WHERE roomId = :roomId")
	List<RoomMemberEntity> ofRoom(String roomId);

	@Query("SELECT * FROM room_members WHERE roomId = :roomId AND userId = :userId")
	RoomMemberEntity get(String roomId, String userId);
}
