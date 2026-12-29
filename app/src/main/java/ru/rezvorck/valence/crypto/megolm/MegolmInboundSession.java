package ru.rezvorck.valence.crypto.megolm;

import java.io.ByteArrayOutputStream;

import ru.rezvorck.valence.crypto.primitives.AesCbc;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Ed25519;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Pickle;
import ru.rezvorck.valence.crypto.primitives.Varint;

public final class MegolmInboundSession {
	static final byte SESSION_KEY_VERSION = 0x02;
	static final byte EXPORT_VERSION = 0x01;
	static final int SIGNATURE_LENGTH = 64;
	private static final int MAC_LENGTH = 8;

	public static final class MegolmException extends RuntimeException {
		private static final long serialVersionUID = 1L;

		MegolmException(String message) {
			super(message);
		}
	}

	public static final class Decrypted {
		public final byte[] plaintext;
		public final int index;

		Decrypted(byte[] plaintext, int index) {
			this.plaintext = plaintext;
			this.index = index;
		}
	}

	private final MegolmRatchet earliest;

	private final MegolmRatchet latest;
	private final byte[] ed25519Public;
	private boolean verified;

	private MegolmInboundSession(MegolmRatchet ratchet, byte[] ed25519Public, boolean verified) {
		this.earliest = ratchet;
		this.latest = ratchet.copy();
		this.ed25519Public = ed25519Public;
		this.verified = verified;
	}

	public static MegolmInboundSession fromSessionKey(byte[] sessionKey) {
		if (sessionKey == null || sessionKey.length != 165 + SIGNATURE_LENGTH || sessionKey[0] != SESSION_KEY_VERSION) {
			throw new MegolmException("not a Megolm session key");
		}

		byte[] publicKey = MegolmOutboundSession.copy(sessionKey, 133, 32);
		byte[] signed = MegolmOutboundSession.copy(sessionKey, 0, 165);
		byte[] signature = MegolmOutboundSession.copy(sessionKey, 165, SIGNATURE_LENGTH);
		if (!Ed25519.verify(publicKey, signed, signature)) {
			throw new MegolmException("bad session key signature");
		}
		return parse(sessionKey, publicKey, true);
	}

	public static MegolmInboundSession importSession(byte[] exported) {
		if (exported == null || exported.length != 165 || exported[0] != EXPORT_VERSION) {
			throw new MegolmException("not exported Megolm session data");
		}
		return parse(exported, MegolmOutboundSession.copy(exported, 133, 32), false);
	}

	private static MegolmInboundSession parse(byte[] data, byte[] publicKey, boolean verified) {
		int index = MegolmOutboundSession.readInt32(data, 1);
		if (index < 0) {
			throw new MegolmException("negative ratchet index");
		}
		return new MegolmInboundSession(MegolmRatchet.fromBytes(data, 5, index), publicKey, verified);
	}

	public String sessionId() {
		return java.util.Base64.getEncoder().withoutPadding().encodeToString(ed25519Public);
	}

	public byte[] ed25519PublicKey() {
		return ed25519Public.clone();
	}

	public int firstKnownIndex() {
		return earliest.index;
	}

	public byte[] earliestRatchet() {
		byte[] parts = new byte[MegolmRatchet.LENGTH];
		earliest.toBytes(parts, 0);
		return parts;
	}

	public boolean verified() {
		return verified;
	}

	public byte[] export() {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(EXPORT_VERSION);
		MegolmOutboundSession.writeInt32(out, earliest.index);
		byte[] parts = new byte[MegolmRatchet.LENGTH];
		earliest.toBytes(parts, 0);
		out.write(parts, 0, parts.length);
		out.write(ed25519Public, 0, ed25519Public.length);
		return out.toByteArray();
	}

	public Decrypted decrypt(byte[] message) {
		if (message == null || message.length < 1 + MAC_LENGTH + SIGNATURE_LENGTH || message[0] != MegolmOutboundSession.MESSAGE_VERSION) {
			throw new MegolmException("not a Megolm message");
		}
		byte[] signed = MegolmOutboundSession.copy(message, 0, message.length - SIGNATURE_LENGTH);
		byte[] signature = MegolmOutboundSession.copy(message, message.length - SIGNATURE_LENGTH, SIGNATURE_LENGTH);
		if (!Ed25519.verify(ed25519Public, signed, signature)) {
			throw new MegolmException("bad message signature");
		}
		int end = message.length - SIGNATURE_LENGTH - MAC_LENGTH;
		Long index = null;
		byte[] ciphertext = null;
		int[] pos = {1};
		while (pos[0] < end) {
			int tag = (int) Varint.read(message, pos);
			switch (tag) {
				case 0x08 -> index = Varint.read(message, pos);
				case 0x12 -> ciphertext = Varint.readBytes(message, pos);
				default -> {
					if ((tag & 7) == 0) {
						Varint.read(message, pos);
					} else if ((tag & 7) == 2) {
						Varint.readBytes(message, pos);
					} else {
						throw new MegolmException("unsupported payload value type");
					}
				}
			}
		}
		if (index == null || ciphertext == null) {
			throw new MegolmException("incomplete message");
		}
		byte[] keys = keysFor(index.intValue());
		byte[] mac = Hkdf.hmacSha256(MegolmOutboundSession.copy(keys, 32, 32), MegolmOutboundSession.copy(message, 0, end));
		if (!ConstantTime.equal(MegolmOutboundSession.copy(mac, 0, MAC_LENGTH), MegolmOutboundSession.copy(message, end, MAC_LENGTH))) {
			throw new MegolmException("bad message MAC");
		}
		byte[] plaintext = AesCbc.decrypt(MegolmOutboundSession.copy(keys, 0, 32), MegolmOutboundSession.copy(keys, 64, 16), ciphertext);
		verified = true;
		return new Decrypted(plaintext, index.intValue());
	}

	private byte[] keysFor(int index) {
		if (index < earliest.index) {
			throw new MegolmException("the message index " + index + " is before this session");
		}
		MegolmRatchet r;
		if (index >= latest.index) {
			latest.advanceTo(index);
			r = latest;
		} else {
			r = earliest.copy();
			r.advanceTo(index);
		}
		byte[] keys = r.messageKeys();
		r.advance();
		return keys;
	}

	private static final int PICKLE_VERSION = 1;

	public byte[] pickle() {
		byte[] first = new byte[MegolmRatchet.LENGTH];
		earliest.toBytes(first, 0);
		byte[] last = new byte[MegolmRatchet.LENGTH];
		latest.toBytes(last, 0);
		return new Pickle.Writer(PICKLE_VERSION).int32(earliest.index).bytes(first).int32(latest.index).bytes(last)
				.bytes(ed25519Public).bool(verified).toBytes();
	}

	public static MegolmInboundSession fromPickle(byte[] pickle) {
		Pickle.Reader r = new Pickle.Reader(pickle, PICKLE_VERSION);
		int firstIndex = r.int32();
		byte[] first = r.bytes();
		int lastIndex = r.int32();
		byte[] last = r.bytes();
		byte[] publicKey = r.bytes();
		if (first == null || last == null || publicKey == null || first.length != MegolmRatchet.LENGTH || last.length != MegolmRatchet.LENGTH) {
			throw new IllegalArgumentException("bad inbound session pickle");
		}
		MegolmInboundSession session = new MegolmInboundSession(MegolmRatchet.fromBytes(first, 0, firstIndex), publicKey, r.bool());
		session.latest.index = lastIndex;
		for (int i = 0; i < MegolmRatchet.PARTS; i++) {
			System.arraycopy(last, i * MegolmRatchet.PART_LENGTH, session.latest.parts[i], 0, MegolmRatchet.PART_LENGTH);
		}
		return session;
	}
}
