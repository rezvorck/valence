package ru.rezvorck.valence.ui.home;

import android.app.Activity;
import android.app.AlertDialog;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.RoomAccountDataEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.util.Logger;

public final class RoomMenu {
	private static final String TAG = "Home";

	private RoomMenu() {}

	public static void show(Activity activity, AppContainer container, RoomEntity room, boolean muted, String title) {
		boolean unread = room.notificationCount > 0 || room.highlightCount > 0;
		List<String> items = new ArrayList<>();
		if (unread) {
			items.add(activity.getString(R.string.room_action_read_all));
		}
		items.add(activity.getString(room.isFavorite ? R.string.room_action_unfavourite : R.string.room_action_favourite));
		items.add(activity.getString(muted ? R.string.room_action_unmute : R.string.room_action_mute));
		items.add(activity.getString(R.string.room_action_leave));
		int read = unread ? 0 : -1;
		new AlertDialog.Builder(activity)
				.setTitle(title)
				.setItems(items.toArray(new String[0]), (dialog, which) -> {
					if (which == read) {
						markRead(activity, container, room);
					} else if (which == read + 1) {
						setTag(activity, container, room, RoomApi.TAG_FAVOURITE, !room.isFavorite);
					} else if (which == read + 2) {
						ru.rezvorck.valence.ui.RoomNotifications.toggleMute(activity, container, room);
					} else {
						confirmLeave(activity, container, room, title);
					}
				})
				.show();
	}

	private static void markRead(Activity activity, AppContainer container, RoomEntity room) {
		ru.rezvorck.valence.notification.Notifications.dismiss(activity, room.roomId);
		EventEntity last;
		try {
			List<EventEntity> latest = container.executors().db.submit(() -> container.database().events().latest(room.roomId, 1)).get();
			last = latest.isEmpty() ? null : latest.get(0);
		} catch (InterruptedException | java.util.concurrent.ExecutionException | RuntimeException e) {
			last = null;
		}
		final EventEntity marker = last;
		container.executors().db.execute(() -> {
			container.database().rooms().clearUnread(room.roomId);
			if (marker != null) {
				container.database().rooms().setFullyRead(room.roomId, marker.eventId);
			}
			container.db().touch("rooms");
		});
		if (last != null && container.api() != null) {
			String eventId = last.eventId;
			container.executors().network.execute(() -> {
				try {
					new RoomApi(container.api()).readMarkers(room.roomId, eventId);
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "the read marker of " + room.roomId + " could not be sent", e);
				}
			});
		}
		Logger.i(TAG, "the room " + room.roomId + " is marked read from the list");
	}

	private static void setTag(Activity activity, AppContainer container, RoomEntity room, String tag, boolean enabled) {
		if (container.api() == null || container.sessions().get() == null) {
			return;
		}
		String selfUserId = container.sessions().get().userId();
		container.executors().network.execute(() -> {
			try {
				JsonObject tags = container.executors().db.submit(() -> {
					RoomAccountDataEntity stored = container.database().roomAccountData().get(room.roomId, "m.tag");
					try {
						return stored == null ? Json.object() : Json.parse(stored.content).asObject().objectOr("tags", Json.object());
					} catch (JsonParseException e) {
						return Json.object();
					}
				}).get();
				JsonObject updated = Json.object();
				for (String key : tags.keys()) {
					if (!key.equals(tag)) {
						updated.put(key, tags.get(key));
					}
				}
				if (enabled) {
					updated.put(tag, Json.object().put("order", "0.5"));
				}
				new RoomApi(container.api()).setTags(selfUserId, room.roomId, updated);
			} catch (Exception e) {
				Logger.w(TAG, "tag update failed", e);
				container.executors().postToMain(() -> android.widget.Toast.makeText(activity, activity.getString(R.string.room_request_failed, e.getMessage()), android.widget.Toast.LENGTH_SHORT).show());
			}
		});
	}

	private static void confirmLeave(Activity activity, AppContainer container, RoomEntity room, String title) {
		new AlertDialog.Builder(activity)
				.setMessage(activity.getString(R.string.leave_confirm, title))
				.setPositiveButton(R.string.room_action_leave, (dialog, which) -> {
					if (container.api() == null) {
						return;
					}
					container.executors().network.execute(() -> {
						try {
							RoomApi api = new RoomApi(container.api());
							api.leave(room.roomId);
							try {
								api.forget(room.roomId);
							} catch (IOException | RuntimeException e) {
								Logger.w(TAG, "forget failed (harmless)", e);
							}
							container.executors().db.execute(() -> {
								container.database().rooms().delete(room.roomId);
								container.db().touch("rooms");
							});
						} catch (IOException | RuntimeException e) {
							Logger.w(TAG, "leave failed", e);
							container.executors().postToMain(() -> android.widget.Toast.makeText(activity, activity.getString(R.string.room_request_failed, e.getMessage()), android.widget.Toast.LENGTH_SHORT).show());
						}
					});
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}
}
