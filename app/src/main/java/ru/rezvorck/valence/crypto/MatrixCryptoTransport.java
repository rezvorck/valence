package ru.rezvorck.valence.crypto;

import java.io.IOException;

import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.AccountDataApi;
import ru.rezvorck.valence.matrix.api.KeysApi;

public final class MatrixCryptoTransport implements CryptoTransport {
	private final KeysApi keys;
	private final AccountDataApi accountData;

	public MatrixCryptoTransport(KeysApi keys, AccountDataApi accountData) {
		this.keys = keys;
		this.accountData = accountData;
	}

	@Override
	public int uploadKeys(JsonObject deviceKeys, JsonObject oneTimeKeys) throws IOException {
		return keys.upload(deviceKeys, oneTimeKeys);
	}

	@Override
	public JsonObject queryKeys(JsonObject deviceKeysRequest) throws IOException {
		return keys.queryAll(deviceKeysRequest);
	}

	@Override
	public JsonObject uploadSignatures(JsonArray signatures) throws IOException {
		return keys.uploadSignatures(signatures);
	}

	@Override
	public JsonObject claimKeys(JsonObject oneTimeKeysRequest) throws IOException {
		return keys.claim(oneTimeKeysRequest);
	}

	@Override
	public void sendToDevice(String type, String transactionId, JsonObject messages) throws IOException {
		keys.sendToDevice(type, transactionId, messages);
	}

	@Override
	public JsonObject accountData(String type) throws IOException {
		return accountData.get(type);
	}

	@Override
	public void putAccountData(String type, JsonObject content) throws IOException {
		accountData.put(type, content);
	}

	@Override
	public JsonObject crossSigningKeys(String userId) throws IOException {
		JsonObject response = keys.queryAll(Json.object().put(userId, Json.array()));
		return Json.object()
				.put("master", section(response.objectOr("master_keys", Json.object()), userId))
				.put("self_signing", section(response.objectOr("self_signing_keys", Json.object()), userId))
				.put("user_signing", section(response.objectOr("user_signing_keys", Json.object()), userId));
	}

	private static JsonObject section(JsonObject section, String userId) {
		return section.objectOr(userId, Json.object());
	}

	@Override
	public JsonObject backupVersion() throws IOException {
		return keys.backupVersion();
	}

	@Override
	public JsonObject backupKeys(String version) throws IOException {
		return keys.backupKeys(version);
	}
}
