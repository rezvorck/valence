package ru.rezvorck.valence.data;

import android.content.Context;

import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

@Database(entities = {
		SyncStateEntity.class, RoomEntity.class, EventEntity.class, RoomMemberEntity.class, UserEntity.class,
		ReceiptEntity.class, AccountDataEntity.class, RoomAccountDataEntity.class, OutboxEntity.class,
		MediaCacheEntity.class, ToDeviceEntity.class, CryptoAccountEntity.class, OlmSessionEntity.class, MegolmInboundEntity.class,
		MegolmOutboundEntity.class, DeviceKeyEntity.class, OutdatedUserEntity.class,
		SecretStorageKeyEntity.class, SecretEntity.class, StickerPackEntity.class, StickerItemEntity.class}, version = 10, exportSchema = false)
public abstract class AppDatabase extends RoomDatabase {
	private static final String NAME = "valence.db";

	public abstract SyncStateDao syncState();

	public abstract RoomsDao rooms();

	public abstract EventsDao events();

	public abstract RoomMembersDao roomMembers();

	public abstract UsersDao users();

	public abstract ReceiptsDao receipts();

	public abstract AccountDataDao accountData();

	public abstract StickerDao stickers();

	public abstract RoomAccountDataDao roomAccountData();

	public abstract OutboxDao outbox();

	public abstract ToDeviceDao toDevice();

	public abstract CryptoDao crypto();

	public static AppDatabase create(Context context) {
		return (AppDatabase) Room.databaseBuilder(context.getApplicationContext(), AppDatabase.class, NAME)
				.build();
	}
}
