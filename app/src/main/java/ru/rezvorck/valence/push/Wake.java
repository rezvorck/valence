package ru.rezvorck.valence.push;

import android.content.Context;
import android.os.PowerManager;

import ru.rezvorck.valence.util.Logger;

public final class Wake {
	private static final String TAG = "Push";
	private static final long LIMIT_MS = 60_000;

	private Wake() {}

	public static Runnable hold(Context context) {
		PowerManager manager = context.getSystemService(PowerManager.class);
		if (manager == null) {
			return () -> {};
		}
		PowerManager.WakeLock lock = manager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Valence:push");
		lock.setReferenceCounted(false);
		try {
			lock.acquire(LIMIT_MS);
		} catch (RuntimeException e) {
			Logger.w(TAG, "the wake lock could not be taken", e);
			return () -> {};
		}
		Logger.i(TAG, "the CPU is held for the catch-up (up to " + LIMIT_MS / 1000 + " s)");
		return () -> {
			if (lock.isHeld()) {
				lock.release();
				Logger.i(TAG, "the CPU is released: the catch-up is over");
			}
		};
	}
}
