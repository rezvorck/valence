package ru.rezvorck.valence.matrix.model;

import java.util.List;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public final class Rtc {
	public static final String MEMBER = "org.matrix.msc3401.call.member";
	public static final String NOTIFICATION = "org.matrix.msc4075.rtc.notification";
	public static final String DECLINE = "org.matrix.msc4310.rtc.decline";

	public static final String KEYS = "m.rtc.encryption_key";
	public static final String KEYS_LEGACY = "io.element.call.encryption_keys";

	public static final long MAX_LIFETIME_MS = 2 * 60 * 1000L;
	private static final long MAX_SENDER_AHEAD_MS = 20 * 1000L;

	public record Ring(String eventId, String sender, boolean video, long expiresAt, boolean mentionsMe, boolean mentionsRoom, long since) {}

	public record Membership(String stateKey, String sender, JsonObject content, long originServerTs) {}

	private Rtc() {}

	public static Ring notification(String eventId, String sender, String selfUserId, JsonObject content, long originServerTs, long now) {
		if (eventId == null || sender == null || selfUserId == null || content == null || sender.equals(selfUserId)) {
			return null;
		}
		Long senderTs = content.longOr("sender_ts", null);
		Long lifetime = content.longOr("lifetime", null);
		if (senderTs == null || lifetime == null || senderTs < 0 || lifetime <= 0) {
			return null;
		}
		if (!content.has("m.call.intent") && "notification".equals(content.stringOr("notification_type", null))) {
			return null;
		}
		long basis = originServerTs > 0 && senderTs - originServerTs > MAX_SENDER_AHEAD_MS ? originServerTs : senderTs;
		long expiresAt = Math.min(basis + Math.min(lifetime, MAX_LIFETIME_MS), now + MAX_LIFETIME_MS);
		if (now >= expiresAt) {
			return null;
		}
		boolean me = false;
		boolean room = false;
		JsonObject mentions = content.objectOr("m.mentions", null);
		if (mentions != null) {
			room = mentions.boolOr("room", false);
			JsonArray ids = mentions.arrayOr("user_ids", null);
			if (ids != null) {
				me = ids.strings().contains(selfUserId);
			}
		}
		if (!me && !room) {
			return null;
		}

		return new Ring(eventId, sender, video(intent(content)), expiresAt, me, room, basis);
	}

	public static String intent(JsonObject content) {
		if (content == null) {
			return "";
		}
		String intent = content.stringOr("m.call.intent", "");
		if (intent.isEmpty()) {
			intent = content.stringOr("org.matrix.msc3079.call_intent", "");
		}
		if ("video".equals(intent)) {
			intent = "m.video";
		} else if ("audio".equals(intent)) {
			intent = "m.audio";
		}
		if (intent.isEmpty() && content.has("notification_type")) {
			intent = "ring".equals(content.stringOr("notification_type", "")) ? "m.ring" : "";
		}
		return intent;
	}

	public static boolean video(String intent) {
		return "m.video".equals(intent) || "m.ring".equals(intent);
	}

	public static boolean audio(String intent) {
		return "m.audio".equals(intent) || "m.prompt".equals(intent);
	}

	public static boolean joined(JsonObject content) {
		return content != null && (content.has("application") || content.has("call"));
	}

	public static boolean live(JsonObject content, long originServerTs, long now) {
		if (!joined(content)) {
			return false;
		}
		Long duration = content.longOr("expires", null);
		if (duration == null) {
			duration = content.longOr("lifetime", null);
		}
		if (duration != null) {
			return originServerTs <= 0 || originServerTs + duration > now;
		}
		Long expiresTs = content.longOr("expires_ts", null);
		return expiresTs == null || expiresTs > now;
	}

	public static boolean own(String stateKey, String userId, String deviceId) {
		if (stateKey == null || userId == null || deviceId == null) {
			return false;
		}
		String key = userId + "_" + deviceId + "_m.call";
		return stateKey.equals(key) || stateKey.equals("_" + key);
	}

	public static boolean callActive(List<Membership> memberships, long now) {
		for (Membership membership : memberships) {
			if (live(membership.content(), membership.originServerTs(), now)) {
				return true;
			}
		}
		return false;
	}

	public static JsonObject decline(String notificationEventId) {
		return Json.object().put("m.relates_to", Json.object().put("rel_type", "m.reference").put("event_id", notificationEventId));
	}

	public static boolean isRtc(String type) {
		if (type == null) {
			return false;
		}
		return type.startsWith("org.matrix.msc3401.") || type.startsWith("org.matrix.msc4075.") || type.startsWith("org.matrix.msc4310.")
				|| type.startsWith("org.matrix.msc4143.") || type.startsWith("m.rtc.") || KEYS_LEGACY.equals(type);
	}
}
