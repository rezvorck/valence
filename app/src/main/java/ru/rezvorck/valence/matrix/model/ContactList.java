package ru.rezvorck.valence.matrix.model;

import java.util.LinkedHashSet;
import java.util.Set;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class ContactList {
	public static final String TYPE = "ru.rezvorck.valence.contacts";
	private static final String KEY = "contacts";

	private ContactList() {}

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
		JsonObject contacts = content == null ? null : content.objectOr(KEY, null);
		if (contacts != null) {
			users.addAll(contacts.keys());
		}
		return users;
	}

	public static JsonObject with(JsonObject content, String userId, boolean added) {
		JsonObject updated = Json.object();
		JsonObject users = Json.object();
		if (content != null) {
			for (String key : content.keys()) {
				if (!KEY.equals(key)) {
					updated.put(key, content.get(key));
				}
			}
			JsonObject current = content.objectOr(KEY, null);
			if (current != null) {
				for (String key : current.keys()) {
					if (!key.equals(userId) || added) {
						users.put(key, current.get(key));
					}
				}
			}
		}
		if (added) {
			users.put(userId, Json.object().put("added", System.currentTimeMillis()));
		}
		updated.put(KEY, users);
		return updated;
	}
}
