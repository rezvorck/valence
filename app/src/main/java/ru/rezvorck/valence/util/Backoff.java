package ru.rezvorck.valence.util;

import java.util.Random;

public final class Backoff {
	private final long minDelayMs;
	private final long maxDelayMs;
	private final Random random;
	private int attempt;

	public Backoff(long minDelayMs, long maxDelayMs) {
		this(minDelayMs, maxDelayMs, new Random());
	}

	public Backoff(long minDelayMs, long maxDelayMs, Random random) {
		if (minDelayMs <= 0 || maxDelayMs < minDelayMs) {
			throw new IllegalArgumentException("invalid backoff range " + minDelayMs + ".." + maxDelayMs);
		}
		this.minDelayMs = minDelayMs;
		this.maxDelayMs = maxDelayMs;
		this.random = random;
	}

	public long nextDelayMs() {
		long base = attempt >= 62 ? maxDelayMs : Math.min(maxDelayMs, minDelayMs << attempt);
		attempt = Math.min(attempt + 1, 62);
		long jitter = base / 5;
		if (jitter == 0) {
			return base;
		}
		return base - jitter + (long) (random.nextDouble() * (2 * jitter + 1));
	}

	public void reset() {
		attempt = 0;
	}

	public long nextDelayMs(Long retryAfterMs) {
		if (retryAfterMs != null && retryAfterMs >= 0) {
			attempt = Math.min(attempt + 1, 62);
			return Math.max(retryAfterMs, 0);
		}
		return nextDelayMs();
	}
}
