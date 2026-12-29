package ru.rezvorck.valence.matrix.api;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.util.Forms;

public final class RoomApi {
	public static final String TAG_FAVOURITE = "m.favourite";
	public static final String TYPE_MESSAGE = "m.room.message";

	public record MessagesPage(JsonArray chunk, String end) {}

	private final ApiClient api;

	public RoomApi(ApiClient api) {
		this.api = api;
	}

	private static String room(String path) {
		return "/_matrix/client/v3/rooms/" + Forms.encodeComponent(path);
	}

	public void join(String roomId) throws IOException {
		api.post(room(roomId) + "/join", Json.object());
	}

	public void leave(String roomId) throws IOException {
		api.post(room(roomId) + "/leave", Json.object());
	}

	public void forget(String roomId) throws IOException {
		api.post(room(roomId) + "/forget", Json.object());
	}

	public void setTags(String userId, String roomId, JsonObject tags) throws IOException {
		api.put("/_matrix/client/v3/user/" + Forms.encodeComponent(userId) + "/rooms/" + Forms.encodeComponent(roomId)
				+ "/account_data/m.tag", Json.object().put("tags", tags));
	}

	public String send(String roomId, String eventType, String transactionId, JsonObject content) throws IOException {
		JsonObject response = api.put(room(roomId) + "/send/" + Forms.encodeComponent(eventType) + "/" + Forms.encodeComponent(transactionId), content).asObject();
		return response.string("event_id");
	}

	public void redact(String roomId, String eventId, String transactionId, String reason) throws IOException {
		JsonObject body = reason == null || reason.isEmpty() ? Json.object() : Json.object().put("reason", reason);
		api.put(room(roomId) + "/redact/" + Forms.encodeComponent(eventId) + "/" + Forms.encodeComponent(transactionId), body);
	}

	public String createRoom(JsonObject body) throws IOException {
		return api.post("/_matrix/client/v3/createRoom", body).asObject().string("room_id");
	}

	public String joinByAddress(String address) throws IOException {
		return api.post("/_matrix/client/v3/join/" + Forms.encodeComponent(address), Json.object()).asObject().string("room_id");
	}

	public String join(String address, java.util.List<String> vias) throws IOException {
		StringBuilder path = new StringBuilder("/_matrix/client/v3/join/").append(Forms.encodeComponent(address));
		for (String via : vias) {
			path.append(path.indexOf("?") < 0 ? "?server=" : "&server=").append(Forms.encodeComponent(via));
		}
		return api.post(path.toString(), Json.object()).asObject().string("room_id");
	}

	public void kick(String roomId, String userId, String reason) throws IOException {
		membership(roomId, "kick", userId, reason);
	}

	public void ban(String roomId, String userId, String reason) throws IOException {
		membership(roomId, "ban", userId, reason);
	}

	public void unban(String roomId, String userId, String reason) throws IOException {
		membership(roomId, "unban", userId, reason);
	}

	private void membership(String roomId, String path, String userId, String reason) throws IOException {
		api.post(room(roomId) + "/" + path, Json.object().put("user_id", userId).put("reason", reason == null ? "" : reason));
	}

	public JsonObject pushRules() throws IOException {
		return api.get("/_matrix/client/v3/pushrules/").asObject();
	}

	public void putPushRule(String kind, String ruleId, JsonArray conditions, JsonArray actions) throws IOException {
		JsonObject body = Json.object().put("actions", actions);
		if (conditions != null) {
			body.put("conditions", conditions);
		}
		api.put("/_matrix/client/v3/pushrules/global/" + kind + "/" + Forms.encodeComponent(ruleId), body);
	}

	public void enablePushRule(String kind, String ruleId, boolean enabled) throws IOException {
		api.put("/_matrix/client/v3/pushrules/global/" + kind + "/" + Forms.encodeComponent(ruleId) + "/enabled", Json.object().put("enabled", enabled));
	}

	public void deletePushRule(String kind, String ruleId) throws IOException {
		api.delete("/_matrix/client/v3/pushrules/global/" + kind + "/" + Forms.encodeComponent(ruleId));
	}

	public void invite(String roomId, String userId) throws IOException {
		api.post(room(roomId) + "/invite", Json.object().put("user_id", userId));
	}

	public void setName(String roomId, String name) throws IOException {
		api.put(room(roomId) + "/state/m.room.name", Json.object().put("name", name));
	}

	public JsonObject stateEvent(String roomId, String type, String stateKey) throws IOException {
		return api.get(room(roomId) + "/state/" + Forms.encodeComponent(type) + "/" + Forms.encodeComponent(stateKey)).asObject();
	}

	public JsonArray members(String roomId) throws IOException {
		return api.get(room(roomId) + "/members?not_membership=leave", 60000).asObject().arrayOr("chunk", Json.array());
	}

	public String setStateEvent(String roomId, String type, String stateKey, JsonObject content) throws IOException {
		return api.put(room(roomId) + "/state/" + Forms.encodeComponent(type) + "/" + Forms.encodeComponent(stateKey), content).asObject().string("event_id");
	}

	public void setState(String roomId, String type, String stateKey, JsonObject content) throws IOException {
		api.put(room(roomId) + "/state/" + Forms.encodeComponent(type) + "/" + Forms.encodeComponent(stateKey), content);
	}

	public void setDirectoryVisibility(String roomId, String visibility) throws IOException {
		api.put("/_matrix/client/v3/directory/list/room/" + Forms.encodeComponent(roomId), Json.object().put("visibility", visibility));
	}

	public String directoryVisibility(String roomId) throws IOException {
		return api.get("/_matrix/client/v3/directory/list/room/" + Forms.encodeComponent(roomId)).asObject().stringOr("visibility", "private");
	}

	public static String suggestAddress(String name) {
		return ru.rezvorck.valence.matrix.model.RoomAddress.suggest(name);
	}

	public static String address(String local, String selfUserId) {
		return ru.rezvorck.valence.matrix.model.RoomAddress.whole(local, selfUserId);
	}

	public void deleteAlias(String alias) throws IOException {
		api.delete("/_matrix/client/v3/directory/room/" + Forms.encodeComponent(alias));
	}

	public void setAlias(String alias, String roomId) throws IOException {
		api.put("/_matrix/client/v3/directory/room/" + Forms.encodeComponent(alias), Json.object().put("room_id", roomId));
	}

	public JsonObject powerLevels(String roomId) throws IOException {
		try {
			return stateEvent(roomId, "m.room.power_levels", "");
		} catch (ru.rezvorck.valence.net.ApiException e) {
			if (e.status == 404) {
				return Json.object();
			}
			throw e;
		}
	}

	public java.util.List<String> pinned(String roomId) throws IOException {
		try {
			return stateEvent(roomId, "m.room.pinned_events", "").arrayOr("pinned", Json.array()).strings();
		} catch (ru.rezvorck.valence.net.ApiException e) {
			if (e.status == 404) {
				return java.util.List.of();
			}
			throw e;
		}
	}

	public void setPinned(String roomId, java.util.List<String> eventIds) throws IOException {
		JsonArray pinned = Json.array();
		for (String id : eventIds) {
			pinned.add(id);
		}
		setState(roomId, "m.room.pinned_events", "", Json.object().put("pinned", pinned));
	}

	public JsonArray state(String roomId) throws IOException {
		return api.get(room(roomId) + "/state").asArray();
	}

	private static final java.util.Map<String, String> CREATORS = new java.util.concurrent.ConcurrentHashMap<>();

	public String creator(String roomId) throws IOException {
		String known = CREATORS.get(roomId);
		if (known != null) {
			return known;
		}
		for (Json event : state(roomId).values()) {
			JsonObject object = event.asObject();
			if ("m.room.create".equals(object.stringOr("type", null))) {
				String sender = object.stringOr("sender", null);
				if (sender != null) {
					CREATORS.put(roomId, sender);
				}
				return sender;
			}
		}
		return null;
	}

	public MessagesPage messagesFromTop(String roomId) throws IOException {
		JsonObject response = api.get(room(roomId) + "/messages?dir=b&limit=1").asObject();
		return new MessagesPage(response.arrayOr("chunk", Json.array()), response.stringOr("end", null));
	}

	public JsonObject context(String roomId, String eventId, int limit) throws IOException {
		return api.get(room(roomId) + "/context/" + Forms.encodeComponent(eventId) + "?limit=" + limit).asObject();
	}

	public JsonObject event(String roomId, String eventId) throws IOException {
		return api.get(room(roomId) + "/event/" + Forms.encodeComponent(eventId)).asObject();
	}

	public MessagesPage messages(String roomId, String from, String direction, int limit) throws IOException {
		JsonObject response = api.get(room(roomId) + "/messages?from=" + Forms.encodeComponent(from) + "&dir=" + direction + "&limit=" + limit).asObject();
		return new MessagesPage(response.arrayOr("chunk", Json.array()), response.stringOr("end", null));
	}

	public JsonArray relations(String roomId, String eventId, String relType) throws IOException {
		return api.get("/_matrix/client/v1/rooms/" + Forms.encodeComponent(roomId) + "/relations/" + Forms.encodeComponent(eventId) + "/" + Forms.encodeComponent(relType) + "?limit=100&dir=b").asObject().arrayOr("chunk", Json.array());
	}

	public void receipt(String roomId, String eventId) throws IOException {
		api.post(room(roomId) + "/receipt/m.read/" + Forms.encodeComponent(eventId), Json.object());
	}

	public void readMarkers(String roomId, String eventId) throws IOException {
		api.post(room(roomId) + "/read_markers", Json.object().put("m.fully_read", eventId).put("m.read", eventId));
	}

	public void setTyping(String roomId, String userId, boolean typing, int timeoutMs) throws IOException {
		JsonObject body = Json.object().put("typing", typing);
		if (typing) {
			body.put("timeout", timeoutMs);
		}
		api.put(room(roomId) + "/typing/" + Forms.encodeComponent(userId), body);
	}

	public void markRead(String roomId, String eventId) throws IOException {
		readMarkers(roomId, eventId);
		receipt(roomId, eventId);
	}
}
