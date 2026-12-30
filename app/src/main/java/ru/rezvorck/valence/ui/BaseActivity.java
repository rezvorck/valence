package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowInsetsController;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.app.ValenceApp;

public abstract class BaseActivity extends Activity {
	@Override
	public void onBackPressed() {
		if (InlineEdit.finishCurrent()) {
			return;
		}
		super.onBackPressed();
	}

	private AppContainer container;

	private Boolean createdWanted;

	private boolean createdNight;
	private boolean relaunchPending;

	private static BaseActivity front;

	private static final List<BaseActivity> alive = new ArrayList<>();

	private static volatile int visible;
	private boolean countedVisible;

	public static boolean inForeground() {
		return visible > 0;
	}

	public static Activity front() {
		BaseActivity top = front;
		if (top != null && !top.isFinishing()) {
			return top;
		}
		for (int i = alive.size() - 1; i >= 0; i--) {
			BaseActivity candidate = alive.get(i);
			if (!candidate.isFinishing() && !candidate.isDestroyed()) {
				return candidate;
			}
		}
		return null;
	}

	@Override
	protected void attachBaseContext(Context newBase) {
		Settings settings = ValenceApp.container(newBase).settings();
		super.attachBaseContext(settings.contextFor(newBase));
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		container = ValenceApp.container(this);
		ru.rezvorck.valence.ui.Fonts.install(this);
		setTheme(container().settings().themeStyle(isNightMode()));

		setRequestedOrientation(container().settings().portraitOnly() ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
				: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
		super.onCreate(savedInstanceState);
		createdWanted = container().settings().forcedNight(this);
		createdNight = isNightMode();

		alive.add(this);

		getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
		getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
		boolean night = isNightMode();
		View decor = getWindow().getDecorView();
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			WindowInsetsController controller = getWindow().getInsetsController();
			if (controller != null) {
				controller.setSystemBarsAppearance(night ? 0 : WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
			}
		} else {
			decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | (night ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR));
		}
	}

	protected void header(int title) {
		((android.widget.TextView) findViewById(R.id.title)).setText(title);
	}

	public void toast(String message) {
		android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
	}

	public void toast(int message) {
		android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
	}

	@Override
	public void onConfigurationChanged(Configuration newConfig) {
		super.onConfigurationChanged(newConfig);
		if (container == null) {
			return;
		}

		if (appearanceChanged(container().settings())) {
			recreateWhenNeeded();
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		front = this;

		ru.rezvorck.valence.call.CallBanner.sync(this);

		Settings settings = container().settings();
		if (settings.themeMode() == Settings.ThemeMode.SYSTEM) {
			settings.applyThemeMode(this);
			if (appearanceChanged(settings)) {
				recreateWhenNeeded();
			}
		}
	}

	@Override
	protected void onStart() {
		super.onStart();
		if (!countedVisible) {
			countedVisible = true;
			visible++;
		}
	}

	@Override
	protected void onStop() {
		if (countedVisible) {
			countedVisible = false;
			visible--;
		}
		super.onStop();
	}

	@Override
	protected void onPause() {
		ru.rezvorck.valence.ui.Menus.dismissShown();
		if (front == this) {
			front = null;
		}
		super.onPause();
	}

	@Override
	protected void onDestroy() {
		ru.rezvorck.valence.ui.Menus.dismissShown();
		alive.remove(this);
		if (front == this) {
			front = null;
		}
		super.onDestroy();
	}

	private boolean appearanceChanged(Settings settings) {
		Boolean wanted = settings.forcedNight(this);
		if (!Objects.equals(wanted, createdWanted)) {
			return true;
		}
		return wanted == null && isNightMode() != createdNight;
	}

	public static void recreateAllForAppearance() {
		for (BaseActivity activity : new ArrayList<>(alive)) {
			if (activity.isInPictureInPictureMode()) {
				continue;
			}
			activity.recreateWhenNeeded();
		}
	}

	public static void applyOrientation() {
		for (BaseActivity activity : new ArrayList<>(alive)) {
			if (activity.isInPictureInPictureMode()) {
				continue;
			}
			boolean portrait = activity.container().settings().portraitOnly();
			activity.setRequestedOrientation(portrait ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
					: android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
		}
	}

	private void recreateWhenNeeded() {
		if (relaunchPending) {
			return;
		}
		relaunchPending = true;
		recreate();
	}

	protected AppContainer container() {
		return container;
	}

	protected boolean isNightMode() {
		return (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
	}
}
