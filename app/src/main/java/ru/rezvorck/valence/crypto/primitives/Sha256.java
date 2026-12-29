package ru.rezvorck.valence.crypto.primitives;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class Sha256 {
	public static final int LENGTH = 32;

	private Sha256() {}

	public static byte[] hash(byte[]... parts) {
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 is missing", e);
		}
		for (byte[] part : parts) {
			digest.update(part);
		}
		return digest.digest();
	}
}
