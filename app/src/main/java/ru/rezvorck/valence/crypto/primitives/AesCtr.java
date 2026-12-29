package ru.rezvorck.valence.crypto.primitives;

import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class AesCtr {
	private AesCtr() {}

	public static byte[] crypt(byte[] key, byte[] iv, byte[] input) {
		if (key.length != 16 && key.length != 32) {
			throw new IllegalArgumentException("an AES-128 or AES-256 key is expected");
		}
		if (iv == null || iv.length != 16) {
			throw new IllegalArgumentException("a 16-byte counter block is expected");
		}
		try {
			Cipher cipher = Cipher.getInstance("AES/CTR/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
			return cipher.doFinal(input);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("AES-CTR failed: " + e.getMessage(), e);
		}
	}
}
