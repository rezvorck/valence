package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "secret_storage_key")
public class SecretStorageKeyEntity {
	@PrimaryKey
	public int id = 0;
	public String keyId;
	public byte[] key;
}
