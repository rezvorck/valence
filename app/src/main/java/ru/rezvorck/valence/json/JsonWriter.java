package ru.rezvorck.valence.json;

import java.math.BigDecimal;

final class JsonWriter {
	private JsonWriter() {}

	static String write(Json json) {
		StringBuilder out = new StringBuilder();
		writeTo(json, out);
		return out.toString();
	}

	private static void writeTo(Json json, StringBuilder out) {
		if (json == null || json.isNull()) {
			out.append("null");
		} else if (json instanceof JsonObject object) {
			out.append('{');
			boolean first = true;
			for (String key : object.keys()) {
				if (!first) {
					out.append(',');
				}
				first = false;
				quote(key, out);
				out.append(':');
				writeTo(object.get(key), out);
			}
			out.append('}');
		} else if (json instanceof JsonArray array) {
			out.append('[');
			boolean first = true;
			for (Json item : array.values()) {
				if (!first) {
					out.append(',');
				}
				first = false;
				writeTo(item, out);
			}
			out.append(']');
		} else {
			Object value = json.value();
			if (value instanceof String string) {
				quote(string, out);
			} else if (value instanceof Boolean bool) {
				out.append(bool.booleanValue());
			} else if (value instanceof Long number) {
				out.append(number.longValue());
			} else if (value instanceof Double number) {
				double d = number.doubleValue();
				if (Double.isNaN(d) || Double.isInfinite(d)) {
					throw new IllegalArgumentException("NaN and infinity are not JSON numbers");
				}
				out.append(new BigDecimal(Double.toString(d)).toPlainString());
			} else {
				throw new IllegalStateException("unexpected JSON value " + value);
			}
		}
	}

	private static void quote(String string, StringBuilder out) {
		out.append('"');
		for (int i = 0; i < string.length(); i++) {
			char c = string.charAt(i);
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
						out.append("\\u").append(String.format("%04x", (int) c));
					} else {
						out.append(c);
					}
				}
			}
		}
		out.append('"');
	}
}
