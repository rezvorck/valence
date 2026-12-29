package ru.rezvorck.valence.data;

import android.content.Context;
import android.content.SharedPreferences;

import ru.rezvorck.valence.util.KeystoreBox;
import ru.rezvorck.valence.util.Logger;
import ru.rezvorck.valence.util.Live;

public final class SessionStore {
	private static final String TAG = "SessionStore";
	private static final String FILE = "session";
	private static final String KEY_HOMESERVER = "homeserver";
	private static final String KEY_USER_ID = "user_id";
	private static final String KEY_DEVICE_ID = "device_id";
	private static final String KEY_ACCESS_TOKEN = "access_token";
	private static final String KEY_REFRESH_TOKEN = "refresh_token";
	private static final String KEY_ACCESS_TOKEN_EXPIRES_AT = "access_token_expires_at";
	private static final String KEY_OIDC_ISSUER = "oidc_issuer";
	private static final String KEY_OIDC_TOKEN_ENDPOINT = "oidc_token_endpoint";
	private static final String KEY_OIDC_CLIENT_ID = "oidc_client_id";
	private static final String KEY_LOGOUT_TOKEN = "logout_token";

	private static final String KEY_ALTERNATE_BASE = "alternate_base:";
	private final SharedPreferences prefs;
	private KeystoreBox box;

	private Session cached;

	private boolean sealedUnread = true;

	public final Live<Session> current = new Live<>();

	public SessionStore(Context context) {
		prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
		current.set(get());
	}

	public boolean isLoggedIn() {
		return prefs.contains(KEY_ACCESS_TOKEN);
	}

	public void rememberAlternateBase(String base, String alternate) {
		prefs.edit().putString(KEY_ALTERNATE_BASE + base, alternate).apply();
	}

	public String alternateBase(String base) {
		return prefs.getString(KEY_ALTERNATE_BASE + base, null);
	}

	public Session get() {
		if (!isLoggedIn()) {
			return null;
		}
		if (!sealedUnread && cached != null) {
			return cached;
		}
		try {
			cached = new Session(
					prefs.getString(KEY_HOMESERVER, null),
					prefs.getString(KEY_USER_ID, null),
					prefs.getString(KEY_DEVICE_ID, null),
					box().unseal(prefs.getString(KEY_ACCESS_TOKEN, null)),
					box().unseal(prefs.getString(KEY_REFRESH_TOKEN, null)),
					prefs.getString(KEY_OIDC_ISSUER, null),
					prefs.getString(KEY_OIDC_TOKEN_ENDPOINT, null),
					prefs.getString(KEY_OIDC_CLIENT_ID, null),
					expiresAt(),
					box().unseal(prefs.getString(KEY_LOGOUT_TOKEN, null)));
			sealedUnread = false;
			return cached;
		} catch (RuntimeException e) {
			Logger.w(TAG, "sealed tokens are unreadable; the stored session is kept", e);
			box = null;
			return cached;
		}
	}

	private Long expiresAt() {
		if (!prefs.contains(KEY_ACCESS_TOKEN_EXPIRES_AT)) {
			return null;
		}
		long value;
		try {
			value = prefs.getLong(KEY_ACCESS_TOKEN_EXPIRES_AT, 0L);
		} catch (ClassCastException e) {
			try {
				value = Long.parseLong(prefs.getString(KEY_ACCESS_TOKEN_EXPIRES_AT, "0"));
			} catch (NumberFormatException ignored) {
				value = 0L;
			}
			prefs.edit().putLong(KEY_ACCESS_TOKEN_EXPIRES_AT, value).apply();
		}
		return value <= 0 ? null : value;
	}

	public void save(Session session) {
		prefs.edit()
				.putString(KEY_HOMESERVER, session.homeserverUrl())
				.putString(KEY_USER_ID, session.userId())
				.putString(KEY_DEVICE_ID, session.deviceId())
				.putString(KEY_ACCESS_TOKEN, box().seal(session.accessToken()))
				.putString(KEY_REFRESH_TOKEN, box().seal(session.refreshToken()))
				.putString(KEY_OIDC_ISSUER, session.oidcIssuer())
				.putString(KEY_OIDC_TOKEN_ENDPOINT, session.oidcTokenEndpoint())
				.putString(KEY_OIDC_CLIENT_ID, session.oidcClientId())
				.putString(KEY_LOGOUT_TOKEN, box().seal(session.logoutToken()))
				.putLong(KEY_ACCESS_TOKEN_EXPIRES_AT, session.accessTokenExpiresAtMs() == null ? 0L : session.accessTokenExpiresAtMs())
				.apply();
		current.post(session);
		cached = session;
		sealedUnread = false;
	}

	public void clear() {
		prefs.edit().clear().apply();
		cached = null;
		sealedUnread = true;
		current.post(null);
	}

	private synchronized KeystoreBox box() {
		if (box == null) {
			box = new KeystoreBox();
		}
		return box;
	}
}
