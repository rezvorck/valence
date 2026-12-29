package ru.rezvorck.valence.util;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

public final class SharedFolder {
	private static final String LEGACY = "Download/Valence";
	private static File cached;

	private SharedFolder() {}

	public static synchronized File get(Context context) {
		if (cached != null && cached.isDirectory()) {
			return cached;
		}
		Context app = context.getApplicationContext();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			CharSequence label = app.getApplicationInfo().loadLabel(app.getPackageManager());
			File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), label == null ? "Valence" : label.toString());
			if (dir.isDirectory() || dir.mkdirs()) {
				File probe = new File(dir, ".nomedia");
				if (probe.exists() || write(probe)) {
					cached = dir;
					return dir;
				}
			}
		}
		File local = new File(app.getExternalFilesDir(null) != null ? app.getExternalFilesDir(null) : app.getCacheDir(), "shared");
		if (!local.isDirectory()) {
			local.mkdirs();
		}
		cached = local;
		return local;
	}

	public static void removeLegacyJournal(Context context) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
			return;
		}
		ContentResolver resolver = context.getContentResolver();
		String[] columns = {MediaStore.MediaColumns._ID};
		try (Cursor cursor = resolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI, columns, MediaStore.MediaColumns.RELATIVE_PATH + " = ?", new String[] {LEGACY + "/"}, null)) {
			while (cursor != null && cursor.moveToNext()) {
				resolver.delete(android.content.ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(0)), null, null);
			}
		} catch (RuntimeException e) {
			ru.rezvorck.valence.util.Logger.w("SharedFolder", "the old journal folder could not be cleaned", e);
		}
	}

	private static boolean write(File file) {
		try (FileOutputStream out = new FileOutputStream(file)) {
			out.write(0);
			return true;
		} catch (IOException e) {
			return false;
		}
	}
}
