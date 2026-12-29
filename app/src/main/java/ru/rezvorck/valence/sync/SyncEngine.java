package ru.rezvorck.valence.sync;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.Db;
import ru.rezvorck.valence.data.SyncStateEntity;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.util.Backoff;
import ru.rezvorck.valence.util.Forms;
import ru.rezvorck.valence.util.Live;
import ru.rezvorck.valence.util.Logger;

public final class SyncEngine {
	public enum State { IDLE, INITIAL, LIVE, OFFLINE, ERROR }

	private static final String TAG = "Sync";
	private static final int LONG_POLL_MS = 30_000;
	private static final int LONG_POLL_READ_TIMEOUT_MS = LONG_POLL_MS + 30_000;
	private static final int INITIAL_READ_TIMEOUT_MS = 180_000;

	private static final int ONESHOT_READ_TIMEOUT_MS = 60_000;
	private static final String FILTER_PARAMETER = "filter=" + Forms.encodeComponent(SyncFilter.json());

	private final ApiClient api;
	private final AppDatabase database;
	private final Db changes;
	private final AppExecutors executors;
	private final String selfUserId;
	private final SyncParser parser = new SyncParser();
	private final SyncReducer reducer;

	private volatile java.util.function.Consumer<SyncBatch> afterBatch;
	private final Backoff backoff = new Backoff(1000, 60_000);
	private final AtomicBoolean running = new AtomicBoolean();
	private final Object wakeLock = new Object();
	private volatile boolean stopRequested;
	private volatile boolean oneshot;
	private volatile Runnable oneshotDone;

	public final Live<State> state = new Live<>();
	public final Live<String> error = new Live<>();

	public final Live<Map<String, List<String>>> typing = new Live<>();

	public SyncEngine(ApiClient api, AppDatabase database, Db changes, AppExecutors executors, String selfUserId) {
		this.api = api;
		this.database = database;
		this.changes = changes;
		this.executors = executors;
		this.selfUserId = selfUserId;
		reducer = new SyncReducer(database, changes, batch -> {
			SyncStateEntity sync = database.syncState().get();
			if (sync == null) {
				sync = SyncStateEntity.empty();
			}
			boolean first = !sync.initialSyncDone;
			sync.sinceToken = batch.nextBatch;
			sync.initialSyncDone = true;
			database.syncState().save(sync);
			return first;
		});
		state.set(State.IDLE);
		typing.set(Collections.emptyMap());
	}

	public String userId() {
		return selfUserId;
	}

	public Session session() {
		return api.session();
	}

	public boolean isRunning() {
		return running.get();
	}

	public void start() {
		if (running.compareAndSet(false, true)) {
			stopRequested = false;
			oneshot = false;
			executors.network.execute(this::loop);
		}
	}

	public void runUntilCaughtUp(Runnable onDone) {
		if (running.compareAndSet(false, true)) {
			oneshotDone = onDone;
			stopRequested = false;
			oneshot = true;
			executors.network.execute(this::loop);
		} else {
			wake();
			if (onDone != null) {
				onDone.run();
			}
		}
	}

	public void stop() {
		stopRequested = true;
		wake();
	}

	private volatile boolean refreshRequested;
	private volatile Runnable refreshDone;

	public void refresh(Runnable onDone) {
		refreshDone = onDone;
		refreshRequested = true;
		if (running.compareAndSet(false, true)) {
			stopRequested = false;
			oneshot = false;
			executors.network.execute(this::loop);
		} else {
			wake();
			api.abortSync();
		}
	}

	public void wake() {
		synchronized (wakeLock) {
			wakeLock.notifyAll();
		}
	}

	private void loop() {
		backoff.reset();
		try {
			while (!stopRequested) {
				SyncStateEntity sync = onDb(() -> database.syncState().get());
				boolean initial = sync == null || !sync.initialSyncDone;
				String since = sync == null ? null : sync.sinceToken;
				state.post(initial ? State.INITIAL : State.LIVE);

				boolean forced = refreshRequested;
				try {
					int timeout = initial || oneshot || forced ? 0 : LONG_POLL_MS;
					int readTimeout = initial ? INITIAL_READ_TIMEOUT_MS : oneshot || forced ? ONESHOT_READ_TIMEOUT_MS : LONG_POLL_READ_TIMEOUT_MS;
					JsonObject response = api.get(path(since, initial, timeout), readTimeout).asObject();
					if (stopRequested) {
						break;
					}
					apply(parser.parse(response), initial);
					backoff.reset();
					if (forced) {
						refreshRequested = false;
						refreshApplied();
						Logger.i(TAG, "a forced refresh is applied");
					}
					if (oneshot) {
						break;
					}
				} catch (ApiException e) {
					if (forced) {
						refreshRequested = false;
						refreshApplied();
					}
					if (e.isUnknownToken()) {
						Logger.w(TAG, "session rejected, sync stops", e);
						error.post(e.getMessage());
						state.post(State.ERROR);
						break;
					}
					Logger.w(TAG, "server error, retrying", e);
					error.post(e.getMessage());
					state.post(State.ERROR);
					if (oneshot) {
						break;
					}
					if (!pause(backoff.nextDelayMs(e.isRateLimited() ? e.retryAfterMs : null))) {
						break;
					}
				} catch (IOException | RuntimeException e) {
					if (e instanceof IOException && refreshRequested && !stopRequested) {
						Logger.i(TAG, "the long poll is cut for a refresh");
						continue;
					}
					if (forced) {
						refreshRequested = false;
						refreshApplied();
					}

					boolean network = e instanceof IOException;
					Logger.w(TAG, network ? "network failure, waiting" : "sync crashed, retrying", e);
					error.post(describe(e));
					state.post(network ? State.OFFLINE : State.ERROR);
					if (oneshot) {
						break;
					}
					if (!pause(backoff.nextDelayMs())) {
						break;
					}
				}
			}
		} finally {
			running.set(false);
			if (state.get() != State.ERROR) {
				state.post(State.IDLE);
			}
			if (oneshot) {
				oneshot = false;
				Runnable done = oneshotDone;
				oneshotDone = null;
				if (done != null) {
					done.run();
				}
			}
		}
	}

	private String path(String since, boolean initial, int timeout) {
		StringBuilder path = new StringBuilder("/_matrix/client/v3/sync?timeout=")
				.append(timeout)
				.append('&').append(FILTER_PARAMETER);
		if (since != null) {
			path.append("&since=").append(Forms.encodeComponent(since));
		}
		return path.toString();
	}

	private void apply(SyncBatch batch, boolean initial) {
		batch.initial = initial;
		Map<String, List<String>> typingNow = new HashMap<>(typing.get());
		for (SyncBatch.RoomUpdate update : batch.join.values()) {
			for (SyncBatch.SyncEvent event : update.ephemeral) {
				if ("m.typing".equals(event.type)) {
					JsonArray userIds = event.content.arrayOr("user_ids", null);
					typingNow.put(update.roomId, userIds == null ? Collections.emptyList() : userIds.strings());
				}
			}
		}
		onDb(() -> reducer.apply(batch, selfUserId));
		if (initial) {
			state.post(State.LIVE);
		}
		if (afterBatch != null) {
			long started = System.nanoTime();
			afterBatch.accept(batch);
			long took = (System.nanoTime() - started) / 1_000_000;
			if (took > 2000) {
				Logger.i(TAG, "the crypto work of a batch took " + took + " ms");
			}
		}
		typing.post(typingNow);
	}

	public void afterBatch(java.util.function.Consumer<SyncBatch> hook) {
		afterBatch = hook;
	}

	public static String describe(Throwable error) {
		String message = error.getMessage();
		String text = error.getClass().getSimpleName() + (message == null ? "" : ": " + message);
		return text.length() > 160 ? text.substring(0, 160) + "…" : text;
	}

	private void refreshApplied() {
		Runnable done = refreshDone;
		refreshDone = null;
		if (done != null) {
			done.run();
		}
	}

	private boolean pause(long delayMs) {
		long deadline = System.currentTimeMillis() + Math.max(0, delayMs);
		try {
			synchronized (wakeLock) {
				while (!stopRequested) {
					long remaining = deadline - System.currentTimeMillis();
					if (remaining <= 0) {
						return true;
					}
					wakeLock.wait(remaining);
				}
			}
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
		}
		return !stopRequested;
	}

	private <T> T onDb(Callable<T> task) {
		Future<T> future = executors.db.submit(task);
		try {
			return future.get();
		} catch (ExecutionException e) {
			throw e.getCause() instanceof RuntimeException runtime ? runtime : new IllegalStateException(e.getCause());
		} catch (InterruptedException interrupted) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("interrupted", interrupted);
		}
	}
}
