package ru.rezvorck.valence.crypto.olm;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.crypto.primitives.AesCbc;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Pickle;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Sha256;
import ru.rezvorck.valence.crypto.primitives.Varint;
import ru.rezvorck.valence.crypto.primitives.X25519;

public final class OlmSession {
	public static final int MESSAGE_TYPE_PREKEY = 0;
	public static final int MESSAGE_TYPE_NORMAL = 1;

	private static final byte VERSION = 0x03;
	private static final byte[] ROOT_INFO = ascii("OLM_ROOT");
	private static final byte[] RATCHET_INFO = ascii("OLM_RATCHET");
	private static final byte[] KEYS_INFO = ascii("OLM_KEYS");
	private static final int MAC_LENGTH = 8;
	private static final int MAX_SKIPPED = 100;
	private static final int TAG_ONE_TIME_KEY = 0x0A;
	private static final int TAG_BASE_KEY = 0x12;
	private static final int TAG_IDENTITY_KEY = 0x1A;
	private static final int TAG_RATCHET_KEY = 0x0A;
	private static final int TAG_CHAIN_INDEX = 0x10;
	private static final int TAG_CIPHERTEXT = 0x22;
	private static final int TAG_MESSAGE = 0x22;

	private static final class Chain {
		final byte[] ratchetKey;
		byte[] chainKey;
		int index;
		final Map<Integer, byte[]> skipped = new HashMap<>();

		Chain(byte[] ratchetKey, byte[] chainKey) {
			this.ratchetKey = ratchetKey;
			this.chainKey = chainKey;
		}
	}

	public static final class OlmException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		public OlmException(String message) {
			super(message);
		}
	}

	private byte[] rootKey;

	private byte[] ourRatchetPrivate;
	private byte[] ourRatchetPublic;
	private byte[] senderChainKey;
	private int senderIndex;
	private final List<Chain> receivers = new ArrayList<>();
	private boolean received;
	private final byte[] aliceIdentity;
	private final byte[] aliceBase;
	private final byte[] bobOneTime;
	private final byte[] ourIdentityPublic;
	private final String id;
	private byte[] firstPlaintext;

	private OlmSession(byte[] rootKey, byte[] aliceIdentity, byte[] aliceBase, byte[] bobOneTime, byte[] ourIdentityPublic) {
		this.rootKey = rootKey;
		this.aliceIdentity = aliceIdentity;
		this.aliceBase = aliceBase;
		this.bobOneTime = bobOneTime;
		this.ourIdentityPublic = ourIdentityPublic;
		this.id = Base64.getEncoder().encodeToString(Sha256.hash(aliceIdentity, aliceBase));
	}

	public static OlmSession outbound(byte[] ourIdentityPrivate, byte[] theirIdentityPublic, byte[] theirOneTimePublic) {
		SecureRandom random = new SecureRandom();
		byte[] basePrivate = random32(random);
		byte[] basePublic = X25519.publicKey(basePrivate);
		byte[] ratchetPrivate = random32(random);
		byte[] ratchetPublic = X25519.publicKey(ratchetPrivate);
		byte[] secret = concat(
				X25519.sharedSecret(ourIdentityPrivate, theirOneTimePublic),
				X25519.sharedSecret(basePrivate, theirIdentityPublic),
				X25519.sharedSecret(basePrivate, theirOneTimePublic));
		byte[] keys = Hkdf.derive(new byte[32], secret, ROOT_INFO, 64);
		OlmSession session = new OlmSession(copy(keys, 0, 32), X25519.publicKey(ourIdentityPrivate), basePublic, theirOneTimePublic, X25519.publicKey(ourIdentityPrivate));
		session.senderChainKey = copy(keys, 32, 32);
		session.senderIndex = 0;
		session.ourRatchetPrivate = ratchetPrivate;
		session.ourRatchetPublic = ratchetPublic;
		session.received = false;
		return session;
	}

	public static OlmSession inbound(byte[] ourIdentityPrivate, byte[] ourOneTimePrivate, byte[] prekeyMessage) {
		Map<Integer, Object> fields = parse(prekeyMessage);
		byte[] oneTime = bytes(fields, TAG_ONE_TIME_KEY);
		byte[] base = bytes(fields, TAG_BASE_KEY);
		byte[] identity = bytes(fields, TAG_IDENTITY_KEY);
		byte[] message = bytes(fields, TAG_MESSAGE);
		byte[] ourOneTimePublic = X25519.publicKey(ourOneTimePrivate);
		if (oneTime == null || base == null || identity == null || message == null || !ConstantTime.equal(oneTime, ourOneTimePublic)) {
			throw new OlmException("the pre-key message is for other keys");
		}
		byte[] secret = concat(
				X25519.sharedSecret(ourOneTimePrivate, identity),
				X25519.sharedSecret(ourIdentityPrivate, base),
				X25519.sharedSecret(ourOneTimePrivate, base));
		byte[] keys = Hkdf.derive(new byte[32], secret, ROOT_INFO, 64);
		byte[] ourIdentityPublic = X25519.publicKey(ourIdentityPrivate);
		OlmSession session = new OlmSession(copy(keys, 0, 32), identity, base, ourOneTimePublic, ourIdentityPublic);
		session.received = true;
		Map<Integer, Object> inner = parse(message);
		byte[] ratchetKey = bytes(inner, TAG_RATCHET_KEY);
		if (ratchetKey == null) {
			throw new OlmException("no ratchet key in the pre-key message");
		}
		session.receivers.add(new Chain(ratchetKey, copy(keys, 32, 32)));
		session.firstPlaintext = session.decryptNormal(message, inner);
		return session;
	}

	public String sessionId() {
		return id;
	}

	public byte[] firstPlaintext() {
		return firstPlaintext == null ? null : firstPlaintext.clone();
	}

	public int messageType() {
		return received ? MESSAGE_TYPE_NORMAL : MESSAGE_TYPE_PREKEY;
	}

	public byte[] encrypt(byte[] plaintext) {
		if (senderChainKey == null) {
			newSenderChain();
		}
		byte[] messageKey = Hkdf.hmacSha256(senderChainKey, (byte) 0x01);
		senderChainKey = Hkdf.hmacSha256(senderChainKey, (byte) 0x02);
		int index = senderIndex++;
		byte[] ciphertext = encryptAead(messageKey, plaintext);
		ByteArrayOutputStream body = new ByteArrayOutputStream();
		body.write(VERSION);
		body.write(TAG_RATCHET_KEY);
		Varint.writeBytes(body, ourRatchetPublic);
		body.write(TAG_CHAIN_INDEX);
		Varint.write(body, index);
		body.write(TAG_CIPHERTEXT);
		Varint.writeBytes(body, ciphertext);
		appendMac(body, messageKey);
		if (received) {
			return body.toByteArray();
		}
		ByteArrayOutputStream prekey = new ByteArrayOutputStream();
		prekey.write(VERSION);
		prekey.write(TAG_ONE_TIME_KEY);
		Varint.writeBytes(prekey, bobOneTime);
		prekey.write(TAG_BASE_KEY);
		Varint.writeBytes(prekey, aliceBase);
		prekey.write(TAG_IDENTITY_KEY);
		Varint.writeBytes(prekey, ourIdentityPublic);
		prekey.write(TAG_MESSAGE);
		Varint.writeBytes(prekey, body.toByteArray());
		return prekey.toByteArray();
	}

	public static byte[] preKeyOneTimeKey(byte[] message) {
		if (message == null || message.length < 2 || message[0] != VERSION) {
			return null;
		}
		try {
			Map<Integer, Object> fields = parse(message);
			if (!fields.containsKey(TAG_IDENTITY_KEY)) {
				return null;
			}
			return bytes(fields, TAG_ONE_TIME_KEY);
		} catch (RuntimeException e) {
			return null;
		}
	}

	public byte[] decrypt(byte[] message) {
		if (message == null || message.length < 1 + MAC_LENGTH || message[0] != VERSION) {
			throw new OlmException("not an Olm message");
		}
		Map<Integer, Object> fields = parse(message);
		if (fields.containsKey(TAG_IDENTITY_KEY)) {
			byte[] oneTime = bytes(fields, TAG_ONE_TIME_KEY);
			byte[] base = bytes(fields, TAG_BASE_KEY);
			byte[] identity = bytes(fields, TAG_IDENTITY_KEY);
			byte[] inner = bytes(fields, TAG_MESSAGE);
			if (oneTime == null || base == null || identity == null || inner == null
					|| !ConstantTime.equal(oneTime, bobOneTime) || !ConstantTime.equal(base, aliceBase) || !ConstantTime.equal(identity, aliceIdentity)) {
				throw new OlmException("the pre-key message is for another session");
			}
			if (inner.length < 1 + MAC_LENGTH || inner[0] != VERSION) {
				throw new OlmException("bad embedded message");
			}
			return decryptNormal(inner, parse(inner));
		}
		return decryptNormal(message, fields);
	}

	private byte[] decryptNormal(byte[] message, Map<Integer, Object> fields) {
		byte[] ratchetKey = bytes(fields, TAG_RATCHET_KEY);
		byte[] ciphertext = bytes(fields, TAG_CIPHERTEXT);
		Long index = integer(fields, TAG_CHAIN_INDEX);
		if (ratchetKey == null || ciphertext == null || index == null) {
			throw new OlmException("incomplete message");
		}
		Chain chain = null;
		for (Chain candidate : receivers) {
			if (ConstantTime.equal(candidate.ratchetKey, ratchetKey)) {
				chain = candidate;
			}
		}
		if (chain == null) {
			if (ourRatchetPrivate == null) {
				throw new OlmException("no ratchet key for a new chain");
			}
			byte[] keys = Hkdf.derive(rootKey, X25519.sharedSecret(ourRatchetPrivate, ratchetKey), RATCHET_INFO, 64);
			rootKey = copy(keys, 0, 32);
			chain = new Chain(ratchetKey, copy(keys, 32, 32));
			receivers.add(0, chain);
			senderChainKey = null;
		}
		byte[] messageKey;
		if (index >= chain.index) {
			while (chain.index < index) {
				if (chain.skipped.size() >= MAX_SKIPPED) {
					throw new OlmException("too many skipped messages");
				}
				chain.skipped.put(chain.index, Hkdf.hmacSha256(chain.chainKey, (byte) 0x01));
				chain.chainKey = Hkdf.hmacSha256(chain.chainKey, (byte) 0x02);
				chain.index++;
			}
			messageKey = Hkdf.hmacSha256(chain.chainKey, (byte) 0x01);
			chain.chainKey = Hkdf.hmacSha256(chain.chainKey, (byte) 0x02);
			chain.index++;
		} else {
			messageKey = chain.skipped.remove(index.intValue());
			if (messageKey == null) {
				throw new OlmException("unknown message index " + index);
			}
		}
		byte[] plaintext = decryptAead(messageKey, message, ciphertext);
		received = true;
		return plaintext;
	}

	private void newSenderChain() {
		if (receivers.isEmpty()) {
			throw new IllegalStateException("no remote ratchet key yet");
		}
		byte[] newPrivate = random32(random);
		byte[] keys = Hkdf.derive(rootKey, X25519.sharedSecret(newPrivate, receivers.get(0).ratchetKey), RATCHET_INFO, 64);
		rootKey = copy(keys, 0, 32);
		senderChainKey = copy(keys, 32, 32);
		senderIndex = 0;
		ourRatchetPrivate = newPrivate;
		ourRatchetPublic = X25519.publicKey(newPrivate);
	}

	private static byte[] encryptAead(byte[] messageKey, byte[] plaintext) {
		return AesCbc.encrypt(copy(keys(messageKey), 0, 32), copy(keys(messageKey), 64, 16), plaintext);
	}

	private static byte[] decryptAead(byte[] messageKey, byte[] message, byte[] ciphertext) {
		byte[] keys = keys(messageKey);
		byte[] mac = Hkdf.hmacSha256(copy(keys, 32, 32), copy(message, 0, message.length - MAC_LENGTH));
		byte[] expected = new byte[MAC_LENGTH];
		System.arraycopy(mac, 0, expected, 0, MAC_LENGTH);
		byte[] given = copy(message, message.length - MAC_LENGTH, MAC_LENGTH);
		if (!ConstantTime.equal(expected, given)) {
			throw new OlmException("bad message MAC");
		}
		return AesCbc.decrypt(copy(keys, 0, 32), copy(keys, 64, 16), ciphertext);
	}

	private static byte[] keys(byte[] messageKey) {
		return Hkdf.derive(new byte[32], messageKey, KEYS_INFO, 80);
	}

	private static void appendMac(ByteArrayOutputStream body, byte[] messageKey) {
		byte[] mac = Hkdf.hmacSha256(copy(keys(messageKey), 32, 32), body.toByteArray());
		body.write(mac[0]);
		body.write(mac[1]);
		body.write(mac[2]);
		body.write(mac[3]);
		body.write(mac[4]);
		body.write(mac[5]);
		body.write(mac[6]);
		body.write(mac[7]);
	}

	private static Map<Integer, Object> parse(byte[] message) {
		Map<Integer, Object> fields = new HashMap<>();
		int[] pos = {1};
		int end = message.length - MAC_LENGTH;
		while (pos[0] < end) {
			int tag = (int) Varint.read(message, pos);
			switch (tag & 7) {
				case 0 -> fields.put(tag, Varint.read(message, pos));
				case 2 -> fields.put(tag, Varint.readBytes(message, pos));
				default -> throw new OlmException("unsupported payload value type");
			}
		}
		return fields;
	}

	private static byte[] bytes(Map<Integer, Object> fields, int tag) {
		Object value = fields.get(tag);
		return value instanceof byte[] b ? b : null;
	}

	private static Long integer(Map<Integer, Object> fields, int tag) {
		Object value = fields.get(tag);
		return value instanceof Long l ? l : null;
	}

	private final SecureRandom random = new SecureRandom();

	private static byte[] random32(SecureRandom random) {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);
		return bytes;
	}

	private static byte[] ascii(String text) {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

	private static byte[] concat(byte[]... parts) {
		int length = 0;
		for (byte[] part : parts) {
			length += part.length;
		}
		byte[] out = new byte[length];
		int pos = 0;
		for (byte[] part : parts) {
			System.arraycopy(part, 0, out, pos, part.length);
			pos += part.length;
		}
		return out;
	}

	private static byte[] copy(byte[] in, int from, int length) {
		byte[] out = new byte[length];
		System.arraycopy(in, from, out, 0, length);
		return out;
	}

	private static final int PICKLE_VERSION = 1;

	public byte[] pickle() {
		Pickle.Writer w = new Pickle.Writer(PICKLE_VERSION).bytes(rootKey).bool(ourRatchetPrivate != null);
		if (ourRatchetPrivate != null) {
			w.bytes(ourRatchetPrivate).bytes(ourRatchetPublic);
		}
		w.bool(senderChainKey != null);
		if (senderChainKey != null) {
			w.bytes(senderChainKey).int32(senderIndex);
		}
		w.bool(received).bytes(aliceIdentity).bytes(aliceBase).bytes(bobOneTime).bytes(ourIdentityPublic).int32(receivers.size());
		for (Chain chain : receivers) {
			w.bytes(chain.ratchetKey).bytes(chain.chainKey).int32(chain.index);
			List<Integer> indexes = new ArrayList<>(chain.skipped.keySet());
			indexes.sort(null);
			w.int32(indexes.size());
			for (Integer index : indexes) {
				w.int32(index).bytes(chain.skipped.get(index));
			}
		}
		return w.toBytes();
	}

	public static OlmSession fromPickle(byte[] pickle) {
		Pickle.Reader r = new Pickle.Reader(pickle, PICKLE_VERSION);
		byte[] rootKey = r.bytes();
		byte[] ratchetPrivate = r.bool() ? r.bytes() : null;
		byte[] ratchetPublic = ratchetPrivate == null ? null : r.bytes();
		byte[] senderChainKey = r.bool() ? r.bytes() : null;
		int senderIndex = senderChainKey == null ? 0 : r.int32();
		boolean received = r.bool();
		byte[] aliceIdentity = r.bytes();
		byte[] aliceBase = r.bytes();
		byte[] bobOneTime = r.bytes();
		byte[] ourIdentityPublic = r.bytes();
		if (rootKey == null || aliceIdentity == null || aliceBase == null || bobOneTime == null || ourIdentityPublic == null) {
			throw new IllegalArgumentException("bad session pickle");
		}
		OlmSession session = new OlmSession(rootKey, aliceIdentity, aliceBase, bobOneTime, ourIdentityPublic);
		session.ourRatchetPrivate = ratchetPrivate;
		session.ourRatchetPublic = ratchetPublic;
		session.senderChainKey = senderChainKey;
		session.senderIndex = senderIndex;
		session.received = received;
		int chains = r.int32();
		for (int i = 0; i < chains; i++) {
			Chain chain = new Chain(r.bytes(), r.bytes());
			chain.index = r.int32();
			int skippedCount = r.int32();
			for (int k = 0; k < skippedCount; k++) {
				int index = r.int32();
				chain.skipped.put(index, r.bytes());
			}
			session.receivers.add(chain);
		}
		return session;
	}
}
