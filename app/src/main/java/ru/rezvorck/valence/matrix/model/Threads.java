package ru.rezvorck.valence.matrix.model;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class Threads {
	public static final String REL_TYPE = "m.thread";

	private Threads() {}

	public static String rootOf(JsonObject content) {
		JsonObject relatesTo = content == null ? null : content.objectOr("m.relates_to", null);
		if (relatesTo == null) {
			return null;
		}
		String type = relatesTo.stringOr("rel_type", null);
		if (!REL_TYPE.equals(type) && !"org.matrix.msc3440.thread".equals(type)) {
			return null;
		}
		return relatesTo.stringOr("event_id", null);
	}

	public static String targetOf(JsonObject content) {
		JsonObject relatesTo = content == null ? null : content.objectOr("m.relates_to", null);
		return relatesTo == null ? null : relatesTo.stringOr("event_id", null);
	}

	public static JsonObject relation(String root, String inReplyTo, boolean fallingBack) {
		JsonObject relation = Json.object().put("rel_type", REL_TYPE).put("event_id", root).put("is_falling_back", fallingBack);
		if (inReplyTo != null) {
			relation.put("m.in_reply_to", Json.object().put("event_id", inReplyTo));
		}
		return relation;
	}
}
