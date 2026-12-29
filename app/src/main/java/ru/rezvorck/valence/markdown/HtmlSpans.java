package ru.rezvorck.valence.markdown;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.QuoteSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.SubscriptSpan;
import android.text.style.SuperscriptSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.TypefaceSpan;
import android.text.style.URLSpan;
import android.text.style.UnderlineSpan;
import android.os.Build;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class HtmlSpans {
	private static final Set<String> BLOCK = Set.of("p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "blockquote", "pre", "ul", "ol", "li",
			"table", "thead", "tbody", "tr", "hr", "mx-reply");
	private static final int FLAGS = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;

	private static final class Open {
		final String tag;
		final int start;
		final Map<String, String> attrs;
		int last = 0;

		Open(String tag, int start, Map<String, String> attrs) {
			this.tag = tag;
			this.start = start;
			this.attrs = attrs;
		}
	}

	private HtmlSpans() {}

	public static CharSequence render(Context context, String html) {
		return render(context, html, null);
	}

	public static CharSequence render(Context context, String html, PillSpan.Style mentions) {
		int text = resolve(context, android.R.attr.textColorPrimary);
		int link = resolve(context, android.R.attr.colorAccent);
		int dim = (text & 0x00ffffff) | 0x8c000000;
		SpannableStringBuilder out = new SpannableStringBuilder();
		ArrayDeque<Open> stack = new ArrayDeque<>();
		boolean skipping = false;
		for (Html.Token token : Html.parse(html)) {
			String tag = token.tag();
			if (token.kind() == Html.Kind.TEXT) {
				if (skipping) {
					continue;
				}
				String piece = inside(stack, "pre") ? token.text() : token.text().replaceAll("\\s+", " ");
				if (out.length() == 0 || out.charAt(out.length() - 1) == '\n') {
					piece = stripLeading(piece);
				}
				if (piece.isEmpty()) {
					continue;
				}
				int start = out.length();
				out.append(piece);
				decorate(out, start, out.length(), stack, link, dim, mentions);
			} else if (token.kind() == Html.Kind.OPEN) {
				if (skipping) {
					continue;
				}
				if ("mx-reply".equals(tag)) {
					skipping = true;
				} else if ("br".equals(tag)) {
					lineBreak(out);
				} else if ("img".equals(tag)) {
					String alt = token.attrs().get("alt");
					if (alt != null && !alt.isEmpty()) {
						int start = out.length();
						out.append(alt);
						decorate(out, start, out.length(), stack, link, dim, mentions);
					}
				} else if ("hr".equals(tag)) {
					lineBreak(out);
					out.append("―――");
					lineBreak(out);
				} else {
					if (BLOCK.contains(tag)) {
						lineBreak(out);
					}
					if ("li".equals(tag)) {
						out.append(marker(stack));
					}
					Open open = new Open(tag, out.length(), token.attrs());
					String first = token.attrs().get("start");
					try {
						open.last = "ol".equals(tag) && first != null ? Integer.parseInt(first) - 1 : 0;
					} catch (NumberFormatException e) {
						open.last = 0;
					}
					stack.push(open);
				}
			} else {
				if ("mx-reply".equals(tag)) {
					skipping = false;
					continue;
				}
				if (skipping || "br".equals(tag) || "img".equals(tag) || "hr".equals(tag)) {
					continue;
				}
				boolean open = false;
				for (Open o : stack) {
					if (o.tag.equals(tag)) {
						open = true;
						break;
					}
				}
				if (!open) {
					continue;
				}
				while (!stack.isEmpty()) {
					Open o = stack.pop();
					if ("blockquote".equals(o.tag) && out.length() > o.start) {
						out.setSpan(quote(context), o.start, out.length(), FLAGS);
					}
					if (o.tag.equals(tag)) {
						break;
					}
				}
				if (BLOCK.contains(tag)) {
					lineBreak(out);
				}
			}
		}
		while (!stack.isEmpty()) {
			Open o = stack.pop();
			if ("blockquote".equals(o.tag) && out.length() > o.start) {
				out.setSpan(quote(context), o.start, out.length(), FLAGS);
			}
		}
		while (out.length() > 0 && out.charAt(out.length() - 1) == '\n') {
			out.delete(out.length() - 1, out.length());
		}
		return out;
	}

	private static void decorate(SpannableStringBuilder out, int start, int end, ArrayDeque<Open> stack, int link, int dim, PillSpan.Style mentions) {
		if (start >= end) {
			return;
		}
		List<Open> path = new ArrayList<>(stack);
		for (int i = path.size() - 1; i >= 0; i--) {
			Open o = path.get(i);
			switch (o.tag) {
				case "b", "strong" -> out.setSpan(new StyleSpan(Typeface.BOLD), start, end, FLAGS);
				case "i", "em", "cite", "dfn", "var" -> out.setSpan(new StyleSpan(Typeface.ITALIC), start, end, FLAGS);
				case "u", "ins" -> out.setSpan(new UnderlineSpan(), start, end, FLAGS);
				case "h1", "h2", "h3", "h4", "h5", "h6" -> {
					int level = o.tag.charAt(1) - '0';
					out.setSpan(new StyleSpan(Typeface.BOLD), start, end, FLAGS);
					out.setSpan(new RelativeSizeSpan(1.3f - 0.05f * level), start, end, FLAGS);
				}
				case "del", "s", "strike" -> out.setSpan(new StrikethroughSpan(), start, end, FLAGS);
				case "code", "tt" -> {
					out.setSpan(new TypefaceSpan("monospace"), start, end, FLAGS);
					out.setSpan(new BackgroundColorSpan(0x22000000), start, end, FLAGS);
				}
				case "a" -> {
					String href = o.attrs.get("href");
					if (href == null || href.isEmpty()) {
						continue;
					}
					String user = mentions == null ? null : ru.rezvorck.valence.matrix.model.Mentions.userOfLink(href);
					if (user != null) {
						PillSpan.apply(out, start, end, user, out.subSequence(start, end).toString(), mentions);
						continue;
					}
					out.setSpan(new URLSpan(href), start, end, FLAGS);
					out.setSpan(new ForegroundColorSpan(link), start, end, FLAGS);
				}
				case "span" -> {
					if (o.attrs.containsKey("data-mx-spoiler")) {
						out.setSpan(new ForegroundColorSpan(dim), start, end, FLAGS);
					} else {
						colour(out, o.attrs.get("data-mx-color"), start, end);
					}
				}
				case "font" -> colour(out, o.attrs.get("color"), start, end);
				case "sub" -> out.setSpan(new SubscriptSpan(), start, end, FLAGS);
				case "sup" -> out.setSpan(new SuperscriptSpan(), start, end, FLAGS);
				default -> {
				}
			}
		}
	}

	private static void colour(SpannableStringBuilder out, String value, int start, int end) {
		if (value == null) {
			return;
		}
		String hex = value.startsWith("#") ? value.substring(1) : value;
		try {
			long rgb = Long.parseLong(hex, 16);
			int alpha = hex.length() == 8 ? (int) (rgb >>> 24) : 0xff;
			out.setSpan(new ForegroundColorSpan((alpha << 24) | (int) (rgb & 0xffffff)), start, end, FLAGS);
		} catch (IllegalArgumentException e) {
		}
	}

	private static QuoteSpan quote(Context context) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			int dp = Math.round(context.getResources().getDisplayMetrics().density);
			return new QuoteSpan(resolve(context, android.R.attr.colorAccent), 3 * dp, 8 * dp);
		}
		return new QuoteSpan();
	}

	private static String marker(ArrayDeque<Open> stack) {
		Open list = null;
		int depth = 0;
		for (Open o : stack) {
			if ("ul".equals(o.tag) || "ol".equals(o.tag)) {
				depth++;
				if (list == null) {
					list = o;
				}
			}
		}
		if (list == null) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		for (int i = 1; i < depth; i++) {
			out.append("\u00A0\u00A0\u00A0");
		}
		if ("ol".equals(list.tag)) {
			out.append(++list.last).append(". ");
		} else {
			out.append("• ");
		}
		return out.toString();
	}

	private static boolean inside(ArrayDeque<Open> stack, String tag) {
		for (Open o : stack) {
			if (o.tag.equals(tag)) {
				return true;
			}
		}
		return false;
	}

	private static void lineBreak(SpannableStringBuilder out) {
		if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') {
			out.append('\n');
		}
	}

	private static String stripLeading(String text) {
		int start = 0;
		while (start < text.length() && (text.charAt(start) == ' ' || text.charAt(start) == '\n')) {
			start++;
		}
		return text.substring(start);
	}

	private static int resolve(Context context, int attribute) {
		android.util.TypedValue value = new android.util.TypedValue();
		context.getTheme().resolveAttribute(attribute, value, true);
		if (value.type >= android.util.TypedValue.TYPE_FIRST_COLOR_INT && value.type <= android.util.TypedValue.TYPE_LAST_COLOR_INT) {
			return value.data;
		}
		try {
			return context.getColor(value.resourceId);
		} catch (RuntimeException e) {
			return 0xff000000;
		}
	}
}
