package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "secrets")
public class SecretEntity {
	@PrimaryKey
	@NonNull
	public String name = "";
	@NonNull
	public String value = "";
}
