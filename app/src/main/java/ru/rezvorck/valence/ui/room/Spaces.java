package ru.rezvorck.valence.ui.room;

import java.io.IOException;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.util.Logger;

final class Spaces {
	private static final String TAG = "Room";

	private Spaces() {}

	static void add(AppContainer container, String spaceId, String roomId, String server, boolean inRoom) throws IOException {
		RoomApi rooms = new RoomApi(container.api());
		rooms.setState(spaceId, "m.space.child", roomId, Json.object().put("via", Json.array().add(server)));
		if (inRoom) {
			try {
				rooms.setState(roomId, "m.space.parent", spaceId, Json.object().put("via", Json.array().add(server)));
			} catch (IOException | RuntimeException e) {
				Logger.i(TAG, "the room " + roomId + " lists the space only one way: its own entry was refused (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ")");
			}
		}
		Logger.i(TAG, "the room " + roomId + " is added to the space " + spaceId);
	}

	static void remove(AppContainer container, String spaceId, String roomId, boolean inRoom) throws IOException {
		RoomApi rooms = new RoomApi(container.api());
		rooms.setState(spaceId, "m.space.child", roomId, Json.object());
		if (inRoom) {
			try {
				rooms.setState(roomId, "m.space.parent", spaceId, Json.object());
			} catch (IOException | RuntimeException e) {
				Logger.i(TAG, "the room " + roomId + " leaves the space only one way: its own entry was refused (" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()) + ")");
			}
		}
		Logger.i(TAG, "the room " + roomId + " is removed from the space " + spaceId);
	}

	static String serverOf(String userId) {
		int colon = userId == null ? -1 : userId.indexOf(':');
		return colon < 0 ? "matrix.org" : userId.substring(colon + 1);
	}
}
