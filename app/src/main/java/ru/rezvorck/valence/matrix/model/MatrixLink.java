package ru.rezvorck.valence.matrix.model;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;

public final class MatrixLink {
	public enum Kind { ROOM, USER, UNKNOWN }

	public record Link(Kind kind, String id, String eventId, List<String> vias) {
		public boolean isRoom() {
			return kind == Kind.ROOM;
		}
	}

	private static final Link UNKNOWN = new Link(Kind.UNKNOWN, null, null, List.of());

	private MatrixLink() {}

	public static Link parse(String text) {
		if (text == null) {
			return UNKNOWN;
		}
		String link = text.trim();
		if (link.isEmpty()) {
			return UNKNOWN;
		}
		String lower = link.toLowerCase(java.util.Locale.ROOT);
		if (lower.startsWith("https://matrix.to/") || lower.startsWith("http://matrix.to/")) {
			return parseFragment(fragment(link), false);
		}
		if (lower.startsWith("matrix:")) {
			return parseFragment(link.substring("matrix:".length()), true);
		}

		if (link.startsWith("#") || link.startsWith("!") || link.startsWith("@")) {
			return identify(link, null, List.of());
		}
		return UNKNOWN;
	}

	private static String fragment(String url) {
		int hash = url.indexOf('#');
		String fragment = hash < 0 ? "" : url.substring(hash + 1);
		return fragment.startsWith("/") ? fragment.substring(1) : fragment;
	}

	private static Link parseFragment(String body, boolean scheme) {
		int question = body.indexOf('?');
		String query = question < 0 ? "" : body.substring(question + 1);
		String path = question < 0 ? body : body.substring(0, question);
		List<String> vias = vias(query);
		String[] parts = path.split("/");
		if (parts.length == 0 || parts[0].isEmpty()) {
			return UNKNOWN;
		}
		String first = decode(parts[0]);
		String event = parts.length > 1 && !parts[1].isEmpty() ? decode(parts[1]) : null;
		if (scheme) {
			switch (first) {
				case "r", "roomid" -> {
					if (parts.length < 2 || parts[1].isEmpty()) {
						return UNKNOWN;
					}

					boolean withEvent = parts.length > 3 && "e".equals(parts[2]) && !parts[3].isEmpty();
					return identify(("r".equals(first) ? "#" : "!") + decode(parts[1]), withEvent ? decode(parts[3]) : null, vias);
				}
				case "u", "user" -> {
					if (parts.length < 2 || parts[1].isEmpty()) {
						return UNKNOWN;
					}
					return identify("@" + decode(parts[1]), null, vias);
				}
				default -> {
					return UNKNOWN;
				}
			}
		}
		if ("room".equals(first) || "user".equals(first)) {
			if (parts.length < 3 || parts[1].isEmpty() || parts[2].isEmpty()) {
				return UNKNOWN;
			}
			String id = ("room".equals(first) ? "!" : "@") + decode(parts[2]) + ":" + decode(parts[1]);
			return identify(id, parts.length > 3 && !parts[3].isEmpty() ? decode(parts[3]) : null, vias);
		}
		return identify(first, event, vias);
	}

	private static Link identify(String id, String event, List<String> vias) {
		if (id == null || id.isEmpty() || id.length() < 2) {
			return UNKNOWN;
		}
		char sigil = id.charAt(0);
		if (sigil == '#' || sigil == '!') {
			return new Link(Kind.ROOM, id, event != null && event.startsWith("$") ? event : null, vias);
		}
		if (sigil == '@' && id.indexOf(':') > 1) {
			return new Link(Kind.USER, id, null, List.of());
		}
		return UNKNOWN;
	}

	private static List<String> vias(String query) {
		List<String> out = new ArrayList<>();
		for (String pair : query.split("&")) {
			int equal = pair.indexOf('=');
			if (equal > 0 && "via".equals(pair.substring(0, equal))) {
				String via = decode(pair.substring(equal + 1));
				if (!via.isEmpty() && !out.contains(via)) {
					out.add(via);
				}
			}
		}
		return List.copyOf(out);
	}

	private static String decode(String value) {
		try {
			return URLDecoder.decode(value, "UTF-8");
		} catch (IllegalArgumentException | UnsupportedEncodingException e) {
			return value;
		}
	}
}
