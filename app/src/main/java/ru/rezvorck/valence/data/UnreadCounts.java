package ru.rezvorck.valence.data;

import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.matrix.model.Unread;

public final class UnreadCounts {
	private UnreadCounts() {}

	public static int of(AppDatabase database, RoomEntity room, String selfUserId, Settings settings) {
		if (room.notificationCount <= 0 || room.fullyRead == null || selfUserId == null) {
			return room.notificationCount;
		}
		EventEntity marker = database.events().get(room.roomId, room.fullyRead);
		if (marker == null || marker.serverOrder <= 0) {
			return room.notificationCount;
		}
		long consumed = settings == null ? 0L : settings.callConsumed(room.roomId);
		return Unread.adjust(room.notificationCount, database.events().countCallNotificationsAfter(room.roomId, marker.serverOrder, consumed, selfUserId));
	}
}
