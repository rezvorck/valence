package ru.rezvorck.valence.data;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

@Entity(tableName = "sync_state")
public class SyncStateEntity {
	@PrimaryKey
	public int id;

	public String sinceToken;

	public String filterId;

	public boolean initialSyncDone;

	public static SyncStateEntity empty() {
		SyncStateEntity state = new SyncStateEntity();
		state.id = 0;
		return state;
	}
}
