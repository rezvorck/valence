package ru.rezvorck.valence.json;

final class JsonParser {
	private static final int MAX_DEPTH = 256;

	private final String text;
	private int pos;

	JsonParser(String text) {
		this.text = text;
	}

	Json parseDocument() {
		Json value = parseValue(0);
		skipWhitespace();
		if (pos != text.length()) {
			throw error("unexpected trailing characters");
		}
		return value;
	}

	private Json parseValue(int depth) {
		if (depth > MAX_DEPTH) {
			throw error("nesting deeper than " + MAX_DEPTH);
		}
		skipWhitespace();
		if (pos >= text.length()) {
			throw error("unexpected end of input");
		}
		char c = text.charAt(pos);
		switch (c) {
			case '{':
				return parseObject(depth);
			case '[':
				return parseArray(depth);
			case '"':
				return Json.of(parseString());
			case 't':
				expect("true");
				return Json.of(true);
			case 'f':
				expect("false");
				return Json.of(false);
			case 'n':
				expect("null");
				return Json.NULL;
			default:
				if (c == '-' || isDigit(c)) {
					return parseNumber();
				}
				throw error("unexpected character '" + c + "'");
		}
	}

	private JsonObject parseObject(int depth) {
		pos++;
		JsonObject object = Json.object();
		skipWhitespace();
		if (peek() == '}') {
			pos++;
			return object;
		}
		while (true) {
			skipWhitespace();
			if (peek() != '"') {
				throw error("expected a string key");
			}
			String key = parseString();
			skipWhitespace();
			if (peek() != ':') {
				throw error("expected ':'");
			}
			pos++;
			object.put(key, parseValue(depth + 1));
			skipWhitespace();
			char c = peek();
			if (c == ',') {
				pos++;
				continue;
			}
			if (c == '}') {
				pos++;
				return object;
			}
			throw error("expected ',' or '}'");
		}
	}

	private JsonArray parseArray(int depth) {
		pos++;
		JsonArray array = Json.array();
		skipWhitespace();
		if (peek() == ']') {
			pos++;
			return array;
		}
		while (true) {
			array.add(parseValue(depth + 1));
			skipWhitespace();
			char c = peek();
			if (c == ',') {
				pos++;
				continue;
			}
			if (c == ']') {
				pos++;
				return array;
			}
			throw error("expected ',' or ']'");
		}
	}

	private String parseString() {
		pos++;
		StringBuilder out = new StringBuilder();
		while (true) {
			if (pos >= text.length()) {
				throw error("unterminated string");
			}
			char c = text.charAt(pos++);
			if (c == '"') {
				return out.toString();
			}
			if (c == '\\') {
				if (pos >= text.length()) {
					throw error("unterminated escape");
				}
				char escape = text.charAt(pos++);
				switch (escape) {
					case '"' -> out.append('"');
					case '\\' -> out.append('\\');
					case '/' -> out.append('/');
					case 'b' -> out.append('\b');
					case 'f' -> out.append('\f');
					case 'n' -> out.append('\n');
					case 'r' -> out.append('\r');
					case 't' -> out.append('\t');
					case 'u' -> out.append(parseUnicodeEscape());
					default -> throw error("invalid escape '\\" + escape + "'");
				}
			} else if (c < 0x20) {
				throw error("unescaped control character in a string");
			} else {
				out.append(c);
			}
		}
	}

	private char parseUnicodeEscape() {
		if (pos + 4 > text.length()) {
			throw error("truncated \\u escape");
		}
		int code = 0;
		for (int i = 0; i < 4; i++) {
			int digit = Character.digit(text.charAt(pos++), 16);
			if (digit < 0) {
				throw error("invalid \\u escape");
			}
			code = (code << 4) | digit;
		}
		return (char) code;
	}

	private Json parseNumber() {
		int start = pos;
		if (peek() == '-') {
			pos++;
		}
		if (!isDigit(peek())) {
			throw error("expected a digit");
		}
		if (peek() == '0' && isDigit(charAt(pos + 1))) {
			throw error("leading zeros are not allowed");
		}
		while (isDigit(peek())) {
			pos++;
		}
		boolean integral = true;
		if (peek() == '.') {
			integral = false;
			pos++;
			if (!isDigit(peek())) {
				throw error("expected a digit after '.'");
			}
			while (isDigit(peek())) {
				pos++;
			}
		}
		if (peek() == 'e' || peek() == 'E') {
			integral = false;
			pos++;
			if (peek() == '+' || peek() == '-') {
				pos++;
			}
			if (!isDigit(peek())) {
				throw error("expected a digit in the exponent");
			}
			while (isDigit(peek())) {
				pos++;
			}
		}
		String literal = text.substring(start, pos);
		if (integral) {
			try {
				return Json.of(Long.parseLong(literal));
			} catch (NumberFormatException overflow) {
			}
		}
		return Json.of(Double.parseDouble(literal));
	}

	private void expect(String literal) {
		if (!text.startsWith(literal, pos)) {
			throw error("invalid literal");
		}
		pos += literal.length();
	}

	private void skipWhitespace() {
		while (pos < text.length()) {
			char c = text.charAt(pos);
			if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
				pos++;
			} else {
				break;
			}
		}
	}

	private char charAt(int index) {
		return index < text.length() ? text.charAt(index) : '\0';
	}

	private char peek() {
		return charAt(pos);
	}

	private static boolean isDigit(char c) {
		return c >= '0' && c <= '9';
	}

	private JsonParseException error(String message) {
		int line = 1;
		int column = 1;
		for (int i = 0; i < pos && i < text.length(); i++) {
			if (text.charAt(i) == '\n') {
				line++;
				column = 1;
			} else {
				column++;
			}
		}
		return new JsonParseException(message + " at line " + line + ", column " + column);
	}
}
