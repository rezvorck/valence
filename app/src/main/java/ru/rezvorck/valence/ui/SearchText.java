package ru.rezvorck.valence.ui;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class SearchText {
	private static final Map<String, String> CACHE = new HashMap<>();

	private SearchText() {}

	public static String normalize(String query) {
		return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
	}

	public static boolean matches(String body, String needle) {
		return !needle.isEmpty() && body.toLowerCase(Locale.ROOT).contains(needle);
	}

	public static String shown(String content) {
		String body = body(content);
		int at = 0;
		while (body.startsWith("> ", at)) {
			int end = body.indexOf('\n', at);
			if (end < 0) {
				return "";
			}
			at = end + 1;
		}
		return body.substring(at).trim();
	}

	public static Map<String, String> latestEdits(Iterable<ru.rezvorck.valence.data.EventEntity> events) {
		Map<String, String> edits = new HashMap<>();
		for (ru.rezvorck.valence.data.EventEntity event : events) {
			if (!"m.room.message".equals(event.type) || event.redacted || event.content == null) {
				continue;
			}
			try {
				JsonObject json = Json.parse(event.content).asObject();
				JsonObject relation = json.objectOr("m.relates_to", Json.object());
				JsonObject fresh = json.objectOr("m.new_content", null);
				if ("m.replace".equals(relation.stringOr("rel_type", "")) && fresh != null) {
					edits.put(relation.stringOr("event_id", ""), fresh.write());
				}
			} catch (JsonParseException | IllegalStateException e) {
			}
		}
		return edits;
	}

	public static String effective(ru.rezvorck.valence.data.EventEntity event, Map<String, String> edits) {
		String edited = event.eventId == null ? null : edits.get(event.eventId);
		return edited != null ? edited : event.content;
	}

	public static String body(String content) {
		if (content == null) {
			return "";
		}
		String body;
		synchronized (CACHE) {
			body = CACHE.get(content);
		}
		if (body != null) {
			return body;
		}
		try {
			body = Json.parse(content).asObject().stringOr("body", "");
		} catch (JsonParseException | IllegalStateException e) {
			body = "";
		}
		synchronized (CACHE) {
			if (CACHE.size() > 5000) {
				CACHE.clear();
			}
			CACHE.put(content, body);
		}
		return body;
	}
}
