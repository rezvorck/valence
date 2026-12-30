package ru.rezvorck.valence.matrix.model;

import android.content.Context;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.room.RoomActivity;

public record Presence(String state, Long lastActiveAgo, String statusMessage) {

	public static Presence of(ru.rezvorck.valence.json.JsonObject json) {
		Long ago = json.longOr("last_active_ago", null);
		return new Presence(json.stringOr("presence", "offline"), ago == null || ago < 0 ? null : ago, json.stringOr("status_msg", null));
	}

	public boolean online() {
		return "online".equals(state);
	}

	public String describe(Context context, long now) {
		String line;
		if (online()) {
			line = context.getString(R.string.presence_online);
		} else if ("unavailable".equals(state)) {
			line = context.getString(R.string.presence_unavailable);
		} else if (lastActiveAgo != null && now - lastActiveAgo > 0) {
			long at = now - lastActiveAgo;
			String day = RoomActivity.dayLabel(context, at);
			String clock = Screens.timeWithClock(at);
			String today = context.getString(R.string.message_today);
			String yesterday = context.getString(R.string.message_yesterday);
			String when = day.equals(today) ? context.getString(R.string.presence_time_today, clock)
					: day.equals(yesterday) ? context.getString(R.string.presence_time_yesterday, clock) : context.getString(R.string.presence_time_day, day, clock);
			line = context.getString(R.string.presence_last_seen, when);
		} else {
			line = context.getString(R.string.presence_offline);
		}
		return statusMessage == null || statusMessage.isBlank() ? line : line + " · " + statusMessage;
	}
}
