package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

@Dao
public interface SyncStateDao {
	@Query("SELECT * FROM sync_state WHERE id = 0")
	SyncStateEntity get();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void save(SyncStateEntity state);
}
