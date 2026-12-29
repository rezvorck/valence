package ru.rezvorck.valence.ui.security;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.KeyExport;
import ru.rezvorck.valence.util.Logger;

public final class KeyFiles {
	private static final String TAG = "KeyFiles";
	public static final int REQUEST_IMPORT = 21;
	public static final int REQUEST_EXPORT = 22;

	private KeyFiles() {}

	public static void pickImport(Activity activity) {
		activity.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), REQUEST_IMPORT);
	}

	public static void pickExport(Activity activity) {
		activity.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain")
				.putExtra(Intent.EXTRA_TITLE, "valence-keys.txt"), REQUEST_EXPORT);
	}

	public static boolean onActivityResult(Activity activity, AppContainer container, int requestCode, int resultCode, @Nullable Intent data) {
		if (requestCode != REQUEST_IMPORT && requestCode != REQUEST_EXPORT) {
			return false;
		}
		if (resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
			return true;
		}
		android.net.Uri uri = data.getData();
		if (requestCode == REQUEST_IMPORT) {
			askPassphrase(activity, R.string.keys_import_title, false, passphrase -> container.executors().network.execute(() -> {
				String failure = null;
				int imported = 0;
				int secrets = 0;
				try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
					imported = container.cryptoSync().importKeys(new String(readAll(in), StandardCharsets.UTF_8), passphrase);
					secrets = container.cryptoSync().importedSecrets;
					if (secrets > 0) {
						try {
							if (container.crypto().crossSignOwnDevice()) {
								Logger.i(TAG, "this device is cross-signed after the import");
							}
						} catch (IOException e) {
							Logger.w(TAG, "the device could not be cross-signed after the import", e);
						}
						if (container.crypto() != null && container.crypto().holdsBackupKey()) {
							Logger.i(TAG, "key backup after the import: " + container.cryptoSync().importBackup());
						}
					}
				} catch (IOException | KeyExport.KeyExportException | RuntimeException e) {
					Logger.w(TAG, "key import failed", e);
					failure = e.getMessage();
				}
				int total = container.cryptoSync().importedTotal;
				int came = secrets;
				String message = failure != null ? activity.getString(R.string.keys_import_failed, failure)
						: came > 0 ? activity.getString(R.string.keys_imported_full, imported, came)
						: imported == 0 && total > 0 ? activity.getString(R.string.keys_import_known, total) : activity.getString(R.string.keys_imported, imported);
				container.executors().postToMain(() -> Toast.makeText(activity, message, Toast.LENGTH_LONG).show());
			}));
		} else {
			askPassphrase(activity, R.string.keys_export_title, true, passphrase -> container.executors().network.execute(() -> {
				String failure = null;
				int bytes = 0;
				try {
					String file = container.cryptoSync().exportKeys(passphrase);
					if (file == null || file.isEmpty()) {
						throw new IOException(activity.getString(R.string.keys_export_failed, ""));
					}
					byte[] content = file.getBytes(StandardCharsets.UTF_8);

					try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "wt")) {
						if (out == null) {
							throw new IOException("the document did not open");
						}
						out.write(content);
						out.flush();
					}

					long written = 0;
					try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
						if (in == null) {
							throw new IOException("the document did not open back");
						}
						byte[] buffer = new byte[64 * 1024];
						for (int n; (n = in.read(buffer)) > 0; ) {
							written += n;
						}
					}
					if (written != content.length) {
						throw new IOException(activity.getString(R.string.keys_export_short, written, content.length));
					}
					bytes = content.length;
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "key export failed", e);
					failure = e.getMessage();
				}
				int size = bytes;
				if (size > 0) {
					Logger.i(TAG, "the keys are exported: " + size + " bytes");
				}
				String message = failure != null ? activity.getString(R.string.keys_export_failed, failure) : activity.getString(R.string.keys_exported);
				container.executors().postToMain(() -> Toast.makeText(activity, message, Toast.LENGTH_LONG).show());
			}));
		}
		return true;
	}

	private static void askPassphrase(Activity activity, int titleRes, boolean confirm, Consumer<String> ok) {
		EditText input = ru.rezvorck.valence.ui.Screens.formField(activity, false);
		input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
		input.setImeOptions(EditorInfo.IME_ACTION_NEXT);
		input.setHint(R.string.keys_passphrase_hint);
		EditText again = null;
		if (confirm) {
			again = ru.rezvorck.valence.ui.Screens.formField(activity, false);
			again.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
			again.setImeOptions(EditorInfo.IME_ACTION_DONE);
			again.setHint(R.string.keys_passphrase_again);
		}
		EditText repeat = again;
		android.view.View fields = again == null ? ru.rezvorck.valence.ui.Screens.dialogFields(activity, input) : ru.rezvorck.valence.ui.Screens.dialogFields(activity, input, again);
		new AlertDialog.Builder(activity)
				.setTitle(titleRes)
				.setView(fields)
				.setPositiveButton(android.R.string.ok, (dialog, which) -> {
					String passphrase = input.getText().toString();
					if (passphrase.isEmpty()) {
						Toast.makeText(activity, R.string.keys_passphrase_empty, Toast.LENGTH_SHORT).show();
					} else if (repeat != null && !passphrase.equals(repeat.getText().toString())) {
						Toast.makeText(activity, R.string.keys_passphrase_mismatch, Toast.LENGTH_SHORT).show();
					} else {
						ok.accept(passphrase);
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static byte[] readAll(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buffer = new byte[64 * 1024];
		for (int n; (n = in.read(buffer)) > 0; ) {
			out.write(buffer, 0, n);
		}
		return out.toByteArray();
	}
}
