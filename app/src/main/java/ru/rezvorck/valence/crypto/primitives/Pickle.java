package ru.rezvorck.valence.crypto.primitives;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class Pickle {
	public static final class Writer {
		private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		private final DataOutputStream out = new DataOutputStream(bytes);

		public Writer(int version) {
			int32(version);
		}

		public Writer int32(int value) {
			try {
				out.writeInt(value);
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
			return this;
		}

		public Writer int64(long value) {
			try {
				out.writeLong(value);
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
			return this;
		}

		public Writer bool(boolean value) {
			int32(value ? 1 : 0);
			return this;
		}

		public Writer bytes(byte[] value) {
			if (value == null) {
				int32(-1);
			} else {
				int32(value.length);
				try {
					out.write(value, 0, value.length);
				} catch (IOException e) {
					throw new IllegalStateException(e);
				}
			}
			return this;
		}

		public byte[] toBytes() {
			return bytes.toByteArray();
		}
	}

	public static final class Reader {
		private final DataInputStream in;

		public Reader(byte[] pickle, int expectedVersion) {
			in = new DataInputStream(new ByteArrayInputStream(pickle));
			if (int32() != expectedVersion) {
				throw new IllegalArgumentException("unsupported pickle version");
			}
		}

		public int int32() {
			try {
				return in.readInt();
			} catch (IOException e) {
				throw new IllegalArgumentException("truncated pickle", e);
			}
		}

		public long int64() {
			try {
				return in.readLong();
			} catch (IOException e) {
				throw new IllegalArgumentException("truncated pickle", e);
			}
		}

		public boolean bool() {
			return int32() != 0;
		}

		public byte[] bytes() {
			int length = int32();
			if (length < 0) {
				return null;
			}
			if (length > available()) {
				throw new IllegalArgumentException("truncated pickle");
			}
			byte[] out = new byte[length];
			try {
				in.readFully(out);
			} catch (IOException e) {
				throw new IllegalArgumentException("truncated pickle", e);
			}
			return out;
		}

		public List<byte[]> list() {
			int count = int32();
			List<byte[]> out = new ArrayList<>(Math.max(0, Math.min(count, 1024)));
			for (int i = 0; i < count; i++) {
				out.add(bytes());
			}
			return out;
		}

		private int available() {
			try {
				return in.available();
			} catch (IOException e) {
				throw new IllegalArgumentException("truncated pickle", e);
			}
		}
	}

	private Pickle() {}

	public static Writer list(Writer writer, List<byte[]> items) {
		writer.int32(items.size());
		for (byte[] item : items) {
			writer.bytes(item);
		}
		return writer;
	}
}
