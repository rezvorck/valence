package ru.rezvorck.valence.crypto.primitives;

import java.security.GeneralSecurityException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Hkdf {
	private static final int HASH_LENGTH = 32;

	private Hkdf() {}

	public static byte[] extract(byte[] salt, byte[] ikm) {
		byte[] key = salt == null || salt.length == 0 ? new byte[HASH_LENGTH] : salt;
		return hmacSha256(key, ikm);
	}

	public static byte[] expand(byte[] prk, byte[] info, int length) {
		if (length <= 0 || length > 255 * HASH_LENGTH) {
			throw new IllegalArgumentException("length must be in 1.." + 255 * HASH_LENGTH);
		}
		byte[] out = new byte[length];
		byte[] t = new byte[0];
		int pos = 0;
		for (int counter = 1; pos < length; counter++) {
			Mac mac = hmac(prk);
			update(mac, t);
			update(mac, info);
			mac.update((byte) counter);
			t = mac.doFinal();
			int n = Math.min(HASH_LENGTH, length - pos);
			System.arraycopy(t, 0, out, pos, n);
			pos += n;
		}
		return out;
	}

	public static byte[] derive(byte[] salt, byte[] ikm, byte[] info, int length) {
		return expand(extract(salt, ikm), info, length);
	}

	public static byte[] hmacSha256(byte[] key, byte[] data) {
		return hmac(key).doFinal(data);
	}

	public static byte[] hmacSha256(byte[] key, byte message) {
		return hmac(key).doFinal(new byte[] {message});
	}

	private static Mac hmac(byte[] key) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(key, "HmacSHA256"));
			return mac;
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("HmacSHA256 is missing", e);
		}
	}

	private static void update(Mac mac, byte[] data) {
		if (data != null && data.length > 0) {
			mac.update(data);
		}
	}
}
