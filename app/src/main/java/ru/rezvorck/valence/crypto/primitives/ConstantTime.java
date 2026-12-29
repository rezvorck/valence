package ru.rezvorck.valence.crypto.primitives;

public final class ConstantTime {
	private ConstantTime() {}

	public static boolean isZero(byte[] a) {
		int acc = 0;
		for (byte b : a) {
			acc |= b;
		}
		return acc == 0;
	}

	public static boolean equal(byte[] a, byte[] b) {
		if (a.length != b.length) {
			return false;
		}
		int acc = 0;
		for (int i = 0; i < a.length; i++) {
			acc |= a[i] ^ b[i];
		}
		return acc == 0;
	}

	public static String hex(byte[] bytes) {
		StringBuilder out = new StringBuilder(bytes.length * 2);
		for (byte b : bytes) {
			out.append(Character.forDigit((b >>> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
		}
		return out.toString();
	}

	public static byte[] unhex(String hex) {
		String clean = hex.replaceAll("\\s", "");
		if (clean.length() % 2 != 0) {
			throw new IllegalArgumentException("odd hexadecimal length");
		}
		byte[] out = new byte[clean.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(clean.substring(2 * i, 2 * i + 2), 16);
		}
		return out;
	}

	public static byte[] unhexToBase64(String base64) {
		return java.util.Base64.getDecoder().decode(base64);
	}

	public static String base64(byte[] bytes) {
		return java.util.Base64.getEncoder().withoutPadding().encodeToString(bytes);
	}

	public static String sha256Hex(String text) {
		try {
			return hex(java.security.MessageDigest.getInstance("SHA-256").digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String sha256Hex(java.io.InputStream in) throws java.io.IOException {
		try {
			java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
			byte[] buffer = new byte[64 * 1024];
			for (int n; (n = in.read(buffer)) > 0; ) {
				digest.update(buffer, 0, n);
			}
			return hex(digest.digest());
		} catch (java.security.NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	public static String sha256Hex(java.io.File file) throws java.io.IOException {
		try (java.io.InputStream in = new java.io.FileInputStream(file)) {
			return sha256Hex(in);
		}
	}
}
