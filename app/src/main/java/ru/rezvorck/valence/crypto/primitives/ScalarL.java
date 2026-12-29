package ru.rezvorck.valence.crypto.primitives;

import java.math.BigInteger;
import java.util.Arrays;

final class ScalarL {
	static final int LIMBS = 10;
	private static final long MASK = (1L << 26) - 1;
	private static final BigInteger ORDER_BIG = new BigInteger("7237005577332262213973186563042994240857116359379907606001950938285454250989");
	private static final long[] ORDER = limbs(ORDER_BIG, LIMBS);

	private ScalarL() {}

	private static long[] limbs(BigInteger value, int count) {
		long[] out = new long[count];
		BigInteger radix = BigInteger.TWO.pow(26);
		for (int i = 0; i < count; i++) {
			out[i] = value.mod(radix).longValue();
			value = value.shiftRight(26);
		}
		return out;
	}

	static byte[] mulAdd(byte[] a, byte[] b, byte[] c) {
		long[] x = fromBytes(a);
		long[] y = fromBytes(b);
		long[] z = fromBytes(c);
		long[] t = new long[20];
		for (int i = 0; i < LIMBS; i++) {
			for (int j = 0; j < LIMBS; j++) {
				t[i + j] += x[i] * y[j];
			}
			t[i] += z[i];
		}
		carry(t);
		return toBytes(reduce(t));
	}

	static byte[] reduceHash(byte[] hash) {
		if (hash.length != 64) {
			throw new IllegalArgumentException("64 bytes expected");
		}
		long[] t = new long[20];
		for (int i = 0; i < 20; i++) {
			long v = 0;
			for (int bit = 0; bit < 26; bit++) {
				int index = 26 * i + bit;
				if (index < 512) {
					v |= ((hash[index >> 3] >>> (index & 7)) & 1L) << bit;
				}
			}
			t[i] = v;
		}
		return toBytes(reduce(t));
	}

	static boolean canonical(byte[] scalar) {
		return scalar.length == 32 && Arrays.equals(toBytes(fromBytes(scalar)), scalar);
	}

	private static long[] fromBytes(byte[] in) {
		if (in.length != 32) {
			throw new IllegalArgumentException("32 bytes expected");
		}
		long[] out = new long[LIMBS];
		for (int i = 0; i < LIMBS; i++) {
			long v = 0;
			for (int bit = 0; bit < 26; bit++) {
				int index = 26 * i + bit;
				if (index < 256) {
					v |= ((in[index >> 3] >>> (index & 7)) & 1L) << bit;
				}
			}
			out[i] = v;
		}
		return out;
	}

	private static byte[] toBytes(long[] limbs) {
		byte[] out = new byte[32];
		for (int i = 0; i < LIMBS; i++) {
			int bytePos = (26 * i) >> 3;
			int bitPos = (26 * i) & 7;
			long x = limbs[i] << bitPos;
			for (int b = 0; b < 4 && bytePos + b < 32; b++) {
				out[bytePos + b] |= (byte) (x >> (8 * b));
			}
		}
		return out;
	}

	private static void carry(long[] t) {
		for (int k = 0; k < 19; k++) {
			long c = t[k] >> 26;
			t[k] &= MASK;
			t[k + 1] += c;
		}
	}

	private static long[] reduce(long[] t) {
		long[] r = new long[LIMBS];
		long[] d = new long[LIMBS];
		for (int bit = 519; bit >= 0; bit--) {
			long c = (t[bit / 26] >>> (bit % 26)) & 1;
			for (int i = 0; i < LIMBS; i++) {
				long v = (r[i] << 1) | c;
				r[i] = v & MASK;
				c = v >>> 26;
			}
			long borrow = 0;
			for (int i = 0; i < LIMBS; i++) {
				long v = r[i] - ORDER[i] - borrow;
				d[i] = v & MASK;
				borrow = (v >> 26) & 1;
			}
			long mask = -(borrow ^ 1);
			for (int i = 0; i < LIMBS; i++) {
				r[i] ^= mask & (r[i] ^ d[i]);
			}
		}
		return r;
	}
}
