package ru.rezvorck.valence.crypto;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import ru.rezvorck.valence.crypto.megolm.MegolmInboundSession;
import ru.rezvorck.valence.crypto.primitives.AesCbc;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.X25519;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class KeyBackup {
	public static final String ALGORITHM = "m.megolm_backup.v1.curve25519-aes-sha2";
	private static final int MAC_LENGTH = 8;
	private static final byte[] ZERO_SALT = new byte[32];
	private static final SecureRandom RANDOM = new SecureRandom();

	public static final class BackupException extends Exception {
		private static final long serialVersionUID = 1L;

		public BackupException(String message) {
			super(message);
		}

		public BackupException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	private KeyBackup() {}

	public static String publicKey(byte[] backupPrivateKey) {
		return ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(X25519.publicKey(backupPrivateKey));
	}

	public static byte[] privateKey(String secret) throws BackupException {
		byte[] key;
		try {
			String text = secret == null ? "" : secret.trim();
			try {
				key = Base64.getDecoder().decode(text);
			} catch (IllegalArgumentException unpadded) {
				StringBuilder complete = new StringBuilder(text);
				while (complete.length() % 4 != 0) {
					complete.append('=');
				}
				key = Base64.getDecoder().decode(complete.toString());
			}
		} catch (IllegalArgumentException e) {
			throw new BackupException("the backup key is not base64", e);
		}
		if (key.length != 32) {
			throw new BackupException("the backup key has " + key.length + " bytes, 32 expected");
		}
		return key;
	}

	public static JsonObject decryptSession(byte[] backupPrivateKey, JsonObject sessionData) throws BackupException {
		byte[] ephemeral = base64(sessionData.stringOr("ephemeral", null), "ephemeral", 32);
		byte[] ciphertext = base64(sessionData.stringOr("ciphertext", null), "ciphertext", -1);
		byte[] mac = base64(sessionData.stringOr("mac", null), "mac", MAC_LENGTH);
		byte[][] keys = keys(X25519.sharedSecret(backupPrivateKey, ephemeral));
		if (!ConstantTime.equal(Arrays.copyOf(Hkdf.hmacSha256(keys[1], new byte[0]), MAC_LENGTH), mac)) {
			throw new BackupException("the backed-up session's MAC does not verify");
		}
		byte[] plaintext;
		try {
			plaintext = AesCbc.decrypt(keys[0], keys[2], ciphertext);
		} catch (RuntimeException e) {
			throw new BackupException("the backed-up session does not decrypt", e);
		}
		try {
			return Json.parse(new String(plaintext, StandardCharsets.UTF_8)).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			throw new BackupException("the backed-up session is not JSON", e);
		}
	}

	public static JsonObject encryptSession(byte[] backupPublicKey, JsonObject sessionData) {
		byte[] ephemeral = new byte[32];
		RANDOM.nextBytes(ephemeral);
		byte[][] keys = keys(X25519.sharedSecret(ephemeral, backupPublicKey));
		byte[] ciphertext = AesCbc.encrypt(keys[0], keys[2], sessionData.write().getBytes(StandardCharsets.UTF_8));
		JsonObject out = Json.object();
		out.put("ephemeral", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(X25519.publicKey(ephemeral)));
		out.put("ciphertext", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(ciphertext));
		out.put("mac", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Arrays.copyOf(Hkdf.hmacSha256(keys[1], new byte[0]), MAC_LENGTH)));
		return out;
	}

	public static MegolmInboundSession session(JsonObject data) throws BackupException {
		byte[] key;
		try {
			key = Base64.getDecoder().decode(data.stringOr("session_key", ""));
		} catch (IllegalArgumentException e) {
			throw new BackupException("the backed-up session key is not base64", e);
		}
		try {
			if (key.length == 165) {
				return MegolmInboundSession.importSession(key);
			}
			return MegolmInboundSession.fromSessionKey(key);
		} catch (MegolmInboundSession.MegolmException | IllegalArgumentException e) {
			throw new BackupException("the backed-up session key is invalid", e);
		}
	}

	private static byte[][] keys(byte[] sharedSecret) {
		byte[] expanded = Hkdf.derive(ZERO_SALT, sharedSecret, new byte[0], 80);
		return new byte[][] {Arrays.copyOfRange(expanded, 0, 32), Arrays.copyOfRange(expanded, 32, 64), Arrays.copyOfRange(expanded, 64, 80)};
	}

	private static byte[] base64(String text, String field, int expectedLength) throws BackupException {
		if (text == null) {
			throw new BackupException("the backed-up session has no " + field);
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(text);
		} catch (IllegalArgumentException e) {
			throw new BackupException("the backed-up session's " + field + " is not base64", e);
		}
		if (expectedLength >= 0 && bytes.length != expectedLength) {
			throw new BackupException("the backed-up session's " + field + " has " + bytes.length + " bytes");
		}
		return bytes;
	}
}
