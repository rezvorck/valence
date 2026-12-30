package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.Toast;

import java.io.IOException;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomTags;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.NotificationMode;
import ru.rezvorck.valence.util.Logger;

public final class RoomNotifications {
	private static final String TAG = "Room";

	public static final String PUSH_RULES = "m.push_rules";
	private static int lastMutedCount = -1;

	private RoomNotifications() {}

	public record Modes(java.util.Set<String> muted, java.util.Set<String> mentions) {}

	public static Modes modes(ru.rezvorck.valence.data.AppDatabase database) {
		ru.rezvorck.valence.data.AccountDataEntity stored = database.accountData().get(PUSH_RULES);
		if (stored == null || stored.content == null) {
			return new Modes(java.util.Set.of(), java.util.Set.of());
		}
		try {
			ru.rezvorck.valence.json.JsonObject global = ru.rezvorck.valence.json.Json.parse(stored.content).asObject().objectOr("global", null);
			return new Modes(NotificationMode.mutedRooms(global), NotificationMode.mentionsRooms(global));
		} catch (ru.rezvorck.valence.json.JsonParseException | IllegalStateException e) {
			Logger.w(TAG, "the stored push rules could not be read", e);
			return new Modes(java.util.Set.of(), java.util.Set.of());
		}
	}

	public static java.util.Set<String> mutedRooms(ru.rezvorck.valence.data.AppDatabase database) {
		ru.rezvorck.valence.data.AccountDataEntity stored = database.accountData().get(PUSH_RULES);
		if (stored == null || stored.content == null) {
			Logger.w(TAG, "the account's push rules are not stored yet: no muted room can be known");
			return java.util.Set.of();
		}
		try {
			ru.rezvorck.valence.json.JsonObject global = ru.rezvorck.valence.json.Json.parse(stored.content).asObject().objectOr("global", null);
			java.util.Set<String> muted = NotificationMode.mutedRooms(global);
			if (muted.size() != lastMutedCount) {
				lastMutedCount = muted.size();
				Logger.i(TAG, "the stored push rules mute " + muted.size() + " room(s)");
			}
			return muted;
		} catch (ru.rezvorck.valence.json.JsonParseException | IllegalStateException e) {
			Logger.w(TAG, "the stored push rules could not be read", e);
			return java.util.Set.of();
		}
	}

	public static void pick(Activity activity, AppContainer container, RoomEntity room) {
		read(activity, container, room, current -> {
			if (activity.isDestroyed() || activity.isFinishing()) {
				return;
			}
			String[] items = {activity.getString(R.string.notify_all), activity.getString(R.string.notify_mentions), activity.getString(R.string.notify_mute)};
			int checked = switch (current) {
				case ALL -> 0;
				case MENTIONS -> 1;
				default -> 2;
			};
			new AlertDialog.Builder(activity)
					.setTitle(R.string.notify_title)
					.setSingleChoiceItems(items, checked, (dialog, which) -> {
						dialog.dismiss();
						apply(activity, container, room, which == 0 ? NotificationMode.ALL : which == 1 ? NotificationMode.MENTIONS : NotificationMode.MUTED);
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		});
	}

	public static void toggleMute(Activity activity, AppContainer container, RoomEntity room) {
		read(activity, container, room, current -> apply(activity, container, room, current == NotificationMode.MUTED ? NotificationMode.ALL : NotificationMode.MUTED));
	}

	public static int label(NotificationMode mode) {
		return switch (mode) {
			case ALL -> R.string.notify_all;
			case MENTIONS -> R.string.notify_mentions;
			default -> R.string.notify_mute;
		};
	}

	public static void read(Activity activity, AppContainer container, RoomEntity room, java.util.function.Consumer<NotificationMode> then) {
		read(activity, container, room, then, false);
	}

	public static void read(Activity activity, AppContainer container, RoomEntity room, java.util.function.Consumer<NotificationMode> then, boolean quiet) {
		container.executors().db.execute(() -> {
			JsonObject stored = ru.rezvorck.valence.data.PushRuleModes.global(container.database());
			NotificationMode local = NotificationMode.of(stored, room.roomId);
			if (stored != null) {
				container.executors().postToMain(() -> {
					if (!activity.isDestroyed() && !activity.isFinishing()) {
						then.accept(local);
					}
				});
			}
			refresh(container, room, global -> {
				NotificationMode fresh = NotificationMode.of(global, room.roomId);
				if (stored == null || fresh != local) {
					container.executors().postToMain(() -> {
						if (!activity.isDestroyed() && !activity.isFinishing()) {
							then.accept(fresh);
						}
					});
				}
			}, quiet ? null : failure -> container.executors().postToMain(() -> {
				if (!activity.isDestroyed() && !activity.isFinishing()) {
					Toast.makeText(activity, activity.getString(R.string.room_request_failed, failure), Toast.LENGTH_LONG).show();
				}
			}));
		});
	}

	private static void refresh(AppContainer container, RoomEntity room, java.util.function.Consumer<JsonObject> then, java.util.function.Consumer<String> failure) {
		container.executors().network.execute(() -> {
			try {
				JsonObject global = new RoomApi(container.api()).pushRules().objectOr("global", null);
				container.executors().db.execute(() -> ru.rezvorck.valence.data.PushRuleModes.store(container.database(), global));
				Logger.i(TAG, "notifications of " + room.roomId + " are " + NotificationMode.of(global, room.roomId) + "; the mention rules of the account: " + describeMentionRules(global));
				then.accept(global);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the push rules could not be read", e);
				if (failure != null) {
					failure.accept(e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
				}
			}
		});
	}

	private static void apply(Activity activity, AppContainer container, RoomEntity room, NotificationMode mode) {
		container.executors().db.execute(() -> {
			JsonObject stored = ru.rezvorck.valence.data.PushRuleModes.global(container.database());
			container.executors().network.execute(() -> {
				int done;
				try {
					RoomApi api = new RoomApi(container.api());
					JsonObject global = stored != null ? stored : api.pushRules().objectOr("global", null);
					for (NotificationMode.Change change : NotificationMode.changes(global, room.roomId, mode)) {
						if (change.put()) {
							api.putPushRule(change.kind(), change.ruleId(), change.conditions(), change.actions());
						} else {
							api.deletePushRule(change.kind(), change.ruleId());
						}
					}

					java.util.List<String> off = NotificationMode.disabledMentionRules(global);
					for (String rule : off) {
						api.enablePushRule("override", rule, true);
					}
					if (!off.isEmpty()) {
						Logger.i(TAG, "the mention rules switched back on: " + off);
					}
					Logger.i(TAG, "notifications of " + room.roomId + ": " + mode);
					try {
						JsonObject fresh = api.pushRules().objectOr("global", null);
						container.executors().db.execute(() -> ru.rezvorck.valence.data.PushRuleModes.store(container.database(), fresh));
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the push rules could not be re-read after the change", e);
					}
					done = switch (mode) {
						case ALL -> R.string.notify_set_all;
						case MENTIONS -> R.string.notify_set_mentions;
						default -> R.string.notify_set_mute;
					};
				} catch (Exception e) {
					Logger.w(TAG, "the notification mode could not be changed", e);
					done = 0;
					String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
					container.executors().postToMain(() -> {
						if (!activity.isDestroyed() && !activity.isFinishing()) {
							Toast.makeText(activity, activity.getString(R.string.room_request_failed, error), Toast.LENGTH_LONG).show();
						}
					});
				}
				if (done != 0) {
					int text = done;
					container.executors().postToMain(() -> {
						if (!activity.isDestroyed() && !activity.isFinishing()) {
							Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
						}
					});
				}
			});
		});
	}

	public static String describeMentionRules(JsonObject global) {
		StringBuilder out = new StringBuilder();
		for (String id : NotificationMode.MENTION_RULES) {
			if (out.length() > 0) {
				out.append(", ");
			}
			JsonObject rule = NotificationMode.rule(global, "override", id);
			out.append(id.substring(".m.rule.".length())).append(rule == null ? "=off" : "=on");
		}
		return out.toString();
	}

	public static void setTag(AppContainer container, String roomId, String tag, boolean enabled) throws Exception {
		String self = container.sessions().get() == null ? null : container.sessions().get().userId();
		if (self == null) {
			return;
		}
		JsonObject updated = RoomTags.with(container.executors().db.submit(() -> RoomTags.read(container.database(), roomId)).get(), tag, enabled);
		new RoomApi(container.api()).setTags(self, roomId, updated);
	}
}
