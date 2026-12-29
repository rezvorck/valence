package ru.rezvorck.valence.push;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.util.Logger;

public final class GooglePushService extends FirebaseMessagingService {
	private static final String TAG = "Push";

	@Override
	public void onNewToken(@NonNull String token) {
		Logger.i(TAG, "Google push: a new device token (" + token.length() + " chars); the pusher follows");
		AppContainer container = ValenceApp.container(this);
		container.executors().postToMain(() -> Pushers.registerGoogle(container, token, () -> {}));
	}

	@Override
	public void onMessageReceived(@NonNull RemoteMessage message) {
		Logger.i(TAG, "a Google push arrived for " + (message.getData().get("room_id") == null ? "the account" : "a room") + ": a catch-up is asked");
		AppContainer container = ValenceApp.container(this);

		Runnable release = Wake.hold(this);
		container.executors().postToMain(() -> {
			ru.rezvorck.valence.sync.SyncEngine engine = container.syncEngine();
			if (engine == null) {
				release.run();
				return;
			}

			long wait = Math.max(0L, CATCH_UP_GAP_MS - (System.currentTimeMillis() - lastCatchUpAt));
			android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
			main.postDelayed(() -> {
				lastCatchUpAt = System.currentTimeMillis();
				if (engine.isRunning()) {
					release.run();
				} else {
					engine.runUntilCaughtUp(release);
				}
			}, wait);
		});
	}

	private static final long CATCH_UP_GAP_MS = 5000;
	private static volatile long lastCatchUpAt;
}
