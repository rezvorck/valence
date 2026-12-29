package ru.rezvorck.valence.json;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

public final class JsonObject extends Json {
	private final Map<String, Json> members = new LinkedHashMap<>();

	JsonObject() {
		super(null);
	}

	public JsonObject put(String key, Json value) {
		members.put(key, value == null ? NULL : value);
		return this;
	}

	public JsonObject put(String key, String value) {
		return put(key, of(value));
	}

	public JsonObject put(String key, long value) {
		return put(key, of(value));
	}

	public JsonObject put(String key, double value) {
		return put(key, of(value));
	}

	public JsonObject put(String key, boolean value) {
		return put(key, of(value));
	}
	public JsonObject putAll(JsonObject other) {
		for (String key : other.keys()) {
			members.put(key, other.get(key));
		}
		return this;
	}

	public boolean has(String key) {
		return members.containsKey(key);
	}

	public Json get(String key) {
		return members.get(key);
	}

	public int size() {
		return members.size();
	}

	public Set<String> keys() {
		return Collections.unmodifiableSet(members.keySet());
	}

	public Collection<Json> values() {
		return Collections.unmodifiableCollection(members.values());
	}

	public String string(String key) {
		return require(key).asString();
	}

	public String stringOr(String key, String fallback) {
		Json value = members.get(key);
		return value != null && value.isString() ? value.asString() : fallback;
	}

	public Long longOr(String key, Long fallback) {
		Json value = members.get(key);
		if (value == null || !value.isNumber()) {
			return fallback;
		}
		return value.asLong();
	}

	public boolean boolOr(String key, boolean fallback) {
		Json value = members.get(key);
		return value != null && value.isBoolean() ? value.asBoolean() : fallback;
	}

	public JsonObject objectOr(String key, JsonObject fallback) {
		Json value = members.get(key);
		return value != null && value.isObject() ? value.asObject() : fallback;
	}

	public JsonArray arrayOr(String key, JsonArray fallback) {
		Json value = members.get(key);
		return value != null && value.isArray() ? value.asArray() : fallback;
	}

	private Json require(String key) {
		Json value = members.get(key);
		if (value == null) {
			throw new IllegalStateException("JSON object has no member '" + key + "'");
		}
		return value;
	}
}
