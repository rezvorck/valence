package ru.rezvorck.valence.call;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.app.PictureInPictureParams;
import android.content.res.Configuration;
import android.media.AudioManager;
import android.os.Build;
import android.view.KeyEvent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.view.Gravity;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.KeysApi;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.ElementCallUrl;
import ru.rezvorck.valence.matrix.model.Rtc;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.net.HttpResponse;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.util.Forms;
import ru.rezvorck.valence.util.Logger;

public final class CallActivity extends BaseActivity {
	private static final String TAG = "Call";
	public static final String EXTRA_ROOM = "room";
	public static final String EXTRA_DIRECT = "direct";
	public static final String EXTRA_HANGUP = "hangup";
	public static final String EXTRA_AUDIO = "audio";
	private static final String LISTENER = "elementX";

	private static final String PIP_LISTENER = "androidPipBridge";
	private static final int PERMISSIONS = 71;
	private static final long LOAD_LIMIT_MS = 20_000;

	private static final long STATE_LIMIT_MS = 6000;
	private static final Handler MAIN = new Handler(Looper.getMainLooper());

	private static final String HOOK = "(function(){if(window.__vlHook)return;window.__vlHook=true;"
			+ "window.addEventListener('message',function(event){var d=event.data;if(!d)return;"
			+ "if((d.response&&d.api==='toWidget')||(!d.response&&d.api==='fromWidget')){try{"
			+ LISTENER + ".postMessage(JSON.stringify(d));}catch(e){}}});"
			+ "window.controls=window.controls||{};window.controls.onBackButtonPressed=function(){try{"
			+ LISTENER + ".onBackPressed();}catch(e){}};})();";

	private AppContainer container;
	private String roomId;
	private String widgetId;
	private String pageOrigin;

	private final java.util.List<String[]> fallbacks = new java.util.ArrayList<>();

	private static final String THEME_CSS = "html:root,html:root .cpd-theme-light,html:root .cpd-theme-dark,html:root.cpd-theme-light,html:root.cpd-theme-dark{"
			+ "--cpd-color-bg-action-primary-rest:#326C8E!important;--cpd-color-bg-action-primary-hovered:#3B7A9E!important;"
			+ "--cpd-color-bg-action-primary-pressed:#2A5C79!important;--cpd-color-bg-action-primary-disabled:#326C8E61!important;}"
			+ "html:root,html:root .cpd-theme-light,html:root.cpd-theme-light{--cpd-color-text-action-accent:#326C8E!important;}"
			+ "html:root .cpd-theme-dark,html:root.cpd-theme-dark{--cpd-color-text-action-accent:#7DB9DC!important;}"
			+ "html:root body,html:root body *:not(pre):not(code):not(kbd):not(svg):not(.monospace){font-family:Roboto,system-ui,sans-serif!important;}";
	private static final String THEME_JS = "(function(){var d=document;if(!d.head||d.getElementById('valence-theme'))return;"
			+ "var s=d.createElement('style');s.id='valence-theme';s.textContent='" + THEME_CSS + "';d.head.appendChild(s);})();";
	private WebView webView;
	private ProgressBar progress;
	private WidgetApiHost host;
	private ExecutorService worker;
	private boolean loaded;
	private boolean closing;
	private volatile boolean joined;
	private PermissionRequest pendingPermission;
	private AudioManager audio;
	private JsonObject openId;
	private long openIdAt;

	private CompletableFuture<JsonArray> serverState;

	private boolean pip;
	private boolean started;

	private Object backCallback;

	private long lastRefusalToast;
	private Rational aspect = new Rational(3, 4);
	private final Runnable giveUp = this::giveUpNow;

	private void giveUpNow() {
		if (!loaded && !closing && nextCopy("did not load in " + LOAD_LIMIT_MS + " ms")) {
			return;
		}
		if (!loaded && !closing) {
			Logger.w(TAG, "the call page did not load in " + LOAD_LIMIT_MS + " ms");
			Toast.makeText(this, R.string.call_page_failed, Toast.LENGTH_LONG).show();
			finish();
		}
	}
	private final Runnable finishSoon = this::finish;

	private final Runnable readyAgain = () -> {
		if (host != null && !host.negotiated() && !closing) {
			Logger.w(TAG, "the page was not told its capabilities: m.ready and the capabilities question again");
			host.readyAgain();
		}
	};

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		roomId = getIntent().getStringExtra(EXTRA_ROOM);
		container = container();
		Session session = container == null ? null : container.sessions().get();
		if (roomId == null || session == null) {
			finish();
			return;
		}
		boolean audioCall = getIntent().getBooleanExtra(EXTRA_AUDIO, false);
		boolean direct = getIntent().getBooleanExtra(EXTRA_DIRECT, false);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
				| WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON);
		if (Build.VERSION.SDK_INT >= 27) {
			setShowWhenLocked(true);
			setTurnScreenOn(true);
		}
		audio = getSystemService(AudioManager.class);
		if (audio != null) {
			audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
		}
		FrameLayout root = new FrameLayout(this);
		webView = new WebView(this);
		root.addView(webView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
		progress = new ProgressBar(this, null, android.R.style.Widget_Material_ProgressBar_Large);
		FrameLayout.LayoutParams centre = new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
		root.addView(progress, centre);
		setContentView(root);

		if (Build.VERSION.SDK_INT >= 33) {
			backCallback = (android.window.OnBackInvokedCallback) this::onBackPressed;
			getOnBackInvokedDispatcher().registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, (android.window.OnBackInvokedCallback) backCallback);
		}
		widgetId = UUID.randomUUID().toString();
		worker = Executors.newSingleThreadExecutor();
		host = new WidgetApiHost(new MatrixSide(), worker, widgetId, new PageSink());
		Calls.page(roomId, new Calls.Page() {
			@Override
			public void roomEvent(EventEntity event) {
				runOnUiThread(() -> push(event));
			}

			@Override
			public void toDevice(String type, String sender, JsonObject content, boolean encrypted) {
				runOnUiThread(() -> host.toDevice(type, sender, content, encrypted));
			}
		});
		askServerState();
		String server = container.settings().callServer();
		pageOrigin = origin(server);
		boolean active = Calls.callActive(container, roomId, direct);
		String intent = ElementCallUrl.intent(direct, active, audioCall);
		Logger.i(TAG, "the call page of " + Calls.roomId(roomId) + ": " + intent + ", server " + server + ", device " + session.deviceId());
		configureWebView();
		MAIN.postDelayed(othersCheck, 10000);
		CallService.start(this, roomId);
		askPermissions(true, !audioCall);
		String lang = Locale.getDefault().getLanguage();
		String theme = isNightMode() ? "dark" : "light";
		String scale = String.valueOf(container.settings().fontScale());
		webView.loadUrl(ElementCallUrl.build(server, roomId, widgetId, session.userId(), session.deviceId(), session.homeserverUrl(), lang, theme, scale, intent));

		fallbacks.clear();
		for (String copy : new String[] {ElementCallUrl.DEFAULT_SERVER, ElementCallUrl.MIRROR, ElementCallUrl.UPSTREAM}) {
			if (!copy.equals(server)) {
				fallbacks.add(new String[] {ElementCallUrl.build(copy, roomId, widgetId, session.userId(), session.deviceId(), session.homeserverUrl(), lang, theme, scale, intent), origin(copy)});
			}
		}
		MAIN.postDelayed(giveUp, LOAD_LIMIT_MS);
	}

	private static boolean pageNoise(String text) {
		return text.contains("Could not load sound") || text.contains("Tried to play a sound");
	}

	private static String origin(String url) {
		try {
			java.net.URI uri = new java.net.URI(url.trim());
			String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
			return uri.getScheme() + "://" + uri.getHost() + port;
		} catch (java.net.URISyntaxException | RuntimeException e) {
			return url.trim();
		}
	}

	@android.annotation.SuppressLint("SetJavaScriptEnabled")
	private void configureWebView() {
		WebSettings settings = webView.getSettings();
		settings.setJavaScriptEnabled(true);
		settings.setDomStorageEnabled(true);
		settings.setMediaPlaybackRequiresUserGesture(false);
		settings.setSupportZoom(false);
		settings.setBuiltInZoomControls(false);
		settings.setAllowFileAccess(false);
		settings.setAllowContentAccess(false);
		webView.addJavascriptInterface(new Bridge(), LISTENER);
		webView.addJavascriptInterface(new PipBridge(), PIP_LISTENER);
		webView.setWebViewClient(new WebViewClient() {
			@Override
			public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
				if (!request.isForMainFrame() || request.getUrl().toString().startsWith(pageOrigin)) {
					return false;
				}
				try {
					startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl()).addCategory(Intent.CATEGORY_BROWSABLE));
				} catch (RuntimeException e) {
					Logger.w(TAG, "the link could not be opened", e);
				}
				return true;
			}

			@Override
			public void onPageStarted(WebView view, String url, Bitmap favicon) {
				view.evaluateJavascript(HOOK, null);
			}

			@Override
			public void onPageFinished(WebView view, String url) {
				view.evaluateJavascript(HOOK, null);
				view.evaluateJavascript(THEME_JS, null);

				view.evaluateJavascript("window.controls=window.controls||{};window.controls.onBackButtonPressed=function(){try{"
						+ LISTENER + ".onBackPressed();}catch(e){}};", null);

				view.evaluateJavascript("window.controls.onPipMediaOrientationUpdate=function(o){try{" + PIP_LISTENER
						+ ".setPipOrientation(o);}catch(e){}};", null);
			}

			@Override
			public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
				super.onReceivedError(view, request, error);
				if (request.isForMainFrame()) {
					pageFailed(String.valueOf(error.getDescription()));
				}
			}

			@Override
			public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
				super.onReceivedHttpError(view, request, response);
				if (request.isForMainFrame()) {
					pageFailed("HTTP " + response.getStatusCode());
				}
			}
		});
		webView.setWebChromeClient(new WebChromeClient() {
			@Override
			public void onPermissionRequest(PermissionRequest request) {
				requestForPage(request);
			}

			@Override
			public boolean onConsoleMessage(ConsoleMessage message) {
				String text = message.message();
				if (!"TIP".equals(message.messageLevel()) && !pageNoise(text)) {
					Logger.i(TAG, "page: " + message.messageLevel() + " " + shorten(text));
				}

				if (text.contains("participant missing on") || text.contains("Participant disconnected:")) {
					if (participantMissingSince == 0) {
						participantMissingSince = System.currentTimeMillis();
						MAIN.postDelayed(mediaGone, MEDIA_GRACE_MS);
					}
				} else if (text.contains("participant(s) matched") || text.contains("waitingForMedia=false")) {
					participantMissingSince = 0;
					MAIN.removeCallbacks(mediaGone);
				}

				if (text.contains("e2ee worker initialized")) {
					Calls.keysReady(roomId);
				}
				return true;
			}
		});
	}

	private boolean nextCopy(String why) {
		if (fallbacks.isEmpty()) {
			return false;
		}
		String[] next = fallbacks.remove(0);
		pageOrigin = next[1];
		Logger.w(TAG, "the call page " + why + ": the copy at " + pageOrigin + " is tried next");
		webView.loadUrl(next[0]);
		MAIN.postDelayed(giveUp, LOAD_LIMIT_MS);
		return true;
	}

	private void pageFailed(String why) {
		Logger.w(TAG, "the call page failed to load: " + why);
		if (!closing && nextCopy("failed (" + why + ")")) {
			return;
		}
		if (!closing) {
			Toast.makeText(this, getString(R.string.call_page_failed) + " (" + why + ")", Toast.LENGTH_LONG).show();
			finish();
		}
	}

	private boolean othersJoined;

	private long participantMissingSince;
	private static final long MEDIA_GRACE_MS = 20000;

	private static final long KEYS_WAIT_MS = 1500;

	private final Runnable mediaGone = () -> {
		if (!closing && !isFinishing() && othersJoined && participantMissingSince > 0
				&& System.currentTimeMillis() - participantMissingSince >= MEDIA_GRACE_MS - 1000) {
			Logger.i(TAG, "the other party left the media: the call is over");
			leave();
		}
	};

	private final Runnable othersCheck = new Runnable() {
		@Override
		public void run() {
			if (closing || isFinishing()) {
				return;
			}
			container.executors().db.execute(() -> {
				boolean others = Calls.othersActiveOnDb(container, roomId);
				runOnUiThread(() -> {
					if (closing || isFinishing()) {
						return;
					}
					if (others) {
						othersJoined = true;
					}
					if (othersJoined && !others) {
						Logger.i(TAG, "the other party left: the call is over");
						leave();
					} else {
						MAIN.postDelayed(othersCheck, 10000);
					}
				});
			});
		}
	};

	private void push(EventEntity event) {
		JsonObject item = item(event);
		if (item == null) {
			return;
		}

		Session session = container == null ? null : container.sessions().get();
		if (event.stateKey != null && (Rtc.MEMBER.equals(event.type) || "m.rtc.member".equals(event.type))
				&& (session == null || !Rtc.own(event.stateKey, session.userId(), session.deviceId()))) {
			boolean live = Rtc.live(item.objectOr("content", Json.object()), event.originServerTs, System.currentTimeMillis());
			if (live) {
				othersJoined = true;
			} else if (othersJoined) {
				MAIN.postDelayed(othersCheck, 3000);
			}
		}
		if (event.stateKey != null) {
			host.updateState(Json.array().add(item));
		}
		host.roomEvent(roomId, event.eventId, event.type, event.sender, event.originServerTs, item.objectOr("content", Json.object()), event.stateKey);
	}

	private JsonObject item(EventEntity event) {
		JsonObject content;
		try {
			content = Json.parse(event.content).asObject();
		} catch (RuntimeException e) {
			return null;
		}
		return item(event.eventId, event.type, event.sender, event.originServerTs, event.stateKey, content);
	}

	private JsonObject item(String eventId, String type, String sender, long originServerTs, String stateKey, JsonObject content) {
		return Json.object().put("room_id", roomId).put("event_id", eventId).put("type", type).put("sender", sender == null ? "" : sender)
				.put("origin_server_ts", originServerTs).put("state_key", stateKey).put("content", content);
	}

	private void askServerState() {
		serverState = new CompletableFuture<>();
		ApiClient api = container == null ? null : container.api();
		if (api == null) {
			serverState.complete(null);
			return;
		}
		container.executors().network.execute(() -> {
			try {
				serverState.complete(new RoomApi(api).state(roomId));
			} catch (IOException | RuntimeException e) {
				serverState.completeExceptionally(e);
			}
		});
	}

	private void pushState() {
		worker.execute(() -> {
			Map<String, JsonObject> latest = new LinkedHashMap<>();
			try {
				List<EventEntity> events = container.executors().db.submit(() -> container.database().events().stateEvents(roomId)).get();
				for (EventEntity event : events) {
					if (!event.redacted && event.stateKey != null && stateful(event.type)) {
						JsonObject item = item(event);
						if (item != null) {
							latest.put(event.type + ":" + event.stateKey, item);
						}
					}
				}
			} catch (Exception e) {
				Logger.w(TAG, "the room's state could not be read for the call page", e);
			}
			String source = "the database's alone";
			try {
				JsonArray server = serverState.get(STATE_LIMIT_MS, TimeUnit.MILLISECONDS);
				if (server != null) {
					int fromServer = 0;
					for (Json event : server.values()) {
						JsonObject object = event.asObject();
						String type = object.stringOr("type", null);
						String key = object.stringOr("state_key", null);
						if (type != null && key != null && stateful(type)) {
							JsonObject item = item(object.stringOr("event_id", null), type, object.stringOr("sender", null), object.longOr("origin_server_ts", 0L), key,
									object.objectOr("content", Json.object()));
							latest.put(type + ":" + key, item);
							fromServer++;
						}
					}
					source = fromServer + " of them the server's";
				}
			} catch (TimeoutException e) {
				Logger.w(TAG, "the server's state of the room did not come in " + STATE_LIMIT_MS + " ms: the database's is given");
			} catch (Exception e) {
				Logger.w(TAG, "the server's state of the room could not be read: the database's is given", e.getCause() == null ? e : e.getCause());
			}
			JsonArray state = Json.array();
			for (JsonObject item : latest.values()) {
				state.add(item);
			}
			Logger.i(TAG, "the room's state to the page: " + state.size() + " event(s), " + source);
			runOnUiThread(() -> {
				if (host != null) {
					host.updateState(state);
				}
			});
		});
	}

	private static boolean stateful(String type) {
		return (type.startsWith("m.room.") && !"m.room.message".equals(type) && !"m.room.encrypted".equals(type) && !"m.room.redaction".equals(type))
				|| Rtc.isRtc(type) || type.startsWith("org.matrix.msc2667.");
	}

	private void requestForPage(PermissionRequest request) {
		boolean microphone = false;
		boolean camera = false;
		for (String resource : request.getResources()) {
			microphone |= PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource);
			camera |= PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource);
		}
		if (!microphone && !camera) {
			request.grant(request.getResources());
		} else if (allowed(microphone, camera)) {
			request.grant(request.getResources());
		} else {
			pendingPermission = request;
			askPermissions(microphone, camera);
		}
	}

	private boolean allowed(boolean microphone, boolean camera) {
		return (!microphone || has(Manifest.permission.RECORD_AUDIO)) && (!camera || has(Manifest.permission.CAMERA));
	}

	private boolean has(String permission) {
		return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
	}

	private void askPermissions(boolean microphone, boolean camera) {
		List<String> wanted = new ArrayList<>();
		if (microphone && !has(Manifest.permission.RECORD_AUDIO)) {
			wanted.add(Manifest.permission.RECORD_AUDIO);
		}
		if (camera && !has(Manifest.permission.CAMERA)) {
			wanted.add(Manifest.permission.CAMERA);
		}
		if (!wanted.isEmpty()) {
			requestPermissions(wanted.toArray(new String[0]), PERMISSIONS);
		}
	}

	@Override
	public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
		super.onRequestPermissionsResult(code, permissions, results);
		if (code != PERMISSIONS) {
			return;
		}
		CallService.start(this, roomId);
		PermissionRequest request = pendingPermission;
		pendingPermission = null;
		if (request == null) {
			return;
		}
		boolean microphone = false;
		boolean camera = false;
		for (String resource : request.getResources()) {
			microphone |= PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource);
			camera |= PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(resource);
		}
		if (allowed(microphone, camera)) {
			request.grant(request.getResources());
		} else {
			Logger.w(TAG, "the page asked for " + (microphone ? "the microphone " : "") + (camera ? "the camera" : "") + " and was refused");
			request.deny();
		}
	}

	@Override
	public boolean onKeyDown(int keyCode, KeyEvent event) {
		if (keyCode == KeyEvent.KEYCODE_BACK) {
			onBackPressed();
			return true;
		}
		return super.onKeyDown(keyCode, event);
	}

	@Override
	public void onBackPressed() {
		Logger.i(TAG, "back in the call page: loaded=" + loaded + ", pip=" + pip + ", closing=" + closing);
		if (closing) {
			return;
		}
		if (!loaded || webView == null) {
			finish();
			return;
		}

		final boolean[] resolved = {false};
		webView.evaluateJavascript("window.controls&&window.controls.canEnterPip?window.controls.canEnterPip():true", answer -> {
			if (closing) {
				return;
			}
			resolved[0] = true;
			if ("false".equals(answer)) {
				closing = true;
				Logger.i(TAG, "leaving the lobby: the page closes");
				finish();
				return;
			}
			webView.evaluateJavascript("window.controls&&window.controls.enablePip&&window.controls.enablePip()", null);
			boolean entered = enterPictureInPictureMode(pipParams());
			Logger.i(TAG, entered ? "the call is minimized into picture-in-picture" : "picture-in-picture was refused");
			if (!entered) {
				webView.evaluateJavascript("window.controls&&window.controls.disablePip&&window.controls.disablePip()", null);
				leave();
			}
		});

		MAIN.postDelayed(() -> {
			if (!resolved[0] && !closing) {
				Logger.w(TAG, "the page did not answer whether it can minimize; leaving");
				leave();
			}
		}, 3000);
	}

	private void leave() {
		if (closing) {
			return;
		}
		closing = true;
		host.hangup();
		Calls.pageClosed(this, roomId, joined);
		Logger.i(TAG, "leaving the call: the page is asked to hang up");
		MAIN.postDelayed(finishSoon, 2000);
	}

	private boolean enterPip() {
		if (pip || webView == null || !getPackageManager().hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)) {
			return false;
		}
		webView.evaluateJavascript("window.controls&&window.controls.canEnterPip?window.controls.canEnterPip():true", answer -> {
			if (!"false".equals(answer)) {
				webView.evaluateJavascript("window.controls&&window.controls.enablePip&&window.controls.enablePip()", null);
				boolean entered = enterPictureInPictureMode(pipParams());
				Logger.i(TAG, entered ? "the call is minimized into picture-in-picture" : "picture-in-picture was refused");
				if (!entered) {
					webView.evaluateJavascript("window.controls&&window.controls.disablePip&&window.controls.disablePip()", null);
				}
			}
		});
		return true;
	}

	private PictureInPictureParams pipParams() {
		PictureInPictureParams.Builder builder = new PictureInPictureParams.Builder().setAspectRatio(aspect);

		return builder.build();
	}

	@Override
	public void onUserLeaveHint() {
		super.onUserLeaveHint();
		if (loaded && !closing) {
			enterPip();
		}
	}

	@Override
	public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
		super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
		pip = isInPictureInPictureMode;
		if (pip) {
			Logger.i(TAG, "in picture-in-picture");
			return;
		}
		Logger.i(TAG, "back from picture-in-picture" + (started ? "" : " - the window was closed"));
		if (webView != null) {
			webView.evaluateJavascript("window.controls&&window.controls.disablePip&&window.controls.disablePip()", null);
		}
		if (!started) {
			closing = true;
			finish();
		}
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);
		if (intent != null && intent.getBooleanExtra(EXTRA_HANGUP, false)) {
			Logger.i(TAG, "the call is ended from the banner");
			leave();
		}
	}

	@Override
	protected void onStart() {
		super.onStart();
		started = true;
	}

	@Override
	protected void onStop() {
		started = false;
		super.onStop();
	}

	private final class PipBridge {
		@JavascriptInterface
	public void setPipOrientation(String orientation) {
			runOnUiThread(() -> {
				Rational wanted = "landscape".equals(orientation) ? new Rational(4, 3) : "portrait".equals(orientation) ? new Rational(3, 4) : null;
				if (wanted != null && !wanted.equals(aspect)) {
					aspect = wanted;
					if (pip) {
						setPictureInPictureParams(pipParams());
					}
				}
			});
		}
	}

	@Override
	protected void onDestroy() {
		Calls.pageClosed(this, roomId, joined);
		consumeCallNotifications();
		if (backCallback != null && Build.VERSION.SDK_INT >= 33) {
			getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backCallback);
			backCallback = null;
		}
		removeOwnMembership();
		MAIN.removeCallbacks(giveUp);
		MAIN.removeCallbacks(finishSoon);
		MAIN.removeCallbacks(readyAgain);
		MAIN.removeCallbacks(othersCheck);
		MAIN.removeCallbacks(mediaGone);
		if (worker != null) {
			worker.shutdownNow();
		}
		if (webView != null) {
			webView.loadUrl("about:blank");
			webView.destroy();
			webView = null;
		}
		if (audio != null) {
			audio.setMode(AudioManager.MODE_NORMAL);
		}
		CallService.stop(this);
		super.onDestroy();
	}

	private void consumeCallNotifications() {
		if (container != null) {
			Calls.consumeCallNotifications(container, roomId);
		}
	}

	private void removeOwnMembership() {
		boolean ahead = Calls.sentAhead(roomId);
		if (host == null || (!host.negotiated() && !ahead) || container == null || container.sessions().get() == null) {
			return;
		}
		String self = container.sessions().get().userId();
		String device = container.sessions().get().deviceId();
		container.executors().network.execute(() -> {
			try {
				List<EventEntity> events = container.executors().db.submit(() -> container.database().events().stateEvents(roomId)).get();
				Map<String, EventEntity> latest = new LinkedHashMap<>();
				for (EventEntity event : events) {
					if (!event.redacted && Rtc.MEMBER.equals(event.type) && event.stateKey != null) {
						latest.put(event.stateKey, event);
					}
				}
				for (EventEntity event : latest.values()) {
					if (Rtc.own(event.stateKey, self, device) && Rtc.joined(Json.parse(event.content).asObject())) {
						container.api().put("/_matrix/client/v3/rooms/" + Forms.encodeComponent(roomId) + "/state/" + Forms.encodeComponent(Rtc.MEMBER) + "/"
								+ Forms.encodeComponent(event.stateKey), Json.object());
						Logger.i(TAG, "the membership " + event.stateKey + " left behind by the call page is removed");
					}
				}
			} catch (Exception e) {
				Logger.w(TAG, "a membership left behind by the call page could not be removed", e);
			}
		});
	}

	private final class Bridge {
		@JavascriptInterface
		public void postMessage(String json) {
			if (host != null && json != null) {
				host.receive(json);
			}
		}

		@JavascriptInterface
		public void onBackPressed() {
			runOnUiThread(CallActivity.this::onBackPressed);
		}
	}

	private final class PageSink implements WidgetApiHost.Sink {
		@Override
		public void post(String json) {
			runOnUiThread(() -> {
				if (webView != null) {
					webView.evaluateJavascript("window.postMessage(" + json + ", '*')", null);
				}
			});
		}

		@Override
		public void close() {
			Logger.i(TAG, "the page closed the call");
			runOnUiThread(() -> {
				closing = true;
				Calls.pageClosed(CallActivity.this, roomId, joined);
				finish();
			});
		}

		@Override
		public void refused(String action, String type, String message) {
			if (type == null || !(type.endsWith("call.member") || type.endsWith("call.intent"))) {
				return;
			}
			long now = System.currentTimeMillis();
			if (now - lastRefusalToast < 10000) {
				return;
			}
			lastRefusalToast = now;
			Logger.i(TAG, "said to the owner: no right to join calls here (" + message + ")");
			runOnUiThread(() -> Toast.makeText(CallActivity.this, getString(R.string.call_join_forbidden) + (message == null ? "" : "\n" + message), Toast.LENGTH_LONG).show());
		}

		@Override
		public void log(String line) {
			if (line.startsWith("page: TIP") || pageNoise(line)) {
				Logger.d(TAG, line);
			} else {
				Logger.i(TAG, line);
			}
		}

		@Override
		public void event(String action) {
			Logger.i(TAG, "page: " + action);
			if ("content_loaded".equals(action)) {
				loaded = true;
				MAIN.removeCallbacks(giveUp);
				MAIN.postDelayed(readyAgain, 3000);
				runOnUiThread(() -> progress.setVisibility(android.view.View.GONE));
			}
			if ("negotiated".equals(action)) {
				pushState();
			}
		}
	}

	private final class MatrixSide implements WidgetApiHost.Bridge {
		private ApiClient api() {
			ApiClient client = container.api();
			if (client == null) {
				throw new IllegalStateException("signed out");
			}
			return client;
		}

		@Override
		public JsonObject sendEvent(String type, JsonObject content, String stateKey, Long delayMs, Long stickyMs) throws IOException {
			ApiClient api = api();

			boolean sticky = stickyMs != null && stateKey == null;
			String sentType = type;
			JsonObject body = content;
			if (stateKey == null) {
				JsonObject encrypted;
				try {
					encrypted = container.cryptoSync().encryptForRoom(roomId, type, content);
				} catch (Exception e) {
					encrypted = null;
					Logger.w(TAG, "the page's " + type + " goes unencrypted", e);
				}
				if (encrypted != null) {
					sentType = "m.room.encrypted";
					body = encrypted;
				}
			}
			String txn = UUID.randomUUID().toString();
			JsonObject response;
			if (delayMs != null) {
				JsonObject request = Json.object().put("delay_ms", delayMs).put("content", body);
				if (stateKey != null) {
					request.put("state_key", stateKey);
				}
				if (sticky) {
					request.put("org.matrix.msc4354.sticky_duration_ms", stickyMs);
				}
				try {
					try {
						response = api.put("/_matrix/client/unstable/org.matrix.msc4140/rooms/" + Forms.encodeComponent(roomId) + "/delayed_event/"
								+ Forms.encodeComponent(sentType) + "/" + Forms.encodeComponent(txn), request).asObject();
					} catch (ApiException e) {
						if (!"M_UNRECOGNIZED".equals(e.errcode)) {
							throw e;
						}
						Logger.i(TAG, "the server does not know the delayed event endpoint: the delay goes as a query parameter");
						response = api.put(regularPath(sentType, stateKey, txn) + "?org.matrix.msc4140.delay=" + delayMs + (sticky ? "&org.matrix.msc4354.sticky_duration_ms=" + stickyMs : ""), body).asObject();
					}
				} catch (ApiException e) {
					throw e;
				}
			} else {
				response = api.put(regularPath(sentType, stateKey, txn) + (sticky ? "?org.matrix.msc4354.sticky_duration_ms=" + stickyMs : ""), body).asObject();
			}
			Logger.i(TAG, "the page sent " + (stateKey != null ? "the state event " : "") + type + (stateKey == null && !sentType.equals(type) ? " (encrypted)" : "")
					+ (delayMs != null ? " delayed by " + delayMs + " ms" : "") + (sticky ? " sticky for " + stickyMs + " ms" : "")
					+ (response.has("delay_id") ? " (delay " + response.stringOr("delay_id", "") + ")" : ""));
			if (Rtc.MEMBER.equals(type) && Rtc.joined(content)) {
				joined = true;
			}
			JsonObject answer = Json.object().put("room_id", roomId);
			if (response.has("event_id")) {
				answer.put("event_id", response.stringOr("event_id", ""));
			}
			if (response.has("delay_id")) {
				answer.put("delay_id", response.stringOr("delay_id", ""));
			}
			return answer;
		}

		private String regularPath(String type, String stateKey, String txn) {
			return stateKey != null
					? "/_matrix/client/v3/rooms/" + Forms.encodeComponent(roomId) + "/state/" + Forms.encodeComponent(type) + "/" + Forms.encodeComponent(stateKey)
					: "/_matrix/client/v3/rooms/" + Forms.encodeComponent(roomId) + "/send/" + Forms.encodeComponent(type) + "/" + Forms.encodeComponent(txn);
		}

		@Override
		public JsonArray readEvents(String type) throws Exception {
			List<EventEntity> events = container.executors().db.submit(() -> container.database().events().stateEvents(roomId)).get();
			Map<String, EventEntity> latest = new LinkedHashMap<>();
			for (EventEntity event : events) {
				if (!event.redacted && event.stateKey != null) {
					latest.put(event.type + "\u0000" + event.stateKey, event);
				}
			}
			JsonArray out = Json.array();
			for (EventEntity event : latest.values()) {
				if (!"*".equals(type) && !type.equals(event.type)) {
					continue;
				}
				if (EventEntity.locked(event.decryptionStatus)) {
					continue;
				}
				JsonObject item = item(event);
				if (item != null) {
					out.add(item);
				}
			}
			Logger.i(TAG, "the page read " + out.size() + " state event(s) of the room" + ("*".equals(type) ? "" : " of the type " + type));
			return out;
		}

		@Override
		public void sendToDevice(String type, boolean encrypted, JsonObject messages) throws IOException {
			if (encrypted) {
				Map<String, List<String>> devices = new LinkedHashMap<>();
				JsonObject content = Json.object();
				for (String user : messages.keys()) {
					JsonObject ofUser = messages.objectOr(user, Json.object());
					devices.put(user, new ArrayList<>(ofUser.keys()));
					if (content.size() == 0) {
						for (String device : ofUser.keys()) {
							content = ofUser.objectOr(device, Json.object());
						}
					}
				}
				int sent = container.crypto().sendOlmToDevice(devices, type, content);
				Logger.i(TAG, "the page sent a to-device event " + type + ", Olm-encrypted for " + sent + " device(s) of " + devices.size() + " user(s)"
						+ (sent == 0 ? " - NONE: no device of theirs known with a one-time key" : ""));
				return;
			}
			new KeysApi(api()).sendToDevice(type, UUID.randomUUID().toString(), messages);
			Logger.i(TAG, "the page sent a to-device event " + type);
		}

		@Override
		public JsonObject openIdToken() throws IOException {
			if (openId != null && System.currentTimeMillis() - openIdAt < 4 * 60_000L) {
				return openId;
			}
			openId = api().post("/_matrix/client/v3/user/" + Forms.encodeComponent(container.sessions().get().userId()) + "/openid/request_token", Json.object()).asObject();
			openIdAt = System.currentTimeMillis();
			Logger.i(TAG, "an OpenID token for the call page: " + openId.longOr("expires_in", 0L) + " s, server " + openId.stringOr("matrix_server_name", ""));
			return openId;
		}

		@Override
		public JsonArray rtcTransports() throws IOException {
			long waitStarted = System.currentTimeMillis();
			while (Calls.keysExpected(roomId) && System.currentTimeMillis() - waitStarted < KEYS_WAIT_MS) {
				try {
					Thread.sleep(100);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				}
			}
			if (System.currentTimeMillis() - waitStarted >= 200) {
				Logger.i(TAG, "the transports answer waited " + (System.currentTimeMillis() - waitStarted) + " ms for a key that went ahead"
							+ (Calls.keysExpected(roomId) ? " - none came" : " - it came"));
			}

			String[][] sources = {{"/_matrix/client/v1/rtc/transports", "transports", "rtc_transports"},
				{"/_matrix/client/unstable/org.matrix.msc4143/rtc/transports", "rtc_transports", "transports"}};
			for (String[] source : sources) {
				try {
					JsonObject response = api().get(source[0]).asObject();
					JsonArray transports = transportsOf(response, source[1], source[2]);
					if (transports != null) {
						Logger.i(TAG, transports.size() + " MatrixRTC transport(s) of the homeserver (" + source[0] + ")");
						if (transports.size() > 0) {
							return transports;
						}
					} else {
						Logger.i(TAG, "no transports list in the answer of " + source[0] + ": " + response.keys());
					}
				} catch (ApiException e) {
					Logger.i(TAG, "no transports at " + source[0] + ": " + e.describe());
				}
			}
			String userId = container.sessions().get().userId();
			String domain = userId.substring(userId.indexOf(':') + 1);
			try {
				HttpResponse response = container.http().get("https://" + domain + "/.well-known/matrix/client", Map.of(), 3);
				JsonArray foci = response.isSuccessful() ? transportsOf(Json.parse(response.body()).asObject(), "org.matrix.msc4143.rtc_foci", "rtc_foci") : null;
				Logger.i(TAG, (foci == null ? "no" : String.valueOf(foci.size())) + " MatrixRTC transport(s) in the well-known of " + domain + " (HTTP " + response.code() + ")");
				return foci == null ? Json.array() : foci;
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the well-known of " + domain + " could not be read", e);
				return Json.array();
			}
		}

		private static JsonArray transportsOf(JsonObject response, String first, String second) {
			JsonArray transports = response.arrayOr(first, null);
			return transports != null ? transports : response.arrayOr(second, null);
		}

		@Override
		public String livekitToken(String serverName, String url, String callRoom, String slotId, String memberId) throws IOException {
			JsonObject token = openIdToken();
			if (!serverName.isEmpty() && !serverName.equals(token.stringOr("matrix_server_name", ""))) {
				throw new IllegalStateException("the SFU serves another homeserver (" + serverName + ")");
			}
			HttpResponse response = container.http().post(url, Map.of("Authorization", "Bearer " + token.stringOr("access_token", "")),
					Json.object().put("room", callRoom));
			if (!response.isSuccessful()) {
				throw new IOException("the SFU's authorization service answered " + response.code() + ": " + shorten(response.body()));
			}
			JsonObject body;
			try {
				body = Json.parse(response.body()).asObject();
			} catch (RuntimeException e) {
				throw new IOException("the SFU's authorization service answered " + response.code() + " without JSON");
			}
			Logger.i(TAG, "a LiveKit token from " + url + " for the room " + Calls.roomId(callRoom) + ": " + body.keys());
			return body.stringOr("jwt", "");
		}

		@Override
		public void updateDelayedEvent(String delayId, String action) throws IOException {
			try {
				api().post("/_matrix/client/unstable/org.matrix.msc4140/delayed_events/" + Forms.encodeComponent(delayId) + "/" + action, Json.object());
			} catch (ApiException e) {
				if (!"M_UNRECOGNIZED".equals(e.errcode)) {
					throw e;
				}
				api().post("/_matrix/client/unstable/org.matrix.msc4140/delayed_events/" + Forms.encodeComponent(delayId), Json.object().put("action", action));
			}
			Logger.i(TAG, "the delayed event " + delayId + ": " + action);
		}
	}

	private static String shorten(String text) {
		if (text == null) {
			return "";
		}
		String one = text.replace('\n', ' ');
		return one.length() > 300 ? one.substring(0, 300) + "…" : one;
	}
}
