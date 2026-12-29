package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.Query;

import java.util.List;

@Dao
public interface ToDeviceDao {
	@Insert
	long insert(ToDeviceEntity event);

	@Query("SELECT * FROM to_device ORDER BY id")
	List<ToDeviceEntity> all();

	@Query("DELETE FROM to_device WHERE id = :id")
	void delete(long id);
}
