package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

@Dao
public interface UsersDao {
	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void upsertAll(List<UserEntity> users);

	@Query("SELECT * FROM users WHERE userId = :userId")
	UserEntity get(String userId);
}
