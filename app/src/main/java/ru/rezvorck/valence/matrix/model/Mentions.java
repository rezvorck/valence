package ru.rezvorck.valence.matrix.model;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.rezvorck.valence.json.JsonObject;

public final class Mentions {
	public static final Pattern USER_PATTERN = Pattern.compile("(?<![A-Za-z0-9_@./:=+%-])@[A-Za-z0-9._=+/-]+:[A-Za-z0-9.-]+(?::\\d+)?(?![A-Za-z0-9.-])");

	public static final Pattern ROOM_PATTERN = Pattern.compile("(?<![A-Za-z0-9_@])@room(?![A-Za-z0-9_])");

	private static final Pattern LINK = Pattern.compile("https://matrix\\.to/#/(?:@|%40)([^\\s\"<>&]+)");

	private Mentions() {}

	public static Set<String> users(String text) {
		Set<String> users = new LinkedHashSet<>();
		if (text == null) {
			return users;
		}
		Matcher matcher = USER_PATTERN.matcher(text);
		while (matcher.find()) {
			users.add(matcher.group());
		}
		return users;
	}

	public static boolean room(String text) {
		return text != null && ROOM_PATTERN.matcher(text).find();
	}

	public static Set<String> linked(String html) {
		Set<String> users = new LinkedHashSet<>();
		if (html == null) {
			return users;
		}
		Matcher matcher = LINK.matcher(html);
		while (matcher.find()) {
			users.add(decode(matcher.group(1)));
		}
		return users;
	}

	public static String userOfLink(String href) {
		if (href == null) {
			return null;
		}
		Matcher matcher = LINK.matcher(href);
		return matcher.matches() ? decode(matcher.group(1)) : null;
	}

	public static boolean mentionsUser(JsonObject content, String userId, String displayName) {
		if (content == null || userId == null) {
			return false;
		}
		if (of(content).contains(userId)) {
			return true;
		}
		String body = content.stringOr("body", "");
		if (users(body).contains(userId) || (displayName != null && !displayName.isBlank() && containsName(body, displayName))) {
			return true;
		}
		return linked(content.stringOr("formatted_body", null)).contains(userId);
	}

	private static boolean containsName(String text, String name) {
		String trimmed = name.trim();
		if (trimmed.matches(".*\\s.*")) {
			return text.toLowerCase(java.util.Locale.ROOT).contains(trimmed.toLowerCase(java.util.Locale.ROOT));
		}
		for (String piece : text.split("\\s+")) {
			if (piece.replaceAll("^\\p{Punct}+", "").replaceAll("[\\p{Punct}]+$", "").equalsIgnoreCase(trimmed)) {
				return true;
			}
		}
		return false;
	}

	private static final Pattern MARKDOWN_LINK = Pattern.compile("\\[([^\\]\\[]+)]\\([^\\s)]+\\)");

	public static String labels(String body) {
		return body == null ? null : MARKDOWN_LINK.matcher(body).replaceAll("$1");
	}

	public static Set<String> of(JsonObject content) {
		Set<String> users = new LinkedHashSet<>();
		JsonObject mentions = content == null ? null : content.objectOr("m.mentions", null);
		if (mentions == null) {
			return users;
		}
		ru.rezvorck.valence.json.JsonArray ids = mentions.arrayOr("user_ids", null);
		if (ids != null) {
			for (ru.rezvorck.valence.json.Json id : ids.values()) {
				if (id.isString()) {
					users.add(id.asString());
				}
			}
		}
		String single = mentions.stringOr("user_id", null);
		if (single != null) {
			users.add(single);
		}
		return users;
	}

	public static boolean roomFlag(JsonObject content) {
		JsonObject mentions = content == null ? null : content.objectOr("m.mentions", null);
		return mentions != null && mentions.boolOr("room", false);
	}

	public static String link(String html, Set<String> users, boolean room) {
		if (html == null || (users.isEmpty() && !room)) {
			return html;
		}
		StringBuilder out = new StringBuilder(html.length() + 64);
		int copied = 0;
		boolean inAnchor = false;
		Matcher tag = Pattern.compile("<[^>]*>").matcher(html);
		while (tag.find()) {
			String piece = html.substring(copied, tag.start());
			out.append(inAnchor ? piece : linkText(piece, users, room)).append(tag.group());
			copied = tag.end();
			String name = tag.group().toLowerCase(java.util.Locale.ROOT);
			if (name.startsWith("<a ") || name.startsWith("<a>")) {
				inAnchor = true;
			} else if (name.startsWith("</a")) {
				inAnchor = false;
			}
		}
		out.append(inAnchor ? html.substring(copied) : linkText(html.substring(copied), users, room));
		return out.toString();
	}

	private static String linkText(String piece, Set<String> users, boolean room) {
		StringBuilder out = new StringBuilder();
		Matcher matcher = USER_PATTERN.matcher(piece);
		int copied = 0;
		while (matcher.find()) {
			String id = matcher.group();
			boolean known = false;
			for (String user : users) {
				known |= user.equals(id) || user.equals(decode(id));
			}
			if (!known) {
				continue;
			}
			out.append(piece, copied, matcher.start()).append("<a href=\"https://matrix.to/#/").append(id).append("\">").append(id).append("</a>");
			copied = matcher.end();
		}
		out.append(piece, copied, piece.length());
		if (room) {
			return ROOM_PATTERN.matcher(out).replaceAll("<a href=\"https://matrix.to/#/@room\">@room</a>");
		}
		return out.toString();
	}

	private static String decode(String id) {
		return "@" + id.replace("%40", "@").replace("%3A", ":");
	}
}
