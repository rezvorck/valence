package ru.rezvorck.valence.notification;

import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.io.IOException;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.util.Logger;

public class NotificationActions extends BroadcastReceiver {
	private static final String TAG = "Notif";
	private static final String ACTION_READ = "ru.rezvorck.valence.action.READ";
	private static final String ACTION_REPLY = "ru.rezvorck.valence.action.REPLY";
	private static final String EXTRA_ROOM = "room";
	private static final String EXTRA_EVENT = "event";
	private static final String EXTRA_TEXT = "text";
	private static final String ACTION_RETRY = "ru.rezvorck.valence.action.RETRY";
	private static final String ACTION_CANCEL = "ru.rezvorck.valence.action.CANCEL";
	private static final String EXTRA_TXN = "txn";
	private static final String ACTION_UPDATE_DISMISSED = "ru.rezvorck.valence.action.UPDATE_DISMISSED";
	private static final String EXTRA_TAG = "tag";

	public static PendingIntent updateDismissed(Context context, String tag) {
		Intent intent = new Intent(context, NotificationActions.class).setAction(ACTION_UPDATE_DISMISSED).putExtra(EXTRA_TAG, tag);
		return PendingIntent.getBroadcast(context, ("update:" + tag).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	static PendingIntent retry(Context context, String transactionId) {
		Intent intent = new Intent(context, NotificationActions.class).setAction(ACTION_RETRY).putExtra(EXTRA_TXN, transactionId);
		return PendingIntent.getBroadcast(context, ("retry:" + transactionId).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	static PendingIntent cancel(Context context, String transactionId) {
		Intent intent = new Intent(context, NotificationActions.class).setAction(ACTION_CANCEL).putExtra(EXTRA_TXN, transactionId);
		return PendingIntent.getBroadcast(context, ("cancel:" + transactionId).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	static PendingIntent read(Context context, String roomId, String eventId) {
		Intent intent = new Intent(context, NotificationActions.class).setAction(ACTION_READ)
				.putExtra(EXTRA_ROOM, roomId)
				.putExtra(EXTRA_EVENT, eventId);
		return PendingIntent.getBroadcast(context, ("read:" + roomId).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	static PendingIntent reply(Context context, String roomId) {
		Intent intent = new Intent(context, NotificationActions.class).setAction(ACTION_REPLY).putExtra(EXTRA_ROOM, roomId);
		return PendingIntent.getBroadcast(context, ("reply:" + roomId).hashCode(), intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
	}

	static RemoteInput remoteInput(Context context) {
		return new RemoteInput.Builder(EXTRA_TEXT).setLabel(context.getString(R.string.notification_reply)).build();
	}

	@Override
	public void onReceive(Context context, Intent intent) {
		PendingResult pending = goAsync();
		AppContainer container = ValenceApp.container(context);
		if (ACTION_UPDATE_DISMISSED.equals(intent.getAction())) {
			String tag = intent.getStringExtra(EXTRA_TAG);
			container.settings().setUpdateDismissed(tag == null ? "" : tag, System.currentTimeMillis());
			Logger.i(TAG, "the update notification is dismissed: " + tag);
			pending.finish();
			return;
		}
		String transactionId = intent.getStringExtra(EXTRA_TXN);
		if (transactionId != null) {
			if (ACTION_RETRY.equals(intent.getAction())) {
				Logger.i(TAG, "the send is retried from the notification: " + transactionId);
				container.outbox().retry(transactionId);
			} else if (ACTION_CANCEL.equals(intent.getAction())) {
				Logger.i(TAG, "the send is cancelled from the notification: " + transactionId);
				container.outbox().cancel(transactionId);
			}
			pending.finish();
			return;
		}
		Session session = container.sessions().get();
		String roomId = intent.getStringExtra(EXTRA_ROOM);
		String eventId = intent.getStringExtra(EXTRA_EVENT);
		if (session == null || roomId == null) {
			pending.finish();
			return;
		}
		CharSequence typed = null;
		if (ACTION_REPLY.equals(intent.getAction())) {
			android.os.Bundle results = RemoteInput.getResultsFromIntent(intent);
			typed = results == null ? null : results.getCharSequence(EXTRA_TEXT);
		}
		String text = typed == null ? null : typed.toString().trim();
		container.executors().network.execute(() -> {
			try {
				if (text != null && !text.isEmpty()) {
					JsonObject body = Json.object().put("msgtype", "m.text").put("body", text);
					container.outbox().enqueue(roomId, "m.room.message", body, session.userId());
				}
				if (eventId != null) {
					container.executors().db.execute(() -> {
						container.database().rooms().clearUnread(roomId);
						container.database().rooms().setFullyRead(roomId, eventId);
						container.db().touch("rooms");
					});
					try {
						new RoomApi(container.api()).markRead(roomId, eventId);
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the read marker of a notification failed", e);
					}
				}
			} catch (RuntimeException e) {
				Logger.w(TAG, "a notification action failed", e);
			} finally {
				Notifications.dismiss(context, roomId);
				pending.finish();
			}
		});
	}
}
