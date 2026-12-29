package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "outdated_device_lists")
public class OutdatedUserEntity {
	@PrimaryKey
	@androidx.annotation.NonNull
	public String userId = "";
}
