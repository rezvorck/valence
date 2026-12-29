package ru.rezvorck.valence.matrix.api;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.util.Forms;

public final class AccountDataApi {
	private final ApiClient api;
	private final String userId;

	public AccountDataApi(ApiClient api, String userId) {
		this.api = api;
		this.userId = userId;
	}

	private String path(String type) {
		return "/_matrix/client/v3/user/" + Forms.encodeComponent(userId) + "/account_data/" + Forms.encodeComponent(type);
	}

	public JsonObject get(String type) throws IOException {
		try {
			return api.get(path(type)).asObject();
		} catch (ApiException e) {
			if (e.status == 404) {
				return Json.object();
			}
			throw e;
		}
	}

	public void put(String type, JsonObject content) throws IOException {
		api.put(path(type), content);
	}
}
