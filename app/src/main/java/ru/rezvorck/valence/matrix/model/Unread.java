package ru.rezvorck.valence.matrix.model;

public final class Unread {
	private Unread() {}

	public static int adjust(int serverCount, int callNotifications) {
		return Math.max(0, serverCount - Math.max(0, callNotifications));
	}
}
