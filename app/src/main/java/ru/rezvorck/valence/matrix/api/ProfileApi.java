package ru.rezvorck.valence.matrix.api;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;

public class ProfileApi {
	private final ApiClient api;

	public ProfileApi(ApiClient api) {
		this.api = api;
	}

	public JsonArray search(String term, int limit) throws IOException {
		JsonObject body = Json.object().put("search_term", term).put("limit", (long) limit);
		return api.post("/_matrix/client/v3/user_directory/search", body).asObject().arrayOr("results", Json.array());
	}

	public JsonObject profile(String userId) throws IOException {
		return api.get("/_matrix/client/v3/profile/" + ru.rezvorck.valence.util.Forms.encodeComponent(userId)).asObject();
	}

	public JsonObject presence(String userId) throws IOException {
		return api.get("/_matrix/client/v3/presence/" + ru.rezvorck.valence.util.Forms.encodeComponent(userId) + "/status").asObject();
	}

	public void setDisplayname(String userId, String name) throws IOException {
		api.put("/_matrix/client/v3/profile/" + ru.rezvorck.valence.util.Forms.encodeComponent(userId) + "/displayname", Json.object().put("displayname", name));
	}

	public void setAvatarUrl(String userId, String mxc) throws IOException {
		api.put("/_matrix/client/v3/profile/" + ru.rezvorck.valence.util.Forms.encodeComponent(userId) + "/avatar_url", Json.object().put("avatar_url", mxc));
	}
}
