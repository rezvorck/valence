package ru.rezvorck.valence.push;

import java.io.IOException;
import java.net.MalformedURLException;
import java.net.URL;
import java.util.Locale;
import java.util.Map;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.net.HttpResponse;
import ru.rezvorck.valence.util.Logger;

public final class Pushers {
	private static final String TAG = "Push";

	public static final String DEFAULT_GATEWAY = "https://matrix.gateway.unifiedpush.org/_matrix/push/v1/notify";
	private static final String PATH = "/_matrix/client/v3/pushers/set";
	private static final long[] RATE_LIMIT_RETRY_MS = {15000, 30000, 60000, 120000, 300000};

	private Pushers() {}

	public static void register(AppContainer container, String endpoint, BroadcastReceiverDone done) {
		if (endpoint == null || endpoint.isEmpty()) {
			done.finish();
			return;
		}
		final int generation = nextGeneration();
		container.executors().network.execute(() -> {
			String gateway = gateway(container, endpoint);
			container.settings().setPushGateway(gateway);
			attempt(container, UnifiedPushConnector.APP_ID, endpoint, gateway, null, 0, generation, done);
		});
	}

	private static volatile String registering;

	public static void registerGoogle(AppContainer container, String token, BroadcastReceiverDone done) {
		if (token == null || token.isEmpty() || container.api() == null) {
			done.finish();
			return;
		}
		synchronized (Pushers.class) {
			if (token.equals(registering)) {
				done.finish();
				return;
			}
			registering = token;
		}
		final int generation = nextGeneration();
		container.executors().network.execute(() -> {
			container.settings().setPushGateway(GooglePush.GATEWAY);
			attempt(container, GooglePush.APP_ID, token, GooglePush.GATEWAY, GooglePush.SECRET, 0, generation, new BroadcastReceiverDone() {
				@Override
				public void finish() {
					synchronized (Pushers.class) {
						if (token.equals(registering)) {
							registering = null;
						}
					}
					done.finish();
				}
			});
		});
	}

	private static volatile int generation;

	private static int nextGeneration() {
		generation++;
		return generation;
	}

	private static void attempt(AppContainer container, String appId, String pushKey, String gateway, String secret, int tries, int generation, BroadcastReceiverDone done) {
		try {
			send(container, appId, pushKey, gateway, secret);
			container.settings().setPushFailure(null);
			done.finish();
		} catch (IOException | RuntimeException e) {
			long retryIn = rateLimited(e) && tries < RATE_LIMIT_RETRY_MS.length ? Math.max(retryAfterMs(e), RATE_LIMIT_RETRY_MS[tries]) : -1;
			if (retryIn > 0) {
				Logger.w(TAG, "the pusher is rate-limited (" + e.getMessage() + "): tried again in " + retryIn / 1000 + " s");
				container.settings().setPushFailure("RATE_LIMIT");
				container.db().touch("push");
				final int next = tries + 1;
				container.executors().main.postDelayed(() -> {
					if (generation == Pushers.generation) {
						attempt(container, appId, pushKey, gateway, secret, next, generation, done);
					} else {
						done.finish();
					}
				}, retryIn);
				return;
			}
			Logger.w(TAG, "the pusher could not be registered", e);
			container.settings().setPushFailure(rateLimited(e) ? "RATE_LIMIT" : e.getMessage());
			container.db().touch("push");
			done.finish();
		}
	}

	private static boolean rateLimited(Exception e) {
		return e instanceof ApiException api && api.status == 429;
	}

	private static long retryAfterMs(Exception e) {
		return e instanceof ApiException api && api.retryAfterMs > 0 ? api.retryAfterMs : 0;
	}

	private static void send(AppContainer container, String appId, String pushKey, String gateway, String secret) throws IOException {
		JsonObject data = Json.object().put("url", gateway).put("format", "event_id_only");
		if (secret != null) {
			data.put("secret", secret);
		}
		JsonObject body = Json.object()
			.put("app_id", appId)
			.put("pushkey", pushKey)
			.put("kind", "http")
			.put("app_display_name", "Valence")
			.put("device_display_name", android.os.Build.MODEL)
			.put("lang", Locale.getDefault().getLanguage())
			.put("append", false)
			.put("data", data);
		container.api().post(PATH, body);

		container.settings().setPushEndpoint(pushKey);
		container.db().touch("push");
		Logger.i(TAG, "the pusher is registered through " + gateway);
	}

	private static String appId(AppContainer container) {
		return GooglePush.PROVIDER.equals(container.settings().pushDistributor()) ? GooglePush.APP_ID : UnifiedPushConnector.APP_ID;
	}

	public static void remove(AppContainer container) {
		nextGeneration();
		String endpoint = container.settings().pushEndpoint();
		String appId = appId(container);
		container.settings().setPushEndpoint(null);
		container.settings().setPushGateway(null);
		container.db().touch("push");
		if (endpoint == null || container.api() == null) {
			return;
		}
		container.executors().network.execute(() -> {
			try {
				container.api().post(PATH, Json.object().put("app_id", appId).put("pushkey", endpoint).put("kind", Json.NULL));
				Logger.i(TAG, "the pusher was removed");
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the pusher could not be removed", e);
			}
		});
	}

	private static String gateway(AppContainer container, String endpoint) {
		try {
			URL url = new URL(endpoint);
			String origin = url.getProtocol() + "://" + url.getHost() + (url.getPort() > 0 ? ":" + url.getPort() : "");
			String custom = origin + "/_matrix/push/v1/notify";
			try {
				HttpResponse answer = container.http().get(custom, Map.of("Accept", "application/json"));
				if (answer.isSuccessful() && "matrix".equals(Json.parse(answer.body()).asObject().objectOr("unifiedpush", Json.object()).stringOr("gateway", ""))) {
					Logger.i(TAG, "the endpoint's push server is a Matrix gateway: " + custom);
					return custom;
				}
				Logger.i(TAG, "the endpoint's push server has no Matrix gateway (" + answer.code() + "), using " + DEFAULT_GATEWAY);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the endpoint's push server is unreachable, using " + DEFAULT_GATEWAY, e);
			}
		} catch (MalformedURLException e) {
			Logger.w(TAG, "the endpoint is not a URL, using " + DEFAULT_GATEWAY);
		}
		return DEFAULT_GATEWAY;
	}

	public interface BroadcastReceiverDone {
		void finish();
	}
}
