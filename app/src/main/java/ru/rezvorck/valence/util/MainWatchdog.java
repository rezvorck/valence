package ru.rezvorck.valence.util;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

public final class MainWatchdog implements Runnable {
	private static final String TAG = "Main";
	private static final long SLOW_MS = 2000;
	private static final long BACKGROUND_MS = 10000;
	private static final long TICK_MS = 1000;
	private static final int OWN_FRAMES = 10;
	private static volatile boolean started;

	private static volatile boolean screenOn = true;

	private final Handler main = new Handler(Looper.getMainLooper());

	private volatile long servedAt;
	private boolean reported;

	private MainWatchdog() {}

	public static void start(Context context) {
		if (!started) {
			started = true;
			Context app = context.getApplicationContext();
			PowerManager power = app.getSystemService(PowerManager.class);
			screenOn = power == null || power.isInteractive();
			IntentFilter screen = new IntentFilter();
			screen.addAction(Intent.ACTION_SCREEN_OFF);
			screen.addAction(Intent.ACTION_SCREEN_ON);

			new Handler(Looper.getMainLooper()).post(() -> app.registerReceiver(new BroadcastReceiver() {
				@Override
				public void onReceive(Context context, Intent intent) {
					screenOn = !Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
				}
			}, screen));
			Thread thread = new Thread(new MainWatchdog(), "main-watchdog");
			thread.setDaemon(true);
			thread.start();
		}
	}

	@Override
	public void run() {
		while (true) {
			if (!Logger.enabled()) {
				SystemClock.sleep(5000);
				continue;
			}
			if (!screenOn) {
				SystemClock.sleep(TICK_MS);
				continue;
			}
			long posted = SystemClock.uptimeMillis();
			servedAt = 0;
			main.post(() -> servedAt = SystemClock.uptimeMillis());
			SystemClock.sleep(TICK_MS);
			long now = SystemClock.uptimeMillis();
			long waiting = servedAt == 0 ? now - posted : 0;
			if (waiting < SLOW_MS) {
				reported = false;
				continue;
			}

			if (!ru.rezvorck.valence.ui.BaseActivity.inForeground()) {
				while (servedAt == 0) {
					SystemClock.sleep(TICK_MS);
					if (servedAt != 0) {
						break;
					}
					long waited = SystemClock.uptimeMillis() - posted;
					if (!reported && waited >= BACKGROUND_MS) {
						reported = true;
						Logger.w(TAG, "the main thread has not answered for " + waited + " ms in the background; it is in:" + frames());
					}
				}
				if (reported) {
					Logger.i(TAG, "the main thread answered after " + (servedAt - posted) + " ms");
				}
				reported = false;
				continue;
			}
			while (servedAt == 0) {
				if (!reported) {
					reported = true;
					Logger.w(TAG, "the main thread has not answered for " + waiting + " ms; it is in:" + frames());
				}
				SystemClock.sleep(TICK_MS);
			}
			Logger.i(TAG, "the main thread answered after " + (servedAt - posted) + " ms");
		}
	}

	private static String frames() {
		StackTraceElement[] stack = Looper.getMainLooper().getThread().getStackTrace();
		StringBuilder out = new StringBuilder(160);
		int own = 0;
		boolean seenOwn = false;
		for (StackTraceElement frame : stack) {
			boolean isOwn = frame.getClassName().startsWith("ru.rezvorck.");
			if (isOwn) {
				seenOwn = true;
			} else if (seenOwn) {
				continue;
			}
			if (frame.getClassName().equals("java.lang.Thread")) {
				continue;
			}
			out.append("\n\tat ").append(frame.getClassName()).append('.').append(frame.getMethodName())
					.append('(').append(frame.getFileName()).append(':').append(frame.getLineNumber()).append(')');
			if (isOwn && ++own >= OWN_FRAMES) {
				break;
			}
		}
		return out.toString();
	}
}
