package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "account_data")
public class AccountDataEntity {
	@PrimaryKey
	@NonNull
	public String type = "";
	@NonNull
	public String content = "{}";
}
