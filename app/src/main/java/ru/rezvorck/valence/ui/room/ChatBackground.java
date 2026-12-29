package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.Rect;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

import ru.rezvorck.valence.R;

public final class ChatBackground extends Drawable {
	private static final int DAY_TINT = 0x0D000000;

	private static final int NIGHT_TINT = 0x12FFFFFF;

	private static final int DAY_OVERLAY = 0x80FFFFFF;
	private static final int NIGHT_OVERLAY = 0xB30F0F0F;

	private static final int TILE_DP = 360;

	private static final int SUPERSAMPLE = 2;

	private static final int MAX_PICTURE_PX = 1920;

	private static Bitmap tile;
	private static Boolean tileNight;
	private static Bitmap picture;
	private static String pictureName;

	private final Context context;
	private final boolean night;
	private final String name;
	private final int base;
	private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
	private final Rect destination = new Rect();

	public ChatBackground(Context context, boolean night, String pictureFile) {
		this.context = context.getApplicationContext();
		this.night = night;
		this.name = pictureFile == null ? "" : pictureFile;
		base = ru.rezvorck.valence.ui.Screens.chatBackground(context);
	}

	@Override
	public void draw(Canvas canvas) {
		canvas.drawColor(base);
		android.graphics.Rect area = getBounds();
		Bitmap image = name.isEmpty() ? null : picture(context, name);
		if (image == null) {
			Bitmap pattern = tile(context, night);
			int side = pattern.getWidth() / SUPERSAMPLE;
			for (int top = area.top; top < area.bottom; top += side) {
				for (int left = area.left; left < area.right; left += side) {
					destination.set(left, top, left + side, top + side);
					canvas.drawBitmap(pattern, null, destination, paint);
				}
			}
			return;
		}

		android.util.DisplayMetrics display = context.getResources().getDisplayMetrics();
		int windowWidth = Math.max(display.widthPixels, area.width());
		int windowHeight = Math.max(display.heightPixels, area.height());
		float scale = Math.max((float) windowWidth / image.getWidth(), (float) windowHeight / image.getHeight());
		int width = Math.round(image.getWidth() * scale);
		int height = Math.round(image.getHeight() * scale);
		int left = area.left + (windowWidth - width) / 2;
		int top = area.top + (windowHeight - height) / 2;
		destination.set(left, top, left + width, top + height);
		canvas.drawBitmap(image, null, destination, paint);
		canvas.drawColor(night ? NIGHT_OVERLAY : DAY_OVERLAY);
	}

	private static Bitmap tile(Context context, boolean night) {
		if (tile != null && tileNight != null && tileNight == night) {
			return tile;
		}
		int side = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, TILE_DP * SUPERSAMPLE, context.getResources().getDisplayMetrics()));
		Bitmap raw = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
		Drawable vector = context.getDrawable(R.drawable.bg_pattern);
		vector.setBounds(0, 0, side, side);
		vector.draw(new Canvas(raw));
		Bitmap tinted = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
		Paint tint = new Paint();
		tint.setColorFilter(new PorterDuffColorFilter(night ? NIGHT_TINT : DAY_TINT, PorterDuff.Mode.SRC_IN));
		new Canvas(tinted).drawBitmap(raw, 0, 0, tint);
		raw.recycle();
		tile = tinted;
		tileNight = night;
		return tile;
	}

	private static Bitmap picture(Context context, String name) {
		if (name.equals(pictureName)) {
			return picture;
		}
		picture = null;
		pictureName = name;
		File file = new File(new File(context.getFilesDir(), "backgrounds"), name);
		if (!file.isFile()) {
			return null;
		}
		try {
			BitmapFactory.Options bounds = new BitmapFactory.Options();
			bounds.inJustDecodeBounds = true;
			BitmapFactory.decodeStream(new FileInputStream(file), null, bounds);
			int sample = 1;
			while (Math.max(bounds.outWidth, bounds.outHeight) / sample > MAX_PICTURE_PX) {
				sample *= 2;
			}
			BitmapFactory.Options options = new BitmapFactory.Options();
			options.inSampleSize = sample;
			Bitmap decoded = BitmapFactory.decodeStream(new FileInputStream(file), null, options);
			if (decoded != null) {
				picture = decoded;
			}
		} catch (IOException | RuntimeException e) {
			ru.rezvorck.valence.util.Logger.w("Theme", "the chat background picture could not be read", e);
		}
		return picture;
	}

	@Override
	public void setAlpha(int alpha) {
	}

	@Override
	public void setColorFilter(ColorFilter colorFilter) {
	}

	@Override
	public int getOpacity() {
		return PixelFormat.OPAQUE;
	}
}
