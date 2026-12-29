package ru.rezvorck.valence.crypto;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import ru.rezvorck.valence.crypto.primitives.AesCtr;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Pbkdf2;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class SecretStorage {
	public static final String ALGORITHM = "m.secret_storage.v1.aes-hmac-sha2";
	public static final String PASSPHRASE_ALGORITHM = "m.pbkdf2";

	public static final String DEFAULT_KEY_TYPE = "m.secret_storage.default_key";
	public static final String KEY_TYPE_PREFIX = "m.secret_storage.key.";

	public static final String SECRET_MEGOLM_BACKUP = "m.megolm_backup.v1";

	public static final String SECRET_CROSS_SIGNING_MASTER = "m.cross_signing.master";
	public static final String SECRET_CROSS_SIGNING_SELF = "m.cross_signing.self_signing";
	public static final String SECRET_CROSS_SIGNING_USER = "m.cross_signing.user_signing";

	public static final List<String> DEFAULT_SECRETS = List.of(SECRET_MEGOLM_BACKUP, SECRET_CROSS_SIGNING_MASTER, SECRET_CROSS_SIGNING_SELF, SECRET_CROSS_SIGNING_USER);

	private static final char[] BASE58_ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".toCharArray();
	private static final BigInteger FIFTY_EIGHT = BigInteger.valueOf(58);
	private static final byte[] KEY_PREFIX = {(byte) 0x8B, 0x01};

	private static final int ENCODED_KEY_LENGTH = KEY_PREFIX.length + 32 + 1;
	private static final int KEY_LENGTH = 32;
	private static final byte[] ZERO_SALT = new byte[32];
	private static final byte[] ZERO_MESSAGE = new byte[32];
	private static final SecureRandom RANDOM = new SecureRandom();

	public static final class SecretStorageException extends Exception {
		private static final long serialVersionUID = 1L;

		public SecretStorageException(String message) {
			super(message);
		}

		public SecretStorageException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	public record Passphrase(String salt, int iterations, int bits) {}

	public record KeyDescription(String keyId, String algorithm, String name, Passphrase passphrase, String iv, String mac) {
		public boolean hasCheck() {
			return iv != null && mac != null;
		}
	}

	private SecretStorage() {}

	public static KeyDescription parseKeyDescription(String keyId, JsonObject content) throws SecretStorageException {
		String algorithm = content.stringOr("algorithm", "");
		if (!ALGORITHM.equals(algorithm)) {
			throw new SecretStorageException("unsupported secret storage key algorithm " + algorithm);
		}
		JsonObject info = content.objectOr("passphrase", null);
		Passphrase passphrase = null;
		if (info != null) {
			if (!PASSPHRASE_ALGORITHM.equals(info.stringOr("algorithm", ""))) {
				throw new SecretStorageException("unsupported passphrase algorithm " + info.stringOr("algorithm", ""));
			}
			Long iterations = info.longOr("iterations", null);
			String salt = info.stringOr("salt", null);
			if (iterations == null || salt == null || iterations < 1) {
				throw new SecretStorageException("incomplete passphrase description");
			}
			Long bits = info.longOr("bits", 256L);
			if (bits < 8 || bits % 8 != 0) {
				throw new SecretStorageException("invalid passphrase key length " + bits);
			}
			passphrase = new Passphrase(salt, iterations.intValue(), bits.intValue());
		}
		return new KeyDescription(keyId, algorithm, content.stringOr("name", null), passphrase, content.stringOr("iv", null), content.stringOr("mac", null));
	}

	public static JsonObject keyDescription(String name, byte[] key, Passphrase passphrase) {
		JsonObject out = Json.object();
		out.put("algorithm", ALGORITHM);
		if (name != null) {
			out.put("name", name);
		}
		if (passphrase != null) {
			JsonObject info = Json.object();
			info.put("algorithm", PASSPHRASE_ALGORITHM);
			info.put("salt", passphrase.salt());
			info.put("iterations", passphrase.iterations());
			info.put("bits", passphrase.bits());
			out.put("passphrase", info);
		}
		JsonObject check = keyCheck(key);
		out.put("iv", check.string("iv"));
		out.put("mac", check.string("mac"));
		return out;
	}

	public static byte[] keyFromBase58(String text) throws SecretStorageException {
		String clean = stripWhitespace(text);
		if (clean.isEmpty()) {
			throw new SecretStorageException("no recovery key was entered");
		}
		byte[] decoded;
		try {
			decoded = decodeBase58(clean);
		} catch (IllegalArgumentException e) {
			throw new SecretStorageException("not base58", e);
		}
		if (decoded.length != ENCODED_KEY_LENGTH) {
			throw new SecretStorageException("a recovery key has " + ENCODED_KEY_LENGTH + " bytes, got " + decoded.length);
		}
		if (decoded[0] != KEY_PREFIX[0] || decoded[1] != KEY_PREFIX[1]) {
			throw new SecretStorageException("wrong recovery key prefix");
		}
		int parity = decoded[0] ^ decoded[1];
		for (int i = 2; i < decoded.length - 1; i++) {
			parity ^= decoded[i];
		}
		if ((byte) parity != decoded[decoded.length - 1]) {
			throw new SecretStorageException("recovery key checksum mismatch");
		}
		return Arrays.copyOfRange(decoded, 2, decoded.length - 1);
	}

	public static String keyToBase58(byte[] key) {
		if (key.length != KEY_LENGTH) {
			throw new IllegalArgumentException("a secret storage key has 32 bytes");
		}
		byte[] bytes = new byte[ENCODED_KEY_LENGTH];
		bytes[0] = KEY_PREFIX[0];
		bytes[1] = KEY_PREFIX[1];
		System.arraycopy(key, 0, bytes, 2, key.length);
		int parity = bytes[0] ^ bytes[1];
		for (int i = 2; i < bytes.length - 1; i++) {
			parity ^= bytes[i];
		}
		bytes[bytes.length - 1] = (byte) parity;
		return groupByFour(encodeBase58(bytes));
	}

	public static String groupByFour(String text) {
		String clean = stripWhitespace(text);
		if (clean == null || clean.isEmpty()) {
			return "";
		}
		StringBuilder out = new StringBuilder(clean.length() + clean.length() / 4 + 1);
		for (int i = 0; i < clean.length(); i++) {
			if (i > 0 && i % 4 == 0) {
				out.append(' ');
			}
			out.append(clean.charAt(i));
		}
		return out.toString();
	}

	public static byte[] generateKey() {
		byte[] key = new byte[KEY_LENGTH];
		RANDOM.nextBytes(key);
		return key;
	}

	private static String stripWhitespace(String text) {
		if (text == null) {
			return "";
		}
		StringBuilder out = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) {
				out.append(c);
			}
		}
		return out.toString();
	}

	public static byte[] keyFromPassphrase(String passphrase, Passphrase info) {
		return Pbkdf2.hmacSha512(passphrase, info.salt().getBytes(StandardCharsets.UTF_8), info.iterations(), info.bits() / 8);
	}

	public static byte[] unlock(String input, KeyDescription description) throws SecretStorageException {
		if (!ALGORITHM.equals(description.algorithm())) {
			throw new SecretStorageException("unsupported secret storage key algorithm " + description.algorithm());
		}
		if (description.passphrase() != null) {
			byte[] key = keyFromPassphrase(input, description.passphrase());
			if (accepted(key, description)) {
				return key;
			}
			try {
				key = keyFromBase58(input);
				if (accepted(key, description)) {
					return key;
				}
			} catch (SecretStorageException e) {
			}
			throw new SecretStorageException("the passphrase or recovery key does not match the key description");
		}
		byte[] key = keyFromBase58(input);
		if (!accepted(key, description)) {
			throw new SecretStorageException("the recovery key does not match the key description");
		}
		return key;
	}

	private static boolean accepted(byte[] key, KeyDescription description) {
		return !description.hasCheck() || checkKey(key, description.iv(), description.mac());
	}

	public static JsonObject keyCheck(byte[] key) {
		JsonObject encrypted = encrypt(key, "", ZERO_MESSAGE);
		JsonObject out = Json.object();
		out.put("iv", encrypted.string("iv"));
		out.put("mac", encrypted.string("mac"));
		return out;
	}

	public static boolean checkKey(byte[] key, String iv, String mac) {
		try {
			byte[] ivBytes = Base64.getDecoder().decode(iv);
			byte[] macBytes = Base64.getDecoder().decode(mac);
			if (ivBytes.length != 16 || macBytes.length != 32) {
				return false;
			}
			byte[][] keys = deriveKeys(key, "");
			byte[] ciphertext = AesCtr.crypt(keys[0], ivBytes, ZERO_MESSAGE);
			return ConstantTime.equal(Hkdf.hmacSha256(keys[1], ciphertext), macBytes);
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	public static JsonObject encrypt(byte[] key, String name, byte[] plaintext) {
		byte[][] keys = deriveKeys(key, name);
		byte[] iv = new byte[16];
		RANDOM.nextBytes(iv);
		iv[8] &= 0x7F;
		byte[] ciphertext = AesCtr.crypt(keys[0], iv, plaintext);
		JsonObject out = Json.object();
		out.put("iv", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(iv));
		out.put("ciphertext", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(ciphertext));
		out.put("mac", ru.rezvorck.valence.crypto.primitives.ConstantTime.base64(Hkdf.hmacSha256(keys[1], ciphertext)));
		return out;
	}

	public static byte[] decrypt(byte[] key, String name, JsonObject encrypted) throws SecretStorageException {
		String ivText = encrypted.stringOr("iv", null);
		String ciphertextText = encrypted.stringOr("ciphertext", null);
		String macText = encrypted.stringOr("mac", null);
		if (ivText == null || ciphertextText == null || macText == null) {
			throw new SecretStorageException("the encrypted secret is incomplete");
		}
		byte[] iv;
		byte[] ciphertext;
		byte[] mac;
		try {
			iv = Base64.getDecoder().decode(ivText);
			ciphertext = Base64.getDecoder().decode(ciphertextText);
			mac = Base64.getDecoder().decode(macText);
		} catch (IllegalArgumentException e) {
			throw new SecretStorageException("the encrypted secret is not base64", e);
		}
		if (iv.length != 16 || mac.length != 32) {
			throw new SecretStorageException("the encrypted secret has a wrong length");
		}
		byte[][] keys = deriveKeys(key, name);
		if (!ConstantTime.equal(Hkdf.hmacSha256(keys[1], ciphertext), mac)) {
			throw new SecretStorageException("the secret's MAC does not verify");
		}
		return AesCtr.crypt(keys[0], iv, ciphertext);
	}

	private static byte[][] deriveKeys(byte[] key, String name) {
		if (key.length != KEY_LENGTH) {
			throw new IllegalArgumentException("a secret storage key has 32 bytes");
		}
		byte[] expanded = Hkdf.derive(ZERO_SALT, key, name.getBytes(StandardCharsets.UTF_8), 64);
		return new byte[][] {Arrays.copyOfRange(expanded, 0, 32), Arrays.copyOfRange(expanded, 32, 64)};
	}

	private static byte[] decodeBase58(String text) {
		if (text.isEmpty()) {
			throw new IllegalArgumentException("empty input");
		}
		BigInteger value = BigInteger.ZERO;
		for (int i = 0; i < text.length(); i++) {
			int digit = indexOf(text.charAt(i));
			if (digit < 0) {
				throw new IllegalArgumentException("character outside the base58 alphabet at " + i);
			}
			value = value.multiply(FIFTY_EIGHT).add(BigInteger.valueOf(digit));
		}
		int leadingZeros = 0;
		while (leadingZeros < text.length() && text.charAt(leadingZeros) == BASE58_ALPHABET[0]) {
			leadingZeros++;
		}
		byte[] magnitude = value.toByteArray();
		int start = magnitude.length > 0 && magnitude[0] == 0 ? 1 : 0;
		byte[] out = new byte[leadingZeros + magnitude.length - start];
		System.arraycopy(magnitude, start, out, leadingZeros, magnitude.length - start);
		return out;
	}

	private static String encodeBase58(byte[] input) {
		int zeros = 0;
		while (zeros < input.length && input[zeros] == 0) {
			zeros++;
		}
		BigInteger value = new BigInteger(1, input);
		StringBuilder out = new StringBuilder(input.length * 2);
		while (value.signum() > 0) {
			BigInteger[] division = value.divideAndRemainder(FIFTY_EIGHT);
			out.append(BASE58_ALPHABET[division[1].intValue()]);
			value = division[0];
		}
		for (int i = 0; i < zeros; i++) {
			out.append(BASE58_ALPHABET[0]);
		}
		return out.reverse().toString();
	}

	private static int indexOf(char c) {
		for (int i = 0; i < BASE58_ALPHABET.length; i++) {
			if (BASE58_ALPHABET[i] == c) {
				return i;
			}
		}
		return -1;
	}
}
