package ru.rezvorck.valence.matrix.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.net.Homeserver;
import ru.rezvorck.valence.net.HttpClient;
import ru.rezvorck.valence.net.HttpResponse;

public final class AuthenticationApi {
	public record LoginResult(String userId, String accessToken, String deviceId, String refreshToken, Long expiresInMs, String logoutToken) {}

	public record Refreshed(String accessToken, String refreshToken, Long expiresInMs, String logoutToken) {}

	public record WhoAmI(String userId, String deviceId, boolean isGuest) {}

	private final HttpClient http;

	public AuthenticationApi(HttpClient http) {
		this.http = http;
	}

	public LoginResult loginWithPassword(Homeserver server, String user, String password, String deviceName) throws IOException {
		JsonObject identifier = Json.object().put("type", "m.id.user").put("user", user);
		HttpResponse response = http.post(server.url("/_matrix/client/v3/login"), Collections.emptyMap(), loginBody(identifier, password, deviceName, null));
		if (response.code() == 401) {
			JsonObject challenge = parseObjectOrNull(response.body());
			if (challenge != null && challenge.get("session") != null) {
				response = http.post(server.url("/_matrix/client/v3/login"), Collections.emptyMap(), loginBody(identifier, password, deviceName, challenge));
			}
		}
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		JsonObject result = Json.parse(response.body()).asObject();
		return new LoginResult(result.string("user_id"), result.string("access_token"), result.stringOr("device_id", null),
				result.stringOr("refresh_token", null), result.longOr("expires_in_ms", null), result.stringOr("logout_token", null));
	}

	private static JsonObject loginBody(JsonObject identifier, String password, String deviceName, JsonObject uiaChallenge) {
		JsonObject body = Json.object().put("refresh_token", true);
		if (deviceName != null) {
			body.put("initial_device_display_name", deviceName);
		}
		if (uiaChallenge == null) {
			return body.put("type", "m.login.password").put("identifier", identifier).put("password", password);
		}
		JsonObject auth = Json.object().put("type", "m.login.password").put("identifier", identifier).put("password", password);
		if (uiaChallenge.get("session") != null) {
			auth.put("session", uiaChallenge.get("session"));
		}
		return body.put("auth", auth);
	}

	public Refreshed refresh(String baseUrl, String refreshToken) throws IOException {
		HttpResponse response = http.execute("POST", baseUrl + "/_matrix/client/v3/refresh", Collections.emptyMap(), Json.object().put("refresh_token", refreshToken).write(), "application/json", 15_000, 0, 0);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		JsonObject result = Json.parse(response.body()).asObject();
		return new Refreshed(result.string("access_token"), result.stringOr("refresh_token", null), result.longOr("expires_in_ms", null), result.stringOr("logout_token", null));
	}

	public LoginResult loginWithToken(Homeserver server, String loginToken, String deviceName) throws IOException {
		JsonObject body = Json.object().put("type", "m.login.token").put("token", loginToken).put("refresh_token", true);
		if (deviceName != null) {
			body.put("initial_device_display_name", deviceName);
		}
		HttpResponse response = http.post(server.url("/_matrix/client/v3/login"), Collections.emptyMap(), body);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		JsonObject result = Json.parse(response.body()).asObject();
		return new LoginResult(result.string("user_id"), result.string("access_token"), result.stringOr("device_id", null),
				result.stringOr("refresh_token", null), result.longOr("expires_in_ms", null), result.stringOr("logout_token", null));
	}

	public record LoginFlow(String type, boolean delegatedOidc) {}

	public List<LoginFlow> loginFlows(Homeserver server) throws IOException {
		HttpResponse response = http.get(server.url("/_matrix/client/v3/login"), Collections.emptyMap());
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		List<LoginFlow> flows = new ArrayList<>();
		for (Json flow : Json.parse(response.body()).asObject().arrayOr("flows", Json.array()).values()) {
			if (flow.isObject()) {
				JsonObject object = flow.asObject();
					flows.add(new LoginFlow(object.stringOr("type", ""), object.boolOr("org.matrix.msc3824.delegated_oidc_compatibility", false)));
			}
		}
		return flows;
	}

	public String ssoProviderOrigin(Homeserver server, String redirectUrl) throws IOException {
		String target = http.redirectTarget(server.url("/_matrix/client/v3/login/sso/redirect?redirectUrl="
				+ ru.rezvorck.valence.util.Forms.encodeComponent(redirectUrl)), Collections.emptyMap());
		if (target == null) {
			return null;
		}
		java.net.URI uri = java.net.URI.create(target);
		return uri.getScheme() + "://" + uri.getAuthority();
	}

	public boolean registrationAvailable(Homeserver server) throws IOException {
		HttpResponse response = http.post(server.url("/_matrix/client/v3/register"), Collections.emptyMap(), Json.object());
		return response.code() == 401;
	}

	public WhoAmI whoami(String baseUrl, String accessToken) throws IOException {
		HttpResponse response = http.get(baseUrl + "/_matrix/client/v3/account/whoami", ApiClient.bearer(accessToken));
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		JsonObject result = Json.parse(response.body()).asObject();
		return new WhoAmI(result.string("user_id"), result.stringOr("device_id", null), result.boolOr("is_guest", false));
	}

	public void logout(String baseUrl, String accessToken, String logoutToken) throws IOException {
		JsonObject body = Json.object();
		if (logoutToken != null) {
			body.put("logout_token", logoutToken);
		}
		HttpResponse response = http.post(baseUrl + "/_matrix/client/v3/logout", ApiClient.bearer(accessToken), body);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
	}

	private static JsonObject parseObjectOrNull(String text) {
		try {
			Json json = Json.parse(text);
			return json.isObject() ? json.asObject() : null;
		} catch (JsonParseException notJson) {
			return null;
		}
	}
}
