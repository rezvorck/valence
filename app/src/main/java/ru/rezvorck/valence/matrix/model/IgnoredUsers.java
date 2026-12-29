package ru.rezvorck.valence.matrix.model;

import java.util.LinkedHashSet;
import java.util.Set;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class IgnoredUsers {
	public static final String TYPE = "m.ignored_user_list";

	private IgnoredUsers() {}

	public static Set<String> parse(String contentJson) {
		if (contentJson == null) {
			return new LinkedHashSet<>();
		}
		try {
			return of(Json.parse(contentJson).asObject());
		} catch (ru.rezvorck.valence.json.JsonParseException | IllegalStateException e) {
			return new LinkedHashSet<>();
		}
	}

	public static Set<String> of(JsonObject content) {
		Set<String> users = new LinkedHashSet<>();
		JsonObject ignored = content == null ? null : content.objectOr("ignored_users", null);
		if (ignored != null) {
			users.addAll(ignored.keys());
		}
		return users;
	}

	public static JsonObject with(JsonObject content, String userId, boolean ignored) {
		JsonObject updated = Json.object();
		JsonObject users = Json.object();
		if (content != null) {
			for (String key : content.keys()) {
				if (!"ignored_users".equals(key)) {
					updated.put(key, content.get(key));
				}
			}
			JsonObject current = content.objectOr("ignored_users", null);
			if (current != null) {
				for (String key : current.keys()) {
					if (!key.equals(userId) || ignored) {
						users.put(key, current.get(key));
					}
				}
			}
		}
		if (ignored) {
			users.put(userId, Json.object());
		}
		updated.put("ignored_users", users);
		return updated;
	}
}
