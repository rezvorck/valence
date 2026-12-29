package ru.rezvorck.valence.call;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;

public final class WidgetApiHost {
	public interface Bridge {
		JsonObject sendEvent(String type, JsonObject content, String stateKey, Long delayMs, Long stickyMs) throws Exception;

		JsonArray readEvents(String type) throws Exception;

		void sendToDevice(String type, boolean encrypted, JsonObject messages) throws Exception;

		JsonObject openIdToken() throws Exception;

		JsonArray rtcTransports() throws Exception;

		String livekitToken(String serverName, String url, String roomId, String slotId, String memberId) throws Exception;

		void updateDelayedEvent(String delayId, String action) throws Exception;
	}

	public interface Sink {
		void post(String json);

		void close();

		default void log(String line) {}

		default void refused(String action, String type, String message) {}

		default void event(String action) {}
	}

	public static final String READY = "m.ready";

	public static final String CAPABILITIES = "capabilities";

	public static final String UPDATE_STATE = "update_state";
	public static final String NOTIFY_CAPABILITIES = "notify_capabilities";
	public static final String HANGUP = "im.vector.hangup";
	public static final String JOIN = "io.element.join";
	public static final String CLOSE = "io.element.close";

	private static final String[] UNSUPPORTED = {
		"org.matrix.msc4533.rtc_livekit_delegate_delayed_leave",
		"org.matrix.msc4039.download_file",
		"org.matrix.msc4039.upload_file",
	};

	private static final JsonArray VERSIONS = Json.array()
			.add("0.0.1").add("0.0.2").add("org.matrix.msc2762").add("org.matrix.msc2762_update_state")
			.add("org.matrix.msc2871").add("org.matrix.msc2873").add("org.matrix.msc2931").add("org.matrix.msc2974")
			.add("org.matrix.msc2876").add("org.matrix.msc3819").add("town.robin.msc3846").add("org.matrix.msc3869")
			.add("org.matrix.msc3973").add("org.matrix.msc4039").add("org.matrix.msc4515").add("org.matrix.msc4533");

	private interface Work {
		JsonObject run() throws Exception;
	}

	private final Bridge bridge;
	private final Executor worker;
	private final String widgetId;
	private final Sink sink;
	private long counter;
	private boolean readySent;
	private boolean capabilitiesSent;

	private volatile boolean negotiated;

	public WidgetApiHost(Bridge bridge, Executor worker, String widgetId, Sink sink) {
		this.bridge = bridge;
		this.worker = worker;
		this.widgetId = widgetId;
		this.sink = sink;
	}

	public void receive(String json) {
		JsonObject message = parse(json);
		if (message == null) {
			return;
		}
		String action = message.stringOr("action", "");
		String requestId = message.stringOr("requestId", "");
		if (action.isEmpty() || requestId.isEmpty()) {
			return;
		}
		String widget = message.stringOr("widgetId", "");
		if (!widget.isEmpty() && !widget.equals(widgetId)) {
			return;
		}
		if (message.has("response")) {
			sink.event("answered " + action);
			if (CAPABILITIES.equals(action)) {
				JsonObject response = message.objectOr("response", null);
				JsonArray requested = response == null || response.has("error") ? null : response.arrayOr("capabilities", null);
				if (requested != null) {
					notifyCapabilities(Json.object().put("capabilities", requested));
				}
			}
			return;
		}
		if (!"fromWidget".equals(message.stringOr("api", ""))) {
			return;
		}
		JsonObject data = message.objectOr("data", Json.object());
		sink.log("<- " + action + " " + describe(data));
		switch (action) {
			case "content_loaded" -> {
				reply(message, Json.object());
				ready();
				sink.event("content_loaded");
			}
			case "supported_api_versions" -> {
				reply(message, Json.object().put("supported_versions", VERSIONS));

				capabilities();
			}
			case "org.matrix.msc2974.request_capabilities" -> {
				reply(message, Json.object());
				notifyCapabilities(data);
			}
			case "send_event" -> async(message, () -> bridge.sendEvent(data.stringOr("type", ""), data.objectOr("content", Json.object()),
					data.stringOr("state_key", null), data.longOr("delay", null), data.longOr("sticky_duration_ms", null)));
			case "org.matrix.msc2876.read_events" -> async(message, () -> Json.object().put("events", bridge.readEvents(data.stringOr("type", "*"))));
			case "send_to_device" -> async(message, () -> {
				bridge.sendToDevice(data.stringOr("type", ""), data.boolOr("encrypted", false), data.objectOr("messages", Json.object()));
				return Json.object();
			});
			case "get_openid" -> async(message, () -> bridge.openIdToken().put("state", "allowed"));
			case "org.matrix.msc4515.get_rtc_transports" -> async(message, () -> Json.object().put("rtc_transports", bridge.rtcTransports()));
			case "org.matrix.msc4533.rtc_livekit_get_token" -> async(message, () -> Json.object().put("jwt", bridge.livekitToken(
					data.stringOr("server_name", ""), data.stringOr("url", ""), data.stringOr("room_id", ""), data.stringOr("slot_id", ""),
					data.stringOr("member_id", ""))));
			case "org.matrix.msc4157.update_delayed_event" -> async(message, () -> {
				bridge.updateDelayedEvent(data.stringOr("delay_id", ""), data.stringOr("action", ""));
				return Json.object();
			});
			case "set_always_on_screen" -> reply(message, Json.object().put("success", true));
			case "io.element.device_mute" -> reply(message, data);
			case CLOSE -> {
				reply(message, Json.object());
				sink.close();
			}
			case JOIN, HANGUP, "io.element.call.startswithvideo", "io.element.send_feedback" -> {
				reply(message, Json.object());
				sink.event(action);
			}
			default -> {
				sink.log("   not supported");
				fail(message, "unsupported action " + action);
			}
		}
	}

	public void roomEvent(String roomId, String eventId, String type, String sender, long originServerTs, JsonObject content, String stateKey) {
		JsonObject data = Json.object().put("room_id", roomId).put("event_id", eventId).put("type", type).put("sender", sender == null ? "" : sender)
				.put("origin_server_ts", originServerTs).put("content", content);
		if (stateKey != null) {
			data.put("state_key", stateKey);
		}
		request("send_event", data);
	}

	public void updateState(JsonArray state) {
		request(UPDATE_STATE, Json.object().put("state", state));
	}

	public void toDevice(String type, String sender, JsonObject content) {
		toDevice(type, sender, content, false);
	}

	public void toDevice(String type, String sender, JsonObject content, boolean encrypted) {
		request("send_to_device", Json.object().put("type", type).put("sender", sender == null ? "" : sender).put("content", content).put("encrypted", encrypted));
	}

	public void hangup() {
		request(HANGUP, Json.object());
	}

	public void join() {
		request(JOIN, Json.object());
	}

	private void ready() {
		if (!readySent) {
			readySent = true;
			request(READY, Json.object());
		}
	}

	public boolean negotiated() {
		return negotiated;
	}

	public void readyAgain() {
		readySent = false;
		capabilitiesSent = false;
		ready();
		capabilities();
	}

	private void capabilities() {
		if (!capabilitiesSent) {
			capabilitiesSent = true;
			request(CAPABILITIES, Json.object());
		}
	}

	private void notifyCapabilities(JsonObject data) {
			negotiated = true;
		JsonArray requested = data.arrayOr("capabilities", Json.array());
		List<String> approved = new ArrayList<>();
		for (String capability : requested.strings()) {
			boolean unsupported = false;
			for (String name : UNSUPPORTED) {
				unsupported |= name.equals(capability);
			}
			if (!unsupported) {
				approved.add(capability);
			}
		}
		sink.log("   capabilities: " + requested.size() + " requested, " + approved.size() + " approved");
		JsonArray approvedJson = Json.array();
		for (String capability : approved) {
			approvedJson.add(capability);
		}
		request(NOTIFY_CAPABILITIES, Json.object().put("requested", requested).put("approved", approvedJson));

		sink.event("negotiated");
	}

	private void reply(JsonObject request, JsonObject data) {
		sink.post(answer(request, data).toString());
	}

	private void fail(JsonObject request, String message) {
		sink.log("   -> error: " + message);
		if (message != null && message.contains("M_FORBIDDEN") && !message.contains("delayed events")) {
			JsonObject data = request.objectOr("data", Json.object());
			sink.refused(request.stringOr("action", ""), data.stringOr("type", null), message);
		}
		sink.post(answer(request, Json.object().put("error", Json.object().put("message", message == null ? "failed" : message))).toString());
	}

	private JsonObject answer(JsonObject request, JsonObject response) {
		return build(request.stringOr("api", "fromWidget"), request.stringOr("action", ""), request.stringOr("requestId", ""),
				request.objectOr("data", Json.object()), response);
	}

	private void request(String action, JsonObject data) {
		sink.post(build("toWidget", action, "lite-" + (++counter) + "-" + System.currentTimeMillis(), data, null).toString());
	}

	private JsonObject build(String api, String action, String requestId, JsonObject data, JsonObject response) {
		JsonObject message = Json.object().put("api", api).put("widgetId", widgetId).put("requestId", requestId).put("action", action).put("data", data);
		if (response != null) {
			message.put("response", response);
		}
		return message;
	}

	private void async(JsonObject message, Work work) {
		worker.execute(() -> {
			try {
				JsonObject response = work.run();
				sink.log("   -> " + describe(response));
				reply(message, response);
			} catch (Exception e) {
				fail(message, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
			}
		});
	}

	private static JsonObject parse(String json) {
		try {
			return Json.parse(json).asObject();
		} catch (JsonParseException | IllegalStateException | NullPointerException e) {
			return null;
		}
	}

	private static String describe(JsonObject object) {
		if (object == null) {
			return "{}";
		}
		String out = object.keys().toString();
		if (object.has("type")) {
			out += " " + object.stringOr("type", "");
		}
		if (object.has("state_key")) {
			out += " state_key=" + object.stringOr("state_key", "");
		}
		return out;
	}
}
