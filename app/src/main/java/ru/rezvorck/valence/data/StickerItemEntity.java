package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.Index;

@Entity(tableName = "sticker_items", primaryKeys = {"packId", "url"}, indices = {@Index(value = {"packId"})})
public class StickerItemEntity {
	@NonNull
	public String packId = "";
	@NonNull
	public String url = "";

	@NonNull
	public String body = "";
	public int width;
	public int height;
	public long size;

	public int place;
}
