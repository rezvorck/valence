package ru.rezvorck.valence.crypto;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.crypto.primitives.Hkdf;
import ru.rezvorck.valence.crypto.primitives.Sha256;
import ru.rezvorck.valence.crypto.primitives.X25519;
import ru.rezvorck.valence.json.CanonicalJson;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;

public final class SasVerification {
	public static final String METHOD = "m.sas.v1";

	public static final String[] ADVERTISED_METHODS = {"m.sas.v1", "m.qr_code.show.v1", "m.qr_code.scan.v1", "m.reciprocate.v1"};
	public static final String KEY_AGREEMENT = "curve25519-hkdf-sha256";
	public static final String HASH = "sha256";
	public static final String MAC_METHOD = "hkdf-hmac-sha256.v2";

	public static final class VerificationException extends Exception {
		private static final long serialVersionUID = 1L;

		public VerificationException(String message) {
			super(message);
		}
	}

	public record Display(int[] emoji, int[] decimal) {}

	static final String[] EMOJI = {
		"🐶",
		"🐱",
		"🦁",
		"🐎",
		"🦄",
		"🐷",
		"🐘",
		"🐰",
		"🐼",
		"🐓",
		"🐧",
		"🐢",
		"🐟",
		"🐙",
		"🦋",
		"🌷",
		"🌳",
		"🌵",
		"🍄",
		"🌏",
		"🌙",
		"☁️",
		"🔥",
		"🍌",
		"🍎",
		"🍓",
		"🌽",
		"🍕",
		"🎂",
		"❤️",
		"😀",
		"🤖",
		"🎩",
		"👓",
		"🔧",
		"🎅",
		"👍",
		"☂️",
		"⌛",
		"⏰",
		"🎁",
		"💡",
		"📕",
		"✏️",
		"📎",
		"✂️",
		"🔒",
		"🔑",
		"🔨",
		"☎️",
		"🏁",
		"🚂",
		"🚲",
		"✈️",
		"🚀",
		"🏆",
		"⚽",
		"🎸",
		"🎺",
		"🔔",
		"⚓",
		"🎧",
		"📁",
		"📌",
	};
	static final String[] EMOJI_EN = {
		"Dog",
		"Cat",
		"Lion",
		"Horse",
		"Unicorn",
		"Pig",
		"Elephant",
		"Rabbit",
		"Panda",
		"Rooster",
		"Penguin",
		"Turtle",
		"Fish",
		"Octopus",
		"Butterfly",
		"Flower",
		"Tree",
		"Cactus",
		"Mushroom",
		"Globe",
		"Moon",
		"Cloud",
		"Fire",
		"Banana",
		"Apple",
		"Strawberry",
		"Corn",
		"Pizza",
		"Cake",
		"Heart",
		"Smiley",
		"Robot",
		"Hat",
		"Glasses",
		"Spanner",
		"Santa",
		"Thumbs Up",
		"Umbrella",
		"Hourglass",
		"Clock",
		"Gift",
		"Light Bulb",
		"Book",
		"Pencil",
		"Paperclip",
		"Scissors",
		"Lock",
		"Key",
		"Hammer",
		"Telephone",
		"Flag",
		"Train",
		"Bicycle",
		"Aeroplane",
		"Rocket",
		"Trophy",
		"Ball",
		"Guitar",
		"Trumpet",
		"Bell",
		"Anchor",
		"Headphones",
		"Folder",
		"Pin",
	};
	static final String[] EMOJI_RU = {
		"Собака",
		"Кошка",
		"Лев",
		"Лошадь",
		"Единорог",
		"Свинья",
		"Слон",
		"Кролик",
		"Панда",
		"Петух",
		"Пингвин",
		"Черепаха",
		"Рыба",
		"Осьминог",
		"Бабочка",
		"Цветок",
		"Дерево",
		"Кактус",
		"Гриб",
		"Глобус",
		"Луна",
		"Облако",
		"Огонь",
		"Банан",
		"Яблоко",
		"Клубника",
		"Кукуруза",
		"Пицца",
		"Торт",
		"Сердце",
		"Улыбка",
		"Робот",
		"Шляпа",
		"Очки",
		"Ключ",
		"Санта",
		"Большой палец вверх",
		"Зонт",
		"Песочные часы",
		"Часы",
		"Подарок",
		"Лампочка",
		"Книга",
		"Карандаш",
		"Скрепка",
		"Ножницы",
		"Замок",
		"Ключ",
		"Молоток",
		"Телефон",
		"Флаг",
		"Поезд",
		"Велосипед",
		"Самолет",
		"Ракета",
		"Кубок",
		"Мяч",
		"Гитара",
		"Труба",
		"Колокол",
		"Якорь",
		"Наушники",
		"Папка",
		"Булавка",
	};

	private static final SecureRandom RANDOM = new SecureRandom();

	private SasVerification() {}

	public static String emoji(int index) {
		return EMOJI[index];
	}

	public static String emojiName(int index, boolean russian) {
		return (russian ? EMOJI_RU : EMOJI_EN)[index];
	}

	public static final class Session {
		public enum Stage { REQUESTED, READY, WAITING_FOR_ACCEPT, WAITING_FOR_KEY, SHOWING_SAS, MAC_SENT, DONE, CANCELLED }

		public final String transactionId;
		public final String selfUser;
		public final String selfDevice;
		public final String otherUser;
		public final String otherDevice;

		public boolean weStarted;
		public Stage stage;
		private byte[] ourPrivate;
		private String ourKey;
		private String theirKey;
		private JsonObject startContent;
		private String commitment;
		private byte[] shared;

		public Session(String transactionId, String selfUser, String selfDevice, String otherUser, String otherDevice, boolean weStarted) {
			this.transactionId = transactionId;
			this.selfUser = selfUser;
			this.selfDevice = selfDevice;
			this.otherUser = otherUser;
			this.otherDevice = otherDevice;
			this.weStarted = weStarted;
			this.stage = Stage.REQUESTED;
		}

		public JsonObject requestContent(long now) {
			JsonArray methods = methods();
			return Json.object().put("from_device", selfDevice).put("methods", methods).put("transaction_id", transactionId).put("timestamp", now);
		}

		public JsonObject readyContent() {
			JsonArray methods = methods();
			stage = Stage.READY;
			return Json.object().put("from_device", selfDevice).put("methods", methods).put("transaction_id", transactionId);
		}

		public JsonObject startContent() {
			JsonArray one = Json.array();
			one.add(KEY_AGREEMENT);
			JsonArray hashes = Json.array();
			hashes.add(HASH);
			JsonArray macs = Json.array();
			macs.add(MAC_METHOD);
			JsonArray sas = Json.array();
			sas.add("decimal");
			sas.add("emoji");
			startContent = Json.object().put("from_device", selfDevice).put("method", METHOD).put("key_agreement_protocols", one)
					.put("hashes", hashes).put("message_authentication_codes", macs).put("short_authentication_string", sas).put("transaction_id", transactionId);
			stage = Stage.WAITING_FOR_ACCEPT;
			return startContent;
		}

		public JsonObject acceptContent(JsonObject theirStart) throws VerificationException {
			if (!METHOD.equals(theirStart.stringOr("method", ""))) {
				throw new VerificationException("m.unknown_method");
			}
			if (!supports(theirStart, "key_agreement_protocols", KEY_AGREEMENT) || !supports(theirStart, "hashes", HASH)
					|| !supports(theirStart, "message_authentication_codes", MAC_METHOD) || !supports(theirStart, "short_authentication_string", "emoji")) {
				throw new VerificationException("m.unknown_method");
			}
			startContent = theirStart;
			ensureKeys();
			JsonArray sas = Json.array();
			sas.add("decimal");
			sas.add("emoji");
			stage = Stage.WAITING_FOR_KEY;
			return Json.object().put("key_agreement_protocol", KEY_AGREEMENT).put("hash", HASH).put("message_authentication_code", MAC_METHOD)
					.put("short_authentication_string", sas).put("commitment", commitment(ourKey, startContent)).put("transaction_id", transactionId);
		}

		public JsonObject loseGlare(JsonObject theirStart) throws VerificationException {
			weStarted = false;
			return acceptContent(theirStart);
		}

		public boolean losesGlare(String theirUser, String theirDevice) {
			int byUser = selfUser.compareTo(theirUser);
			return byUser != 0 ? byUser > 0 : selfDevice.compareTo(theirDevice) > 0;
		}

		public void accepted(JsonObject accept) throws VerificationException {
			if (stage != Stage.WAITING_FOR_ACCEPT) {
				throw new VerificationException("an accept arrived out of sequence");
			}
			if (!KEY_AGREEMENT.equals(accept.stringOr("key_agreement_protocol", "")) || !HASH.equals(accept.stringOr("hash", ""))
					|| !MAC_METHOD.equals(accept.stringOr("message_authentication_code", ""))) {
				throw new VerificationException("m.unknown_method");
			}
			commitment = accept.stringOr("commitment", "");
			ensureKeys();
			stage = Stage.WAITING_FOR_KEY;
		}

		public String ourKey() {
			ensureKeys();
			return ourKey;
		}

		public void theirKey(String key) throws VerificationException {
			if (stage != Stage.WAITING_FOR_KEY || theirKey != null || key == null || key.isEmpty()) {
				throw new VerificationException("a key arrived out of sequence");
			}
			theirKey = key;
			if (weStarted && !commitment(theirKey, startContent).equals(commitment)) {
				throw new VerificationException("m.mismatched_commitment");
			}
			byte[] theirPublic = decode(theirKey);
			if (theirPublic.length != 32) {
				throw new VerificationException("the other key is not a Curve25519 key");
			}
			shared = X25519.sharedSecret(ourPrivate, theirPublic);
			stage = Stage.SHOWING_SAS;
		}

		public boolean showing() {
			return stage == Stage.SHOWING_SAS || stage == Stage.MAC_SENT;
		}

		public Display display() {
			if (shared == null) {
				return null;
			}
			String starterKey = weStarted ? ourKey : theirKey;
			String accepterKey = weStarted ? theirKey : ourKey;
			String starterUser = weStarted ? selfUser : otherUser;
			String starterDevice = weStarted ? selfDevice : otherDevice;
			String accepterUser = weStarted ? otherUser : selfUser;
			String accepterDevice = weStarted ? otherDevice : selfDevice;
			String info = "MATRIX_KEY_VERIFICATION_SAS|" + starterUser + "|" + starterDevice + "|" + starterKey + "|" + accepterUser + "|" + accepterDevice + "|" + accepterKey + "|" + transactionId;
			byte[] sas = Hkdf.derive(new byte[32], shared, info.getBytes(StandardCharsets.UTF_8), 6);
			int[] emoji = new int[7];
			for (int i = 0; i < 7; i++) {
				int startBit = 6 * i;
				int window = ((sas[startBit / 8] & 0xFF) << 8) | (sas[startBit / 8 + 1] & 0xFF);
				emoji[i] = (window >> (10 - (startBit % 8))) & 0x3F;
			}
			int b0 = sas[0] & 0xFF, b1 = sas[1] & 0xFF, b2 = sas[2] & 0xFF, b3 = sas[3] & 0xFF, b4 = sas[4] & 0xFF;
			int[] decimal = {(b0 << 5 | b1 >> 3) + 1000, (((b1 & 0x7) << 10) | (b2 << 2) | (b3 >> 6)) + 1000, (((b3 & 0x3F) << 7) | (b4 >> 1)) + 1000};
			return new Display(emoji, decimal);
		}

		public JsonObject macContent(String ourEd25519PublicBase64) throws VerificationException {
			return macContent(ourEd25519PublicBase64, null);
		}

		public JsonObject macContent(String ourEd25519PublicBase64, String ourMasterPublicBase64) throws VerificationException {
			if (shared == null) {
				throw new VerificationException("the SAS is not known yet");
			}
			JsonObject mac = Json.object();
			String keyId = "ed25519:" + selfDevice;
			mac.put(keyId, mac(shared, selfUser, selfDevice, otherUser, otherDevice, transactionId, keyId, unpadded(ourEd25519PublicBase64).getBytes(StandardCharsets.UTF_8)));
			if (ourMasterPublicBase64 != null) {
				String masterId = "ed25519:" + unpadded(ourMasterPublicBase64);
				mac.put(masterId, mac(shared, selfUser, selfDevice, otherUser, otherDevice, transactionId, masterId, unpadded(ourMasterPublicBase64).getBytes(StandardCharsets.UTF_8)));
			}
			List<String> ids = new ArrayList<>(mac.keys());
			ids.sort(null);
			JsonObject out = Json.object();
			out.put("mac", mac);
			out.put("keys", mac(shared, selfUser, selfDevice, otherUser, otherDevice, transactionId, "KEY_IDS", String.join(",", ids).getBytes(StandardCharsets.UTF_8)));
			out.put("transaction_id", transactionId);
			stage = Stage.MAC_SENT;
			return out;
		}

		public boolean verifyMac(JsonObject content, java.util.Map<String, String> theirKeys) {
			JsonObject mac = content.objectOr("mac", null);
			String keys = content.stringOr("keys", null);
			if (shared == null || mac == null || keys == null || mac.size() == 0 || !mac.has("ed25519:" + otherDevice)) {
				return false;
			}
			for (String keyId : mac.keys()) {
				String key = theirKeys.get(keyId);
				if (key == null || !ConstantTime.equal(decode(mac.stringOr(keyId, "")), decode(mac(shared, otherUser, otherDevice, selfUser, selfDevice, transactionId, keyId, unpadded(key).getBytes(StandardCharsets.UTF_8))))) {
					return false;
				}
			}
			List<String> ids = new ArrayList<>(mac.keys());
			ids.sort(null);
			String expectedKeys = mac(shared, otherUser, otherDevice, selfUser, selfDevice, transactionId, "KEY_IDS", String.join(",", ids).getBytes(StandardCharsets.UTF_8));
			return ConstantTime.equal(decode(keys), decode(expectedKeys));
		}

		public String macForTest(String keyId, String keyBase64) {
			return mac(shared, selfUser, selfDevice, otherUser, otherDevice, transactionId, keyId, unpadded(keyBase64).getBytes(StandardCharsets.UTF_8));
		}

		public String keysMacForTest(String commaSeparatedIds) {
			return mac(shared, selfUser, selfDevice, otherUser, otherDevice, transactionId, "KEY_IDS", commaSeparatedIds.getBytes(StandardCharsets.UTF_8));
		}

		public JsonObject cancelContent(String code, String reason) {
			stage = Stage.CANCELLED;
			return Json.object().put("code", code).put("reason", reason).put("transaction_id", transactionId);
		}

		public JsonObject doneContent() {
			stage = Stage.DONE;
			return Json.object().put("transaction_id", transactionId);
		}

		private void ensureKeys() {
			if (ourPrivate == null) {
				ourPrivate = new byte[32];
				RANDOM.nextBytes(ourPrivate);
				ourKey = Base64.getEncoder().withoutPadding().encodeToString(X25519.publicKey(ourPrivate));
			}
		}

		private static JsonArray methods() {
		JsonArray methods = Json.array();
		for (String method : ADVERTISED_METHODS) {
			methods.add(method);
		}
		return methods;
	}

	private static boolean supports(JsonObject start, String field, String value) {
			JsonArray values = start.arrayOr(field, Json.array());
			for (ru.rezvorck.valence.json.Json item : values.values()) {
				if (value.equals(item.asString())) {
					return true;
				}
			}
			return false;
		}

		private static String unpadded(String key) {
			return key == null ? "" : key.replace("=", "");
		}

		static String commitment(String publicKeyUnpadded, JsonObject startContent) {
			byte[] key = publicKeyUnpadded.getBytes(StandardCharsets.UTF_8);
			byte[] content = CanonicalJson.write(startContent).getBytes(StandardCharsets.UTF_8);
			return Base64.getEncoder().withoutPadding().encodeToString(Sha256.hash(key, content));
		}

		static String mac(byte[] shared, String macerUser, String macerDevice, String otherUser, String otherDevice, String transactionId, String keyId, byte[] data) {
			String info = "MATRIX_KEY_VERIFICATION_MAC" + macerUser + macerDevice + otherUser + otherDevice + transactionId + keyId;
			byte[] key = Hkdf.derive(new byte[32], shared, info.getBytes(StandardCharsets.UTF_8), 32);
			return Base64.getEncoder().withoutPadding().encodeToString(Hkdf.hmacSha256(key, data));
		}

		private static byte[] decode(String base64) {
			try {
				return Base64.getDecoder().decode(base64 == null ? "" : base64);
			} catch (IllegalArgumentException e) {
				return new byte[0];
			}
		}

		@Override
		public String toString() {
			return "verification " + transactionId + " with " + otherUser + "/" + otherDevice + " (" + stage + ")";
		}
	}
}
