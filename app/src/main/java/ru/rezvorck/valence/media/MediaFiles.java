package ru.rezvorck.valence.media;

import android.content.Context;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;

import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.crypto.EncryptedFile;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.util.Logger;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;

public final class MediaFiles {
	public interface Listener {
		default void onProgress(float done) {}

		void onFile(@Nullable File file);
	}

	private static final String TAG = "Media";
	private final File directory;
	private final AppExecutors executors;
	private final ApiClient api;

	public MediaFiles(Context context, AppExecutors executors, ApiClient api) {
		this.executors = executors;
		this.api = api;
		directory = new File(context.getCacheDir(), "audio");

		File old = new File(context.getCacheDir(), "media");
		if (old.isDirectory() && !directory.exists() && !old.renameTo(directory)) {
			Logger.w(TAG, "the old media cache could not be renamed");
		}
		if (!directory.isDirectory() && !directory.mkdirs()) {
			Logger.w(TAG, "the audio cache directory is unavailable: " + directory);
		}
	}

	public void load(String mxc, String encrypted, String extension, Listener listener) {
		if (api == null || mxc == null) {
			executors.postToMain(() -> listener.onFile(null));
			return;
		}
		File target = target(mxc, extension);
		if (target.isFile() && target.length() > 0) {
			executors.postToMain(() -> listener.onFile(target));
			return;
		}
		long started = System.currentTimeMillis();
		executors.io.execute(() -> {
			File temp = new File(directory, target.getName() + "." + System.nanoTime() + ".part");
			File ready = null;
			try {
				String url = mxc;
				EncryptedFile file = null;
				if (encrypted != null) {
					file = EncryptedFile.parse(Json.parse(encrypted).asObject());
					url = file.url;
				}
				HttpClientProgress progress = new HttpClientProgress(executors, listener);
				boolean downloaded = false;
				for (boolean authenticated : new boolean[] {true, false}) {
					String path = MediaApi.downloadPath(url, authenticated);
					if (path != null && api.download(path, temp, progress)) {
						downloaded = true;
						break;
					}
				}
				if (downloaded) {
					if (file == null) {
						if (!temp.renameTo(target)) {
							throw new IOException("the file could not be moved into the cache");
						}
					} else {
						try (FileOutputStream out = new FileOutputStream(target)) {
							out.write(file.decrypt(Files.readAllBytes(temp.toPath())));
						}
					}
					ready = target;
					Logger.i(TAG, "an attachment: " + target.length() / 1024 + " KB in " + (System.currentTimeMillis() - started) + " ms");
				} else {
					Logger.w(TAG, "the attachment could not be downloaded: " + mxc);
				}
			} catch (IOException | EncryptedFile.FileException | RuntimeException e) {
				Logger.w(TAG, "the attachment could not be loaded", e);
				target.delete();
			} finally {
				temp.delete();
			}
			File result = ready;
			executors.postToMain(() -> listener.onFile(result));
		});
	}

	private File target(String mxc, String extension) {
		return new File(directory, ConstantTime.sha256Hex(mxc) + (extension == null ? "" : extension));
	}

	private static final class HttpClientProgress implements ru.rezvorck.valence.net.HttpClient.Progress {
		private final AppExecutors executors;
		private final Listener listener;

		HttpClientProgress(AppExecutors executors, Listener listener) {
			this.executors = executors;
			this.listener = listener;
		}

		@Override
		public void onProgress(long done, long total) {
			float share = total > 0 ? Math.min(1f, (float) done / total) : -1f;
			executors.postToMain(() -> listener.onProgress(share));
		}
	}
}
