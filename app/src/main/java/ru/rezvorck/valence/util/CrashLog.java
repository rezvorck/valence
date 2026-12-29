package ru.rezvorck.valence.util;

import android.app.Application;
import android.content.Context;
import android.os.Build;

public final class CrashLog {
	private static final String TAG = "Crash";
	private static final String SEEN = "crash_seen";

	private CrashLog() {}

	public static void install(Application app) {
		Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
		Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
			if (Logger.enabled()) {
				Logger.e(TAG, "uncaught exception on thread " + thread.getName() + " (Valence " + version(app) + ", " + Build.MANUFACTURER + " " + Build.MODEL + ", android " + Build.VERSION.RELEASE + ", API " + Build.VERSION.SDK_INT + ")", error);
				Logger.awaitDrained(3000);
			} else {
				Journal.crash(app, thread.getName(), error);
			}
			if (previous != null) {
				previous.uncaughtException(thread, error);
			}
		});
	}

	public static String version(Context context) {
		try {
			android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
			return info.versionName != null ? info.versionName : "dev";
		} catch (RuntimeException | android.content.pm.PackageManager.NameNotFoundException e) {
			return "dev";
		}
	}

	public static String lastCrash(Application app) {
		String block = Journal.lastCrash(app);
		if (block == null) {
			return null;
		}
		String head = block.split("\n", 2)[0];
		if (head.equals(app.getSharedPreferences("journal", Context.MODE_PRIVATE).getString(SEEN, null))) {
			return null;
		}
		return block;
	}

	public static void clear(Application app) {
		String block = Journal.lastCrash(app);
		if (block != null) {
			app.getSharedPreferences("journal", Context.MODE_PRIVATE).edit().putString(SEEN, block.split("\n", 2)[0]).apply();
		}
	}
}
