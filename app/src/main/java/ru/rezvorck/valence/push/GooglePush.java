package ru.rezvorck.valence.push;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;

import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.messaging.FirebaseMessaging;

import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.util.Logger;

public final class GooglePush {
	public static final String PROVIDER = "google";

	public static final String APP_ID = "ru.rezvorck.valence.fcm";

	public static final String GATEWAY = "https://valence.rezvorck.ru/_matrix/push/v1/notify";
	public static final String SECRET = "5f4622135ee88df56b850091005d7a9a";
	private static final String TAG = "Push";

	private GooglePush() {}

	public static boolean configured(Context context) {
		return !value(context, "firebase_app_id").isEmpty() && !value(context, "firebase_api_key").isEmpty()
				&& !value(context, "firebase_project_id").isEmpty() && !value(context, "firebase_sender_id").isEmpty();
	}

	public static boolean available(Context context) {
		if (!configured(context)) {
			return false;
		}
		try {
			return com.google.android.gms.common.GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(context) == com.google.android.gms.common.ConnectionResult.SUCCESS;
		} catch (RuntimeException e) {
			return false;
		}
	}

	private static String value(Context context, String name) {
		try {
			ApplicationInfo app = context.getPackageManager().getApplicationInfo(context.getPackageName(), PackageManager.GET_META_DATA);
			Bundle meta = app.metaData;
			Object value = meta == null ? null : meta.get(name);
			return value == null ? "" : value.toString();
		} catch (PackageManager.NameNotFoundException e) {
			return "";
		}
	}

	public static void start(AppContainer container) {
		Context context = ValenceApp.context();
		if (!available(context)) {
			Logger.w(TAG, "Google push is not available on this device");
			return;
		}
		if (FirebaseApp.getApps(context).isEmpty()) {
			FirebaseOptions options = new FirebaseOptions.Builder()
					.setApplicationId(value(context, "firebase_app_id"))
					.setApiKey(value(context, "firebase_api_key"))
					.setProjectId(value(context, "firebase_project_id"))
					.setGcmSenderId(value(context, "firebase_sender_id"))
					.build();
			FirebaseApp.initializeApp(context, options);
			Logger.i(TAG, "Google push: Firebase is set up from the manifest");
		}
		AppContainer c = container;
		FirebaseMessaging.getInstance().getToken().addOnSuccessListener(token -> {
			Logger.i(TAG, "Google push: the device token is here (" + token.length() + " chars)");
			Pushers.registerGoogle(c, token, () -> {});
		}).addOnFailureListener(e -> Logger.w(TAG, "Google push: no device token", e));
	}

	public static void forgetToken() {
		Context context = ValenceApp.context();
		if (!FirebaseApp.getApps(context).isEmpty()) {
			FirebaseMessaging.getInstance().deleteToken();
			Logger.i(TAG, "Google push: the device token is given up");
		}
	}
}
