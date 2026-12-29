package ru.rezvorck.valence.crypto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MemoryCryptoStore implements CryptoStore {
	private byte[] account;
	private boolean uploaded;
	private int onServer;
	private final Map<String, OlmSessionRecord> olm = new LinkedHashMap<>();
	private final Map<String, Inbound> inbound = new LinkedHashMap<>();
	private final Map<String, Outbound> outbound = new LinkedHashMap<>();
	private final Map<String, Map<String, Device>> devices = new LinkedHashMap<>();
	private final List<String> outdated = new ArrayList<>();
	private SecretStorageKey storageKey;
	private final Map<String, String> secrets = new LinkedHashMap<>();

	private record Inbound(String senderKey, String roomId, byte[] pickle) {}

	@Override
	public byte[] accountPickle() {
		return account;
	}

	@Override
	public void saveAccountPickle(byte[] pickle) {
		account = pickle;
	}

	@Override
	public boolean deviceKeysUploaded() {
		return uploaded;
	}

	@Override
	public void setDeviceKeysUploaded(boolean value) {
		uploaded = value;
	}

	@Override
	public int oneTimeKeysOnServer() {
		return onServer;
	}

	@Override
	public void setOneTimeKeysOnServer(int count) {
		onServer = count;
	}

	@Override
	public OlmSessionRecord olmSession(String sessionId) {
		return olm.get(sessionId);
	}

	@Override
	public void deleteOlmSession(String sessionId) {
		olm.remove(sessionId);
	}

	@Override
	public List<OlmSessionRecord> olmSessions(String senderKey) {
		List<OlmSessionRecord> out = new ArrayList<>();
		for (OlmSessionRecord record : olm.values()) {
			if (record.senderKey().equals(senderKey)) {
				out.add(record);
			}
		}
		return out;
	}

	@Override
	public void saveOlmSession(String sessionId, String senderKey, byte[] pickle) {
		olm.put(sessionId, new OlmSessionRecord(sessionId, senderKey, pickle, System.currentTimeMillis()));
	}

	@Override
	public byte[] megolmInbound(String sessionId) {
		Inbound in = inbound.get(sessionId);
		return in == null ? null : in.pickle();
	}

	@Override
	public void saveMegolmInbound(String sessionId, String senderKey, String roomId, byte[] pickle) {
		inbound.put(sessionId, new Inbound(senderKey, roomId, pickle));
	}

	@Override
	public void deleteMegolmInbound(String sessionId) {
		inbound.remove(sessionId);
	}

	@Override
	public StoredInbound storedInbound(String sessionId) {
		Inbound in = inbound.get(sessionId);
		return in == null ? null : new StoredInbound(sessionId, in.senderKey(), in.roomId(), in.pickle());
	}

	@Override
	public List<StoredInbound> megolmInbounds() {
		List<StoredInbound> out = new ArrayList<>();
		for (Map.Entry<String, Inbound> entry : inbound.entrySet()) {
			out.add(new StoredInbound(entry.getKey(), entry.getValue().senderKey(), entry.getValue().roomId(), entry.getValue().pickle()));
		}
		return out;
	}

	@Override
	public Outbound megolmOutbound(String roomId) {
		return outbound.get(roomId);
	}

	@Override
	public void saveMegolmOutbound(String roomId, byte[] pickle, String sharedWith) {
		outbound.put(roomId, new Outbound(pickle, sharedWith));
	}

	@Override
	public void deleteMegolmOutbound(String roomId) {
		outbound.remove(roomId);
	}

	@Override
	public Device device(String userId, String deviceId) {
		Map<String, Device> ofUser = devices.get(userId);
		return ofUser == null ? null : ofUser.get(deviceId);
	}

	@Override
	public List<Device> devicesOf(String userId) {
		Map<String, Device> ofUser = devices.get(userId);
		return ofUser == null ? new ArrayList<>() : new ArrayList<>(ofUser.values());
	}

	@Override
	public void setDeviceVerified(String userId, String deviceId, boolean verified) {
		Device device = device(userId, deviceId);
		if (device != null) {
			devices.get(userId).put(deviceId, new Device(userId, deviceId, device.algorithms(), device.curve25519(), device.ed25519(), device.displayName(), device.blocked(), verified, device.crossSigned()));
		}
	}

	@Override
	public void saveDevices(String userId, List<Device> list) {
		Map<String, Device> ofUser = new LinkedHashMap<>();
		for (Device device : list) {
			ofUser.put(device.deviceId(), device);
		}
		devices.put(userId, ofUser);
	}

	@Override
	public SecretStorageKey secretStorageKey() {
		return storageKey;
	}

	@Override
	public void saveSecretStorageKey(String keyId, byte[] key) {
		storageKey = new SecretStorageKey(keyId, key);
	}

	@Override
	public void clearSecretStorageKey() {
		storageKey = null;
	}

	@Override
	public String secret(String name) {
		return secrets.get(name);
	}

	@Override
	public void saveSecret(String name, String value) {
		secrets.put(name, value);
	}

	@Override
	public List<String> outdatedUsers() {
		return new ArrayList<>(outdated);
	}

	@Override
	public void markOutdated(String userId) {
		if (!outdated.contains(userId)) {
			outdated.add(userId);
		}
	}

	@Override
	public void clearOutdated(String userId) {
		outdated.remove(userId);
	}
}
