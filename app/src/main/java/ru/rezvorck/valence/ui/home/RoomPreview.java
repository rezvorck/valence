package ru.rezvorck.valence.ui.home;

import android.content.Context;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.model.CallEvents;

public final class RoomPreview {
	private RoomPreview() {}

	public static boolean previewable(EventEntity event) {
		if ("m.room.member".equals(event.type) && profileUpdate(event)) {
			return false;
		}
		if (isBeacon(event.type)) {
			return !event.redacted && content(event).boolOr("live", false);
		}
		if (ru.rezvorck.valence.ui.room.TimelineRows.isPoll(event.type, "start")) {
			return !event.redacted;
		}
		if (CallEvents.isCall(event.type)) {
			return !event.redacted && CallEvents.of(event.type, event.content).part() == CallEvents.Part.START;
		}
		if (event.redacted) {
			return false;
		}
		return switch (event.type) {
			case "m.room.message", "m.room.encrypted", "m.sticker", "m.room.member", "m.room.name", "m.room.topic",
					"m.room.avatar" -> true;
			default -> false;
		};
	}

	public static String text(Context context, EventEntity event, String selfUserId, String senderName) {
		return text(context, event, selfUserId, senderName, null);
	}

	public static String text(Context context, EventEntity event, String selfUserId, String senderName, java.util.function.Function<String, String> names) {
		JsonObject content = content(event);
		String sender = sender(context, event.sender, selfUserId, senderName);
		switch (event.type) {
			case "m.room.message" -> {
				JsonObject edited = content.objectOr("m.new_content", null);
				if (edited != null) {
					content = edited;
				}
				String msgtype = content.stringOr("msgtype", "");
				String body = content.stringOr("body", "");

				String formatted = content.stringOr("formatted_body", null);
				if (formatted != null && formatted.contains("<")) {
					String shown = ru.rezvorck.valence.markdown.HtmlSpans.render(context, formatted).toString();
					if (!shown.isBlank()) {
						body = shown;
					}
				}
				boolean reply = isReply(content);
				String caption = ru.rezvorck.valence.ui.room.TimelineRows.caption(msgtype, body, content.stringOr("filename", null));
				boolean hasCaption = caption != null && !caption.isBlank();
				return switch (msgtype) {
					case "m.emote" -> sender + " " + mentioned(ru.rezvorck.valence.markdown.Markdown.plain(stripReplyFallback(body, reply)), names);
					case "m.image" -> sender + ": " + (hasCaption ? context.getString(R.string.preview_image_caption, mentioned(ru.rezvorck.valence.markdown.Markdown.plain(caption), names)) : context.getString(R.string.preview_image));
					case "m.file" -> sender + ": " + context.getString(R.string.preview_file, content.stringOr("filename", body)) + (hasCaption ? ": " + mentioned(ru.rezvorck.valence.markdown.Markdown.plain(caption), names) : "");
					case "m.audio" -> sender + ": " + (hasCaption ? context.getString(R.string.preview_audio_caption, mentioned(ru.rezvorck.valence.markdown.Markdown.plain(caption), names))
							: context.getString(content.has("org.matrix.msc3245.voice") ? R.string.preview_voice : R.string.preview_audio));
					case "m.video" -> sender + ": " + (hasCaption ? context.getString(R.string.preview_video_caption, mentioned(ru.rezvorck.valence.markdown.Markdown.plain(caption), names)) : context.getString(R.string.preview_video));
					case "m.location" -> sender + ": " + context.getString(R.string.preview_location);
					default -> sender + ": " + mentioned(ru.rezvorck.valence.markdown.Markdown.plain(stripReplyFallback(body, reply)), names);
				};
			}
			case "m.room.encrypted" -> {
				return context.getString(R.string.preview_encrypted);
			}
			case "m.sticker" -> {
				return sender + ": " + context.getString(R.string.preview_sticker);
			}
			case "m.room.member" -> {
				if (profileUpdate(event)) {
					return context.getString(R.string.preview_profile, sender);
				}
				boolean self = event.stateKey != null && event.stateKey.equals(selfUserId);
				String target = displayName(content.stringOr("displayname", null), event.stateKey);
				return switch (content.stringOr("membership", "")) {
					case "join" -> self ? context.getString(R.string.preview_you_joined) : context.getString(R.string.preview_joined, target);
					case "leave", "ban" -> self ? context.getString(R.string.preview_you_left) : context.getString(R.string.preview_left, target);
					default -> null;
				};
			}
			case "m.room.name" -> {
				return context.getString(R.string.preview_room_name, sender);
			}
			case "m.room.topic" -> {
				return context.getString(R.string.preview_room_topic, sender);
			}
			case "m.room.avatar" -> {
				return context.getString(R.string.preview_room_avatar, sender);
			}
			case "m.poll.start", "org.matrix.msc3381.poll.start" -> {
				return sender + ": " + context.getString(R.string.preview_poll);
			}
			case "m.beacon", "org.matrix.msc3672.beacon", "m.beacon_info", "org.matrix.msc3672.beacon_info" -> {
				boolean live = content(event).boolOr("live", false);
				if (live) {
					return context.getString(R.string.state_live_location, sender);
				}
				return event.type.endsWith("beacon_info") ? context.getString(R.string.state_live_location_ended, sender) : null;
			}
			default -> {
				CallEvents.Signal call = CallEvents.of(event.type, event.content);
				if (call.part() != CallEvents.Part.START) {
					return null;
				}
				return sender + ": " + context.getString(call.video() ? R.string.preview_call_video : R.string.preview_call);
			}
		}
	}

	public static String mentioned(String text, java.util.function.Function<String, String> names) {
		String labels = ru.rezvorck.valence.matrix.model.Mentions.labels(text);
		if (labels == null || names == null) {
			return labels;
		}
		for (String id : ru.rezvorck.valence.matrix.model.Mentions.users(labels)) {
			String name = names.apply(id);
			if (name != null && !name.isBlank()) {
				labels = labels.replace(id, name);
			}
		}

		if (labels != null && ru.rezvorck.valence.matrix.model.Mentions.room(labels)) {
			labels = ru.rezvorck.valence.matrix.model.Mentions.ROOM_PATTERN.matcher(labels).replaceAll("room");
		}
		return labels;
	}

	public static boolean isReply(ru.rezvorck.valence.json.JsonObject content) {
		return ru.rezvorck.valence.matrix.model.Replies.isReply(content);
	}

	public static String stripReplyFallback(String body) {
		return ru.rezvorck.valence.matrix.model.Replies.stripFallback(body);
	}

	public static String stripReplyFallback(String body, boolean reply) {
		return ru.rezvorck.valence.matrix.model.Replies.stripFallback(body, reply);
	}

	public static String sender(Context context, String userId, String selfUserId, String displayName) {
		if (userId == null || userId.equals(selfUserId)) {
			return context.getString(R.string.preview_you);
		}
		return displayName(displayName, userId);
	}

	public record Title(String name, String avatarUrl) {}

	public static Title title(ru.rezvorck.valence.data.RoomEntity room, Iterable<ru.rezvorck.valence.data.RoomMemberEntity> members, String selfUserId) {
		if (room.name != null && !room.name.isEmpty()) {
			return new Title(room.name, room.avatarUrl);
		}
		if (room.canonicalAlias != null) {
			return new Title(room.canonicalAlias, room.avatarUrl);
		}
		ru.rezvorck.valence.data.RoomMemberEntity other = null;
		int count = 0;
		for (ru.rezvorck.valence.data.RoomMemberEntity member : members) {
			boolean there = ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(member.membership) || ru.rezvorck.valence.matrix.model.Membership.INVITE.equals(member.membership);
			if (there && !member.userId.equals(selfUserId)) {
				other = member;
				count++;
			}
		}
		if (count == 1) {
			return new Title(displayName(other.displayName, other.userId), other.avatarUrl != null ? other.avatarUrl : room.avatarUrl);
		}
		return new Title(room.roomId, room.avatarUrl);
	}

	public static String displayName(String displayName, String userId) {
		if (displayName != null && !displayName.isEmpty()) {
			return displayName;
		}
		if (userId == null) {
			return "";
		}
		int colon = userId.indexOf(':');
		String local = colon < 0 ? userId : userId.substring(0, colon);
		return local.startsWith("@") || local.startsWith("!") || local.startsWith("#") ? local.substring(1) : local;
	}

	public static boolean profileUpdate(EventEntity event) {
		if (event.unsignedJson == null || event.stateKey == null) {
			return false;
		}
		JsonObject unsigned;
		try {
			unsigned = Json.parse(event.unsignedJson).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			return false;
		}
		String before = unsigned.objectOr("prev_content", Json.object()).stringOr("membership", null);
		String now = content(event).stringOr("membership", null);
		return before != null && before.equals(now);
	}

	private static boolean isBeacon(String type) {
		return "m.beacon".equals(type) || "org.matrix.msc3672.beacon".equals(type) || "m.beacon_info".equals(type) || "org.matrix.msc3672.beacon_info".equals(type);
	}

	private static JsonObject content(EventEntity event) {
		try {
			return Json.parse(event.content).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			return Json.object();
		}
	}
}
