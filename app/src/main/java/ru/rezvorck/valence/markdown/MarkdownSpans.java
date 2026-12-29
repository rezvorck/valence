package ru.rezvorck.valence.markdown;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.TypefaceSpan;
import android.text.style.StyleSpan;
import android.text.style.URLSpan;
import android.util.TypedValue;
import android.widget.TextView;

import java.util.List;

public final class MarkdownSpans {
	private MarkdownSpans() {}

	public static CharSequence render(Context context, String body) {
		return render(context, body, null, null);
	}

	public static CharSequence render(Context context, String body, String formatted, String format) {
		return render(context, body, formatted, format, null);
	}

	public static CharSequence render(Context context, String body, String formatted, String format, PillSpan.Style mentions) {
		if (formatted != null && !formatted.isEmpty() && "org.matrix.custom.html".equals(format)) {
			try {
				return tokens(HtmlSpans.render(context, formatted, mentions), mentions);
			} catch (RuntimeException e) {
				ru.rezvorck.valence.util.Logger.e("Room", "the formatted body could not be rendered; the plain body is shown", e);
				return tokens(plain(context, body), mentions);
			}
		}
		return tokens(plain(context, body), mentions);
	}

	private static CharSequence tokens(CharSequence rendered, PillSpan.Style mentions) {
		if (mentions == null || rendered == null || rendered.length() == 0) {
			return rendered;
		}
		android.text.SpannableStringBuilder out = rendered instanceof android.text.SpannableStringBuilder builder ? builder : new android.text.SpannableStringBuilder(rendered);
		java.util.regex.Matcher users = ru.rezvorck.valence.matrix.model.Mentions.USER_PATTERN.matcher(out);
		while (users.find()) {
			if (!mentions.names().containsKey(users.group()) || out.getSpans(users.start(), users.end(), URLSpan.class).length > 0
					|| out.getSpans(users.start(), users.end(), PillSpan.Click.class).length > 0) {
				continue;
			}
			PillSpan.apply(out, users.start(), users.end(), users.group(), users.group(), mentions);
			users = ru.rezvorck.valence.matrix.model.Mentions.USER_PATTERN.matcher(out);
		}
		java.util.regex.Matcher room = ru.rezvorck.valence.matrix.model.Mentions.ROOM_PATTERN.matcher(out);
		while (room.find()) {
			if (out.getSpans(room.start(), room.end(), PillSpan.Click.class).length > 0) {
				continue;
			}
			PillSpan.apply(out, room.start(), room.end(), "@room", "@room", mentions);
			room = ru.rezvorck.valence.matrix.model.Mentions.ROOM_PATTERN.matcher(out);
		}
		return out;
	}

	private static CharSequence plain(Context context, String body) {
		List<Markdown.Span> spans = Markdown.parse(body);
		if (spans.isEmpty()) {
			return body == null ? "" : body;
		}
		int text = resolve(context, android.R.attr.textColorPrimary);
		int link = resolve(context, android.R.attr.colorAccent);
		int dim = (text & 0x00ffffff) | 0x8c000000;
		SpannableStringBuilder out = new SpannableStringBuilder();
		render(context, body, 0, body.length(), spans, out, link, dim);
		return out;
	}

	private static void render(Context context, String body, int from, int to, List<Markdown.Span> spans, SpannableStringBuilder out, int link, int dim) {
		int copied = from;
		for (Markdown.Span span : Markdown.direct(spans, from, to)) {
			if (span.end() <= from || span.start() >= to) {
				continue;
			}
			if (span.start() > copied) {
				out.append(body, copied, span.start());
			}
			int start = out.length();
			switch (span.kind()) {
				case BOLD, ITALIC, UNDERLINE, STRIKE, CODE, SPOILER -> {
					int marker = markerLength(body, span);
					render(context, body, span.start() + marker, span.end() - marker, spans, out, link, dim);
					if (out.length() > start) {
						switch (span.kind()) {
							case BOLD -> out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							case ITALIC -> out.setSpan(new StyleSpan(Typeface.ITALIC), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							case UNDERLINE -> out.setSpan(new android.text.style.UnderlineSpan(), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							case STRIKE -> out.setSpan(new StrikethroughSpan(), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							case SPOILER -> out.setSpan(new ForegroundColorSpan(dim), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							default -> {
								out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
								out.setSpan(new BackgroundColorSpan(0x22000000), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
							}
						}
					}
				}
				case LINK -> {
					String raw = body.substring(span.start(), span.end());
					String url = raw;
					if (raw.startsWith("[")) {
						int close = raw.indexOf("](");
						url = raw.substring(close + 2, raw.length() - 1);
						if (url.startsWith("<") && url.endsWith(">")) {
							url = url.substring(1, url.length() - 1);
						}
						out.append(raw, 1, close);
					} else {
						out.append(raw);
					}
					int end = out.length();
					out.setSpan(new URLSpan(url), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					out.setSpan(new ForegroundColorSpan(link), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
				}
				case PRE -> {
					out.append(body, span.start(), span.end());
					if (out.length() > start) {
						out.setSpan(new TypefaceSpan("monospace"), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				}
				case QUOTE -> {
					out.append(body, span.start(), span.end());
					if (out.length() > start) {
						out.setSpan(new ForegroundColorSpan(dim), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						out.setSpan(new StyleSpan(Typeface.ITALIC), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				}
				case LIST -> {
					String line = body.substring(span.start(), span.end());
					String trimmed = line.trim();
					int lead = line.length() - trimmed.length();
					int marker = Markdown.listMarker(trimmed);
					if (!trimmed.isEmpty() && !Character.isDigit(trimmed.charAt(0))) {
						out.append("•  ");
					}
					int words = out.length();
					render(context, body, span.start() + lead + marker, span.end(), spans, out, link, dim);
					if (out.length() > start) {
						int indent = Math.round(14 * context.getResources().getDisplayMetrics().density);
						out.setSpan(new android.text.style.LeadingMarginSpan.Standard(indent), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				}
				case HEADING -> {
					String line = body.substring(span.start(), span.end());
					String trimmed = line.trim();
					int level = Markdown.headingLevel(trimmed);
					int words = out.length();
					render(context, body, span.start() + line.length() - trimmed.length() + level + 1, span.end(), spans, out, link, dim);
					if (out.length() > words) {
						out.setSpan(new StyleSpan(Typeface.BOLD), words, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
						out.setSpan(new android.text.style.RelativeSizeSpan(1.3f - 0.05f * level), words, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				}
				default -> {
				}
			}
			copied = span.end();
		}
		if (to > copied) {
			out.append(body, copied, to);
		}
	}

	public static void plain(TextView view, String text, int maxLines) {
		view.setText(text);
		view.setEllipsize(maxLines > 0 ? TextUtils.TruncateAt.END : null);
		view.setMaxLines(maxLines > 0 ? maxLines : Integer.MAX_VALUE);
	}

	private static int markerLength(String body, Markdown.Span span) {
		return switch (span.kind()) {
			case BOLD, UNDERLINE, STRIKE, SPOILER -> 2;
			case CODE -> 1;
			case ITALIC -> 1;
			default -> 0;
		};
	}

	private static int resolve(Context context, int attribute) {
		TypedValue value = new TypedValue();
		context.getTheme().resolveAttribute(attribute, value, true);
		return value.resourceId != 0 ? context.getColor(value.resourceId) : value.data;
	}
}
