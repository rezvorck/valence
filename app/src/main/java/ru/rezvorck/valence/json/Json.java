package ru.rezvorck.valence.json;

import java.io.IOException;
import java.io.Reader;
import java.util.Objects;

public class Json {
	public static final Json NULL = new Json(null);

	private final Object value;

	protected Json(Object value) {
		this.value = value;
	}

	public static Json of(String value) {
		return value == null ? NULL : new Json(value);
	}

	public static Json of(long value) {
		return new Json(value);
	}

	public static Json of(double value) {
		return new Json(value);
	}

	public static Json of(boolean value) {
		return new Json(value);
	}

	public static JsonObject object() {
		return new JsonObject();
	}

	public static JsonArray array() {
		return new JsonArray();
	}

	public static Json parse(String text) {
		return new JsonParser(text).parseDocument();
	}

	public static Json parse(Reader reader) throws IOException {
		StringBuilder out = new StringBuilder();
		char[] buffer = new char[8192];
		int read;
		while ((read = reader.read(buffer)) != -1) {
			out.append(buffer, 0, read);
		}
		return parse(out.toString());
	}

	public boolean isNull() {
		return !isContainer() && value == null;
	}

	public boolean isContainer() {
		return this instanceof JsonObject || this instanceof JsonArray;
	}

	public boolean isString() {
		return value instanceof String;
	}

	public boolean isNumber() {
		return value instanceof Long || value instanceof Double;
	}

	public boolean isBoolean() {
		return value instanceof Boolean;
	}

	public boolean isObject() {
		return this instanceof JsonObject;
	}

	public boolean isArray() {
		return this instanceof JsonArray;
	}

	public String asString() {
		if (value instanceof String string) {
			return string;
		}
		throw type("string");
	}

	public long asLong() {
		if (value instanceof Long || value instanceof Double) {
			return ((Number) value).longValue();
		}
		throw type("number");
	}

	public double asDouble() {
		if (value instanceof Number number) {
			return number.doubleValue();
		}
		throw type("number");
	}

	public boolean asBoolean() {
		if (value instanceof Boolean bool) {
			return bool;
		}
		throw type("boolean");
	}

	public JsonObject asObject() {
		if (this instanceof JsonObject object) {
			return object;
		}
		throw type("object");
	}

	public JsonArray asArray() {
		if (this instanceof JsonArray array) {
			return array;
		}
		throw type("array");
	}

	protected Object value() {
		return value;
	}

	private IllegalStateException type(String expected) {
		return new IllegalStateException("JSON value is " + typeName() + ", not " + expected);
	}

	private String typeName() {
		if (this instanceof JsonObject) {
			return "an object";
		}
		if (this instanceof JsonArray) {
			return "an array";
		}
		if (value == null) {
			return "null";
		}
		if (value instanceof String) {
			return "a string";
		}
		if (value instanceof Boolean) {
			return "a boolean";
		}
		return "a number";
	}

	public String write() {
		return JsonWriter.write(this);
	}

	@Override
	public String toString() {
		return write();
	}

	@Override
	public boolean equals(Object other) {
		if (this == other) {
			return true;
		}
		if (other == null || getClass() != other.getClass()) {
			return false;
		}
		if (isContainer()) {
			return write().equals(((Json) other).write());
		}
		return Objects.equals(value, ((Json) other).value());
	}

	@Override
	public int hashCode() {
		return isContainer() ? write().hashCode() : Objects.hashCode(value);
	}
}
