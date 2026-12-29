package ru.rezvorck.valence.push;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.util.Logger;

public class PushReceiver extends BroadcastReceiver {
	private static final String TAG = "Push";

	@Override
	public void onReceive(Context context, Intent intent) {
		String action = intent.getAction();
		String token = intent.getStringExtra(UnifiedPushConnector.EXTRA_TOKEN);
		if (action == null || !UnifiedPushConnector.INSTANCE.equals(token)) {
			Logger.w(TAG, "a broadcast of the distributor is ignored: " + action + ", token " + (token == null ? "absent" : "not ours (" + token.length() + " chars)"));
			return;
		}
		AppContainer container = ValenceApp.container(context);
		String distributor = container.settings().pushDistributor();
		if (distributor.isEmpty() || GooglePush.PROVIDER.equals(distributor)) {
			Logger.i(TAG, "a broadcast of the distributor is ignored: " + action + ", the provider is " + (distributor.isEmpty() ? "off" : "Google (FCM)"));
			return;
		}
		acknowledge(context, container, intent);
		switch (action) {
			case UnifiedPushConnector.ACTION_NEW_ENDPOINT -> {
				String endpoint = intent.getStringExtra("endpoint");
				Logger.i(TAG, "an endpoint arrived from the distributor: " + describe(endpoint));
				container.settings().setPushEndpoint(endpoint);
				container.settings().setPushFailure(null);
				container.db().touch("push");
				PendingResult pending = goAsync();
				Pushers.register(container, endpoint, pending::finish);
			}
			case UnifiedPushConnector.ACTION_MESSAGE -> {
				Logger.i(TAG, "a push arrived: the account is caught up");
				PendingResult pending = goAsync();

				Runnable release = Wake.hold(context);
				container.syncEngine().runUntilCaughtUp(() -> {
					release.run();
					pending.finish();
				});
			}
			case UnifiedPushConnector.ACTION_REGISTRATION_FAILED -> {
				Logger.w(TAG, "the distributor refused the registration: " + intent.getStringExtra("reason"));
				container.settings().setPushEndpoint(null);
				container.settings().setPushFailure(intent.getStringExtra("reason"));
				container.db().touch("push");
			}
			case UnifiedPushConnector.ACTION_UNREGISTERED -> {
				container.settings().setPushEndpoint(null);
				container.db().touch("push");
			}
			default -> {
			}
		}
	}

	private static void acknowledge(Context context, AppContainer container, Intent intent) {
		String id = intent.getStringExtra("id");
		String distributor = container.settings().pushDistributor();
		if (id != null && !distributor.isEmpty()) {
			UnifiedPushConnector.acknowledge(context, distributor, id);
		}
	}

	private static String describe(String endpoint) {
		if (endpoint == null) {
			return "none";
		}
		int scheme = endpoint.indexOf("://");
		int slash = endpoint.indexOf('/', scheme < 0 ? 0 : scheme + 3);
		return (slash < 0 ? endpoint : endpoint.substring(0, slash)) + "/… (" + endpoint.length() + " chars)";
	}
}
