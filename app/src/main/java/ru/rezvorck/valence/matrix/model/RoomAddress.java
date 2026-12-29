package ru.rezvorck.valence.matrix.model;

import java.util.Locale;

public final class RoomAddress {
	private RoomAddress() {}

	public static String suggest(String name) {
		StringBuilder out = new StringBuilder();
		for (char c : name == null ? new char[0] : name.toLowerCase(Locale.ROOT).toCharArray()) {
			if (c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '_') {
				out.append(c);
			} else if (out.length() > 0 && out.charAt(out.length() - 1) != '-') {
				out.append('-');
			}
		}
		int from = 0;
		int to = out.length();
		while (from < to && (out.charAt(from) == '-' || out.charAt(from) == '.')) {
			from++;
		}
		while (to > from && (out.charAt(to - 1) == '-' || out.charAt(to - 1) == '.')) {
			to--;
		}
		String local = out.substring(from, Math.min(to, from + 64));
		return local.equals("-") || local.equals(".") ? "" : local;
	}

	public static String whole(String local, String selfUserId) {
		int colon = selfUserId == null ? -1 : selfUserId.indexOf(':');
		return "#" + local + ":" + (colon < 0 ? "matrix.org" : selfUserId.substring(colon + 1));
	}
}
