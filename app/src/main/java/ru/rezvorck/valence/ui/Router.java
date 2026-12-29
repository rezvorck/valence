package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;

import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.ui.home.MainActivity;
import ru.rezvorck.valence.ui.login.LoginActivity;

public final class Router {
	private Router() {}

	public static void route(Context context) {
		if (ValenceApp.container(context).sessions().isLoggedIn()) {
			home(context);
		} else {
			login(context);
		}
	}

	public static void login(Context context) {
		start(context, LoginActivity.class);
	}

	public static void home(Context context) {
		start(context, MainActivity.class);
	}

	public static void home(Context context, String link) {
		context.startActivity(new Intent(context, MainActivity.class).putExtra(MainActivity.EXTRA_LINK, link)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
	}

	private static void start(Context context, Class<? extends Activity> screen) {
		Intent intent = new Intent(context, screen)
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
		context.startActivity(intent);
	}
}
