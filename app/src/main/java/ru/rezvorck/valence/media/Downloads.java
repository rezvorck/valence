package ru.rezvorck.valence.media;

import android.content.Context;

import java.io.File;
import ru.rezvorck.valence.util.SharedFolder;

public final class Downloads {
	public enum Kind { IMAGES, VIDEO, AUDIO, FILES }

	private static final String[] SHARED_FOLDERS = {"images", "videos", "audios", "files"};

	private static final String[] OLD_SHARED_FOLDERS = {"video", "audio"};

	private static final String[] CACHE_FOLDERS = {"images", "audio", "stickers", "outgoing"};
	private static final String OUTGOING = "outgoing";

	private Downloads() {}

	public static File folder(Context context, Kind kind) {
		return mkdir(new File(SharedFolder.get(context), SHARED_FOLDERS[kind.ordinal()]));
	}

	private static File mkdir(File folder) {
		if (!folder.isDirectory() && !folder.mkdirs()) {
			ru.rezvorck.valence.util.Logger.w("Media", "a folder could not be made: " + folder.getName());
		}
		File nomedia = new File(folder, ".nomedia");
		if (folder.isDirectory() && !nomedia.exists()) {
			try {
				java.nio.file.Files.createFile(nomedia.toPath());
			} catch (java.io.IOException | RuntimeException e) {
			}
		}
		return folder;
	}

	public static File outgoing(Context context) {
		File folder = new File(context.getCacheDir(), OUTGOING);
		if (!folder.isDirectory() && !folder.mkdirs()) {
			ru.rezvorck.valence.util.Logger.w("Media", "a folder could not be made: " + OUTGOING);
		}
		return folder;
	}

	private static final java.util.regex.Pattern LOG_ZIP = java.util.regex.Pattern.compile("valence-logs-.*\\.zip");

	public static long size(Context context, Kind kind) {
		return bytes(folder(context, kind), false);
	}

	public static long size(Context context) {
		long total = 0;
		for (Kind kind : Kind.values()) {
			total += size(context, kind);
		}
		File[] old = SharedFolder.get(context).listFiles((dir, name) -> OLD_EXPORT.matcher(name).matches());
		if (old != null) {
			for (File file : old) {
				total += file.length();
			}
		}
		return total;
	}

	public static long cacheSize(Context context) {
		long total = 0;
		for (String name : CACHE_FOLDERS) {
			total += bytes(new File(context.getCacheDir(), name));
		}
		return total;
	}

	public static void clearCache(Context context) {
		for (String name : CACHE_FOLDERS) {
			empty(new File(context.getCacheDir(), name));
		}
	}

	public static int percent(Context context, Kind kind) {
		long all = 0;
		for (Kind one : Kind.values()) {
			all += size(context, one);
		}
		return all == 0 ? 0 : Math.round(100f * size(context, kind) / all);
	}

	public static void clear(Context context, Kind kind) {
		empty(folder(context, kind), false);
	}

	public static void clearAll(Context context) {
		for (Kind kind : Kind.values()) {
			clear(context, kind);
		}
		File[] old = SharedFolder.get(context).listFiles((dir, name) -> OLD_EXPORT.matcher(name).matches());
		if (old != null) {
			for (File file : old) {
				file.delete();
			}
		}
		for (String name : OLD_SHARED_FOLDERS) {
			empty(new File(SharedFolder.get(context), name));
		}
	}

	private static final java.util.regex.Pattern OLD_EXPORT = java.util.regex.Pattern.compile("^\\d{13}-.+");

	public static long bytes(File directory) {
		return bytes(directory, true);
	}

	private static long bytes(File directory, boolean withZips) {
		long total = 0;
		File[] files = directory.listFiles();
		if (files != null) {
			for (File file : files) {
				if (!withZips && LOG_ZIP.matcher(file.getName()).matches()) {
					continue;
				}
				total += file.isDirectory() ? bytes(file, withZips) : file.length();
			}
		}
		return total;
	}

	private static void empty(File directory, boolean withZips) {
		File[] files = directory.listFiles();
		if (files != null) {
			for (File file : files) {
				if (!withZips && LOG_ZIP.matcher(file.getName()).matches()) {
					continue;
				}
				if (file.isDirectory()) {
					empty(file, withZips);
				}
				file.delete();
			}
		}
	}

	private static void empty(File directory) {
		empty(directory, true);
	}

	public static Kind kindOf(String mimeType, String name) {
		String type = mimeType == null ? "" : mimeType.toLowerCase(java.util.Locale.ROOT);
		if (type.startsWith("video/")) {
			return Kind.VIDEO;
		}
		if (type.startsWith("audio/")) {
			return Kind.AUDIO;
		}
		if (type.startsWith("image/")) {
			return Kind.IMAGES;
		}
		String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
		if (lower.matches(".*\\.(mp4|webm|mkv|mov|m4v|3gp|avi|ogv)$")) {
			return Kind.VIDEO;
		}
		if (lower.matches(".*\\.(mp3|ogg|oga|m4a|aac|wav|flac|opus)$")) {
			return Kind.AUDIO;
		}
		return Kind.FILES;
	}
}
