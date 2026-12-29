package ru.rezvorck.valence.net;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;

public final class NetworkMonitor {
	private final ConnectivityManager manager;

	public NetworkMonitor(Context context) {
		manager = context.getApplicationContext().getSystemService(ConnectivityManager.class);
	}

	public void start(Runnable onOnline) {
		if (manager == null) {
			return;
		}
		manager.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
			@Override
			public void onAvailable(Network network) {
				onOnline.run();
			}
		});
	}
}
