package ru.rezvorck.valence.translate;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import dalvik.system.DexClassLoader;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.util.Logger;

public final class Module {
	private static final String TAG = "Translate";
	private static final String FOLDER = "translator";
	private static final String ARCHIVE = "module.zip";
	private static final String DEX = "classes.dex";
	private static final String LIBRARY = "libtranslate_jni.so";
	private static final long MAX_BYTES = 64L * 1024 * 1024;
	private static final String IMPLEMENTATION = "ru.rezvorck.valence.translate.mlkit.MlKitEngine";

	private static volatile Engine engine;

	private Module() {}

	public static String abi() {
		for (String candidate : Build.SUPPORTED_ABIS) {
			if (ModuleInfo.bytes(candidate) > 0) {
				return candidate;
			}
		}
		return null;
	}

	private static final String PREFS = "translator";
	private static final String VERSION_KEY = "module_version";

	private static File folder(Context context) {
		return new File(context.getFilesDir(), FOLDER);
	}

	private static File archive(Context context) {
		return new File(folder(context), ARCHIVE);
	}

	private static File library(Context context) {
		return new File(folder(context), LIBRARY);
	}

	private static File dex(Context context) {
		return new File(folder(context), DEX);
	}

	public static boolean downloaded(Context context) {
		String abi = abi();
		if (abi == null) {
			return false;
		}
		File zip = archive(context);
		return zip.isFile() && zip.length() == ModuleInfo.bytes(abi);
	}

	public static boolean unpacked(Context context) {
		return library(context).isFile() && dex(context).isFile();
	}

	public static String installedVersion(Context context) {
		String version = prefs(context).getString(VERSION_KEY, null);
		return version == null || version.isEmpty() ? null : version;
	}

	public static long expectedBytes(Context context) {
		String abi = abi();
		return abi == null ? 0 : ModuleInfo.bytes(abi);
	}

	public static boolean intact(Context context) {
		File lib = library(context);
		File dex = dex(context);
		String abi = abi();
		if (!lib.isFile() || !dex.isFile() || abi == null) {
			return false;
		}
		String key = lib.length() + ":" + lib.lastModified() + ":" + dex.length() + ":" + dex.lastModified() + ":" + abi;
		if (!key.equals(intactKey)) {
			intactKey = key;
			try {
				intactResult = ModuleInfo.libSha256(abi).equals(sha256(lib)) && ModuleInfo.dexSha256().equals(sha256(dex));
			} catch (IOException e) {
				intactResult = false;
			}
			if (!intactResult) {
				Logger.w(TAG, "the unpacked module files differ from this build's");
			}
		}
		return intactResult;
	}

	private static String intactKey = "";
	private static boolean intactResult;

	private static int generation;

	public static boolean installed(Context context) {
		return unpacked(context) && intact(context);
	}

	public static boolean outdated(Context context) {
		return unpacked(context) && !intact(context);
	}

	private static SharedPreferences prefs(Context context) {
		return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
	}

	private static void markInstalled(Context context) {
		prefs(context).edit().putString(VERSION_KEY, ModuleInfo.VERSION).apply();
		intactKey = "";
	}

	public static long bytes(Context context) {
		long total = 0;
		File[] files = folder(context).listFiles();
		if (files != null) {
			for (File file : files) {
				total += file.length();
			}
		}
		return total;
	}

	public static long archiveBytes(Context context) {
		File zip = archive(context);
		return zip.isFile() ? zip.length() : 0L;
	}

	public static synchronized Engine engine(Context context) {
		if (engine != null && installed(context)) {
			return engine;
		}
		if (!installed(context)) {
			return null;
		}
		try {
			try {
				dalvik.system.DexFile file = new dalvik.system.DexFile(dex(context).getPath());
				int count = 0;
				boolean seen = false;
				for (java.util.Enumeration<String> entries = file.entries(); entries.hasMoreElements(); ) {
					String entry = entries.nextElement();
					count++;
					seen |= entry.equals(IMPLEMENTATION);
				}
				Logger.i(TAG, "the dex file lists " + count + " class(es), the implementation " + (seen ? "among" : "NOT among") + " them");

				deleteTree(new File(folder(context), "oat"));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the dex file could not be read by DexFile", e);
			}
			File optimized = new File(context.getCodeCacheDir(), FOLDER);
			if (!optimized.isDirectory() && !optimized.mkdirs()) {
				throw new IOException("the optimized folder could not be made");
			}

			ClassLoader loader = new DexClassLoader(dex(context).getAbsolutePath(), optimized.getAbsolutePath(), folder(context).getAbsolutePath(), Module.class.getClassLoader());
			Class<?> implementation = Class.forName(IMPLEMENTATION, true, loader);
			engine = (Engine) implementation.getDeclaredConstructor().newInstance();
			Logger.i(TAG, "the module is loaded; its library (" + library(context).length() + " bytes) is opened by ML Kit through the module's own loader");
			return engine;
		} catch (IOException | RuntimeException | ClassNotFoundException | InstantiationException | IllegalAccessException | NoSuchMethodException | java.lang.reflect.InvocationTargetException | LinkageError e) {
			Logger.w(TAG, "the module could not be loaded: dex " + dex(context).length() + " bytes, writable " + dex(context).canWrite()
					+ "; library " + library(context).length() + " bytes, writable " + library(context).canWrite()
					+ "; optimized dir " + new File(context.getCodeCacheDir(), FOLDER).isDirectory(), e);
			for (Throwable suppressed : e.getSuppressed()) {
				Logger.w(TAG, "suppressed: " + suppressed);
			}
			return null;
		}
	}

	public static void install(Context context, Module.Progress progress, Runnable done, Consumer<String> failed) {
		AppContainer container = ValenceApp.container(context);
		String abi = abi();
		if (abi == null) {
			container.executors().postToMain(() -> failed.accept("abi"));
			return;
		}
		Context app = context.getApplicationContext();
		container.executors().io.execute(() -> {
			int start = generation;
			try {
				File folder = folder(app);
				if (!folder.isDirectory() && !folder.mkdirs()) {
					throw new IOException("the folder could not be made");
				}
				if (installed(app)) {
					Logger.i(TAG, "the module is unpacked already; the engine of this process serves it");
					container.executors().postToMain(done);
					return;
				}
				File zip = archive(app);
				if (!whole(zip, abi)) {
					zip.delete();
					zip = download(app, container, abi, progress);
					Logger.i(TAG, "the module is downloaded: " + zip.length() / 1024 + " KB");
				} else {
					Logger.i(TAG, "the archive is on disk (" + zip.length() / 1024 + " KB), nothing to download");
				}
				if (generation != start) {
					Logger.i(TAG, "the install is cancelled: the module was switched off while it was downloading");
					return;
				}
				boolean again = unpacked(app);
				extract(zip, library(app), "lib/" + abi + "/" + LIBRARY);
				extract(zip, dex(app), DEX);
				markInstalled(app);
				Logger.i(TAG, engine == null ? "the module is installed" : "the module is installed again; the engine of this process serves it");
				container.executors().postToMain(done);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the module could not be installed", e);
				container.executors().postToMain(() -> failed.accept("download"));
			}
		});
	}

	private static boolean whole(File zip, String abi) throws IOException {
		return zip.isFile() && zip.length() == ModuleInfo.bytes(abi) && ModuleInfo.sha256(abi).equals(sha256(zip));
	}

	private static File download(Context context, AppContainer container, String abi, Module.Progress progress) throws IOException {
		File temp = new File(folder(context), "download.zip");
		Logger.i(TAG, "the module is asked: " + ModuleInfo.VERSION + ", " + abi);

		boolean ok = false;
		for (int attempt = 1; attempt <= 3 && !ok; attempt++) {
			int source = attempt == 2 ? 1 : 0;
			ok = container.http().download(ModuleInfo.url(abi, source), Map.of(), temp, MAX_BYTES, (doneBytes, total) -> {
				if (progress != null) {
					int percent = total > 0 ? (int) Math.min(100, doneBytes * 100 / total) : -1;
					container.executors().postToMain(() -> progress.progress(percent));
				}
			}, context.getString(R.string.transfer_module));
			if (!ok && attempt < 3) {
				Logger.w(TAG, "the archive did not come from " + ModuleInfo.SOURCE_NAMES[source] + " (try " + attempt + " of 3), again in 2 s");
				try {
					Thread.sleep(2000);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}
		if (!ok) {
			temp.delete();
			throw new IOException("the archive did not come");
		}
		if (!whole(temp, abi)) {
			long came = temp.length();
			temp.delete();

			throw new IOException("the archive is not the one the build knows: " + came + " bytes came, " + ModuleInfo.bytes(abi) + " expected");
		}
		File zip = archive(context);
		if (zip.exists() && !zip.delete()) {
			temp.delete();
			throw new IOException("the old archive could not be replaced");
		}
		temp.setReadOnly();
		if (!temp.renameTo(zip)) {
			temp.delete();
			throw new IOException("the archive could not be moved");
		}
		return zip;
	}

	public static boolean forgetArchive(Context context) {
		File zip = archive(context.getApplicationContext());
		boolean deleted = !zip.exists() || zip.delete();
		if (!deleted) {
			Logger.w(TAG, "the archive could not be deleted");
		}
		return deleted;
	}

	public static void uninstall(Context context) {
		Context app = context.getApplicationContext();
		generation++;
		delete(library(app));
		delete(dex(app));
		prefs(app).edit().remove(VERSION_KEY).apply();
		intactKey = "";
		deleteTree(new File(folder(app), "oat"));
		Logger.i(TAG, "the module is uninstalled, the archive stays (" + archiveBytes(app) / 1024 + " KB)");
	}

	public static void forgetDownloads(Context context) {
		Context app = context.getApplicationContext();
		android.content.SharedPreferences prefs = app.getSharedPreferences("com.google.mlkit.internal", Context.MODE_PRIVATE);
		java.util.List<Long> ids = new java.util.ArrayList<>();
		java.util.List<String> keys = new java.util.ArrayList<>();
		for (java.util.Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
			if (entry.getKey().startsWith("downloading_")) {
				keys.add(entry.getKey());
				if (entry.getKey().startsWith("downloading_model_id_") && entry.getValue() instanceof Long) {
					ids.add((Long) entry.getValue());
				}
			}
		}
		if (!ids.isEmpty()) {
			long[] array = new long[ids.size()];
			for (int i = 0; i < array.length; i++) {
				array[i] = ids.get(i);
			}
			((android.app.DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE)).remove(array);
		}
		android.content.SharedPreferences.Editor editor = prefs.edit();
		for (String key : keys) {
			editor.remove(key);
		}
		editor.apply();
		app.getSharedPreferences("com.google.mlkit.translate.download_manager", Context.MODE_PRIVATE).edit().clear().apply();
		Logger.i(TAG, "ML Kit's download state is forgotten: " + ids.size() + " system download(s), " + keys.size() + " key(s)");
	}

	private static void deleteTree(File file) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children) {
				deleteTree(child);
			}
		}
		if (file.exists() && !file.delete()) {
			Logger.w(TAG, "the file could not be deleted: " + file.getName());
		}
	}

	private static void delete(File file) {
		if (!file.exists()) {
			return;
		}
		file.setWritable(true);
		if (!file.delete()) {
			Logger.w(TAG, "the file could not be deleted: " + file.getName());
		}
	}

	private static void extract(File zip, File target, String entry) throws IOException {
		try (ZipFile archive = new ZipFile(zip)) {
			ZipEntry found = archive.getEntry(entry);
			if (found == null) {
				throw new IOException("the entry is missing: " + entry);
			}
			File temp = new File(target.getPath() + ".part");
			try (InputStream in = archive.getInputStream(found); java.io.FileOutputStream out = new java.io.FileOutputStream(temp)) {
				byte[] buffer = new byte[64 * 1024];
				int read;
				while ((read = in.read(buffer)) > 0) {
					out.write(buffer, 0, read);
				}
			}
			if (target.exists() && !target.delete()) {
				temp.delete();
				throw new IOException("the old " + target.getName() + " could not be replaced");
			}
			temp.setReadOnly();
			if (!temp.renameTo(target)) {
				temp.delete();
				throw new IOException("the " + target.getName() + " could not be moved");
			}
		}
	}

	public interface Progress {
		void progress(int percent);
	}

	private static String sha256(File file) throws IOException {
		try (InputStream in = new FileInputStream(file)) {
			MessageDigest digest;
			try {
				digest = MessageDigest.getInstance("SHA-256");
			} catch (java.security.NoSuchAlgorithmException e) {
				throw new IOException(e);
			}
			byte[] buffer = new byte[64 * 1024];
			for (int n; (n = in.read(buffer)) > 0; ) {
				digest.update(buffer, 0, n);
			}
			StringBuilder out = new StringBuilder(64);
			for (byte b : digest.digest()) {
				out.append(String.format("%02x", b & 0xff));
			}
			return out.toString();
		}
	}
}
