package ru.rezvorck.valence.data;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.crypto.CryptoStore;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;

public final class RoomCryptoStore implements CryptoStore {
	private final CryptoDao dao;
	private final java.util.concurrent.ExecutorService db;

	public RoomCryptoStore(CryptoDao dao, java.util.concurrent.ExecutorService db) {
		this.dao = dao;
		this.db = db;
	}

	private <T> T call(java.util.function.Supplier<T> work) {
		try {
			if (Thread.currentThread().getName().startsWith("db-")) {
				return work.get();
			}
			return db.submit(work::get).get();
		} catch (Exception e) {
			throw new IllegalStateException("crypto store access failed", e);
		}
	}

	private void run(Runnable work) {
		call(() -> {
			work.run();
			return null;
		});
	}

	@Override
	public byte[] accountPickle() {
		return call(() -> {
			CryptoAccountEntity account = dao.account();
			return account == null ? null : account.pickle;
		});
	}

	@Override
	public void saveAccountPickle(byte[] pickle) {
		run(() -> {
			CryptoAccountEntity account = dao.account();
			if (account == null) {
				account = new CryptoAccountEntity();
			}
			account.pickle = pickle;
			dao.saveAccount(account);
		});
	}

	@Override
	public boolean deviceKeysUploaded() {
		return call(() -> {
			CryptoAccountEntity account = dao.account();
			return account != null && account.deviceKeysUploaded;
		});
	}

	@Override
	public void setDeviceKeysUploaded(boolean uploaded) {
		run(() -> {
			CryptoAccountEntity account = dao.account();
			if (account == null) {
				account = new CryptoAccountEntity();
			}
			account.deviceKeysUploaded = uploaded;
			dao.saveAccount(account);
		});
	}

	@Override
	public int oneTimeKeysOnServer() {
		return call(() -> {
			CryptoAccountEntity account = dao.account();
			return account == null ? 0 : account.oneTimeKeysOnServer;
		});
	}

	@Override
	public void setOneTimeKeysOnServer(int count) {
		run(() -> {
			CryptoAccountEntity account = dao.account();
			if (account == null) {
				account = new CryptoAccountEntity();
			}
			account.oneTimeKeysOnServer = count;
			dao.saveAccount(account);
		});
	}

	@Override
	public OlmSessionRecord olmSession(String sessionId) {
		return call(() -> {
			OlmSessionEntity entity = dao.olmSession(sessionId);
			return entity == null ? null : new OlmSessionRecord(entity.sessionId, entity.senderKey, entity.pickle, entity.lastUsed);
		});
	}

	@Override
	public void deleteOlmSession(String sessionId) {
		run(() -> dao.deleteOlmSession(sessionId));
	}

	@Override
	public List<OlmSessionRecord> olmSessions(String senderKey) {
		return call(() -> {
			List<OlmSessionRecord> out = new ArrayList<>();
			for (OlmSessionEntity entity : dao.olmSessions(senderKey)) {
				out.add(new OlmSessionRecord(entity.sessionId, entity.senderKey, entity.pickle, entity.lastUsed));
			}
			return out;
		});
	}

	@Override
	public void saveOlmSession(String sessionId, String senderKey, byte[] pickle) {
		run(() -> {
			OlmSessionEntity entity = new OlmSessionEntity();
			entity.sessionId = sessionId;
			entity.senderKey = senderKey;
			entity.pickle = pickle;
			entity.lastUsed = System.currentTimeMillis();
			dao.saveOlmSession(entity);
		});
	}

	@Override
	public byte[] megolmInbound(String sessionId) {
		return call(() -> {
			MegolmInboundEntity entity = dao.megolmInbound(sessionId);
			return entity == null ? null : entity.pickle;
		});
	}

	@Override
	public void saveMegolmInbound(String sessionId, String senderKey, String roomId, byte[] pickle) {
		run(() -> {
			MegolmInboundEntity entity = new MegolmInboundEntity();
			entity.sessionId = sessionId;
			entity.senderKey = senderKey;
			entity.roomId = roomId;
			entity.pickle = pickle;
			dao.saveMegolmInbound(entity);
		});
	}

	@Override
	public void deleteMegolmInbound(String sessionId) {
		run(() -> dao.deleteMegolmInbound(sessionId));
	}

	@Override
	public StoredInbound storedInbound(String sessionId) {
		return call(() -> {
			MegolmInboundEntity entity = dao.megolmInbound(sessionId);
			return entity == null ? null : new StoredInbound(entity.sessionId, entity.senderKey, entity.roomId, entity.pickle);
		});
	}

	@Override
	public List<StoredInbound> megolmInbounds() {
		return call(() -> {
			List<StoredInbound> out = new ArrayList<>();
			for (MegolmInboundEntity entity : dao.megolmInbounds()) {
				out.add(new StoredInbound(entity.sessionId, entity.senderKey, entity.roomId, entity.pickle));
			}
			return out;
		});
	}

	@Override
	public Outbound megolmOutbound(String roomId) {
		return call(() -> {
			MegolmOutboundEntity entity = dao.megolmOutbound(roomId);
			return entity == null ? null : new Outbound(entity.pickle, entity.sharedWith);
		});
	}

	@Override
	public void saveMegolmOutbound(String roomId, byte[] pickle, String sharedWith) {
		run(() -> {
			MegolmOutboundEntity entity = new MegolmOutboundEntity();
			entity.roomId = roomId;
			entity.pickle = pickle;
			entity.sharedWith = sharedWith;
			dao.saveMegolmOutbound(entity);
		});
	}

	@Override
	public void deleteMegolmOutbound(String roomId) {
		run(() -> dao.deleteMegolmOutbound(roomId));
	}

	@Override
	public Device device(String userId, String deviceId) {
		return call(() -> device(dao.device(userId, deviceId)));
	}

	@Override
	public List<Device> devicesOf(String userId) {
		return call(() -> {
			List<Device> out = new ArrayList<>();
			for (DeviceKeyEntity entity : dao.devicesOf(userId)) {
				Device device = device(entity);
					if (device != null) {
					out.add(device);
				}
			}
			return out;
		});
	}

	@Override
	public void setDeviceVerified(String userId, String deviceId, boolean verified) {
		run(() -> dao.setDeviceVerified(userId, deviceId, verified));
	}

	@Override
	public void saveDevices(String userId, List<Device> devices) {
		call(() -> {
			replaceDevices(userId, devices);
			return null;
		});
	}

	private void replaceDevices(String userId, List<Device> devices) {
		List<DeviceKeyEntity> entities = new ArrayList<>();
		for (Device device : devices) {
			DeviceKeyEntity entity = new DeviceKeyEntity();
			entity.userId = device.userId();
			entity.deviceId = device.deviceId();
			JsonArray algorithms = Json.array();
			for (String algorithm : device.algorithms()) {
				algorithms.add(algorithm);
			}
			entity.algorithms = algorithms.write();
			entity.curve25519 = device.curve25519();
			entity.ed25519 = device.ed25519();
			entity.displayName = device.displayName();
			entity.blocked = device.blocked();
			entity.verified = device.verified();
			entity.crossSigned = device.crossSigned();
			entities.add(entity);
		}
		dao.replaceDevices(userId, entities);
	}

	@Override
	public SecretStorageKey secretStorageKey() {
		return call(() -> {
			SecretStorageKeyEntity entity = dao.secretStorageKey();
			return entity == null || entity.key == null ? null : new SecretStorageKey(entity.keyId, entity.key);
		});
	}

	@Override
	public void saveSecretStorageKey(String keyId, byte[] key) {
		run(() -> {
			SecretStorageKeyEntity entity = new SecretStorageKeyEntity();
			entity.keyId = keyId;
			entity.key = key;
			dao.saveSecretStorageKey(entity);
		});
	}

	@Override
	public void clearSecretStorageKey() {
		run(dao::deleteSecretStorageKey);
	}

	@Override
	public String secret(String name) {
		return call(() -> {
			SecretEntity entity = dao.secret(name);
			return entity == null ? null : entity.value;
		});
	}

	@Override
	public void saveSecret(String name, String value) {
		run(() -> {
			SecretEntity entity = new SecretEntity();
			entity.name = name;
			entity.value = value;
			dao.saveSecret(entity);
		});
	}

	@Override
	public List<String> outdatedUsers() {
		return call(() -> {
			List<String> out = new ArrayList<>();
			for (OutdatedUserEntity entity : dao.outdatedUsers()) {
				out.add(entity.userId);
			}
			return out;
		});
	}

	@Override
	public void markOutdated(String userId) {
		run(() -> {
			OutdatedUserEntity entity = new OutdatedUserEntity();
			entity.userId = userId;
			dao.markOutdated(entity);
		});
	}

	@Override
	public void clearOutdated(String userId) {
		run(() -> dao.clearOutdated(userId));
	}

	private static Device device(DeviceKeyEntity entity) {
		if (entity == null) {
			return null;
		}
		List<String> algorithms = new ArrayList<>();
		JsonArray algorithmsJson = Json.parse(entity.algorithms).asArray();
		for (Json algorithm : algorithmsJson.values()) {
			algorithms.add(algorithm.asString());
		}
		return new Device(entity.userId, entity.deviceId, algorithms, entity.curve25519, entity.ed25519, entity.displayName, entity.blocked, entity.verified, entity.crossSigned);
	}
}
