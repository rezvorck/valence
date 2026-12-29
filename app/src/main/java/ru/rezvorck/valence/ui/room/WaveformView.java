package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.media.Waveform;
import ru.rezvorck.valence.ui.Screens;

public final class WaveformView extends View {
	public interface Listener {
		void onSeek(float share);
	}

	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final float barWidth;
	private final float gap;
	private final float line;
	private final float shortest;
	@Nullable
	private float[] bars;
	private float progress;
	private float download = -1f;
	private float drag = -1f;
	private int playedColour;
	private int restColour;
	private int downloadColour;
	@Nullable
	private Listener listener;

	public WaveformView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		barWidth = Screens.dp(context, 3);
		gap = Screens.dp(context, 2);
		line = Screens.dp(context, 2);
		shortest = Screens.dp(context, 3);
		playedColour = Screens.accentColor(context);
		restColour = (playedColour & 0x00FFFFFF) | 0x59000000;
		downloadColour = Screens.textColorSecondary(context);
	}

	public void setBars(@Nullable float[] measured) {
		float[] next = measured != null && measured.length > 0 ? measured : null;
		if (next != bars && (next == null || bars == null || !java.util.Arrays.equals(next, bars))) {
			bars = next;
			invalidate();
		}
	}

	public void setProgress(float share) {
		float next = Math.max(0f, Math.min(1f, share));
		if (next != progress) {
			progress = next;
			invalidate();
		}
	}

	public void setDownload(float share) {
		float next = Math.max(-1f, Math.min(1f, share));
		if (next != download) {
			download = next;
			invalidate();
		}
	}

	public void setColours(int played, int rest) {
		playedColour = played;
		restColour = rest;
		invalidate();
	}

	public void setListener(@Nullable Listener seeker) {
		listener = seeker;
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int height = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED ? Screens.dp(getContext(), 36) : MeasureSpec.getSize(heightMeasureSpec);
		setMeasuredDimension(resolveSize(MeasureSpec.getSize(widthMeasureSpec), widthMeasureSpec), height);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		int count = bars != null ? bars.length : Waveform.BARS;
		float total = Math.max(1f, count * (barWidth + gap) - gap);
		float start = Math.max(0f, (getWidth() - total) / 2f);
		float track = getHeight() - line - Screens.dp(getContext(), 2);
		float middle = track / 2f;
		float played = drag >= 0 ? drag : progress;
		for (int i = 0; i < count; i++) {
			float peak = bars != null ? bars[i] : 0.55f;
			float height = Math.max(shortest, peak * track);
			float left = start + i * (barWidth + gap);
			paint.setColor((i + 0.5f) / count <= played ? playedColour : restColour);
			canvas.drawRoundRect(left, middle - height / 2f, left + barWidth, middle + height / 2f, barWidth / 2f, barWidth / 2f, paint);
		}
		if (download >= 0) {
			float top = getHeight() - line;
			paint.setColor((downloadColour & 0x00FFFFFF) | 0x40000000);
			canvas.drawRoundRect(start, top, start + total, top + line, line / 2f, line / 2f, paint);
			paint.setColor(downloadColour);
			canvas.drawRoundRect(start, top, start + Math.max(line, total * download), top + line, line / 2f, line / 2f, paint);
		}
	}

	private java.util.function.BooleanSupplier seekable = () -> false;

	public void setSeekable(java.util.function.BooleanSupplier when) {
		seekable = when;
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN -> {
				if (seekable.getAsBoolean() && getParent() != null) {
					getParent().requestDisallowInterceptTouchEvent(true);
				}
				drag = seekable.getAsBoolean() ? share(event.getX()) : -1f;
				invalidate();
				return true;
			}
			case MotionEvent.ACTION_MOVE -> {
				if (!seekable.getAsBoolean()) {
					return true;
				}
				drag = share(event.getX());
				invalidate();
				return true;
			}
			case MotionEvent.ACTION_UP -> {
				float to = share(event.getX());
				drag = -1f;
				if (listener != null) {
					listener.onSeek(to);
				}
				invalidate();
				return true;
			}
			case MotionEvent.ACTION_CANCEL -> {
				drag = -1f;
				invalidate();
				return true;
			}
			default -> {
				return super.onTouchEvent(event);
			}
		}
	}

	private float share(float x) {
		int count = bars != null ? bars.length : Waveform.BARS;
		float total = Math.max(1f, count * (barWidth + gap) - gap);
		float start = Math.max(0f, (getWidth() - total) / 2f);
		return Math.max(0f, Math.min(1f, (x - start) / total));
	}
}
