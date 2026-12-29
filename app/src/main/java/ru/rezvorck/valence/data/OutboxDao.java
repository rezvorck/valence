package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Update;

import java.util.List;

@Dao
public interface OutboxDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(OutboxEntity item);

	@Update
	void update(OutboxEntity item);

	@Query("SELECT * FROM outbox ORDER BY createdTs")
	List<OutboxEntity> all();

	@Query("SELECT * FROM outbox WHERE transactionId = :transactionId")
	OutboxEntity get(String transactionId);

	@Query("DELETE FROM outbox WHERE transactionId = :transactionId")
	void delete(String transactionId);
}
