package ru.rezvorck.valence.media;

import java.util.Arrays;

public final class Waveform {
	private Waveform() {}

	public static final int BARS = 40;

	public static final int WINDOW_MS = 20;

	public static final float FLOOR = 0.12f;

	public static final class Meter {
		private final int channels;
		private final int windowFrames;
		private final short[] carry;
		private int carried;
		private float[] windows = new float[64];
		private int size;

		public Meter(int sampleRate, int channels) {
			this.channels = Math.max(1, channels);
			windowFrames = Math.max(1, Math.max(1, sampleRate) * WINDOW_MS / 1000);
			carry = new short[windowFrames * this.channels];
		}

		public void feed(short[] samples, int length) {
			int at = 0;
			if (carried > 0) {
				int take = Math.min(length, carry.length - carried);
				System.arraycopy(samples, 0, carry, carried, take);
				at = take;
				carried += take;
				if (carried < carry.length) {
					return;
				}
				measure(carry, 0);
				carried = 0;
			}
			while (length - at >= carry.length) {
				measure(samples, at);
				at += carry.length;
			}
			if (length - at > 0) {
				System.arraycopy(samples, at, carry, 0, length - at);
				carried = length - at;
			}
		}

		private void measure(short[] samples, int at) {
			double sum = 0;
			for (int frame = 0; frame < windowFrames; frame++) {
				int across = 0;
				for (int channel = 0; channel < channels; channel++) {
					across += samples[at + frame * channels + channel];
				}
				double value = across / (double) channels;
				sum += value * value;
			}
			add((float) Math.sqrt(sum / windowFrames));
		}

		private void add(float loudness) {
			if (size == windows.length) {
				windows = Arrays.copyOf(windows, size * 2);
			}
			windows[size++] = loudness;
		}

		public float[] windows() {
			return Arrays.copyOf(windows, size);
		}
	}

	public static float[] bars(float[] windows, int bars) {
		if (windows == null || windows.length == 0 || bars <= 0) {
			return null;
		}
		float[] out = new float[bars];
		float peak = 0;
		for (int i = 0; i < bars; i++) {
			int from = (int) ((long) i * windows.length / bars);
			int to = Math.max(from + 1, (int) ((long) (i + 1) * windows.length / bars));
			float loudest = 0;
			for (int w = from; w < to && w < windows.length; w++) {
				loudest = Math.max(loudest, windows[w]);
			}
			out[i] = loudest;
			peak = Math.max(peak, loudest);
		}
		for (int i = 0; i < bars; i++) {
			float share = peak <= 0 ? 0 : out[i] / peak;
			out[i] = Math.max(FLOOR, (float) Math.sqrt(Math.min(1f, share)));
		}
		return out;
	}

	public static String clock(long ms) {
		long total = Math.max(0, ms) / 1000;
		long hours = total / 3600;
		long minutes = (total % 3600) / 60;
		long seconds = total % 60;
		return hours > 0 ? hours + ":" + two(minutes) + ":" + two(seconds) : minutes + ":" + two(seconds);
	}

	private static String two(long value) {
		return value < 10 ? "0" + value : String.valueOf(value);
	}
}
