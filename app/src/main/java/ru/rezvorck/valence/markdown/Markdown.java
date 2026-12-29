package ru.rezvorck.valence.markdown;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Markdown {
	public enum Kind { BOLD, ITALIC, UNDERLINE, STRIKE, CODE, PRE, LINK, SPOILER, QUOTE, LIST, HEADING }

	public record Span(int start, int end, Kind kind) {}

	private static final Pattern INLINE = Pattern.compile(
			"\\*\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*\\*"
			+ "|\\*\\*(?=\\S)(.+?)(?<=\\S)\\*\\*"
			+ "|__(?=\\S)(.+?)(?<=\\S)__"
			+ "|~~(?=\\S)(.+?)(?<=\\S)~~"
			+ "|`([^`\\n]+)`"
			+ "|\\|\\|(?=\\S)(.+?)(?<=\\S)\\|\\|"

			+ "|\\*(?!\\*)(?=\\S)((?:\\*\\*[^*\\n]+\\*\\*|[^*\\n])+?)(?<=\\S)\\*(?!\\*)"
			+ "|(?<![\\w_])_(?!_)(?=\\S)([^_\\n]+?)(?<=\\S)_(?!_)(?![\\w])"
			+ "|(https?://[^\\s<>\"'\\[\\]()]+)"
			+ "|\\[[^\\]\\n]+\\]\\(<?(https?://[^)>\\s]+)>?\\)"
			+ "|\\+\\+(?=\\S)(.+?)(?<=\\S)\\+\\+");

	private Markdown() {}

	public static String plain(String text) {
		List<Span> spans = parse(text);
		if (spans.isEmpty()) {
			return text;
		}
		boolean[] skip = new boolean[text.length()];
		for (Span span : spans) {
			int marker = markerLength(span.kind());
			if (marker > 0 && span.end() - span.start() >= 2 * marker) {
				for (int i = 0; i < marker; i++) {
					skip[span.start() + i] = true;
					skip[span.end() - 1 - i] = true;
				}
			} else if (span.kind() == Kind.LINK && text.charAt(span.start()) == '[') {
				int close = text.indexOf("](", span.start());
				if (close > 0 && close + 1 < span.end()) {
					skip[span.start()] = true;
					for (int i = close; i < span.end(); i++) {
						skip[i] = true;
					}
				}
			}
		}
		StringBuilder out = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			if (!skip[i]) {
				out.append(text.charAt(i));
			}
		}
		return out.toString();
	}

	public static List<Span> direct(List<Span> spans, int from, int to) {
		List<Span> out = new ArrayList<>();
		int covered = from;
		for (Span span : spans) {
			if (span.start() < from || span.end() > to || span.start() < covered) {
				continue;
			}
			out.add(span);
			covered = span.end();
		}
		return out;
	}

	public static int markerLength(Kind kind) {
		return switch (kind) {
			case BOLD, UNDERLINE, STRIKE, SPOILER -> 2;
			case ITALIC, CODE -> 1;
			default -> 0;
		};
	}

	public static int headingLevel(String trimmed) {
		if (trimmed == null || trimmed.length() < 3 || trimmed.charAt(0) != '#') {
			return 0;
		}
		int level = 0;
		while (level < trimmed.length() && trimmed.charAt(level) == '#' && level < 6) {
			level++;
		}
		return level < trimmed.length() && trimmed.charAt(level) == ' ' ? level : 0;
	}

	public static int listMarker(String trimmed) {
		if (trimmed == null || trimmed.length() < 2) {
			return 0;
		}
		if ((trimmed.charAt(0) == '-' || trimmed.charAt(0) == '*') && trimmed.charAt(1) == ' ') {
			return 2;
		}
		int digits = 0;
		while (digits < trimmed.length() && digits < 3 && Character.isDigit(trimmed.charAt(digits))) {
			digits++;
		}
		return digits > 0 && digits + 1 < trimmed.length() && trimmed.charAt(digits) == '.' && trimmed.charAt(digits + 1) == ' ' ? digits + 2 : 0;
	}

	private static void scanInline(String body, String line, int offset, int from, int to, List<Span> spans) {
		Matcher matcher = INLINE.matcher(line);
		int at = from;
		while (at < to && matcher.find(at)) {
			int start = matcher.start();
			int end = matcher.end();
			if (end > to) {
				break;
			}
			int spanStart = offset + start;
			int spanEnd = offset + end;
			if (matcher.group(1) != null) {
				spans.add(new Span(spanStart, spanEnd, Kind.BOLD));
				spans.add(new Span(spanStart + 2, spanEnd - 2, Kind.ITALIC));
				scanInline(body, line, offset, start + 3, end - 3, spans);
				at = end;
				continue;
			}
			Kind kind;
			if (matcher.group(2) != null || matcher.group(3) != null) {
				kind = Kind.BOLD;
			} else if (matcher.group(4) != null) {
				kind = Kind.STRIKE;
			} else if (matcher.group(5) != null) {
				kind = Kind.CODE;
			} else if (matcher.group(6) != null) {
				kind = Kind.SPOILER;
			} else if (matcher.group(11) != null) {
				kind = Kind.UNDERLINE;
			} else if (matcher.group(7) != null || matcher.group(8) != null) {
				kind = Kind.ITALIC;
			} else {
				kind = Kind.LINK;
				if (matcher.group(9) != null) {
					while (spanEnd > spanStart && ".,;:!?".indexOf(body.charAt(spanEnd - 1)) >= 0) {
						spanEnd--;
					}
				}
			}
			if (spanEnd > spanStart) {
				spans.add(new Span(spanStart, spanEnd, kind));
			}
			int marker = markerLength(kind);
			if (marker > 0 && end - start >= 2 * marker) {
				scanInline(body, line, offset, start + marker, end - 1, spans);
			}
			at = end;
		}
	}

	public static List<Span> parse(String body) {
		List<Span> spans = new ArrayList<>();
		if (body == null || body.isEmpty()) {
			return spans;
		}
		String[] lines = body.split("\n", -1);
		int offset = 0;
		boolean inPre = false;
		for (String line : lines) {
			String trimmed = line.trim();
			if (trimmed.startsWith("```")) {
				inPre = !inPre;
			} else if (inPre) {
				spans.add(new Span(offset, offset + line.length(), Kind.PRE));
			} else if (line.startsWith(">")) {
				spans.add(new Span(offset, offset + line.length(), Kind.QUOTE));
			} else if (headingLevel(trimmed) > 0) {
				spans.add(new Span(offset, offset + line.length(), Kind.HEADING));
				scanInline(body, line, offset, headingLevel(trimmed) + 1, line.length(), spans);
			} else if (listMarker(trimmed) > 0) {
				spans.add(new Span(offset, offset + line.length(), Kind.LIST));
				scanInline(body, line, offset, line.length() - trimmed.length() + listMarker(trimmed), line.length(), spans);
			} else {
				scanInline(body, line, offset, 0, line.length(), spans);
			}
			offset += line.length() + 1;
		}
		return spans;
	}
}
