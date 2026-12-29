package ru.rezvorck.valence.data;

import java.util.Set;

import ru.rezvorck.valence.matrix.model.IgnoredUsers;

public final class Ignored {
	private Ignored() {}

	public static Set<String> users(AppDatabase database) {
		AccountDataEntity row = database.accountData().get(IgnoredUsers.TYPE);
		return IgnoredUsers.parse(row == null ? null : row.content);
	}
}
