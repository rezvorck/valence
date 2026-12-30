package ru.rezvorck.valence.ui.room;

import android.content.Context;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.ReceiptEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.model.CallEvents;
import ru.rezvorck.valence.ui.home.RoomPreview;

public final class TimelineRows {
	public static final String FORWARDED_FROM = "ru.rezvorck.valence.forwarded_from";

	private static final java.util.Set<String> LOGGED_MARKUP = java.util.Collections.newSetFromMap(new java.util.LinkedHashMap<>(16, 0.75f, false) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<String, Boolean> eldest) {
			return size() > 200;
		}
	});

	private static final java.util.Set<String> LOGGED_EDITS = java.util.Collections.newSetFromMap(new java.util.LinkedHashMap<>(16, 0.75f, false) {
		@Override
		protected boolean removeEldestEntry(java.util.Map.Entry<String, Boolean> eldest) {
			return size() > 200;
		}
	});

	public abstract static class Row {}

	public static final class DateHeader extends Row {
		public final String label;

		DateHeader(String label) {
			this.label = label;
		}
	}

	public static final class Divider extends Row {}

	public static final class Poll extends Row {
		public record Option(String id, String text, int votes) {}

		public final EventEntity event;
		public final String question;
		public final List<Option> options;
		public final boolean disclosed;
		public final boolean ended;

		public final boolean mine;
		public final java.util.Set<String> myVotes;
		public final int voters;

		public String senderName;
		public boolean senderVerified;

		public final Map<String, Reaction> reactions = new LinkedHashMap<>();

		public int threadCount;
		public String threadSender;
		public String threadSnippet;

		public String signature;

		public int maxSelections = 1;

		Poll(EventEntity event, String question, List<Option> options, boolean disclosed, boolean ended, boolean mine, java.util.Set<String> myVotes, int voters) {
			this.event = event;
			this.question = question;
			this.options = options;
			this.disclosed = disclosed;
			this.ended = ended;
			this.mine = mine;
			this.myVotes = myVotes;
			this.voters = voters;
		}

		public boolean counts() {
			return disclosed || ended;
		}
	}

	public static final class Call extends Row {
		public final EventEntity event;

		public EventEntity endEvent;
		public final boolean outgoing;
		public final boolean video;
		public boolean answered;
		public boolean declined;

		public boolean active;
		private long endTs;

		Call(EventEntity event, boolean outgoing, boolean video) {
			this.event = event;
			this.outgoing = outgoing;
			this.video = video;
		}

		public boolean ended() {
			return endTs > 0;
		}

		void end(EventEntity end, boolean decline) {
			endEvent = end;
			endTs = end.originServerTs;
			declined = decline;
		}

		public String text(Context context) {
			boolean v = video;
			if (!ended()) {
				return context.getString(outgoing ? (v ? R.string.call_outgoing_video : R.string.call_outgoing) : (v ? R.string.call_incoming_video : R.string.call_incoming));
			}
			if (declined) {
				return context.getString(R.string.call_declined);
			}
			if (!answered && !outgoing) {
				return context.getString(v ? R.string.call_missed_video : R.string.call_missed);
			}
			return context.getString(outgoing ? (v ? R.string.call_outgoing_video : R.string.call_outgoing) : (v ? R.string.call_ended_video : R.string.call_ended));
		}

		public boolean alert() {
			return ended() && (declined || (!answered && !outgoing));
		}
	}

	public static final class State extends Row {
		public final EventEntity event;
		public String text;

		public String geoUri;

		State(EventEntity event, String text) {
			this.event = event;
			this.text = text;
		}
	}

	public static final class Reaction {
		public final String key;
		public int count;
		public boolean mine;
		public String myEventId;

		Reaction(String key) {
			this.key = key;
		}
	}

	public static final class ForumRoom extends Row {
		public final RoomEntity room;
		public final String title;
		public final String avatarUrl;
		public final String preview;
		public final long timestamp;
		public final boolean mine;

		public final boolean muted;
		public final String signature;

		ForumRoom(RoomEntity room, String title, String avatarUrl, String preview, long timestamp, boolean mine, boolean muted) {
			this.room = room;
			this.muted = muted;
			this.title = title;
			this.avatarUrl = avatarUrl;
			this.preview = preview;
			this.timestamp = timestamp;
			this.mine = mine;
			this.signature = title + "|" + avatarUrl + "|" + (preview == null ? 0 : preview.hashCode()) + "|" + timestamp + "|" + mine + "|"
					+ room.notificationCount + "|" + room.highlightCount + "|" + room.membership + "|" + room.isFavorite + "|" + muted;
		}
	}

	public static final class Message extends Row {
		public final EventEntity event;
		public final boolean mine;
		public final String senderName;
		public boolean senderVerified;
			public String body;

		public String formattedBody;
		public String format;
		public boolean edited;

		public boolean locked;
		public String msgtype;
		public String url;
		public String localPath;
		public String localMime;

		public String file;
		public String thumbnailUrl;

		public String thumbnailFile;
		public String fileName;

		public String mimeType;

		public long durationMs;

		public boolean captionable() {
			return !sticker && ("m.image".equals(msgtype) || "m.video".equals(msgtype) || "m.file".equals(msgtype)
					|| ("m.audio".equals(msgtype) && !content(event.content).has("org.matrix.msc3245.voice")));
		}

		public boolean sticker;

		public String stickerPack;
		public String stickerPackName;

		public boolean pinned;

		public String caption;

		public String forwardedFrom;
		public String forwardedAvatar;
		public long forwardedTime;

		public String forwardedRoom;
		public String forwardedEvent;

		public String geoUri;

		public boolean liveLocation;

		public String signature;

		public boolean liveEnded;
		public long size;
		public int width;
		public int height;
		public String replySender;
		public String replySnippet;

		public int threadCount;
		public String threadSender;
		public String threadSnippet;

		public java.util.Set<String> mentioned = java.util.Set.of();
		public boolean roomMention;

		public boolean mentionsMe;

		public Map<String, String> names = Map.of();

		public String avatarUrl;

	public String replyEventId;
	public String replyMsgtype;
		public final Map<String, Reaction> reactions = new LinkedHashMap<>();
		public int otherReaders;

		Message(EventEntity event, boolean mine, String senderName) {
			this.event = event;
			this.mine = mine;
			this.senderName = senderName;
		}

		public boolean redacted() {
			return event.redacted;
		}

		public boolean plainText() {
			return url == null && !"m.location".equals(msgtype);
		}

		public boolean pending() {
			return event.sendState != null;
		}
	}

	private static final long RECENT_END_MS = 5 * 60 * 1000L;

	private final AppDatabase database;
	private java.util.function.Function<String, Boolean> verifiedBy = user -> false;
	private final Map<String, Boolean> verifiedUsers = new HashMap<>();

	public void verifiedBy(java.util.function.Function<String, Boolean> lookup) {
		verifiedUsers.clear();
		verifiedBy = lookup;
	}

	private boolean verified(String user) {
		if (user == null) {
			return false;
		}
		return verifiedUsers.computeIfAbsent(user, verifiedBy);
	}

	private static final java.util.Set<String> MENTIONS_LOGGED = java.util.Collections.newSetFromMap(new LinkedHashMap<>());

	private static final java.util.Set<String> POLLS_LOGGED = java.util.Collections.newSetFromMap(new LinkedHashMap<>());

	private static final long FRESH_WAIT_MS = 3000;
	private static final java.util.Map<String, Long> waitingSince = new java.util.concurrent.ConcurrentHashMap<>();

	private static void pruneWaiting() {
		long now = System.currentTimeMillis();
		waitingSince.entrySet().removeIf(entry -> now - entry.getValue() > 10 * 60 * 1000L);
	}

	private volatile java.util.Set<String> pinned = java.util.Set.of();

	public TimelineRows(AppDatabase database) {
		this.database = database;
	}

	public void pinned(java.util.Set<String> ids) {
		pinned = ids == null ? java.util.Set.of() : ids;
	}

	private static void dayHeader(List<Row> rows, boolean header, String day) {
		if (header) {
			rows.add(new DateHeader(day));
		}
	}

	public List<Row> build(Context context, String roomId, long fromOrder, String selfUserId) {
		return build(context, roomId, fromOrder, 0, selfUserId, null);
	}

	public List<Row> build(Context context, String roomId, long fromOrder, long toOrder, String selfUserId) {
		return build(context, roomId, fromOrder, toOrder, selfUserId, null);
	}

	public List<Row> buildThread(Context context, String roomId, String root, String selfUserId) {
		return build(context, roomId, 0, 0, selfUserId, root);
	}

	private List<Row> build(Context context, String roomId, long fromOrder, long toOrder, String selfUserId, String threadRoot) {
		pruneWaiting();
		List<EventEntity> events = toOrder > 0 ? database.events().fromTo(roomId, fromOrder, toOrder) : database.events().from(roomId, fromOrder);
		if (threadRoot != null) {
			List<EventEntity> inThread = new ArrayList<>();
			for (EventEntity event : events) {
				if (event.eventId.equals(threadRoot) || threadRoot.equals(ru.rezvorck.valence.matrix.model.Threads.rootOf(content(event.content)))) {
					inThread.add(event);
				}
			}
			java.util.Set<String> ids = new java.util.HashSet<>();
			for (EventEntity event : inThread) {
				ids.add(event.eventId);
			}
			for (EventEntity event : events) {
				String target = ru.rezvorck.valence.matrix.model.Threads.targetOf(content(event.content));
				if (target != null && ids.contains(target) && !ids.contains(event.eventId)) {
					inThread.add(event);
				}
			}
			inThread.sort((a, b) -> Long.compare(a.serverOrder, b.serverOrder));
			events = inThread;
		}

		java.util.Set<String> ignored = ru.rezvorck.valence.data.Ignored.users(database);
		if (!ignored.isEmpty()) {
			List<EventEntity> shown = new ArrayList<>();
			for (EventEntity event : events) {
				if (event.sender == null || !ignored.contains(event.sender)) {
					shown.add(event);
				}
			}
			events = shown;
		}
		RoomEntity room = database.rooms().get(roomId);
		Map<String, EventEntity> byId = new HashMap<>();
		Map<String, String> names = new HashMap<>();
		Map<String, String> avatars = new HashMap<>();
		for (EventEntity event : events) {
			byId.put(event.eventId, event);
			if (event.sender != null && !names.containsKey(event.sender)) {
				UserEntity user = database.users().get(event.sender);
				names.put(event.sender, user == null ? null : user.displayName);

				RoomMemberEntity member = database.roomMembers().get(roomId, event.sender);
				avatars.put(event.sender, user != null && user.avatarUrl != null ? user.avatarUrl : member == null ? null : member.avatarUrl);
			}
		}

		for (EventEntity event : events) {
			if (event.content == null || event.type == null || !(event.type.startsWith("m.room.message") || "m.room.encrypted".equals(event.type))) {
				continue;
			}
			JsonObject content = content(event.content);
			java.util.Set<String> mentioned = ru.rezvorck.valence.matrix.model.Mentions.of(content);
			mentioned.addAll(ru.rezvorck.valence.matrix.model.Mentions.linked(content.stringOr("formatted_body", null)));
			for (String id : mentioned) {
				if (names.containsKey(id)) {
					continue;
				}
				UserEntity user = database.users().get(id);
				RoomMemberEntity member = user == null || user.displayName == null ? database.roomMembers().get(roomId, id) : null;
				names.put(id, user != null && user.displayName != null ? user.displayName : member == null ? null : member.displayName);
			}
		}

		Map<String, Long> readUpTo = new HashMap<>();
		for (ReceiptEntity receipt : database.receipts().ofRoom(roomId)) {
			if (!receipt.userId.equals(selfUserId)) {
				EventEntity seen = byId.get(receipt.eventId);
				if (seen != null) {
					readUpTo.merge(receipt.userId, seen.serverOrder, Math::max);
				}
			}
		}

		Map<String, EventEntity> edits = new HashMap<>();

		java.util.Set<String> editIds = new java.util.HashSet<>();
		for (EventEntity event : events) {
			if ("m.room.message".equals(event.type) && !event.redacted) {
				JsonObject relation = content(event.content).objectOr("m.relates_to", Json.object());
				if ("m.replace".equals(relation.stringOr("rel_type", "")) && content(event.content).has("m.new_content")) {
					edits.put(relation.stringOr("event_id", ""), event);
					if (event.eventId != null) {
						editIds.add(event.eventId);
					}
				}
			}
		}
		Map<String, List<EventEntity>> reactions = new HashMap<>();
		for (EventEntity event : events) {
			if ("m.reaction".equals(event.type) && !event.redacted) {
				JsonObject relatesTo = content(event.content).objectOr("m.relates_to", Json.object());
				if ("m.annotation".equals(relatesTo.stringOr("rel_type", ""))) {
					String target = relatesTo.stringOr("event_id", null);
					if (target != null) {
						reactions.computeIfAbsent(target, id -> new ArrayList<>()).add(event);
					}
				}
			}
		}

		java.util.Set<String> rangByState = new java.util.HashSet<>();
		for (EventEntity event : events) {
			if ("org.matrix.msc4075.rtc.notification".equals(event.type)) {
				String state = content(event.content).objectOr("m.relates_to", Json.object()).stringOr("event_id", null);
				if (state != null) {
					rangByState.add(state);
				}
			}
		}

		Map<String, List<EventEntity>> votes = new HashMap<>();
		java.util.Set<String> endedPolls = new java.util.HashSet<>();
		for (EventEntity event : events) {
			String target = content(event.content).objectOr("m.relates_to", Json.object()).stringOr("event_id", null);
			if (target == null) {
				continue;
			}
			if (isPoll(event.type, "response")) {
				votes.computeIfAbsent(target, id -> new ArrayList<>()).add(event);
			} else if (isPoll(event.type, "end")) {
				endedPolls.add(target);
			}
		}

		List<Row> rows = new ArrayList<>();
		String lastDay = null;
		String fullyRead = room == null ? null : room.fullyRead;

		boolean dividerDone = fullyRead == null;
		boolean markerPassed = false;

		Call openCall = null;
		java.util.Set<String> lastCall = new java.util.HashSet<>();
		Map<String, Integer> unrendered = new java.util.TreeMap<>();
		int rendered = 0;

		Map<String, String> livePositions = new HashMap<>();

		Map<String, String> sharePositions = new HashMap<>();

		List<EventEntity> located = events;
		if (!events.isEmpty() && events.get(0).serverOrder > 1) {
			located = database.events().locations(roomId);
		}

		Map<String, Long> shareStart = new HashMap<>();
		Map<String, Long> shareEnd = new HashMap<>();
		for (EventEntity event : events) {
			if (event.sender != null && event.type.endsWith("beacon_info")) {
				if (content(event.content).boolOr("live", false)) {
					Long start = shareStart.get(event.sender);
					if (start == null || event.serverOrder < start) {
						shareStart.put(event.sender, event.serverOrder);
					}
				} else {
					shareEnd.put(event.sender, event.serverOrder);
				}
			}
		}
		int beacons = 0;
		EventEntity sample = null;
		for (EventEntity event : located) {
			if (beaconUpdate(event) && event.sender != null) {
				beacons++;
				String position = beaconPosition(event);
				if (position != null) {
					livePositions.put(event.sender, position);
					String share = content(event.content).objectOr("m.relates_to", Json.object()).stringOr("event_id", "");
					if (!share.isEmpty()) {
						sharePositions.put(share, position);
					}
				} else if (sample == null) {
					sample = event;
				}
			}
		}
		liveLocationNote(roomId, beacons, livePositions.size(), sample);

		long lastEndTs = 0;

		Map<String, List<EventEntity>> threads = new LinkedHashMap<>();
		if (threadRoot == null) {
			List<EventEntity> kept = new ArrayList<>();
			int inThreads = 0;
			for (EventEntity event : events) {
				String root = ru.rezvorck.valence.matrix.model.Threads.rootOf(content(event.content));
				if (root != null && !root.equals(event.eventId)) {
					threads.computeIfAbsent(root, key -> new ArrayList<>()).add(event);
					inThreads++;
				} else {
					kept.add(event);
				}
			}
			events = kept;
			if (inThreads > 0) {
				unrendered.merge("in a thread", inThreads, Integer::sum);
			}
		}
		boolean liveCall = liveCall(roomId);
		for (EventEntity event : events) {
			String day = RoomActivity.dayLabel(context, event.originServerTs);
			boolean header = !day.equals(lastDay);
			CallEvents.Signal signal = event.redacted ? CallEvents.Signal.NONE : CallEvents.of(event.type, event.content);
			if (signal.part() == CallEvents.Part.START && rangByState.contains(event.eventId)) {
				signal = CallEvents.Signal.HIDDEN;
			}
			if (signal.part() == CallEvents.Part.HIDDEN) {
				note(unrendered, event, "call signalling");
			}
			if (signal.part() != CallEvents.Part.NONE) {
				boolean outgoing = event.sender != null && event.sender.equals(selfUserId);
				String key = callKey(event, byId);
				switch (signal.part()) {
					case START -> {
						if (openCall != null) {
							if (openCall.event.sender != null && !openCall.event.sender.equals(event.sender)) {
								openCall.answered = true;
								if (key != null) {
									lastCall.add(key);
								}
							}
						} else {
							if (header) {
								rows.add(new DateHeader(day));
								lastDay = day;
							}
							lastCall.clear();
							lastCall.addAll(callKeys(event, byId));
							openCall = new Call(event, outgoing, signal.video());
							rows.add(openCall);
						}
					}
					case JOINED -> {
						if (openCall != null) {
							openCall.answered = true;
							if (key != null) {
								lastCall.add(key);
							}
						}
					}
					case END -> {
						if (openCall == null && key != null && (lastCall.contains(key) || event.originServerTs - lastEndTs < RECENT_END_MS)) {
						} else if (openCall == null) {
							if (header) {
								rows.add(new DateHeader(day));
								lastDay = day;
							}
							Call call = new Call(event, outgoing, signal.video());
							call.answered = !signal.decline();
							call.end(event, signal.decline());
							rows.add(call);
							lastCall.clear();
							lastCall.addAll(callKeys(event, byId));
							lastEndTs = event.originServerTs;
						} else {
							openCall.end(event, signal.decline() && !openCall.answered);
							openCall = null;
							lastEndTs = event.originServerTs;
						}
					}
					default -> {
					}
				}
			} else switch (event.type) {
				case "m.room.member", "m.room.name", "m.room.topic", "m.room.avatar", "m.beacon", "org.matrix.msc3672.beacon", "m.beacon_info", "org.matrix.msc3672.beacon_info" -> {
					String text = RoomPreview.text(context, event, selfUserId, names.get(event.sender));
					if (event.redacted && (event.type.endsWith("beacon") || event.type.endsWith("beacon_info"))) {
						note(unrendered, event, "deleted");
					} else if (text != null && content(event.content).boolOr("live", false) && event.type.endsWith("beacon_info")) {
						Message card = new Message(event, event.sender != null && event.sender.equals(selfUserId), RoomPreview.displayName(names.get(event.sender), event.sender));
						card.senderVerified = verified(event.sender);
										card.avatarUrl = avatars.get(event.sender);
						card.msgtype = "m.location";
						card.body = "";
						card.liveLocation = true;
						card.geoUri = sharePositions.containsKey(event.eventId) ? sharePositions.get(event.eventId) : livePositions.get(event.sender);
						Long end = shareEnd.get(event.sender);
						card.liveEnded = end != null && end > event.serverOrder;

						aggregateReactions(event, card.reactions, reactions, selfUserId);

						card.signature = signature(card);
						dayHeader(rows, header, day);
						lastDay = day;
						rows.add(card);
						rendered++;
					} else if (text != null && event.type.endsWith("beacon_info") && !content(event.content).boolOr("live", false)
							&& shareStart.containsKey(event.sender) && shareStart.get(event.sender) < event.serverOrder) {
						note(unrendered, event, "the end of a live share, said on its card");
					} else if (text != null) {
						dayHeader(rows, header, day);
						lastDay = day;
						State state = new State(event, text);
						rows.add(state);
					} else {
						note(unrendered, event, event.type.endsWith("beacon") || event.type.endsWith("beacon_info") ? "beacon, " + content(event.content).write().length() + " bytes of content" : "no text");
					}
				}
				case "m.room.message", "m.room.encrypted", "m.sticker" -> {
					if ("m.room.encrypted".equals(event.type) && EventEntity.DECRYPTION_WAITING == event.decryptionStatus) {
						String waitingKey = event.roomId + "|" + event.eventId;
						long now = System.currentTimeMillis();
						Long since = waitingSince.get(waitingKey);
						if (since == null) {
							since = now;
							waitingSince.put(waitingKey, since);
						}
						if (now - since < FRESH_WAIT_MS || now - event.originServerTs < FRESH_WAIT_MS) {
							note(unrendered, event, "waiting for a key");
							continue;
						}
					}
					if (beaconUpdate(event)) {
						note(unrendered, event, "live location update");
					} else if (editIds.contains(event.eventId)) {
						note(unrendered, event, "edit");
					} else if (event.redacted) {
						note(unrendered, event, "deleted");
					} else {
						dayHeader(rows, header, day);
						lastDay = day;
						if (markerPassed && !dividerDone && !selfUserId.equals(event.sender)) {
							rows.add(new Divider());
							dividerDone = true;
						}
						rows.add(message(event, roomId, byId, names, avatars, reactions, readUpTo, selfUserId, edits.get(event.eventId)));
						rendered++;
					}
				}
				case "m.poll.start", "org.matrix.msc3381.poll.start" -> {
					if (!event.redacted) {
						try {
							Poll row = poll(event, votes.getOrDefault(event.eventId, List.of()), endedPolls.contains(event.eventId), selfUserId, reactions, names);
							dayHeader(rows, header, day);
							lastDay = day;
							if (markerPassed && !dividerDone && !selfUserId.equals(event.sender)) {
								rows.add(new Divider());
								dividerDone = true;
							}
							rows.add(row);
							rendered++;
						} catch (RuntimeException e) {
							ru.rezvorck.valence.util.Logger.w("Room", "the poll " + event.eventId + " could not be read; no row", e);
						}
					}
				}
				default -> {
					note(unrendered, event, event.decryptionStatus == EventEntity.DECRYPTION_WAITING ? "waiting for a key" : null);
				}
			}
			if (!markerPassed && event.eventId.equals(fullyRead)) {
				markerPassed = true;
			}
		}

		for (Row row : rows) {
			String root = row instanceof Message message ? message.event.eventId : row instanceof Poll poll ? poll.event.eventId : null;
			if (root != null && threads.containsKey(root)) {
				List<EventEntity> answers = threads.get(root);
				EventEntity latest = answers.get(0);
				for (EventEntity answer : answers) {
					if (answer.serverOrder > latest.serverOrder) {
						latest = answer;
					}
				}
				int count = answers.size();
				String sender = RoomPreview.displayName(names.get(latest.sender), latest.sender);
				String snippet = firstLine(RoomPreview.text(context, latest, selfUserId, names.get(latest.sender)));
				if (row instanceof Message message) {
					message.threadCount = count;
					message.threadSender = sender;
					message.threadSnippet = snippet;
					message.signature = signature(message);
				} else if (row instanceof Poll poll) {
					poll.threadCount = count;
					poll.threadSender = sender;
					poll.threadSnippet = snippet;
					poll.signature = signature(poll);
				}
			}
		}

		if (!unrendered.isEmpty() || rendered > 0) {
			String summary = events.size() + " events, " + rows.size() + " rows, messages " + rendered + ", without a row: " + unrendered;
			if (!summary.equals(LAST_SUMMARY.put(roomId, summary))) {
				ru.rezvorck.valence.util.Logger.i("Room", "timeline " + (roomId.length() <= 8 ? roomId : roomId.substring(0, 8) + "…") + ": " + summary);
			}
		}

		if (!rows.isEmpty() && rows.get(rows.size() - 1) instanceof Divider) {
			rows.remove(rows.size() - 1);
		}

		for (int i = rows.size() - 1; i >= 0; i--) {
			if (rows.get(i) instanceof Call call) {
				call.active = liveCall && !call.ended();
				break;
			}
		}
		return rows;
	}

	private static final Map<String, String> LAST_SUMMARY = new HashMap<>();

	private static void note(Map<String, Integer> unrendered, EventEntity event, String why) {
		if (event == null) {
			unrendered.merge(why, 1, Integer::sum);
			return;
		}
		unrendered.merge(event.type + (why == null ? "" : " (" + why + ")"), 1, Integer::sum);
	}

	public static boolean isPoll(String type, String part) {
		return ru.rezvorck.valence.matrix.model.PollEvents.is(type, "poll." + part);
	}

	private static String text(JsonObject option) {
		return ru.rezvorck.valence.matrix.model.PollEvents.text(option);
	}

	public List<ForumRoom> forumRooms(Context context, String roomId, String selfUserId) {
		if (!ru.rezvorck.valence.ui.room.SpaceRoomsActivity.isForum(database, roomId)) {
			return List.of();
		}
		java.util.Set<String> ignored = ru.rezvorck.valence.data.Ignored.users(database);
		java.util.Set<String> mutedRooms = ru.rezvorck.valence.ui.RoomNotifications.mutedRooms(database);
		List<ForumRoom> rooms = new ArrayList<>();
		for (String childId : ru.rezvorck.valence.ui.room.SpaceRoomsActivity.listedRooms(database, roomId)) {
			RoomEntity child = database.rooms().get(childId);
			if (child == null || !(ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(child.membership) || ru.rezvorck.valence.matrix.model.Membership.INVITE.equals(child.membership))) {
				continue;
			}
			RoomPreview.Title title = RoomPreview.title(child, database.roomMembers().ofRoom(childId), selfUserId);
			String preview = null;
			long timestamp = child.lastEventTs;
			boolean mine = false;
			for (EventEntity event : database.events().latest(childId, 100)) {
				if (!RoomPreview.previewable(event) || (event.sender != null && ignored.contains(event.sender))) {
					continue;
				}
				UserEntity sender = event.sender == null ? null : database.users().get(event.sender);
				String text = RoomPreview.text(context, event, selfUserId, sender == null ? null : sender.displayName);
				if (text == null) {
					continue;
				}
				preview = text;
				timestamp = event.originServerTs;
				mine = event.sender != null && event.sender.equals(selfUserId);
				break;
			}
			child.notificationCount = ru.rezvorck.valence.data.UnreadCounts.of(database, child, selfUserId, ru.rezvorck.valence.app.ValenceApp.container(context).settings());
			rooms.add(new ForumRoom(child, title.name(), title.avatarUrl(), preview, timestamp, mine, mutedRooms.contains(childId)));
		}
		rooms.sort((a, b) -> Long.compare(b.timestamp, a.timestamp));
		return rooms;
	}

	public static Message replyTarget(Poll poll) {
		Message target = new Message(poll.event, poll.mine, poll.senderName);
		target.body = poll.question;
		target.msgtype = "m.text";
		return target;
	}

	static String marks(String body) {
		if (body == null) {
			return "-";
		}
		StringBuilder out = new StringBuilder();
		for (String mark : new String[] {"***", "**", "__", "~~", "||", "++", "`", "> ", "# ", "- ", "1. "}) {
			if (body.contains(mark)) {
				out.append(out.length() == 0 ? "" : " ").append(mark.trim());
			}
		}
		return out.length() == 0 ? "-" : out.toString();
	}

	private static String signature(Message row) {
		StringBuilder out = new StringBuilder(120);
		out.append(row.event.eventId).append('|').append(row.event.transactionId).append('|').append(row.event.decryptionStatus).append('|').append(row.redacted())
				.append('|').append(row.edited).append('|').append(row.otherReaders).append('|').append(row.threadCount).append('|').append(row.pinned).append('|').append(row.mentionsMe)
				.append('|').append(row.msgtype).append('|').append(row.locked).append('|').append(row.body == null ? 0 : row.body.hashCode()).append('|').append(row.senderName).append('|').append(row.avatarUrl)
				.append('|').append(row.geoUri).append('|').append(row.liveEnded).append('|').append(row.url).append('|').append(row.fileName).append('|').append(row.size)
				.append('|').append(row.caption == null ? 0 : row.caption.hashCode()).append('|').append(row.threadSnippet).append('|').append(row.replyEventId).append('|').append(row.mentionsMe)
				.append('|').append(row.forwardedFrom).append('|').append(row.forwardedAvatar).append('|').append(row.forwardedTime).append('|').append(row.forwardedRoom).append('|').append(row.forwardedEvent);
		for (Reaction reaction : row.reactions.values()) {
			out.append('|').append(reaction.key).append(':').append(reaction.count).append(':').append(reaction.mine);
		}
		return out.toString();
	}

	private static String signature(Poll row) {
		StringBuilder out = new StringBuilder(80);
		out.append(row.event.eventId).append('|').append(row.event.transactionId).append('|').append(row.event.decryptionStatus).append('|').append(row.event.redacted)
				.append('|').append(row.ended).append('|').append(row.voters).append('|').append(row.myVotes).append('|').append(row.maxSelections).append('|').append(row.threadCount).append('|').append(row.threadSnippet);
		for (Poll.Option option : row.options) {
			out.append('|').append(option.id()).append(':').append(option.votes());
		}
		for (Reaction reaction : row.reactions.values()) {
			out.append('|').append(reaction.key).append(':').append(reaction.count).append(':').append(reaction.mine);
		}
		return out.toString();
	}

	private static final Map<String, Integer> LIVE_NOTED = new HashMap<>();

	private static void liveLocationNote(String roomId, int beacons, int senders, EventEntity sample) {
		if (beacons == 0) {
			return;
		}
		Integer noted = LIVE_NOTED.get(roomId);
		if (noted == null || noted != beacons) {
			LIVE_NOTED.put(roomId, beacons);
			ru.rezvorck.valence.util.Logger.i("Room", "live location of " + roomId + ": " + beacons + " beacon(s) in the room, " + senders + " sender(s) with a position"
					+ (sample == null ? "" : "; a beacon without a position: keys " + content(sample.content).keys() + ", content " + sample.content));
		}
	}

	private static boolean beaconUpdate(EventEntity event) {
		JsonObject content = content(event.content);
		boolean beacon = "m.beacon".equals(event.type) || "org.matrix.msc3672.beacon".equals(event.type);
		if (beacon) {
			return true;
		}
		boolean reference = "m.reference".equals(content.objectOr("m.relates_to", Json.object()).stringOr("rel_type", ""));
		return "m.room.message".equals(event.type) && "m.location".equals(content.stringOr("msgtype", "")) && reference;
	}

	private static String beaconPosition(EventEntity event) {
		try {
			return geoIn(Json.parse(event.content));
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String geoIn(ru.rezvorck.valence.json.Json value) {
		if (value == null || value.isNull()) {
			return null;
		}
		if (value.isString()) {
			String text = value.asString();
			return text.startsWith("geo:") ? text : null;
		}
		if (value.isContainer()) {
			if (value instanceof JsonObject object) {
				for (String key : object.keys()) {
					String found = geoIn(object.get(key));
					if (found != null) {
						return found;
					}
				}
			} else {
				for (ru.rezvorck.valence.json.Json item : value.asArray().values()) {
					String found = geoIn(item);
					if (found != null) {
						return found;
					}
				}
			}
		}
		return null;
	}

	private Poll poll(EventEntity event, List<EventEntity> responses, boolean ended, String selfUserId, Map<String, List<EventEntity>> reactions, Map<String, String> names) {
		JsonObject raw = content(event.content);
		JsonObject start = ru.rezvorck.valence.matrix.model.PollEvents.start(raw);
		JsonObject questionObject = start.objectOr("question", Json.object());
		JsonArray answersList = start.arrayOr("answers", Json.array());

		if (POLLS_LOGGED.add(event.eventId)) {
			if (POLLS_LOGGED.size() > 64) {
				java.util.Iterator<String> eldest = POLLS_LOGGED.iterator();
				eldest.next();
				eldest.remove();
			}
		ru.rezvorck.valence.util.Logger.i("Room", "poll " + (event.eventId.length() <= 8 ? event.eventId : event.eventId.substring(0, 8) + "…") + ": content keys " + raw.keys() + "; start keys " + start.keys() + "; question keys " + questionObject.keys() + "; answers " + answersList.values().size() + "; first answer keys " + (answersList.values().isEmpty() ? List.of() : answersList.values().get(0).asObject().keys()));
		}
		String question = text(questionObject);
		boolean disclosed = "m.poll.disclosed".equals(start.stringOr("kind", ""));
		Map<String, String> texts = new LinkedHashMap<>();
		for (Json answer : answersList.values()) {
			JsonObject option = answer.asObject();
			texts.put(option.stringOr("id", ""), text(option));
		}
		Map<String, java.util.Set<String>> bySender = new HashMap<>();
		for (EventEntity response : responses) {
			if (response.redacted) {
				bySender.remove(response.sender);
				continue;
			}
			java.util.Set<String> chosen = new java.util.HashSet<>();
			JsonArray chosenIds = ru.rezvorck.valence.matrix.model.PollEvents.response(content(response.content)).arrayOr("answers", Json.array());
			for (Json id : chosenIds.values()) {
				chosen.add(id.asString());
			}
			bySender.put(response.sender, chosen);
		}
		List<Poll.Option> options = new ArrayList<>();
		for (Map.Entry<String, String> option : texts.entrySet()) {
			int count = 0;
			for (java.util.Set<String> chosen : bySender.values()) {
				if (chosen.contains(option.getKey())) {
					count++;
				}
			}
			options.add(new Poll.Option(option.getKey(), option.getValue(), count));
		}
		java.util.Set<String> mine = bySender.getOrDefault(selfUserId, java.util.Set.of());
		Poll poll = new Poll(event, question, options, disclosed, ended, event.sender != null && event.sender.equals(selfUserId), mine, bySender.size());
		poll.senderName = RoomPreview.displayName(names.get(event.sender), event.sender);
		poll.senderVerified = verified(event.sender);
		aggregateReactions(event, poll.reactions, reactions, selfUserId);
		Long max = start.longOr("max_selections", 1L);
		poll.maxSelections = max == null ? 1 : (int) Math.max(1, Math.min(1000, max));
		poll.signature = signature(poll);
		return poll;
	}

	private static String callKey(EventEntity event, Map<String, EventEntity> byId) {
		java.util.List<String> keys = callKeys(event, byId);
		return keys.isEmpty() ? null : keys.get(0);
	}

	static void aggregateReactions(EventEntity event, Map<String, Reaction> into, Map<String, List<EventEntity>> late, String selfUserId) {
		JsonObject relations = event.unsignedJson == null ? null : content(event.unsignedJson).objectOr("m.relations", null);
		JsonObject annotation = relations == null ? null : relations.objectOr("m.annotation", null);
		JsonArray chunk = annotation == null ? null : annotation.arrayOr("chunk", null);
		java.util.Set<String> counted = new java.util.HashSet<>();
		if (chunk != null) {
			for (ru.rezvorck.valence.json.Json item : chunk.values()) {
				JsonObject reaction = item.asObject();
				String key = reaction.stringOr("key", null);
				if (key == null) {
					continue;
				}
				Reaction aggregate = into.computeIfAbsent(key, Reaction::new);
				aggregate.count++;
				counted.add(reaction.stringOr("event_id", null));
				if (reaction.stringOr("sender", "").equals(selfUserId)) {
					aggregate.mine = true;
					aggregate.myEventId = reaction.stringOr("event_id", aggregate.myEventId);
				}
			}
		}
		for (EventEntity reaction : late.getOrDefault(event.eventId, List.of())) {
			if (counted.contains(reaction.eventId)) {
				continue;
			}
			String key = content(reaction.content).objectOr("m.relates_to", Json.object()).stringOr("key", null);
			if (key == null) {
				continue;
			}
			Reaction aggregate = into.computeIfAbsent(key, Reaction::new);
			aggregate.count++;
			if (reaction.sender != null && reaction.sender.equals(selfUserId)) {
				aggregate.mine = true;
				aggregate.myEventId = reaction.eventId;
			}
		}
	}

	private static java.util.List<String> callKeys(EventEntity event, Map<String, EventEntity> byId) {
		JsonObject content = content(event.content);
		java.util.List<String> keys = new ArrayList<>();
		switch (event.type == null ? "" : event.type) {
			case "org.matrix.msc3401.call.member" -> {
				if (event.stateKey != null) {
					keys.add("m:" + event.stateKey);
				}
			}
			case "org.matrix.msc4075.rtc.notification" -> {
				String state = content.objectOr("m.relates_to", Json.object()).stringOr("event_id", null);
				EventEntity referenced = state == null ? null : byId.get(state);
				keys.add(referenced != null && referenced.stateKey != null ? "m:" + referenced.stateKey : "n:" + state);
				keys.add("d:" + event.eventId);
			}
			case "org.matrix.msc4310.rtc.decline" -> keys.add("d:" + content.objectOr("m.relates_to", Json.object()).stringOr("event_id", ""));
			default -> {
				String id = content.stringOr("call_id", null);
				if (id != null) {
					keys.add("c:" + id);
				}
			}
		}
		return keys;
	}
	private Message message(EventEntity event, String roomId, Map<String, EventEntity> byId, Map<String, String> names, Map<String, String> avatars,
			Map<String, List<EventEntity>> reactions, Map<String, Long> readUpTo, String selfUserId, EventEntity editOf) {
		boolean mine = event.sender != null && event.sender.equals(selfUserId);
		Message row = new Message(event, mine, RoomPreview.displayName(names.get(event.sender), event.sender));
		row.senderVerified = verified(event.sender);
		boolean locked = "m.room.encrypted".equals(event.type);
		row.avatarUrl = avatars.get(event.sender);
		JsonObject content = content(event.content);
		row.msgtype = content.stringOr("msgtype", "");
		JsonObject forwardedFrom = row.redacted() ? null : content.objectOr(FORWARDED_FROM, null);
		if (forwardedFrom != null) {
			String who = forwardedFrom.stringOr("sender_name", null);
			if (who == null || who.isEmpty()) {
				who = RoomPreview.displayName(null, forwardedFrom.stringOr("sender", null));
			}
			row.forwardedFrom = who == null || who.isEmpty() ? null : who;
			row.forwardedAvatar = forwardedFrom.stringOr("avatar_url", null);
			row.forwardedTime = forwardedFrom.longOr("ts", 0L);
			row.forwardedRoom = forwardedFrom.stringOr("room_id", null);
			row.forwardedEvent = forwardedFrom.stringOr("event_id", null);
		}
		if ("m.sticker".equals(event.type) && row.msgtype.isEmpty()) {
			row.msgtype = "m.image";
			row.sticker = true;
		}
		row.body = row.redacted() ? null : content.stringOr("body", "");
		boolean reply = RoomPreview.isReply(content);
		String rawBody = row.body;
		if (reply) {
			row.body = RoomPreview.stripReplyFallback(row.body, true);
		}
		row.formattedBody = row.redacted() ? null : ru.rezvorck.valence.matrix.model.Replies.stripHtmlFallback(content.stringOr("formatted_body", null), rawBody, reply);
		row.format = content.stringOr("format", null);

		if (event.eventId != null && row.body != null && (row.body.contains("++") || row.body.contains("**") || row.body.contains("~~")) && LOGGED_MARKUP.add(event.eventId)) {
			ru.rezvorck.valence.util.Logger.d("Room", "the markup of " + event.eventId + " from " + event.sender + ": body=" + row.body.length() + " chars, marks " + marks(row.body) + " | formatted=" + (row.formattedBody == null ? "-" : row.formattedBody.length() + " chars") + " | spans=" + ru.rezvorck.valence.markdown.Markdown.parse(row.body).size());
		}
		row.mentioned = ru.rezvorck.valence.matrix.model.Mentions.of(content);
		row.mentioned.addAll(ru.rezvorck.valence.matrix.model.Mentions.linked(row.formattedBody));
		row.roomMention = ru.rezvorck.valence.matrix.model.Mentions.roomFlag(content);
		EventEntity answered = lookup(roomId, byId, ru.rezvorck.valence.matrix.model.Replies.repliedTo(content));
		row.pinned = event.eventId != null && pinned.contains(event.eventId);
		row.mentionsMe = !mine && (row.mentioned.contains(selfUserId) || row.roomMention
				|| ru.rezvorck.valence.matrix.model.Mentions.mentionsUser(content, selfUserId, names.get(selfUserId))
				|| answered != null && selfUserId.equals(answered.sender));
		if (row.mentionsMe && event.eventId != null && MENTIONS_LOGGED.add(event.eventId)) {
			if (MENTIONS_LOGGED.size() > 64) {
				java.util.Iterator<String> eldest = MENTIONS_LOGGED.iterator();
				eldest.next();
				eldest.remove();
			}
			ru.rezvorck.valence.util.Logger.i("Room", "a message of " + event.sender + " mentions this account: m.mentions=" + row.mentioned + ", room=" + row.roomMention
					+ (answered != null ? ", a reply to " + answered.eventId : ""));
		}
		row.names = names;
		row.url = content.stringOr("url", null);
		JsonObject file = content.objectOr("file", null);
		if (row.url == null && file != null) {
			row.url = file.stringOr("url", null);
		}
		row.file = file == null ? null : file.write();
		JsonObject info = content.objectOr("info", Json.object());
		row.size = info.longOr("size", 0L);
		row.width = toInt(info.longOr("w", 0L));
		row.height = toInt(info.longOr("h", 0L));
		row.thumbnailUrl = info.stringOr("thumbnail_url", null);
		if (info.has("thumbnail_file")) {
			row.thumbnailFile = info.objectOr("thumbnail_file", Json.object()).write();
			row.thumbnailUrl = info.objectOr("thumbnail_file", Json.object()).stringOr("url", row.thumbnailUrl);
		}
		row.fileName = content.stringOr("filename", row.body);
		row.mimeType = info.stringOr("mimetype", null);
		JsonObject local = content.objectOr(ru.rezvorck.valence.sync.Outbox.LOCAL, null);
		if (local != null && row.event.eventId != null && row.event.eventId.startsWith("~")) {
			row.localPath = local.stringOr("path", null);
			row.localMime = local.stringOr("mime", null);
			if (row.size <= 0) {
				row.size = local.longOr("size", 0L);
			}
			if (row.mimeType == null) {
				row.mimeType = row.localMime;
			}
		}
		JsonObject audioInfo = content.objectOr("org.matrix.msc1767.audio", null);
		row.durationMs = Math.max(info.longOr("duration", 0L), audioInfo == null ? 0L : audioInfo.longOr("duration", 0L));
		row.caption = caption(row.msgtype, row.body, content.stringOr("filename", null));
		JsonObject pack = row.sticker ? content.objectOr("ru.rezvorck.valence.sticker_pack", null) : null;
		if (pack != null) {
			row.stickerPack = pack.stringOr("url", null);
			row.stickerPackName = pack.stringOr("name", null);
		}
		row.geoUri = content.stringOr("geo_uri", null);

		java.util.Set<String> counted = new java.util.HashSet<>();

		EventEntity edit = editOf;
		if (edit == null && event.unsignedJson != null && !row.redacted()) {
			JsonObject relations = content(event.unsignedJson).objectOr("m.relations", null);
			JsonObject replace = relations == null ? null : relations.objectOr("m.replace", null);
			String editId = replace == null ? null : replace.stringOr("event_id", null);
			edit = editId == null ? null : lookup(roomId, byId, editId);
		}
		if (edit != null && !row.redacted()) {
			JsonObject newContent = content(edit.content).objectOr("m.new_content", null);
			if (newContent != null) {
				row.body = newContent.stringOr("body", row.body);
				row.formattedBody = newContent.stringOr("formatted_body", null);
				row.format = newContent.stringOr("format", null);
				row.msgtype = newContent.stringOr("msgtype", row.msgtype);
				row.caption = caption(row.msgtype, row.body, newContent.stringOr("filename", content.stringOr("filename", null)));
				row.edited = true;
				locked = false;

				if (edit.eventId != null && LOGGED_EDITS.add(edit.eventId)) {
					ru.rezvorck.valence.util.Logger.i("Room", "the edit of " + event.eventId + " is applied (" + edit.eventId + "): body=" + row.body.length() + " chars | formatted=" + (row.formattedBody == null ? "-" : "html"));
				}
			}
		}
		row.locked = locked;
		if (!row.redacted()) {
			aggregateReactions(event, row.reactions, reactions, selfUserId);
		}
		if (!row.redacted()) {
			JsonObject relatesTo = content.objectOr("m.relates_to", null);
			JsonObject inReplyTo = relatesTo == null ? null : relatesTo.objectOr("m.in_reply_to", null);
			String replyId = inReplyTo == null ? null : inReplyTo.stringOr("event_id", null);
			row.replyEventId = replyId;
			EventEntity replied = replyId == null ? null : lookup(roomId, byId, replyId);
			if (replied != null) {
				row.replySender = RoomPreview.displayName(names.get(replied.sender), replied.sender);
				row.replyMsgtype = replied.redacted ? null : content(replied.content).stringOr("msgtype", null);
				String body = replied.redacted ? "" : content(replied.content).stringOr("body", "");
				row.replySnippet = firstLine(RoomPreview.stripReplyFallback(body, RoomPreview.isReply(content(replied.content))));
			}
		}
		int readersCount = 0;
		for (Long order : readUpTo.values()) {
			if (order >= event.serverOrder) {
				readersCount++;
			}
		}
		row.otherReaders = readersCount;
		row.signature = signature(row);
		return row;
	}

	private EventEntity lookup(String roomId, Map<String, EventEntity> byId, String eventId) {
		EventEntity event = byId.get(eventId);
		return event != null ? event : database.events().get(roomId, eventId);
	}

	public static String caption(String msgtype, String body, String filename) {
		return ru.rezvorck.valence.matrix.model.Attachments.caption(msgtype, body, filename);
	}

	private static String firstLine(String text) {
		int newline = text.indexOf('\n');
		return newline < 0 ? text : text.substring(0, newline);
	}

	private static int toInt(Long value) {
		return value == null ? 0 : (int) Math.max(0, Math.min(Integer.MAX_VALUE, value));
	}

	private boolean liveCall(String roomId) {
		List<ru.rezvorck.valence.matrix.model.Rtc.Membership> memberships = new ArrayList<>();
		try {
			for (EventEntity event : database.events().stateEvents(roomId)) {
				if (ru.rezvorck.valence.matrix.model.Rtc.MEMBER.equals(event.type) || "m.rtc.member".equals(event.type)) {
					memberships.add(new ru.rezvorck.valence.matrix.model.Rtc.Membership(event.stateKey, event.sender, content(event.content), event.originServerTs));
				}
			}
		} catch (RuntimeException e) {
		}
		return ru.rezvorck.valence.matrix.model.Rtc.callActive(memberships, System.currentTimeMillis());
	}

	private static JsonObject content(String json) {
		try {
			return Json.parse(json).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			return Json.object();
		}
	}
}
