package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "users")
public class UserEntity {
	@PrimaryKey
	@NonNull
	public String userId = "";
	public String displayName;
	public String avatarUrl;
}
