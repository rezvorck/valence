package ru.rezvorck.valence.markdown;

import java.util.List;

public final class MarkdownHtml {
	public static final String FORMAT = "org.matrix.custom.html";

	private MarkdownHtml() {}

	public static boolean formatted(String body) {
		return !Markdown.parse(body).isEmpty();
	}

	public static String toHtml(String body) {
		if (body == null || body.isEmpty()) {
			return "";
		}
		StringBuilder out = new StringBuilder();
		StringBuilder pre = null;
		boolean quoted = false;
		String list = null;
		int offset = 0;
		for (String line : body.split("\n", -1)) {
			String trimmed = line.trim();
			boolean fence = trimmed.startsWith("```");
			boolean quoteLine = pre == null && !fence && line.startsWith(">");
			int heading = pre == null && !fence && !quoteLine ? Markdown.headingLevel(trimmed) : 0;
			int marker = pre == null && !fence && !quoteLine && heading == 0 ? Markdown.listMarker(trimmed) : 0;
			if (quoted && !quoteLine) {
				out.append("</blockquote>");
				quoted = false;
			}
			if (list != null && marker == 0) {
				out.append("</").append(list).append('>');
				list = null;
			}
			if (fence) {
				if (pre == null) {
					pre = new StringBuilder();
				} else {
					out.append("<pre><code>").append(escape(stripTrailing(pre))).append("</code></pre>");
					pre = null;
				}
			} else if (pre != null) {
				pre.append(line).append('\n');
			} else if (quoteLine) {
				if (!quoted) {
					out.append("<blockquote>");
					quoted = true;
				}
				int content = line.startsWith("> ") ? 2 : 1;
				out.append(inline(body, offset + content, offset + line.length())).append("<br>");
			} else if (heading > 0) {
				int lead = line.length() - trimmed.length();
				out.append("<h").append(heading).append('>');
				out.append(inline(body, offset + lead + heading + 1, offset + line.length()));
				out.append("</h").append(heading).append('>');
			} else if (marker > 0) {
				boolean ordered = Character.isDigit(trimmed.charAt(0));
				String type = ordered ? "ol" : "ul";
				if (list == null || !list.equals(type)) {
					if (list != null) {
						out.append("</").append(list).append('>');
					}
					if (ordered) {
						int number = Integer.parseInt(trimmed.substring(0, trimmed.indexOf('.')));
						out.append("<ol").append(number != 1 ? " start=\"" + number + "\"" : "").append('>');
					} else {
						out.append("<ul>");
					}
					list = type;
				}
				int lead = line.length() - trimmed.length();
				out.append("<li>").append(inline(body, offset + lead + marker, offset + line.length())).append("</li>");
			} else {
				if (!line.isEmpty()) {
					out.append(inline(body, offset, offset + line.length()));
				}
				out.append("<br>");
			}
			offset += line.length() + 1;
		}
		if (pre != null) {
			out.append("<pre><code>").append(escape(stripTrailing(pre))).append("</code></pre>");
			pre = null;
		}
		if (quoted) {
			out.append("</blockquote>");
		}
		if (list != null) {
			out.append("</").append(list).append('>');
		}
		String html = out.toString();
		while (html.endsWith("<br>")) {
			html = html.substring(0, html.length() - 4);
		}
		return html;
	}

	private static String inline(String body, int from, int to) {
		return inline(body, from, to, Markdown.parse(body));
	}

	private static String inline(String body, int from, int to, List<Markdown.Span> spans) {
		StringBuilder out = new StringBuilder();
		int copied = from;
		for (Markdown.Span span : Markdown.direct(spans, from, to)) {
			if (span.end() <= from || span.start() >= to || span.kind() == Markdown.Kind.PRE || span.kind() == Markdown.Kind.QUOTE
					|| span.kind() == Markdown.Kind.LIST || span.kind() == Markdown.Kind.HEADING) {
				continue;
			}
			int start = span.start();
			int end = span.end();
			if (start > copied) {
				out.append(escape(body.substring(copied, start)));
			}
			int marker = marker(span.kind());
			String inner = span.kind() == Markdown.Kind.LINK ? link(body.substring(start, end))
					: inline(body, start + marker, end - marker, spans);
			out.append(switch (span.kind()) {
				case BOLD -> "<strong>" + inner + "</strong>";
				case ITALIC -> "<em>" + inner + "</em>";
				case STRIKE -> "<del>" + inner + "</del>";
				case CODE -> "<code>" + inner + "</code>";
				case SPOILER -> "<span data-mx-spoiler>" + inner + "</span>";
				case UNDERLINE -> "<u>" + inner + "</u>";
				case LINK -> inner;
				default -> escape(body.substring(start, end));
			});
			copied = end;
		}
		if (to > copied) {
			out.append(escape(body.substring(copied, to)));
		}
		return out.toString();
	}

	private static String link(String raw) {
		if (!raw.startsWith("[")) {
			return "<a href=\"" + raw + "\">" + escape(raw) + "</a>";
		}
		int close = raw.indexOf("](");
		if (close < 0) {
			return escape(raw);
		}
		String url = raw.substring(close + 2, raw.length() - 1);
		boolean angled = url.startsWith("<") && url.endsWith(">");
		if (angled) {
			url = url.substring(1, url.length() - 1);
		}
		return "<a href=\"" + url + "\">" + escape(raw.substring(1, close)) + "</a>";
	}

	private static int marker(Markdown.Kind kind) {
		return switch (kind) {
			case BOLD, UNDERLINE, STRIKE, SPOILER -> 2;
			case ITALIC, CODE -> 1;
			default -> 0;
		};
	}

	public static String escape(String text) {
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	private static String stripTrailing(StringBuilder text) {
		int end = text.length();
		while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == ' ')) {
			end--;
		}
		return text.substring(0, end);
	}
}
