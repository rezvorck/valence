package ru.rezvorck.valence.ui.login;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.AuthenticationApi;
import ru.rezvorck.valence.matrix.auth.OidcApi;
import ru.rezvorck.valence.matrix.auth.OidcClient;
import ru.rezvorck.valence.matrix.auth.OidcProvider;
import ru.rezvorck.valence.matrix.auth.OidcTokens;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.net.Homeserver;
import ru.rezvorck.valence.net.InsecureServerException;
import ru.rezvorck.valence.net.NotHomeserverException;
import ru.rezvorck.valence.net.ServerName;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.LogActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.Router;
import ru.rezvorck.valence.util.Forms;
import ru.rezvorck.valence.util.Pkce;

public class LoginActivity extends BaseActivity {
	private static final String STATE_HOST = "host";
	private static final String STATE_BASE_URL = "baseUrl";
	private static final String STATE_ISSUER = "issuer";
	private static final String LOGIN_PASSWORD = "m.login.password";
	private static final String LOGIN_SSO = "m.login.sso";
	private static final String SSO_PATH = "/sso";
	private static final int VERSION_TAPS = 5;

	private EditText inputServer;
	private EditText inputUser;
	private EditText inputPassword;
	private View sectionServer;
	private View sectionCredentials;

	private View sectionMethods;
	private View buttonMethodPassword;
	private View buttonRegister;
	private View buttonOtherMethod;

	private String registerUrl;
	private boolean methodBrowser;
	private boolean methodPassword;
	private boolean methodRegister;
	private View sectionPassword;
	private View progress;
	private TextView errorServer;
	private TextView errorLogin;
	private TextView errorOidc;
	private TextView textServer;
	private TextView textOidcHelp;
	private Button buttonServer;
	private Button buttonLogin;
	private Button buttonChangeServer;
	private Button buttonOidc;

	private Homeserver homeserver;
	private boolean busy;
	private boolean destroyed;

	private int versionTaps;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (container().sessions().isLoggedIn()) {
			Router.home(this);
			finish();
			return;
		}
		setContentView(R.layout.activity_login);
		bindViews();

		inputServer.setText(container().settings().lastHomeserver());
		inputServer.setOnEditorActionListener((view, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				onContinue();
				return true;
			}
			return false;
		});
		buttonServer.setOnClickListener(view -> onContinue());
		buttonChangeServer.setOnClickListener(view -> showServerStep());
		buttonLogin.setOnClickListener(view -> onLogin());
		buttonOidc.setOnClickListener(view -> onBrowserLogin());
		buttonMethodPassword.setOnClickListener(view -> showPassword());
		buttonOtherMethod.setOnClickListener(view -> showMethods());
		buttonRegister.setOnClickListener(view -> onRegister());
		inputPassword.setOnEditorActionListener((view, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				onLogin();
				return true;
			}
			return false;
		});

		if (savedInstanceState != null) {
			String host = savedInstanceState.getString(STATE_HOST);
			String baseUrl = savedInstanceState.getString(STATE_BASE_URL);
			String issuer = savedInstanceState.getString(STATE_ISSUER);
			if (host != null && baseUrl != null) {
				showCredentials(new Homeserver(host, baseUrl, issuer));
			}
		}
		Intent intent = getIntent();
		if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
			onRedirect(intent.getData());
		}
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);
		if (intent.getData() != null) {
			onRedirect(intent.getData());
		}
	}

	private void bindViews() {
		inputServer = findViewById(R.id.input_server);
		inputUser = findViewById(R.id.input_user);
		inputPassword = findViewById(R.id.input_password);

		for (EditText field : new EditText[] {inputServer, inputUser, inputPassword}) {
			Screens.glassField(field, this);
		}
		sectionServer = findViewById(R.id.section_server);
		sectionCredentials = findViewById(R.id.section_credentials);
		sectionMethods = findViewById(R.id.section_methods);
		buttonMethodPassword = findViewById(R.id.button_method_password);
		buttonRegister = findViewById(R.id.button_register);
		buttonOtherMethod = findViewById(R.id.button_other_method);
		sectionPassword = findViewById(R.id.section_password);
		progress = findViewById(R.id.progress);
		TextView version = findViewById(R.id.text_version);
		version.setText(container().versionName());
		version.setOnClickListener(view -> {
			if (++versionTaps >= VERSION_TAPS) {
				versionTaps = 0;
				startActivity(new Intent(this, LogActivity.class));
			}
		});
		errorServer = findViewById(R.id.error_server);
		errorLogin = findViewById(R.id.error_login);
		errorOidc = findViewById(R.id.error_oidc);
		textServer = findViewById(R.id.text_server);
		textOidcHelp = findViewById(R.id.text_method_help);
		buttonServer = findViewById(R.id.button_server);
		buttonLogin = findViewById(R.id.button_login);
		buttonChangeServer = findViewById(R.id.button_change_server);
		buttonOidc = findViewById(R.id.button_oidc);
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		if (homeserver != null) {
			outState.putString(STATE_HOST, homeserver.host());
			outState.putString(STATE_BASE_URL, homeserver.baseUrl());
			outState.putString(STATE_ISSUER, homeserver.authIssuer());
		}
	}

	@Override
	protected void onDestroy() {
		destroyed = true;
		super.onDestroy();
	}

	private void onContinue() {
		if (busy) {
			return;
		}
		String input = inputServer.getText().toString().trim();
		String host = ServerName.normalize(input);
		setBusy(true);
		setError(errorServer, null);
		container().executors().network.execute(() -> {
			Object outcome;
			try {
				outcome = container().discovery().resolve(input);
			} catch (IOException | RuntimeException e) {
				outcome = e;
			}
			Object result = outcome;
			container().executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				setBusy(false);
				if (result instanceof Homeserver server) {
					showCredentials(server);
				} else {
					showServerError(host, (Exception) result);
				}
			});
		});
	}

	private void showServerError(String host, Exception error) {
		if (error instanceof NotHomeserverException) {
			setError(errorServer, getString(R.string.login_error_not_homeserver, host));
		} else if (error instanceof InsecureServerException) {
			setError(errorServer, getString(R.string.login_error_insecure));
		} else if (error instanceof ApiException api) {
			setError(errorServer, getString(R.string.login_error_server, api.getMessage()));
		} else {
			setError(errorServer, getString(R.string.login_error_network, host));
		}
	}

	private void showCredentials(Homeserver server) {
		homeserver = server;
		methodBrowser = false;
		methodPassword = false;
		methodRegister = false;
		registerUrl = null;
		sectionServer.setVisibility(View.GONE);
		sectionCredentials.setVisibility(View.VISIBLE);
		textServer.setText(getString(R.string.login_server_in_use, ServerName.withoutScheme(server.baseUrl())));
		sectionMethods.setVisibility(View.GONE);
		sectionPassword.setVisibility(View.GONE);
		buttonOtherMethod.setVisibility(View.GONE);
		setError(errorLogin, null);
		setError(errorOidc, null);
		buttonLogin.setEnabled(true);
		boolean delegatedSso = false;

		if (server.authIssuer() != null) {
			methodBrowser = true;
			methodRegister = true;
			registerUrl = server.authIssuer().replaceAll("/+$", "") + "/account/register/";
			textOidcHelp.setText(getString(R.string.login_oidc_help, ServerName.withoutScheme(server.authIssuer())));
			showMethods();
			return;
		}
		container().executors().network.execute(() -> {
			List<AuthenticationApi.LoginFlow> flows;
			try {
					flows = container().auth().loginFlows(server);
			} catch (IOException | RuntimeException e) {
					flows = null;
			}
			List<AuthenticationApi.LoginFlow> types = flows;
			container().executors().postToMain(() -> {
				if (destroyed || homeserver != server) {
					return;
				}
				if (types == null) {
					methodPassword = true;
					showPassword();
					return;
				}
				methodBrowser = types.stream().anyMatch(flow -> LOGIN_SSO.equals(flow.type()));
				methodPassword = types.stream().anyMatch(flow -> LOGIN_PASSWORD.equals(flow.type()));
				textOidcHelp.setText(methodBrowser ? getString(R.string.login_sso_help) : "");
				boolean delegated = types.stream().anyMatch(flow -> LOGIN_SSO.equals(flow.type()) && flow.delegatedOidc());
				if (methodRegister || delegated) {
					checkRegistration(server, delegated);
				}
				if (!methodPassword && !methodBrowser) {
					setError(errorLogin, getString(R.string.login_error_no_password));
					buttonLogin.setEnabled(false);
					showPassword();
				} else if (methodPassword && !methodBrowser) {
					showPassword();
				} else {
					showMethods();
				}
			});
		});
	}

	private void checkRegistration(Homeserver server, boolean delegatedSso) {
		container().executors().network.execute(() -> {
			boolean open;
			String url = null;
			try {
				if (delegatedSso) {
					String origin = container().auth().ssoProviderOrigin(server, OidcApi.REDIRECT_URI + "sso?state=probe");
					open = origin != null;
					url = origin == null ? null : origin + "/account/register/";
				} else {
					open = container().auth().registrationAvailable(server);
				}
			} catch (IOException | RuntimeException e) {
				open = false;
			}
			boolean available = open;
			String page = url;
			container().executors().postToMain(() -> {
				if (destroyed || homeserver != server) {
					return;
				}
				methodRegister = available;
				if (available) {
					registerUrl = page;
				}
				if (sectionMethods.getVisibility() == View.VISIBLE) {
					renderMethods();
				} else {
					buttonOtherMethod.setVisibility(methodBrowser || methodRegister ? View.VISIBLE : View.GONE);
				}
			});
		});
	}

	private void showMethods() {
		renderMethods();
		sectionPassword.setVisibility(View.GONE);
		sectionMethods.setVisibility(View.VISIBLE);
	}

	private void renderMethods() {
		buttonOidc.setVisibility(methodBrowser ? View.VISIBLE : View.GONE);
		buttonMethodPassword.setVisibility(methodPassword ? View.VISIBLE : View.GONE);
		buttonRegister.setVisibility(showRegister() ? View.VISIBLE : View.GONE);
		textOidcHelp.setVisibility(methodBrowser ? View.VISIBLE : View.GONE);
	}

	private void showPassword() {
		sectionMethods.setVisibility(View.GONE);
		sectionPassword.setVisibility(View.VISIBLE);
		buttonOtherMethod.setVisibility(methodBrowser || showRegister() ? View.VISIBLE : View.GONE);
	}

	private boolean showRegister() {
		return methodRegister && !methodBrowser;
	}

	private void onRegister() {
		if (homeserver == null || busy) {
			return;
		}
		Toast.makeText(this, R.string.login_register_help, Toast.LENGTH_LONG).show();
		String url = registerUrl != null ? registerUrl : homeserver.url("/_matrix/static/client/register/");
		startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
	}

	private void showServerStep() {
		if (busy) {
			return;
		}
		homeserver = null;
		sectionCredentials.setVisibility(View.GONE);
		sectionMethods.setVisibility(View.GONE);
		sectionPassword.setVisibility(View.GONE);
		sectionServer.setVisibility(View.VISIBLE);
		setError(errorServer, null);
		setError(errorLogin, null);
		setError(errorOidc, null);
	}

	private void onLogin() {
		if (busy || homeserver == null) {
			return;
		}
		String user = inputUser.getText().toString().trim();
		String password = inputPassword.getText().toString();
		if (user.isEmpty() || password.isEmpty()) {
			setError(errorLogin, getString(R.string.login_error_empty));
			return;
		}
		Homeserver server = homeserver;
		String deviceName = getString(R.string.device_name, Build.MODEL);
		setBusy(true);
		setError(errorLogin, null);
		container().executors().network.execute(() -> {
			Object outcome;
			try {
				outcome = container().auth().loginWithPassword(server, user, password, deviceName);
			} catch (IOException | RuntimeException e) {
				outcome = e;
			}
			Object result = outcome;
			container().executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				setBusy(false);
				if (result instanceof AuthenticationApi.LoginResult login) {
					onLoggedIn(server, Session.password(server.baseUrl(), login.userId(), login.deviceId(), login.accessToken(), login.refreshToken(), login.expiresInMs(), login.logoutToken()));
				} else {
					showLoginError(server, (Exception) result);
				}
			});
		});
	}

	private void onLoggedIn(Homeserver server, Session session) {
		container().sessions().save(session);

		ru.rezvorck.valence.util.Logger.i("Session", "signed in: " + session.describe());
		container().settings().setLastHomeserver(server.host());
		container().signedIn();
		container().startSync();
		ru.rezvorck.valence.app.ValenceApp.startPush(this, container());
		Router.home(this);
	}

	private void showLoginError(Homeserver server, Exception error) {
		if (error instanceof ApiException api) {
			if (api.is(ApiException.M_FORBIDDEN)) {
				setError(errorLogin, getString(R.string.login_error_credentials));
			} else if (api.is(ApiException.M_USER_DEACTIVATED)) {
				setError(errorLogin, getString(R.string.login_error_deactivated));
			} else if (api.isRateLimited() && api.retryAfterMs >= 0) {
				setError(errorLogin, getString(R.string.login_error_rate_limited, (api.retryAfterMs + 999) / 1000));
			} else {
				setError(errorLogin, getString(R.string.login_error_server, api.getMessage()));
			}
		} else {
			setError(errorLogin, getString(R.string.login_error_network, server.host()));
		}
	}

	private void onBrowserLogin() {
		if (homeserver != null && homeserver.authIssuer() != null) {
			onOidc();
		} else {
			onSso();
		}
	}

	private void onOidc() {
		if (busy || homeserver == null || homeserver.authIssuer() == null) {
			return;
		}
		Homeserver server = homeserver;
		String issuer = server.authIssuer();
		setBusy(true);
		setError(errorOidc, null);
		container().executors().network.execute(() -> {
			String url;
			try {
				OidcProvider provider = container().oidc().discover(issuer);
				String clientId = container().oidcStore().clientId(issuer);
				if (clientId == null) {
					clientId = container().oidc().register(provider).clientId();
					container().oidcStore().saveClient(issuer, clientId);
				}
				String state = Pkce.generateState();
				String verifier = Pkce.generateVerifier();
				JsonObject pending = Json.object()
						.put("kind", "oidc")
						.put("host", server.host())
						.put("homeserverBaseUrl", server.baseUrl())
						.put("issuer", issuer)
						.put("authorizationEndpoint", provider.authorizationEndpoint())
						.put("tokenEndpoint", provider.tokenEndpoint())
						.put("clientId", clientId)
						.put("state", state)
						.put("verifier", verifier)
						.put("createdAt", System.currentTimeMillis());
				container().oidcStore().savePending(pending);
				url = container().oidc().authorizationUrl(provider, new OidcClient(clientId, OidcApi.REDIRECT_URI), state, verifier);
			} catch (IOException | RuntimeException e) {
				container().executors().postToMain(() -> {
					if (destroyed) {
						return;
					}
					setBusy(false);
					setError(errorOidc, getString(R.string.login_error_oidc, describe(e)));
				});
				return;
			}
			openBrowser(url);
		});
	}

	private void onSso() {
		if (busy || homeserver == null) {
			return;
		}
		Homeserver server = homeserver;
		String state = Pkce.generateState();
		String redirectUrl = OidcApi.REDIRECT_URI + "sso?state=" + state;
		container().oidcStore().savePending(Json.object()
				.put("kind", "sso")
				.put("host", server.host())
				.put("homeserverBaseUrl", server.baseUrl())
				.put("state", state)
				.put("createdAt", System.currentTimeMillis()));
		setError(errorOidc, null);
		textOidcHelp.setText(R.string.login_oidc_pending);
		openBrowser(server.url("/_matrix/client/v3/login/sso/redirect?" + Forms.encode(Forms.fields("redirectUrl", redirectUrl))));
	}

	private void openBrowser(String url) {
		container().executors().postToMain(() -> {
			if (destroyed) {
				return;
			}
			setBusy(false);
			try {
				startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
			} catch (ActivityNotFoundException noBrowser) {
				setError(errorOidc, getString(R.string.login_error_oidc, noBrowser.getClass().getSimpleName()));
			}
		});
	}

	private void onRedirect(Uri uri) {
		Map<String, String> query = Forms.parse(uri.getEncodedQuery());
		String state = query.get("state");
		JsonObject pending = container().oidcStore().pending();
		if (pending == null || state == null || !state.equals(pending.stringOr("state", ""))) {
			if (homeserver != null) {
				showCredentials(homeserver);
			}
			setError(errorOidc, getString(R.string.login_oidc_state_error));
			return;
		}
		boolean sso = SSO_PATH.equals(uri.getPath()) || "sso".equals(pending.stringOr("kind", ""));
		if (sso) {
			finishSso(pending, query.get("loginToken"));
		} else {
			finishOidc(pending, query);
		}
	}

	private void finishSso(JsonObject pending, String loginToken) {
		Homeserver server = new Homeserver(pending.string("host"), pending.string("homeserverBaseUrl"), null);
		showCredentials(server);
		if (loginToken == null) {
			container().oidcStore().clearPending();
			setError(errorOidc, getString(R.string.login_oidc_state_error));
			return;
		}
		setBusy(true);
		String deviceName = getString(R.string.device_name, Build.MODEL);
		container().executors().network.execute(() -> {
			Object outcome;
			try {
				AuthenticationApi.LoginResult login = container().auth().loginWithToken(server, loginToken, deviceName);
				outcome = Session.password(server.baseUrl(), login.userId(), login.deviceId(), login.accessToken(), login.refreshToken(), login.expiresInMs(), login.logoutToken());
			} catch (IOException | RuntimeException e) {
				outcome = e;
			}
			container().oidcStore().clearPending();
			Object result = outcome;
			container().executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				setBusy(false);
				if (result instanceof Session session) {
					onLoggedIn(server, session);
				} else {
					setError(errorOidc, getString(R.string.login_error_oidc, describe((Exception) result)));
				}
			});
		});
	}

	private void finishOidc(JsonObject pending, Map<String, String> query) {
		String issuer = pending.string("issuer");
		String code = query.get("code");
		String error = query.get("error");
		String responseIssuer = query.get("iss");
		if (error != null || code == null || (responseIssuer != null && !issuer.equals(responseIssuer))) {
			container().oidcStore().clearPending();
			if ("access_denied".equals(error)) {
				setError(errorOidc, getString(R.string.login_oidc_cancelled));
			} else if (error != null) {
				setError(errorOidc, getString(R.string.login_error_oidc, error));
			} else {
				setError(errorOidc, getString(R.string.login_oidc_state_error));
			}
			return;
		}
		Homeserver server = new Homeserver(pending.string("host"), pending.string("homeserverBaseUrl"), issuer);
		showCredentials(server);
		setBusy(true);
		setError(errorOidc, null);
		OidcProvider provider = new OidcProvider(issuer, pending.string("authorizationEndpoint"), pending.string("tokenEndpoint"), null, null, null, java.util.List.of());
		OidcClient client = new OidcClient(pending.string("clientId"), OidcApi.REDIRECT_URI);
		container().executors().network.execute(() -> {
			Object outcome;
			try {
				OidcTokens tokens = container().oidc().exchangeCode(provider, client, code, pending.string("verifier"));
				AuthenticationApi.WhoAmI who = container().auth().whoami(server.baseUrl(), tokens.accessToken());
				outcome = Session.oidc(server.baseUrl(), who.userId(), who.deviceId(), tokens.accessToken(), tokens.refreshToken(),
						issuer, provider.tokenEndpoint(), client.clientId(), tokens.expiresInMs(), tokens.logoutToken());
			} catch (IOException | RuntimeException e) {
				outcome = e;
			}
			container().oidcStore().clearPending();
			Object result = outcome;
			container().executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				setBusy(false);
				if (result instanceof Session session) {
					onLoggedIn(server, session);
				} else {
					setError(errorOidc, getString(R.string.login_error_oidc, describe((Exception) result)));
				}
			});
		});
	}

	private static String describe(Exception error) {
		if (error instanceof ApiException api) {
			return api.error != null ? api.error : api.getMessage();
		}
		String message = error.getMessage();
		return error.getClass().getSimpleName() + (message != null ? ": " + message : "");
	}

	private void setBusy(boolean value) {
		busy = value;
		progress.setVisibility(value ? View.VISIBLE : View.GONE);
		buttonServer.setEnabled(!value);
		buttonLogin.setEnabled(!value);
		buttonChangeServer.setEnabled(!value);
		buttonOidc.setEnabled(!value);
		buttonMethodPassword.setEnabled(!value);
		buttonRegister.setEnabled(!value);
		buttonOtherMethod.setEnabled(!value);
	}

	private static void setError(TextView view, String message) {
		view.setText(message == null ? "" : message);
		view.setVisibility(message == null ? View.GONE : View.VISIBLE);
	}
}
