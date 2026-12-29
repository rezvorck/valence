package ru.rezvorck.valence.matrix.api;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.util.Forms;

public final class KeysApi {
	private final ApiClient api;

	public KeysApi(ApiClient api) {
		this.api = api;
	}

	public int upload(JsonObject deviceKeys, JsonObject oneTimeKeys) throws IOException {
		JsonObject body = Json.object();
		if (deviceKeys != null) {
			body.put("device_keys", deviceKeys);
		}
		if (oneTimeKeys != null) {
			body.put("one_time_keys", oneTimeKeys);
		}
		JsonObject response = api.post("/_matrix/client/v3/keys/upload", body).asObject();
		Long count = response.objectOr("one_time_key_counts", Json.object()).longOr("signed_curve25519", 0L);
		return count == null ? 0 : count.intValue();
	}

	public JsonObject query(JsonObject deviceKeys) throws IOException {
		return queryAll(deviceKeys).objectOr("device_keys", Json.object());
	}

	public JsonObject queryAll(JsonObject deviceKeys) throws IOException {
		return api.post("/_matrix/client/v3/keys/query", Json.object().put("device_keys", deviceKeys)).asObject();
	}

	public JsonObject uploadSignatures(JsonArray signatures) throws IOException {
		JsonObject body = Json.object();
		for (Json item : signatures.values()) {
			JsonObject signature = item.asObject();
			String user = signature.stringOr("user_id", "");
			JsonObject ofUser = body.objectOr(user, null);
			if (ofUser == null) {
				ofUser = Json.object();
				body.put(user, ofUser);
			}

			ofUser.put(signature.stringOr("device_id", ""), signature);
		}
		return api.post("/_matrix/client/v3/keys/signatures/upload", body).asObject().objectOr("failures", Json.object());
	}

	public JsonObject claim(JsonObject oneTimeKeys) throws IOException {
		return api.post("/_matrix/client/v3/keys/claim", Json.object().put("one_time_keys", oneTimeKeys)).asObject().objectOr("one_time_keys", Json.object());
	}

	public void sendToDevice(String eventType, String transactionId, JsonObject messages) throws IOException {
		api.put("/_matrix/client/v3/sendToDevice/" + eventType + "/" + transactionId, Json.object().put("messages", messages));
	}

	public JsonObject backupVersion() throws IOException {
		try {
			return api.get("/_matrix/client/v3/room_keys/version").asObject();
		} catch (ApiException e) {
			if (e.status == 404) {
				return null;
			}
			throw e;
		}
	}

	public JsonObject backupKeys(String version) throws IOException {
		return api.get("/_matrix/client/v3/room_keys/keys?version=" + Forms.encodeComponent(version)).asObject().objectOr("rooms", Json.object());
	}
}
