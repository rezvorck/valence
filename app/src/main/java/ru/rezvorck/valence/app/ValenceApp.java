package ru.rezvorck.valence.app;

import android.app.Application;
import android.content.Context;
import android.content.pm.ApplicationInfo;

import ru.rezvorck.valence.util.CrashLog;
import ru.rezvorck.valence.util.Logger;
import ru.rezvorck.valence.util.MainWatchdog;

public class ValenceApp extends Application {
	private AppContainer container;

	@Override
	public void onCreate() {
		super.onCreate();
		Logger.setVerbose((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
		instance = this;
		container = new AppContainer(this);

		container.executors().io.execute(() -> ru.rezvorck.valence.ui.room.EmojiData.groups(this));
		CrashLog.install(this);

		ru.rezvorck.valence.util.SharedFolder.removeLegacyJournal(this);
		boolean journal = container.settings().journal();
		Logger.setEnabled(journal);
		if (journal) {
			Logger.startJournal(this);
			Logger.i("App", "started");
		}

		String distributor = container.settings().pushDistributor();

		if (!container.settings().pushUserChoice()) {
			boolean google = ru.rezvorck.valence.push.GooglePush.available(this);
			String byDefault = google ? ru.rezvorck.valence.push.GooglePush.PROVIDER : "";
			if (!distributor.equals(byDefault)) {
				Logger.i("Push", "the provider is " + (distributor.isEmpty() ? "off" : "not Google (FCM)") + ", the user chose none: the default is " + (google ? "Google (FCM)" : "off (no Google Play services)"));
				if (!distributor.isEmpty()) {
					if (ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(distributor)) {
						ru.rezvorck.valence.push.GooglePush.forgetToken();
					} else {
						ru.rezvorck.valence.push.UnifiedPushConnector.unregister(this, distributor);
					}
					ru.rezvorck.valence.push.Pushers.remove(container);
				}
				distributor = byDefault;
				container.settings().setPushDistributor(distributor);
			}
		}
		startPush(this, container);
		MainWatchdog.start(this);
		container.settings().applyThemeMode(this);

		ru.rezvorck.valence.util.Updates.check(this, false, null);
		container.executors().db.execute(() -> {
			if (container.database().events().deleteUnordered() > 0) {
				container.database().rooms().resetMessagesTokens();
			}
			int moved = container.database().events().repairLiveShares();
			if (moved > 0) {
				Logger.i("App", moved + " live-location card(s) moved to their time");
			}
			int ordered = container.database().events().repairReversed();
			if (ordered > 0) {
				Logger.i("App", ordered + " event(s) of a reversed window put back in time order");
			}
		});
	}

	public static void startPush(android.content.Context context, AppContainer container) {
		String distributor = container.settings().pushDistributor();
		if (!container.sessions().isLoggedIn()) {
			return;
		}
		if (ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(distributor)) {
			ru.rezvorck.valence.push.GooglePush.start(container);
		} else if (!distributor.isEmpty()) {
			ru.rezvorck.valence.push.UnifiedPushConnector.register(context, distributor, container.sessions().get() == null ? "" : container.sessions().get().userId());
		}
	}

	public AppContainer container() {
		return container;
	}

	private static ValenceApp instance;

	public static android.content.Context context() {
		return instance;
	}

	public static AppContainer container(Context context) {
		return ((ValenceApp) context.getApplicationContext()).container();
	}
}
