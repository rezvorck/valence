package ru.rezvorck.valence.crypto.megolm;

import java.io.ByteArrayOutputStream;
import java.security.SecureRandom;
import java.util.Base64;

import ru.rezvorck.valence.crypto.primitives.AesCbc;
import ru.rezvorck.valence.crypto.primitives.Ed25519;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Pickle;
import ru.rezvorck.valence.crypto.primitives.Varint;

public final class MegolmOutboundSession {
	static final byte SESSION_KEY_VERSION = 0x02;
	static final byte MESSAGE_VERSION = 0x03;
	private static final int MAC_LENGTH = 8;
	private static final int SIGNATURE_LENGTH = 64;
	private static final int DEFAULT_ROTATION_MESSAGES = 60;
	private static final long DEFAULT_ROTATION_MILLIS = 7L * 24 * 60 * 60 * 1000;

	private final MegolmRatchet ratchet = new MegolmRatchet();
	private final byte[] ed25519Seed = new byte[32];
	private byte[] ed25519Public;
	private long createdAt = System.currentTimeMillis();
	private int rotationMessages = DEFAULT_ROTATION_MESSAGES;
	private long rotationMillis = DEFAULT_ROTATION_MILLIS;
	private int messagesSent;

	public MegolmOutboundSession() {
		SecureRandom random = new SecureRandom();
		for (byte[] part : ratchet.parts) {
			random.nextBytes(part);
		}
		random.nextBytes(ed25519Seed);
		this.ed25519Public = Ed25519.publicKey(ed25519Seed);
	}

	private MegolmOutboundSession(Void marker) {
		this.ed25519Public = null;
	}

	public String sessionId() {
		return Base64.getEncoder().withoutPadding().encodeToString(ed25519Public);
	}

	public byte[] ed25519PublicKey() {
		return ed25519Public.clone();
	}

	public int messageIndex() {
		return ratchet.index;
	}

	public int messagesSent() {
		return messagesSent;
	}

	public void setRotation(int messages, long millis) {
		this.rotationMessages = messages;
		this.rotationMillis = millis;
	}

	public boolean shouldRotate() {
		return messagesSent >= rotationMessages || System.currentTimeMillis() - createdAt >= rotationMillis;
	}

	public byte[] sessionKey() {
		return sessionData(SESSION_KEY_VERSION, true);
	}

	public byte[] sessionKeyAt(byte[] ratchet, int index) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(SESSION_KEY_VERSION);
		writeInt32(out, index);
		out.write(ratchet, 0, MegolmRatchet.LENGTH);
		out.write(ed25519Public, 0, ed25519Public.length);
		byte[] signature = Ed25519.sign(ed25519Seed, out.toByteArray());
		out.write(signature, 0, signature.length);
		return out.toByteArray();
	}

	private byte[] sessionData(byte version, boolean sign) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(version);
		writeInt32(out, ratchet.index);
		byte[] parts = new byte[MegolmRatchet.LENGTH];
		ratchet.toBytes(parts, 0);
		out.write(parts, 0, parts.length);
		out.write(ed25519Public, 0, ed25519Public.length);
		if (sign) {
			byte[] signature = Ed25519.sign(ed25519Seed, out.toByteArray());
			out.write(signature, 0, signature.length);
		}
		return out.toByteArray();
	}

	public byte[] encrypt(byte[] plaintext) {
		byte[] keys = ratchet.messageKeys();
		byte[] ciphertext = AesCbc.encrypt(copy(keys, 0, 32), copy(keys, 64, 16), plaintext);
		ByteArrayOutputStream message = new ByteArrayOutputStream();
		message.write(MESSAGE_VERSION);
		message.write(0x08);
		Varint.write(message, ratchet.index);
		message.write(0x12);
		Varint.writeBytes(message, ciphertext);
		byte[] mac = Hkdf.hmacSha256(copy(keys, 32, 32), message.toByteArray());
		message.write(mac, 0, MAC_LENGTH);
		byte[] signature = Ed25519.sign(ed25519Seed, message.toByteArray());
		message.write(signature, 0, SIGNATURE_LENGTH);
		messagesSent++;
		ratchet.advance();
		return message.toByteArray();
	}

	static void writeInt32(ByteArrayOutputStream out, int value) {
		out.write(value >>> 24);
		out.write(value >>> 16);
		out.write(value >>> 8);
		out.write(value);
	}

	static int readInt32(byte[] in, int offset) {
		return ((in[offset] & 0xFF) << 24) | ((in[offset + 1] & 0xFF) << 16) | ((in[offset + 2] & 0xFF) << 8) | (in[offset + 3] & 0xFF);
	}

	static byte[] copy(byte[] in, int from, int length) {
		byte[] out = new byte[length];
		System.arraycopy(in, from, out, 0, length);
		return out;
	}

	private static final int PICKLE_VERSION = 1;

	public byte[] pickle() {
		byte[] parts = new byte[MegolmRatchet.LENGTH];
		ratchet.toBytes(parts, 0);
		return new Pickle.Writer(PICKLE_VERSION).int32(ratchet.index).bytes(parts).bytes(ed25519Seed).int64(createdAt)
				.int32(messagesSent).int32(rotationMessages).int64(rotationMillis).toBytes();
	}

	public static MegolmOutboundSession fromPickle(byte[] pickle) {
		Pickle.Reader r = new Pickle.Reader(pickle, PICKLE_VERSION);
		int index = r.int32();
		byte[] parts = r.bytes();
		byte[] seed = r.bytes();
		if (parts == null || seed == null || parts.length != MegolmRatchet.LENGTH || seed.length != 32) {
			throw new IllegalArgumentException("bad outbound session pickle");
		}
		MegolmOutboundSession session = new MegolmOutboundSession(null);
		session.ratchet.index = index;
		for (int i = 0; i < MegolmRatchet.PARTS; i++) {
			System.arraycopy(parts, i * MegolmRatchet.PART_LENGTH, session.ratchet.parts[i], 0, MegolmRatchet.PART_LENGTH);
		}
		System.arraycopy(seed, 0, session.ed25519Seed, 0, 32);
		session.ed25519Public = Ed25519.publicKey(session.ed25519Seed);
		session.createdAt = r.int64();
		session.messagesSent = r.int32();
		session.rotationMessages = r.int32();
		session.rotationMillis = r.int64();
		return session;
	}
}
