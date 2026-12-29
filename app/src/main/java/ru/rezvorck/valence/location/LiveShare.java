package ru.rezvorck.valence.location;

import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.core.content.ContextCompat;

import java.io.IOException;
import java.util.function.Consumer;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.util.Logger;

public final class LiveShare {
	public static final String BEACON_INFO = "org.matrix.msc3672.beacon_info";
	public static final String BEACON = "org.matrix.msc3672.beacon";
	private static final long INTERVAL_MS = 10_000;
	private static final long FIX_TIMEOUT_MS = 12_000;
	private static final String TAG = "Location";

	private static final Handler handler = new Handler(Looper.getMainLooper());
	private static AppContainer container;
	private static String roomId;
	private static String eventId;
	private static String self;
	private static long durationMs;
	private static long startedAt;
	private static long deadline;

	private LiveShare() {}

	public static synchronized boolean isSharing(String room) {
		return roomId != null && roomId.equals(room) && System.currentTimeMillis() < deadline;
	}

	public interface Callback {
		void started();

		void failed(Exception error);
	}

	public static synchronized void start(AppContainer c, String room, long duration, double latitude, double longitude, float accuracyM, Callback callback) {
		container = c;
		roomId = room;
		self = c.sessions().get() == null ? null : c.sessions().get().userId();
		durationMs = duration;
		long start = System.currentTimeMillis();
		deadline = start + duration;
		startedAt = start;
		durationMs = duration;
		eventId = null;
		AppContainer app = c;
		c.executors().network.execute(() -> {
			try {
				String id = new RoomApi(app.api()).setStateEvent(room, BEACON_INFO, self, beaconInfo(true, start, duration));
				handler.post(() -> {
					eventId = id;
					beacon(latitude, longitude, accuracyM);
					handler.removeCallbacks(tick);
					handler.postDelayed(tick, INTERVAL_MS);
					Logger.i(TAG, "a live location share of " + room + " started for " + duration / 60000 + " min");
					callback.started();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the live location share could not be started", e);
				handler.post(() -> {
					roomId = null;
					callback.failed(e);
				});
			}
		});
	}

	public static synchronized void stop(AppContainer c, Runnable onDone) {
		if (roomId == null) {
			return;
		}
		handler.removeCallbacks(tick);
		final String room = roomId;
		final String stateKey = self;
		final long duration = durationMs;
		final long start = startedAt;
		roomId = null;
		AppContainer app = c == null ? container : c;
		app.executors().network.execute(() -> {
			try {
				new RoomApi(app.api()).setState(room, BEACON_INFO, stateKey, beaconInfo(false, start, duration));
				Logger.i(TAG, "the live location share of " + room + " is stopped");
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the live location share could not be stopped", e);
			}
			handler.post(() -> {
				if (onDone != null) {
					onDone.run();
				}
			});
		});
	}

	private static final Runnable tick = new Runnable() {
		@Override
		public void run() {
			if (roomId == null) {
				return;
			}
			if (System.currentTimeMillis() >= deadline) {
				stop(container, null);
				return;
			}
			final String room = roomId;
			position(appContext(), fix -> {
				if (fix != null && roomId != null && roomId.equals(room)) {
					beacon(fix[0], fix[1], fix[2]);
				}
			});
			handler.postDelayed(this, INTERVAL_MS);
		}
	};

	private static Context appContext() {
		return ru.rezvorck.valence.app.ValenceApp.context();
	}

	private static JsonObject beaconInfo(boolean live, long startMs, long durationMs) {
		return Json.object().put("live", live).put("org.matrix.msc3488.ts", startMs).put("timeout", durationMs)
				.put("org.matrix.msc3488.asset", Json.object().put("type", "m.self"));
	}

	private static void beacon(double latitude, double longitude, float accuracyM) {
		String share = eventId;
		String room = roomId;
		if (share == null || room == null || container == null) {
			return;
		}
		JsonObject relates = Json.object().put("rel_type", "m.reference").put("event_id", share);

		JsonObject content = Json.object().put("m.relates_to", relates)
				.put("org.matrix.msc3488.location", Json.object().put("uri", "geo:" + latitude + "," + longitude + ";u=" + Math.max(1, Math.round(accuracyM))))
				.put("org.matrix.msc3488.ts", System.currentTimeMillis());
		container.outbox().enqueue(room, BEACON, content, self);
		Logger.i(TAG, "a live location beacon");
	}

	public static void position(Context context, Consumer<float[]> then) {
		if (context == null || ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
				&& ContextCompat.checkSelfPermission(context, android.Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
			handler.post(() -> then.accept(null));
			return;
		}
		LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
		if (manager == null) {
			handler.post(() -> then.accept(null));
			return;
		}
		final boolean[] done = {false};
		LocationListener listener = new LocationListener() {
			@Override
			public void onLocationChanged(Location location) {
				if (done[0]) {
					return;
				}
				done[0] = true;
				manager.removeUpdates(this);
				then.accept(new float[] {(float) location.getLatitude(), (float) location.getLongitude(), location.getAccuracy()});
			}

			@Override
			public void onStatusChanged(String provider, int status, Bundle extras) {}

			@Override
			public void onProviderEnabled(String provider) {}

			@Override
			public void onProviderDisabled(String provider) {}
		};
		try {
			boolean asked = false;
			for (String provider : new String[] {LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
				if (manager.isProviderEnabled(provider)) {
					@SuppressWarnings("deprecation")
					boolean ignored = true;
					manager.requestSingleUpdate(provider, listener, Looper.getMainLooper());
					asked = true;
				}
			}
			if (!asked) {
				lastKnown(manager, then);
				return;
			}
			handler.postDelayed(() -> {
				if (!done[0]) {
					done[0] = true;
					manager.removeUpdates(listener);
					lastKnown(manager, then);
				}
			}, FIX_TIMEOUT_MS);
		} catch (RuntimeException e) {
			Logger.w(TAG, "the position could not be asked for", e);
			lastKnown(manager, then);
		}
	}

	private static void lastKnown(LocationManager manager, Consumer<float[]> then) {
		Location best = null;
		for (String provider : manager.getAllProviders()) {
			Location last = manager.getLastKnownLocation(provider);
			if (last != null && (best == null || last.getTime() > best.getTime())) {
				best = last;
			}
		}
		then.accept(best == null ? null : new float[] {(float) best.getLatitude(), (float) best.getLongitude(), best.getAccuracy()});
	}
}
