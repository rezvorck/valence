package ru.rezvorck.valence.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class JsonArray extends Json {
	private final List<Json> items = new ArrayList<>();

	JsonArray() {
		super(null);
	}

	public JsonArray add(Json value) {
		items.add(value == null ? NULL : value);
		return this;
	}

	public JsonArray add(String value) {
		return add(of(value));
	}

	public JsonArray add(long value) {
		return add(of(value));
	}

	public JsonArray add(boolean value) {
		return add(of(value));
	}

	public int size() {
		return items.size();
	}

	public Json get(int index) {
		return items.get(index);
	}

	public List<Json> values() {
		return Collections.unmodifiableList(items);
	}

	public List<String> strings() {
		List<String> out = new ArrayList<>(items.size());
		for (Json item : items) {
			out.add(item.asString());
		}
		return out;
	}
}
