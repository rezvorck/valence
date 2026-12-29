package ru.rezvorck.valence.matrix.model;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class PowerLevels {
	public static final long ADMIN = 100;
	public static final long MODERATOR = 50;
	public static final long MEMBER = 0;
	public static final long MUTED = -1;

	private static final String TYPE = "m.room.power_levels";

	private PowerLevels() {}

	public static long level(JsonObject levels, String userId) {
		return level(levels, null, userId);
	}

	public static long level(JsonObject levels, String creator, String userId) {
		levels = orNone(levels);
		JsonObject users = levels.objectOr("users", null);
		boolean listed = users != null && users.has(userId) && users.get(userId).isNumber();
		if (!listed && userId.equals(creator)) {
			return ADMIN;
		}
		return listed ? users.get(userId).asLong() : levels.longOr("users_default", 0L);
	}

	public static long required(JsonObject levels, String action) {
		return orNone(levels).longOr(action, "invite".equals(action) ? 0L : MODERATOR);
	}

	private static JsonObject orNone(JsonObject levels) {
		return levels == null ? Json.object() : levels;
	}

	public static long sendLevel(JsonObject levels, String eventType, boolean state) {
		levels = orNone(levels);
		JsonObject events = levels.objectOr("events", null);
		if (events != null && events.has(eventType) && events.get(eventType).isNumber()) {
			return events.get(eventType).asLong();
		}
		return state ? levels.longOr("state_default", MODERATOR) : levels.longOr("events_default", 0L);
	}

	public static boolean canKick(JsonObject levels, String self, String target) {
		return canKick(levels, null, self, target);
	}

	public static boolean canKick(JsonObject levels, String creator, String self, String target) {
		return !self.equals(target) && level(levels, creator, self) >= required(levels, "kick") && level(levels, creator, target) < level(levels, creator, self);
	}

	public static boolean canBan(JsonObject levels, String self, String target) {
		return canBan(levels, null, self, target);
	}

	public static boolean canBan(JsonObject levels, String creator, String self, String target) {
		return !self.equals(target) && level(levels, creator, self) >= required(levels, "ban") && level(levels, creator, target) < level(levels, creator, self);
	}

	public static boolean canUnban(JsonObject levels, String self) {
		return canUnban(levels, null, self);
	}

	public static boolean canUnban(JsonObject levels, String creator, String self) {
		return level(levels, creator, self) >= required(levels, "ban");
	}

	public static boolean canRedact(JsonObject levels, String creator, String self, String sender) {
		if (self == null) {
			return false;
		}
		if (self.equals(sender)) {
			return true;
		}
		long mine = level(levels, creator, self);
		return mine >= required(levels, "redact") && mine > level(levels, creator, sender);
	}

	public static boolean canInvite(JsonObject levels, String self) {
		return level(levels, self) >= required(levels, "invite");
	}

	public static boolean canInvite(JsonObject levels, String creator, String self) {
		return level(levels, creator, self) >= required(levels, "invite");
	}

	public static long roomMentionLevel(JsonObject levels) {
		JsonObject notifications = orNone(levels).objectOr("notifications", null);
		return notifications == null ? MODERATOR : notifications.longOr("room", MODERATOR);
	}

	public static boolean canSendMessage(JsonObject levels, String creator, String userId) {
		return level(levels, creator, userId) >= sendLevel(levels, "m.room.message", false);
	}

	public static boolean canShareLiveLocation(JsonObject levels, String creator, String userId) {
		long own = level(levels, creator, userId);
		return own >= sendLevel(levels, "org.matrix.msc3672.beacon_info", true) && own >= sendLevel(levels, "org.matrix.msc3672.beacon", false);
	}

	public static boolean canMentionRoom(JsonObject levels, String creator, String self) {
		return level(levels, creator, self) >= roomMentionLevel(levels);
	}

	public static boolean canChangeLevels(JsonObject levels, String self) {
		return canChangeLevels(levels, null, self);
	}

	public static boolean canChangeLevels(JsonObject levels, String creator, String self) {
		return level(levels, creator, self) >= sendLevel(levels, TYPE, true);
	}

	public static boolean canChangeLevelOf(JsonObject levels, String self, String target) {
		return canChangeLevelOf(levels, null, self, target);
	}

	public static boolean canChangeLevelOf(JsonObject levels, String creator, String self, String target) {
		return canChangeLevels(levels, creator, self) && !self.equals(target) && !target.equals(creator) && level(levels, creator, target) <= level(levels, creator, self) && level(levels, creator, self) > MEMBER;
	}

	public static long[] levelsOffered(JsonObject levels, String self) {
		return levelsOffered(levels, null, self);
	}

	public static long[] levelsOffered(JsonObject levels, String creator, String self) {
		long own = level(levels, creator, self);
		long[] standard = {ADMIN, MODERATOR, MEMBER, MUTED};
		int count = 0;
		for (long level : standard) {
			if (level <= own) {
				count++;
			}
		}
		long[] offered = new long[count];
		int next = 0;
		for (long level : standard) {
			if (level <= own) {
				offered[next++] = level;
			}
		}
		return offered;
	}

	public static JsonObject withLevel(JsonObject levels, String userId, long level) {
		JsonObject updated = Json.object();
		for (String key : levels.keys()) {
			if (!"users".equals(key)) {
				updated.put(key, levels.get(key));
			}
		}
		JsonObject users = Json.object();
		JsonObject current = levels.objectOr("users", null);
		if (current != null) {
			for (String key : current.keys()) {
				users.put(key, current.get(key));
			}
		}
		users.put(userId, level);
		updated.put("users", users);
		return updated;
	}
}
