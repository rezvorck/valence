package ru.rezvorck.valence.data;

import androidx.annotation.NonNull;
import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "media_cache")
public class MediaCacheEntity {
	@PrimaryKey
	@NonNull
	public String url = "";
	public String filePath;
	public String mime;
	public long size;
	public int width;
	public int height;
	public long lastAccess;
}
