package ru.rezvorck.valence.ui.security;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.crypto.CryptoStore;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.DevicesApi;
import ru.rezvorck.valence.net.ApiException;
import ru.rezvorck.valence.sync.SyncEngine;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.Logger;

public class DevicesActivity extends BaseActivity {
	private static final String TAG = "Verify";

	private AppContainer container;
	private LinearLayout list;
	private TextView note;
	private View progress;
	private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
	private CryptoStore.Device pendingDevice;
	private String pendingSession;
	private AlertDialog browserDialog;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		if (container.sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_devices);
		user = getIntent().getStringExtra(EXTRA_USER);
		String name = getIntent().getStringExtra(EXTRA_NAME);
		if (name != null) {
			android.widget.TextView title = findViewById(R.id.title);
			if (title != null) {
				title.setText(name);
			}
		}
		list = findViewById(R.id.device_list);
		note = findViewById(R.id.text_note);
		progress = findViewById(R.id.progress);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());

		DeviceVerification.push(this);
		load();
	}

	@Override
	protected void onDestroy() {
		main.removeCallbacksAndMessages(null);
		if (browserDialog != null) {
			browserDialog.dismiss();
		}
		DeviceVerification.pop(this);
		super.onDestroy();
	}

	private void load() {
		AppContainer dependencies = container;
		progress.setVisibility(View.VISIBLE);
		dependencies.executors().io.execute(() -> {
			List<CryptoStore.Device> devices = List.of();
			String self = "";
			String failure = null;
			boolean syncing = false;
			try {
				CryptoEngine crypto = dependencies.crypto();
				if (crypto != null) {
					self = crypto.deviceId();

					String owner = user == null ? crypto.userId() : user;
					devices = crypto.devicesOf(owner);

					crypto.onDeviceLists(List.of(owner), List.of());
					crypto.refreshOutdatedDeviceLists();
					devices = crypto.devicesOf(owner);
				}
				SyncEngine engine = dependencies.syncEngine();
				syncing = engine != null && engine.state.get() == SyncEngine.State.INITIAL;
				Logger.i(TAG, "devices of " + (user == null ? "ours" : user) + ": " + devices.size() + (syncing ? " (the initial sync still runs)" : ""));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the device list could not be read", e);
				failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			}
			List<CryptoStore.Device> found = devices;
			String mine = self;
			String error = failure;
			boolean initial = syncing;
			dependencies.executors().postToMain(() -> {
				if (isDestroyed()) {
					return;
				}
				progress.setVisibility(View.GONE);
				list.removeAllViews();
				for (CryptoStore.Device device : found) {
					list.addView(row(device, device.deviceId().equals(mine)));
				}
				if (found.isEmpty()) {
					note.setText(error != null ? error : getString(initial ? R.string.devices_none_syncing : R.string.devices_none));
					note.setVisibility(View.VISIBLE);
				} else {
					note.setVisibility(View.GONE);
				}
			});
		});
	}

	private View row(CryptoStore.Device device, boolean self) {
		boolean unnamed = device.displayName() == null || device.displayName().isEmpty();
		String name = unnamed ? getString(R.string.devices_unnamed) : device.displayName();
		LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.VERTICAL);
		int padding = Screens.dp(this, 16);
		row.setPadding(padding, padding, padding, padding);
		row.setBackgroundResource(R.drawable.bg_input);
		Screens.glassField(row, this);
		LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		margins.bottomMargin = Screens.dp(this, 10);
		row.setLayoutParams(margins);

		TextView title = new TextView(this);
		title.setText(name);
		title.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
		title.setTextColor(Screens.textColorPrimary(this));
		LinearLayout heading = new LinearLayout(this);
		heading.setOrientation(LinearLayout.HORIZONTAL);
		heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
		heading.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
		if (user == null) {
			heading.addView(action(device, self), new LinearLayout.LayoutParams(Screens.dp(this, 40), Screens.dp(this, 40)));
		}
		row.addView(heading);

		TextView detail = new TextView(this);
		detail.setText((unnamed ? device.deviceId() + " · " : "") + (self ? getString(R.string.device_self) : device.trusted() ? getString(R.string.device_verified) : getString(R.string.devices_tap_to_verify)));
		detail.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		detail.setTextColor(Screens.resolveColor(this, self || device.trusted() ? android.R.attr.colorAccent : android.R.attr.textColorSecondary));
		detail.setPadding(0, Screens.dp(this, 4), 0, 0);
		row.addView(detail);

		if (!self && !device.trusted()) {
			Screens.foregroundRipple(row);
			row.setOnClickListener(view -> start(device));
		}
		return row;
	}

	private android.widget.ImageButton action(CryptoStore.Device device, boolean self) {
		android.widget.ImageButton action = new android.widget.ImageButton(this);
		action.setImageResource(self ? R.drawable.ic_logout : R.drawable.ic_delete);
		action.setImageTintList(android.content.res.ColorStateList.valueOf(Screens.textColorSecondary(this)));
		TypedValue ripple = new TypedValue();
		getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
		action.setBackgroundResource(ripple.resourceId);
		action.setContentDescription(getString(self ? R.string.devices_sign_out_here : R.string.devices_delete));
		action.setOnClickListener(view -> {
			if (self) {
				confirmSignOut();
			} else {
				confirmDelete(device);
			}
		});
		return action;
	}

	private static String nameOf(CryptoStore.Device device) {
		return device.displayName() == null || device.displayName().isEmpty() ? device.deviceId() : device.displayName();
	}

	private void confirmDelete(CryptoStore.Device device) {
		Session current = container.sessions().get();
		if (current != null && (current.isOidc() || container.settings().authDelegated(current.homeserverUrl()))) {
			new AlertDialog.Builder(this)
					.setTitle(R.string.devices_delete)
					.setMessage(R.string.devices_delete_delegated)
					.setPositiveButton(R.string.devices_delete_open_account, (dialog, which) -> inAccount(device))
					.setNegativeButton(android.R.string.cancel, null)
					.show();
			return;
		}
		new AlertDialog.Builder(this)
				.setMessage(getString(R.string.devices_delete_confirm, nameOf(device)))
				.setPositiveButton(R.string.devices_delete, (dialog, which) -> delete(device, null))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void inAccount(CryptoStore.Device device) {
		Logger.i(TAG, "the server delegates auth: device " + device.deviceId() + " is deleted on the account page");
		Screens.openAccountManagement(this, container, "org.matrix.device_delete", device.deviceId());
	}

	private void confirmSignOut() {
		Session session = container.sessions().get();
		new AlertDialog.Builder(this)
				.setMessage(getString(R.string.sign_out_confirm, session != null ? session.userId() : ""))
				.setPositiveButton(R.string.action_sign_out, (dialog, which) -> Screens.signOut(this, container, this::finish))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void delete(CryptoStore.Device device, JsonObject auth) {
		AppContainer dependencies = container;
		progress.setVisibility(View.VISIBLE);
		dependencies.executors().network.execute(() -> {
			JsonObject challenge = null;
			String failure = null;
			boolean delegated = false;
			try {
				new DevicesApi(dependencies.api()).delete(device.deviceId(), auth);
				Logger.i(TAG, "device " + device.deviceId() + " is deleted");
			} catch (ApiException e) {
				if (e.status == 401 && e.body != null && e.body.isObject() && e.body.asObject().has("flows")) {
					challenge = e.body.asObject();
				} else if (e.status == 404 && "M_UNRECOGNIZED".equals(e.errcode)) {
					delegated = true;
					container.settings().setAuthDelegated(dependencies.sessions().get() == null ? "" : dependencies.sessions().get().homeserverUrl(), true);
				} else {
					failure = e.describe();
				}
			} catch (IOException e) {
				failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			}
			JsonObject asked = challenge;
			String message = failure;
			boolean elsewhere = delegated;
			dependencies.executors().postToMain(() -> {
				progress.setVisibility(View.GONE);
				if (isFinishing() || isDestroyed()) {
					return;
				}
				if (elsewhere) {
					Toast.makeText(this, R.string.devices_delete_delegated_toast, Toast.LENGTH_LONG).show();
					inAccount(device);
				} else if (message != null) {
					Toast.makeText(this, getString(R.string.devices_delete_failed, message), Toast.LENGTH_LONG).show();
				} else if (asked != null) {
					askAuth(device, asked, auth != null);
				} else {
					Toast.makeText(this, R.string.devices_deleted, Toast.LENGTH_SHORT).show();
					load();
				}
			});
		});
	}

	private static List<String> stagesOf(JsonObject challenge) {
		List<String> stages = new ArrayList<>();
		JsonArray flows = challenge.arrayOr("flows", Json.array());
		if (!flows.values().isEmpty()) {
			for (Json stage : flows.values().get(0).asObject().arrayOr("stages", Json.array()).values()) {
				if (stage.isString()) {
					stages.add(stage.asString());
				}
			}
		}
		return stages;
	}

	private void askAuth(CryptoStore.Device device, JsonObject challenge, boolean retried) {
		String session = challenge.stringOr("session", null);
		List<String> stages = stagesOf(challenge);
		if (session == null || stages.isEmpty()) {
			Toast.makeText(this, getString(R.string.devices_delete_failed, getString(R.string.devices_delete_noauth)), Toast.LENGTH_LONG).show();
			return;
		}
		Logger.i(TAG, "the deletion of device " + device.deviceId() + " needs an interactive auth: " + stages);
		if (stages.contains("m.login.password")) {
			askPassword(device, session, retried ? getString(R.string.devices_delete_password_wrong) : null);
		} else if (stages.contains("m.login.dummy")) {
			delete(device, Json.object().put("type", "m.login.dummy").put("session", session));
		} else {
			openBrowser(device, session, stages.get(0));
		}
	}

	private void askPassword(CryptoStore.Device device, String session, String wrong) {
		android.widget.EditText password = Screens.formField(this, false);
		password.setHint(R.string.devices_delete_password_hint);
		password.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
		password.setOnEditorActionListener((view, actionId, event) -> {
			if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
				passwordDelete(device, session, password.getText().toString());
				return true;
			}
			return false;
		});
		new AlertDialog.Builder(this)
				.setTitle(R.string.devices_delete_password_title)
				.setMessage(wrong != null ? wrong : getString(R.string.devices_delete_password_help))
				.setView(Screens.dialogFields(this, password))
				.setPositiveButton(R.string.devices_delete, (dialog, which) -> passwordDelete(device, session, password.getText().toString()))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		password.requestFocus();
		password.post(() -> ((android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(password, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT));
	}

	private void passwordDelete(CryptoStore.Device device, String session, String password) {
		Session current = container.sessions().get();
		delete(device, Json.object().put("type", "m.login.password").put("session", session)
				.put("identifier", Json.object().put("type", "m.id.user").put("user", current == null ? "" : current.userId()))
				.put("password", password));
	}

	private void openBrowser(CryptoStore.Device device, String session, String stage) {
		Session current = container.sessions().get();
		String url = DevicesApi.redirect(current == null ? "" : current.homeserverUrl(), session, stage);
		try {
			startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)));
		} catch (android.content.ActivityNotFoundException e) {
			Toast.makeText(this, getString(R.string.devices_delete_failed, e.getClass().getSimpleName()), Toast.LENGTH_LONG).show();
			return;
		}
		pendingDevice = device;
		pendingSession = session;
		Logger.i(TAG, "the interactive auth is opened in the browser: stage " + stage);
		if (browserDialog != null) {
			browserDialog.dismiss();
		}
		browserDialog = new AlertDialog.Builder(this)
				.setMessage(R.string.devices_delete_browser)
				.setNegativeButton(android.R.string.cancel, (dialog, which) -> {
					pendingDevice = null;
					pendingSession = null;
				})
				.show();
		poll();
	}

	private void poll() {
		String session = pendingSession;
		if (session == null || isFinishing() || isDestroyed()) {
			return;
		}
		AppContainer dependencies = container;
		dependencies.executors().network.execute(() -> {
			boolean completed = false;
			try {
					completed = new DevicesApi(dependencies.api()).session(session).boolOr("completed", false);
				} catch (IOException e) {
				Logger.w(TAG, "the interactive auth session could not be asked", e);
				}
			boolean done = completed;
			dependencies.executors().postToMain(() -> {
				if (pendingSession == null || !pendingSession.equals(session)) {
					return;
				}
				if (!done) {
					main.postDelayed(this::poll, 2000);
					return;
				}
				CryptoStore.Device device = pendingDevice;
				pendingDevice = null;
				pendingSession = null;
				if (browserDialog != null) {
					browserDialog.dismiss();
				}
				Logger.i(TAG, "the interactive auth is completed in the browser");
				delete(device, Json.object().put("session", session));
			});
		});
	}

	public static android.content.Intent forUser(android.content.Context context, String userId, String name) {
		return new android.content.Intent(context, DevicesActivity.class).putExtra(EXTRA_USER, userId).putExtra(EXTRA_NAME, name);
	}

	private static final String EXTRA_USER = "user";
	private static final String EXTRA_NAME = "name";
	private String user;

	private void start(CryptoStore.Device device) {
		if (user != null) {
			String other = user;
			Logger.i(TAG, "device picked: " + other + "/" + device.deviceId());
			AppContainer dependencies = container;
			dependencies.executors().io.execute(() -> {
				try {
					Logger.i(TAG, "starting the verification with " + other + "/" + device.deviceId());
					dependencies.crypto().startVerification(other, device.deviceId());
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "verification could not start", e);
					String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
					dependencies.executors().postToMain(() -> android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show());
				}
			});
			return;
		}
		Logger.i(TAG, "device picked: " + device.deviceId());
		AppContainer dependencies = container;
		dependencies.executors().io.execute(() -> {
			try {
				Logger.i(TAG, "starting the verification with " + device.deviceId());
				dependencies.crypto().startVerification(device.deviceId());
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "verification could not start", e);
				String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
				dependencies.executors().postToMain(() -> Toast.makeText(this, message, Toast.LENGTH_LONG).show());
			}
		});
	}
}
