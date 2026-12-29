package ru.rezvorck.valence.matrix.model;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class PollEvents {
	private static final String START = "poll.start";
	private static final String RESPONSE = "poll.response";

	private PollEvents() {}

	public static JsonObject start(JsonObject content) {
		return under(content, START);
	}

	public static JsonObject response(JsonObject content) {
		return under(content, RESPONSE);
	}

	public static boolean is(String type, String part) {
		return type != null && (type.equals("m." + part) || type.equals("org.matrix.msc3381." + part));
	}

	public static String text(JsonObject option) {
		String found = text(option, 0);
		return found == null ? "" : found;
	}

	private static String text(JsonObject option, int depth) {
		if (depth > 4) {
			return null;
		}
		Json body = option.get("body");
		if (body != null && body.isString()) {
			return body.asString();
		}
		for (String key : new String[] {"m.text", "org.matrix.msc1767.text"}) {
			Json value = option.get(key);
			if (value == null) {
				continue;
			}

			if (value.isArray()) {
				String first = null;
				boolean plain = false;
				for (Json item : value.asArray().values()) {
					String candidate = null;
					if (item.isString()) {
						candidate = item.asString();
					} else if (item.isObject()) {
						JsonObject object = item.asObject();
						candidate = text(object, depth + 1);
						plain |= "text/plain".equals(object.stringOr("mimetype", ""));
					}
					if (candidate != null && !candidate.isEmpty() && (plain || first == null)) {
						first = candidate;
						if (plain) {
							return first;
						}
					}
				}
				if (first != null) {
					return first;
				}
			} else if (value.isString()) {
				return value.asString();
			} else if (value.isObject()) {
				String candidate = text(value.asObject(), depth + 1);
				if (candidate != null && !candidate.isEmpty()) {
					return candidate;
				}
			}
		}
		return null;
	}

	private static JsonObject under(JsonObject content, String part) {
		JsonObject stable = content.objectOr("m." + part, null);
		return stable != null ? stable : content.objectOr("org.matrix.msc3381." + part, Json.object());
	}
}
