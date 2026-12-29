package ru.rezvorck.valence.net;

import java.net.IDN;
import java.net.URL;
import java.util.Locale;

public final class ServerName {
	public static final String DEFAULT_HOST = "matrix.org";

	private ServerName() {}

	public static String normalize(String input) {
		String text = input == null ? "" : input.trim();
		if (text.isEmpty()) {
			return DEFAULT_HOST;
		}
		if (text.startsWith("@")) {
			int colon = text.indexOf(':');
			return asciiHost(colon < 0 ? text.substring(1) : text.substring(colon + 1));
		}
		if (text.startsWith("http://") || text.startsWith("https://")) {
			try {
				return hostOf(new URL(text));
			} catch (Exception malformed) {
				text = text.substring(text.indexOf("://") + 3);
			}
		}
		int slash = text.indexOf('/');
		if (slash >= 0) {
			text = text.substring(0, slash);
		}
		return asciiHost(text);
	}

	public static String hostOf(URL url) {
		int port = url.getPort();
		return port >= 0 && port != url.getDefaultPort() ? asciiHost(url.getHost()) + ":" + port : asciiHost(url.getHost());
	}

	public static String asciiHost(String hostAndPort) {
		int colon = hostAndPort.lastIndexOf(':');
		String host = colon >= 0 ? hostAndPort.substring(0, colon) : hostAndPort;
		String ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).toLowerCase(Locale.ROOT);
		return colon >= 0 ? ascii + hostAndPort.substring(colon) : ascii;
	}

	public static boolean isLoopbackOrPrivate(String host) {
		String h = host == null ? "" : host.toLowerCase(Locale.ROOT);
		return h.equals("localhost") || h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.")
				|| h.startsWith("::1") || h.startsWith("fe80:") || h.startsWith("0:0:0:0:0:0:0:1")
				|| (h.startsWith("172.") && isPrivate172(h));
	}

	private static boolean isPrivate172(String host) {
		try {
			int dot = host.indexOf('.', 4);
			int second = Integer.parseInt(dot < 0 ? host.substring(4) : host.substring(4, dot));
			return second >= 16 && second <= 31;
		} catch (NumberFormatException notAnAddress) {
			return false;
		}
	}

	public static String trimSlash(String url) {
		String out = url;
		while (out.endsWith("/")) {
			out = out.substring(0, out.length() - 1);
		}
		return out;
	}

	public static String withoutScheme(String url) {
		return url.replaceFirst("^https?://", "");
	}
}
