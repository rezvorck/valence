package ru.rezvorck.valence.media;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.util.Logger;

public final class TransferService extends Service {
	private static final String TAG = "Transfer";
	private static final String CHANNEL_ID = "transfers";
	private static final int NOTIFICATION_ID = 1002;

	private static final Map<Integer, String> running = new LinkedHashMap<>();
	private static int next;
	private static TransferService instance;

	public static int begin(Context context, @Nullable String label) {
		int token;
		synchronized (TransferService.class) {
			token = ++next;
			running.put(token, label);
			if (running.size() == 1) {
			NotificationManager manager = (NotificationManager) context.getSystemService(NOTIFICATION_SERVICE);
			Logger.i(TAG, "a download begins: " + label + "; notifications " + (manager == null || manager.areNotificationsEnabled() ? "allowed" : "OFF for the app") + ", running " + running.size());
				try {
					context.getApplicationContext().startForegroundService(new Intent(context, TransferService.class));
				} catch (RuntimeException e) {
					Logger.w(TAG, "the download notification could not be started", e);
				}
			} else {
				refresh();
			}
		}
		return token;
	}

	public static void end(int token) {
		synchronized (TransferService.class) {
			if (!running.containsKey(token)) {
				return;
			}
			running.remove(token);
			if (running.isEmpty()) {
				if (instance != null) {
					instance.stopForeground(STOP_FOREGROUND_REMOVE);
					instance.stopSelf();
				}
			} else {
				refresh();
			}
		}
	}

	private static void refresh() {
		if (instance != null) {
			instance.notifyText();
		}
	}

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@Override
	public void onCreate() {
		super.onCreate();
		instance = this;
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		try {
			Notification notification = notification();
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
				startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
			} else {
				startForeground(NOTIFICATION_ID, notification);
			}
			Logger.i(TAG, "the download notification is shown: " + notificationText());
		} catch (RuntimeException e) {
			Logger.w(TAG, "startForeground failed", e);
			stopSelf();
			return START_NOT_STICKY;
		}
		synchronized (TransferService.class) {
			if (running.isEmpty()) {
				stopForeground(STOP_FOREGROUND_REMOVE);
				stopSelf();
			}
		}
		return START_NOT_STICKY;
	}

	@Override
	public void onDestroy() {
		Logger.i(TAG, "the download notification is gone; running " + running.size());
		instance = null;
		super.onDestroy();
	}

	private void notifyText() {
		NotificationManager manager = getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.notify(NOTIFICATION_ID, notification());
		}
	}

	private Notification notification() {
		NotificationManager manager = getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, getString(R.string.transfer_notification_channel), NotificationManager.IMPORTANCE_LOW));
		}
		return build(notificationText());
	}

	private String notificationText() {
		String text;
		synchronized (TransferService.class) {
			if (running.size() == 1) {
				String label = running.values().iterator().next();
				text = getString(R.string.transfer_notification_one, label == null ? getString(R.string.transfer_notification_file) : label);
			} else if (running.isEmpty()) {
				text = getString(R.string.transfer_notification_one, getString(R.string.transfer_notification_file));
			} else {
				text = getResources().getQuantityString(R.plurals.transfer_notification_many, running.size(), running.size());
			}
		}
		return text;
	}

	private Notification build(String text) {
		return new Notification.Builder(this, CHANNEL_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(getString(R.string.app_name))
				.setContentText(text)
				.setOngoing(true)
				.setOnlyAlertOnce(true)
				.setPriority(Notification.PRIORITY_MIN)
				.build();
	}
}
