package ru.rezvorck.valence.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.sync.SyncEngine;
import ru.rezvorck.valence.util.Live;

public final class SettingsSectionActivity extends BaseActivity {
	private static final String EXTRA_SECTION = "section";

	private Live.Observer<Long> pushWatcher;
	private Live.Observer<SyncEngine.State> syncWatcher;

	public static Intent intent(Context context, int section) {
		return new Intent(context, SettingsSectionActivity.class).putExtra(EXTRA_SECTION, section);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		int section = getIntent().getIntExtra(EXTRA_SECTION, Screens.SECTION_NOTIFICATIONS);
		setContentView(R.layout.activity_settings_section);
		((TextView) findViewById(R.id.title)).setText(Screens.sectionTitle(section));
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		AppContainer container = container();
		ViewGroup list = findViewById(R.id.settings_list);
		Screens.buildSection(this, container, list, section);
		pushWatcher = tick -> Screens.refreshPushRow(this, container, list);
		container.db().watch("push").observe(pushWatcher);
		syncWatcher = state -> Screens.refreshSyncRow(this, container, list);
		SyncEngine engine = container.syncEngine();
		if (engine != null) {
			engine.state.observe(syncWatcher);
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);

		if (ru.rezvorck.valence.ui.security.KeyFiles.onActivityResult(this, container(), requestCode, resultCode, data)) {
			return;
		}
		if (ru.rezvorck.valence.ui.Fonts.picked(this, container().settings(), requestCode, resultCode, data)) {
			return;
		}
		if (requestCode == Screens.REQUEST_BACKGROUND) {
			if (resultCode == RESULT_OK) {
				Screens.chatBackgroundPicked(this, data);
			}
			return;
		}
		if (requestCode == Screens.REQUEST_BATTERY) {
			Screens.refreshBatteryRow(this, findViewById(R.id.settings_list));
			return;
		}
		int kind = requestCode == ru.rezvorck.valence.notification.Sounds.PICK_RINGTONE ? ru.rezvorck.valence.notification.Sounds.RINGTONE
				: requestCode == ru.rezvorck.valence.notification.Sounds.PICK_NOTIFICATION ? ru.rezvorck.valence.notification.Sounds.NOTIFICATION : -1;
		if (kind < 0 || resultCode != RESULT_OK) {
			return;
		}
		ru.rezvorck.valence.notification.Sounds.save(this, kind, ru.rezvorck.valence.notification.Sounds.picked(resultCode, data));
		ViewGroup list = findViewById(R.id.settings_list);
		Screens.refreshSoundRow(this, list, kind == ru.rezvorck.valence.notification.Sounds.RINGTONE ? ru.rezvorck.valence.notification.Sounds.RINGTONE_ROW : ru.rezvorck.valence.notification.Sounds.NOTIFICATION_ROW, kind);
	}

	@Override
	protected void onResume() {
		super.onResume();

		Screens.askPushAgain(this, container(), "the settings are shown again");
	}

	@Override
	protected void onDestroy() {
		AppContainer container = container();
		container.db().watch("push").removeObserver(pushWatcher);
		SyncEngine engine = container.syncEngine();
		if (engine != null) {
			engine.state.removeObserver(syncWatcher);
		}
		super.onDestroy();
	}
}
