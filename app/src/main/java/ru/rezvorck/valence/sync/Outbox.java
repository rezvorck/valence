package ru.rezvorck.valence.sync;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.Db;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.OutboxEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.util.Logger;

public final class Outbox {
	private static final String TAG = "Outbox";

	private final AppDatabase database;
	private final Db changes;
	private final AppExecutors executors;

	private volatile Encryptor encryptor;
	private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
	private volatile RoomApi api;

	private volatile Runnable decrypter;

	public Outbox(AppDatabase database, Db changes, AppExecutors executors) {
		this.database = database;
		this.changes = changes;
		this.executors = executors;
	}

	public void api(RoomApi roomApi) {
		api = roomApi;
	}

	public String enqueue(String roomId, String type, JsonObject content, String selfUserId) {
		String transactionId = UUID.randomUUID().toString();
		String json = content.write();
		executors.db.execute(() -> {
			EventEntity echo = new EventEntity();
			echo.roomId = roomId;
			echo.eventId = "~" + transactionId;
			echo.serverOrder = database.events().maxServerOrder(roomId) + 1;
			echo.sender = selfUserId == null ? "" : selfUserId;
			echo.type = type;
			echo.originServerTs = System.currentTimeMillis();
			echo.content = json;
			echo.transactionId = transactionId;
			echo.sendState = OutboxEntity.STATE_SENDING;
			database.events().upsert(echo);
			OutboxEntity item = new OutboxEntity();
			item.transactionId = transactionId;
			item.roomId = roomId;
			item.type = type;
			item.content = json;
			item.state = OutboxEntity.STATE_SENDING;
			item.createdTs = echo.originServerTs;
			database.outbox().upsert(item);
			changes.touch("events", "outbox");
		});
		deliver(transactionId);
		return transactionId;
	}

	public void retry(String transactionId) {
		deliver(transactionId);
	}

	public void decrypter(Runnable decrypter) {
		this.decrypter = decrypter;
	}

	public interface Encryptor {
		JsonObject encrypt(String roomId, String type, JsonObject content) throws Exception;
	}

	public void encryptor(Encryptor encryptor) {
		this.encryptor = encryptor;
	}

	public void flush() {
		executors.db.execute(() -> {
			for (OutboxEntity item : database.outbox().all()) {
				if (!OutboxEntity.STATE_REFUSED.equals(item.state)) {
					deliver(item.transactionId);
				}
			}
		});
	}

	private void refreshReactions(RoomApi current, OutboxEntity item) {
		String target;
		try {
			target = Json.parse(item.content).asObject().objectOr("m.relates_to", Json.object()).stringOr("event_id", null);
		} catch (RuntimeException e) {
			return;
		}
		if (target == null) {
			return;
		}
		try {
			JsonArray chunk = current.relations(item.roomId, target, "m.annotation");
			int stored = executors.db.submit(() -> {
				long order = database.events().maxServerOrder(item.roomId);
				List<EventEntity> batch = new ArrayList<>();
				for (ru.rezvorck.valence.json.Json entry : chunk.values()) {
					JsonObject json = entry.asObject();
					String id = json.stringOr("event_id", null);
					if (id == null || database.events().get(item.roomId, id) != null) {
						continue;
					}

					EventEntity event = EventEntity.stored(item.roomId, json, ++order);
					event.waitForDecryption();
					batch.add(event);
				}
				if (!batch.isEmpty()) {
					database.events().insertAll(batch);
					changes.touch("events");
				}
				return batch.size();
			}).get();
			Logger.i(TAG, "a reaction on " + target + " was refused as a duplicate; the server's reactions of it: " + chunk.size() + " event(s), " + stored + " stored");
			Runnable pass = decrypter;
			if (stored > 0 && pass != null) {
				pass.run();
			}
		} catch (IOException | RuntimeException | InterruptedException | java.util.concurrent.ExecutionException e) {
			Logger.w(TAG, "the reactions of " + target + " could not be read", e);
		}
	}

	private static boolean keepsEcho(String type) {
		return RoomApi.TYPE_MESSAGE.equals(type) || type.endsWith("poll.start");
	}

	public static final String LOCAL = "ru.rezvorck.valence.local";

	public interface Uploader {
		JsonObject upload(String roomId, JsonObject content) throws IOException;
	}

	private volatile Uploader uploader;
	public void uploader(Uploader uploader) {
		this.uploader = uploader;
	}

	public void cancel(String transactionId) {
		ru.rezvorck.valence.notification.SendNotifications.done(transactionId);
		executors.db.execute(() -> {
			OutboxEntity item = database.outbox().get(transactionId);
			if (item != null) {
				discardLocal(transactionId, item.content);
				database.events().deleteByTransaction(item.roomId, transactionId);
			}
			database.outbox().delete(transactionId);
			changes.touch("events", "outbox");
		});
	}

	private static JsonObject localOf(String content) {
		try {
			JsonObject object = Json.parse(content).asObject();
			return object.has(LOCAL) ? object.objectOr(LOCAL, Json.object()) : null;
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static String localPath(JsonObject local) {
		return local == null ? null : local.stringOr("path", null);
	}

	private void discardLocal(String transactionId, String content) {
		String path = localPath(localOf(content));
		if (path != null && !(new java.io.File(path).delete())) {
			Logger.w(TAG, "a sent copy could not be deleted: " + transactionId);
		}
	}

	private void deliver(String transactionId) {
		RoomApi current = api;
		if (current == null || !inFlight.add(transactionId)) {
			return;
		}
		executors.network.execute(() -> {
			Runnable late = null;
			String label = null;
			try {
				OutboxEntity item = executors.db.submit(() -> database.outbox().get(transactionId)).get();
				if (item == null || OutboxEntity.STATE_SENT.equals(item.state)) {
					ru.rezvorck.valence.notification.SendNotifications.done(transactionId);
					return;
				}
				try {
					String type = item.type;
					JsonObject content = Json.parse(item.content).asObject();
					JsonObject local = content.has(LOCAL) ? content.objectOr(LOCAL, Json.object()) : null;
					if (local != null) {
						label = local.stringOr("name", null);
						ru.rezvorck.valence.notification.SendNotifications.sending(transactionId, label);
						if (uploader == null) {
							throw new IOException("no uploader");
						}
						content = uploader.upload(item.roomId, content);
						final String json = content.write();
						item.content = json;
						boolean alive = executors.db.submit(() -> {
							if (database.outbox().get(transactionId) == null) {
								return false;
							}
							database.outbox().upsert(item);
							database.events().setContent(item.roomId, "~" + item.transactionId, json);
							changes.touch("events", "outbox");
							return true;
						}).get();
						if (!alive) {
							Logger.i(TAG, "the send of " + transactionId + " is cancelled during the upload");
							ru.rezvorck.valence.notification.SendNotifications.done(transactionId);
							return;
						}
					} else {
						Runnable watchdog = () -> {
							if (inFlight.contains(transactionId)) {
								ru.rezvorck.valence.notification.SendNotifications.sending(transactionId, null);
							}
						};
						late = watchdog;
						executors.main.postDelayed(watchdog, SLOW_SEND_MS);
					}
					Encryptor enc = encryptor;
					if (enc != null) {
						JsonObject encrypted = enc.encrypt(item.roomId, type, content);
						if (encrypted != null) {
							type = "m.room.encrypted";
							content = encrypted;
						}
					}
					String accepted = current.send(item.roomId, type, item.transactionId, content);
					final String sentContent = item.content;
					executors.db.submit(() -> {
						if (accepted != null && accepted.startsWith("$")) {
							database.events().adoptServerId(item.roomId, item.transactionId, accepted);
						} else {
							database.events().setSendState(item.roomId, item.transactionId, OutboxEntity.STATE_SENT);
						}
						discardLocal(transactionId, sentContent);
						database.outbox().delete(item.transactionId);
						changes.touch("events", "outbox");
					}).get();
					ru.rezvorck.valence.notification.SendNotifications.done(transactionId);
					Logger.i(TAG, "delivered " + transactionId);
				} catch (IOException | RuntimeException e) {
					boolean refused = e instanceof ApiException api && api.isRefused();
					boolean echoStays = !refused || keepsEcho(item.type);
					Logger.w(TAG, (refused ? "delivery refused for " : "delivery failed for ") + transactionId, e);
					executors.db.submit(() -> {
						if (echoStays) {
							database.events().setSendState(item.roomId, item.transactionId, OutboxEntity.STATE_FAILED);
						} else {
							database.events().deleteByTransaction(item.roomId, item.transactionId);
						}
						if (refused && !echoStays) {
							database.outbox().delete(item.transactionId);
						} else {
							item.state = refused ? OutboxEntity.STATE_REFUSED : OutboxEntity.STATE_FAILED;
							item.attempts++;
							item.error = e.getMessage();
							database.outbox().upsert(item);
						}
						changes.touch("events", "outbox");
					}).get();
					if (echoStays) {
						ru.rezvorck.valence.notification.SendNotifications.failed(transactionId, label);
					} else {
						ru.rezvorck.valence.notification.SendNotifications.done(transactionId);
					}
					if (refused && "m.reaction".equals(item.type) && ((ApiException) e).is(ApiException.M_DUPLICATE_ANNOTATION)) {
						refreshReactions(current, item);
					}
				}
			} catch (Exception e) {
				Logger.w(TAG, "outbox task failed", e);
			} finally {
				if (late != null) {
					executors.main.removeCallbacks(late);
				}
				inFlight.remove(transactionId);
			}
		});
	}

	private static final long SLOW_SEND_MS = 8000;
}
