package ru.rezvorck.valence.matrix.auth;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.net.HttpClient;
import ru.rezvorck.valence.net.HttpResponse;
import ru.rezvorck.valence.net.ServerName;
import ru.rezvorck.valence.util.Forms;
import ru.rezvorck.valence.util.Pkce;

public final class OidcApi {
	public static final String REDIRECT_URI = "ru.rezvorck.valence:/";
	public static final String CLIENT_NAME = "Valence";

	public static final String CLIENT_URI = "https://valence.rezvorck.ru/";
	public static final String LOGO_URI = "https://valence.rezvorck.ru/assets/logo.png";
	public static final String TOS_URI = "https://valence.rezvorck.ru/terms.html";
	public static final String POLICY_URI = "https://valence.rezvorck.ru/privacy.html";
	private static final String SCOPE = "openid";

	private final HttpClient http;

	public OidcApi(HttpClient http) {
		this.http = http;
	}

	public OidcProvider discover(String issuer) throws IOException {
		HttpResponse response = http.get(ServerName.trimSlash(issuer) + "/.well-known/openid-configuration", Collections.emptyMap(), 2);
		if (!response.isSuccessful()) {
			throw new IOException("OpenID configuration unavailable: HTTP " + response.code());
		}
		JsonObject metadata = Json.parse(response.body()).asObject();
		return new OidcProvider(issuer, metadata.string("authorization_endpoint"), metadata.string("token_endpoint"),
				metadata.stringOr("registration_endpoint", null), metadata.stringOr("revocation_endpoint", null),
				metadata.stringOr("account_management_uri", null), metadata.arrayOr("account_management_actions_supported", Json.array()).strings());
	}

	public OidcClient register(OidcProvider provider) throws IOException {
		if (provider.registrationEndpoint() == null) {
			throw new IOException("the provider does not accept dynamic client registration");
		}
		JsonObject body = Json.object()
				.put("client_name", CLIENT_NAME)
				.put("application_type", "native")
				.put("redirect_uris", Json.array().add(REDIRECT_URI))
				.put("grant_types", Json.array().add("authorization_code").add("refresh_token"))
				.put("response_types", Json.array().add("code"))
				.put("token_endpoint_auth_method", "none")
				.put("client_uri", CLIENT_URI)
				.put("logo_uri", LOGO_URI)
				.put("tos_uri", TOS_URI)
				.put("policy_uri", POLICY_URI);
		HttpResponse response = http.post(provider.registrationEndpoint(), Collections.emptyMap(), body);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		return new OidcClient(Json.parse(response.body()).asObject().string("client_id"), REDIRECT_URI);
	}

	public String authorizationUrl(OidcProvider provider, OidcClient client, String state, String codeVerifier) {
		Map<String, String> query = Forms.fields(
				"response_type", "code",
				"client_id", client.clientId(),
				"redirect_uri", client.redirectUri(),
				"scope", SCOPE,
				"state", state,
				"code_challenge", Pkce.challenge(codeVerifier),
				"code_challenge_method", "S256",
				"prompt", "consent");
		return provider.authorizationEndpoint() + "?" + Forms.encode(query);
	}

	public OidcTokens exchangeCode(OidcProvider provider, OidcClient client, String code, String codeVerifier) throws IOException {
		return tokenRequest(provider, Forms.fields(
				"grant_type", "authorization_code",
				"code", code,
				"redirect_uri", client.redirectUri(),
				"client_id", client.clientId(),
				"code_verifier", codeVerifier));
	}

	public OidcTokens refresh(OidcProvider provider, OidcClient client, String refreshToken) throws IOException {
		return tokenRequest(provider, Forms.fields(
				"grant_type", "refresh_token",
				"refresh_token", refreshToken,
				"client_id", client.clientId()));
	}

	public void revoke(OidcProvider provider, OidcClient client, String token) throws IOException {
		if (provider.revocationEndpoint() == null) {
			return;
		}
		HttpResponse response = http.execute("POST", provider.revocationEndpoint(), Collections.emptyMap(),
				Forms.encode(Forms.fields("token", token, "client_id", client.clientId())), Forms.CONTENT_TYPE, 30_000, 0, 0);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
	}

	private OidcTokens tokenRequest(OidcProvider provider, Map<String, String> form) throws IOException {
		HttpResponse response = http.execute("POST", provider.tokenEndpoint(), Collections.emptyMap(), Forms.encode(form),
				Forms.CONTENT_TYPE, 15_000, 0, 0);
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		JsonObject tokens = Json.parse(response.body()).asObject();
		Long expiresIn = tokens.longOr("expires_in", null);
		return new OidcTokens(tokens.string("access_token"), tokens.stringOr("refresh_token", null), expiresIn == null ? null : expiresIn * 1000, tokens.stringOr("logout_token", null));
	}
}
