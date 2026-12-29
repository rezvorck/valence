package ru.rezvorck.valence.crypto.primitives;

public final class X25519 {
	public static final byte[] BASE = base();

	private X25519() {}

	private static byte[] base() {
		byte[] u = new byte[32];
		u[0] = 9;
		return u;
	}

	public static byte[] publicKey(byte[] scalar) {
		return sharedSecret(scalar, BASE);
	}

	public static byte[] sharedSecret(byte[] scalar, byte[] u) {
		if (scalar.length != 32 || u.length != 32) {
			throw new IllegalArgumentException("32 bytes expected");
		}
		byte[] k = scalar.clone();
		k[0] = (byte) (k[0] & 248);
		k[31] = (byte) ((k[31] & 127) | 64);
		byte[] ub = u.clone();
		ub[31] = (byte) (ub[31] & 0x7f);

		Fe x1 = Fe.fromBytes(ub);
		Fe x2 = Fe.one();
		Fe z2 = Fe.zero();
		Fe x3 = x1.copy();
		Fe z3 = Fe.one();
		long swap = 0;
		for (int t = 254; t >= 0; t--) {
			long kt = (k[t >> 3] >>> (t & 7)) & 1;
			swap ^= kt;
			Fe.swap(x2, x3, swap);
			Fe.swap(z2, z3, swap);
			swap = kt;

			Fe a = new Fe();
			Fe.add(a, x2, z2);
			Fe aa = new Fe();
			Fe.square(aa, a);
			Fe b = new Fe();
			Fe.sub(b, x2, z2);
			Fe bb = new Fe();
			Fe.square(bb, b);
			Fe e = new Fe();
			Fe.sub(e, aa, bb);
			Fe c = new Fe();
			Fe.add(c, x3, z3);
			Fe d = new Fe();
			Fe.sub(d, x3, z3);
			Fe da = new Fe();
			Fe.mul(da, d, a);
			Fe cb = new Fe();
			Fe.mul(cb, c, b);
			Fe t0 = new Fe();
			Fe.add(t0, da, cb);
			Fe.square(x3, t0);
			Fe t1 = new Fe();
			Fe.sub(t1, da, cb);
			Fe t2 = new Fe();
			Fe.square(t2, t1);
			Fe.mul(z3, x1, t2);
			Fe.mul(x2, aa, bb);
			Fe t3 = new Fe();
			Fe.mulSmall(t3, e, 121665);
			Fe.add(t3, t3, aa);
			Fe.mul(z2, e, t3);
		}
		Fe.swap(x2, x3, swap);
		Fe.swap(z2, z3, swap);

		Fe zi = new Fe();
		Fe.invert(zi, z2);
		Fe r = new Fe();
		Fe.mul(r, x2, zi);
		return r.toBytes();
	}
}
