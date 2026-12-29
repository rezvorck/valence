package ru.rezvorck.valence.crypto.primitives;

import java.io.ByteArrayOutputStream;

public final class Varint {
	private Varint() {}

	public static void write(ByteArrayOutputStream out, long value) {
		while (value >= 0x80) {
			out.write((int) (value | 0x80));
			value >>>= 7;
		}
		out.write((int) value);
	}

	public static void writeBytes(ByteArrayOutputStream out, byte[] bytes) {
		write(out, bytes.length);
		out.write(bytes, 0, bytes.length);
	}

	public static long read(byte[] in, int[] pos) {
		long value = 0;
		int shift = 0;
		while (true) {
			if (pos[0] >= in.length || shift > 63) {
				throw new IllegalArgumentException("truncated integer");
			}
			int b = in[pos[0]++] & 0xFF;
			value |= (long) (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return value;
			}
			shift += 7;
		}
	}

	public static byte[] readBytes(byte[] in, int[] pos) {
		long length = read(in, pos);
		if (length > in.length - pos[0]) {
			throw new IllegalArgumentException("truncated string");
		}
		byte[] out = new byte[(int) length];
		System.arraycopy(in, pos[0], out, 0, (int) length);
		pos[0] += (int) length;
		return out;
	}

	public static int length(long value) {
		int n = 1;
		while (value >= 0x80) {
			value >>>= 7;
			n++;
		}
		return n;
	}
}
