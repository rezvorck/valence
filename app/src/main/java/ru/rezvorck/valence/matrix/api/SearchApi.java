package ru.rezvorck.valence.matrix.api;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiClient;

public final class SearchApi {
	public record Hit(String eventId, String roomId, String sender, long ts, String type, JsonObject content) {}

	public record Page(List<Hit> hits, String nextBatch) {}

	private final ApiClient api;

	public SearchApi(ApiClient api) {
		this.api = api;
	}

	public Page search(String term, String from) throws IOException {
		return search(term, from, null);
	}

	public Page search(String term, String from, String roomId) throws IOException {
		JsonObject roomEvents = Json.object().put("search_term", term).put("order_by", "recent").put("limit", 100)
				.put("event_context", Json.object().put("before_limit", 0).put("after_limit", 0).put("include_profile", true));
		if (roomId != null) {
			roomEvents.put("filter", Json.object().put("rooms", Json.array().add(roomId)));
		}
		JsonObject body = Json.object().put("search_categories", Json.object().put("room_events", roomEvents));
		if (from != null) {
			body.put("next_batch", from);
		}
		JsonObject category = api.post("/_matrix/client/v3/search", body).asObject()
				.objectOr("search_categories", Json.object()).objectOr("room_events", Json.object());
		List<Hit> hits = new ArrayList<>();
		for (Json found : category.arrayOr("results", Json.array()).values()) {
			JsonObject result = found.asObject().objectOr("result", null);
			if (result == null) {
				continue;
			}
			hits.add(new Hit(result.stringOr("event_id", null), result.stringOr("room_id", null), result.stringOr("sender", null),
					result.longOr("origin_server_ts", 0L), result.stringOr("type", null), result.objectOr("content", Json.object())));
		}
		return new Page(hits, category.stringOr("next_batch", null));
	}
}
