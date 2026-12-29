package ru.rezvorck.valence.crypto;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import ru.rezvorck.valence.crypto.primitives.AesCtr;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Sha256;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public final class EncryptedFile {
	public static final String VERSION = "v2";
	private static final String KEY_ALGORITHM = "A256CTR";
	private static final SecureRandom RANDOM = new SecureRandom();

	public static final class FileException extends Exception {
		private static final long serialVersionUID = 1L;

		public FileException(String message) {
			super(message);
		}

		public FileException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	public final String url;
	public final byte[] key;
	public final byte[] iv;
	public final byte[] sha256;

	private EncryptedFile(String url, byte[] key, byte[] iv, byte[] sha256) {
		this.url = url;
		this.key = key;
		this.iv = iv;
		this.sha256 = sha256;
	}

	public static EncryptedFile parse(JsonObject json) throws FileException {
		String url = json.stringOr("url", null);
		JsonObject jwk = json.objectOr("key", Json.object());
		String algorithm = jwk.stringOr("alg", KEY_ALGORITHM);
		if (url == null || !KEY_ALGORITHM.equals(algorithm)) {
			throw new FileException("not an encrypted attachment" + (url == null ? "" : " (key algorithm " + algorithm + ")"));
		}
		try {
			byte[] key = base64(jwk.stringOr("k", null));
			byte[] iv = base64(json.stringOr("iv", null));
			byte[] sha256 = base64(json.objectOr("hashes", Json.object()).stringOr("sha256", null));
			if (key.length != 32 || !(iv.length == 8 || iv.length == 16) || sha256.length != 32) {
				throw new FileException("the encrypted attachment's key, iv or hash has a wrong length (" + key.length + "/" + iv.length + "/" + sha256.length + ")");
			}
			if (iv.length == 8) {
				iv = Arrays.copyOf(iv, 16);
			}
			return new EncryptedFile(url, key, iv, sha256);
		} catch (IllegalArgumentException e) {
			throw new FileException("the encrypted attachment is malformed", e);
		}
	}

	public byte[] decrypt(byte[] ciphertext) throws FileException {
		if (!ConstantTime.equal(Sha256.hash(ciphertext), sha256)) {
			throw new FileException("the encrypted attachment does not match its hash");
		}
		return AesCtr.crypt(key, iv, ciphertext);
	}

	public static final class Encryption {
		private final byte[] key;
		private final byte[] iv;
		private final byte[] sha256;

		private Encryption(byte[] key, byte[] iv, byte[] sha256) {
			this.key = key;
			this.iv = iv;
			this.sha256 = sha256;
		}

		public JsonObject file(String mxcUrl) {
			return describe(mxcUrl, key, iv, sha256);
		}

		public byte[] sha256() {
			return sha256.clone();
		}
	}

	public record Output(JsonObject file, byte[] ciphertext) {}

	public static Output encrypt(byte[] plaintext, String mxcUrl) {
		byte[] key = random(32);
		byte[] iv = counterBlock();
		byte[] ciphertext = AesCtr.crypt(key, iv, plaintext);
		return new Output(describe(mxcUrl, key, iv, Sha256.hash(ciphertext)), ciphertext);
	}

	public static Encryption encryptFile(File plaintext, File target) throws IOException, FileException {
		byte[] key = random(32);
		byte[] iv = counterBlock();
		MessageDigest hash;
		Cipher cipher;
		try {
			hash = MessageDigest.getInstance("SHA-256");
			cipher = Cipher.getInstance("AES/CTR/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv));
		} catch (GeneralSecurityException e) {
			throw new FileException("AES-CTR or SHA-256 is unavailable", e);
		}
		try (InputStream in = new FileInputStream(plaintext); OutputStream out = new FileOutputStream(target)) {
			byte[] buffer = new byte[256 * 1024];
			int read;
			while ((read = in.read(buffer)) != -1) {
				write(cipher.update(buffer, 0, read), hash, out);
			}
			try {
				write(cipher.doFinal(), hash, out);
			} catch (GeneralSecurityException e) {
				throw new FileException("AES-CTR failed", e);
			}
		}
		return new Encryption(key, iv, hash.digest());
	}

	private static void write(byte[] block, MessageDigest hash, OutputStream out) throws IOException {
		if (block != null && block.length > 0) {
			hash.update(block);
			out.write(block);
		}
	}

	private static byte[] counterBlock() {
		byte[] iv = new byte[16];
		RANDOM.nextBytes(iv);
		for (int i = 8; i < 16; i++) {
			iv[i] = 0;
		}
		return iv;
	}

	private static byte[] random(int length) {
		byte[] key = new byte[length];
		RANDOM.nextBytes(key);
		return key;
	}

	private static JsonObject describe(String mxcUrl, byte[] key, byte[] iv, byte[] sha256) {
		JsonObject file = Json.object();
		file.put("url", mxcUrl);
		file.put("v", VERSION);
		JsonObject jwk = Json.object();
		jwk.put("kty", "oct");
		jwk.put("alg", KEY_ALGORITHM);
		jwk.put("ext", true);
		jwk.put("k", Base64.getUrlEncoder().withoutPadding().encodeToString(key));
		JsonArray keyOps = Json.array();
		keyOps.add("encrypt");
		keyOps.add("decrypt");
		jwk.put("key_ops", keyOps);
		file.put("key", jwk);
		file.put("iv", unpadded(iv));
		file.put("hashes", Json.object().put("sha256", unpadded(sha256)));
		return file;
	}

	private static String unpadded(byte[] bytes) {
		return Base64.getEncoder().withoutPadding().encodeToString(bytes);
	}

	private static byte[] base64(String text) {
		if (text == null) {
			throw new IllegalArgumentException("missing");
		}
		return Base64.getDecoder().decode(text.replace('-', '+').replace('_', '/'));
	}
}
