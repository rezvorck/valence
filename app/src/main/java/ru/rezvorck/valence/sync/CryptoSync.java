package ru.rezvorck.valence.sync;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

import android.content.Context;
import android.widget.Toast;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.crypto.CryptoStore;
import ru.rezvorck.valence.crypto.KeyExport;
import ru.rezvorck.valence.crypto.SecretStorage;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.Db;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.EventText;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.ToDeviceEntity;
import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.util.Logger;

import java.io.IOException;

public final class CryptoSync {
	private static final String TAG = "Crypto";

	private final AppDatabase database;
	private final Db changes;
	private final AppExecutors executors;
	private final Supplier<CryptoEngine> engine;

	private Context notices;

	public CryptoSync(AppDatabase database, Db changes, AppExecutors executors, Supplier<CryptoEngine> engine) {
		this.database = database;
		this.changes = changes;
		this.executors = executors;
		this.engine = engine;
	}

	public void notices(Context context) {
		notices = context;
	}

	private void toast(int message) {
		Context context = notices;
		if (context != null) {
			executors.postToMain(() -> Toast.makeText(context, message, Toast.LENGTH_LONG).show());
		}
	}

	public void afterBatch(SyncBatch batch) {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return;
		}
		try {
			processToDevice(crypto);
			boolean newKeys = crypto.takeImportedSessions() > 0;
			int shared = crypto.takeNewSecrets();
			if (shared > 0) {
				backupImportedFor = null;
				Logger.i(TAG, "received " + shared + " secret(s) from another device");
			}
			int askedSecrets = crypto.takeSecretRequests();
			if (askedSecrets > 0) {
				Logger.i(TAG, "asked our verified device(s) for " + askedSecrets + " secret(s) this device lacks");
			}
			if (newKeys || !failedRetried) {
				failedRetried = true;
				executors.db.submit(() -> database.events().retryFailed()).get();
			}

			crypto.onDeviceLists(batch.deviceListsChanged, batch.deviceListsLeft);
			crypto.refreshOutdatedDeviceLists();
			List<String[]> waiting = decryptPending(crypto, newKeys);
			importBackupIfNeeded(crypto, waiting.size(), shared > 0);
			requestKeysIfNeeded(crypto, waiting);
			Long count = batch.oneTimeKeyCounts.get("signed_curve25519");
			if (count != null) {
				crypto.onOneTimeKeyCount(count.intValue());
			}
			crypto.refreshOutdatedDeviceLists();
			requestSecretsIfNeeded(crypto);
			if (shared > 0 && !crossSigned) {
				crossSigned = crypto.crossSignOwnDevice();
			}
			rotateOnMembershipChange(batch, crypto);
		} catch (Exception e) {
			Logger.w(TAG, "crypto after sync failed", e);
		}
	}

	private void processToDevice(CryptoEngine crypto) throws ExecutionException, InterruptedException {
		List<ToDeviceEntity> rows = executors.db.submit(() -> database.toDevice().all()).get();
		for (ToDeviceEntity row : rows) {
			boolean consumed;
			try {
				consumed = crypto.onToDevice(row.sender, row.type, Json.parse(row.content).asObject());
			} catch (JsonParseException | IllegalStateException e) {
				consumed = true;
			}
			if (consumed) {
				long id = row.id;
				executors.db.submit(() -> database.toDevice().delete(id)).get();
			}
		}
	}

	private String backupImportedFor;

	private boolean secretsRequested;

	public record BackupOutcome(CryptoEngine.BackupImport result, String error) {
		public String describe() {
			return result == null ? String.valueOf(error) : result.describe();
		}
	}

	public BackupOutcome importBackup() {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return null;
		}
		backupImportedFor = crypto.userId() + "/" + crypto.deviceId();
		return importBackup(crypto);
	}

	private boolean keysRequested;

	private boolean failedRetried;

	private final Set<String> keysRequestedFor = new HashSet<>();

	private void requestKeysIfNeeded(CryptoEngine crypto, List<String[]> waiting) {
		if (waiting.isEmpty()) {
			return;
		}

		try {
			for (EventText failed : executors.db.submit(() -> database.events().failedEncrypted()).get()) {
				JsonObject encrypted = Json.parse(failed.content).asObject();
				String sessionId = encrypted.stringOr("session_id", "").replace("=", "");
				boolean known = sessionId.isEmpty();
				for (String[] w : waiting) {
					known |= w[1].equals(sessionId);
				}
				if (!known) {
					waiting.add(new String[] {failed.roomId, sessionId, encrypted.stringOr("sender_key", null)});
				}
			}
		} catch (Exception e) {
			Logger.w(TAG, "a failed event is not readable", e);
		}
		List<String[]> fresh = new ArrayList<>();
		for (String[] session : waiting) {
			if (!session[1].isEmpty() && !keysRequestedFor.contains(session[0] + "/" + session[1])) {
				fresh.add(session);
			}
		}
		if (fresh.isEmpty()) {
			return;
		}
		try {
			int asked = crypto.requestRoomKeys(fresh);
			if (asked > 0) {
				for (String[] session : fresh) {
					keysRequestedFor.add(session[0] + "/" + session[1]);
				}
				Logger.i(TAG, "room keys asked of " + asked + " device(s) of ours for " + fresh.size() + " session(s): " + sessionIds(fresh));
			} else if (!keysRequested) {
				keysRequested = true;
				Logger.i(TAG, waiting.size() + " session(s) still wait, but there is no other device of ours to ask");
			}
		} catch (IOException e) {
			Logger.w(TAG, "key request failed", e);
		}
	}

	private static List<String> sessionIds(List<String[]> sessions) {
		List<String> ids = new ArrayList<>();
		for (String[] session : sessions) {
			if (!ids.contains(session[1])) {
				ids.add(session[1]);
			}
		}
		return ids;
	}

	private void importBackupIfNeeded(CryptoEngine crypto, int waiting, boolean shared) {
		String owner = crypto.userId() + "/" + crypto.deviceId();
		if (owner.equals(backupImportedFor) || waiting == 0 || crypto.secret(SecretStorage.SECRET_MEGOLM_BACKUP) == null) {
			return;
		}
		backupImportedFor = owner;
		BackupOutcome outcome = importBackup(crypto);
		Logger.i(TAG, "key backup: " + outcome.describe());
		if (shared && outcome.result() != null && outcome.result().imported() > 0) {
			toast(R.string.keys_received_toast);
		}
	}

	private boolean crossSigned;

	private void shareHistoryOnce(CryptoEngine crypto, Settings settings) {
		if (settings.historyShared()) {
			return;
		}
		try {
			int rooms = 0;
			int devices = 0;
			for (String roomId : executors.db.submit(() -> {
				List<String> out = new ArrayList<>();
				for (RoomEntity room : database.rooms().all()) {
					if (room.isEncrypted && Membership.JOIN.equals(room.membership)) {
						out.add(room.roomId);
					}
				}
				return out;
			}).get()) {
				int sent = crypto.shareRoomHistory(roomId, devicesOfRoom(roomId, crypto));
				if (sent > 0) {
					rooms++;
					devices += sent;
				}
			}
			Logger.i(TAG, "the history this device sent was shared with " + devices + " device(s) in " + rooms + " room(s)");
			settings.setHistoryShared(true);
		} catch (ExecutionException | InterruptedException | IOException | RuntimeException e) {
			Logger.w(TAG, "the history could not be shared; tried again at the next start", e);
		}
	}

	private List<CryptoStore.Device> devicesOfRoom(String roomId, CryptoEngine crypto) throws ExecutionException, InterruptedException {
		List<CryptoStore.Device> devices = new ArrayList<>();
		for (String user : joinedUsers(roomId)) {
			devices.addAll(crypto.devicesOf(user));
		}
		return devices;
	}

	private List<String> joinedUsers(String roomId) throws ExecutionException, InterruptedException {
		return executors.db.submit(() -> {
			List<String> out = new ArrayList<>();
			for (RoomMemberEntity member : database.roomMembers().ofRoom(roomId)) {
				if (Membership.JOIN.equals(member.membership) && !out.contains(member.userId)) {
					out.add(member.userId);
				}
			}
			return out;
		}).get();
	}

	private void rotateOnMembershipChange(SyncBatch batch, CryptoEngine crypto) {
		if (batch.membershipChanges.isEmpty()) {
			return;
		}
		try {
			List<String> encrypted = executors.db.submit(() -> {
				List<String> out = new ArrayList<>();
				for (String roomId : batch.membershipChanges.keySet()) {
					RoomEntity room = database.rooms().get(roomId);
					if (room != null && room.isEncrypted) {
						out.add(roomId);
					}
				}
				return out;
			}).get();
			for (String roomId : encrypted) {
				crypto.rotateOutbound(roomId);
			}
			if (!encrypted.isEmpty()) {
				StringBuilder why = new StringBuilder();
				for (String roomId : encrypted) {
					if (why.length() > 0) {
						why.append("; ");
					}
					why.append(roomId, 0, Math.min(6, roomId.length())).append("…: ").append(batch.membershipChanges.get(roomId));
				}
				Logger.i(TAG, "a new Megolm session for " + encrypted.size() + " room(s) whose membership changed: " + why);
			}
		} catch (ExecutionException | InterruptedException | RuntimeException e) {
			Logger.w(TAG, "the outbound sessions could not be rotated", e);
		}
	}

	private void requestSecretsIfNeeded(CryptoEngine crypto) {
		if (secretsRequested) {
			return;
		}
		secretsRequested = true;
		try {
			crypto.requestMissingSecrets();
		} catch (IOException | RuntimeException e) {
			Logger.w(TAG, "secret request failed", e);
		}
	}

	private BackupOutcome importBackup(CryptoEngine crypto) {
		try {
			CryptoEngine.BackupImport result = crypto.importBackup();
			if (result.imported() > 0) {
				decryptPending(crypto, true);
			}
			return new BackupOutcome(result, null);
		} catch (Exception e) {
			Logger.w(TAG, "key backup import failed: " + e.getMessage(), e);
			return new BackupOutcome(null, e.getMessage());
		}
	}

	public void decryptPending() {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return;
		}
		try {
			requestKeysIfNeeded(crypto, decryptPending(crypto, crypto.takeImportedSessions() > 0));
		} catch (Exception e) {
			Logger.w(TAG, "decryption of pending events failed", e);
		}
	}

	public CryptoEngine.Decrypted decrypt(String roomId, String eventType, JsonObject content) {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return new CryptoEngine.Decrypted(CryptoEngine.Status.ERROR, null, null, "no crypto");
		}
		return crypto.decryptRoomEvent(roomId, eventType, content);
	}

	private final Set<String> missingSessions = new HashSet<>();

	private final Set<String> reportedMissing = new HashSet<>();

	private List<String[]> decryptPending(CryptoEngine crypto, boolean newKeys) throws ExecutionException, InterruptedException {
		if (newKeys) {
			missingSessions.clear();
			reportedMissing.clear();
		}
		List<EventEntity> pending = executors.db.submit(() -> database.events().pendingEncrypted()).get();
		int changed = 0;
		List<String[]> waiting = new ArrayList<>();
		boolean roomsChanged = false;
		for (EventEntity event : pending) {
			JsonObject encrypted = null;
			String failure = null;
			try {
				encrypted = Json.parse(event.content).asObject();
			} catch (JsonParseException | IllegalStateException e) {
				failure = e.getMessage();
			}
			String sessionId = encrypted == null ? "" : encrypted.stringOr("session_id", "").replace("=", "");
			CryptoEngine.Decrypted decrypted;
			if (encrypted == null) {
				decrypted = new CryptoEngine.Decrypted(CryptoEngine.Status.ERROR, null, null, failure);
			} else if (!sessionId.isEmpty() && missingSessions.contains(sessionId)) {
				decrypted = new CryptoEngine.Decrypted(CryptoEngine.Status.WAITING, null, null, null);
			} else {
				decrypted = crypto.decryptRoomEvent(event.roomId, event.type, encrypted);
			}
			if (decrypted.status() == CryptoEngine.Status.WAITING) {
				waiting.add(new String[] {event.roomId, sessionId, encrypted == null ? null : encrypted.stringOr("sender_key", null)});
				missingSessions.add(sessionId);
				continue;
			}
			if (decrypted.status() == CryptoEngine.Status.ERROR) {
				Logger.w(TAG, "cannot decrypt " + event.eventId + " in " + event.roomId + ": " + decrypted.error());
			}
			String type = decrypted.status() == CryptoEngine.Status.OK ? decrypted.type() : event.type;
			String content = decrypted.status() == CryptoEngine.Status.OK ? decrypted.content().write() : event.content;
			int status = decrypted.status() == CryptoEngine.Status.OK ? EventEntity.DECRYPTION_OK
				: decrypted.error() != null && decrypted.error().contains("before this session") ? EventEntity.DECRYPTION_TOO_LATE : EventEntity.DECRYPTION_ERROR;
			executors.db.submit(() -> {
				database.events().setDecrypted(event.roomId, event.eventId, type, content, status);
				if (event.transactionId != null) {
					database.events().deleteByTransaction(event.roomId, event.transactionId);
				}
			}).get();
			changed++;
			if (event.stateKey != null && status == EventEntity.DECRYPTION_OK) {
				String stateType = type;
				executors.db.submit(() -> SyncReducer.applyDecryptedState(database, event.roomId, stateType, Json.parse(content).asObject())).get();
				roomsChanged = true;
			}
		}
		if (changed > 0) {
			changes.touch("events");
			Logger.i(TAG, "decrypted " + changed + " event(s) that had waited for a key");
		}
		List<String[]> unreported = new ArrayList<>();
		for (String[] session : waiting) {
			if (!session[1].isEmpty() && reportedMissing.add(session[0] + "/" + session[1])) {
				unreported.add(session);
			}
		}
		if (!unreported.isEmpty()) {
			Logger.i(TAG, waiting.size() + " event(s) wait for a key; not held (newly seen): " + sessionIds(unreported));
		}
		if (roomsChanged) {
			changes.touch("rooms");
		}
		return waiting;
	}

	public JsonObject encryptForRoom(String roomId, String type, JsonObject content) throws IOException, ExecutionException, InterruptedException {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return null;
		}
		Boolean encrypted = executors.db.submit(() -> {
			RoomEntity room = database.rooms().get(roomId);
			return room != null && room.isEncrypted;
		}).get();
		if (!encrypted) {
			return null;
		}

		crypto.refreshOutdatedDeviceLists();
		List<String> unknown = new ArrayList<>();
		List<CryptoStore.Device> devices = new ArrayList<>();
		for (String user : joinedUsers(roomId)) {
			List<CryptoStore.Device> known = crypto.devicesOf(user);
			if (known.isEmpty()) {
				unknown.add(user);
			} else {
				devices.addAll(known);
			}
		}
		if (!unknown.isEmpty()) {
			crypto.onDeviceLists(unknown, List.of());
			crypto.refreshOutdatedDeviceLists();
			for (String user : unknown) {
				devices.addAll(crypto.devicesOf(user));
			}
		}
		return crypto.encryptRoomEvent(roomId, type, content, devices);
	}

	private static void fetchEncryptedState(AppContainer container, CryptoEngine crypto, CryptoSync sync) throws Exception {
		AppDatabase database = container.database();
		ApiClient api = container.api();
		List<String> unnamed = container.executors().db.submit(() -> {
			List<String> out = new ArrayList<>();
			for (RoomEntity room : database.rooms().all()) {
				if (room.isEncrypted && Membership.JOIN.equals(room.membership) && room.name == null && room.canonicalAlias == null) {
					out.add(room.roomId);
				}
			}
			return out;
		}).get();
		if (unnamed.isEmpty() || api == null) {
			return;
		}
		RoomApi rooms = new RoomApi(api);
		List<EventEntity> rows = new ArrayList<>();
		for (String roomId : unnamed) {
			for (ru.rezvorck.valence.json.Json item : rooms.state(roomId).values()) {
				JsonObject event = item.asObject();
				String type = event.stringOr("type", "");
				String stateKey = event.stringOr("state_key", null);
				if (!"m.room.encrypted".equals(type) || stateKey == null || event.stringOr("event_id", null) == null) {
					continue;
				}
				EventEntity row = EventEntity.stored(roomId, event, 0);
				row.waitForDecryption();
				rows.add(row);
			}
		}
		Logger.i(TAG, "encrypted state events: " + unnamed.size() + " room(s) without a name, " + rows.size() + " event(s) to decrypt");
		if (!rows.isEmpty()) {
			container.executors().db.submit(() -> database.events().insertAll(rows)).get();
			sync.decryptPending(crypto, false);
			List<String> states = container.executors().db.submit(() -> {
				List<String> out = new ArrayList<>();
				for (EventEntity row : database.events().pendingEncrypted()) {
					if (row.stateKey != null) {
							out.add(row.type + "/" + row.stateKey);
					}
				}
				return out;
			}).get();
			Logger.i(TAG, "encrypted state events still waiting for a session: " + states);
		}
	}

	public int importKeys(String file, String passphrase) throws KeyExport.KeyExportException {
		CryptoEngine crypto = engine.get();
		if (crypto == null) {
			return 0;
		}
		int imported = crypto.importKeys(file, passphrase);
		importedTotal = crypto.importedTotal;
		importedSecrets = crypto.importedSecrets;
		Logger.i(TAG, "key export import: " + imported + " new session(s) of " + importedTotal + " in the file"
				+ (importedSecrets > 0 ? ", " + importedSecrets + " secret(s) of the account" : ""));
		if (imported > 0) {
			try {
				decryptPending(crypto, true);
			} catch (ExecutionException | InterruptedException e) {
				Thread.currentThread().interrupt();
				Logger.w(TAG, "decryption after the import failed", e);
			}
		}
		return imported;
	}

	public volatile int importedTotal;

	public volatile int importedSecrets;

	public String exportKeys(String passphrase) {
		CryptoEngine crypto = engine.get();
		return crypto == null ? null : crypto.exportKeys(passphrase, KeyExport.ROUNDS);
	}

	public static void start(AppContainer container, CryptoEngine crypto) {
		CryptoSync sync = container.cryptoSync();
		container.executors().network.execute(() -> {
			try {
				crypto.start();
				AppDatabase database = container.database();
				List<String> users = container.executors().db.submit(() -> {
					List<String> out = new ArrayList<>();
					for (RoomEntity room : database.rooms().all()) {
						if (room.isEncrypted && Membership.JOIN.equals(room.membership)) {
							for (RoomMemberEntity member : database.roomMembers().ofRoom(room.roomId)) {
								if (Membership.JOIN.equals(member.membership) && !out.contains(member.userId)) {
									out.add(member.userId);
								}
							}
						}
					}
					return out;
				}).get();
				crypto.onDeviceLists(users, List.of());
				crypto.refreshOutdatedDeviceLists();

				sync.crossSigned = crypto.crossSignOwnDevice();
				fetchEncryptedState(container, crypto, sync);

				sync.decryptPending();
				sync.requestSecretsIfNeeded(crypto);
				sync.shareHistoryOnce(crypto, container.settings());
			} catch (Exception e) {
				Logger.w(TAG, "crypto start failed", e);
			}
		});
	}
}
