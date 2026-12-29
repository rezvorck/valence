package ru.rezvorck.valence.data;

import android.content.Context;
import android.content.SharedPreferences;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class OidcStore {
	private static final String FILE = "oidc";
	private static final String KEY_CLIENT_PREFIX = "client_";
	private static final String KEY_PENDING = "pending";
	private static final long PENDING_TTL_MS = 15 * 60_000L;

	private final SharedPreferences prefs;

	public OidcStore(Context context) {
		prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
	}

	public String clientId(String issuer) {
		return prefs.getString(KEY_CLIENT_PREFIX + issuer, null);
	}

	public void saveClient(String issuer, String clientId) {
		prefs.edit().putString(KEY_CLIENT_PREFIX + issuer, clientId).apply();
	}

	public JsonObject pending() {
		String raw = prefs.getString(KEY_PENDING, null);
		if (raw == null) {
			return null;
		}
		try {
			JsonObject pending = Json.parse(raw).asObject();
			long createdAt = pending.longOr("createdAt", 0L);
			if (System.currentTimeMillis() - createdAt > PENDING_TTL_MS) {
				clearPending();
				return null;
			}
			return pending;
		} catch (JsonParseException corrupted) {
			clearPending();
			return null;
		}
	}

	public void savePending(JsonObject pending) {
		prefs.edit().putString(KEY_PENDING, pending.write()).apply();
	}

	public void clearPending() {
		prefs.edit().remove(KEY_PENDING).apply();
	}
}
