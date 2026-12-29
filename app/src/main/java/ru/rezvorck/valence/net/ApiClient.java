package ru.rezvorck.valence.net;

import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.Map;

import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.data.SessionStore;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.api.AuthenticationApi;
import ru.rezvorck.valence.matrix.auth.OidcApi;
import ru.rezvorck.valence.matrix.auth.OidcClient;
import ru.rezvorck.valence.matrix.auth.OidcProvider;
import ru.rezvorck.valence.matrix.auth.OidcTokens;
import ru.rezvorck.valence.util.Logger;

public final class ApiClient {
	private static final String TAG = "Api";
	private static final int DEFAULT_READ_TIMEOUT_MS = 15_000;

	private static final Map<String, String> UNREACHABLE_FALLBACK = Map.of("https://matrix-client.matrix.org", "https://matrix.org");
	private static final Map<String, String> REACHED = new java.util.concurrent.ConcurrentHashMap();

	private static final java.util.concurrent.locks.ReentrantLock REFRESH_LOCK = new java.util.concurrent.locks.ReentrantLock();
	private static final long REFRESH_WAIT_MS = 20_000;

	private final HttpClient http;
	private final AuthenticationApi auth;
	private final OidcApi oidc;
	private final SessionStore sessions;
	private volatile Session session;

	public ApiClient(Session session, HttpClient http, AuthenticationApi auth, OidcApi oidc, SessionStore sessions) {
		this.session = session;
		this.http = http;
		this.auth = auth;
		this.oidc = oidc;
		this.sessions = sessions;
	}

	public Session session() {
		return session;
	}

	public Json get(String path) throws IOException {
		return get(path, DEFAULT_READ_TIMEOUT_MS);
	}

	public Json get(String path, int readTimeoutMs) throws IOException {
		return call("GET", path, null, false, readTimeoutMs);
	}

	public Json post(String path, JsonObject body) throws IOException {
		return call("POST", path, body, false, DEFAULT_READ_TIMEOUT_MS);
	}

	public Json post(String path, Json body) throws IOException {
		return call("POST", path, body, false, DEFAULT_READ_TIMEOUT_MS);
	}

	public Json put(String path, JsonObject body) throws IOException {
		return call("PUT", path, body, false, DEFAULT_READ_TIMEOUT_MS);
	}

	public Json delete(String path) throws IOException {
		return call("DELETE", path, null, false, DEFAULT_READ_TIMEOUT_MS);
	}

	public Json delete(String path, Json body) throws IOException {
		return call("DELETE", path, body, false, DEFAULT_READ_TIMEOUT_MS);
	}

	public boolean download(String path, File target) {
		return download(path, target, null);
	}

	public boolean download(String path, File target, @androidx.annotation.Nullable HttpClient.Progress progress) {
		Session current = session;
		String url = base(current) + path;
		boolean ok = http.download(url, bearer(current.accessToken()), target, 32L * 1024 * 1024, progress);
		String alternate = UNREACHABLE_FALLBACK.get(current.homeserverUrl());
		if (!ok && alternate != null && base(current).equals(current.homeserverUrl()) && http.download(alternate + path, bearer(current.accessToken()), target, 32L * 1024 * 1024, progress)) {
			REACHED.put(current.homeserverUrl(), alternate);
			sessions.rememberAlternateBase(current.homeserverUrl(), alternate);
			return true;
		}
		return ok;
	}

	public HttpResponse upload(String path, File file, String contentType) throws IOException {
		Session current = session;

		return http.upload(base(current) + path, bearer(current.accessToken()), file, contentType);
	}

	private String base(Session current) {
		String known = REACHED.get(current.homeserverUrl());
		if (known != null) {
			return known;
		}

		String remembered = sessions.alternateBase(current.homeserverUrl());
		if (remembered != null) {
			REACHED.put(current.homeserverUrl(), remembered);
			return remembered;
		}
		return current.homeserverUrl();
	}

	private Json call(String method, String path, Json body, boolean refreshed, int readTimeoutMs) throws IOException {
		Session current = session;
		HttpResponse response;
		try {
			response = http.execute(method, base(current) + path, bearer(current.accessToken()), body == null ? null : body.write(), "application/json", readTimeoutMs, 0, 0);
		} catch (SocketTimeoutException | ConnectException | UnknownHostException e) {
			String alternate = UNREACHABLE_FALLBACK.get(current.homeserverUrl());
			if (alternate == null || !base(current).equals(current.homeserverUrl())) {
				throw e;
			}
			Logger.w(TAG, current.homeserverUrl() + " is unreachable (" + e.getMessage() + "); trying " + alternate);
			response = http.execute(method, alternate + path, bearer(current.accessToken()), body == null ? null : body.write(), "application/json", readTimeoutMs, 0, 0);
			REACHED.put(current.homeserverUrl(), alternate);
			sessions.rememberAlternateBase(current.homeserverUrl(), alternate);
		}
		if (response.code() == 401) {
			ApiException error = ApiException.of(response);
			if (error.isUnknownToken()) {
				if (!refreshed && current.refreshToken() != null) {
					Logger.w(TAG, "access token rejected (" + error.describe() + "); refreshing, device " + current.deviceId());
					refresh(current);
					return call(method, path, body, true, readTimeoutMs);
				}
				Logger.w(TAG, "access token rejected (" + error.describe() + (current.refreshToken() == null ? ", no refresh token" : ", already refreshed")
						+ "), signing out; device " + current.deviceId());
				sessions.clear();
			}
			throw error;
		}
		return toJson(response);
	}

	public void abortSync() {
		http.abort("/sync?");
	}

	private void refresh(Session stale) throws IOException {
		boolean held;
		try {
			held = REFRESH_LOCK.tryLock(REFRESH_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IOException("interrupted while waiting for the token refresh");
		}
		if (!held) {
			Logger.w(TAG, "the token refresh of another call has not finished in " + REFRESH_WAIT_MS + " ms; this call gives up");
			throw new IOException("the token refresh is taking too long");
		}
		try {
			Session latest = sessions.get();
			if (latest == null) {
				return;
			}
			if (!latest.accessToken().equals(stale.accessToken())) {
				session = latest;
				Logger.i(TAG, "another client refreshed the access token already; taking it");
				return;
			}
			Session updated;
			try {
				updated = refreshTokens(latest);
			} catch (ApiException e) {
				if (e.status == 401 || e.status == 403) {
					Logger.w(TAG, "refresh token rejected (" + e.describe() + "), signing out; device " + latest.deviceId()
							+ "; the server ended the session (signed out elsewhere, removed device, or expired after inactivity)");
					sessions.clear();
				} else {
					Logger.w(TAG, "the refresh request failed (" + e.describe() + "), trying again later");
				}
				throw e;
			}
			session = updated;
			sessions.save(updated);
			Logger.i(TAG, "access token refreshed for device " + updated.deviceId() + "; "
					+ (updated.accessTokenExpiresAtMs() == null ? "it does not expire" : "valid until " + Logger.time(updated.accessTokenExpiresAtMs())));
		} finally {
			REFRESH_LOCK.unlock();
		}
	}

	private Session refreshTokens(Session stale) throws IOException {
		Session updated;
		if (stale.isOidc()) {
			OidcProvider provider = new OidcProvider(stale.oidcIssuer(), null, stale.oidcTokenEndpoint(), null, null, null, java.util.List.of());
			OidcTokens tokens = oidc.refresh(provider, new OidcClient(stale.oidcClientId(), OidcApi.REDIRECT_URI), stale.refreshToken());
			updated = stale.withTokens(tokens.accessToken(), tokens.refreshToken() != null ? tokens.refreshToken() : stale.refreshToken(), tokens.expiresInMs(), tokens.logoutToken());
		} else {
			AuthenticationApi.Refreshed refreshed = auth.refresh(base(stale), stale.refreshToken());
			updated = stale.withTokens(refreshed.accessToken(), refreshed.refreshToken() != null ? refreshed.refreshToken() : stale.refreshToken(), refreshed.expiresInMs(), refreshed.logoutToken());
		}
		return updated;
	}

	private static Json toJson(HttpResponse response) throws IOException {
		if (!response.isSuccessful()) {
			throw ApiException.of(response);
		}
		if (response.body().isEmpty()) {
			return Json.object();
		}
		try {
			return Json.parse(response.body());
		} catch (JsonParseException e) {
			throw new IOException("non-JSON response with status " + response.code(), e);
		}
	}

	public static Map<String, String> bearer(String accessToken) {
		return Collections.singletonMap("Authorization", "Bearer " + accessToken);
	}
}
