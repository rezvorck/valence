package ru.rezvorck.valence.net;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Collections;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.util.Logger;

public final class Discovery {
	private static final String TAG = "Discovery";
	private static final int WELL_KNOWN_REDIRECTS = 2;

	private final HttpClient http;

	public Discovery(HttpClient http) {
		this.http = http;
	}

	public Homeserver resolve(String input) throws IOException {
		String host = ServerName.normalize(input);
		JsonObject wellKnown = wellKnown(host);
		String baseUrl = baseUrlFrom(wellKnown);
		if (baseUrl == null) {
			baseUrl = "https://" + host;
		}
		baseUrl = validateBaseUrl(baseUrl);
		HttpResponse versions = http.get(baseUrl + "/_matrix/client/versions", Collections.emptyMap());
		if (versions.code() == 404) {
			throw new NotHomeserverException(baseUrl + " does not serve the Matrix client-server API");
		}
		if (!versions.isSuccessful()) {
			throw ApiException.of(versions);
		}
		return new Homeserver(host, baseUrl, authIssuer(baseUrl, wellKnown));
	}

	private JsonObject wellKnown(String host) {
		try {
			HttpResponse response = http.get("https://" + host + "/.well-known/matrix/client", Collections.emptyMap(), WELL_KNOWN_REDIRECTS);
			if (!response.isSuccessful()) {
				return null;
			}
			Json json = Json.parse(response.body());
			return json.isObject() ? json.asObject() : null;
		} catch (IOException | JsonParseException e) {
			Logger.w(TAG, "well-known lookup failed for " + host + ": " + e);
			return null;
		}
	}

	private static String baseUrlFrom(JsonObject wellKnown) {
		JsonObject homeserver = wellKnown == null ? null : wellKnown.objectOr("m.homeserver", null);
		String baseUrl = homeserver == null ? null : homeserver.stringOr("base_url", null);
		return baseUrl == null ? null : ServerName.trimSlash(baseUrl);
	}

	private String authIssuer(String baseUrl, JsonObject wellKnown) {
		String issuer = null;
		JsonObject authentication = wellKnown == null ? null : wellKnown.objectOr("m.authentication", null);
		if (authentication != null) {
			issuer = authentication.stringOr("issuer", null);
		}
		for (String path : new String[] { "/_matrix/client/v1/auth_issuer", "/_matrix/client/unstable/org.matrix.msc2965/auth_issuer" }) {
			try {
				HttpResponse response = http.get(baseUrl + path, Collections.emptyMap());
				if (response.isSuccessful()) {
					return Json.parse(response.body()).asObject().stringOr("issuer", issuer);
				}
			} catch (IOException | JsonParseException e) {
				Logger.w(TAG, "auth_issuer lookup failed: " + e);
			}
		}
		return issuer;
	}

	private static String validateBaseUrl(String baseUrl) throws NotHomeserverException, InsecureServerException {
		URL url;
		try {
			url = new URL(baseUrl);
		} catch (MalformedURLException e) {
			throw new NotHomeserverException("invalid homeserver base URL " + baseUrl);
		}
		boolean https = "https".equals(url.getProtocol());
		boolean http = "http".equals(url.getProtocol());
		if (!https && !(http && ServerName.isLoopbackOrPrivate(url.getHost()))) {
			throw new InsecureServerException(baseUrl);
		}
		return ServerName.trimSlash(url.toString());
	}
}
