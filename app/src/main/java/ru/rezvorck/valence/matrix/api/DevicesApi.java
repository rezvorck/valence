package ru.rezvorck.valence.matrix.api;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.util.Forms;

public final class DevicesApi {
	private final ApiClient api;

	public DevicesApi(ApiClient api) {
		this.api = api;
	}

	public void delete(String deviceId, JsonObject auth) throws IOException {
		api.delete("/_matrix/client/v3/devices/" + Forms.encodeComponent(deviceId), Json.object().put("auth", auth == null ? Json.object() : auth));
	}

	public JsonObject session(String sessionId) throws IOException {
		return api.get("/_matrix/client/v3/auth/" + Forms.encodeComponent(sessionId)).asObject();
	}

	public static String redirect(String baseUrl, String sessionId, String stage) {
		return baseUrl + "/_matrix/client/v3/auth/" + Forms.encodeComponent(sessionId) + "/redirect/" + Forms.encodeComponent(stage);
	}
}
