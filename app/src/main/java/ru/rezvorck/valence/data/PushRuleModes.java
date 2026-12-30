package ru.rezvorck.valence.data;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.model.NotificationMode;

public final class PushRuleModes {
	private PushRuleModes() {}

	public static NotificationMode of(AppDatabase database, String roomId) {
		return NotificationMode.of(global(database), roomId);
	}

	public static JsonObject global(AppDatabase database) {
		AccountDataEntity row = database.accountData().get("m.push_rules");
		if (row == null) {
			return null;
		}
		try {
			return Json.parse(row.content).asObject().objectOr("global", null);
		} catch (JsonParseException | IllegalStateException e) {
			return null;
		}
	}

	public static void store(AppDatabase database, JsonObject global) {
		ru.rezvorck.valence.sync.SyncReducer.storeAccountData(database, "m.push_rules", Json.object().put("global", global));
	}
}
