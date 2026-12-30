package ru.rezvorck.valence.util;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import java.util.Map;
import java.util.function.Consumer;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class Updates {
	private static final String TAG = "App";
	public static final String RELEASES = "https://github.com/rezvorck/valence/releases";
	private static final String LATEST = "https://api.github.com/repos/rezvorck/valence/releases/latest";
	private static final String CHANNEL = "updates";
	private static final int ID = 0x55500001;
	private static final long INTERVAL = 24 * 60 * 60 * 1000L;

	private Updates() {}

	public static void check(Context context, boolean force, Consumer<String> done) {
		ru.rezvorck.valence.app.AppContainer container = ValenceApp.container(context);
		long now = System.currentTimeMillis();
		if (!force && now - container.settings().lastUpdateCheck() < INTERVAL) {
			if (done != null) {
				done.accept(null);
			}
			return;
		}
		container.settings().setLastUpdateCheck(now);
		container.executors().network.execute(() -> {
			String fresh = null;
			try {
				ru.rezvorck.valence.net.HttpResponse answer = container.http().get(LATEST, Map.of("Accept", "application/vnd.github+json", "User-Agent", "Valence"));
				if (!answer.isSuccessful()) {
					Logger.w(TAG, "the update check: HTTP " + answer.code());
				} else {
					JsonObject release = Json.parse(answer.body()).asObject();
					String tag = release.stringOr("tag_name", null);
					if (tag != null && newer(tag, container.versionName())) {
						fresh = tag;
						boolean postponed = tag.equals(container.settings().updateDismissed()) && now - container.settings().updateDismissedAt() < INTERVAL;
						if (postponed) {
							Logger.i(TAG, "the update notification of " + tag + " was dismissed today: it returns tomorrow");
						} else {
							notify(context, tag, release.stringOr("html_url", RELEASES));
						}
					}
					Logger.i(TAG, "the latest release is " + tag + ", the installed is " + container.versionName());
				}
			} catch (Exception e) {
				Logger.w(TAG, "the update check failed", e);
			}
			if (done != null) {
				String found = fresh;
				container.executors().postToMain(() -> done.accept(found));
			}
		});
	}

	public static boolean newer(String tag, String current) {
		String[] a = tag.replaceAll("^[vV]", "").split("[.+-]");
		String[] b = current.replaceAll("^[vV]", "").split("[.+-]");
		for (int i = 0; i < Math.min(a.length, b.length); i++) {
			try {
				int left = Integer.parseInt(a[i]);
				int right = Integer.parseInt(b[i]);
				if (left != right) {
					return left > right;
				}
			} catch (NumberFormatException e) {
				return !a[i].equals(b[i]);
			}
		}
		return false;
	}

	public static void open(Context context, String url) {
		try {
			context.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
		} catch (RuntimeException e) {
			Logger.w(TAG, "the browser could not be opened", e);
		}
	}

	private static void notify(Context context, String tag, String url) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		manager.createNotificationChannel(new NotificationChannel(CHANNEL, context.getString(R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT));
		PendingIntent open = PendingIntent.getActivity(context, ID, new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
		Notification notification = new Notification.Builder(context, CHANNEL)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(context.getString(R.string.update_available, tag))
				.setContentText(context.getString(R.string.update_open))
				.setContentIntent(open)
				.setDeleteIntent(ru.rezvorck.valence.notification.NotificationActions.updateDismissed(context, tag))
				.setAutoCancel(true)
				.build();
		manager.notify(ID, notification);
	}
}
