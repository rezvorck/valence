package ru.rezvorck.valence.crypto.primitives;

import java.util.Arrays;

final class Fe {
	static final int LIMBS = 10;
	private static final long MASK = (1L << 26) - 1;
	private static final long HALF = 1L << 25;

	private static final long[] P = limbs(new java.math.BigInteger("1").shiftLeft(255).subtract(java.math.BigInteger.valueOf(19)));

	private static final long[] P31 = limbs(new java.math.BigInteger("1").shiftLeft(255).subtract(java.math.BigInteger.valueOf(19)).multiply(java.math.BigInteger.valueOf(31)));

	private static final long FOLD = 608L;

	private static final byte[] P_MINUS_2 = new byte[32];
	private static final byte[] P_MINUS_5_OVER_8 = new byte[32];

	private static long[] limbs(java.math.BigInteger value) {
		long[] out = new long[LIMBS];
		java.math.BigInteger radix = java.math.BigInteger.TWO.pow(26);
		for (int i = 0; i < LIMBS; i++) {
			out[i] = value.mod(radix).longValue();
			value = value.shiftRight(26);
		}
		return out;
	}

	static {
		P_MINUS_2[0] = (byte) 0xeb;
		P_MINUS_2[31] = 0x7f;
		P_MINUS_5_OVER_8[0] = (byte) 0xfd;
		P_MINUS_5_OVER_8[31] = 0x0f;
		for (int i = 1; i < 31; i++) {
			P_MINUS_2[i] = (byte) 0xff;
			P_MINUS_5_OVER_8[i] = (byte) 0xff;
		}
	}

	final long[] l = new long[LIMBS];

	Fe() {}

	private Fe(long[] limbs) {
		System.arraycopy(limbs, 0, l, 0, LIMBS);
	}

	static Fe zero() {
		return new Fe();
	}

	static Fe one() {
		Fe f = new Fe();
		f.l[0] = 1;
		return f;
	}

	Fe copy() {
		return new Fe(l);
	}

	void set(Fe other) {
		System.arraycopy(other.l, 0, l, 0, LIMBS);
	}

	private static void carry(long[] h) {
		long c;
		for (int i = 0; i < 9; i++) {
			c = (h[i] + HALF) >> 26;
			h[i] -= c << 26;
			h[i + 1] += c;
		}
		c = (h[9] + HALF) >> 26;
		h[9] -= c << 26;
		h[0] += c * FOLD;
		c = (h[0] + HALF) >> 26;
		h[0] -= c << 26;
		h[1] += c;
	}

	static void add(Fe h, Fe a, Fe b) {
		for (int i = 0; i < LIMBS; i++) {
			h.l[i] = a.l[i] + b.l[i];
		}
		carry(h.l);
	}

	static void sub(Fe h, Fe a, Fe b) {
		for (int i = 0; i < LIMBS; i++) {
			h.l[i] = a.l[i] - b.l[i];
		}
		carry(h.l);
	}

	void negate() {
		for (int i = 0; i < LIMBS; i++) {
			l[i] = -l[i];
		}
		carry(l);
	}

	static void mulSmall(Fe h, Fe a, long k) {
		for (int i = 0; i < LIMBS; i++) {
			h.l[i] = a.l[i] * k;
		}
		carry(h.l);
	}

	static void mul(Fe h, Fe a, Fe b) {
		long[] t = new long[19];
		for (int i = 0; i < LIMBS; i++) {
			long ai = a.l[i];
			for (int j = 0; j < LIMBS; j++) {
				t[i + j] += ai * b.l[j];
			}
		}

		for (int k = 0; k < 19; k++) {
			long c = (t[k] + HALF) >> 26;
			t[k] -= c << 26;
			if (k < 18) {
				t[k + 1] += c;
			} else {
				t[9] += c * FOLD;
			}
		}
		for (int k = 18; k >= LIMBS; k--) {
			t[k - LIMBS] += t[k] * FOLD;
		}
		System.arraycopy(t, 0, h.l, 0, LIMBS);
		carry(h.l);
	}

	static void square(Fe h, Fe a) {
		mul(h, a, a);
	}

	static void select(Fe h, Fe a, Fe b, long bit) {
		long mask = -bit;
		for (int i = 0; i < LIMBS; i++) {
			h.l[i] = a.l[i] ^ (mask & (a.l[i] ^ b.l[i]));
		}
	}

	static void swap(Fe a, Fe b, long bit) {
		long mask = -bit;
		for (int i = 0; i < LIMBS; i++) {
			long x = mask & (a.l[i] ^ b.l[i]);
			a.l[i] ^= x;
			b.l[i] ^= x;
		}
	}

	static void invert(Fe h, Fe a) {
		pow(h, a, P_MINUS_2);
	}

	static void powP58(Fe h, Fe a) {
		pow(h, a, P_MINUS_5_OVER_8);
	}

	private static void pow(Fe h, Fe a, byte[] exponent) {
		Fe base = a.copy();
		Fe r = new Fe();
		h.set(one());
		for (int i = exponent.length - 1; i >= 0; i--) {
			for (int bit = 7; bit >= 0; bit--) {
				square(r, h);
				if (((exponent[i] >> bit) & 1) == 1) {
					mul(h, r, base);
				} else {
					h.set(r);
				}
			}
		}
	}

	private static void conditionalSubtract(long[] t) {
		long[] d = new long[LIMBS];
		long borrow = 0;
		for (int i = 0; i < LIMBS; i++) {
			long v = t[i] - P[i] - borrow;
			d[i] = v & MASK;
			borrow = (v >> 26) & 1;
		}
		long mask = -(borrow ^ 1);
		for (int i = 0; i < LIMBS; i++) {
			t[i] ^= mask & (t[i] ^ d[i]);
		}
	}

	byte[] toBytes() {
		long[] t = new long[LIMBS];
		for (int i = 0; i < LIMBS; i++) {
			t[i] = l[i] + P31[i];
		}
		for (int i = 0; i < 9; i++) {
			long c = t[i] >> 26;
			t[i] &= MASK;
			t[i + 1] += c;
		}
		long c = t[9] >> 26;
		t[9] &= MASK;
		t[0] += c * FOLD;
		c = t[0] >> 26;
		t[0] &= MASK;
		t[1] += c;

		for (int k = 0; k < 64; k++) {
			conditionalSubtract(t);
		}
		return encode(t);
	}

	private static byte[] encode(long[] t) {
		byte[] out = new byte[32];
		for (int i = 0; i < LIMBS; i++) {
			int bytePos = (26 * i) >> 3;
			int bitPos = (26 * i) & 7;
			long x = t[i] << bitPos;
			for (int b = 0; b < 4 && bytePos + b < 32; b++) {
				out[bytePos + b] |= (byte) (x >> (8 * b));
			}
		}
		return out;
	}

	static Fe fromBytes(byte[] in) {
		Fe f = new Fe();
		for (int i = 0; i < LIMBS; i++) {
			long v = 0;
			for (int bit = 0; bit < 26; bit++) {
				int index = 26 * i + bit;
				if (index < 256) {
					v |= ((in[index >> 3] >>> (index & 7)) & 1L) << bit;
				}
			}
			f.l[i] = v;
		}
		carry(f.l);
		return f;
	}

	boolean isZero() {
		return ConstantTime.isZero(toBytes());
	}

	static boolean canonical(byte[] in) {
		return Arrays.equals(fromBytes(in).toBytes(), in);
	}

	boolean isNegative() {
		return (toBytes()[0] & 1) == 1;
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof Fe f && Arrays.equals(toBytes(), f.toBytes());
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(toBytes());
	}

	@Override
	public String toString() {
		return ConstantTime.hex(toBytes());
	}
}
