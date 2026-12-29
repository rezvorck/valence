package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

@Entity(tableName = "sticker_packs", indices = {@Index(value = {"addedAt"})})
public class StickerPackEntity {
	@PrimaryKey
	@NonNull
	public String id = "";
	@NonNull
	public String title = "";

	@NonNull
	public String icon = "";
	public int count;
	public long addedAt;
}
