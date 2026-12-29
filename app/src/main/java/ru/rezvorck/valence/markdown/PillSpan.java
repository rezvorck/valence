package ru.rezvorck.valence.markdown;

import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.View;

import java.util.Map;
import java.util.function.Consumer;

public final class PillSpan {
	private static final String PADDING = "\u202F\u202F";

	private PillSpan() {}

	public record Style(Map<String, String> names, Consumer<String> onClick, int textColour, int background) {
		public String label(String user, String linked) {
			if ("@room".equals(user)) {
				return "room";
			}
			String name = names.get(user);
			return name != null && !name.isEmpty() ? name : linked != null && linked.startsWith("@") ? linked : user;
		}
	}

	public interface Pill {
		int background();
	}

	public static final class Click extends ClickableSpan implements Pill {
		private final String user;
		private final Consumer<String> onClick;
		private final int background;

		Click(String user, Consumer<String> onClick, int background) {
			this.user = user;
			this.onClick = onClick;
			this.background = background;
		}

		@Override
		public int background() {
			return background;
		}

		@Override
		public void onClick(View widget) {
			onClick.accept(user);
		}

		@Override
		public void updateDrawState(TextPaint ds) {
		}
	}

	public static void apply(android.text.SpannableStringBuilder out, int start, int end, String user, String linked, Style style) {
		if (end <= start || style == null) {
			return;
		}
		String label = PADDING + style.label(user, linked) + PADDING;
		out.replace(start, end, label);
		int pillStart = start;
		int pillEnd = start + label.length();
		int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
		out.setSpan(new ForegroundColorSpan(style.textColour()), pillStart, pillEnd, flags);
		out.setSpan(new StyleSpan(Typeface.BOLD), pillStart, pillEnd, flags);
		out.setSpan(new Click(user, style.onClick(), style.background()), pillStart, pillEnd, flags);
	}

	public static void drawPills(android.widget.TextView view, android.graphics.Canvas canvas) {
		CharSequence text = view.getText();
		android.text.Layout layout = view.getLayout();
		if (!(text instanceof android.text.Spanned spanned) || layout == null || text.length() == 0) {
			return;
		}
		float dx = view.getTotalPaddingLeft();
		float dy = view.getBaseline() - layout.getLineBaseline(0);
		android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
		for (Pill pill : spanned.getSpans(0, text.length(), Pill.class)) {
			int start = spanned.getSpanStart(pill);
			int end = spanned.getSpanEnd(pill);
			if (end <= start) {
				continue;
			}
			paint.setColor(pill.background());
			int first = layout.getLineForOffset(start);
			int last = layout.getLineForOffset(end - 1);
			for (int line = first; line <= last; line++) {
				float left = line == first ? layout.getPrimaryHorizontal(start) : layout.getLineLeft(line);
				float right = end >= layout.getLineEnd(line) ? layout.getLineRight(line) : layout.getPrimaryHorizontal(end);
				float top = dy + layout.getLineTop(line);
				float bottom = dy + layout.getLineBottom(line);
				float radius = (bottom - top) / 2f;
				canvas.drawRoundRect(dx + left, top, dx + right, bottom, radius, radius, paint);
			}
		}
	}
}
