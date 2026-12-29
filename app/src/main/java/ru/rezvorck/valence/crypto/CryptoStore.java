package ru.rezvorck.valence.crypto;

import java.util.List;

public interface CryptoStore {
	record OlmSessionRecord(String sessionId, String senderKey, byte[] pickle, long lastUsed) {}

	record Device(String userId, String deviceId, List<String> algorithms, String curve25519, String ed25519, String displayName, boolean blocked, boolean verified, boolean crossSigned) {
		public boolean supportsEncryption() {
			return curve25519 != null && ed25519 != null && algorithms.contains("m.olm.v1.curve25519-aes-sha2") && algorithms.contains("m.megolm.v1.aes-sha2") && !blocked;
		}

		public boolean trusted() {
			return verified || crossSigned;
		}
	}

	byte[] accountPickle();

	void saveAccountPickle(byte[] pickle);

	boolean deviceKeysUploaded();

	void setDeviceKeysUploaded(boolean uploaded);

	int oneTimeKeysOnServer();

	void setOneTimeKeysOnServer(int count);

	OlmSessionRecord olmSession(String sessionId);

	List<OlmSessionRecord> olmSessions(String senderKey);

	void saveOlmSession(String sessionId, String senderKey, byte[] pickle);

	void deleteOlmSession(String sessionId);

	byte[] megolmInbound(String sessionId);

	void saveMegolmInbound(String sessionId, String senderKey, String roomId, byte[] pickle);

	void deleteMegolmInbound(String sessionId);

	record StoredInbound(String sessionId, String senderKey, String roomId, byte[] pickle) {}

	List<StoredInbound> megolmInbounds();

	StoredInbound storedInbound(String sessionId);

	Outbound megolmOutbound(String roomId);

	void saveMegolmOutbound(String roomId, byte[] pickle, String sharedWith);

	void deleteMegolmOutbound(String roomId);

	record Outbound(byte[] pickle, String sharedWith) {}

	Device device(String userId, String deviceId);

	List<Device> devicesOf(String userId);

	void setDeviceVerified(String userId, String deviceId, boolean verified);

	void saveDevices(String userId, List<Device> devices);

	record SecretStorageKey(String keyId, byte[] key) {}

	SecretStorageKey secretStorageKey();

	void saveSecretStorageKey(String keyId, byte[] key);

	void clearSecretStorageKey();

	String secret(String name);

	void saveSecret(String name, String value);

	List<String> outdatedUsers();

	void markOutdated(String userId);

	void clearOutdated(String userId);
}
