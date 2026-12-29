package ru.rezvorck.valence.crypto.primitives;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class Pbkdf2 {
	private Pbkdf2() {}

	public static byte[] hmacSha512(String passphrase, byte[] salt, int iterations, int bytes) {
		return pbkdf2("HmacSHA512", 64, passphrase.getBytes(StandardCharsets.UTF_8), salt, iterations, bytes);
	}

	public static byte[] hmacSha256(String passphrase, byte[] salt, int iterations, int bytes) {
		return pbkdf2("HmacSHA256", 32, passphrase.getBytes(StandardCharsets.UTF_8), salt, iterations, bytes);
	}

	public static byte[] pbkdf2(String macAlgorithm, int hashLength, byte[] password, byte[] salt, int iterations, int bytes) {
		if (iterations < 1) {
			throw new IllegalArgumentException("at least one iteration is required");
		}
		if (bytes < 1 || bytes > 255 * hashLength) {
			throw new IllegalArgumentException("the key length must be in 1.." + 255 * hashLength);
		}
		Mac mac;
		try {
			mac = Mac.getInstance(macAlgorithm);
			mac.init(new SecretKeySpec(password, macAlgorithm));
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(macAlgorithm + " is missing", e);
		}
		byte[] out = new byte[bytes];
		byte[] u = new byte[0];
		byte[] t = new byte[hashLength];
		for (int block = 1, pos = 0; pos < bytes; block++) {
			mac.update(salt);
			mac.update((byte) (block >>> 24));
			mac.update((byte) (block >>> 16));
			mac.update((byte) (block >>> 8));
			mac.update((byte) block);
			u = mac.doFinal();
			System.arraycopy(u, 0, t, 0, hashLength);
			for (int i = 1; i < iterations; i++) {
				u = mac.doFinal(u);
				for (int j = 0; j < hashLength; j++) {
					t[j] ^= u[j];
				}
			}
			int n = Math.min(hashLength, bytes - pos);
			System.arraycopy(t, 0, out, pos, n);
			pos += n;
		}
		return out;
	}
}
