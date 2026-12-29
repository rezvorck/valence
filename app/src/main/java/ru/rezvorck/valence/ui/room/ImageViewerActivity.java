package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.Logger;

public class ImageViewerActivity extends BaseActivity {
	private static final String TAG = "Image";
	private static final String MXC = "mxc";
	private static final String ENCRYPTED = "file";
	private static final String NAME = "name";
	private static final String LOCAL = "local";

	public static Intent local(Context context, String path, String name) {
		return new Intent(context, ImageViewerActivity.class).putExtra(LOCAL, path).putExtra(NAME, name);
	}

	public static Intent intent(Context context, String mxcUrl, String encrypted, String name) {
		return new Intent(context, ImageViewerActivity.class).putExtra(MXC, mxcUrl).putExtra(ENCRYPTED, encrypted).putExtra(NAME, name);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		String mxc = getIntent().getStringExtra(MXC);
		String local = getIntent().getStringExtra(LOCAL);
		AppContainer container = container();
		if ((mxc == null && local == null) || container.api() == null) {
			finish();
			return;
		}
		ZoomView view = new ZoomView(this);
		view.setBackgroundColor(0xFF000000);

		android.widget.FrameLayout root = new android.widget.FrameLayout(this);
		root.addView(view, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
		setContentView(root);
		getWindow().setDecorFitsSystemWindows(false);
		getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
		String encrypted = getIntent().getStringExtra(ENCRYPTED);
		ImageLoader images = new ImageLoader(this, container.executors(), container.api());
		android.widget.ImageButton shareButton = new android.widget.ImageButton(this);
		shareButton.setImageResource(R.drawable.ic_share);
		shareButton.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
		shareButton.setBackgroundResource(R.drawable.bg_fab);
		shareButton.setContentDescription(getText(R.string.image_share));
		android.widget.FrameLayout.LayoutParams place = new android.widget.FrameLayout.LayoutParams(Screens.dp(this, 48), Screens.dp(this, 48), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
		place.bottomMargin = Screens.dp(this, 32);
		root.addView(shareButton, place);
		shareButton.setOnClickListener(pressed -> share(images, mxc, encrypted, getIntent().getStringExtra(NAME)));

		int full = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
		ImageLoader.Target shown = bitmap -> {
			if (bitmap == null) {
				Logger.w(TAG, "the picture could not be loaded");
				Toast.makeText(this, R.string.image_open_failed, Toast.LENGTH_SHORT).show();
				finish();
			} else {
				view.setBitmap(bitmap);
			}
		};
		if (local != null) {
			images.loadLocal(local, full, shown);
		} else if (encrypted != null) {
			images.loadThumbnail(mxc, encrypted, full, shown);
		} else {
			images.loadFull(mxc, full, shown);
		}
		view.onLongPress = () -> share(images, mxc, encrypted, getIntent().getStringExtra(NAME));
		view.onTap = this::finish;
	}

	private void share(ImageLoader images, String mxc, String encrypted, String name) {
		AppContainer container = container();
		ru.rezvorck.valence.net.ApiClient api = container.api();
		container.executors().io.execute(() -> {
			File shared = null;
			try {
				File folder = ru.rezvorck.valence.media.Downloads.folder(this, ru.rezvorck.valence.media.Downloads.Kind.IMAGES);
				String base = name == null || name.isBlank() ? "image" : name.replaceAll("[/\\\\]", "_").replaceAll("\\.[A-Za-z0-9]{2,5}$", "");
				File target = new File(folder, base + "-" + System.currentTimeMillis());
				boolean ok = encrypted != null ? images.decryptTo(encrypted, target)
						: api != null && (api.download(ru.rezvorck.valence.matrix.api.MediaApi.downloadPath(mxc, true), target)
								|| api.download(ru.rezvorck.valence.matrix.api.MediaApi.downloadPath(mxc, false), target));
				if (!ok) {
					target.delete();
					warnPicture();
					return;
				}

				shared = new File(folder, target.getName() + imageExtension(target, name));
				if (!target.renameTo(shared)) {
					shared = target;
				}
				File file = shared;
				container.executors().postToMain(() -> {
					android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", file);
					String type = getContentResolver().getType(uri);
					Intent intent = new Intent(Intent.ACTION_SEND).setType(type == null ? "image/*" : type).putExtra(Intent.EXTRA_STREAM, uri)
							.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
					startActivity(Intent.createChooser(intent, name == null ? getString(R.string.image_share) : name));
				});
			} catch (Exception e) {
				if (shared != null) {
					shared.delete();
				}
				Logger.w(TAG, "the picture could not be saved", e);
				warnPicture();
			}
		});
	}

	private void warnPicture() {
		container().executors().postToMain(() -> Toast.makeText(this, R.string.image_open_failed, Toast.LENGTH_SHORT).show());
	}

	static String imageExtension(File file, @Nullable String name) {
		String ext = null;
		try (java.io.FileInputStream in = new java.io.FileInputStream(file)) {
			byte[] head = new byte[12];
			int read = in.read(head);
			if (read >= 3 && (head[0] & 0xFF) == 0xFF && (head[1] & 0xFF) == 0xD8 && (head[2] & 0xFF) == 0xFF) {
				ext = ".jpg";
			} else if (read >= 4 && (head[0] & 0xFF) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
				ext = ".png";
			} else if (read >= 4 && head[0] == 'G' && head[1] == 'I' && head[2] == 'F' && head[3] == '8') {
				ext = ".gif";
			} else if (read >= 12 && head[0] == 'R' && head[1] == 'I' && head[2] == 'F' && head[3] == 'F' && head[8] == 'W' && head[9] == 'E' && head[10] == 'B' && head[11] == 'P') {
				ext = ".webp";
			}
		} catch (java.io.IOException ignored) {
		}
		if (ext == null && name != null) {
			int dot = name.lastIndexOf('.');
			if (dot > 0 && dot < name.length() - 1 && name.substring(dot + 1).matches("[A-Za-z0-9]{2,5}")) {
				ext = name.substring(dot);
			}
		}
		return ext == null ? ".jpg" : ext.toLowerCase(java.util.Locale.ROOT);
	}

	static final class ZoomView extends View {
		private final ScaleGestureDetector scale;
		private final GestureDetector gestures;
		private final Matrix matrix = new Matrix();
		private final float[] values = new float[9];
		private Bitmap bitmap;
		private float fit;
		Runnable onTap;
		Runnable onLongPress;

		ZoomView(Context context) {
			super(context);
			scale = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
				@Override
				public boolean onScale(ScaleGestureDetector detector) {
					if (bitmap == null) {
						return false;
					}
					matrix.postScale(detector.getScaleFactor(), detector.getScaleFactor(), detector.getFocusX(), detector.getFocusY());
					clamp();
					invalidate();
					return true;
				}
			});
			gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
				@Override
				public boolean onDown(MotionEvent e) {
					return true;
				}

				@Override
				public boolean onDoubleTap(MotionEvent e) {
					if (bitmap == null) {
						return true;
					}
					matrix.reset();
					matrix.postScale(fit, fit);
					matrix.postTranslate((getWidth() - bitmap.getWidth() * fit) / 2f, (getHeight() - bitmap.getHeight() * fit) / 2f);
					if (getWidth() > 0) {
						matrix.postScale(2.5f, 2.5f, e.getX(), e.getY());
					}
					clamp();
					invalidate();
					return true;
				}

				@Override
				public boolean onSingleTapConfirmed(MotionEvent e) {
					if (onTap != null) {
						onTap.run();
					}
					return true;
				}

				@Override
				public void onLongPress(MotionEvent e) {
					if (onLongPress != null) {
						onLongPress.run();
					}
				}

				@Override
				public boolean onScroll(MotionEvent e1, MotionEvent e2, float distanceX, float distanceY) {
					if (scale.isInProgress() || bitmap == null) {
						return false;
					}
					matrix.postTranslate(-distanceX, -distanceY);
					clamp();
					invalidate();
					return true;
				}
			});
		}

		void setBitmap(Bitmap picture) {
			bitmap = picture;
			if (picture == null || getWidth() == 0) {
				return;
			}
			fit = Math.min((float) getWidth() / picture.getWidth(), (float) getHeight() / picture.getHeight());
			matrix.reset();
			matrix.postScale(fit, fit);
			matrix.postTranslate((getWidth() - picture.getWidth() * fit) / 2f, (getHeight() - picture.getHeight() * fit) / 2f);
			invalidate();
		}

		@Override
		protected void onSizeChanged(int w, int h, int oldw, int oldh) {
			if (bitmap != null) {
				setBitmap(bitmap);
			}
		}

		@Override
		protected void onDraw(Canvas canvas) {
			super.onDraw(canvas);
			if (bitmap != null) {
				canvas.drawBitmap(bitmap, matrix, null);
			}
		}

		@Override
		public boolean onTouchEvent(MotionEvent event) {
			scale.onTouchEvent(event);
			gestures.onTouchEvent(event);
			return true;
		}

		private void clamp() {
			if (bitmap == null) {
				return;
			}
			matrix.getValues(values);
			float zoom = values[Matrix.MSCALE_X];
			float min = fit * 0.9f;
			float max = fit * 8f;
			if (zoom < min) {
				matrix.postScale(min / zoom, min / zoom, getWidth() / 2f, getHeight() / 2f);
			} else if (zoom > max) {
				matrix.postScale(max / zoom, max / zoom, getWidth() / 2f, getHeight() / 2f);
			}
			matrix.getValues(values);
			float w = bitmap.getWidth() * values[Matrix.MSCALE_X];
			float h = bitmap.getHeight() * values[Matrix.MSCALE_Y];
			float x = values[Matrix.MTRANS_X];
			float y = values[Matrix.MTRANS_Y];
			float nx = w <= getWidth() ? (getWidth() - w) / 2f : Math.max(getWidth() - w, Math.min(0, x));
			float ny = h <= getHeight() ? (getHeight() - h) / 2f : Math.max(getHeight() - h, Math.min(0, y));
			if (nx != x || ny != y) {
				matrix.postTranslate(nx - x, ny - y);
			}
		}
	}
}
