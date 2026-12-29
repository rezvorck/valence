package ru.rezvorck.valence.crypto.primitives;

final class GroupEd25519 {
	static final class P3 {
		final Fe x = new Fe();
		final Fe y = new Fe();
		final Fe z = new Fe();
		final Fe t = new Fe();

		void set(P3 other) {
			x.set(other.x);
			y.set(other.y);
			z.set(other.z);
			t.set(other.t);
		}
	}

	private static final Fe D = computeD();

	private static final Fe D2 = new Fe();

	private static final byte[] P_MINUS_1_OVER_4 = exponentOfSqrtM1();

	private static final Fe SQRT_M1 = computeSqrtM1();

	static {
		Fe.mulSmall(D2, D, 2);
	}

	private static byte[] exponentOfSqrtM1() {
		byte[] e = new byte[32];
		e[0] = (byte) 0xfb;
		e[31] = 0x1f;
		for (int i = 1; i < 31; i++) {
			e[i] = (byte) 0xff;
		}
		return e;
	}

	static final P3 BASE = decode(ConstantTime.unhex("5866666666666666666666666666666666666666666666666666666666666666"));

	private GroupEd25519() {}

	private static Fe computeD() {
		Fe n = Fe.one();
		Fe.mulSmall(n, n, 121665);
		Fe inv = new Fe();
		Fe one = Fe.one();
		Fe.mulSmall(one, one, 121666);
		Fe.invert(inv, one);
		Fe d = new Fe();
		Fe.mul(d, n, inv);
		d.negate();
		return d;
	}

	private static Fe computeSqrtM1() {
		Fe base = Fe.one();
		Fe.mulSmall(base, base, 2);
		Fe r = new Fe();

		Fe acc = Fe.one();
		Fe tmp = new Fe();
		byte[] e = P_MINUS_1_OVER_4;
		for (int i = e.length - 1; i >= 0; i--) {
			for (int bit = 7; bit >= 0; bit--) {
				Fe.square(tmp, acc);
				if (((e[i] >> bit) & 1) == 1) {
					Fe.mul(acc, tmp, base);
				} else {
					acc.set(tmp);
				}
			}
		}
		r.set(acc);
		return r;
	}

	static P3 identity() {
		P3 p = new P3();
		p.y.set(Fe.one());
		p.z.set(Fe.one());
		return p;
	}

	static void add(P3 r, P3 p, P3 q) {
		Fe a = new Fe();
		Fe u = new Fe();
		Fe v = new Fe();
		Fe.sub(u, p.y, p.x);
		Fe.sub(v, q.y, q.x);
		Fe.mul(a, u, v);
		Fe b = new Fe();
		Fe.add(u, p.y, p.x);
		Fe.add(v, q.y, q.x);
		Fe.mul(b, u, v);
		Fe c = new Fe();
		Fe.mul(c, p.t, q.t);
		Fe.mulSmall(c, c, 1);
		Fe dd = new Fe();
		Fe.mul(dd, p.z, q.z);
		Fe.mulSmall(dd, dd, 2);
		Fe c2 = new Fe();
		Fe.mul(c2, c, D2);
		Fe e = new Fe();
		Fe.sub(e, b, a);
		Fe f = new Fe();
		Fe.sub(f, dd, c2);
		Fe g = new Fe();
		Fe.add(g, dd, c2);
		Fe h = new Fe();
		Fe.add(h, b, a);
		Fe.mul(r.x, e, f);
		Fe.mul(r.y, g, h);
		Fe.mul(r.t, e, h);
		Fe.mul(r.z, f, g);
	}

	static void doubling(P3 r, P3 p) {
		Fe a = new Fe();
		Fe.square(a, p.x);
		Fe b = new Fe();
		Fe.square(b, p.y);
		Fe c = new Fe();
		Fe.square(c, p.z);
		Fe.mulSmall(c, c, 2);
		Fe s = new Fe();
		Fe.add(s, p.x, p.y);
		Fe h = new Fe();
		Fe.add(h, a, b);
		Fe e = new Fe();
		Fe.square(s, s);
		Fe.sub(e, h, s);
		Fe g = new Fe();
		Fe.sub(g, a, b);
		Fe f = new Fe();
		Fe.add(f, c, g);
		Fe.mul(r.x, e, f);
		Fe.mul(r.y, g, h);
		Fe.mul(r.t, e, h);
		Fe.mul(r.z, f, g);
	}

	static void scalarMult(P3 r, P3 p, byte[] scalar) {
		if (scalar.length != 32) {
			throw new IllegalArgumentException("32 bytes expected");
		}
		P3 acc = identity();
		P3 sum = new P3();
		for (int t = 254; t >= 0; t--) {
			doubling(acc, acc);
			add(sum, acc, p);
			long bit = (scalar[t >> 3] >>> (t & 7)) & 1;
			Fe.select(acc.x, acc.x, sum.x, bit);
			Fe.select(acc.y, acc.y, sum.y, bit);
			Fe.select(acc.z, acc.z, sum.z, bit);
			Fe.select(acc.t, acc.t, sum.t, bit);
		}
		r.set(acc);
	}

	static byte[] encode(P3 p) {
		Fe zi = new Fe();
		Fe.invert(zi, p.z);
		Fe x = new Fe();
		Fe.mul(x, p.x, zi);
		Fe y = new Fe();
		Fe.mul(y, p.y, zi);
		byte[] out = y.toBytes();
		out[31] |= (byte) ((x.toBytes()[0] & 1) << 7);
		return out;
	}

	static P3 decode(byte[] in) {
		if (in == null || in.length != 32) {
			return null;
		}
		byte[] yb = in.clone();
		int sign = (yb[31] >>> 7) & 1;
		yb[31] &= 0x7f;
		if (!Fe.canonical(yb)) {
			return null;
		}
		Fe y = Fe.fromBytes(yb);
		Fe y2 = new Fe();
		Fe.square(y2, y);
		Fe u = new Fe();
		Fe.sub(u, y2, Fe.one());
		Fe v = new Fe();
		Fe.mul(v, y2, D);
		Fe.add(v, v, Fe.one());
		Fe v3 = new Fe();
		Fe.square(v3, v);
		Fe.mul(v3, v3, v);
		Fe v7 = new Fe();
		Fe.square(v7, v3);
		Fe.mul(v7, v7, v);
		Fe t = new Fe();
		Fe.mul(t, u, v7);
		Fe.powP58(t, t);
		Fe x = new Fe();
		Fe.mul(x, u, v3);
		Fe.mul(x, x, t);
		Fe vx2 = new Fe();
		Fe.square(vx2, x);
		Fe.mul(vx2, vx2, v);
		Fe negU = u.copy();
		negU.negate();
		if (!vx2.equals(u)) {
			if (vx2.equals(negU)) {
				Fe.mul(x, x, SQRT_M1);
			} else {
				return null;
			}
		}
		if (x.isZero() && sign == 1) {
			return null;
		}
		if (x.isNegative() != (sign == 1)) {
			x.negate();
		}
		P3 p = new P3();
		p.x.set(x);
		p.y.set(y);
		p.z.set(Fe.one());
		Fe.mul(p.t, x, y);
		return p;
	}
}
