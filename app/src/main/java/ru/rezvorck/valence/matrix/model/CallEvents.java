package ru.rezvorck.valence.matrix.model;

import java.util.Set;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class CallEvents {
	public enum Part {
		NONE,

		START,

		JOINED,

		END,

		HIDDEN
	}

	public record Signal(Part part, boolean video, boolean decline) {
		public static final Signal NONE = new Signal(Part.NONE, false, false);
		public static final Signal HIDDEN = new Signal(Part.HIDDEN, false, false);
	}

	private static final Set<String> HIDDEN_TYPES = Set.of("m.call.candidates", "m.call.select_answer", "m.call.negotiate", "m.call.sdp_stream_metadata_changed");

	private CallEvents() {}

	public static Signal of(String type, String contentJson) {
		if (type == null) {
			return Signal.NONE;
		}
		if (HIDDEN_TYPES.contains(type)) {
			return Signal.HIDDEN;
		}
		JsonObject content = content(contentJson);
		switch (type) {
			case "m.call.invite" -> {
				String sdp = content.objectOr("offer", Json.object()).stringOr("sdp", "");
				return new Signal(Part.START, sdp.contains("m=video"), false);
			}
			case "m.call.notify", "org.matrix.msc4075.call.notify" -> {
				return new Signal(Part.START, "video".equals(intent(content)), false);
			}
			case "org.matrix.msc4075.rtc.notification" -> {
				String kind = content.stringOr("notification_type", "");
				if (!kind.isEmpty() && !"ring".equals(kind) && !"notify".equals(kind)) {
					return Signal.HIDDEN;
				}
				return new Signal(Part.START, "video".equals(intent(content)), false);
			}
			case "m.call.answer" -> {
				return new Signal(Part.JOINED, false, false);
			}
			case "m.call.hangup" -> {
				return new Signal(Part.END, false, false);
			}
			case "m.call.reject", "org.matrix.msc4310.rtc.decline" -> {
				return new Signal(Part.END, false, true);
			}
			case "org.matrix.msc3401.call.member" -> {
				if (!content.has("application")) {
					return new Signal(Part.END, false, false);
				}
				if (content.has("m.call.intent")) {
					return new Signal(Part.START, "video".equals(intent(content)), false);
				}
				return new Signal(Part.JOINED, false, false);
			}
			default -> {
				return Signal.NONE;
			}
		}
	}

	public static boolean isCall(String type) {
		return type != null && (type.startsWith("m.call.") || type.startsWith("org.matrix.msc3401.call") || type.startsWith("org.matrix.msc4075.") || type.startsWith("org.matrix.msc4310."));
	}

	private static String intent(JsonObject content) {
		String intent = content.stringOr("m.call.intent", "");
		return intent.isEmpty() ? content.stringOr("org.matrix.msc3079.call_intent", "") : intent;
	}

	private static JsonObject content(String json) {
		try {
			return Json.parse(json).asObject();
		} catch (JsonParseException | IllegalStateException | NullPointerException e) {
			return Json.object();
		}
	}
}
