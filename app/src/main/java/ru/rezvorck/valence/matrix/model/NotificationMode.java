package ru.rezvorck.valence.matrix.model;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public enum NotificationMode {
	ALL, MENTIONS, MUTED;

	public record Change(boolean put, String kind, String ruleId, JsonArray conditions, JsonArray actions) {}

	public static NotificationMode of(JsonObject global, String roomId) {
		if (rule(global, "override", roomId) != null) {
			return MUTED;
		}
		return rule(global, "room", roomId) != null ? MENTIONS : ALL;
	}

	public static java.util.Set<String> mutedRooms(JsonObject global) {
		java.util.Set<String> out = new java.util.HashSet<>();
		JsonArray rules = global == null ? null : global.arrayOr("override", null);
		if (rules == null) {
			return out;
		}
		for (Json rule : rules.values()) {
			JsonObject object = rule.asObject();
			String id = object.stringOr("rule_id", null);
			if (id != null && id.startsWith("!") && object.boolOr("enabled", true)) {
				out.add(id);
			}
		}
		return out;
	}

	public static java.util.Set<String> mentionsRooms(JsonObject global) {
		java.util.Set<String> out = new java.util.HashSet<>();
		JsonArray rules = global == null ? null : global.arrayOr("room", null);
		if (rules == null) {
			return out;
		}
		for (Json rule : rules.values()) {
			JsonObject object = rule.asObject();
			String id = object.stringOr("rule_id", null);
			if (id != null && id.startsWith("!") && object.boolOr("enabled", true)) {
				out.add(id);
			}
		}
		return out;
	}

	public static JsonObject rule(JsonObject global, String kind, String ruleId) {
		JsonArray rules = global == null ? null : global.arrayOr(kind, null);
		if (rules == null) {
			return null;
		}
		for (Json rule : rules.values()) {
			JsonObject object = rule.asObject();
			if (ruleId.equals(object.stringOr("rule_id", null))) {
				return object.boolOr("enabled", true) ? object : null;
			}
		}
		return null;
	}

	public static List<Change> changes(JsonObject global, String roomId, NotificationMode mode) {
		List<Change> changes = new ArrayList<>();
		boolean muteRule = present(global, "override", roomId);
		boolean roomRule = present(global, "room", roomId);
		switch (mode) {
			case MUTED -> {
				if (!muteRule) {
					changes.add(new Change(true, "override", roomId, Json.array()
							.add(Json.object().put("kind", "event_match").put("key", "room_id").put("pattern", roomId)), Json.array()));
				}
				if (!roomRule) {
					changes.add(new Change(true, "room", roomId, null, Json.array()));
				}
			}
			case MENTIONS -> {
				if (muteRule) {
					changes.add(new Change(false, "override", roomId, null, null));
				}
				if (!roomRule) {
					changes.add(new Change(true, "room", roomId, null, Json.array()));
				}
			}
			case ALL -> {
				if (muteRule) {
					changes.add(new Change(false, "override", roomId, null, null));
				}
				if (roomRule) {
					changes.add(new Change(false, "room", roomId, null, null));
				}
			}
		}
		return changes;
	}

	public static final java.util.List<String> MENTION_RULES = java.util.List.of(".m.rule.is_user_mention", ".m.rule.contains_display_name", ".m.rule.is_room_mention", ".m.rule.roomnotif");

	public static List<String> disabledMentionRules(JsonObject global) {
		List<String> disabled = new ArrayList<>();
		for (String id : MENTION_RULES) {
			JsonArray rules = global == null ? null : global.arrayOr("override", null);
			if (rules == null) {
				continue;
			}
			for (Json rule : rules.values()) {
				JsonObject object = rule.asObject();
				if (id.equals(object.stringOr("rule_id", null)) && !object.boolOr("enabled", true)) {
					disabled.add(id);
				}
			}
		}
		return disabled;
	}

	private static boolean present(JsonObject global, String kind, String ruleId) {
		JsonArray rules = global == null ? null : global.arrayOr(kind, null);
		if (rules == null) {
			return false;
		}
		for (Json rule : rules.values()) {
			if (ruleId.equals(rule.asObject().stringOr("rule_id", null))) {
				return true;
			}
		}
		return false;
	}
}
