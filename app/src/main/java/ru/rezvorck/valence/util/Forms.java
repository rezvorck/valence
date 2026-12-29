package ru.rezvorck.valence.util;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Forms {
	private Forms() {}

	public static final String CONTENT_TYPE = "application/x-www-form-urlencoded";

	public static String encode(Map<String, String> fields) {
		StringBuilder out = new StringBuilder();
		for (Map.Entry<String, String> field : fields.entrySet()) {
			if (field.getValue() == null) {
				continue;
			}
			if (out.length() > 0) {
				out.append('&');
			}
			out.append(encodeValue(field.getKey())).append('=').append(encodeValue(field.getValue()));
		}
		return out.toString();
	}

	public static Map<String, String> fields(String... keyValues) {
		Map<String, String> fields = new LinkedHashMap<>();
		for (int i = 0; i + 1 < keyValues.length; i += 2) {
			fields.put(keyValues[i], keyValues[i + 1]);
		}
		return fields;
	}

	public static Map<String, String> parse(String query) {
		Map<String, String> fields = new LinkedHashMap<>();
		if (query == null || query.isEmpty()) {
			return fields;
		}
		for (String pair : query.split("&")) {
			int equals = pair.indexOf('=');
			String key = equals < 0 ? pair : pair.substring(0, equals);
			String value = equals < 0 ? "" : pair.substring(equals + 1);
			fields.put(decodeValue(key), decodeValue(value));
		}
		return fields;
	}

	public static String decodeComponent(String value) {
		return java.net.URLDecoder.decode(value.replace("+", "%2B"), java.nio.charset.StandardCharsets.UTF_8);
	}

	public static String encodeComponent(String value) {
		return encodeValue(value);
	}

	private static String encodeValue(String value) {
		try {
			return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
		} catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}

	private static String decodeValue(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8.name());
		} catch (UnsupportedEncodingException e) {
			throw new IllegalStateException(e);
		}
	}
}
