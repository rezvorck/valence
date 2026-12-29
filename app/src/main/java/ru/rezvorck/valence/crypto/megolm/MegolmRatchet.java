package ru.rezvorck.valence.crypto.megolm;

import ru.rezvorck.valence.crypto.primitives.Hkdf;

final class MegolmRatchet {
	static final int PARTS = 4;
	static final int PART_LENGTH = 32;
	static final int LENGTH = PARTS * PART_LENGTH;

	final byte[][] parts = new byte[PARTS][PART_LENGTH];
	int index;

	MegolmRatchet() {}

	MegolmRatchet(byte[][] parts, int index) {
		for (int i = 0; i < PARTS; i++) {
			this.parts[i] = parts[i].clone();
		}
		this.index = index;
	}

	MegolmRatchet copy() {
		return new MegolmRatchet(parts, index);
	}

	static MegolmRatchet fromBytes(byte[] bytes, int offset, int index) {
		byte[][] parts = new byte[PARTS][];
		for (int i = 0; i < PARTS; i++) {
			parts[i] = new byte[PART_LENGTH];
			System.arraycopy(bytes, offset + i * PART_LENGTH, parts[i], 0, PART_LENGTH);
		}
		return new MegolmRatchet(parts, index);
	}

	void toBytes(byte[] out, int offset) {
		for (int i = 0; i < PARTS; i++) {
			System.arraycopy(parts[i], 0, out, offset + i * PART_LENGTH, PART_LENGTH);
		}
	}

	void advance() {
		index++;
		if (index % (1 << 24) == 0) {
			reseed(0);
		} else if (index % (1 << 16) == 0) {
			reseed(1);
		} else if (index % (1 << 8) == 0) {
			reseed(2);
		} else {
			parts[3] = Hkdf.hmacSha256(parts[3], (byte) 3);
		}
	}

	void advanceTo(int target) {
		if (target < index) {
			throw new IllegalArgumentException("cannot wind the ratchet backwards");
		}
		while (index < target) {
			advance();
		}
	}

	private void reseed(int source) {
		byte[] old = parts[source];
		parts[source] = Hkdf.hmacSha256(old, (byte) source);
		for (int i = source + 1; i < PARTS; i++) {
			parts[i] = Hkdf.hmacSha256(old, (byte) i);
		}
	}

	byte[] messageKeys() {
		byte[] ikm = new byte[LENGTH];
		toBytes(ikm, 0);
		return Hkdf.derive(new byte[32], ikm, "MEGOLM_KEYS".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 80);
	}
}
