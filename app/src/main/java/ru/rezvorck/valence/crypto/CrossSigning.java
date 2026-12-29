package ru.rezvorck.valence.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import ru.rezvorck.valence.crypto.primitives.Ed25519;
import ru.rezvorck.valence.json.CanonicalJson;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;

public final class CrossSigning {
	private CrossSigning() {}

	public static JsonObject masterOf(JsonObject response, String user) {
		return response.objectOr("master_keys", Json.object()).objectOr(user, null);
	}

	public static JsonObject selfSigningOf(JsonObject response, String user) {
		return response.objectOr("self_signing_keys", Json.object()).objectOr(user, null);
	}

	public static String publicKey(JsonObject keyObject) {
		JsonObject keys = keyObject == null ? null : keyObject.objectOr("keys", null);
		if (keys == null || keys.size() != 1) {
			return null;
		}
		String value = keys.stringOr(keys.keys().iterator().next(), null);
		return value == null ? null : value.replace("=", "");
	}

	public static boolean signedBy(String user, JsonObject signed, String signingPublic) {
		if (signed == null || signingPublic == null) {
			return false;
		}
		String signature = signed.objectOr("signatures", Json.object()).objectOr(user, Json.object()).stringOr("ed25519:" + signingPublic, null);
		if (signature == null) {
			return false;
		}
		try {
			return Ed25519.verify(decode(signingPublic), CanonicalJson.forSignature(signed).getBytes(StandardCharsets.UTF_8), decode(signature));
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	public static boolean chainHolds(String user, JsonObject master, JsonObject selfSigning) {
		return master != null && selfSigning != null && signedBy(user, selfSigning, publicKey(master));
	}

	public static boolean deviceSigned(String user, JsonObject selfSigning, JsonObject deviceKeys) {
		return selfSigning != null && signedBy(user, deviceKeys, publicKey(selfSigning));
	}

	public static JsonObject deviceSignature(String user, String device, JsonObject publishedKeys, byte[] selfSigningSeed) {
		JsonObject signed = Json.object();
		for (String key : new String[] {"user_id", "device_id", "algorithms", "keys"}) {
			if (publishedKeys.has(key)) {
				signed.put(key, publishedKeys.get(key));
			}
		}
		String signature = unpadded(Ed25519.sign(selfSigningSeed, CanonicalJson.forSignature(signed).getBytes(StandardCharsets.UTF_8)));
		JsonObject ofUser = Json.object();
		ofUser.put("ed25519:" + unpadded(Ed25519.publicKey(selfSigningSeed)), signature);
		JsonObject signatures = Json.object();
		signatures.put(user, ofUser);

		return signed.put("signatures", signatures);
	}

	private static String unpadded(byte[] bytes) {
		return Base64.getEncoder().withoutPadding().encodeToString(bytes);
	}

	private static byte[] decode(String text) {
		return Base64.getDecoder().decode(text.replace('-', '+').replace('_', '/'));
	}
}
