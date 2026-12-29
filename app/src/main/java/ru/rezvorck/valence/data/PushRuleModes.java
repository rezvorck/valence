package ru.rezvorck.valence.data;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.model.NotificationMode;

public final class PushRuleModes {
	private PushRuleModes() {}

	public static NotificationMode of(AppDatabase database, String roomId) {
		AccountDataEntity row = database.accountData().get("m.push_rules");
		if (row == null) {
			return NotificationMode.ALL;
		}
		try {
			return NotificationMode.of(Json.parse(row.content).asObject().objectOr("global", null), roomId);
		} catch (JsonParseException | IllegalStateException e) {
			return NotificationMode.ALL;
		}
	}
}
