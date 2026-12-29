package ru.rezvorck.valence.sync;

import ru.rezvorck.valence.json.Json;

public final class SyncFilter {
	public static final int TIMELINE_LIMIT = 20;

	private static final String JSON = Json.object()
			.put("room", Json.object()
					.put("state", Json.object().put("lazy_load_members", true))
					.put("timeline", Json.object().put("limit", TIMELINE_LIMIT).put("lazy_load_members", true)))
			.put("presence", Json.object().put("not_types", Json.array().add("m.presence")))
			.write();

	private SyncFilter() {}

	public static String json() {
		return JSON;
	}
}
