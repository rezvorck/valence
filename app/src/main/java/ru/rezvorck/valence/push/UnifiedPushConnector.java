package ru.rezvorck.valence.push;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class UnifiedPushConnector {
	public static final String INSTANCE = "ru.rezvorck.valence.default";

	public static final String APP_ID = "ru.rezvorck.valence";
	public static final String ACTION_REGISTER = "org.unifiedpush.android.distributor.REGISTER";
	public static final String ACTION_UNREGISTER = "org.unifiedpush.android.distributor.UNREGISTER";
	public static final String ACTION_ACK = "org.unifiedpush.android.distributor.MESSAGE_ACK";
	public static final String ACTION_MESSAGE = "org.unifiedpush.android.connector.MESSAGE";
	public static final String ACTION_NEW_ENDPOINT = "org.unifiedpush.android.connector.NEW_ENDPOINT";
	public static final String ACTION_REGISTRATION_FAILED = "org.unifiedpush.android.connector.REGISTRATION_FAILED";
	public static final String ACTION_UNREGISTERED = "org.unifiedpush.android.connector.UNREGISTERED";
	public static final String EXTRA_TOKEN = "token";

	private UnifiedPushConnector() {}

	public static List<String> distributors(Context context) {
		Set<String> out = new LinkedHashSet<>();
		PackageManager packages = context.getPackageManager();
		Intent probe = new Intent(ACTION_REGISTER);
		for (ResolveInfo info : packages.queryIntentServices(probe, 0)) {
			if (info.serviceInfo != null && info.serviceInfo.packageName != null) {
				out.add(info.serviceInfo.packageName);
			}
		}
		for (ResolveInfo info : packages.queryIntentActivities(probe, 0)) {
			if (info.activityInfo != null && info.activityInfo.packageName != null) {
				out.add(info.activityInfo.packageName);
			}
		}

		for (ResolveInfo info : receivers(packages, probe)) {
			if (info.activityInfo != null && info.activityInfo.packageName != null) {
				out.add(info.activityInfo.packageName);
			}
		}
		return new ArrayList<>(out);
	}

	@SuppressWarnings("deprecation")
	private static List<ResolveInfo> receivers(PackageManager packages, Intent probe) {
		try {
			List<ResolveInfo> found = packages.queryBroadcastReceivers(probe, 0);
			return found == null ? List.of() : found;
		} catch (RuntimeException e) {
			return List.of();
		}
	}

	public static String label(Context context, String packageName) {
		try {
			PackageManager packages = context.getPackageManager();
			CharSequence label = packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0));
			return label == null ? packageName : label.toString();
		} catch (PackageManager.NameNotFoundException | RuntimeException e) {
			return packageName;
		}
	}

	public static void register(Context context, String distributor, String description) {
		Intent intent = identity(context, new Intent(ACTION_REGISTER), distributor)
				.putExtra("message", description);
		send(context, intent);
	}

	public static void unregister(Context context, String distributor) {
		send(context, identity(context, new Intent(ACTION_UNREGISTER), distributor));
	}

	public static void acknowledge(Context context, String distributor, String id) {
		Intent intent = new Intent(ACTION_ACK).setPackage(distributor)
				.putExtra(EXTRA_TOKEN, INSTANCE)
				.putExtra("id", id);
		send(context, identity(context, intent, distributor));
	}

	private static Intent identity(Context context, Intent intent, String distributor) {
		intent.setPackage(distributor).putExtra(EXTRA_TOKEN, INSTANCE);
		if (android.os.Build.VERSION.SDK_INT < 34) {
			intent.putExtra("pi", android.app.PendingIntent.getBroadcast(context, 0, new Intent().setPackage("org.unifiedpush.dummy_app"), android.app.PendingIntent.FLAG_IMMUTABLE));
		}
		return intent;
	}

	private static void send(Context context, Intent intent) {
		if (android.os.Build.VERSION.SDK_INT >= 34) {
			android.app.BroadcastOptions options = android.app.BroadcastOptions.makeBasic();
			options.setShareIdentityEnabled(true);
			context.sendBroadcast(intent, null, options.toBundle());
		} else {
			context.sendBroadcast(intent);
		}
	}
}
