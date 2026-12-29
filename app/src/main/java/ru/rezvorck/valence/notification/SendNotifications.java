package ru.rezvorck.valence.notification;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.util.Logger;

public final class SendNotifications {
	private static final String TAG = "Notif";
	private static final String CHANNEL_ID = "sending";

	private SendNotifications() {}

	public static void sending(String transactionId, String label) {
		Context context = ValenceApp.context();
		NotificationManager manager = context == null ? null : context.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, context.getString(R.string.send_notification_channel), NotificationManager.IMPORTANCE_LOW));
		Notification notification = new Notification.Builder(context, CHANNEL_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(context.getString(R.string.send_notification_sending, label == null || label.isEmpty() ? context.getString(R.string.send_notification_message) : label))
				.setProgress(0, 0, true)
				.setOnlyAlertOnce(true)
				.setPriority(Notification.PRIORITY_LOW)
				.setContentIntent(PendingIntent.getActivity(context, 0, context.getPackageManager().getLaunchIntentForPackage(context.getPackageName()), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
				.setDeleteIntent(NotificationActions.cancel(context, transactionId))
				.build();
		manager.notify(id(transactionId), notification);
		Logger.i(TAG, "the sending notification is shown for " + transactionId);
	}

	public static void failed(String transactionId, String label) {
		Context context = ValenceApp.context();
		NotificationManager manager = context == null ? null : context.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, context.getString(R.string.send_notification_channel), NotificationManager.IMPORTANCE_DEFAULT));
		Notification notification = new Notification.Builder(context, CHANNEL_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(context.getString(R.string.send_notification_failed, label == null || label.isEmpty() ? context.getString(R.string.send_notification_message) : label))
				.setAutoCancel(true)
				.addAction(new Notification.Action.Builder(null, context.getString(R.string.send_notification_retry), NotificationActions.retry(context, transactionId)).build())
				.setContentIntent(PendingIntent.getActivity(context, 0, context.getPackageManager().getLaunchIntentForPackage(context.getPackageName()), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE))
				.setDeleteIntent(NotificationActions.cancel(context, transactionId))
				.build();
		manager.notify(id(transactionId), notification);
		Logger.i(TAG, "the failed notification is shown for " + transactionId);
	}

	public static void done(String transactionId) {
		Context context = ValenceApp.context();
		NotificationManager manager = context == null ? null : context.getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.cancel(id(transactionId));
		}
	}

	private static int id(String transactionId) {
		return 0x5E000000 | (transactionId.hashCode() & 0xFFFFF);
	}
}
