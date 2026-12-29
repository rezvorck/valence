package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface RoomsDao {
	@Query("SELECT * FROM rooms WHERE roomId = :roomId")
	RoomEntity get(String roomId);

	@Query("SELECT * FROM rooms")
	List<RoomEntity> all();

	@Query("SELECT * FROM rooms WHERE membership = 'join' OR membership = 'invite' ORDER BY lastEventTs DESC")
	List<RoomEntity> joinedOrInvited();

	@Query("SELECT COUNT(*) FROM rooms WHERE membership = 'join' AND isEncrypted = 1")
	int encryptedJoinedCount();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(RoomEntity room);

	@Query("UPDATE rooms SET notificationCount = 0, highlightCount = 0 WHERE roomId = :roomId")
	void clearUnread(String roomId);

	@Query("UPDATE rooms SET fullyRead = :eventId WHERE roomId = :roomId")
	void setFullyRead(String roomId, String eventId);

	@Query("UPDATE rooms SET messagesToken = :token WHERE roomId = :roomId")
	void setMessagesToken(String roomId, String token);

	@Query("UPDATE rooms SET messagesToken = NULL")
	int resetMessagesTokens();

	@Query("DELETE FROM rooms")
	void deleteAll();

	@Query("DELETE FROM rooms WHERE roomId = :roomId")
	void delete(String roomId);
}
