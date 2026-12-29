package ru.rezvorck.valence.util;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public final class KeystoreBox {
	private static final String PROVIDER = "AndroidKeyStore";
	private static final String ALIAS = "valence_box";
	private static final String TRANSFORMATION = "AES/GCM/NoPadding";
	private static final int IV_LENGTH = 12;
	private static final int TAG_BITS = 128;

	private final SecretKey key;

	public KeystoreBox() {
		try {
			KeyStore keyStore = KeyStore.getInstance(PROVIDER);
			keyStore.load(null);
			KeyStore.Entry entry = keyStore.getEntry(ALIAS, null);
			key = entry instanceof KeyStore.SecretKeyEntry secret ? secret.getSecretKey() : generate();
		} catch (GeneralSecurityException | IOException e) {
			throw new IllegalStateException("AndroidKeyStore is unavailable", e);
		}
	}

	private static SecretKey generate() throws GeneralSecurityException {
		KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
		generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
				.setBlockModes(KeyProperties.BLOCK_MODE_GCM)
				.setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
				.setKeySize(256)
				.build());
		return generator.generateKey();
	}

	public byte[] encrypt(byte[] plaintext) {
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.ENCRYPT_MODE, key);
			byte[] iv = cipher.getIV();
			byte[] ciphertext = cipher.doFinal(plaintext);
			byte[] sealed = new byte[iv.length + ciphertext.length];
			System.arraycopy(iv, 0, sealed, 0, iv.length);
			System.arraycopy(ciphertext, 0, sealed, iv.length, ciphertext.length);
			return sealed;
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("encryption failed", e);
		}
	}

	public byte[] decrypt(byte[] sealed) {
		if (sealed == null || sealed.length <= IV_LENGTH + TAG_BITS / 8) {
			throw new IllegalArgumentException("sealed data is too short");
		}
		try {
			Cipher cipher = Cipher.getInstance(TRANSFORMATION);
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, sealed, 0, IV_LENGTH));
			return cipher.doFinal(sealed, IV_LENGTH, sealed.length - IV_LENGTH);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException("decryption failed", e);
		}
	}

	public String seal(String plaintext) {
		return plaintext == null ? null : Base64.encodeToString(encrypt(plaintext.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
	}

	public String unseal(String sealed) {
		if (sealed == null) {
			return null;
		}
		return new String(decrypt(Base64.decode(sealed, Base64.NO_WRAP)), StandardCharsets.UTF_8);
	}
}
