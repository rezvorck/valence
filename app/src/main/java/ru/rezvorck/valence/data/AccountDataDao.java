package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

@Dao
public interface AccountDataDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsert(AccountDataEntity accountData);

	@Query("SELECT * FROM account_data WHERE type = :type")
	AccountDataEntity get(String type);
}
