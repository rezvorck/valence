package ru.rezvorck.valence.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.crypto.EncryptedFile;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.util.Logger;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;

public final class ImageLoader {
	public interface Target {
		void onImage(@Nullable Bitmap bitmap);
	}

	private static final String TAG = "ImageLoader";
	private static final int MAX_DIMENSION = 512;

	private final LruCache<String, Bitmap> memory;
	private final File directory;
	private final AppExecutors executors;
	private final ApiClient api;

	public ImageLoader(Context context, AppExecutors executors, ApiClient api) {
		this.executors = executors;
		this.api = api;
		directory = new File(context.getCacheDir(), "images");
		if (!directory.isDirectory() && !directory.mkdirs()) {
			Logger.w(TAG, "disk cache directory unavailable: " + directory);
		}
		memory = new LruCache<>((int) (Runtime.getRuntime().maxMemory() / 8)) {
			@Override
			protected int sizeOf(String key, Bitmap value) {
				return value.getByteCount();
			}
		};
	}

	public void loadThumbnail(String mxcUrl, int sizePx, Target target) {
		loadThumbnail(mxcUrl, null, sizePx, target);
	}

	public void loadPicture(String mxcUrl, String encrypted, int width, int height, Target target) {
		String key = mxcUrl + "@" + width + "x" + height + (encrypted == null ? "" : "#enc");
		Bitmap cached = memory.get(key);
		if (cached != null) {
			target.onImage(cached);
			return;
		}
		executors.image.execute(() -> {
			Bitmap bitmap = load(key, mxcUrl, width, height, encrypted, false);
			if (bitmap != null) {
				memory.put(key, bitmap);
			}
			executors.postToMain(() -> target.onImage(bitmap));
		});
	}

	public void loadThumbnail(String mxcUrl, String encrypted, int sizePx, Target target) {
		String key = mxcUrl + "@" + sizePx + (encrypted == null ? "" : "#enc");
		Bitmap cached = memory.get(key);
		if (cached != null) {
			target.onImage(cached);
			return;
		}
		executors.image.execute(() -> {
			Bitmap bitmap = load(key, mxcUrl, sizePx, sizePx, encrypted, true);
			if (bitmap != null) {
				memory.put(key, bitmap);
			}
			executors.postToMain(() -> target.onImage(bitmap));
		});
	}

	public void loadFull(String mxcUrl, int sizePx, Target target) {
		String key = mxcUrl + "@full" + sizePx;
		Bitmap cached = memory.get(key);
		if (cached != null) {
			target.onImage(cached);
			return;
		}
		executors.image.execute(() -> {
			Bitmap bitmap = load(key, mxcUrl, sizePx, sizePx, "", false);
			if (bitmap != null) {
				memory.put(key, bitmap);
			}
			executors.postToMain(() -> target.onImage(bitmap));
		});
	}

	private Bitmap load(String key, String mxcUrl, int width, int height, String encrypted, boolean crop) {
		File file = new File(directory, ConstantTime.sha256Hex(key));

		int limit = encrypted == null ? MAX_DIMENSION : Math.max(MAX_DIMENSION, Math.max(width, height));
		Bitmap bitmap = file.isFile() ? decode(file, limit) : null;
		if (bitmap == null) {
			if (encrypted != null && encrypted.isEmpty()) {
				for (boolean authenticated : new boolean[] {true, false}) {
					String path = MediaApi.downloadPath(mxcUrl, authenticated);
					if (path != null && api.download(path, file)) {
						bitmap = decode(file, limit);
						break;
					}
				}
			} else if (encrypted != null) {
				bitmap = download(encrypted, file) ? decode(file, limit) : null;
			} else {
				for (boolean authenticated : new boolean[] {true, false}) {
					String path = MediaApi.thumbnailPath(mxcUrl, width, height, authenticated, crop);
					if (path != null && api.download(path, file)) {
						bitmap = decode(file);
						if (bitmap != null) {
							break;
						}
					}
				}
			}
		}
		return bitmap;
	}

	public void loadLocal(String path, int maxDimension, Target target) {
		String key = "local:" + path + "@" + maxDimension;
		Bitmap cached = memory.get(key);
		if (cached != null) {
			target.onImage(cached);
			return;
		}
		executors.image.execute(() -> {
			long started = System.currentTimeMillis();
			Bitmap bitmap = decodeLocal(new File(path), maxDimension);
			Logger.i(TAG, "a local copy is decoded: " + (bitmap == null ? "nothing" : bitmap.getWidth() + "x" + bitmap.getHeight()) + " in " + (System.currentTimeMillis() - started) + " ms");
			if (bitmap != null) {
				memory.put(key, bitmap);
			}
			executors.postToMain(() -> target.onImage(bitmap));
		});
	}

	private static Bitmap decodeLocal(File file, int maxDimension) {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(file.getPath(), bounds);
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
			return frame(file, maxDimension);
		}
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = sampleSize(Math.max(bounds.outWidth, bounds.outHeight), maxDimension);
		try (InputStream in = new java.io.FileInputStream(file)) {
			return BitmapFactory.decodeStream(in, null, options);
		} catch (IOException e) {
			return null;
		}
	}

	private static Bitmap frame(File file, int maxDimension) {
		android.media.MediaMetadataRetriever retriever = new android.media.MediaMetadataRetriever();
		try {
			retriever.setDataSource(file.getPath());
			if (android.os.Build.VERSION.SDK_INT >= 27) {
				return retriever.getScaledFrameAtTime(-1, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, maxDimension, maxDimension);
			}
			return retriever.getFrameAtTime();
		} catch (RuntimeException e) {
			return null;
		} finally {
			release(retriever);
		}
	}

	public static void release(android.media.MediaMetadataRetriever retriever) {
		if (android.os.Build.VERSION.SDK_INT >= 29) {
			try {
				retriever.release();
			} catch (IOException | RuntimeException ignored) {
			}
		}
	}

	public boolean isPictureCached(String mxcUrl, String encrypted, int width, int height) {
		return isCached(mxcUrl + "@" + width + "x" + height + (encrypted == null ? "" : "#enc"));
	}

	public boolean isFullCached(String mxcUrl, int sizePx) {
		return isCached(mxcUrl + "@full" + sizePx);
	}

	private boolean isCached(String key) {
		return memory.get(key) != null || new File(directory, ConstantTime.sha256Hex(key)).isFile();
	}

	public boolean decryptTo(String encrypted, File target) {
		return download(encrypted, target);
	}

	private boolean download(String encrypted, File target) {
		File temp = new File(directory, ConstantTime.sha256Hex(target.getName() + System.nanoTime()) + ".enc");
		long started = System.currentTimeMillis();
		try {
			EncryptedFile file = EncryptedFile.parse(Json.parse(encrypted).asObject());
			for (boolean authenticated : new boolean[] {true, false}) {
				String path = MediaApi.downloadPath(file.url, authenticated);
				if (path != null && api.download(path, temp)) {
					try (java.io.FileOutputStream out = new java.io.FileOutputStream(target)) {
						out.write(file.decrypt(java.nio.file.Files.readAllBytes(temp.toPath())));
					}
					Logger.i(TAG, "encrypted attachment: " + temp.length() / 1024 + " KB in " + (System.currentTimeMillis() - started) + " ms");
					return true;
				}
			}
			Logger.w(TAG, "encrypted attachment failed: not downloaded in " + (System.currentTimeMillis() - started) + " ms");
		} catch (EncryptedFile.FileException | IOException | RuntimeException e) {
			Logger.w(TAG, "encrypted attachment failed: " + e.getMessage(), e);
			target.delete();
		} finally {
			temp.delete();
		}
		return false;
	}

	private static Bitmap decode(File file) {
		return decode(file, MAX_DIMENSION);
	}

	private static Bitmap decode(File file, int maxDimension) {
		BitmapFactory.Options bounds = new BitmapFactory.Options();
		bounds.inJustDecodeBounds = true;
		BitmapFactory.decodeFile(file.getPath(), bounds);
		if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
			file.delete();
			return null;
		}
		BitmapFactory.Options options = new BitmapFactory.Options();
		options.inSampleSize = sampleSize(Math.max(bounds.outWidth, bounds.outHeight), maxDimension);
		try (InputStream in = new java.io.FileInputStream(file)) {
			return BitmapFactory.decodeStream(in, null, options);
		} catch (IOException e) {
			return null;
		}
	}

	private static int sampleSize(int dimension, int max) {
		int sample = 1;
		while (dimension / sample > max) {
			sample *= 2;
		}
		return sample;
	}
}
