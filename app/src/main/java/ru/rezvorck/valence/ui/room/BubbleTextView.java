package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.view.MotionEvent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.Layout;
import android.text.Selection;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.text.style.ReplacementSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;

public final class BubbleTextView extends TextView {
	public enum Tail { NONE, SENDING, FAILED, SENT, READ }

	private static final class Gap extends ReplacementSpan {
		private final int width;

		Gap(int width) {
			this.width = width;
		}

		@Override
		public int getSize(@NonNull Paint paint, CharSequence text, int start, int end, @Nullable Paint.FontMetricsInt fm) {
			return width;
		}

		@Override
		public void draw(@NonNull Canvas canvas, CharSequence text, int start, int end, float x, int top, int baseline,
				int bottom, @Nullable Paint paint) {
		}
	}

	private final TextPaint tailPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private CharSequence body = "";

	private int wordsEnd = Integer.MAX_VALUE;
	private StaticLayout tail;
	private int gapWidth;

	public BubbleTextView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		tailPaint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, getResources().getDisplayMetrics()));
		tailPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
		gapWidth = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 6f, getResources().getDisplayMetrics()));
		ru.rezvorck.valence.ui.Fonts.paint(tailPaint, context);
	}

	public static String stateText(@NonNull Context context, @NonNull Tail state) {
		return switch (state) {
			case SENDING -> "";
			case FAILED -> " " + context.getString(R.string.message_failed_retry);
			default -> "";
		};
	}

	private static int stateIcon(@NonNull Tail state) {
		return switch (state) {
			case SENDING -> R.drawable.ic_clock;
			case SENT -> R.drawable.ic_check;
			case READ -> R.drawable.ic_done_all;
			default -> 0;
		};
	}

	public static boolean stateAccent(@NonNull Tail state) {
		return state == Tail.FAILED || state == Tail.READ;
	}

	private float downX, downY;
	private long downAt;

	private boolean clickSeen;

	@Override
	public boolean performClick() {
		clickSeen = true;
		return super.performClick();
	}

	private final Runnable stripLinks = () -> {
		CharSequence text = getText();
		if (text instanceof android.text.Spannable spannable) {
			for (android.text.style.ClickableSpan click : spannable.getSpans(0, wordsEnd, android.text.style.ClickableSpan.class)) {
				spannable.removeSpan(click);
			}
			invalidate();
		}
	};

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
			downX = event.getX();
			downY = event.getY();
			downAt = event.getEventTime();
			clickSeen = false;

			removeCallbacks(stripLinks);
			if (clickableAt(event.getX(), event.getY()) != null) {
				postDelayed(stripLinks, android.view.ViewConfiguration.getLongPressTimeout());
			}
		}
		if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
			removeCallbacks(stripLinks);
		}
		if (event.getActionMasked() == MotionEvent.ACTION_UP) {
			android.text.Layout layout = getLayout();
			CharSequence text = getText();
			if (layout != null && text instanceof android.text.Spanned spanned) {
				float x = event.getX() - getTotalPaddingLeft() + getScrollX();
				float y = event.getY() - getTotalPaddingTop() + getScrollY();
				int line = layout.getLineForVertical((int) y);
				int offset = layout.getOffsetForHorizontal(line, x);
				android.text.style.ClickableSpan[] spans = spanned.getSpans(offset, offset, android.text.style.ClickableSpan.class);
				if (spans.length > 0) {
					if (spans[0] instanceof ru.rezvorck.valence.markdown.PillSpan.Click) {
						performClick();
					} else {
						spans[0].onClick(this);
					}
					return true;
				}
			}
		}
		boolean focused = isFocused();
		boolean result = super.onTouchEvent(event);
		if (event.getActionMasked() == MotionEvent.ACTION_UP && !clickSeen && !hasSelection() && isClickable() && !focused && isFocused()
				&& event.getEventTime() - downAt < android.view.ViewConfiguration.getLongPressTimeout()) {
			float dx = event.getX() - downX;
			float dy = event.getY() - downY;
			float slop = android.view.ViewConfiguration.get(getContext()).getScaledTouchSlop();
			if (dx * dx + dy * dy <= slop * slop) {
				performClick();
			}
		}
		return result;
	}

	public void setBody(@NonNull CharSequence text, @NonNull String time, @NonNull Tail state, boolean edited, int base, int accent) {
		body = text;
		wordsEnd = text.length();
		tailPaint.setColor(base);
		CharSequence sequence = tailText(getContext(), time, state, edited, base, stateAccent(state) ? accent : base);

		tail = new StaticLayout(sequence, tailPaint, Math.round(Layout.getDesiredWidth(sequence, tailPaint)) + 1,
				Layout.Alignment.ALIGN_NORMAL, 0f, 0f, false);
		setText(withGap());
	}

	public static CharSequence tailText(@NonNull Context context, @NonNull String time, @NonNull Tail state, boolean edited, int timeColor, int stateColor) {
		SpannableStringBuilder text = new SpannableStringBuilder();

		TextPaint paint = new TextPaint();
		paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, context.getResources().getDisplayMetrics()));
		ru.rezvorck.valence.ui.Fonts.paint(paint, context);
		int size = Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 13f, context.getResources().getDisplayMetrics()));
		int lift = (int) Math.ceil(paint.descent());
		if (edited) {
			Drawable pencil = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_edit).mutate();
			pencil.setTint(timeColor);
			pencil.setBounds(0, -lift, size, size - lift);
			text.append(" ");
			text.setSpan(new ImageSpan(pencil, ImageSpan.ALIGN_BOTTOM), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
			text.append("\u2009");
		}
		int start = text.length();
		text.append(time);
		int icon = stateIcon(state);
		if (icon == 0) {
			text.append(stateText(context, state));
		} else {
			Drawable ticks = androidx.core.content.ContextCompat.getDrawable(context, icon).mutate();
			ticks.setTint(stateColor);
			ticks.setBounds(0, -lift, size, size - lift);
			text.append("\u2009");
			int at = text.length();
			text.append(" ");
			text.setSpan(new ImageSpan(ticks, ImageSpan.ALIGN_BOTTOM), at, at + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}

		if (start + time.length() < text.length()) {
			text.setSpan(new ForegroundColorSpan(stateColor), start + time.length(), text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		return text;
	}

	private CharSequence withGap() {
		SpannableStringBuilder text = new SpannableStringBuilder(body);
		text.append('\u00A0');
		text.setSpan(new Gap(tail.getWidth() + gapWidth), text.length() - 1, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		return text;
	}

	public void colorLinks(int color) {
		CharSequence text = getText();
		if (!(text instanceof android.text.Spannable spannable)) {
			return;
		}
		for (android.text.style.URLSpan link : spannable.getSpans(0, wordsEnd, android.text.style.URLSpan.class)) {
			int start = spannable.getSpanStart(link);
			int end = spannable.getSpanEnd(link);
			for (android.text.style.ForegroundColorSpan old : spannable.getSpans(start, end, android.text.style.ForegroundColorSpan.class)) {
				spannable.removeSpan(old);
			}
			spannable.setSpan(new android.text.style.ForegroundColorSpan(color), start, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
	}

	private android.text.style.ClickableSpan clickableAt(float x, float y) {
		android.text.Layout layout = getLayout();
		CharSequence text = getText();
		if (layout == null || !(text instanceof android.text.Spanned spanned)) {
			return null;
		}
		int line = layout.getLineForVertical((int) (y - getTotalPaddingTop() + getScrollY()));
		int offset = layout.getOffsetForHorizontal(line, x - getTotalPaddingLeft() + getScrollX());
		android.text.style.ClickableSpan[] spans = spanned.getSpans(offset, offset, android.text.style.ClickableSpan.class);
		return spans.length > 0 ? spans[0] : null;
	}

	public void endSelection() {
		if (!isTextSelectable()) {
			return;
		}
		setTextIsSelectable(false);
		setTextIsSelectable(true);
	}

	@Override
	protected void onSelectionChanged(int selStart, int selEnd) {
		if ((selStart >= 0 && selEnd > wordsEnd) || selStart > wordsEnd) {
			CharSequence text = getText();
			if (text instanceof Spannable spannable) {
				Selection.setSelection(spannable, Math.min(selStart, wordsEnd), Math.min(selEnd, wordsEnd));
				return;
			}
		}
		super.onSelectionChanged(selStart, selEnd);
	}

	@Override
	protected void onDraw(Canvas canvas) {
		ru.rezvorck.valence.markdown.PillSpan.drawPills(this, canvas);
		super.onDraw(canvas);
		Layout layout = getLayout();
		if (layout == null || tail == null || TextUtils.isEmpty(getText())) {
			return;
		}

		float top = getHeight() - getCompoundPaddingBottom() - tail.getHeight();
		float left = getCompoundPaddingLeft() + layout.getWidth() - tail.getWidth();

		if (getParent() instanceof View bubble) {
			float edge = bubble.getWidth() - bubble.getPaddingRight() - getLeft();
			left = Math.max(left, edge - tail.getWidth());
		}
		canvas.save();
		canvas.translate(left, top);
		tail.draw(canvas);
		canvas.restore();
	}
}
