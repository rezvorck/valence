package ru.rezvorck.valence.translate;

import android.content.Context;

import java.util.List;
import java.util.Locale;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.app.ValenceApp;

public final class Translate {
	public static final String NOT_READY = "notready";

	private static boolean unsupportedWarned;

	private Translate() {}

	public static boolean available(Context context) {
		try {
			return com.google.android.gms.common.GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == com.google.android.gms.common.ConnectionResult.SUCCESS;
		} catch (RuntimeException e) {
			return false;
		}
	}

	public static boolean enabled(Context context) {
		return available(context) && ValenceApp.container(context).settings().translatorEnabled();
	}

	public static Engine engine(Context context) {
		if (!enabled(context)) {
			return null;
		}
		Engine engine = Module.engine(context);
		if (engine == null && Module.installed(context)) {
			ru.rezvorck.valence.util.Logger.w("Translate", "the module is installed but not loading");
		}
		return engine;
	}

	public static boolean ready(Context context) {
		return engine(context) != null;
	}

	public static boolean installed(Context context) {
		return Module.installed(context);
	}

	public static boolean downloaded(Context context) {
		return Module.downloaded(context);
	}

	public static boolean outdated(Context context) {
		return Module.outdated(context);
	}

	public static String installedVersion(Context context) {
		return Module.installedVersion(context);
	}

	public static String version() {
		return ModuleInfo.VERSION;
	}

	public static long updateBytes(Context context) {
		return Module.expectedBytes(context);
	}

	public static long installedBytes(Context context) {
		return Module.bytes(context);
	}

	public static long downloadedBytes(Context context) {
		return Module.archiveBytes(context);
	}

	public static void enable(Context context, Module.Progress progress, Runnable done, java.util.function.Consumer<String> failed) {
		Settings settings = ValenceApp.container(context).settings();
		if (Module.installed(context)) {
			settings.setTranslatorEnabled(true);
			done.run();
			return;
		}
		Module.install(context, progress, () -> {
			settings.setTranslatorEnabled(true);
			done.run();
		}, failed);
	}

	public static void disable(Context context) {
		Engine engine = engine(context);
		ValenceApp.container(context).settings().setTranslatorEnabled(false);
		Module.uninstall(context);
		Module.forgetDownloads(context);
		if (engine != null) {
			engine.deleteAll(context, null, e -> ru.rezvorck.valence.util.Logger.w("Translate", "the models stayed", e));
		}
	}

	public static String targetTag(Context context) {
		String stored = ValenceApp.container(context).settings().translatorTarget();
		if (!"system".equals(stored)) {
			return stored;
		}
		return Locale.getDefault().getLanguage();
	}

	public static boolean systemUnsupported(Context context) {
		return "system".equals(ValenceApp.container(context).settings().translatorTarget()) && engine(context) != null && !supports(context, targetTag(context));
	}

	public static String languageName(String tag) {
		Locale locale = Locale.forLanguageTag(tag);
		String name = locale.getDisplayLanguage(locale);
		return name == null || name.isEmpty() ? tag : name;
	}

	public static boolean supports(Context context, String tag) {
		Engine engine = engine(context);
		return engine != null && engine.supports(tag);
	}

	public static List<String> languages(Context context) {
		Engine engine = engine(context);
		return engine == null ? List.of() : engine.languages();
	}

	public static void models(Context context, Engine.Models then) {
		Engine engine = engine(context);
		if (engine == null) {
			then.got(List.of(), 0);
		} else {
			engine.models(context, then);
		}
	}

	public static void download(Context context, String tag, Runnable done, Engine.Failure failed) {
		Engine engine = engine(context);
		if (engine != null) {
			android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
			Runnable check = stallCheck(context);
			main.postDelayed(check, DOWNLOAD_STALL_MS);
			engine.download(context, tag, ValenceApp.container(context).settings().translatorWifi(), () -> {
				main.removeCallbacks(check);
				done.run();
			}, error -> {
				main.removeCallbacks(check);
				failed.failed(error);
			});
		}
	}

	public static void delete(Context context, String tag, Runnable done, Engine.Failure failed) {
		Engine engine = engine(context);
		if (engine != null) {
			engine.delete(tag, done, failed);
		}
	}

	public static void translate(Context context, String text, Engine.Callback callback) {
		Engine engine = engine(context);
		if (engine == null) {
			callback.failed(NOT_READY);
			return;
		}
		String target = targetTag(context);
		boolean fallback = !engine.supports(target);
		if (fallback) {
			target = "en";
		}
		ru.rezvorck.valence.util.Logger.i("Translate", "a translation is asked: " + text.length() + " chars" + (fallback ? " into English: " + targetTag(context) + " is not supported" : ""));
		final boolean warned = fallback && !unsupportedWarned;
		unsupportedWarned |= fallback;
		engine.translate(context, text, target, ValenceApp.container(context).settings().translatorWifi(), warned ? new Engine.Callback() {
			@Override
			public void downloading() {
				callback.downloading();
			}

			@Override
			public void done(String translated, String languageName) {
				android.widget.Toast.makeText(context, R.string.translate_system_unsupported, android.widget.Toast.LENGTH_LONG).show();
				callback.done(translated, languageName);
			}

			@Override
			public void failed(String reason) {
				callback.failed(reason);
			}
		} : watched(context, callback));
	}

	private static final long DOWNLOAD_STALL_MS = 45000;

	private static Engine.Callback watched(Context context, Engine.Callback callback) {
		android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
		Runnable[] check = new Runnable[1];
		return new Engine.Callback() {
			@Override
			public void downloading() {
				callback.downloading();
				check[0] = stallCheck(context);
				main.postDelayed(check[0], DOWNLOAD_STALL_MS);
			}

			@Override
			public void done(String text, String languageName) {
				if (check[0] != null) {
					main.removeCallbacks(check[0]);
				}
				callback.done(text, languageName);
			}

			@Override
			public void failed(String reason) {
				if (check[0] != null) {
					main.removeCallbacks(check[0]);
				}
				callback.failed(reason);
			}
		};
	}

	private static Runnable stallCheck(Context context) {
		return () -> {
			ru.rezvorck.valence.util.Logger.w("Translate", "the model download is not over: " + downloadState(context));
			android.widget.Toast.makeText(context, context.getString(R.string.translate_download_stalled), android.widget.Toast.LENGTH_LONG).show();
		};
	}

	private static String downloadState(Context context) {
		android.content.SharedPreferences prefs = context.getApplicationContext().getSharedPreferences("com.google.mlkit.internal", Context.MODE_PRIVATE);
		java.util.List<Long> ids = new java.util.ArrayList<>();
		for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
			if (entry.getKey().startsWith("downloading_model_id_") && entry.getValue() instanceof Long) {
				ids.add((Long) entry.getValue());
			}
		}
		if (ids.isEmpty()) {
			return "no system download is registered";
		}
		long[] array = new long[ids.size()];
		for (int i = 0; i < array.length; i++) {
			array[i] = ids.get(i);
		}
		android.app.DownloadManager manager = (android.app.DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
		if (manager == null) {
			return "no download manager";
		}
		android.database.Cursor cursor = manager.query(new android.app.DownloadManager.Query().setFilterById(array));
		StringBuilder out = new StringBuilder();
		if (cursor != null) {
			try {
				while (cursor.moveToNext()) {
					int status = cursor.getInt(cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_STATUS));
					int reason = cursor.getInt(cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_REASON));
					long done = cursor.getLong(cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
					long total = cursor.getLong(cursor.getColumnIndexOrThrow(android.app.DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
					if (out.length() > 0) {
						out.append("; ");
					}
					out.append(downloadStatus(status)).append(" (").append(status).append("), reason ").append(downloadReason(reason)).append(" (").append(reason).append("), ")
							.append(done / 1024).append(" of ").append(total <= 0 ? "?" : String.valueOf(total / 1024)).append(" KB");
				}
			} catch (RuntimeException e) {
				out.append("unreadable: ").append(e.getClass().getSimpleName());
			} finally {
				cursor.close();
			}
		}
		return out.length() == 0 ? array.length + " download(s), none known to the system" : out.toString();
	}

	private static String downloadStatus(int status) {
		return switch (status) {
			case android.app.DownloadManager.STATUS_PENDING -> "pending";
			case android.app.DownloadManager.STATUS_RUNNING -> "running";
			case android.app.DownloadManager.STATUS_PAUSED -> "paused";
			case android.app.DownloadManager.STATUS_SUCCESSFUL -> "successful";
			case android.app.DownloadManager.STATUS_FAILED -> "failed";
			default -> "unknown";
		};
	}

	private static String downloadReason(int reason) {
		return switch (reason) {
			case android.app.DownloadManager.PAUSED_WAITING_TO_RETRY -> "waiting to retry";
			case android.app.DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "waiting for a network";
			case android.app.DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "queued for Wi-Fi";
			case android.app.DownloadManager.PAUSED_UNKNOWN -> "unknown";
			case android.app.DownloadManager.ERROR_CANNOT_RESUME -> "cannot resume";
			case android.app.DownloadManager.ERROR_DEVICE_NOT_FOUND -> "device not found";
			case android.app.DownloadManager.ERROR_FILE_ALREADY_EXISTS -> "file exists";
			case android.app.DownloadManager.ERROR_FILE_ERROR -> "file error";
			case android.app.DownloadManager.ERROR_HTTP_DATA_ERROR -> "http data error";
			case android.app.DownloadManager.ERROR_INSUFFICIENT_SPACE -> "no space";
			case android.app.DownloadManager.ERROR_TOO_MANY_REDIRECTS -> "too many redirects";
			case android.app.DownloadManager.ERROR_UNHANDLED_HTTP_CODE -> "unhandled http code";
			default -> reason >= 1000 ? "error " + reason : "none";
		};
	}
}
