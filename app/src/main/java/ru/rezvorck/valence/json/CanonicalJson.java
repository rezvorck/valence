package ru.rezvorck.valence.json;

import java.util.ArrayList;
import java.util.List;

public final class CanonicalJson {
	private CanonicalJson() {}

	public static String write(Json value) {
		StringBuilder out = new StringBuilder();
		write(out, value);
		return out.toString();
	}

	public static String forSignature(JsonObject object) {
		JsonObject copy = Json.object();
		for (String key : object.keys()) {
			if (!"signatures".equals(key) && !"unsigned".equals(key)) {
				copy.put(key, object.get(key));
			}
		}
		return write(copy);
	}

	private static void write(StringBuilder out, Json value) {
		if (value == null || value.isNull()) {
			out.append("null");
		} else if (value.isBoolean()) {
			out.append(value.asBoolean() ? "true" : "false");
		} else if (value.isNumber()) {
			double number = value.asDouble();
			if (number == Math.rint(number) && !Double.isInfinite(number) && Math.abs(number) < 1e15) {
				out.append((long) number);
			} else {
				out.append(number);
			}
		} else if (value.isString()) {
			string(out, value.asString());
		} else if (value.isObject()) {
			JsonObject object = value.asObject();
			List<String> keys = new ArrayList<>(object.keys());
			keys.sort(null);
			out.append('{');
			boolean first = true;
			for (String key : keys) {
				if (!first) {
					out.append(',');
				}
				first = false;
				string(out, key);
				out.append(':');
				write(out, object.get(key));
			}
			out.append('}');
		} else if (value.isArray()) {
			JsonArray array = value.asArray();
			out.append('[');
			for (int i = 0; i < array.size(); i++) {
				if (i > 0) {
					out.append(',');
				}
				write(out, array.get(i));
			}
			out.append(']');
		} else {
			throw new IllegalStateException("unknown JSON node");
		}
	}

	private static void string(StringBuilder out, String text) {
		out.append('"');
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			switch (c) {
				case '"' -> out.append("\\\"");
				case '\\' -> out.append("\\\\");
				case '\n' -> out.append("\\n");
				case '\r' -> out.append("\\r");
				case '\t' -> out.append("\\t");
				case '\b' -> out.append("\\b");
				case '\f' -> out.append("\\f");
				default -> {
					if (c < 0x20) {
						out.append(String.format("\\u%04x", (int) c));
					} else {
						out.append(c);
					}
				}
			}
		}
		out.append('"');
	}
}
