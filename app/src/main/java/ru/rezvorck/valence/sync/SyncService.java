package ru.rezvorck.valence.sync;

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

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;

public class SyncService extends Service {
	private static final String CHANNEL_ID = "sync";
	private static final int NOTIFICATION_ID = 1001;

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		Notification notification = notification();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
			startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
		} else {
			startForeground(NOTIFICATION_ID, notification);
		}
		AppContainer container = ValenceApp.container(this);
		SyncEngine engine = container.syncEngine();
		if (engine == null) {
			stopSelf();
			return START_NOT_STICKY;
		}
		engine.start();
		return START_NOT_STICKY;
	}

	private Notification notification() {
		NotificationManager manager = getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.createNotificationChannel(new NotificationChannel(CHANNEL_ID, getString(R.string.sync_notification_channel), NotificationManager.IMPORTANCE_MIN));
		}
		return new Notification.Builder(this, CHANNEL_ID)
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(getString(R.string.app_name))
				.setContentText(getString(R.string.sync_notification_text))
				.setOngoing(true)
				.setPriority(Notification.PRIORITY_MIN)
				.build();
	}

	public static void apply(Context context, boolean enabled) {
		Intent intent = new Intent(context, SyncService.class);
		if (enabled) {
			context.startForegroundService(intent);
		} else {
			context.stopService(intent);
		}
	}
}
