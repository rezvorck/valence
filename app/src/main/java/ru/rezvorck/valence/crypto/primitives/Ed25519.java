package ru.rezvorck.valence.crypto.primitives;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class Ed25519 {
	public static final int SEED_SIZE = 32;
	public static final int PUBLIC_KEY_SIZE = 32;
	public static final int SIGNATURE_SIZE = 64;

	private Ed25519() {}

	public static byte[] publicKey(byte[] seed) {
		byte[][] expanded = expand(seed);
		GroupEd25519.P3 a = new GroupEd25519.P3();
		GroupEd25519.scalarMult(a, GroupEd25519.BASE, expanded[0]);
		return GroupEd25519.encode(a);
	}

	public static byte[] sign(byte[] seed, byte[] message) {
		byte[][] expanded = expand(seed);
		byte[] s = expanded[0];
		byte[] prefix = expanded[1];
		byte[] a = publicKey(seed);
		return signExpanded(s, prefix, a, message);
	}

	private static byte[] signExpanded(byte[] s, byte[] prefix, byte[] a, byte[] message) {
		byte[] r = ScalarL.reduceHash(sha512(prefix, message));
		GroupEd25519.P3 rp = new GroupEd25519.P3();
		GroupEd25519.scalarMult(rp, GroupEd25519.BASE, r);
		byte[] rEnc = GroupEd25519.encode(rp);
		byte[] k = ScalarL.reduceHash(sha512(rEnc, a, message));
		byte[] sig = ScalarL.mulAdd(k, s, r);
		byte[] out = new byte[SIGNATURE_SIZE];
		System.arraycopy(rEnc, 0, out, 0, 32);
		System.arraycopy(sig, 0, out, 32, 32);
		return out;
	}

	public static boolean verify(byte[] publicKey, byte[] message, byte[] signature) {
		if (publicKey == null || publicKey.length != PUBLIC_KEY_SIZE || signature == null || signature.length != SIGNATURE_SIZE) {
			return false;
		}
		byte[] rEnc = new byte[32];
		byte[] s = new byte[32];
		System.arraycopy(signature, 0, rEnc, 0, 32);
		System.arraycopy(signature, 32, s, 0, 32);
		GroupEd25519.P3 a = GroupEd25519.decode(publicKey);
		GroupEd25519.P3 r = GroupEd25519.decode(rEnc);
		if (a == null || r == null || !ScalarL.canonical(s)) {
			return false;
		}
		byte[] k = ScalarL.reduceHash(sha512(rEnc, publicKey, message));
		GroupEd25519.P3 left = new GroupEd25519.P3();
		GroupEd25519.scalarMult(left, GroupEd25519.BASE, s);
		GroupEd25519.P3 right = new GroupEd25519.P3();
		GroupEd25519.scalarMult(right, a, k);
		GroupEd25519.add(right, right, r);
		return ConstantTime.equal(GroupEd25519.encode(left), GroupEd25519.encode(right));
	}

	private static byte[][] expand(byte[] seed) {
		if (seed == null || seed.length != SEED_SIZE) {
			throw new IllegalArgumentException("a 32-byte seed is expected");
		}
		byte[] hash = sha512(seed);
		byte[] s = new byte[32];
		byte[] prefix = new byte[32];
		System.arraycopy(hash, 0, s, 0, 32);
		System.arraycopy(hash, 32, prefix, 0, 32);
		s[0] = (byte) (s[0] & 248);
		s[31] = (byte) ((s[31] & 63) | 64);
		return new byte[][] {s, prefix};
	}

	static byte[] sha512(byte[]... parts) {
		MessageDigest digest;
		try {
			digest = MessageDigest.getInstance("SHA-512");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-512 is missing", e);
		}
		for (byte[] part : parts) {
			digest.update(part);
		}
		return digest.digest();
	}
}
