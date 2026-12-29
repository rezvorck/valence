package ru.rezvorck.valence.data;

import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;

import java.util.List;

@Dao
public interface CryptoDao {
	@Query("SELECT * FROM crypto_account WHERE id = 0")
	CryptoAccountEntity account();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveAccount(CryptoAccountEntity account);

	@Query("SELECT * FROM olm_sessions WHERE sessionId = :sessionId")
	OlmSessionEntity olmSession(String sessionId);

	@Query("SELECT * FROM olm_sessions WHERE senderKey = :senderKey ORDER BY lastUsed DESC")
	List<OlmSessionEntity> olmSessions(String senderKey);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveOlmSession(OlmSessionEntity session);

	@Query("DELETE FROM olm_sessions WHERE sessionId = :sessionId")
	void deleteOlmSession(String sessionId);

	@Query("SELECT * FROM megolm_inbound WHERE sessionId = :sessionId")
	MegolmInboundEntity megolmInbound(String sessionId);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveMegolmInbound(MegolmInboundEntity session);

	@Query("DELETE FROM megolm_inbound WHERE sessionId = :sessionId")
	void deleteMegolmInbound(String sessionId);

	@Query("SELECT * FROM megolm_inbound")
	List<MegolmInboundEntity> megolmInbounds();

	@Query("SELECT * FROM megolm_outbound WHERE roomId = :roomId")
	MegolmOutboundEntity megolmOutbound(String roomId);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveMegolmOutbound(MegolmOutboundEntity session);

	@Query("DELETE FROM megolm_outbound WHERE roomId = :roomId")
	void deleteMegolmOutbound(String roomId);

	@Query("SELECT * FROM device_keys WHERE userId = :userId AND deviceId = :deviceId")
	DeviceKeyEntity device(String userId, String deviceId);

	@Query("SELECT * FROM device_keys WHERE userId = :userId")
	List<DeviceKeyEntity> devicesOf(String userId);

	@Query("UPDATE device_keys SET verified = :verified WHERE userId = :userId AND deviceId = :deviceId")
	void setDeviceVerified(String userId, String deviceId, boolean verified);

	@Query("DELETE FROM device_keys WHERE userId = :userId")
	void deleteDevicesOf(String userId);

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveDevices(List<DeviceKeyEntity> devices);

	@Transaction
	default void replaceDevices(String userId, List<DeviceKeyEntity> devices) {
		deleteDevicesOf(userId);
		saveDevices(devices);
	}

	@Query("SELECT * FROM outdated_device_lists")
	List<OutdatedUserEntity> outdatedUsers();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void markOutdated(OutdatedUserEntity user);

	@Query("DELETE FROM outdated_device_lists WHERE userId = :userId")
	void clearOutdated(String userId);

	@Query("SELECT * FROM secret_storage_key WHERE id = 0")
	SecretStorageKeyEntity secretStorageKey();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveSecretStorageKey(SecretStorageKeyEntity key);

	@Query("DELETE FROM secret_storage_key")
	void deleteSecretStorageKey();

	@Query("SELECT * FROM secrets WHERE name = :name")
	SecretEntity secret(String name);

	@Query("SELECT * FROM secrets")
	List<SecretEntity> secrets();

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	void saveSecret(SecretEntity secret);
}
