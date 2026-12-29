package ru.rezvorck.valence.app;

import android.app.Application;
import android.content.pm.PackageInfo;
import android.os.Build;

import ru.rezvorck.valence.data.AppDatabase;
import ru.rezvorck.valence.data.Db;
import ru.rezvorck.valence.data.OidcStore;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.data.SessionStore;
import ru.rezvorck.valence.matrix.api.AuthenticationApi;
import ru.rezvorck.valence.matrix.auth.OidcApi;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.Discovery;
import ru.rezvorck.valence.net.HttpClient;
import ru.rezvorck.valence.net.NetworkMonitor;
import ru.rezvorck.valence.sync.SyncEngine;
import ru.rezvorck.valence.sync.SyncScheduler;
import ru.rezvorck.valence.sync.SyncService;
import ru.rezvorck.valence.util.Logger;

public final class AppContainer {
	private static final String TAG = "App";

	private final Application app;
	private final AppExecutors executors = new AppExecutors();
	private final Settings settings;
	private final SessionStore sessions;
	private final OidcStore oidcStore;
	private final AppDatabase database;
	private final Db db = new Db();
	private final HttpClient http;
	private final String versionName;
	private final Discovery discovery;
	private final AuthenticationApi auth;
	private final OidcApi oidc;
	private final NetworkMonitor networkMonitor;
	private volatile SyncEngine syncEngine;
	private volatile ru.rezvorck.valence.sync.CryptoSync cryptoSync;
	private final ru.rezvorck.valence.sync.Outbox outbox;

	private volatile String cryptoStartedFor;

	private volatile boolean freshSignIn;

	private boolean hadSession;

	AppContainer(Application app) {
		this.app = app;
		settings = new Settings(app);
		sessions = new SessionStore(app);

		sessions.current.observe(session -> {
			if (session != null) {
				hadSession = true;
			} else if (hadSession) {
				hadSession = false;
				endSession();
			}
		});
		oidcStore = new OidcStore(app);
		database = AppDatabase.create(app);
		http = new HttpClient(userAgent(app), app);
		this.versionName = versionName(app);
		discovery = new Discovery(http);
		auth = new AuthenticationApi(http);
		oidc = new OidcApi(http);
		networkMonitor = new NetworkMonitor(app);
		outbox = new ru.rezvorck.valence.sync.Outbox(database, db, executors);
		networkMonitor.start(() -> {
			SyncEngine engine = syncEngine;
			if (engine != null) {
				engine.wake();
			}
		});
	}

	public AppExecutors executors() {
		return executors;
	}

	public Settings settings() {
		return settings;
	}

	public SessionStore sessions() {
		return sessions;
	}

	public OidcStore oidcStore() {
		return oidcStore;
	}

	public AppDatabase database() {
		return database;
	}

	public Db db() {
		return db;
	}

	public HttpClient http() {
		return http;
	}

	public String versionName() {
		return versionName;
	}

	public Discovery discovery() {
		return discovery;
	}

	public AuthenticationApi auth() {
		return auth;
	}

	public OidcApi oidc() {
		return oidc;
	}

	public ApiClient api() {
		Session session = sessions.get();
		return session == null ? null : new ApiClient(session, http, auth, oidc, sessions);
	}

	public ru.rezvorck.valence.sync.Outbox outbox() {
		ApiClient client = api();
		outbox.api(client == null ? null : new ru.rezvorck.valence.matrix.api.RoomApi(client));
		outbox.encryptor((roomId, type, content) -> cryptoSync().encryptForRoom(roomId, type, content));
		outbox.decrypter(() -> executors.crypto.execute(() -> cryptoSync().decryptPending()));
		outbox.uploader(new ru.rezvorck.valence.sync.AttachmentUploader(this));
		return outbox;
	}

	public SyncEngine syncEngine() {
		Session session = sessions.get();
		if (session == null) {
			return null;
		}
		SyncEngine engine = syncEngine;

		if (engine == null || !engine.userId().equals(session.userId()) || !engine.session().deviceId().equals(session.deviceId())
				|| !engine.session().homeserverUrl().equals(session.homeserverUrl())) {
			engine = new SyncEngine(new ApiClient(session, http, auth, oidc, sessions), database, db, executors, session.userId());
			syncEngine = engine;
			engine.afterBatch(batch -> {
				cryptoSync().afterBatch(batch);

				ru.rezvorck.valence.notification.Notifications.onBatch(app, this, batch);

				ru.rezvorck.valence.call.Calls.afterBatch(app, this, batch);
			});
		}
		return engine;
	}

	private volatile CryptoHolder cryptoHolder;

	private volatile ru.rezvorck.valence.crypto.CryptoEngine.VerificationListener verificationListener = event -> {};

	private final ru.rezvorck.valence.crypto.CryptoEngine.ToDeviceListener toDeviceListener = (sender, type, content, encrypted) ->
			ru.rezvorck.valence.call.Calls.toDeviceForPage(type, sender, content, encrypted);

	private record CryptoHolder(ru.rezvorck.valence.crypto.CryptoEngine engine, String userId, String deviceId, String homeserver) {}

	public void setVerificationListener(ru.rezvorck.valence.crypto.CryptoEngine.VerificationListener listener) {
		verificationListener = listener == null ? event -> {} : listener;
		CryptoHolder holder = cryptoHolder;
		if (holder != null) {
			holder.engine().setVerificationListener(verificationListener);
			holder.engine().setToDeviceListener(toDeviceListener);
		}
	}

	public ru.rezvorck.valence.crypto.CryptoEngine crypto() {
		Session session = sessions.get();
		if (session == null) {
			return null;
		}
		CryptoHolder holder = cryptoHolder;
		if (holder == null || !holder.userId().equals(session.userId()) || !holder.deviceId().equals(session.deviceId())
				|| !holder.homeserver().equals(session.homeserverUrl())) {
			ApiClient client = api();
			ru.rezvorck.valence.crypto.CryptoEngine engine = new ru.rezvorck.valence.crypto.CryptoEngine(
					new ru.rezvorck.valence.data.RoomCryptoStore(database.crypto(), executors.db),
					new ru.rezvorck.valence.crypto.MatrixCryptoTransport(new ru.rezvorck.valence.matrix.api.KeysApi(client),
							new ru.rezvorck.valence.matrix.api.AccountDataApi(client, session.userId())),
					session.userId(), session.deviceId());
			engine.setListener(new ru.rezvorck.valence.crypto.CryptoEngine.Listener() {
				@Override
				public void onError(String message, Throwable error) {
					ru.rezvorck.valence.util.Logger.w("Crypto", message, error);
				}

				@Override
				public void onInfo(String message) {
					ru.rezvorck.valence.util.Logger.i("Crypto", message);
				}
			});
			engine.setVerificationListener(verificationListener);
			engine.setToDeviceListener(toDeviceListener);
			holder = new CryptoHolder(engine, session.userId(), session.deviceId(), session.homeserverUrl());
			cryptoHolder = holder;
		}
		return holder.engine();
	}

	public ru.rezvorck.valence.sync.CryptoSync cryptoSync() {
		ru.rezvorck.valence.sync.CryptoSync sync = cryptoSync;
		if (sync == null) {
			sync = new ru.rezvorck.valence.sync.CryptoSync(database, db, executors, this::crypto);
			sync.notices(app);
			cryptoSync = sync;
		}
		return sync;
	}

	public void startSync() {
		SyncEngine engine = syncEngine();
		if (engine != null) {
			ru.rezvorck.valence.crypto.CryptoEngine crypto = crypto();
			if (crypto != null) {
				String owner = crypto.userId() + "/" + crypto.deviceId();
				if (!owner.equals(cryptoStartedFor)) {
					cryptoStartedFor = owner;
					ru.rezvorck.valence.sync.CryptoSync.start(this, crypto);
				}
			}
			engine.start();
			SyncScheduler.schedule(app);
		}
	}

	public void signedIn() {
		freshSignIn = true;
	}

	public boolean takeFreshSignIn() {
		boolean fresh = freshSignIn;
		freshSignIn = false;
		return fresh;
	}

	private void endSession() {
		ru.rezvorck.valence.util.Logger.w("Session", "the session ended: the local data of this device is wiped");
		stopSync();
		executors.db.execute(() -> {
			try {
				database.clearAllTables();
			} catch (RuntimeException e) {
				ru.rezvorck.valence.util.Logger.w("Session", "local data wipe failed", e);
			}
		});
		ru.rezvorck.valence.ui.home.MainActivity.forgetRooms();
	}

	public void stopSync() {
		SyncEngine engine = syncEngine;
		if (engine != null) {
			engine.stop();
		}
		SyncScheduler.cancel(app);
		ru.rezvorck.valence.notification.Notifications.cancelAll(app);

		syncEngine = null;
		cryptoHolder = null;
		cryptoSync = null;
		cryptoStartedFor = null;
		freshSignIn = false;
	}

	public void applyBackgroundSyncSetting() {
		SyncService.apply(app, settings.backgroundSync() && sessions.isLoggedIn());
	}

	private static String userAgent(Application app) {
		return "Valence/" + versionName(app) + " (" + Build.MANUFACTURER + " " + Build.MODEL + "; Android " + Build.VERSION.RELEASE + "; " + Build.DISPLAY + ")";
	}

	private static String versionName(Application app) {
		try {
			PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
			return info.versionName != null ? info.versionName : "dev";
		} catch (RuntimeException | android.content.pm.PackageManager.NameNotFoundException e) {
			Logger.w(TAG, "version name unavailable", e);
			return "dev";
		}
	}
}
