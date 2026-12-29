package ru.rezvorck.valence.data;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class RoomTags {
	public static final String TYPE = "m.tag";

	private RoomTags() {}

	public static JsonObject read(AppDatabase database, String roomId) {
		RoomAccountDataEntity stored = database.roomAccountData().get(roomId, TYPE);
		try {
			return stored == null ? Json.object() : Json.parse(stored.content).asObject().objectOr("tags", Json.object());
		} catch (JsonParseException | IllegalStateException e) {
			return Json.object();
		}
	}

	public static JsonObject with(JsonObject tags, String tag, boolean enabled) {
		JsonObject updated = Json.object();
		for (String key : tags.keys()) {
			if (!key.equals(tag)) {
				updated.put(key, tags.get(key));
			}
		}
		if (enabled) {
			updated.put(tag, Json.object().put("order", "0.5"));
		}
		return updated;
	}
}
