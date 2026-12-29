package ru.rezvorck.valence.crypto.olm;

import java.security.SecureRandom;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Pickle;
import ru.rezvorck.valence.crypto.primitives.Ed25519;
import ru.rezvorck.valence.crypto.primitives.Sha256;
import ru.rezvorck.valence.crypto.primitives.X25519;

public final class OlmAccount {
	private static final String ALGORITHM = "m.olm.curve25519";
	private final byte[] ed25519Seed;
	private final byte[] curve25519Private;
	private final byte[] curve25519Public;

	private final Map<String, byte[]> privateKeys = new LinkedHashMap<>();
	private final List<String> oneTimeKeyIds = new ArrayList<>();
	private String fallbackKeyId;
	private int nextKeyId;

	public OlmAccount() {
		SecureRandom random = new SecureRandom();
		this.ed25519Seed = new byte[32];
		this.curve25519Private = new byte[32];
		random.nextBytes(ed25519Seed);
		random.nextBytes(curve25519Private);
		this.curve25519Public = X25519.publicKey(curve25519Private);
	}

	public OlmAccount(byte[] ed25519Seed, byte[] curve25519Private) {
		if (ed25519Seed.length != 32 || curve25519Private.length != 32) {
			throw new IllegalArgumentException("two 32-byte keys are expected");
		}
		this.ed25519Seed = ed25519Seed.clone();
		this.curve25519Private = curve25519Private.clone();
		this.curve25519Public = X25519.publicKey(curve25519Private);
	}

	public static String algorithm() {
		return ALGORITHM;
	}

	public byte[] ed25519PublicKey() {
		return Ed25519.publicKey(ed25519Seed);
	}

	public byte[] curve25519Private() {
		return curve25519Private.clone();
	}

	public byte[] curve25519PublicKey() {
		return curve25519Public.clone();
	}

	public String fingerprint() {
		return Base64.getEncoder().encodeToString(Sha256.hash(ed25519PublicKey()));
	}

	public byte[] sign(byte[] document) {
		return Ed25519.sign(ed25519Seed, document);
	}

	public Map<String, byte[]> generateOneTimeKeys(int count) {
		Map<String, byte[]> publicKeys = new LinkedHashMap<>();
		SecureRandom random = new SecureRandom();
		for (int i = 0; i < count; i++) {
			byte[] privateKey = new byte[32];
			random.nextBytes(privateKey);
			String id = nextKeyId();
			privateKeys.put(id, privateKey);
			oneTimeKeyIds.add(id);
			publicKeys.put(id, X25519.publicKey(privateKey));
		}
		return publicKeys;
	}

	public byte[] generateFallbackKey() {
		byte[] privateKey = new byte[32];
		new SecureRandom().nextBytes(privateKey);
		fallbackKeyId = nextKeyId();
		privateKeys.put(fallbackKeyId, privateKey);
		return X25519.publicKey(privateKey);
	}

	public String fallbackKeyId() {
		return fallbackKeyId;
	}

	public byte[] fallbackPublicKey() {
		byte[] privateKey = fallbackKeyId == null ? null : privateKeys.get(fallbackKeyId);
		return privateKey == null ? null : X25519.publicKey(privateKey);
	}

	public List<String> oneTimeKeyIds() {
		return new ArrayList<>(oneTimeKeyIds);
	}

	public byte[] lookupPrivateKey(byte[] publicKey) {
		byte[] found = null;
		for (byte[] privateKey : privateKeys.values()) {
			if (ConstantTime.equal(X25519.publicKey(privateKey), publicKey)) {
				found = privateKey.clone();
			}
		}
		return found;
	}

	public void forgetOneTimeKey(byte[] publicKey) {
		String used = null;
		for (Map.Entry<String, byte[]> entry : privateKeys.entrySet()) {
			if (ConstantTime.equal(X25519.publicKey(entry.getValue()), publicKey)) {
				used = entry.getKey();
			}
		}
		if (used != null && !used.equals(fallbackKeyId)) {
			privateKeys.remove(used);
			oneTimeKeyIds.remove(used);
		}
	}

	public int oneTimeKeyCount() {
		return oneTimeKeyIds.size();
	}

	private String nextKeyId() {
		nextKeyId++;
		return Base64.getEncoder().encodeToString(new byte[] {(byte) (nextKeyId >>> 24), (byte) (nextKeyId >>> 16), (byte) (nextKeyId >>> 8), (byte) nextKeyId});
	}

	private static final int PICKLE_VERSION = 1;

	public byte[] pickle() {
		Pickle.Writer w = new Pickle.Writer(PICKLE_VERSION).bytes(ed25519Seed).bytes(curve25519Private).int32(nextKeyId);
		List<byte[]> entries = new ArrayList<>();
		for (Map.Entry<String, byte[]> entry : privateKeys.entrySet()) {
			entries.add(entry.getKey().getBytes(StandardCharsets.US_ASCII));
			entries.add(entry.getValue());
		}
		w.int32(entries.size()).int32(fallbackKeyId == null ? 0 : 1).bytes(fallbackKeyId == null ? null : fallbackKeyId.getBytes(StandardCharsets.US_ASCII));
		for (byte[] entry : entries) {
			w.bytes(entry);
		}
		return w.toBytes();
	}

	private boolean keysDropped;

	public static OlmAccount fromPickle(byte[] pickle) {
		Pickle.Reader r = new Pickle.Reader(pickle, PICKLE_VERSION);
		byte[] seed = r.bytes();
		byte[] curve = r.bytes();
		if (seed == null || curve == null || seed.length != 32 || curve.length != 32) {
			throw new IllegalArgumentException("bad account pickle");
		}
		OlmAccount account = new OlmAccount(seed, curve);
		account.nextKeyId = r.int32();
		try {
			account.readKeys(r);
		} catch (IllegalArgumentException e) {
			account.keysDropped = true;
		}
		return account;
	}

	private void readKeys(Pickle.Reader r) {
		int entries = r.int32();
		boolean hasFallback = r.int32() == 1;

		byte[] fallbackId = r.bytes();
		if (entries % 2 != 0 || entries / 2 > MAX_STORED_KEYS || (hasFallback && fallbackId == null)) {
			throw new IllegalArgumentException("bad account pickle");
		}
		fallbackKeyId = hasFallback ? new String(fallbackId, StandardCharsets.US_ASCII) : null;
		for (int i = 0; i < entries / 2; i++) {
			byte[] idBytes = r.bytes();
			byte[] privateKey = r.bytes();
			if (idBytes == null || privateKey == null || privateKey.length != 32) {
				throw new IllegalArgumentException("bad account pickle");
			}
			String id = new String(idBytes, StandardCharsets.US_ASCII);
			privateKeys.put(id, privateKey);
			if (!id.equals(fallbackKeyId)) {
				oneTimeKeyIds.add(id);
			}
		}
	}

	private static final int MAX_STORED_KEYS = 10_000;

	public boolean keysDropped() {
		return keysDropped;
	}
}
