package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "crypto_account")
public class CryptoAccountEntity {
	@PrimaryKey
	public int id = 0;
	public byte[] pickle;
	public boolean deviceKeysUploaded;
	public int oneTimeKeysOnServer;
}
