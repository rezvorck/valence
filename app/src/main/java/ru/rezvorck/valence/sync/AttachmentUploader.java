package ru.rezvorck.valence.sync;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutionException;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.crypto.EncryptedFile;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.net.ApiClient;

public final class AttachmentUploader implements Outbox.Uploader {
	private static final int THUMBNAIL_PX = 512;

	private record Uploaded(String url, JsonObject file, long size) {}

	private record Thumbnail(byte[] jpeg, int width, int height) {}

	private final AppContainer container;

	public AttachmentUploader(AppContainer container) {
		this.container = container;
	}

	@Override
	public JsonObject upload(String roomId, JsonObject content) throws IOException {
		try {
			JsonObject local = content.objectOr(Outbox.LOCAL, Json.object());
			File file = new File(local.stringOr("path", ""));
			String mime = local.stringOr("mime", "application/octet-stream");
			String name = local.stringOr("name", "file");
			String type = local.stringOr("type", "m.room.message");
			if (!file.isFile()) {
				throw new IOException("the file is gone");
			}
			ApiClient api = container.api();
			if (api == null) {
				throw new IOException("no session");
			}
			boolean encrypted = encrypted(roomId);
			boolean image = mime.startsWith("image/");
			boolean video = mime.startsWith("video/");
			boolean audio = mime.startsWith("audio/");
			JsonObject info = Json.object().put("mimetype", mime);
			if (image) {
				BitmapFactory.Options bounds = new BitmapFactory.Options();
				bounds.inJustDecodeBounds = true;
				BitmapFactory.decodeFile(file.getPath(), bounds);
				info.put("w", bounds.outWidth).put("h", bounds.outHeight);
			} else if (video || audio) {
				int[] media = mediaSize(file);
				if (media[0] > 0 && media[1] > 0) {
					info.put("w", media[0]).put("h", media[1]);
				}
				if (media[2] > 0) {
					info.put("duration", media[2]);
				}
			}
			Uploaded main = uploadFile(api, file, mime, name, encrypted);
			if ("m.sticker".equals(type) && main.file() == null) {
				container.settings().addRecentSticker(main.url(), name, info.longOr("w", 0L).intValue(), info.longOr("h", 0L).intValue(), main.size());
			}
			info.put("size", main.size());
			if (video || (image && Math.max(info.longOr("w", 0L).intValue(), info.longOr("h", 0L).intValue()) > THUMBNAIL_PX)) {
				Thumbnail thumbnail = thumbnail(file, mime);
				if (thumbnail != null) {
					File source = File.createTempFile("thumbnail", ".jpg", ValenceApp.context().getCacheDir());
					try {
						try (FileOutputStream out = new FileOutputStream(source)) {
							out.write(thumbnail.jpeg());
						}
						Uploaded uploaded = uploadFile(api, source, "image/jpeg", "thumbnail.jpg", encrypted);
						if (uploaded.file() != null) {
							info.put("thumbnail_file", uploaded.file());
						} else {
							info.put("thumbnail_url", uploaded.url());
						}
						info.put("thumbnail_info", Json.object().put("mimetype", "image/jpeg").put("w", thumbnail.width()).put("h", thumbnail.height()).put("size", uploaded.size()));
					} finally {
						source.delete();
					}
				}
			}
			JsonObject done = Json.object();
			for (String key : content.keys()) {
				if (!Outbox.LOCAL.equals(key)) {
					done.put(key, content.get(key));
				}
			}
			if (main.file() != null) {
				done.put("file", main.file());
			} else {
				done.put("url", main.url());
			}
			done.put("info", info);
			return done;
		} catch (EncryptedFile.FileException e) {
			throw new IOException(e.getMessage() == null ? "encryption failed" : e.getMessage(), e);
		}
	}

	private boolean encrypted(String roomId) {
		try {
			return container.executors().db.submit(() -> {
				RoomEntity room = container.database().rooms().get(roomId);
				return room != null && room.isEncrypted;
			}).get();
		} catch (ExecutionException | InterruptedException | RuntimeException e) {
			return false;
		}
	}

	private Uploaded uploadFile(ApiClient api, File source, String mime, String name, boolean encrypted) throws IOException, EncryptedFile.FileException {
		if (!encrypted) {
			String mxc = Json.parse(api.upload(MediaApi.uploadPath(name), source, mime).body()).asObject().string("content_uri");
			return new Uploaded(mxc, null, source.length());
		}
		File ciphertext = File.createTempFile("encrypted", null, ValenceApp.context().getCacheDir());
		try {
			EncryptedFile.Encryption encryption = EncryptedFile.encryptFile(source, ciphertext);
			String mxc = Json.parse(api.upload(MediaApi.uploadPath(null), ciphertext, "application/octet-stream").body()).asObject().string("content_uri");
			return new Uploaded(mxc, encryption.file(mxc), ciphertext.length());
		} finally {
			ciphertext.delete();
		}
	}

	private static int[] mediaSize(File file) {
		MediaMetadataRetriever retriever = new MediaMetadataRetriever();
		try {
			retriever.setDataSource(file.getPath());
			int w = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
			int h = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
			int rotation = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
			int duration = number(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
			return rotation == 90 || rotation == 270 ? new int[] {h, w, duration} : new int[] {w, h, duration};
		} catch (RuntimeException e) {
			return new int[] {0, 0, 0};
		} finally {
			ru.rezvorck.valence.media.ImageLoader.release(retriever);
		}
	}

	private static int number(String text) {
		try {
			return text == null ? 0 : Integer.parseInt(text);
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	private static Thumbnail thumbnail(File file, String mime) {
		Bitmap bitmap;
		if (mime.startsWith("video/")) {
			MediaMetadataRetriever retriever = new MediaMetadataRetriever();
			try {
				retriever.setDataSource(file.getPath());
				bitmap = retriever.getFrameAtTime();
			} catch (RuntimeException e) {
				bitmap = null;
			} finally {
				ru.rezvorck.valence.media.ImageLoader.release(retriever);
			}
		} else {
			BitmapFactory.Options bounds = new BitmapFactory.Options();
			bounds.inJustDecodeBounds = true;
			BitmapFactory.decodeFile(file.getPath(), bounds);
			BitmapFactory.Options options = new BitmapFactory.Options();
			options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, THUMBNAIL_PX * 2);
			bitmap = BitmapFactory.decodeFile(file.getPath(), options);
		}
		if (bitmap == null) {
			return null;
		}
		int longer = Math.max(bitmap.getWidth(), bitmap.getHeight());
		if (longer > THUMBNAIL_PX) {
			float scale = (float) THUMBNAIL_PX / longer;
			bitmap = Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)), Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		return bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out) ? new Thumbnail(out.toByteArray(), bitmap.getWidth(), bitmap.getHeight()) : null;
	}

	private static int sampleSize(int width, int height, int limit) {
		int sample = 1;
		while (width / sample > limit || height / sample > limit) {
			sample *= 2;
		}
		return sample;
	}
}
