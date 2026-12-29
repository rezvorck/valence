package ru.rezvorck.valence.matrix.model;

import ru.rezvorck.valence.json.JsonObject;

public final class Replies {
	private Replies() {}

	public static String repliedTo(JsonObject content) {
		JsonObject relatesTo = content == null ? null : content.objectOr("m.relates_to", null);
		JsonObject inReplyTo = relatesTo == null ? null : relatesTo.objectOr("m.in_reply_to", null);
		return inReplyTo == null ? null : inReplyTo.stringOr("event_id", null);
	}

	public static boolean isReply(JsonObject content) {
		JsonObject relatesTo = content == null ? null : content.objectOr("m.relates_to", null);
		return relatesTo != null && relatesTo.objectOr("m.in_reply_to", null) != null;
	}

	public static String stripFallback(String body) {
		return stripFallback(body, true);
	}

	public static String stripHtmlFallback(String html, String rawBody, boolean reply) {
		if (html == null || !reply || rawBody == null || !rawBody.startsWith("> ")) {
			return html;
		}
		String trimmed = html.trim();
		if (!trimmed.startsWith("<blockquote")) {
			return html;
		}
		int end = trimmed.indexOf("</blockquote>");
		return end < 0 ? html : trimmed.substring(end + "</blockquote>".length()).trim();
	}

	public static String stripFallback(String body, boolean reply) {
		if (!reply || body == null || !body.startsWith("> ")) {
			return body;
		}
		StringBuilder out = new StringBuilder(body.length());
		boolean fallback = true;
		for (String line : body.split("\n")) {
			if (fallback) {
				if (line.startsWith("> ") || line.equals(">")) {
					continue;
				}
				if (line.isEmpty()) {
					continue;
				}
				fallback = false;
			}
			if (out.length() > 0) {
				out.append('\n');
			}
			out.append(line);
		}
		return out.toString();
	}
}
