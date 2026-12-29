package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

@Dao
public interface RoomAccountDataDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(RoomAccountDataEntity accountData);

	@Query("SELECT * FROM room_account_data WHERE roomId = :roomId AND type = :type")
	RoomAccountDataEntity get(String roomId, String type);
}
