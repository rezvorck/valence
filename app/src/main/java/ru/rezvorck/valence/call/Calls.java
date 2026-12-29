package ru.rezvorck.valence.call;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Person;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.model.Rtc;
import ru.rezvorck.valence.sync.SyncBatch;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.util.Logger;

public final class Calls {
	private static final String TAG = "Call";

	public static final String CHANNEL_RINGING = "call_ringing_quiet";
	public static final String CHANNEL_ONGOING = "call_ongoing";
	private static final int RINGING_ID = 0x7ca11;
	private static final int MISSED_ID = 0x7ca12;

	private static final long MAX_RING_MS = 60 * 1000L;
	private static final Handler MAIN = new Handler(Looper.getMainLooper());

	public record Ringing(String roomId, String eventId, String sender, boolean video, long expiresAt, long invitedAt) {}

	public interface Page {
		void roomEvent(EventEntity event);

		void toDevice(String type, String sender, JsonObject content, boolean encrypted);
	}

	private static volatile Ringing ringing;

	private static android.media.MediaPlayer ringtone;
	private static Runnable ringTimeout;
	private static volatile String openRoomId;
	private static volatile Page page;
	private static volatile long pageOpenedAt;
	private static final java.util.Map<String, Long> endedAt = new java.util.HashMap<>();
	private static final java.util.Map<String, Long> autoEndedAt = new java.util.HashMap<>();

	private static final List<KeyEvent> KEYS = new ArrayList<>();

	private static volatile boolean keysWanted;

	private static final java.util.Set<String> AHEAD = java.util.concurrent.ConcurrentHashMap.newKeySet();

	private static final long AHEAD_EXPIRES_MS = 120 * 1000L;

	private static final long KEPT_MS = 2 * 60 * 1000L;

	private record KeyEvent(String roomId, String type, String sender, JsonObject content, boolean encrypted, long at) {}

	private Calls() {}

	public static Ringing ringing() {
		return ringing;
	}

	public static String openRoom() {
		return openRoomId;
	}

	public static long pageOpenedAt() {
		return pageOpenedAt;
	}

	public static void page(String roomId, Page open) {
		openRoomId = open == null ? null : roomId;
		page = open;
		pageOpenedAt = open == null ? 0 : android.os.SystemClock.elapsedRealtime();
		if (open == null) {
			keysWanted = false;
			Logger.i(TAG, "the call page is closed");
		} else {
			Logger.i(TAG, "the call page of " + roomId(roomId) + " is open");
		}
		MAIN.post(() -> {
			Activity front = ru.rezvorck.valence.ui.BaseActivity.front();
			if (front != null) {
				CallBanner.sync(front);
			}
		});
	}

	public static void pageClosed(Context context, String roomId, boolean inCall) {
		if (openRoomId == null || !openRoomId.equals(roomId)) {
			return;
		}
		page(roomId, null);
		if (inCall) {
			long now = System.currentTimeMillis();
			endedAt.put(roomId, now);
			autoEndedAt.put(roomId, now);
			endCall(context, roomId, "at once after our own hangup");
		}
	}

	public static boolean endedRecently(String roomId) {
		Long at = endedAt.get(roomId);
		return at != null && System.currentTimeMillis() - at < 120_000L;
	}

	public static void toDeviceForPage(String type, String sender, JsonObject content, boolean encrypted) {
		String room = content.stringOr("room_id", null);
		synchronized (KEYS) {
			KEYS.add(new KeyEvent(room, type, sender, content, encrypted, System.currentTimeMillis()));
			KEYS.removeIf(kept -> System.currentTimeMillis() - kept.at() > KEPT_MS);
			if (KEYS.size() > 100) {
				KEYS.subList(0, KEYS.size() - 100).clear();
			}
		}
		String how = encrypted ? "Olm-decrypted" : "in clear";
		Page open = page;
		if (open != null && keysWanted && room != null && room.equals(openRoomId)) {
			Logger.i(TAG, "a to-device event " + type + " of " + sender + " to the page (" + how + ")");
			MAIN.post(() -> open.toDevice(type, sender, content, encrypted));
		} else {
			Logger.i(TAG, "a to-device event " + type + " of " + sender + " (" + how + ") is kept for the page until its encryption is ready");
		}
	}

	public static void keysReady(String roomId) {
		keysWanted = true;
		Page open = page;
		if (open == null || roomId == null || !roomId.equals(openRoomId)) {
			return;
		}
		List<KeyEvent> kept = new ArrayList<>();
		synchronized (KEYS) {
			for (KeyEvent event : KEYS) {
				if (roomId.equals(event.roomId())) {
					kept.add(event);
				}
			}
			KEYS.removeAll(kept);
		}
		Logger.i(TAG, kept.size() + " key event(s) kept for the page of " + roomId(roomId) + " are given to it");
		for (KeyEvent event : kept) {
			MAIN.post(() -> open.toDevice(event.type(), event.sender(), event.content(), event.encrypted()));
		}
	}

	private static void sendAhead(AppContainer container, String roomId, boolean video) {
		Session session = container.sessions().get();
		if (session == null) {
			return;
		}
		String userId = session.userId();
		String device = session.deviceId();
		String stateKey = "_" + userId + "_" + device + "_m.call";
		AHEAD.add(roomId);
		container.executors().network.execute(() -> {
			try {
				JsonArray transports = null;
				try {
					JsonObject answer = container.api().get("/_matrix/client/v1/rtc/transports").asObject();
					transports = answer.arrayOr("transports", answer.arrayOr("rtc_transports", null));
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "the homeserver's rtc transports could not be read for the membership ahead", e);
				}
				JsonObject content = Json.object().put("application", "m.call").put("call_id", "").put("scope", "m.room").put("device_id", device)
						.put("membershipID", userId + ":" + device).put("expires", AHEAD_EXPIRES_MS).put("m.call.intent", video ? "video" : "audio")
						.put("focus_active", Json.object().put("type", "livekit").put("focus_selection", "multi_sfu"));
				if (transports != null) {
					content.put("foci_preferred", transports);
				}
				container.api().put("/_matrix/client/v3/rooms/" + ru.rezvorck.valence.util.Forms.encodeComponent(roomId) + "/state/" + ru.rezvorck.valence.util.Forms.encodeComponent(Rtc.MEMBER) + "/"
						+ ru.rezvorck.valence.util.Forms.encodeComponent(stateKey), content);
				Logger.i(TAG, "a membership of ours goes ahead of the call page of " + roomId(roomId) + ": the others send their keys to it");
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the membership ahead of the call page could not be sent", e);
			}
		});
	}

	public static boolean sentAhead(String roomId) {
		return AHEAD.remove(roomId);
	}

	public static boolean keysExpected(String roomId) {
		if (!AHEAD.contains(roomId)) {
			return false;
		}
		synchronized (KEYS) {
			for (KeyEvent event : KEYS) {
				if (roomId.equals(event.roomId())) {
					return false;
				}
			}
		}
		return true;
	}

	public static final long STALE_CALL_MS = 2 * 60 * 1000L;

	public static boolean callActive(AppContainer container, String roomId) {
		return callActive(container, roomId, false);
	}

	public static boolean callActive(AppContainer container, String roomId, boolean direct) {
		return callActive(container, roomId, direct, true);
	}

	public static boolean callActive(AppContainer container, String roomId, boolean direct, boolean log) {
		try {
			return container.executors().db.submit((Callable<Boolean>) () -> active(container, roomId, direct, log)).get();
		} catch (Exception e) {
			Logger.w(TAG, "the memberships of " + roomId(roomId) + " could not be read", e);
			return false;
		}
	}

	public static boolean activeOnDb(AppContainer container, String roomId, boolean direct) {
		return active(container, roomId, direct, false);
	}

	public static boolean othersActiveOnDb(AppContainer container, String roomId) {
		return othersIn(container, roomId);
	}

	private static boolean othersIn(AppContainer container, String roomId) {
		EventEntity signal = container.database().events().lastCallStart(roomId);
		long since = signal == null ? 0 : signal.originServerTs - 10 * 1000L;
		Session session = container.sessions().get();
		String self = session == null ? null : session.userId();
		String device = session == null ? null : session.deviceId();
		long now = System.currentTimeMillis();
		for (EventEntity event : container.database().events().stateEvents(roomId)) {
			if ((Rtc.MEMBER.equals(event.type) || "m.rtc.member".equals(event.type)) && event.stateKey != null
					&& event.originServerTs >= since && !Rtc.own(event.stateKey, self, device) && Rtc.live(content(event.content), event.originServerTs, now)) {
				return true;
			}
		}
		return false;
	}

	private static boolean active(AppContainer container, String roomId, boolean direct, boolean log) {
		List<Rtc.Membership> memberships = new ArrayList<>();
		for (EventEntity event : container.database().events().stateEvents(roomId)) {
			if (Rtc.MEMBER.equals(event.type) || "m.rtc.member".equals(event.type)) {
				memberships.add(new Rtc.Membership(event.stateKey, event.sender, content(event.content), event.originServerTs));
			}
		}
		long now = System.currentTimeMillis();
		boolean live = Rtc.callActive(memberships, now);
		if (live && direct) {
			EventEntity last = container.database().events().lastCallSignal(roomId);
			boolean ended = last != null && ("m.call.hangup".equals(last.type) || "m.call.reject".equals(last.type) || "org.matrix.msc4310.rtc.decline".equals(last.type));
			if (last == null || ended || last.originServerTs < now - STALE_CALL_MS) {
				Logger.i(TAG, "the live memberships of " + roomId(roomId) + " come with " + (last == null ? "no call signalling ever" : ended ? "a " + last.type + " as the last signal" : "no call signalling for " + (now - last.originServerTs) / 60000 + " min") + ": a stale call, not a running one");
				live = false;
			}
		}
		if (live && log) {
			StringBuilder who = new StringBuilder();
			for (Rtc.Membership membership : memberships) {
				if (Rtc.live(membership.content(), membership.originServerTs(), now)) {
					who.append(who.length() > 0 ? ", " : "").append(membership.sender()).append(' ').append(membership.stateKey());
				}
			}
			Logger.i(TAG, "a call runs in " + roomId(roomId) + ": the live memberships of " + who);
		}
		return live;
	}

	public static void start(Context context, AppContainer container, String roomId, boolean direct, boolean video) {
		if (container.sessions().get() == null) {
			return;
		}
		boolean active = callActive(container, roomId, direct);
		Logger.i(TAG, "a " + (video ? "video" : "voice") + " call of " + roomId(roomId) + (active ? ": joining the running one" : " is started")
				+ (direct ? " (a personal chat)" : ""));
		if (active) {
			sendAhead(container, roomId, video);
		}
		context.startActivity(new Intent(context, CallActivity.class)
				.putExtra(CallActivity.EXTRA_ROOM, roomId)
				.putExtra(CallActivity.EXTRA_DIRECT, direct)
				.putExtra(CallActivity.EXTRA_AUDIO, !video)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP));
	}

	public static void afterBatch(Context app, AppContainer container, SyncBatch batch) {
		Page open = page;
		String openRoom = openRoomId;
		for (SyncBatch.RoomUpdate update : batch.join.values()) {
			boolean toPage = open != null && update.roomId.equals(openRoom);
			for (SyncBatch.SyncEvent[] events : new SyncBatch.SyncEvent[][] {update.state, update.timeline}) {
				for (SyncBatch.SyncEvent event : events) {
					if (toPage && (pageWants(event.type) || "m.room.encrypted".equals(event.type))) {
						forward(open, container, update.roomId, event.eventId);
					}
					if (!batch.initial && (Rtc.NOTIFICATION.equals(event.type) || "m.room.encrypted".equals(event.type))) {
						consider(app, container, update.roomId, event.eventId);
					}
				}
			}
		}
		if (open != null) {
			for (SyncBatch.SyncEvent event : batch.toDevice) {
				if (Rtc.isRtc(event.type)) {
					MAIN.post(() -> open.toDevice(event.type, event.sender, event.content, false));
				}
			}
		}
		if (!batch.initial) {
			ringEnded(container, batch);
		}
	}

	private static final java.util.Set<String> ROOM_STATE = java.util.Set.of("m.room.create", "m.room.name", "m.room.member", "m.room.encryption",
			"m.room.power_levels", "m.room.avatar", "org.matrix.msc2667.functionality_users");

	private static boolean pageWants(String type) {
		return Rtc.isRtc(type) || ROOM_STATE.contains(type) || type.startsWith("io.element.") || "m.reaction".equals(type)
				|| "m.room.redaction".equals(type) || "org.matrix.rageshake_request".equals(type);
	}

	private static void forward(Page open, AppContainer container, String roomId, String eventId) {
		try {
			EventEntity stored = container.executors().db.submit(() -> container.database().events().get(roomId, eventId)).get();

			if (stored != null && !stored.redacted && pageWants(stored.type)
					&& !EventEntity.locked(stored.decryptionStatus)) {
				MAIN.post(() -> open.roomEvent(stored));
			}
		} catch (Exception e) {
			Logger.w(TAG, "an event of " + roomId(roomId) + " could not be read for the call page", e);
		}
	}

	private static void consider(Context app, AppContainer container, String roomId, String eventId) {
		EventEntity stored;
		try {
			stored = container.executors().db.submit(() -> container.database().events().get(roomId, eventId)).get();
		} catch (Exception e) {
			return;
		}
		if (stored == null || stored.redacted || !Rtc.NOTIFICATION.equals(stored.type)) {
			return;
		}
		if (EventEntity.locked(stored.decryptionStatus)) {
			Logger.i(TAG, "a call notification of " + stored.sender + " in " + roomId(roomId) + " cannot be read yet (decryption " + stored.decryptionStatus + ")");
			return;
		}
		String self = container.syncEngine() == null ? null : container.syncEngine().userId();
		Rtc.Ring ring = Rtc.notification(stored.eventId, stored.sender, self, content(stored.content), stored.originServerTs, System.currentTimeMillis());
		if (ring == null) {
			Logger.i(TAG, "a call notification of " + stored.sender + " in " + roomId(roomId) + " does not ring: not for this account, expired or a silent notice");
			return;
		}
		Ringing current = ringing;
		if (current != null) {
			if (current.eventId().equals(ring.eventId())) {
				return;
			}
			Logger.i(TAG, "another call (" + roomId(current.roomId()) + ") rings already: " + roomId(roomId) + " is a missed call");
			missed(app, container, new Ringing(roomId, ring.eventId(), ring.sender(), ring.video(), ring.expiresAt(), ring.since()));
			return;
		}
		ring(app, container, new Ringing(roomId, ring.eventId(), ring.sender(), ring.video(), ring.expiresAt(), ring.since()));
	}

	private static void ring(Context app, AppContainer container, Ringing call) {
		ringing = call;
		long now = System.currentTimeMillis();
		long ends = Math.min(call.expiresAt(), now + MAX_RING_MS);
		Logger.i(TAG, "an incoming " + (call.video() ? "video" : "voice") + " call of " + call.sender() + " in " + roomId(call.roomId()) + ": rings until " + Logger.time(ends));
		NotificationManager manager = app.getSystemService(NotificationManager.class);
		if (manager != null) {
			channels(app, manager);
			manager.notify(RINGING_ID, ringingNotification(app, call));
		}

		ru.rezvorck.valence.notification.Notifications.dismiss(app, call.roomId());
		playRingtone(app);
		if (ringTimeout != null) {
			MAIN.removeCallbacks(ringTimeout);
		}
		ringTimeout = () -> {
			Ringing current = ringing;
			if (current != null && current.eventId().equals(call.eventId())) {
				Logger.i(TAG, "the call of " + roomId(call.roomId()) + " was not answered in time");
				stopRinging(app, manager);
				missed(app, container, call);
			}
		};
		MAIN.postDelayed(ringTimeout, Math.max(0, ends - now));
		if (BaseActivity.inForeground() && BaseActivity.front() != null) {
			android.app.Activity front = BaseActivity.front();
			MAIN.post(() -> CallBanner.sync(front));
		}
	}

	private static void ringEnded(AppContainer container, SyncBatch batch) {
		Ringing current = ringing;
		if (current == null) {
			return;
		}
		SyncBatch.RoomUpdate update = batch.join.get(current.roomId());
		if (update == null) {
			return;
		}
		String self = container.syncEngine() == null ? null : container.syncEngine().userId();
		String device = container.sessions().get() == null ? null : container.sessions().get().deviceId();
		for (SyncBatch.SyncEvent[] events : new SyncBatch.SyncEvent[][] {update.state, update.timeline}) {
			for (SyncBatch.SyncEvent event : events) {
				if (!Rtc.MEMBER.equals(event.type) && !"m.rtc.member".equals(event.type) && !"m.room.encrypted".equals(event.type)) {
					continue;
				}
				try {
					EventEntity stored = container.executors().db.submit(() -> container.database().events().get(update.roomId, event.eventId)).get();

					if (stored == null || stored.stateKey == null || !Rtc.MEMBER.equals(stored.type) && !"m.rtc.member".equals(stored.type)
							|| EventEntity.locked(stored.decryptionStatus)) {
						continue;
					}
					JsonObject content = content(stored.content);
					if (Rtc.own(stored.stateKey, self, device) && Rtc.joined(content)) {
						Logger.i(TAG, "the call was answered on another device of this account");
						Context front = BaseActivity.front();
						MAIN.post(() -> stopRinging(front, front != null ? front.getSystemService(NotificationManager.class) : null));
					} else if (current.sender().equals(stored.sender) && !Rtc.joined(content) && stored.originServerTs > current.invitedAt()) {
						Logger.i(TAG, "the caller left the call: missed");
						MAIN.post(() -> endedAsMissed(current));
					} else if (current.sender().equals(stored.sender) && !Rtc.joined(content)) {
						Logger.i(TAG, "the caller's leaving of an earlier call is ignored");
					}
				} catch (Exception e) {
				}
			}
		}
	}

	private static void endedAsMissed(Ringing call) {
		Context app = BaseActivity.front();
		NotificationManager manager = app != null ? app.getSystemService(NotificationManager.class) : null;
		if (ringing != null && ringing.eventId().equals(call.eventId())) {
			stopRinging(app, manager);
			if (app != null) {
				missed(app, ValenceApp.container(app), call);
			}
		}
	}

	public static void answer(Context app, Ringing call, boolean video) {
		Logger.i(TAG, "answered: " + (video ? "video" : "voice"));

		stopRinging(app, app.getSystemService(NotificationManager.class));
		start(app, ValenceApp.container(app), call.roomId(), true, video);
	}

	public static void decline(Context app, Ringing call) {
		Logger.i(TAG, "declined: the call of " + roomId(call.roomId()));
		stopRinging(app, app.getSystemService(NotificationManager.class));
		AppContainer container = ValenceApp.container(app);
		consumeCallNotifications(container, call.roomId());
		String self = container.syncEngine() == null ? null : container.syncEngine().userId();
		container.executors().network.execute(() -> {
			try {
				container.outbox().enqueue(call.roomId(), Rtc.DECLINE, Rtc.decline(call.eventId()), self);
			} catch (Exception e) {
				Logger.w(TAG, "the decline could not be sent", e);
			}
		});
	}

	public static void endFromBanner(Context app, String roomId) {
		endCall(app, roomId, "from the banner");
	}

	private static void endCall(Context app, String roomId, String why) {
		AppContainer container = ValenceApp.container(app);
		Session session = container.sessions().get();
		String self = session == null ? null : session.userId();
		container.executors().db.execute(() -> {
			EventEntity last = container.database().events().lastCallSignal(roomId);
			if (last == null) {
				return;
			}
			container.executors().network.execute(() -> {
				try {
					container.outbox().enqueue(roomId, Rtc.DECLINE, Rtc.decline(last.eventId), self);
					Logger.i(TAG, "the call of " + roomId(roomId) + " is ended " + why);
				} catch (Exception e) {
					Logger.w(TAG, "the decline from the banner could not be sent", e);
				}
			});
		});
	}

	public static void consumeCallNotifications(AppContainer container, String roomId) {
		Session session = container.sessions().get();
		if (session == null) {
			return;
		}
		String self = session.userId();
		container.executors().db.execute(() -> {
			try {
				Long order = container.database().events().maxCallNotificationOrder(roomId, self);
				if (order != null && order > container.settings().callConsumed(roomId)) {
					container.settings().setCallConsumed(roomId, order);
					container.db().touch("rooms");
					Logger.i(TAG, "the call notifications of " + roomId(roomId) + " up to now are no unread news");
				}
			} catch (RuntimeException e) {
				Logger.w(TAG, "the call notifications of " + roomId(roomId) + " could not be marked as seen", e);
			}
		});
	}

	private static void playRingtone(Context app) {
		stopRingtone();
		try {
			android.net.Uri uri = ru.rezvorck.valence.notification.Sounds.uri(app, ru.rezvorck.valence.notification.Sounds.RINGTONE);
			android.media.MediaPlayer player = new android.media.MediaPlayer();
			player.setWakeMode(app, android.os.PowerManager.PARTIAL_WAKE_LOCK);
			player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build());
			player.setDataSource(app, uri);
			player.setLooping(true);
			player.prepare();
			player.start();
			ringtone = player;
			Logger.i(TAG, "the ringtone plays: " + ru.rezvorck.valence.notification.Sounds.name(app, ru.rezvorck.valence.notification.Sounds.RINGTONE));
		} catch (IOException | RuntimeException e) {
			Logger.w(TAG, "the ringtone could not be played: " + e);
		}
	}

	private static void stopRingtone() {
		if (ringtone != null) {
			try {
				ringtone.stop();
				ringtone.release();
			} catch (RuntimeException e) {
			}
			ringtone = null;
		}
	}

	private static void stopRinging(Context app, NotificationManager manager) {
		stopRingtone();
		ringing = null;
		CallBanner.dismiss();

		if (app != null) {
			ru.rezvorck.valence.notification.Notifications.release(app);
		}
		if (ringTimeout != null) {
			MAIN.removeCallbacks(ringTimeout);
			ringTimeout = null;
		}
		if (manager == null && app != null) {
			manager = app.getSystemService(NotificationManager.class);
		}
		if (manager != null) {
			manager.cancel(RINGING_ID);
		}
		if (app instanceof IncomingCallActivity activity) {
			activity.finish();
		}
	}

	private static void missed(Context app, AppContainer container, Ringing call) {
		NotificationManager manager = app.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		channels(app, manager);
		RoomEntity room = null;
		UserEntity user = null;
		try {
			room = container.executors().db.submit(() -> container.database().rooms().get(call.roomId())).get();
			user = container.executors().db.submit(() -> container.database().users().get(call.sender())).get();
		} catch (Exception e) {
		}
		String who = user != null && user.displayName != null && !user.displayName.isEmpty() ? user.displayName
				: room != null && room.name != null && !room.name.isEmpty() ? room.name : call.sender();
		Intent open = ru.rezvorck.valence.ui.room.RoomActivity.intent(app, call.roomId()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
		String title = app.getString(call.video() ? R.string.call_missed_video : R.string.call_missed);
		Notification.Builder builder = new Notification.Builder(app, CHANNEL_ONGOING)
				.setSmallIcon(R.drawable.ic_call)
				.setContentTitle(title)
				.setContentText(who)
				.setContentIntent(PendingIntent.getActivity(app, call.roomId().hashCode(), open, flags))
				.setAutoCancel(true)
				.setWhen(System.currentTimeMillis());
		manager.notify(MISSED_ID, builder.build());
	}

	private static Notification ringingNotification(Context app, Ringing call) {
		AppContainer container = ValenceApp.container(app);
		String who = call.sender();
		String avatar = null;
		try {
			UserEntity user = container.executors().db.submit(() -> container.database().users().get(call.sender())).get();
			RoomEntity room = container.executors().db.submit(() -> container.database().rooms().get(call.roomId())).get();
			if (user != null && user.displayName != null && !user.displayName.isEmpty()) {
				who = user.displayName;
			} else if (room != null && room.name != null && !room.name.isEmpty()) {
				who = room.name;
			}
			if (room != null) {
				avatar = room.avatarUrl;
			} else if (user != null) {
				avatar = user.avatarUrl;
			}
		} catch (Exception e) {
		}
		Intent screen = new Intent(app, IncomingCallActivity.class).putExtra(IncomingCallActivity.EXTRA_ROOM, call.roomId())
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		Intent answer = new Intent(screen).putExtra(IncomingCallActivity.EXTRA_ANSWER, true);
		Intent decline = new Intent(screen).putExtra(IncomingCallActivity.EXTRA_DECLINE, true);
		int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
		PendingIntent fullScreen = PendingIntent.getActivity(app, RINGING_ID + 1, screen, flags);
		PendingIntent answerPi = PendingIntent.getActivity(app, RINGING_ID + 2, answer, flags);
		PendingIntent declinePi = PendingIntent.getActivity(app, RINGING_ID + 3, decline, flags);
		String title = app.getString(call.video() ? R.string.call_incoming_screen_video : R.string.call_incoming_screen);
		Notification.Builder builder = new Notification.Builder(app, CHANNEL_RINGING)
				.setSmallIcon(R.drawable.ic_call)
				.setContentTitle(title)
				.setContentText(who)
				.setCategory(Notification.CATEGORY_CALL)
				.setOngoing(true)
				.setAutoCancel(true)
				.setShowWhen(false)
				.setFullScreenIntent(fullScreen, true)
				.setContentIntent(answerPi)
				.setDeleteIntent(declinePi);
		if (Build.VERSION.SDK_INT >= 31) {
			Person caller = new Person.Builder().setName(who).setImportant(true).build();
			builder.setStyle(Notification.CallStyle.forIncomingCall(caller, declinePi, answerPi)).addPerson(caller);
		} else {
			builder.setPriority(Notification.PRIORITY_MAX)
					.addAction(new Notification.Action.Builder(Icon.callEnd(app), app.getString(R.string.call_decline_action), declinePi).build())
					.addAction(new Notification.Action.Builder(Icon.call(app), app.getString(R.string.call_answer), answerPi).build());
		}
		return builder.build();
	}

	private static final class Icon {
		static android.graphics.drawable.Icon call(Context app) {
			return android.graphics.drawable.Icon.createWithResource(app, R.drawable.ic_call);
		}

		static android.graphics.drawable.Icon callEnd(Context app) {
			return android.graphics.drawable.Icon.createWithResource(app, R.drawable.ic_call_end);
		}
	}

	private static void channels(Context app, NotificationManager manager) {
		NotificationChannel ringingChannel = new NotificationChannel(CHANNEL_RINGING, app.getString(R.string.call_notification_channel), NotificationManager.IMPORTANCE_HIGH);

		ringingChannel.setSound(null, null);
		ringingChannel.enableVibration(true);
		ringingChannel.setVibrationPattern(new long[] {0, 1000, 1000});
		ringingChannel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
		manager.createNotificationChannel(ringingChannel);

		ru.rezvorck.valence.notification.Sounds.prune(manager, "call_ringing", CHANNEL_RINGING);
		NotificationChannel ongoing = new NotificationChannel(CHANNEL_ONGOING, app.getString(R.string.call_ongoing_channel), NotificationManager.IMPORTANCE_LOW);
		manager.createNotificationChannel(ongoing);
	}

	public static void applyRingtone(Context context) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager != null) {
			channels(context.getApplicationContext(), manager);
		}
	}

	private static JsonObject content(String json) {
		try {
			return Json.parse(json).asObject();
		} catch (RuntimeException e) {
			return Json.object();
		}
	}

	static String roomId(String roomId) {
		return roomId != null && roomId.length() > 6 ? "!" + roomId.substring(1, 7) + "…" : String.valueOf(roomId);
	}
}
