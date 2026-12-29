package ru.rezvorck.valence.matrix.model;

import ru.rezvorck.valence.util.Forms;

public final class ElementCallUrl {
	public static final String DEFAULT_SERVER = "https://valence.rezvorck.ru/valence/call";

	public static final String MIRROR = "https://rezvorck.github.io/valence/call";
	public static final String UPSTREAM = "https://call.element.io";

	public static final String START = "start_call";
	public static final String JOIN = "join_existing";
	public static final String START_VOICE = "start_call_voice";
	public static final String JOIN_VOICE = "join_existing_voice";
	public static final String START_DM = "start_call_dm";
	public static final String START_DM_VOICE = "start_call_dm_voice";
	public static final String JOIN_DM = "join_existing_dm";
	public static final String JOIN_DM_VOICE = "join_existing_dm_voice";

	private ElementCallUrl() {}

	public static String intent(boolean direct, boolean active, boolean audio) {
		if (direct) {
			if (active) {
				return audio ? JOIN_DM_VOICE : JOIN_DM;
			}
			return audio ? START_DM_VOICE : START_DM;
		}
		if (active) {
			return audio ? JOIN_VOICE : JOIN;
		}
		return audio ? START_VOICE : START;
	}

	public static String build(String server, String roomId, String widgetId, String userId, String deviceId, String baseUrl,
			String lang, String theme, String fontScale, String intent) {
		String base = server == null || server.isBlank() ? DEFAULT_SERVER : server.trim();
		while (base.endsWith("/")) {
			base = base.substring(0, base.length() - 1);
		}
		StringBuilder url = new StringBuilder(base).append("/room#?roomId=").append(Forms.encodeComponent(roomId))
				.append("&widgetId=").append(Forms.encodeComponent(widgetId))
				.append("&parentUrl=").append(Forms.encodeComponent(base))
				.append("&userId=").append(Forms.encodeComponent(userId))
				.append("&deviceId=").append(Forms.encodeComponent(deviceId))
				.append("&baseUrl=").append(Forms.encodeComponent(baseUrl));
		if (lang != null && !lang.isEmpty()) {
			url.append("&lang=").append(Forms.encodeComponent(lang));
		}
		if (theme != null && !theme.isEmpty()) {
			url.append("&theme=").append(Forms.encodeComponent(theme));
		}
		if (fontScale != null && !fontScale.isEmpty()) {
			url.append("&fontScale=").append(Forms.encodeComponent(fontScale));
		}
		url.append("&background=solid");
		return url.append("&intent=").append(intent).toString();
	}
}
