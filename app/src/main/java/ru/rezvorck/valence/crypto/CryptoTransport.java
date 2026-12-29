package ru.rezvorck.valence.crypto;

import java.io.IOException;

import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public interface CryptoTransport {
	int uploadKeys(JsonObject deviceKeys, JsonObject oneTimeKeys) throws IOException;

	JsonObject queryKeys(JsonObject deviceKeysRequest) throws IOException;

	JsonObject uploadSignatures(JsonArray signatures) throws IOException;

	JsonObject claimKeys(JsonObject oneTimeKeysRequest) throws IOException;

	void sendToDevice(String type, String transactionId, JsonObject messages) throws IOException;

	JsonObject accountData(String type) throws IOException;

	void putAccountData(String type, JsonObject content) throws IOException;

	JsonObject crossSigningKeys(String userId) throws IOException;

	JsonObject backupVersion() throws IOException;

	JsonObject backupKeys(String version) throws IOException;
}
