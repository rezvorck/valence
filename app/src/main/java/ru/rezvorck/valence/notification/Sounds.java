package ru.rezvorck.valence.notification;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.RingtoneManager;
import android.net.Uri;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.call.Calls;
import ru.rezvorck.valence.util.Logger;

public final class Sounds {
	public static final int NOTIFICATION = 0;
	public static final int RINGTONE = 1;

	public static final int PICK_NOTIFICATION = 71;
	public static final int PICK_RINGTONE = 72;

	public static final String NOTIFICATION_ROW = "notification_sound";
	public static final String RINGTONE_ROW = "call_ringtone";

	private static final String TAG = "Sound";

	private Sounds() {}

	public static Uri uri(Context context, int kind) {
		String chosen = stored(context, kind);
		if (!chosen.isEmpty()) {
			return Uri.parse(chosen);
		}
		return kind == RINGTONE ? android.provider.Settings.System.DEFAULT_RINGTONE_URI : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
	}

	public static String name(Context context, int kind) {
		String chosen = stored(context, kind);
		if (chosen.isEmpty()) {
			return context.getString(R.string.settings_sound_default);
		}
		try {
			android.media.Ringtone tone = RingtoneManager.getRingtone(context, Uri.parse(chosen));
			String title = tone == null ? null : tone.getTitle(context);
			return title == null || title.isEmpty() ? context.getString(R.string.settings_sound_custom) : title;
		} catch (RuntimeException e) {
			return context.getString(R.string.settings_sound_custom);
		}
	}

	public static boolean pick(Activity activity, int kind, int requestCode) {
		Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
		int type = kind == RINGTONE ? RingtoneManager.TYPE_RINGTONE : RingtoneManager.TYPE_NOTIFICATION;
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, activity.getString(kind == RINGTONE ? R.string.settings_call_ringtone : R.string.settings_notification_sound));
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, kind == RINGTONE ? android.provider.Settings.System.DEFAULT_RINGTONE_URI : RingtoneManager.getDefaultUri(type));
		String chosen = stored(activity, kind);
		intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, chosen.isEmpty() ? null : Uri.parse(chosen));
		if (intent.resolveActivity(activity.getPackageManager()) == null) {
			Logger.w(TAG, "the system has no sound picker");
			android.widget.Toast.makeText(activity, R.string.settings_sound_picker_missing, android.widget.Toast.LENGTH_LONG).show();
			return false;
		}
		activity.startActivityForResult(intent, requestCode);
		return true;
	}

	@Nullable
	public static Uri picked(int resultCode, @Nullable Intent data) {
		if (resultCode != Activity.RESULT_OK || data == null) {
			return null;
		}
		return data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
	}

	public static void save(Context context, int kind, @Nullable Uri chosen) {
		Settings settings = ValenceApp.container(context).settings();
		String value = chosen == null ? "" : chosen.toString();
		if (kind == RINGTONE) {
			settings.setCallRingtone(value);
			Calls.applyRingtone(context);
		} else {
			settings.setNotificationSound(value);
			Notifications.applySound(context);
		}
		Logger.i(TAG, (kind == RINGTONE ? "the ringtone" : "the notification sound") + " is " + (chosen == null ? "the system default" : "custom (" + chosen.getScheme() + ")"));
	}

	private static String stored(Context context, int kind) {
		return kind == RINGTONE ? ValenceApp.container(context).settings().callRingtone() : ValenceApp.container(context).settings().notificationSound();
	}

	public static void sound(android.app.NotificationChannel channel, Context context, int kind) {
		String stored = stored(context, kind);
		if (stored.isEmpty()) {
			return;
		}
		channel.setSound(Uri.parse(stored), new android.media.AudioAttributes.Builder()
				.setUsage(kind == RINGTONE ? android.media.AudioAttributes.USAGE_NOTIFICATION_RINGTONE : android.media.AudioAttributes.USAGE_NOTIFICATION)
				.build());
	}

	public static String channelId(Context context, String base, int kind) {
		String value = stored(context, kind);
		return value.isEmpty() ? base : base + "_" + Integer.toHexString(value.hashCode() & 0x7fffffff);
	}

	public static void prune(android.app.NotificationManager manager, String base, String keep) {
		for (android.app.NotificationChannel channel : manager.getNotificationChannels()) {
			if (channel.getId().startsWith(base) && !channel.getId().equals(keep)) {
				manager.deleteNotificationChannel(channel.getId());
				Logger.i(TAG, "the channel " + channel.getId() + " of an earlier sound is deleted");
			}
		}
	}
}
