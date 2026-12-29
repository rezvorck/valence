package ru.rezvorck.valence.crypto;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import ru.rezvorck.valence.crypto.primitives.AesCtr;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Pbkdf2;

public final class KeyExport {
	public static final String BEGIN = "-----BEGIN MEGOLM SESSION DATA-----";
	public static final String END = "-----END MEGOLM SESSION DATA-----";

	public static final int ROUNDS = 100_000;
	private static final byte VERSION = 0x01;
	private static final int SALT_LENGTH = 16;
	private static final int MAC_LENGTH = 32;
	private static final SecureRandom RANDOM = new SecureRandom();

	public static final class KeyExportException extends Exception {
		private static final long serialVersionUID = 1L;

		public KeyExportException(String message) {
			super(message);
		}

		public KeyExportException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	private KeyExport() {}

	public static String encrypt(String sessionsJson, String passphrase, int rounds) {
		byte[] salt = new byte[SALT_LENGTH];
		RANDOM.nextBytes(salt);
		byte[] iv = new byte[16];
		RANDOM.nextBytes(iv);
		iv[8] &= 0x7F;
		byte[][] keys = keys(passphrase, salt, rounds);
		byte[] ciphertext = AesCtr.crypt(keys[0], iv, sessionsJson.getBytes(StandardCharsets.UTF_8));
		java.io.ByteArrayOutputStream payload = new java.io.ByteArrayOutputStream();
		payload.write(VERSION);
		payload.writeBytes(salt);
		payload.writeBytes(iv);
		payload.write((rounds >>> 24) & 0xFF);
		payload.write((rounds >>> 16) & 0xFF);
		payload.write((rounds >>> 8) & 0xFF);
		payload.write(rounds & 0xFF);
		payload.writeBytes(ciphertext);
		payload.writeBytes(Arrays.copyOf(Hkdf.hmacSha256(keys[1], payload.toByteArray()), MAC_LENGTH));
		String encoded = Base64.getEncoder().encodeToString(payload.toByteArray());
		StringBuilder out = new StringBuilder(encoded.length() + encoded.length() / 72 + 96);
		out.append(BEGIN).append('\n');
		for (int at = 0; at < encoded.length(); at += 72) {
			out.append(encoded, at, Math.min(encoded.length(), at + 72)).append('\n');
		}
		out.append(END).append('\n');
		return out.toString();
	}

	public static String decrypt(String file, String passphrase) throws KeyExportException {
		String text = file == null ? "" : file;
		int begin = text.indexOf(BEGIN);
		int end = text.indexOf(END);
		String body = begin >= 0 && end > begin ? text.substring(begin + BEGIN.length(), end) : text;
		String clean = body.replaceAll("\\s", "");
		if (clean.isEmpty()) {
			throw new KeyExportException("the file is not a key export");
		}
		byte[] payload;
		try {
			payload = Base64.getMimeDecoder().decode(clean);
		} catch (IllegalArgumentException e) {
			throw new KeyExportException("the file is not a key export", e);
		}
		if (payload.length < 1 + SALT_LENGTH + 16 + 4 + MAC_LENGTH) {
			throw new KeyExportException("the key export is truncated");
		}
		if (payload[0] != VERSION) {
			throw new KeyExportException("unsupported key export version " + payload[0]);
		}
		byte[] salt = Arrays.copyOfRange(payload, 1, 1 + SALT_LENGTH);
		byte[] iv = Arrays.copyOfRange(payload, 17, 33);
		int rounds = ((payload[33] & 0xFF) << 24) | ((payload[34] & 0xFF) << 16) | ((payload[35] & 0xFF) << 8) | (payload[36] & 0xFF);
		if (rounds < 1 || rounds > 10_000_000) {
			throw new KeyExportException("invalid PBKDF2 round count " + rounds);
		}
		byte[][] keys = keys(passphrase, salt, rounds);
		int macAt = payload.length - MAC_LENGTH;
		byte[] expected = Arrays.copyOfRange(payload, macAt, payload.length);
		if (!ConstantTime.equal(Arrays.copyOf(Hkdf.hmacSha256(keys[1], Arrays.copyOf(payload, macAt)), MAC_LENGTH), expected)) {
			throw new KeyExportException("wrong passphrase or a damaged file");
		}
		try {
			return new String(AesCtr.crypt(keys[0], iv, Arrays.copyOfRange(payload, 37, macAt)), StandardCharsets.UTF_8);
		} catch (RuntimeException e) {
			throw new KeyExportException("the key export does not decrypt", e);
		}
	}

	private static byte[][] keys(String passphrase, byte[] salt, int rounds) {
		byte[] expanded = Pbkdf2.hmacSha512(passphrase, salt, rounds, 64);
		return new byte[][] {Arrays.copyOfRange(expanded, 0, 32), Arrays.copyOfRange(expanded, 32, 64)};
	}
}
