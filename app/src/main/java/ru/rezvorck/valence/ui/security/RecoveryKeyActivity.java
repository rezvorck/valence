package ru.rezvorck.valence.ui.security;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.crypto.SecretStorage;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.sync.CryptoSync;
import ru.rezvorck.valence.util.Logger;

public class RecoveryKeyActivity extends BaseActivity {
	private static final String TAG = "Recovery";

	private AppContainer container;
	private EditText input;
	private TextView error;
	private Button unlockButton;
	private Button toggleButton;
	private View progress;
	private View form;
	private View keyView;
	private TextView keyText;
	private TextView keyStatus;
	private Button copyButton;
	private Button rotateButton;
	private Button setKeyButton;
	private View keyProgress;

	private boolean passphraseMode;
	private boolean formatting;
	private boolean busy;

	public static Intent intent(Context context) {
		return new Intent(context, RecoveryKeyActivity.class);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		if (container.sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_recovery_key);
		Toolbar toolbar = findViewById(R.id.toolbar);
		toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
		toolbar.setNavigationOnClickListener(view -> finish());

		form = findViewById(R.id.unlock_form);
		keyView = findViewById(R.id.key_view);
		keyText = findViewById(R.id.key_text);
		keyStatus = findViewById(R.id.key_status);
		copyButton = findViewById(R.id.button_copy_key);
		rotateButton = findViewById(R.id.button_rotate);
		setKeyButton = findViewById(R.id.button_set_key);
		keyProgress = findViewById(R.id.progress_key);
		Screens.glassField(keyText, this);

		input = findViewById(R.id.input_key);
		error = findViewById(R.id.error_key);
		unlockButton = findViewById(R.id.button_unlock);
		toggleButton = findViewById(R.id.button_use_passphrase);
		progress = findViewById(R.id.progress);
		Screens.glassField(input, this);
		input.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				groupKey(s);
			}
		});
		input.setOnEditorActionListener((view, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				unlock();
				return true;
			}
			return false;
		});
		unlockButton.setOnClickListener(view -> unlock());
		toggleButton.setOnClickListener(view -> setPassphraseMode(!passphraseMode));
		copyButton.setOnClickListener(view -> copyKey());
		rotateButton.setOnClickListener(view -> confirmRotate(true));
		setKeyButton.setOnClickListener(view -> confirmRotate(false));
		if (recoveryKey() != null) {
			showKey(getString(R.string.recovery_key_unlocked_already));
		} else {
			CryptoEngine crypto = container.crypto();
			setKeyButton.setVisibility(crypto != null && crypto.heldSecrets() > 0 ? View.VISIBLE : View.GONE);
		}
	}

	private String recoveryKey() {
		CryptoEngine crypto = container.crypto();
		return crypto != null && crypto.secretStorageUnlocked() ? crypto.recoveryKey() : null;
	}

	private void showKey(String status) {
		String key = recoveryKey();
		if (key == null) {
			form.setVisibility(View.VISIBLE);
			keyView.setVisibility(View.GONE);
			return;
		}
		form.setVisibility(View.GONE);
		keyView.setVisibility(View.VISIBLE);
		keyText.setText(SecretStorage.groupByFour(key));
		keyStatus.setText(status);
	}

	private void copyKey() {
		String key = recoveryKey();
		if (key == null) {
			return;
		}
		ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
		clipboard.setPrimaryClip(ClipData.newPlainText("recovery key", key));
		Toast.makeText(this, R.string.recovery_key_copied, Toast.LENGTH_SHORT).show();
	}

	private void confirmRotate(boolean replacing) {
		EditText passphrase = Screens.formField(this, false);
		passphrase.setHint(R.string.recovery_rotate_passphrase_hint);
		passphrase.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
		new android.app.AlertDialog.Builder(this)
				.setTitle(replacing ? R.string.recovery_rotate_title : R.string.recovery_set_key_title)
				.setMessage(replacing ? R.string.recovery_rotate_help : R.string.recovery_set_key_help)
				.setView(Screens.dialogFields(this, passphrase))
				.setPositiveButton(R.string.recovery_rotate, (dialog, which) -> rotate(passphrase.getText().toString()))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void rotate(String passphrase) {
		if (busy) {
			return;
		}
		setBusy(true);
		AppContainer dependencies = container;
		dependencies.executors().network.execute(() -> {
			CryptoEngine.KeyRotation rotation = null;
			String failure = null;
			try {
				CryptoEngine crypto = dependencies.crypto();
				if (crypto == null) {
					failure = getString(R.string.recovery_error_none);
				} else {
					rotation = crypto.rotateSecretStorageKey(passphrase);
					Logger.i(TAG, "the recovery key is rotated: key " + rotation.keyId() + ", " + rotation.moved() + " of " + rotation.present()
							+ " stored secret(s) re-encrypted, the old description " + (rotation.oldRemoved() ? "removed" : "kept"));
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the recovery key rotation failed", e);
				failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			}
			CryptoEngine.KeyRotation done = rotation;
			String message = failure;
			dependencies.executors().postToMain(() -> {
				setBusy(false);
				if (isFinishing() || isDestroyed()) {
					return;
				}
				if (message != null) {
					Toast.makeText(this, getString(R.string.recovery_rotate_failed, message), Toast.LENGTH_LONG).show();
					return;
				}
				String status = getString(R.string.recovery_rotate_done, done.moved(), done.present());
				if (!done.hadOld()) {
					status += " " + getString(R.string.recovery_set_kept);
				} else if (!done.oldRemoved()) {
					status += " " + getString(R.string.recovery_rotate_kept);
				}
				showKey(status);
			});
		});
	}

	private void groupKey(Editable text) {
		if (passphraseMode || formatting || input.getSelectionStart() != text.length()) {
			return;
		}
		String grouped = SecretStorage.groupByFour(text.toString());
		if (!grouped.contentEquals(text)) {
			formatting = true;
			text.replace(0, text.length(), grouped);
			formatting = false;
		}
	}

	private void setPassphraseMode(boolean passphrase) {
		passphraseMode = passphrase;
		input.setText(null);
		input.setHint(passphrase ? R.string.recovery_passphrase_hint : R.string.recovery_key_hint);
		input.setInputType(passphrase ? android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
				: android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
		input.setTypeface(passphrase ? android.graphics.Typeface.DEFAULT : android.graphics.Typeface.MONOSPACE);
		toggleButton.setText(passphrase ? R.string.recovery_use_key : R.string.recovery_use_passphrase);
	}

	private void unlock() {
		if (busy) {
			return;
		}
		String text = input.getText().toString().trim();
		if (text.isEmpty()) {
			setError(getString(R.string.recovery_error_empty));
			return;
		}
		setError(null);
		setBusy(true);
		AppContainer dependencies = container;
		dependencies.executors().network.execute(() -> {
			CryptoEngine.UnlockResult unlocked = null;
			CryptoSync.BackupOutcome backup = null;
			String failure = null;
			try {
				CryptoEngine crypto = dependencies.crypto();
				if (crypto == null) {
					failure = getString(R.string.recovery_error_none);
				} else {
					unlocked = crypto.unlockSecretStorage(text);
					Logger.i(TAG, "secret storage unlocked: key " + unlocked.keyId() + " (" + unlocked.keyName() + "), secrets found " + unlocked.secrets());

					backup = dependencies.cryptoSync().importBackup();
					Logger.i(TAG, "key backup: " + backup);
				}
			} catch (SecretStorage.SecretStorageException e) {
				Logger.w(TAG, "secret storage unlock failed: " + e.getMessage());
				failure = getString("the account has no secret storage".equals(e.getMessage()) ? R.string.recovery_error_none : R.string.recovery_error_wrong);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "secret storage unlock failed", e);
				failure = getString(R.string.recovery_error_network, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
			}
			CryptoEngine.UnlockResult found = unlocked;
			CryptoSync.BackupOutcome restored = backup;
			String message = failure;
			dependencies.executors().postToMain(() -> {
				setBusy(false);
				if (isFinishing() || isDestroyed()) {
					return;
				}
				if (message != null) {
					setError(message);
				} else {
					showKey(describe(found, restored));
				}
			});
		});
	}

	private String describe(CryptoEngine.UnlockResult unlocked, CryptoSync.BackupOutcome backup) {
		List<String> parts = new ArrayList<>();
		int crossSigning = 0;
		for (String name : unlocked.secrets()) {
			if (SecretStorage.SECRET_MEGOLM_BACKUP.equals(name)) {
				parts.add(getString(R.string.recovery_secret_backup));
			} else if (name.startsWith("m.cross_signing.")) {
				crossSigning++;
			}
		}
		if (crossSigning > 0) {
			parts.add(getString(R.string.recovery_secret_cross_signing, crossSigning));
		}
		String text = parts.isEmpty() ? getString(R.string.recovery_result_none) : getString(R.string.recovery_result, String.join(", ", parts));
		return text + "\n" + describeBackup(backup);
	}

	private String describeBackup(CryptoSync.BackupOutcome backup) {
		if (backup == null) {
			return getString(R.string.recovery_backup_failed, "");
		}
		CryptoEngine.BackupImport result = backup.result();
		if (result == null) {
			String reason = backup.error();
			if ("the server has no key backup".equals(reason)) {
				return getString(R.string.recovery_backup_none);
			}
			return getString(R.string.recovery_backup_failed, reason == null ? "" : reason);
		}
		if (result.count() == 0) {
			return getString(R.string.recovery_backup_empty);
		}
		if (result.imported() > 0) {
			return getString(R.string.recovery_backup_restored, result.imported(), result.count());
		}
		return getString(R.string.recovery_backup_nothing);
	}

	private void setBusy(boolean value) {
		busy = value;
		progress.setVisibility(value && form.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
		keyProgress.setVisibility(value && keyView.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
		unlockButton.setEnabled(!value);
		toggleButton.setEnabled(!value);
		copyButton.setEnabled(!value);
		rotateButton.setEnabled(!value);
	}

	private void setError(String message) {
		error.setText(message == null ? "" : message);
		error.setVisibility(message == null ? View.GONE : View.VISIBLE);
	}
}
