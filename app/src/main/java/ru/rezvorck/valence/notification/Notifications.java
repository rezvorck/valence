package ru.rezvorck.valence.notification;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.service.notification.StatusBarNotification;
import android.view.ContextThemeWrapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.Ignored;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.sync.SyncBatch;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.MainActivity;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.room.RoomActivity;
import ru.rezvorck.valence.util.Logger;

public final class Notifications {
	private static final String TAG = "Notif";
	static final String CHANNEL_MESSAGES = "messages";
	static final String CHANNEL_INVITES = "invites";

	static final String CHANNEL_SECURITY = "security";

	private static final String GROUP = "messages";
	private static final int SUMMARY_ID = 1;
	private static final int VERIFICATION_ID = 2;

	private static final int MAX_LINES = 10;
	private static final int MAX_EVENTS = 60;

	private static final Set<String> NOTIFY_TYPES = Set.of("m.room.message", "m.room.encrypted", "m.sticker", "m.poll.start");

	private record Line(String sender, String text, long ts, String eventId) {}

	private Notifications() {}

	public static void onBatch(Context context, AppContainer container, SyncBatch batch) {
		if (batch.initial) {
			return;
		}

		final String open = BaseActivity.inForeground() ? openRoom() : null;
		Session session = container.sessions().get();
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (session == null || manager == null) {
			return;
		}
		Set<String> candidates = new LinkedHashSet<>();
		for (SyncBatch.RoomUpdate update : batch.join.values()) {
			if (update.roomId.equals(open)) {
				if (hasNews(update, session.userId())) {
					Logger.i(TAG, update.roomId + ": new messages, the room is open on screen - no notification");
				}
				continue;
			}
			if (hasNews(update, session.userId())) {
				Logger.i(TAG, update.roomId + ": new messages, " + update.notificationCount + " unread by the server's count"
						+ (update.notificationCount != null && update.notificationCount > 0 ? "" : " - nothing to notify (muted, or mentions only without a mention)"));
				candidates.add(update.roomId);
			}
		}

		Set<String> gone = new LinkedHashSet<>(batch.leave.keySet());
		gone.addAll(batch.join.keySet());
		for (String roomId : gone) {
			manager.cancel(inviteId(roomId));
		}
		if (candidates.isEmpty() && batch.invite.isEmpty()) {
			return;
		}

		if (ru.rezvorck.valence.call.Calls.ringing() != null && !candidates.isEmpty()) {
			HELD.addAll(candidates);
			Logger.i(TAG, candidates.size() + " room(s) with news are held while the call rings");
			candidates.clear();
			if (batch.invite.isEmpty()) {
				return;
			}
		}
		channels(context, manager);
		Context ui = themed(context, container);
		AppDatabase database = container.database();
		String selfUserId = session.userId();
		container.executors().db.execute(() -> {
			for (String roomId : batch.invite.keySet()) {
				invite(ui, manager, database, roomId, selfUserId);
			}
			for (String roomId : candidates) {
				room(ui, manager, database, roomId, batch.join.get(roomId).notificationCount, selfUserId);
			}
		});
	}

	private static final Set<String> HELD = new LinkedHashSet<>();

	public static void release(Context context) {
		final Set<String> held;
		synchronized (HELD) {
			held = new LinkedHashSet<>(HELD);
			HELD.clear();
		}
		if (held.isEmpty()) {
			return;
		}
		AppContainer container = ValenceApp.container(context);
		Session session = container.sessions().get();
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (session == null || manager == null) {
			return;
		}
		Logger.i(TAG, "the call is over: " + held.size() + " held room(s) are notified");
		channels(context, manager);
		Context ui = themed(context, container);
		AppDatabase database = container.database();
		String selfUserId = session.userId();
		container.executors().db.execute(() -> {
			for (String roomId : held) {
				room(ui, manager, database, roomId, null, selfUserId);
			}
		});
	}

	private static volatile String LAST_SHOWN = "";

	private static boolean hasNews(SyncBatch.RoomUpdate update, String selfUserId) {
		for (SyncBatch.SyncEvent event : update.timeline) {
			if (event.eventId == null || event.eventId.startsWith("~") || event.sender == null || event.sender.equals(selfUserId)) {
				continue;
			}
			if (event.type != null && NOTIFY_TYPES.contains(event.type)) {
				return true;
			}
		}
		return false;
	}

	private static String openRoom() {
		android.app.Activity front = BaseActivity.front();
		return front instanceof ru.rezvorck.valence.ui.room.RoomActivity room ? room.openRoomId() : null;
	}

	public static void dismiss(Context context, String roomId) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		manager.cancel(roomId.hashCode());
		updateSummary(themed(context, ValenceApp.container(context)), manager, 0, 0);
	}

	public static void cancelAll(Context context) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		for (StatusBarNotification active : active(manager)) {
			Notification notification = active.getNotification();
			if (active.getId() == SUMMARY_ID || GROUP.equals(notification.getGroup())
					|| (notification.getChannelId() != null && notification.getChannelId().startsWith(CHANNEL_INVITES))) {
				manager.cancel(active.getId());
			}
		}
	}

	private static Context themed(Context context, AppContainer container) {
		boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
		return new ContextThemeWrapper(context, container.settings().themeStyle(night));
	}

	public static String messagesChannel(Context context) {
		return Sounds.channelId(context, CHANNEL_MESSAGES, Sounds.NOTIFICATION);
	}

	public static String invitesChannel(Context context) {
		return Sounds.channelId(context, CHANNEL_INVITES, Sounds.NOTIFICATION);
	}

	private static void channels(Context context, NotificationManager manager) {
		String messagesId = messagesChannel(context);
		NotificationChannel messages = new NotificationChannel(messagesId, context.getString(R.string.notification_messages_channel), NotificationManager.IMPORTANCE_HIGH);
		Sounds.sound(messages, context, Sounds.NOTIFICATION);
		manager.createNotificationChannel(messages);
		Sounds.prune(manager, CHANNEL_MESSAGES, messagesId);
		String invitesId = invitesChannel(context);
		NotificationChannel invites = new NotificationChannel(invitesId, context.getString(R.string.notification_invites_channel), NotificationManager.IMPORTANCE_DEFAULT);
		Sounds.sound(invites, context, Sounds.NOTIFICATION);
		manager.createNotificationChannel(invites);
		Sounds.prune(manager, CHANNEL_INVITES, invitesId);
		manager.createNotificationChannel(new NotificationChannel(CHANNEL_SECURITY, context.getString(R.string.notification_security_channel), NotificationManager.IMPORTANCE_HIGH));

		if (!soundChecked) {
			NotificationChannel channel = manager.getNotificationChannel(messagesChannel(context));
			if (channel != null) {
				Uri chosen = Sounds.uri(context, Sounds.NOTIFICATION);
				if (!java.util.Objects.equals(channel.getSound(), chosen)) {
					Logger.w("Sound", "the messages channel sounds " + channel.getSound() + " while " + chosen + " is chosen");
				}
			}
			soundChecked = true;
		}
	}

	private static boolean soundChecked;

	public static void applySound(Context context) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager != null) {
			channels(context, manager);
		}
	}

	private static void room(Context context, NotificationManager manager, AppDatabase database, String roomId, Integer serverCount, String selfUserId) {
		RoomEntity room = database.rooms().get(roomId);
		if (room == null || !Membership.JOIN.equals(room.membership)) {
			manager.cancel(roomId.hashCode());
			return;
		}
		int count = ru.rezvorck.valence.data.UnreadCounts.of(database, room, selfUserId, ValenceApp.container(context).settings());

		boolean mentionOnly = count <= 0 && ru.rezvorck.valence.data.PushRuleModes.of(database, roomId) == ru.rezvorck.valence.matrix.model.NotificationMode.MENTIONS;
		if (count <= 0 && !mentionOnly) {
			manager.cancel(roomId.hashCode());
			updateSummary(context, manager, 0, 0);
			return;
		}
		List<Line> lines = new ArrayList<>();
		EventEntity marker = room.fullyRead == null ? null : database.events().get(roomId, room.fullyRead);
		List<EventEntity> events = marker == null ? database.events().latest(roomId, MAX_EVENTS) : database.events().after(roomId, marker.serverOrder, MAX_EVENTS);
		if (marker == null) {
			Collections.reverse(events);
		}
		UserEntity me = database.users().get(selfUserId);
		if (mentionOnly) {
			List<EventEntity> mentioning = new ArrayList<>();
			for (EventEntity event : events) {
				if (event.redacted || event.content == null || EventEntity.DECRYPTION_OK != event.decryptionStatus) {
					continue;
				}
				try {
					JsonObject content = Json.parse(event.content).asObject();
					if (event.eventId.equals(LAST_SHOWN)) {
						continue;
					}
					LAST_SHOWN = event.eventId;

					String body = content.stringOr("body", "");
					Logger.i(TAG, "considered a message of " + event.sender + ": body=" + body.length() + " chars, room mention in the body=" + body.contains("@room")
							+ ", m.mentions=" + ru.rezvorck.valence.matrix.model.Mentions.of(content) + ", links=" + ru.rezvorck.valence.matrix.model.Mentions.linked(content.stringOr("formatted_body", null))
							+ ", decryption=" + event.decryptionStatus);

					EventEntity answered = database.events().get(roomId, ru.rezvorck.valence.matrix.model.Replies.repliedTo(content));
					if (ru.rezvorck.valence.matrix.model.Mentions.mentionsUser(content, selfUserId, me == null ? null : me.displayName)
							|| ru.rezvorck.valence.matrix.model.Mentions.roomFlag(content) || ru.rezvorck.valence.matrix.model.Mentions.room(body)
							|| answered != null && selfUserId.equals(answered.sender)) {
						mentioning.add(event);
					}
				} catch (JsonParseException e) {
				}
			}
			Logger.i(TAG, roomId + ": " + mentioning.size() + " of the new messages mention this account (the server counted none)");
			if (mentioning.isEmpty()) {
				manager.cancel(roomId.hashCode());
				updateSummary(context, manager, 0, 0);
				return;
			}
			events = mentioning;
		}
		Set<String> ignored = Ignored.users(database);
		for (EventEntity event : events) {
			if (event.redacted || event.stateKey != null || event.sender == null || event.sender.equals(selfUserId) || event.type == null || !NOTIFY_TYPES.contains(event.type)
					|| ignored.contains(event.sender)) {
				continue;
			}
			RoomMemberEntity member = database.roomMembers().get(roomId, event.sender);
			String sender = RoomPreview.displayName(member == null ? null : member.displayName, event.sender);
			String text;
			if (EventEntity.locked(event.decryptionStatus)) {
				text = context.getString(R.string.notification_new_message);
			} else {
				text = RoomPreview.text(context, event, selfUserId, member == null ? null : member.displayName, mentioned -> {
					UserEntity user = database.users().get(mentioned);
					return user == null ? null : user.displayName;
				});
				if (text != null && text.startsWith(sender + ": ")) {
					text = text.substring(sender.length() + 2);
				}
			}
			if (text == null || text.isEmpty()) {
				continue;
			}
			lines.add(new Line(sender, text, event.originServerTs, event.eventId));
		}
		if (lines.isEmpty()) {
			manager.cancel(roomId.hashCode());
			updateSummary(context, manager, 0, 0);
			return;
		}
		if (lines.size() > MAX_LINES) {
			lines = lines.subList(lines.size() - MAX_LINES, lines.size());
		}
		String title = RoomPreview.title(room, database.roomMembers().ofRoom(roomId), selfUserId).name();
		RoomMemberEntity self = database.roomMembers().get(roomId, selfUserId);
		String selfName = RoomPreview.displayName(self == null ? null : self.displayName, selfUserId);
		Notification.Builder builder = new Notification.Builder(context, messagesChannel(context))
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(title)
				.setCategory(Notification.CATEGORY_MESSAGE)
				.setAutoCancel(true)
				.setColor(Screens.accentColor(context))
				.setGroup(GROUP)
				.setNumber(count)
				.setContentIntent(openRoom(context, roomId))
				.addAction(new Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_check), context.getString(R.string.notification_mark_read),
						NotificationActions.read(context, roomId, lines.get(lines.size() - 1).eventId())).build())
				.addAction(new Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_reply), context.getString(R.string.notification_reply),
						NotificationActions.reply(context, roomId)).addRemoteInput(NotificationActions.remoteInput(context)).build());
		Notification.MessagingStyle style;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			style = new Notification.MessagingStyle(new Person.Builder().setName(selfName).build());
			for (Line line : lines) {
				style.addMessage(new Notification.MessagingStyle.Message(line.text(), line.ts(), new Person.Builder().setName(line.sender()).build()));
			}
		} else {
			style = new Notification.MessagingStyle(selfName);
			for (Line line : lines) {
				style.addMessage(line.text(), line.ts(), line.sender());
			}
		}
		builder.setStyle(style);

		manager.notify(roomId.hashCode(), builder.build());
		updateSummary(context, manager, roomId.hashCode(), count);
		Logger.i(TAG, "a notification for " + shortId(roomId) + ": " + lines.size() + " line(s), " + count + " unread (the server's count without the call notifications)");
	}

	private static void invite(Context context, NotificationManager manager, AppDatabase database, String roomId, String selfUserId) {
		RoomEntity room = database.rooms().get(roomId);
		if (room == null || !Membership.INVITE.equals(room.membership)) {
			manager.cancel(inviteId(roomId));
			return;
		}
		RoomMemberEntity inviter = room.inviter == null ? null : database.roomMembers().get(roomId, room.inviter);
		String inviterName = RoomPreview.displayName(inviter == null ? null : inviter.displayName, room.inviter);
		CharSequence text = room.inviter == null ? context.getString(R.string.notification_invite_generic) : context.getString(R.string.notification_invited, inviterName);
		String title = room.name != null && !room.name.isEmpty() ? room.name
				: room.inviter == null ? context.getString(R.string.notification_invite_title) : inviterName;
		Notification notification = new Notification.Builder(context, invitesChannel(context))
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(title)
				.setContentText(text)
				.setStyle(new Notification.BigTextStyle().bigText(text))
				.setCategory(Notification.CATEGORY_SOCIAL)
				.setAutoCancel(true)
				.setColor(Screens.accentColor(context))
				.setContentIntent(openHome(context))
				.build();
		manager.notify(inviteId(roomId), notification);
		Logger.i(TAG, "an invite notification for " + shortId(roomId) + " from " + room.inviter);
	}

	public static void verificationRequest(android.content.Context context) {
		android.content.Context themed = themed(context, ValenceApp.container(context));
		NotificationManager manager = themed.getSystemService(NotificationManager.class);
		if (manager == null) {
			return;
		}
		channels(themed, manager);
		CharSequence text = themed.getString(R.string.notification_verification_text);
		Notification notification = new Notification.Builder(themed, CHANNEL_SECURITY)
			.setSmallIcon(R.drawable.ic_notification)
			.setContentTitle(themed.getString(R.string.notification_verification_title))
			.setContentText(text)
			.setStyle(new Notification.BigTextStyle().bigText(text))
			.setCategory(Notification.CATEGORY_SYSTEM)
			.setAutoCancel(true)
			.setColor(Screens.accentColor(themed))
			.setContentIntent(android.app.PendingIntent.getActivity(themed, 0, ru.rezvorck.valence.ui.security.VerificationActivity.intent(themed), android.app.PendingIntent.FLAG_UPDATE_CURRENT | android.app.PendingIntent.FLAG_IMMUTABLE))
			.build();
		manager.notify(VERIFICATION_ID, notification);
		Logger.i(TAG, "a verification request is announced");
	}

	public static void verificationAnswered(android.content.Context context) {
		NotificationManager manager = context.getSystemService(NotificationManager.class);
		if (manager != null) {
			manager.cancel(VERIFICATION_ID);
		}
	}

	private static void updateSummary(Context context, NotificationManager manager, int justPosted, int justPostedCount) {
		int rooms = 0;
		int messages = 0;
		boolean seen = justPosted == 0;
		for (StatusBarNotification active : active(manager)) {
			Notification notification = active.getNotification();
			if (active.getId() == SUMMARY_ID || !GROUP.equals(notification.getGroup())) {
				continue;
			}
			rooms++;
			messages += notification.number;
			if (active.getId() == justPosted) {
				seen = true;
			}
		}
		if (!seen) {
			rooms++;
			messages += justPostedCount;
		}
		if (rooms < 2) {
			manager.cancel(SUMMARY_ID);
			return;
		}
		Notification summary = new Notification.Builder(context, messagesChannel(context))
				.setSmallIcon(R.drawable.ic_notification)
				.setContentTitle(context.getString(R.string.app_name))
				.setContentText(context.getResources().getQuantityString(R.plurals.notification_chats, rooms, rooms) + ", "
						+ context.getResources().getQuantityString(R.plurals.notification_messages, messages, messages))
				.setGroup(GROUP)
				.setGroupSummary(true)
				.setColor(Screens.accentColor(context))
				.setContentIntent(openHome(context))
				.setAutoCancel(true)
				.build();
		manager.notify(SUMMARY_ID, summary);
	}

	private static StatusBarNotification[] active(NotificationManager manager) {
		try {
			StatusBarNotification[] active = manager.getActiveNotifications();
			return active == null ? new StatusBarNotification[0] : active;
		} catch (RuntimeException e) {
			return new StatusBarNotification[0];
		}
	}

	private static PendingIntent openRoom(Context context, String roomId) {
		Intent room = RoomActivity.intent(context, roomId);
		Intent[] stack;
		if (BaseActivity.front() == null) {
			Intent home = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
			stack = new Intent[] {home, room};
		} else {
			stack = new Intent[] {room.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)};
		}
		return PendingIntent.getActivities(context, roomId.hashCode(), stack, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	private static PendingIntent openHome(Context context) {
		Intent home = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
		return PendingIntent.getActivity(context, 2, home, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
	}

	private static int inviteId(String roomId) {
		return ("invite:" + roomId).hashCode();
	}

	private static String shortId(String roomId) {
		return roomId.length() <= 8 ? roomId : roomId.substring(0, 8) + "…";
	}
}
