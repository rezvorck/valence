package ru.rezvorck.valence.crypto.primitives;

import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class AesCbc {
	private AesCbc() {}

	public static byte[] encrypt(byte[] key, byte[] iv, byte[] plaintext) {
		return run(Cipher.ENCRYPT_MODE, key, iv, plaintext);
	}

	public static byte[] decrypt(byte[] key, byte[] iv, byte[] ciphertext) {
		return run(Cipher.DECRYPT_MODE, key, iv, ciphertext);
	}

	private static byte[] run(int mode, byte[] key, byte[] iv, byte[] input) {
		check(key, iv);
		try {
			Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
			cipher.init(mode, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
			return cipher.doFinal(input);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("AES-CBC failed: " + e.getMessage(), e);
		}
	}

	private static void check(byte[] key, byte[] iv) {
		if (key.length != 16 && key.length != 32) {
			throw new IllegalArgumentException("an AES-128 or AES-256 key is expected");
		}
		if (iv == null || iv.length != 16) {
			throw new IllegalArgumentException("a 16-byte IV is expected");
		}
	}
}
