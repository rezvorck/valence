package ru.rezvorck.valence.call;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.util.Logger;

public final class CallService extends Service {
	private static final String TAG = "Call";
	private static final int NOTIFICATION_ID = 0x7ca13;

	@Override
	public void onCreate() {
		super.onCreate();
		NotificationManager manager = getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.createNotificationChannel(new NotificationChannel(Calls.CHANNEL_ONGOING, getString(R.string.call_ongoing_channel), NotificationManager.IMPORTANCE_LOW));
		}
	}

	@Override
	public int onStartCommand(Intent intent, int flags, int startId) {
		String roomId = intent.getStringExtra(CallActivity.EXTRA_ROOM);
		Intent open = new Intent(this, CallActivity.class).putExtra(CallActivity.EXTRA_ROOM, roomId)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
		int pending = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
		Notification.Builder builder = new Notification.Builder(this, Calls.CHANNEL_ONGOING)
				.setSmallIcon(R.drawable.ic_call)
				.setContentTitle(getString(R.string.call_ongoing_title))
				.setContentText(getString(R.string.call_ongoing_text))
				.setContentIntent(PendingIntent.getActivity(this, NOTIFICATION_ID, open, pending))
				.setOngoing(true)
				.setCategory(Notification.CATEGORY_CALL);
		builder.setSound(null, null);
		builder.setVibrate(null);
		Notification notification = builder.build();
		if (Build.VERSION.SDK_INT >= 30) {
			int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
			if (checkSelfPermission(android.Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
				types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
			}
			startForeground(NOTIFICATION_ID, notification, types);
		} else {
			startForeground(NOTIFICATION_ID, notification);
		}
		Logger.i(TAG, "the call service runs in the foreground");
		return START_NOT_STICKY;
	}

	@Override
	public void onDestroy() {
		Logger.i(TAG, "the call service stops");
		super.onDestroy();
	}

	@Nullable
	@Override
	public IBinder onBind(Intent intent) {
		return null;
	}

	static void start(Context context, String roomId) {
		if (Build.VERSION.SDK_INT < 30 || context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
			try {
				context.startForegroundService(new Intent(context, CallService.class).putExtra(CallActivity.EXTRA_ROOM, roomId));
			} catch (RuntimeException e) {
				Logger.w(TAG, "the call service could not start", e);
			}
		}
	}

	static void stop(Context context) {
		try {
			context.stopService(new Intent(context, CallService.class));
		} catch (RuntimeException e) {
			Logger.w(TAG, "the call service could not stop", e);
		}
	}
}
