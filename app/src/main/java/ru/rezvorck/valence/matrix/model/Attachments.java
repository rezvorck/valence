package ru.rezvorck.valence.matrix.model;

public final class Attachments {
	private Attachments() {}

	public static String caption(String msgtype, String body, String filename) {
		if (body == null || body.isBlank() || "m.text".equals(msgtype) || "m.emote".equals(msgtype) || "m.notice".equals(msgtype)) {
			return null;
		}
		if (filename != null) {
			return body.equals(filename) ? null : body;
		}

		return looksLikeFileName(body) ? null : body;
	}

	public static boolean looksLikeFileName(String text) {
		if (text == null) {
			return false;
		}
		int length = text.length();
		int dot = text.lastIndexOf('.');
		int extension = length - dot - 1;
		if (dot <= 0 || extension < 2 || extension > 5) {
			return false;
		}
		for (int i = 0; i < length; i++) {
			char c = text.charAt(i);
			if (i > dot) {
				if (!asciiLetterOrDigit(c)) {
					return false;
				}
			} else if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '.' || c == '_' || c == '(' || c == ')' || c == '-')) {
				return false;
			}
		}
		return true;
	}

	private static boolean asciiLetterOrDigit(char c) {
		return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9';
	}
}
