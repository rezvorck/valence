package ru.rezvorck.valence.data;

import java.util.Set;

public final class SavedContacts {
	private SavedContacts() {}

	public static Set<String> users(AppDatabase database) {
		AccountDataEntity row = database.accountData().get(ru.rezvorck.valence.matrix.model.ContactList.TYPE);
		return ru.rezvorck.valence.matrix.model.ContactList.parse(row == null ? null : row.content);
	}
}
