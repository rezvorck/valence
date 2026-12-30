package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import java.util.List;

@Dao
public interface StickerDao {
	@Query("SELECT * FROM sticker_packs ORDER BY addedAt DESC")
	List<StickerPackEntity> packs();

	@Query("SELECT * FROM sticker_packs WHERE id = :id")
	StickerPackEntity pack(String id);

	@Query("SELECT * FROM sticker_items WHERE packId = :packId ORDER BY place ASC")
	List<StickerItemEntity> items(String packId);

	@Query("SELECT packId FROM sticker_items WHERE url = :url LIMIT 1")
	String packOf(String url);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void insertPack(StickerPackEntity pack);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void insertItems(List<StickerItemEntity> items);

	@Query("DELETE FROM sticker_packs WHERE id = :packId")
	void deletePack(String packId);

	@Query("DELETE FROM sticker_items WHERE packId = :packId")
	void deleteItems(String packId);

	@Transaction
	default void replace(String packId, StickerPackEntity pack, List<StickerItemEntity> items) {
		deleteItems(packId);
		deletePack(packId);
		insertPack(pack);
		insertItems(items);
	}

	@Transaction
	default void remove(String packId) {
		deleteItems(packId);
		deletePack(packId);
	}
}
