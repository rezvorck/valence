package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ReceiptsDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsertAll(List<ReceiptEntity> receipts);

	@Query("SELECT * FROM receipts WHERE roomId = :roomId AND threadId = ''")
	List<ReceiptEntity> ofRoom(String roomId);
}
