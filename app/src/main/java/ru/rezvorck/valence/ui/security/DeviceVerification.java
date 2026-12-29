package ru.rezvorck.valence.ui.security;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.util.Logger;

public final class DeviceVerification {
	private static final String TAG = "Verify";

	private static VerificationActivity screen;

	private static CryptoEngine.VerificationEvent pending;

	private static CryptoEngine.VerificationEvent last;

	private static final List<Activity> flow = new ArrayList<>();
	private static boolean watching;

	private DeviceVerification() {}

	public static Intent devicesIntent(Context context) {
		return new Intent(context, DevicesActivity.class);
	}

	public static void watch(AppContainer container) {
		if (!watching) {
			watching = true;
			container.setVerificationListener(event -> container.executors().postToMain(() -> show(container, event)));
		}
		Logger.i(TAG, "watching verifications");
	}

	public static void push(Activity activity) {
		if (!flow.contains(activity)) {
			flow.add(activity);
		}
	}

	public static void pop(Activity activity) {
		flow.remove(activity);
	}

	public static void finishFlow() {
		for (Activity activity : new ArrayList<>(flow)) {
			if (!activity.isFinishing()) {
				activity.finish();
			}
		}
		flow.clear();
	}

	static CryptoEngine.VerificationEvent last() {
		return last;
	}

	static boolean isScreen(VerificationActivity activity) {
		return screen == activity;
	}

	private static void show(AppContainer container, CryptoEngine.VerificationEvent event) {
		last = event;
		Logger.i(TAG, "verification with " + event.otherDevice() + ": " + event.stage() + (event.reason() == null ? "" : " (" + event.reason() + ")"));
		if ("DONE".equals(event.stage())) {
			container.executors().io.execute(() -> container.cryptoSync().decryptPending());
		}
		VerificationActivity activity = screen;
		if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
			Activity host = BaseActivity.front();
			if ("CANCELLED".equals(event.stage())) {
				ru.rezvorck.valence.notification.Notifications.verificationAnswered(ru.rezvorck.valence.app.ValenceApp.context());
				return;
			}
			if (host == null) {
				pending = event;
				ru.rezvorck.valence.notification.Notifications.verificationRequest(ru.rezvorck.valence.app.ValenceApp.context());
				return;
			}
			pending = event;
			ru.rezvorck.valence.notification.Notifications.verificationAnswered(host);
			host.startActivity(VerificationActivity.intent(host));
			return;
		}
		activity.render(event);
	}

	static CryptoEngine.VerificationEvent takePending() {
		ru.rezvorck.valence.notification.Notifications.verificationAnswered(ru.rezvorck.valence.app.ValenceApp.context());
		CryptoEngine.VerificationEvent event = pending;
		pending = null;
		return event;
	}

	static void screen(VerificationActivity activity) {
		screen = activity;
	}
}
