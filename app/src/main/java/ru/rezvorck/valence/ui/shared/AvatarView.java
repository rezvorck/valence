package ru.rezvorck.valence.ui.shared;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.Nullable;

import java.util.Objects;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.media.ImageLoader;

public final class AvatarView extends View {
	private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF bounds = new RectF();
	private final Path clip = new Path();
	private String url;
	private String name;
	private Bitmap bitmap;
	private int accent;

	public AvatarView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		text.setTextAlign(Paint.Align.CENTER);
		text.setFakeBoldText(true);
	}

	public void bind(ImageLoader imageLoader, @Nullable String avatarUrl, String displayName) {
		if (Objects.equals(avatarUrl, url) && Objects.equals(displayName, name)) {
			return;
		}
		this.url = avatarUrl;
		this.name = displayName;
		bitmap = null;
		invalidate();
		if (avatarUrl != null && imageLoader != null) {
			String target = avatarUrl;
			imageLoader.loadThumbnail(avatarUrl, 256, loaded -> {
				if (loaded != null && target.equals(this.url)) {
					bitmap = loaded;
					invalidate();
				}
			});
		}
	}

	@Override
	protected void onDraw(Canvas canvas) {
		int width = getWidth() - getPaddingLeft() - getPaddingRight();
		int height = getHeight() - getPaddingTop() - getPaddingBottom();
		float size = Math.min(width, height);
		float left = getPaddingLeft() + (width - size) / 2f;
		float top = getPaddingTop() + (height - size) / 2f;
		bounds.set(left, top, left + size, top + size);
		if (accent == 0) {
			TypedValue value = new TypedValue();
			getContext().getTheme().resolveAttribute(android.R.attr.colorAccent, value, true);
			accent = value.resourceId != 0 ? getContext().getColor(value.resourceId) : value.data;
		}
		if (bitmap != null) {
			clip.reset();
			clip.addCircle(bounds.centerX(), bounds.centerY(), size / 2f, Path.Direction.CW);
			canvas.save();
			canvas.clipPath(clip);
			canvas.drawBitmap(bitmap, null, bounds, fill);
			canvas.restore();
			return;
		}

		fill.setColor(accent);
		canvas.drawCircle(bounds.centerX(), bounds.centerY(), size / 2f, fill);
		text.setColor(Color.WHITE);
		text.setTextSize(size * 0.38f);
		ru.rezvorck.valence.ui.Fonts.paint(text, getContext());
		String initials = initials(name);
		float textHeight = text.descent() - text.ascent();
		canvas.drawText(initials, bounds.centerX(), bounds.centerY() + textHeight / 2f - text.descent(), text);
	}

	public void setPicture(@Nullable Bitmap picture) {
		url = null;
		bitmap = picture;
		invalidate();
	}

	public static String initials(String name) {
		if (name == null || name.isEmpty()) {
			return "?";
		}
		String cleaned = name.startsWith("@") || name.startsWith("#") || name.startsWith("!") ? name.substring(1) : name;
		StringBuilder out = new StringBuilder(2);
		for (String word : cleaned.split("\\s+")) {
			String token = word.contains(":") ? word.substring(0, word.indexOf(':')) : word;
			for (int i = 0; i < token.length() && out.length() < 2; i++) {
				char c = token.charAt(i);
				if (Character.isLetter(c)) {
					out.append(Character.toUpperCase(c));
					break;
				}
			}
			if (out.length() == 2) {
				break;
			}
		}
		if (out.length() == 1) {
			for (int i = 1; i < cleaned.length() && out.length() < 2; i++) {
				char c = cleaned.charAt(i);
				if (Character.isLetter(c) && Character.toUpperCase(c) != out.charAt(0)) {
					out.append(Character.toUpperCase(c));
				}
			}
		}
		return out.length() == 0 ? "?" : out.toString();
	}
}
