package ru.rezvorck.valence.matrix.model;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class DirectChats {
	public static final String TYPE = "m.direct";

	private DirectChats() {}

	public static boolean lists(JsonObject content, String roomId) {
		return content != null && roomId != null && !users(content, roomId).isEmpty();
	}

	public static List<String> users(JsonObject content, String roomId) {
		List<String> users = new ArrayList<>();
		if (content == null || roomId == null) {
			return users;
		}
		for (String user : content.keys()) {
			Json rooms = content.get(user);
			if (rooms == null || !rooms.isArray()) {
				continue;
			}
			for (Json id : rooms.asArray().values()) {
				if (id.isString() && roomId.equals(id.asString())) {
					users.add(user);
					break;
				}
			}
		}
		return users;
	}
}
