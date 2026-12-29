package ru.rezvorck.valence.markdown;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class Html {
	public enum Kind { TEXT, OPEN, CLOSE }

	public record Token(Kind kind, String tag, String text, Map<String, String> attrs) {}

	private Html() {}

	public static List<Token> parse(String html) {
		List<Token> out = new ArrayList<>();
		if (html == null) {
			return out;
		}
		int length = html.length();
		int text = 0;
		int i = 0;
		while (i < length) {
			if (html.charAt(i) != '<') {
				i++;
				continue;
			}
			if (html.startsWith("<!--", i)) {
				int end = html.indexOf("-->", i + 4);
				end = end < 0 ? length : end + 3;
				addText(out, html, text, i);
				i = end;
				text = i;
				continue;
			}
			int end = html.indexOf('>', i + 1);
			if (end < 0 || !isTagStart(html.charAt(i + 1))) {
				i++;
				continue;
			}
			addText(out, html, text, i);
			String tag = html.substring(i + 1, end).trim();
			boolean close = tag.startsWith("/");
			if (close) {
				tag = tag.substring(1).trim();
			}
			boolean selfClosing = tag.endsWith("/");
			if (selfClosing) {
				tag = tag.substring(0, tag.length() - 1).trim();
			}
			String name = tag;
			Map<String, String> attrs = new LinkedHashMap<>();
			int space = firstWhitespace(tag);
			if (space >= 0) {
				name = tag.substring(0, space);
				attributes(tag.substring(space + 1), attrs);
			}
			name = name.toLowerCase(Locale.ROOT);
			out.add(new Token(close ? Kind.CLOSE : Kind.OPEN, name, "", attrs));
			if (selfClosing) {
				out.add(new Token(Kind.CLOSE, name, "", Map.of()));
			}
			i = end + 1;
			text = i;
		}
		addText(out, html, text, length);
		return out;
	}

	public static String unescape(String text) {
		if (text == null || text.indexOf('&') < 0) {
			return text == null ? "" : text;
		}
		StringBuilder out = new StringBuilder(text.length());
		int copied = 0;
		int i = 0;
		int length = text.length();
		while (i < length) {
			if (text.charAt(i) != '&') {
				i++;
				continue;
			}
			int semicolon = text.indexOf(';', i + 2);
			if (semicolon < 0 || semicolon - i > 12) {
				i++;
				continue;
			}
			String entity = text.substring(i + 1, semicolon);
			String value = switch (entity) {
				case "amp" -> "&";
				case "lt" -> "<";
				case "gt" -> ">";
				case "quot" -> "\"";
				case "apos" -> "'";
				case "nbsp" -> "\u00A0";
				default -> null;
			};
			if (value == null) {
				try {
					int code = entity.startsWith("#x") || entity.startsWith("#X") ? Integer.parseInt(entity.substring(2), 16) : entity.startsWith("#") ? Integer.parseInt(entity.substring(1)) : -1;
					if (code >= 0 && code <= 0x10FFFF) {
						value = new String(Character.toChars(code));
					}
				} catch (IllegalArgumentException e) {
					value = null;
				}
			}
			if (value == null) {
				i++;
				continue;
			}
			out.append(text, copied, i).append(value);
			copied = semicolon + 1;
			i = semicolon + 1;
		}
		return copied == 0 ? text : out.append(text, copied, length).toString();
	}

	private static void addText(List<Token> out, String html, int from, int to) {
		if (to > from) {
			String text = unescape(html.substring(from, to));
			if (!text.isEmpty()) {
				out.add(new Token(Kind.TEXT, "", text, Map.of()));
			}
		}
	}

	private static void attributes(String text, Map<String, String> attrs) {
		int i = 0;
		int length = text.length();
		while (i < length) {
			while (i < length && Character.isWhitespace(text.charAt(i))) {
				i++;
			}
			int start = i;
			while (i < length && !Character.isWhitespace(text.charAt(i)) && text.charAt(i) != '=') {
				i++;
			}
			if (i == start) {
				i++;
				continue;
			}
			String name = text.substring(start, i).toLowerCase(Locale.ROOT);
			while (i < length && Character.isWhitespace(text.charAt(i))) {
				i++;
			}
			String value = "";
			if (i < length && text.charAt(i) == '=') {
				i++;
				while (i < length && Character.isWhitespace(text.charAt(i))) {
					i++;
				}
				if (i < length && (text.charAt(i) == '"' || text.charAt(i) == '\'')) {
					char quote = text.charAt(i++);
					int end = text.indexOf(quote, i);
					if (end < 0) {
						end = length;
					}
					value = unescape(text.substring(i, end));
					i = Math.min(end + 1, length);
				} else {
					int end = i;
					while (end < length && !Character.isWhitespace(text.charAt(end))) {
						end++;
					}
					value = unescape(text.substring(i, end));
					i = end;
				}
			}
			attrs.put(name, value);
		}
	}

	private static boolean isTagStart(char c) {
		return c == '/' || c == '!' || Character.isLetter(c);
	}

	private static int firstWhitespace(String text) {
		for (int i = 0; i < text.length(); i++) {
			if (Character.isWhitespace(text.charAt(i))) {
				return i;
			}
		}
		return -1;
	}
}
