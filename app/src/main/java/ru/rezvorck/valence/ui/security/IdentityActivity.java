package ru.rezvorck.valence.ui.security;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public class IdentityActivity extends BaseActivity {
	private static final String TAG = "Identity";

	private AppContainer container;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private boolean resumed;

	private boolean checked;
	private boolean hadKeys;

	public static Intent intent(Context context) {
		return new Intent(context, IdentityActivity.class);
	}

	public static void keysNeeded(AppContainer container, java.util.function.Consumer<Boolean> answer) {
		container.executors().io.execute(() -> {
			boolean needed = false;
			try {
				CryptoEngine crypto = container.crypto();
				if (crypto != null && !crypto.secretStorageUnlocked() && !crypto.holdsBackupKey()) {
					needed = container.executors().db.submit(() -> {
						boolean storage = false;
						try {
							ru.rezvorck.valence.data.AccountDataEntity account = container.database().accountData().get(ru.rezvorck.valence.crypto.SecretStorage.DEFAULT_KEY_TYPE);
							storage = account != null && ru.rezvorck.valence.json.Json.parse(account.content).asObject().stringOr("key", null) != null;
						} catch (ru.rezvorck.valence.json.JsonParseException | IllegalStateException e) {
						}
						return storage || container.database().rooms().encryptedJoinedCount() > 0;
					}).get();
				}
			} catch (RuntimeException | java.util.concurrent.ExecutionException | InterruptedException e) {
				Logger.w(TAG, "the key state could not be read", e);
			}
			boolean result = needed;
			container.executors().postToMain(() -> answer.accept(result));
		});
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		if (container.sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_identity);
		findViewById(R.id.button_skip).setOnClickListener(view -> finish());
		findViewById(R.id.button_device).setOnClickListener(view -> startActivity(DeviceVerification.devicesIntent(this)));
		findViewById(R.id.button_key).setOnClickListener(view -> startActivity(RecoveryKeyActivity.intent(this)));
		findViewById(R.id.button_import).setOnClickListener(view -> KeyFiles.pickImport(this));
		DeviceVerification.push(this);
		loadProfile();
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		KeyFiles.onActivityResult(this, container, requestCode, resultCode, data);
	}

	private void loadProfile() {
		AppContainer dependencies = container;
		String self = dependencies.sessions().get() == null ? null : dependencies.sessions().get().userId();
		ImageLoader images = new ImageLoader(this, dependencies.executors(), dependencies.api());
		dependencies.executors().db.execute(() -> {
			UserEntity user = self == null ? null : dependencies.database().users().get(self);
			String name = RoomPreview.displayName(user == null ? null : user.displayName, self);
			String avatar = user == null ? null : user.avatarUrl;
			dependencies.executors().postToMain(() -> {
				if (isDestroyed()) {
					return;
				}
				((TextView) findViewById(R.id.identity_name)).setText(name);
				((TextView) findViewById(R.id.identity_id)).setText(self == null ? "" : self);
				((AvatarView) findViewById(R.id.identity_avatar)).bind(images, avatar, name);
			});
		});
	}

	@Override
	protected void onResume() {
		super.onResume();
		resumed = true;
		checkKeys();
	}

	@Override
	protected void onPause() {
		resumed = false;
		handler.removeCallbacksAndMessages(null);
		super.onPause();
	}

	@Override
	protected void onDestroy() {
		DeviceVerification.pop(this);
		super.onDestroy();
	}

	private void checkKeys() {
		if (!resumed) {
			return;
		}
		AppContainer dependencies = container;
		dependencies.executors().io.execute(() -> {
			boolean keys = false;
			try {
				CryptoEngine crypto = dependencies.crypto();
				keys = crypto != null && (crypto.secretStorageUnlocked() || crypto.holdsBackupKey());
			} catch (RuntimeException e) {
				Logger.w(TAG, "the key state could not be read", e);
			}
			boolean done = keys;
			dependencies.executors().postToMain(() -> {
				if (!resumed) {
					return;
				}
				if (!checked) {
					checked = true;
					hadKeys = done;
				} else if (done && !hadKeys) {
					Toast.makeText(this, R.string.identity_done_toast, Toast.LENGTH_SHORT).show();
					finish();
					return;
				}
				handler.postDelayed(this::checkKeys, 1000);
			});
		});
	}
}
