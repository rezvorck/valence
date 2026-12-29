package ru.rezvorck.valence.crypto;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import ru.rezvorck.valence.crypto.megolm.MegolmInboundSession;
import ru.rezvorck.valence.crypto.megolm.MegolmOutboundSession;
import ru.rezvorck.valence.crypto.olm.OlmAccount;
import ru.rezvorck.valence.crypto.olm.OlmSession;
import ru.rezvorck.valence.crypto.primitives.Ed25519;
import ru.rezvorck.valence.json.CanonicalJson;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class CryptoEngine {
	public static final String OLM_ALGORITHM = "m.olm.v1.curve25519-aes-sha2";
	public static final String MEGOLM_ALGORITHM = "m.megolm.v1.aes-sha2";
	public static final String ONE_TIME_KEY_ALGORITHM = "signed_curve25519";

	public static final int ONE_TIME_KEY_TARGET = 40;
	public static final int ONE_TIME_KEY_LOW = 20;
	private static final String DEVICE_KEY_ALGORITHM = "ed25519";

	public interface Listener {
		void onError(String message, Throwable error);

		default void onInfo(String message) {
		}
	}

	public enum Status { OK, WAITING, ERROR }

	public record Decrypted(Status status, String type, JsonObject content, String error) {}

	private final CryptoStore store;
	private final CryptoTransport transport;
	private final String userId;
	private final String deviceId;
	private Listener listener = (message, error) -> {};
	private OlmAccount account;

	public CryptoEngine(CryptoStore store, CryptoTransport transport, String userId, String deviceId) {
		this.store = store;
		this.transport = transport;
		this.userId = userId;
		this.deviceId = deviceId;
	}

	public void setListener(Listener listener) {
		this.listener = listener == null ? (message, error) -> {} : listener;
	}

	public String userId() {
		return userId;
	}

	public String deviceId() {
		return deviceId;
	}

	public synchronized OlmAccount account() {
		if (account == null) {
			byte[] pickle = store.accountPickle();
			boolean rewrite = pickle == null;
			if (rewrite) {
				account = new OlmAccount();
			} else {
				try {
					account = OlmAccount.fromPickle(pickle);
				} catch (IllegalArgumentException e) {
					listener.onError("the stored account is unreadable; a new device identity is created", e);
					account = new OlmAccount();
					store.setDeviceKeysUploaded(false);
					store.setOneTimeKeysOnServer(0);
					rewrite = true;
				}
				if (account.keysDropped()) {
					listener.onError("the stored one-time keys are unreadable; they are dropped and the server pool is topped up", null);
					rewrite = true;
				}
			}
			if (rewrite) {
				saveAccount();
			}
		}
		return account;
	}

	private void saveAccount() {
		store.saveAccountPickle(account.pickle());
	}

	public String identityKey() {
		return ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(account().curve25519PublicKey());
	}

	public synchronized void start() throws IOException {
		account();
		if (!store.deviceKeysUploaded()) {
			Map<String, byte[]> keys = account.generateOneTimeKeys(ONE_TIME_KEY_TARGET - store.oneTimeKeysOnServer());
			store.setOneTimeKeysOnServer(transport.uploadKeys(deviceKeysJson(), oneTimeKeysJson(keys)));
			store.setDeviceKeysUploaded(true);
			saveAccount();
		} else {
			transport.uploadKeys(deviceKeysJson(), null);
		}
		topUpOneTimeKeys();
		refreshOutdatedDeviceLists();
	}

	public JsonObject sign(JsonObject document) {
		byte[] signature = account().sign(CanonicalJson.forSignature(document).getBytes(java.nio.charset.StandardCharsets.UTF_8));
		JsonObject signatures = document.objectOr("signatures", null);
		if (signatures == null) {
			signatures = Json.object();
			document.put("signatures", signatures);
		}
		JsonObject mine = signatures.objectOr(userId, null);
		if (mine == null) {
			mine = Json.object();
			signatures.put(userId, mine);
		}
		mine.put(DEVICE_KEY_ALGORITHM + ":" + deviceId, ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(signature));
		return document;
	}

	public JsonObject deviceKeysJson() {
		JsonObject keys = Json.object();
		keys.put("curve25519:" + deviceId, identityKey());
		keys.put("ed25519:" + deviceId, ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(account().ed25519PublicKey()));
		JsonObject document = Json.object();
		document.put("user_id", userId);
		document.put("device_id", deviceId);
		JsonArray algorithms = Json.array();
		algorithms.add(OLM_ALGORITHM);
		algorithms.add(MEGOLM_ALGORITHM);
		document.put("algorithms", algorithms);
		document.put("keys", keys);
		return sign(document);
	}

	public JsonObject oneTimeKeysJson(Map<String, byte[]> publicKeys) {
		JsonObject out = Json.object();
		for (Map.Entry<String, byte[]> entry : publicKeys.entrySet()) {
			JsonObject key = sign(Json.object().put("key", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(entry.getValue())));
			out.put(ONE_TIME_KEY_ALGORITHM + ":" + entry.getKey(), key);
		}
		byte[] fallback = fallbackKey();
		if (fallback != null) {
			JsonObject key = sign(Json.object().put("key", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(fallback)));
			out.put(ONE_TIME_KEY_ALGORITHM + ":" + account.fallbackKeyId(), key);
		}
		return out;
	}

	private byte[] fallbackKey() {
		return account.fallbackPublicKey();
	}

	public synchronized void topUpOneTimeKeys() throws IOException {
		int onServer = store.oneTimeKeysOnServer();
		if (onServer >= ONE_TIME_KEY_LOW) {
			return;
		}
		if (account.fallbackKeyId() == null) {
			account.generateFallbackKey();
			saveAccount();
		}
		Map<String, byte[]> keys = account.generateOneTimeKeys(ONE_TIME_KEY_TARGET - onServer);
		saveAccount();
		store.setOneTimeKeysOnServer(transport.uploadKeys(null, oneTimeKeysJson(keys)));
	}

	public synchronized void onOneTimeKeyCount(int signedCurve25519Count) throws IOException {
		store.setOneTimeKeysOnServer(signedCurve25519Count);
		topUpOneTimeKeys();
	}

	public void onDeviceLists(List<String> changed, List<String> left) {
		for (String user : changed) {
			store.markOutdated(user);
		}
		for (String user : left) {
			store.saveDevices(user, List.of());
			store.clearOutdated(user);
		}
	}

	public List<CryptoStore.Device> devicesOf(String userId) {
		return store.devicesOf(userId);
	}

	public void refreshOutdatedDeviceLists() throws IOException {
		for (int round = 0; round < 3; round++) {
			List<String> outdated = store.outdatedUsers();
			if (outdated.isEmpty()) {
				return;
			}
			JsonObject request = Json.object();
			for (String user : outdated) {
				request.put(user, Json.array());
			}
			storeDevicesFrom(transport.queryKeys(request));
		}
	}

	public void storeDevicesFrom(JsonObject response) {
		JsonObject deviceKeys = response.objectOr("device_keys", Json.object());
		for (String user : deviceKeys.keys()) {
			JsonObject devices = deviceKeys.objectOr(user, null);
			JsonObject master = CrossSigning.masterOf(response, user);
			boolean chain = CrossSigning.chainHolds(user, master, CrossSigning.selfSigningOf(response, user)) && masterTrusted(user, CrossSigning.publicKey(master));
			List<CryptoStore.Device> found = new ArrayList<>();
			if (devices != null) {
				for (String device : devices.keys()) {
					JsonObject keys = devices.objectOr(device, null);
					CryptoStore.Device parsed = keys == null ? null : parseDevice(user, device, keys, chain && CrossSigning.deviceSigned(user, CrossSigning.selfSigningOf(response, user), keys));
					if (parsed != null) {
						found.add(parsed);
					}
				}
			}
			int seen = devices == null ? 0 : devices.keys().size();
			if (seen != found.size()) {
				listener.onInfo("devices of " + user + ": the server lists " + seen + ", kept " + found.size());
			}
			store.saveDevices(user, found);
			store.clearOutdated(user);
		}
	}

	private static String trustedMasterName(String user) {
		return "trusted_master:" + user;
	}

	public boolean userVerified(String user) {
		if (user == null || user.isEmpty()) {
			return false;
		}
		if (user.equals(userId)) {
			return crossSigningSeed(SecretStorage.SECRET_CROSS_SIGNING_MASTER) != null;
		}
		return store.secret(trustedMasterName(user)) != null;
	}

	private boolean masterTrusted(String user, String masterPublic) {
		if (masterPublic == null || masterPublic.isEmpty()) {
			return false;
		}
		if (user.equals(userId)) {
			byte[] seed = crossSigningSeed(SecretStorage.SECRET_CROSS_SIGNING_MASTER);
			return seed != null && masterPublic.equals(ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Ed25519.publicKey(seed)));
		}
		return masterPublic.equals(store.secret(trustedMasterName(user)));
	}

	private byte[] crossSigningSeed(String name) {
		String secret = store.secret(name);
		if (secret == null) {
			return null;
		}
		try {
			byte[] seed = Base64.getDecoder().decode(secret.trim());
			return seed.length == 32 ? seed : null;
		} catch (IllegalArgumentException e) {
			try {
				StringBuilder complete = new StringBuilder(secret.trim());
				while (complete.length() % 4 != 0) {
					complete.append('=');
				}
				byte[] seed = Base64.getDecoder().decode(complete.toString());
				return seed.length == 32 ? seed : null;
			} catch (IllegalArgumentException unpadded) {
				listener.onError("the cross-signing secret " + name + " is not a key", null);
				return null;
			}
		}
	}

	private String ourMasterPublic() {
		byte[] seed = crossSigningSeed(SecretStorage.SECRET_CROSS_SIGNING_MASTER);
		return seed == null ? null : ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Ed25519.publicKey(seed));
	}

	public synchronized boolean crossSignOwnDevice() throws IOException {
		byte[] seed = crossSigningSeed(SecretStorage.SECRET_CROSS_SIGNING_SELF);
		if (seed == null) {
			return false;
		}
		JsonObject request = Json.object().put(userId, Json.array().add(deviceId));
		JsonObject response = transport.queryKeys(request);
		JsonObject published = response.objectOr("device_keys", Json.object()).objectOr(userId, Json.object()).objectOr(deviceId, null);
		if (published == null) {
			return false;
		}
		String publicKey = ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Ed25519.publicKey(seed));
		if (!CrossSigning.signedBy(userId, published, publicKey)) {
			JsonArray signatures = Json.array();
			signatures.add(CrossSigning.deviceSignature(userId, deviceId, published, seed));
			JsonObject failures = transport.uploadSignatures(signatures);
			if (failures.size() > 0) {
				listener.onError("the signature of this device was not accepted: " + failures.write(), null);
			} else {
				listener.onInfo("this device is signed with the self-signing key and published");
			}
			response = transport.queryKeys(request);
		}
		storeDevicesFrom(response);
		return true;
	}

	public void refreshDevicesOf(String user) throws IOException {
		store.markOutdated(user);
		refreshOutdatedDeviceLists();
	}

	public synchronized void rotateOutbound(String roomId) {
		store.deleteMegolmOutbound(roomId);
	}

	private CryptoStore.Device parseDevice(String user, String device, JsonObject keys, boolean crossSigned) {
		String ed25519 = keys.objectOr("keys", Json.object()).stringOr("ed25519:" + device, null);
		String curve25519 = keys.objectOr("keys", Json.object()).stringOr("curve25519:" + device, null);
		JsonArray algorithms = keys.arrayOr("algorithms", Json.array());
		List<String> supported = new ArrayList<>();
		for (Json algorithm : algorithms.values()) {
			supported.add(algorithm.asString());
		}
		if (ed25519 == null || curve25519 == null) {
			return null;
		}
		byte[] ed25519Key;
		byte[] signature;
		try {
			ed25519Key = Base64.getDecoder().decode(ed25519);
			String signatureText = keys.objectOr("signatures", Json.object()).objectOr(user, Json.object()).stringOr("ed25519:" + device, null);
			if (signatureText == null) {
				return null;
			}
			signature = Base64.getDecoder().decode(signatureText);
		} catch (IllegalArgumentException e) {
			return null;
		}
		boolean verified = false;
		try {
			verified = Ed25519.verify(ed25519Key, CanonicalJson.forSignature(keys).getBytes(java.nio.charset.StandardCharsets.UTF_8), signature);
		} catch (IllegalArgumentException e) {
		}
		if (!verified) {
			listener.onError("device " + user + "/" + device + " has an invalid self-signature; ignored", null);
			return null;
		}
		JsonObject unsigned = keys.objectOr("unsigned", null);

		CryptoStore.Device known = store.device(user, device);
		return new CryptoStore.Device(user, device, supported, curve25519, ed25519, unsigned == null ? null : unsigned.stringOr("device_display_name", null),
				known != null && known.blocked(), known != null && known.verified(), crossSigned);
	}

	public synchronized boolean onToDevice(String sender, String type, JsonObject content) {
		if ("m.room.encrypted".equals(type)) {
			handleRoomEncrypted(sender, content);
			return true;
		}
		if (type.startsWith("m.key.verification.")) {
			onVerificationMessage(sender, type, content);
			return true;
		}
		if ("m.secret.request".equals(type)) {
			onSecretRequest(sender, null, content);
			return true;
		}
		if ("m.secret.send".equals(type)) {
			return true;
		}
		if ("m.room_key.request".equals(type)) {
			onRoomKeyRequest(sender, content);
			return true;
		}
		if ("m.room_key.withheld".equals(type) || "m.room_key".equals(type)) {
			return true;
		}
		if (callKeys(type)) {
			toDeviceListener.onToDevice(sender, type, content, false);
			return true;
		}
		return false;
	}

	private void handleRoomEncrypted(String sender, JsonObject content) {
		if (!OLM_ALGORITHM.equals(content.stringOr("algorithm", ""))) {
			listener.onError("unknown olm algorithm " + content.stringOr("algorithm", ""), null);
			return;
		}
		String senderKey = content.stringOr("sender_key", null);
		JsonObject forUs = content.objectOr("ciphertext", Json.object()).objectOr(identityKey(), null);
		if (senderKey == null || forUs == null) {
			return;
		}
		Long messageType = forUs.longOr("type", null);
		String body = forUs.stringOr("body", null);
		if (messageType == null || body == null) {
			return;
		}
		byte[] plaintext = null;
		try {
			if (messageType == OlmSession.MESSAGE_TYPE_PREKEY) {
				byte[] message = Base64.getDecoder().decode(body);
				byte[] oneTimePublic = OlmSession.preKeyOneTimeKey(message);
				byte[] oneTimePrivate = oneTimePublic == null ? null : account().lookupPrivateKey(oneTimePublic);
				if (oneTimePrivate != null) {
					try {
						OlmSession session = OlmSession.inbound(account().curve25519Private(), oneTimePrivate, message);
						plaintext = session.firstPlaintext();
						saveSession(session, senderKey);
						account.forgetOneTimeKey(oneTimePublic);
						saveAccount();
					} catch (OlmSession.OlmException e) {
						listener.onError("a pre-key message for one of our keys failed to decrypt", e);
					}
				}
			}
			if (plaintext == null) {
				for (CryptoStore.OlmSessionRecord record : store.olmSessions(senderKey)) {
					OlmSession session;
					try {
						session = OlmSession.fromPickle(record.pickle());
					} catch (IllegalArgumentException e) {
						listener.onError("a stored olm session is unreadable; dropped", e);
						store.deleteOlmSession(record.sessionId());
						continue;
					}
					try {
						plaintext = session.decrypt(Base64.getDecoder().decode(body));
						saveSession(session, senderKey);
						break;
					} catch (OlmSession.OlmException | IllegalArgumentException e) {
					}
				}
			}
		} catch (IllegalArgumentException e) {
			listener.onError("malformed olm message", e);
			return;
		}
		if (plaintext == null) {
			listener.onError("an olm message from " + sender + " could not be decrypted", null);
			return;
		}
		JsonObject inner;
		try {
			inner = Json.parse(new String(plaintext, java.nio.charset.StandardCharsets.UTF_8)).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			listener.onError("an olm plaintext is not JSON", e);
			return;
		}
		String innerSenderKey = inner.stringOr("sender_key", null);
		if (!sender.equals(inner.stringOr("sender", "")) || (innerSenderKey != null && !innerSenderKey.equals(senderKey))) {
			listener.onError("an olm message's sender does not match its keys", null);
			return;
		}
		if (!olmPayloadForUs(inner, sender, senderKey)) {
			return;
		}
		if (callKeys(inner.stringOr("type", ""))) {
			toDeviceListener.onToDevice(sender, inner.stringOr("type", ""), inner.objectOr("content", Json.object()), true);
			return;
		}
		if ("m.forwarded_room_key".equals(inner.stringOr("type", ""))) {
			forwardedRoomKey(sender, senderKey, inner.objectOr("content", Json.object()));
		}
		if ("m.secret.send".equals(inner.stringOr("type", ""))) {
			secretReceived(sender, senderKey, inner.objectOr("content", Json.object()));
		}
		if ("m.secret.request".equals(inner.stringOr("type", ""))) {
			onSecretRequest(sender, senderKey, inner.objectOr("content", Json.object()));
		}
		if ("m.room_key".equals(inner.stringOr("type", ""))) {
			JsonObject key = inner.objectOr("content", Json.object());
			if (MEGOLM_ALGORITHM.equals(key.stringOr("algorithm", ""))) {
				try {
					MegolmInboundSession inbound = MegolmInboundSession.fromSessionKey(Base64.getDecoder().decode(key.stringOr("session_key", "")));

					if (!holdsSession(inbound.sessionId(), inbound.firstKnownIndex())) {
						store.saveMegolmInbound(inbound.sessionId(), senderKey, key.stringOr("room_id", ""), inbound.pickle());
						imported++;
					}
				} catch (MegolmInboundSession.MegolmException | IllegalArgumentException e) {
					listener.onError("a room key from " + sender + " is invalid", e);
				}
			}
		}
	}

	private void saveSession(OlmSession session, String senderKey) {
		store.saveOlmSession(session.sessionId(), senderKey, session.pickle());
	}

	public synchronized Decrypted decryptRoomEvent(String roomId, String eventType, JsonObject content) {
		if (!"m.room.encrypted".equals(eventType)) {
			return new Decrypted(Status.OK, eventType, content, null);
		}
		if (!MEGOLM_ALGORITHM.equals(content.stringOr("algorithm", ""))) {
			return new Decrypted(Status.ERROR, null, null, "unknown algorithm " + content.stringOr("algorithm", ""));
		}

		String sessionId = content.stringOr("session_id", "").replace("=", "");
		byte[] pickle = store.megolmInbound(sessionId);
		if (pickle == null) {
			return new Decrypted(Status.WAITING, null, null, "no session " + sessionId);
		}
		MegolmInboundSession inbound;
		try {
			inbound = MegolmInboundSession.fromPickle(pickle);
		} catch (IllegalArgumentException e) {
			listener.onError("the stored megolm session " + sessionId + " is unreadable; dropped", e);
			store.deleteMegolmInbound(sessionId);
			return new Decrypted(Status.WAITING, null, null, "unreadable session " + sessionId);
		}
		try {
			MegolmInboundSession.Decrypted result = inbound.decrypt(Base64.getDecoder().decode(content.stringOr("ciphertext", "")));
			store.saveMegolmInbound(sessionId, null, roomId, inbound.pickle());
			JsonObject payload = Json.parse(new String(result.plaintext, java.nio.charset.StandardCharsets.UTF_8)).asObject();
			if (!roomId.equals(payload.stringOr("room_id", ""))) {
				return new Decrypted(Status.ERROR, null, null, "the event was encrypted for another room");
			}
			return new Decrypted(Status.OK, payload.stringOr("type", ""), payload.objectOr("content", Json.object()), null);
		} catch (MegolmInboundSession.MegolmException | JsonParseException | IllegalArgumentException | IllegalStateException e) {
			return new Decrypted(Status.ERROR, null, null, e.getMessage());
		}
	}

	public synchronized JsonObject encryptRoomEvent(String roomId, String eventType, JsonObject content, List<CryptoStore.Device> devices) throws IOException {
		MegolmOutboundSession session = outbound(roomId);
		Set<String> shared = new LinkedHashSet<>();
		JsonArray sharedJson = Json.parse(store.megolmOutbound(roomId).sharedWith()).asArray();
		for (Json entry : sharedJson.values()) {
			shared.add(entry.asString());
		}
		List<CryptoStore.Device> targets = new ArrayList<>();
		for (CryptoStore.Device device : devices) {
			if (device.userId().equals(userId) && device.deviceId().equals(deviceId)) {
				continue;
			}
			if (device.supportsEncryption()) {
				targets.add(device);
			}
		}
		Map<String, List<CryptoStore.Device>> needingKey = new LinkedHashMap<>();
		for (CryptoStore.Device device : targets) {
			String key = device.userId() + "|" + device.deviceId();
			if (!shared.contains(key) && store.olmSessions(device.curve25519()).isEmpty()) {
				needingKey.computeIfAbsent(device.userId(), user -> new ArrayList<>()).add(device);
			}
		}
		JsonObject claimed = Json.object();
		if (!needingKey.isEmpty()) {
			JsonObject request = Json.object();
			for (Map.Entry<String, List<CryptoStore.Device>> entry : needingKey.entrySet()) {
				JsonObject devicesOfUser = Json.object();
				for (CryptoStore.Device device : entry.getValue()) {
					devicesOfUser.put(device.deviceId(), ONE_TIME_KEY_ALGORITHM);
				}
				request.put(entry.getKey(), devicesOfUser);
			}
			claimed = transport.claimKeys(request);
		}
		JsonObject messages = Json.object();
		JsonArray nowShared = Json.array();
		for (CryptoStore.Device device : targets) {
			String key = device.userId() + "|" + device.deviceId();
			if (shared.contains(key)) {
				continue;
			}
			OlmSession olm = storedOlmSession(device.curve25519());
			if (olm == null) {
				String oneTimeKey = claimedOneTimeKey(claimed, device.userId(), device.deviceId());
				if (oneTimeKey == null) {
					listener.onError("no one-time key for " + key + "; the device will not read the room", null);
					continue;
				}
				olm = OlmSession.outbound(account().curve25519Private(), Base64.getDecoder().decode(device.curve25519()), Base64.getDecoder().decode(oneTimeKey));
			}
			JsonObject roomKey = olmPayload(device, "m.room_key", Json.object().put("algorithm", MEGOLM_ALGORITHM).put("room_id", roomId).put("session_id", session.sessionId()).put("session_key", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(session.sessionKey())));
			byte[] encrypted = olm.encrypt(roomKey.write().getBytes(java.nio.charset.StandardCharsets.UTF_8));
			JsonObject message = olmEnvelope(olm, device.curve25519(), encrypted);
			JsonObject ofUser = messages.objectOr(device.userId(), null);
			if (ofUser == null) {
				ofUser = Json.object();
				messages.put(device.userId(), ofUser);
			}
			ofUser.put(device.deviceId(), message);
			saveSession(olm, device.curve25519());
			nowShared.add(key);
		}
		if (messages.size() > 0) {
			transport.sendToDevice("m.room.encrypted", UUID.randomUUID().toString(), messages);
		}
		JsonArray all = Json.array();
		for (String key : shared) {
			all.add(key);
		}
		for (Json key : nowShared.values()) {
			all.add(key);
		}
		JsonObject payload = Json.object();
		payload.put("type", eventType);
		payload.put("content", content);
		payload.put("room_id", roomId);
		String ciphertext = ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(session.encrypt(payload.write().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		store.saveMegolmOutbound(roomId, session.pickle(), all.write());
		JsonObject encrypted = Json.object();
		encrypted.put("algorithm", MEGOLM_ALGORITHM);
		encrypted.put("sender_key", identityKey());
		encrypted.put("ciphertext", ciphertext);
		encrypted.put("session_id", session.sessionId());
		encrypted.put("device_id", deviceId);
		JsonObject relatesTo = content.objectOr("m.relates_to", null);
		if (relatesTo != null) {
			encrypted.put("m.relates_to", relatesTo);
		}
		return encrypted;
	}

	private static String claimedOneTimeKey(JsonObject claimed, String user, String device) {
		JsonObject ofDevice = claimed.objectOr(user, Json.object()).objectOr(device, null);
		if (ofDevice == null) {
			return null;
		}
		for (String id : ofDevice.keys()) {
			if (id.startsWith(ONE_TIME_KEY_ALGORITHM)) {
				return ofDevice.objectOr(id, Json.object()).stringOr("key", null);
			}
		}
		return null;
	}

	private OlmSession storedOlmSession(String senderKey) {
		for (CryptoStore.OlmSessionRecord record : store.olmSessions(senderKey)) {
			try {
				return OlmSession.fromPickle(record.pickle());
			} catch (IllegalArgumentException e) {
				listener.onError("a stored olm session is unreadable; dropped", e);
				store.deleteOlmSession(record.sessionId());
			}
		}
		return null;
	}

	public synchronized int sendOlmToDevice(Map<String, List<String>> devices, String type, JsonObject content) throws IOException {
		JsonObject request = Json.object();
		for (Map.Entry<String, List<String>> entry : devices.entrySet()) {
			Set<String> known = new LinkedHashSet<>();
			for (CryptoStore.Device device : store.devicesOf(entry.getKey())) {
				known.add(device.deviceId());
			}
			if (!known.containsAll(entry.getValue())) {
				request.put(entry.getKey(), Json.array());
			}
		}
		if (request.size() > 0) {
			storeDevicesFrom(transport.queryKeys(request));
		}
		int sent = 0;
		for (Map.Entry<String, List<String>> entry : devices.entrySet()) {
			for (CryptoStore.Device device : store.devicesOf(entry.getKey())) {
				if (entry.getValue().contains(device.deviceId()) && device.supportsEncryption() && sendOlm(device, type, content)) {
					sent++;
				}
			}
		}
		return sent;
	}

	private JsonObject olmPayload(CryptoStore.Device device, String type, JsonObject content) {
		JsonObject payload = Json.object();
		payload.put("type", type);
		payload.put("content", content);
		payload.put("sender", userId);
		payload.put("sender_device", deviceId);
		payload.put("keys", Json.object().put("ed25519", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(account().ed25519PublicKey())));
		payload.put("recipient", device.userId());
		payload.put("recipient_keys", Json.object().put("ed25519", unpadded(device.ed25519())));
		return payload;
	}

	private boolean olmPayloadForUs(JsonObject inner, String sender, String senderKey) {
		String recipient = inner.stringOr("recipient", null);
		String recipientKey = inner.objectOr("recipient_keys", Json.object()).stringOr("ed25519", null);
		if ((recipient != null && !recipient.equals(userId)) || (recipientKey != null && !unpadded(recipientKey).equals(ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(account().ed25519PublicKey())))) {
			listener.onError("an olm message was encrypted for another device", null);
			return false;
		}
		String senderEd25519 = inner.objectOr("keys", Json.object()).stringOr("ed25519", null);
		if (senderEd25519 != null) {
			for (CryptoStore.Device device : store.devicesOf(sender)) {
				if (device.curve25519() != null && device.curve25519().equals(senderKey) && device.ed25519() != null
						&& !unpadded(device.ed25519()).equals(unpadded(senderEd25519))) {
					listener.onError("an olm message's signing key does not belong to the device that sent it", null);
					return false;
				}
			}
		}
		return true;
	}

	private static String unpadded(String base64) {
		return base64 == null ? null : base64.replace("=", "");
	}

	private JsonObject olmEnvelope(OlmSession olm, String recipientKey, byte[] encrypted) {
		JsonObject message = Json.object();
		message.put("algorithm", OLM_ALGORITHM);
		message.put("sender_key", identityKey());
		message.put("ciphertext", Json.object().put(recipientKey, Json.object().put("type", olm.messageType()).put("body", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(encrypted))));
		return message;
	}

	private boolean sendOlm(CryptoStore.Device device, String type, JsonObject content) throws IOException {
		OlmSession olm = storedOlmSession(device.curve25519());
		if (olm == null) {
			JsonObject request = Json.object().put(device.userId(), Json.object().put(device.deviceId(), ONE_TIME_KEY_ALGORITHM));
			String oneTimeKey = claimedOneTimeKey(transport.claimKeys(request), device.userId(), device.deviceId());
			if (oneTimeKey == null) {
				return false;
			}
			olm = OlmSession.outbound(account().curve25519Private(), Base64.getDecoder().decode(device.curve25519()), Base64.getDecoder().decode(oneTimeKey));
		}
		byte[] encrypted = olm.encrypt(olmPayload(device, type, content).write().getBytes(java.nio.charset.StandardCharsets.UTF_8));
		transport.sendToDevice("m.room.encrypted", UUID.randomUUID().toString(), Json.object().put(device.userId(), Json.object().put(device.deviceId(), olmEnvelope(olm, device.curve25519(), encrypted))));
		saveSession(olm, device.curve25519());
		return true;
	}

	public synchronized int shareRoomHistory(String roomId, List<CryptoStore.Device> devices) throws IOException {
		CryptoStore.Outbound stored = store.megolmOutbound(roomId);
		if (stored == null) {
			return 0;
		}
		MegolmOutboundSession session;
		try {
			session = MegolmOutboundSession.fromPickle(stored.pickle());
		} catch (IllegalArgumentException e) {
			return 0;
		}
		byte[] pickle = store.megolmInbound(session.sessionId());
		if (pickle == null) {
			return 0;
		}
		MegolmInboundSession inbound;
		try {
			inbound = MegolmInboundSession.fromPickle(pickle);
		} catch (IllegalArgumentException e) {
			return 0;
		}
		JsonObject key = Json.object().put("algorithm", MEGOLM_ALGORITHM).put("room_id", roomId).put("session_id", session.sessionId())
				.put("session_key", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(session.sessionKeyAt(inbound.earliestRatchet(), inbound.firstKnownIndex())));
		int sent = 0;
		for (CryptoStore.Device device : devices) {
			if (device.userId().equals(userId) && device.deviceId().equals(deviceId)) {
				continue;
			}
			if (device.supportsEncryption() && sendOlm(device, "m.room_key", key)) {
				sent++;
			}
		}
		return sent;
	}

	private MegolmOutboundSession outbound(String roomId) {
		CryptoStore.Outbound stored = store.megolmOutbound(roomId);
		MegolmOutboundSession session = null;
		if (stored != null) {
			try {
				session = MegolmOutboundSession.fromPickle(stored.pickle());
			} catch (IllegalArgumentException e) {
				listener.onError("the room's stored outbound session is unreadable; a new one is created", e);
			}
		}
		if (session == null || session.shouldRotate()) {
			session = new MegolmOutboundSession();
			MegolmInboundSession own;
			try {
				own = MegolmInboundSession.fromSessionKey(session.sessionKey());
			} catch (MegolmInboundSession.MegolmException e) {
				throw new IllegalStateException(e);
			}
			store.saveMegolmInbound(session.sessionId(), identityKey(), roomId, own.pickle());
			store.saveMegolmOutbound(roomId, session.pickle(), "[]");
		}
		return session;
	}

	public record UnlockResult(String keyId, String keyName, List<String> secrets) {}

	public boolean secretStorageUnlocked() {
		return store.secretStorageKey() != null;
	}

	public boolean holdsBackupKey() {
		return store.secret(SecretStorage.SECRET_MEGOLM_BACKUP) != null;
	}

	public String secret(String name) {
		return store.secret(name);
	}

	public SecretStorage.KeyDescription defaultKey() throws IOException, SecretStorage.SecretStorageException {
		JsonObject defaultKey = transport.accountData(SecretStorage.DEFAULT_KEY_TYPE);
		String keyId = defaultKey.stringOr("key", null);
		if (keyId == null) {
			return null;
		}
		return SecretStorage.parseKeyDescription(keyId, transport.accountData(SecretStorage.KEY_TYPE_PREFIX + keyId));
	}

	public synchronized UnlockResult unlockSecretStorage(String input) throws IOException, SecretStorage.SecretStorageException {
		SecretStorage.KeyDescription description = defaultKey();
		if (description == null) {
			throw new SecretStorage.SecretStorageException("the account has no secret storage");
		}
		byte[] key = SecretStorage.unlock(input, description);
		List<String> found = new ArrayList<>();
		int present = 0;
		for (String name : SecretStorage.DEFAULT_SECRETS) {
			JsonObject encrypted = transport.accountData(name).objectOr("encrypted", Json.object()).objectOr(description.keyId(), null);
			if (encrypted == null) {
				continue;
			}
			present++;
			try {
				store.saveSecret(name, new String(SecretStorage.decrypt(key, name, encrypted), java.nio.charset.StandardCharsets.UTF_8));
				found.add(name);
			} catch (SecretStorage.SecretStorageException e) {
				listener.onError("the secret " + name + " failed to decrypt", e);
			}
		}
		if (present > 0 && found.isEmpty()) {
			throw new SecretStorage.SecretStorageException("the key does not decrypt the stored secrets");
		}
		store.saveSecretStorageKey(description.keyId(), key);
		return new UnlockResult(description.keyId(), description.name(), found);
	}

	public synchronized String recoveryKey() {
		CryptoStore.SecretStorageKey stored = store.secretStorageKey();
		return stored == null ? null : SecretStorage.keyToBase58(stored.key());
	}

	public record KeyRotation(String keyId, String recoveryKey, int moved, int present, boolean hadOld, boolean oldRemoved) {}

	public synchronized int heldSecrets() {
		int count = 0;
		for (String name : SecretStorage.DEFAULT_SECRETS) {
			if (store.secret(name) != null) {
				count++;
			}
		}
		return count;
	}

	public synchronized KeyRotation rotateSecretStorageKey(String passphrase) throws IOException {
		CryptoStore.SecretStorageKey old = store.secretStorageKey();
		byte[] key;
		SecretStorage.Passphrase info = null;
		if (passphrase != null && !passphrase.isBlank()) {
			byte[] salt = new byte[32];
			new java.security.SecureRandom().nextBytes(salt);
			info = new SecretStorage.Passphrase(ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(salt), 500_000, 256);
			key = SecretStorage.keyFromPassphrase(passphrase, info);
		} else {
			key = SecretStorage.generateKey();
		}
		byte[] id = new byte[18];
		new java.security.SecureRandom().nextBytes(id);
		String keyId = ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(id);
		transport.putAccountData(SecretStorage.KEY_TYPE_PREFIX + keyId, SecretStorage.keyDescription(null, key, info));
		int moved = 0;
		int present = 0;
		for (String name : SecretStorage.DEFAULT_SECRETS) {
			JsonObject content = transport.accountData(name);
			JsonObject encrypted = content.objectOr("encrypted", Json.object());
			if (encrypted.size() == 0) {
				continue;
			}
			present++;
			String secret = store.secret(name);
			if (secret == null) {
				continue;
			}
			encrypted.put(keyId, SecretStorage.encrypt(key, name, secret.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
			content.put("encrypted", encrypted);
			transport.putAccountData(name, content);
			moved++;
		}
		transport.putAccountData(SecretStorage.DEFAULT_KEY_TYPE, Json.object().put("key", keyId));
		boolean oldRemoved = false;
		if (old != null && !old.keyId().equals(keyId) && moved >= present) {
			transport.putAccountData(SecretStorage.KEY_TYPE_PREFIX + old.keyId(), Json.object());
			oldRemoved = true;
		}
		store.saveSecretStorageKey(keyId, key);
		return new KeyRotation(keyId, SecretStorage.keyToBase58(key), moved, present, old != null, oldRemoved);
	}

	private void forwardedRoomKey(String sender, String senderKey, JsonObject key) {
		if (!sender.equals(userId) || !MEGOLM_ALGORITHM.equals(key.stringOr("algorithm", ""))) {
			return;
		}
		boolean fromVerified = false;
		for (CryptoStore.Device device : store.devicesOf(userId)) {
			fromVerified |= device.trusted() && senderKey.equals(device.curve25519());
		}
		if (!fromVerified) {
			listener.onError("a forwarded room key came from an unverified device; ignored", null);
			return;
		}
		try {
			MegolmInboundSession inbound = MegolmInboundSession.importSession(Base64.getDecoder().decode(key.stringOr("session_key", "")));
			if (!inbound.sessionId().equals(key.stringOr("session_id", "").replace("=", ""))) {
				throw new IllegalArgumentException("the session key does not match its id");
			}
			if (holdsSession(inbound.sessionId(), inbound.firstKnownIndex())) {
				return;
			}
			store.saveMegolmInbound(inbound.sessionId(), key.stringOr("sender_key", null), key.stringOr("room_id", ""), inbound.pickle());
			imported++;
		} catch (MegolmInboundSession.MegolmException | IllegalArgumentException e) {
			listener.onError("a forwarded room key is invalid", e);
		}
	}

	private void onRoomKeyRequest(String sender, JsonObject content) {
		if (!"request".equals(content.stringOr("action", ""))) {
			return;
		}
		JsonObject body = content.objectOr("body", Json.object());
		String room = body.stringOr("room_id", "");
		String sessionId = body.stringOr("session_id", "");
		String from = content.stringOr("requesting_device_id", null);
		if (!MEGOLM_ALGORITHM.equals(body.stringOr("algorithm", "")) || room.isEmpty() || sessionId.isEmpty() || from == null || (sender.equals(userId) && from.equals(deviceId))) {
			return;
		}
		CryptoStore.StoredInbound stored = store.storedInbound(sessionId);
		if (stored == null || !room.equals(stored.roomId()) || stored.senderKey() == null) {
			listener.onInfo("a room key was asked for by " + sender + "/" + from + " - we do not hold session " + sessionId);
			return;
		}
		CryptoStore.Device device = store.device(sender, from);
		try {
			if (device == null || !device.supportsEncryption() || !device.trusted()) {
				listener.onInfo("a room key was asked for by " + sender + "/" + from + " - not a device we trust: withheld");
				JsonObject withheld = Json.object().put("algorithm", MEGOLM_ALGORITHM).put("room_id", room).put("session_id", sessionId)
						.put("code", "m.unverified").put("reason", "the device is not verified");
				if (body.stringOr("sender_key", null) != null) {
					withheld.put("sender_key", body.stringOr("sender_key", null));
				}
				transport.sendToDevice("m.room_key.withheld", UUID.randomUUID().toString(), forDevice(sender, from, withheld));
				return;
			}
			MegolmInboundSession session = MegolmInboundSession.fromPickle(stored.pickle());
			JsonObject key = Json.object().put("algorithm", MEGOLM_ALGORITHM).put("room_id", room).put("session_id", sessionId)
					.put("session_key", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(session.export())).put("sender_key", stored.senderKey())
					.put("forwarding_curve25519_key_chain", Json.array()).put("export_format", true);
			boolean sent = sendOlm(device, "m.forwarded_room_key", key);
			listener.onInfo(sent ? "a room key was asked for by " + sender + "/" + from + " - forwarded over Olm" : "a room key was asked for by " + sender + "/" + from + " - no one-time key to forward it");
		} catch (IOException | RuntimeException e) {
			listener.onError("a room key could not be forwarded to " + sender + "/" + from, e);
		}
	}

	private record SecretRequest(String name, List<String> devices) {}

	private final Map<String, SecretRequest> secretRequests = new LinkedHashMap<>();

	private int newSecrets;

	private int secretsAsked;

	public synchronized int takeSecretRequests() {
		int count = secretsAsked;
		secretsAsked = 0;
		return count;
	}

	public synchronized int takeNewSecrets() {
		int count = newSecrets;
		newSecrets = 0;
		return count;
	}

	private List<CryptoStore.Device> trustedOwnDevices() {
		List<CryptoStore.Device> out = new ArrayList<>();
		for (CryptoStore.Device device : store.devicesOf(userId)) {
			if (device.trusted() && !device.deviceId().equals(deviceId)) {
				out.add(device);
			}
		}
		return out;
	}

	public synchronized int requestMissingSecrets() throws IOException {
		List<CryptoStore.Device> verified = trustedOwnDevices();
		if (verified.isEmpty()) {
			return 0;
		}
		int asked = 0;
		for (String name : SecretStorage.DEFAULT_SECRETS) {
			if (store.secret(name) != null || secretRequested(name)) {
				continue;
			}
			String requestId = UUID.randomUUID().toString();
			List<String> devices = new ArrayList<>();
			JsonObject mine = Json.object();
			for (CryptoStore.Device device : verified) {
				mine.put(device.deviceId(), secretRequestContent(name, requestId, "request"));
				devices.add(device.deviceId());
			}
			secretRequests.put(requestId, new SecretRequest(name, devices));
			transport.sendToDevice("m.secret.request", requestId, Json.object().put(userId, mine));
			asked++;
			this.secretsAsked++;
		}
		return asked;
	}

	private boolean secretRequested(String name) {
		for (SecretRequest request : secretRequests.values()) {
			if (request.name().equals(name)) {
				return true;
			}
		}
		return false;
	}

	private JsonObject secretRequestContent(String name, String requestId, String action) {
		JsonObject content = Json.object();
		if (name != null) {
			content.put("name", name);
		}
		content.put("action", action);
		if (name != null) {
			content.put("requesting_device_id", deviceId);
		}
		content.put("request_id", requestId);
		return content;
	}

	private void onSecretRequest(String sender, String senderKey, JsonObject content) {
		String requestId = content.stringOr("request_id", null);
		if (!sender.equals(userId) || requestId == null) {
			return;
		}
		if ("request_cancellation".equals(content.stringOr("action", ""))) {
			secretRequests.remove(requestId);
			return;
		}
		String from = content.stringOr("requesting_device_id", null);
		String name = content.stringOr("name", null);
		if (!"request".equals(content.stringOr("action", "")) || from == null || from.equals(deviceId) || !SecretStorage.DEFAULT_SECRETS.contains(name)) {
			return;
		}
		CryptoStore.Device device = store.device(userId, from);

		if (device == null || !device.trusted() || !device.supportsEncryption() || (senderKey != null && !senderKey.equals(device.curve25519()))) {
			return;
		}
		String secret = store.secret(name);
		if (secret == null) {
			return;
		}
		try {
			if (!sendOlm(device, "m.secret.send", Json.object().put("request_id", requestId).put("secret", secret))) {
				listener.onError("no one-time key to share " + name + " with " + from, null);
			}
		} catch (IOException | RuntimeException e) {
			listener.onError("the secret " + name + " could not be shared with " + from, e);
		}
	}

	private void secretReceived(String sender, String senderKey, JsonObject content) {
		String requestId = content.stringOr("request_id", null);
		SecretRequest request = requestId == null ? null : secretRequests.get(requestId);
		CryptoStore.Device from = null;
		for (CryptoStore.Device device : trustedOwnDevices()) {
			if (device.curve25519().equals(senderKey)) {
				from = device;
			}
		}
		if (!sender.equals(userId) || request == null || from == null || !request.devices().contains(from.deviceId())) {
			listener.onError("a shared secret arrived that this device did not ask a verified device of its own for; ignored", null);
			return;
		}
		String secret = content.stringOr("secret", null);
		if (secret == null || !secretFits(request.name(), secret)) {
			listener.onError("the secret " + request.name() + " shared by " + from.deviceId() + " does not fit its published key; ignored", null);
			return;
		}
		store.saveSecret(request.name(), secret);
		newSecrets++;
		secretRequests.remove(requestId);
		JsonObject mine = Json.object();
		for (String device : request.devices()) {
			if (!device.equals(from.deviceId())) {
				mine.put(device, secretRequestContent(null, requestId, "request_cancellation"));
			}
		}
		if (mine.size() > 0) {
			try {
				transport.sendToDevice("m.secret.request", requestId, Json.object().put(userId, mine));
			} catch (IOException | RuntimeException e) {
			}
		}
	}

	private static String usage(String name) {
		return name.substring("m.cross_signing.".length());
	}

	private boolean secretFits(String name, String secret) {
		byte[] key;
		try {
			key = Base64.getDecoder().decode(secret);
		} catch (IllegalArgumentException e) {
			return false;
		}
		if (key.length != 32) {
			return false;
		}
		if (!name.startsWith("m.cross_signing.")) {
			return true;
		}
		JsonObject published;
		try {
			published = transport.crossSigningKeys(userId).objectOr(usage(name), Json.object()).objectOr("keys", Json.object());
		} catch (IOException | RuntimeException e) {
			listener.onError("the cross-signing keys of " + userId + " could not be fetched; the secret " + name + " is kept unchecked", e);
			return true;
		}
		if (published.size() == 0) {
			return true;
		}
		String publicKey = ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Ed25519.publicKey(key));
		for (String keyId : published.keys()) {
			if (publicKey.equals(published.stringOr(keyId, "").replace("=", ""))) {
				return true;
			}
		}
		return false;
	}

	public record VerificationEvent(String transactionId, String otherDevice, String stage, String reason, SasVerification.Display display) {}

	public interface VerificationListener {
		void onVerification(VerificationEvent event);
	}

	public interface ToDeviceListener {
		void onToDevice(String sender, String type, JsonObject content, boolean encrypted);
	}

	private volatile ToDeviceListener toDeviceListener = (sender, type, content, encrypted) -> {};

	public void setToDeviceListener(ToDeviceListener listener) {
		this.toDeviceListener = listener == null ? (sender, type, content, encrypted) -> {} : listener;
	}

	private static boolean callKeys(String type) {
		return type.startsWith("io.element.call.") || type.startsWith("m.rtc.") || type.startsWith("org.matrix.msc4143.");
	}

	private final Map<String, SasVerification.Session> verifications = new LinkedHashMap<>();

	private int imported;

	public synchronized int takeImportedSessions() {
		int count = imported;
		imported = 0;
		return count;
	}

	private final Map<String, JsonObject> pendingMacs = new LinkedHashMap<>();
	private volatile VerificationListener verificationListener = event -> {};

	public void setVerificationListener(VerificationListener listener) {
		this.verificationListener = listener == null ? event -> {} : listener;
	}

	public synchronized SasVerification.Session startVerification(String deviceId) throws IOException {
		return startVerification(userId, deviceId);
	}

	public synchronized SasVerification.Session startVerification(String otherUser, String otherDevice) throws IOException {
		CryptoStore.Device device = store.device(otherUser, otherDevice);
		if (device == null || (otherUser.equals(userId) && otherDevice.equals(this.deviceId))) {
			throw new IllegalArgumentException("unknown device " + otherUser + "/" + otherDevice);
		}
		SasVerification.Session session = new SasVerification.Session(UUID.randomUUID().toString(), userId, this.deviceId, otherUser, otherDevice, true);
		verifications.put(session.transactionId, session);

		announce(session, null, null);
		try {
			transport.sendToDevice("m.key.verification.request", session.transactionId, forDevice(otherUser, otherDevice, session.requestContent(System.currentTimeMillis())));
		} catch (IOException | RuntimeException e) {
			session.stage = SasVerification.Session.Stage.CANCELLED;
			announce(session, null, "the request could not be sent: " + e.getMessage());
			verifications.remove(session.transactionId);
			throw e;
		}
		return session;
	}

	private static final int MAX_PENDING_REQUESTS = 3;

	public synchronized int repeatVerificationRequests() throws IOException {
		List<SasVerification.Session> waiting = new ArrayList<>();
		for (SasVerification.Session session : verifications.values()) {
			if (session.weStarted && session.stage == SasVerification.Session.Stage.REQUESTED) {
				waiting.add(session);
			}
		}
		int sent = 0;
		Set<String> devices = new LinkedHashSet<>();
		for (SasVerification.Session session : waiting) {
			if (devices.add(session.otherUser + "|" + session.otherDevice) && waitingAt(waiting, session) < MAX_PENDING_REQUESTS) {
				startVerification(session.otherUser, session.otherDevice);
				sent++;
			}
		}
		return sent;
	}

	private static int waitingAt(List<SasVerification.Session> waiting, SasVerification.Session session) {
		int count = 0;
		for (SasVerification.Session other : waiting) {
			count += other.otherUser.equals(session.otherUser) && other.otherDevice.equals(session.otherDevice) ? 1 : 0;
		}
		return count;
	}

	private void callOffOtherRequests(SasVerification.Session accepted) throws IOException {
		for (SasVerification.Session session : new ArrayList<>(verifications.values())) {
			if (session != accepted && session.weStarted && session.stage == SasVerification.Session.Stage.REQUESTED && session.otherDevice.equals(accepted.otherDevice)) {
				transport.sendToDevice("m.key.verification.cancel", session.transactionId, forDevice(session.otherUser, session.otherDevice, session.cancelContent("m.superseded", "another request was accepted")));
				verifications.remove(session.transactionId);
			}
		}
	}

	public synchronized void confirmVerification(boolean match) throws IOException, SasVerification.VerificationException {
		SasVerification.Session session = null;
		for (SasVerification.Session candidate : verifications.values()) {
			if (candidate.stage == SasVerification.Session.Stage.SHOWING_SAS) {
				session = candidate;
			}
		}
		if (session == null) {
			return;
		}
		if (!match) {
			cancel(session, "m.mismatched_sas", "the emoji did not match");
			return;
		}
		transport.sendToDevice("m.key.verification.mac", session.transactionId, forDevice(session.otherUser, session.otherDevice, session.macContent(ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(account().ed25519PublicKey()), ourMasterPublic())));
		announce(session, session.display(), null);
		JsonObject theirMac = pendingMacs.remove(session.transactionId);
		if (theirMac != null) {
			theirMac(session, theirMac);
		}
	}

	public synchronized void cancelVerification() throws IOException {
		for (SasVerification.Session session : new ArrayList<>(verifications.values())) {
			cancel(session, "m.user", "cancelled by the user");
		}
	}

	private void onVerificationMessage(String sender, String type, JsonObject content) {
		String transaction = content.stringOr("transaction_id", null);
		SasVerification.Session session = transaction == null ? null : verifications.get(transaction);
		try {
			switch (type) {
				case "m.key.verification.request" -> {
					boolean sas = false;
					for (Json method : content.arrayOr("methods", Json.array()).values()) {
						sas |= SasVerification.METHOD.equals(method.asString());
					}
					String from = content.stringOr("from_device", null);
					if (transaction == null || session != null || !sas || from == null || (sender.equals(userId) && from.equals(deviceId))) {
						return;
					}
					if (store.device(sender, from) == null) {
						store.markOutdated(sender);
						refreshOutdatedDeviceLists();
					}
					session = new SasVerification.Session(transaction, userId, deviceId, sender, from, false);
					verifications.put(transaction, session);
					transport.sendToDevice("m.key.verification.ready", transaction, forDevice(sender, from, session.readyContent()));
					announce(session, null, null);
				}
				case "m.key.verification.ready" -> {
					require(session);
					if (session.stage != SasVerification.Session.Stage.REQUESTED) {
						return;
					}
					callOffOtherRequests(session);
					transport.sendToDevice("m.key.verification.start", transaction, forDevice(session.otherUser, session.otherDevice, session.startContent()));
					announce(session, null, null);
				}
				case "m.key.verification.start" -> {
					require(session);
					if (session.weStarted && session.stage == SasVerification.Session.Stage.WAITING_FOR_ACCEPT) {
						if (session.losesGlare(sender, content.stringOr("from_device", session.otherDevice))) {
							transport.sendToDevice("m.key.verification.accept", transaction, forDevice(session.otherUser, session.otherDevice, session.loseGlare(content)));
							announce(session, null, null);
						}
						return;
					}
					if (session.weStarted || session.stage != SasVerification.Session.Stage.READY) {
						return;
					}
					transport.sendToDevice("m.key.verification.accept", transaction, forDevice(session.otherUser, session.otherDevice, session.acceptContent(content)));
					announce(session, null, null);
				}
				case "m.key.verification.accept" -> {
					require(session);
					if (session.stage != SasVerification.Session.Stage.WAITING_FOR_ACCEPT) {
						return;
					}
					session.accepted(content);
					transport.sendToDevice("m.key.verification.key", transaction, forDevice(session.otherUser, session.otherDevice, Json.object().put("key", session.ourKey()).put("transaction_id", transaction)));
					announce(session, null, null);
				}
				case "m.key.verification.key" -> {
					require(session);
					if (session.stage != SasVerification.Session.Stage.WAITING_FOR_KEY) {
						return;
					}
					session.theirKey(content.stringOr("key", null));
					if (!session.weStarted) {
						transport.sendToDevice("m.key.verification.key", transaction, forDevice(session.otherUser, session.otherDevice, Json.object().put("key", session.ourKey()).put("transaction_id", transaction)));
					}
					announce(session, session.display(), null);
				}
				case "m.key.verification.mac" -> {
					require(session);
					if (session.stage == SasVerification.Session.Stage.SHOWING_SAS) {
						pendingMacs.put(transaction, content);
					} else {
						theirMac(session, content);
					}
				}
				case "m.key.verification.done" -> {
					if (session != null) {
						verifications.remove(transaction);
					}
				}
				case "m.key.verification.cancel" -> {
					if (session != null) {
						session.stage = SasVerification.Session.Stage.CANCELLED;
						announce(session, null, content.stringOr("reason", "cancelled"));
						verifications.remove(transaction);
					}
				}
				default -> {
				}
			}
		} catch (SasVerification.VerificationException | IOException | IllegalArgumentException e) {
			listener.onError("verification " + transaction + " failed: " + e.getMessage(), "m.unknown_transaction_id".equals(e.getMessage()) ? null : e);
			if (session != null) {
				try {
					String code = e.getMessage() != null && e.getMessage().startsWith("m.") ? e.getMessage() : "m.invalid_message";
					transport.sendToDevice("m.key.verification.cancel", session.transactionId, forDevice(session.otherUser, session.otherDevice, session.cancelContent(code, e.getMessage())));
				} catch (IOException ignored) {
				}
				announce(session, null, e.getMessage());
				verifications.remove(session.transactionId);
			}
		}
	}

	private void theirMac(SasVerification.Session session, JsonObject mac) throws IOException {
		CryptoStore.Device device = store.device(session.otherUser, session.otherDevice);
		if (device == null) {
			cancel(session, "m.key_mismatch", "the device is unknown");
			return;
		}

		java.util.Map<String, String> theirKeys = new LinkedHashMap<>();
		theirKeys.put("ed25519:" + session.otherDevice, device.ed25519());
		String master = null;
		try {
			master = CrossSigning.publicKey(transport.crossSigningKeys(session.otherUser).objectOr("master", Json.object()));
			if (master != null) {
				theirKeys.put("ed25519:" + master, master);
			}
		} catch (IOException | RuntimeException e) {
			listener.onError("the master key of " + session.otherUser + " could not be fetched; verifying the device key only", e);
		}
		if (!session.verifyMac(mac, theirKeys)) {
			cancel(session, "m.key_mismatch", "the MAC did not verify");
			return;
		}
		store.setDeviceVerified(session.otherUser, session.otherDevice, true);
		if (master != null && mac.objectOr("mac", Json.object()).has("ed25519:" + master)) {
			if (!master.equals(store.secret(trustedMasterName(session.otherUser)))) {
				store.saveSecret(trustedMasterName(session.otherUser), master);
				refreshDevicesOf(session.otherUser);
			}
		}
		transport.sendToDevice("m.key.verification.done", session.transactionId, forDevice(session.otherUser, session.otherDevice, session.doneContent()));
		session.stage = SasVerification.Session.Stage.DONE;
		announce(session, null, null);
		verifications.remove(session.transactionId);
		if (session.otherUser.equals(userId)) {
			try {
				requestMissingSecrets();
			} catch (IOException | RuntimeException e) {
				listener.onError("the secrets could not be requested from " + session.otherDevice, e);
			}
		}
	}

	private void cancel(SasVerification.Session session, String code, String reason) throws IOException {
		transport.sendToDevice("m.key.verification.cancel", session.transactionId, forDevice(session.otherUser, session.otherDevice, session.cancelContent(code, reason)));
		announce(session, null, reason);
		verifications.remove(session.transactionId);
	}

	private void announce(SasVerification.Session session, SasVerification.Display display, String reason) {
		verificationListener.onVerification(new VerificationEvent(session.transactionId, session.otherDevice, session.stage.name(), reason, display));
	}

	private JsonObject forDevice(String user, String deviceId, JsonObject content) {
		return Json.object().put(user, Json.object().put(deviceId, content));
	}

	private static void require(SasVerification.Session session) throws SasVerification.VerificationException {
		if (session == null) {
			throw new SasVerification.VerificationException("m.unknown_transaction_id");
		}
	}

	public synchronized int requestRoomKeys(List<String[]> sessions) throws IOException {
		List<CryptoStore.Device> verified = new ArrayList<>();

		if (store.devicesOf(userId).size() <= 1) {
			refreshDevicesOf(userId);
		}
		for (CryptoStore.Device device : store.devicesOf(userId)) {
			if (!device.deviceId().equals(deviceId)) {
				verified.add(device);
			}
		}
		for (String[] session : sessions) {
			JsonObject messages = Json.object();
			JsonObject mine = Json.object();
			messages.put(userId, mine);
			for (CryptoStore.Device device : verified) {
				JsonObject body = Json.object().put("algorithm", MEGOLM_ALGORITHM).put("room_id", session[0]).put("session_id", session[1]);
				if (session.length > 2 && session[2] != null) {
					body.put("sender_key", session[2]);
				}
				mine.put(device.deviceId(), Json.object().put("action", "request").put("body", body).put("request_id", UUID.randomUUID().toString()).put("requesting_device_id", deviceId));
			}
			if (!verified.isEmpty()) {
				transport.sendToDevice("m.room_key.request", UUID.randomUUID().toString(), messages);
			}
		}
		return verified.size();
	}

	public record BackupImport(String version, int count, int imported, int skipped, int failed, Map<String, List<String>> sessions) {
		public String describe() {
			StringBuilder out = new StringBuilder("version=" + version + ", count=" + count + ", imported=" + imported + ", skipped=" + skipped + ", failed=" + failed);
			for (Map.Entry<String, List<String>> room : sessions.entrySet()) {
				out.append("; ").append(room.getKey()).append(": ").append(room.getValue());
			}
			return out.toString();
		}
	}

	public synchronized BackupImport importBackup() throws IOException, KeyBackup.BackupException {
		String secret = store.secret(SecretStorage.SECRET_MEGOLM_BACKUP);
		if (secret == null) {
			throw new KeyBackup.BackupException("the secret storage holds no backup key");
		}
		byte[] backupKey = KeyBackup.privateKey(secret);
		JsonObject backup = transport.backupVersion();
		if (backup == null) {
			throw new KeyBackup.BackupException("the server has no key backup");
		}
		String algorithm = backup.stringOr("algorithm", "");
		if (!KeyBackup.ALGORITHM.equals(algorithm)) {
			throw new KeyBackup.BackupException("unsupported backup algorithm " + algorithm);
		}
		String publicKey = backup.objectOr("auth_data", Json.object()).stringOr("public_key", "");
		if (!KeyBackup.publicKey(backupKey).equals(publicKey)) {
			throw new KeyBackup.BackupException("the backup's key is not the one in the secret storage");
		}
		String version = backup.stringOr("version", "");
		int count = backup.longOr("count", 0L) == null ? 0 : backup.longOr("count", 0L).intValue();
		int imported = 0;
		int skipped = 0;
		int failed = 0;
		JsonObject rooms = transport.backupKeys(version);
		Map<String, List<String>> sessions = new LinkedHashMap<>();
		for (String roomId : rooms.keys()) {
			JsonObject backedUp = rooms.objectOr(roomId, Json.object()).objectOr("sessions", Json.object());
			List<String> ids = new ArrayList<>();
			sessions.put(roomId, ids);
			for (String entry : backedUp.keys()) {
				String sessionId = entry.replace("=", "");
				ids.add(sessionId);
				try {
					JsonObject session = KeyBackup.decryptSession(backupKey, backedUp.objectOr(entry, Json.object()).objectOr("session_data", Json.object()));
					MegolmInboundSession inbound = KeyBackup.session(session);
					if (!sessionId.equals(inbound.sessionId())) {
						throw new KeyBackup.BackupException("the backed-up session " + sessionId + " does not match its key " + inbound.sessionId());
					}
					if (holdsSession(sessionId, inbound.firstKnownIndex())) {
						skipped++;
						continue;
					}
					store.saveMegolmInbound(sessionId, session.stringOr("sender_key", null), roomId, inbound.pickle());
				this.imported++;
					imported++;
				} catch (KeyBackup.BackupException | MegolmInboundSession.MegolmException | IllegalArgumentException e) {
					failed++;
					listener.onError("the backed-up session " + sessionId + " of " + roomId + " could not be imported", e);
				}
		}
		}
		return new BackupImport(version, count, imported, skipped, failed, sessions);
	}

	public volatile int importedTotal;

	public volatile int importedSecrets;

	public synchronized int importKeys(String file, String passphrase) throws KeyExport.KeyExportException {
		JsonArray sessions;
		JsonObject secrets = null;
		try {
			Json parsed = Json.parse(KeyExport.decrypt(file, passphrase));
			if (parsed.isObject()) {
				sessions = parsed.asObject().arrayOr("sessions", Json.array());
				secrets = parsed.asObject().objectOr("secrets", null);
			} else if (parsed.isArray()) {
				sessions = parsed.asArray();
			} else {
				throw new IllegalStateException("neither an object nor an array");
			}
		} catch (JsonParseException | IllegalStateException e) {
			throw new KeyExport.KeyExportException("the key export is not a session list", e);
		}
		int imported = 0;
		importedTotal = sessions.size();
		for (Json item : sessions.values()) {
			try {
				MegolmInboundSession inbound = KeyBackup.session(item.asObject());
				if (holdsSession(inbound.sessionId(), inbound.firstKnownIndex())) {
					continue;
				}
				store.saveMegolmInbound(inbound.sessionId(), item.asObject().stringOr("sender_key", null), item.asObject().stringOr("room_id", ""), inbound.pickle());
				this.imported++;
				imported++;
			} catch (KeyBackup.BackupException | IllegalStateException e) {
				listener.onError("an exported session could not be imported", e);
			}
		}
		importedSecrets = 0;
		if (secrets != null) {
			for (String name : SecretStorage.DEFAULT_SECRETS) {
				String value = secrets.stringOr(name, null);
				if (value != null && !value.isBlank() && store.secret(name) == null) {
					store.saveSecret(name, value);
					importedSecrets++;
				}
			}
			if (importedSecrets > 0) {
				listener.onInfo("the secrets of the account are imported from the file: " + importedSecrets);
			}
		}
		return imported;
	}

	public synchronized String exportKeys(String passphrase, int rounds) {
		JsonArray sessions = Json.array();
		for (CryptoStore.StoredInbound stored : store.megolmInbounds()) {
			try {
				MegolmInboundSession inbound = MegolmInboundSession.fromPickle(stored.pickle());
				JsonObject data = Json.object();
				data.put("algorithm", MEGOLM_ALGORITHM);
				data.put("room_id", stored.roomId() == null ? "" : stored.roomId());
				data.put("session_key", java.util.Base64.getEncoder().encodeToString(inbound.export()));
				data.put("sender_key", stored.senderKey());
				data.put("sender_claimed_keys", Json.object());
				data.put("forwarding_curve25519_key_chain", Json.array());
				sessions.add(data);
			} catch (IllegalArgumentException e) {
				listener.onError("a stored session could not be exported", e);
			}
		}
		JsonObject out = Json.object().put("sessions", sessions);
		JsonObject secrets = Json.object();
		for (String name : SecretStorage.DEFAULT_SECRETS) {
			String secret = store.secret(name);
			if (secret != null && !secret.isBlank()) {
				secrets.put(name, secret);
			}
		}
		if (secrets.size() > 0) {
			out.put("secrets", secrets);
			listener.onInfo("the export carries " + secrets.size() + " secret(s) of the account besides the sessions");
		}
		return KeyExport.encrypt(out.write(), passphrase, rounds);
	}

	private boolean holdsSession(String sessionId, int firstKnownIndex) {
		byte[] pickle = store.megolmInbound(sessionId);
		if (pickle == null) {
			return false;
		}
		try {
			return MegolmInboundSession.fromPickle(pickle).firstKnownIndex() <= firstKnownIndex;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
