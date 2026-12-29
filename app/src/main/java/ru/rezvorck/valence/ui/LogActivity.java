package ru.rezvorck.valence.ui;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.CrashLog;
import ru.rezvorck.valence.util.Journal;
import ru.rezvorck.valence.util.Logger;

public class LogActivity extends BaseActivity {
	private static final int TAIL_BYTES = 160 * 1024;
	private static final DateTimeFormatter ZIP_TIME = DateTimeFormatter.ofPattern("MMdd-HHmm");

	private static final Pattern LINE = Pattern.compile("^(\\d\\d-\\d\\d \\d\\d:\\d\\d:\\d\\d\\.\\d{3})\\s+\\d+\\s+\\d+\\s+([VDIWEF]) (.*)$");
	private static final int WARN = 0xFFC98A00;

	private TextView view;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		if (getIntent().getBooleanExtra("share", false)) {
			share();
		}
		setContentView(R.layout.activity_log);
		header(R.string.log_title);
		findViewById(R.id.button_back).setOnClickListener(v -> finish());
		view = findViewById(R.id.log_text);

		android.widget.Switch toggle = findViewById(R.id.switch_view);
		((TextView) findViewById(android.R.id.text1)).setText(R.string.settings_journal);
		findViewById(android.R.id.text2).setVisibility(View.GONE);
		toggle.setChecked(container().settings().journal());
		toggle.setOnCheckedChangeListener((button, checked) -> {
			if (!checked) {
				Logger.i("App", "the journal was switched off");
			}
			container().settings().setJournal(checked);
			Logger.setEnabled(checked);
			if (checked) {
				Logger.startJournal(this);
				Logger.i("App", "the journal was switched on");
			} else {
				Logger.stopJournal();
			}
			load();
		});
		findViewById(R.id.button_share).setOnClickListener(v -> share());
		findViewById(R.id.button_copy).setOnClickListener(v -> copy());
		findViewById(R.id.button_clear).setOnClickListener(v -> clear());
		load();
	}

	@Override
	protected void onResume() {
		super.onResume();

		if (view != null && container().settings().journal() && !Journal.running()) {
			Logger.setEnabled(true);
			Logger.startJournal(this);
		}
		if (view != null) {
			load();
		}
	}

	private void load() {
		container().executors().io.execute(() -> {
			List<File> entries = Logger.files(this);
			String text = entries.isEmpty() ? "" : Journal.tail(entries.get(0), TAIL_BYTES);
			long total = Logger.filesBytes(this);
			container().executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				if (text.isEmpty()) {
					view.setText(R.string.log_empty);
					return;
				}
				SpannableStringBuilder shown = new SpannableStringBuilder(getResources().getQuantityString(R.plurals.log_tail, countLines(text), countLines(text), Screens.humanSize(total)));
				int primary = Screens.textColorPrimary(this);
				int secondary = Screens.textColorSecondary(this);
				int error = getColor(R.color.error);
				shown.append('\n');
				for (String line : text.split("\n")) {
					shown.append('\n').append(line);
					int colour = colour(line, primary, secondary, error);
					if (colour != primary) {
						shown.setSpan(new ForegroundColorSpan(colour), shown.length() - line.length(), shown.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					}
				}
				view.setText(shown);
			});
		});
	}

	private static int colour(String line, int primary, int secondary, int error) {
		Matcher matcher = LINE.matcher(line);
		if (!matcher.matches()) {
			return secondary;
		}
		return switch (matcher.group(2)) {
			case "E", "F" -> error;
			case "W" -> WARN;
			case "I" -> primary;
			default -> secondary;
		};
	}

	private static int countLines(String text) {
		int lines = 1;
		for (int i = text.indexOf('\n'); i >= 0; i = text.indexOf('\n', i + 1)) {
			lines++;
		}
		return lines;
	}

	private void share() {
		container().executors().io.execute(() -> {
			File zip = new File(ru.rezvorck.valence.media.Downloads.folder(this, ru.rezvorck.valence.media.Downloads.Kind.FILES), "valence-logs-" + LocalDateTime.now().format(ZIP_TIME) + ".zip");
			boolean written;
			try {
				List<File> sources = new ArrayList<>(Logger.files(this));
				File crash = new File(getFilesDir(), "last-crash.txt");
				try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
					int kept = 0;
					for (File source : sources) {
						try {
							byte[] bytes = java.nio.file.Files.readAllBytes(source.toPath());
							out.putNextEntry(new ZipEntry(source.getName()));
							out.write(bytes);
							out.closeEntry();
							kept++;
						} catch (IOException | RuntimeException e) {
							Logger.w("Log", "a journal file could not be zipped: " + source.getName(), e);
						}
					}
					written = kept > 0;
					if (crash.exists()) {
						out.putNextEntry(new ZipEntry(crash.getName()));
						out.write(java.nio.file.Files.readAllBytes(crash.toPath()));
						out.closeEntry();
					}
				}
			} catch (IOException | RuntimeException e) {
				Logger.w("Log", "the journal could not be zipped", e);
				written = false;
			}
			if (written) {
				Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", zip);
				Intent intent = new Intent(Intent.ACTION_SEND)
						.setType("application/zip")
						.putExtra(Intent.EXTRA_STREAM, uri)
						.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
				container().executors().postToMain(() -> startActivity(Intent.createChooser(intent, getString(R.string.log_share))));
			}
		});
	}

	private void copy() {
		container().executors().io.execute(() -> {
			List<File> entries = Logger.files(this);
			String text = entries.isEmpty() ? "" : Journal.tail(entries.get(0), TAIL_BYTES);
			int lines = countLines(text);
			if (lines > 400) {
				int at = text.length();
				for (int i = 0; i < 400; i++) {
					at = text.lastIndexOf('\n', Math.max(0, at - 1));
					if (at < 0) {
						at = 0;
						break;
					}
				}
				text = text.substring(at);
			}
			String copied = text;
			container().executors().postToMain(() -> {
				ClipboardManager clipboard = getSystemService(ClipboardManager.class);
				if (clipboard != null) {
					clipboard.setPrimaryClip(ClipData.newPlainText("log", copied));
					Toast.makeText(this, R.string.message_copied, Toast.LENGTH_SHORT).show();
				}
			});
		});
	}

	private void clear() {
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.log_clear)
				.setMessage(R.string.log_clear_confirm)
				.setPositiveButton(R.string.log_clear, (dialog, which) -> {
					Logger.clearFiles(this);
					CrashLog.clear(getApplication());
					for (File zip : ru.rezvorck.valence.media.Downloads.folder(this, ru.rezvorck.valence.media.Downloads.Kind.FILES).listFiles((dir, name) -> name.startsWith("valence-logs-") && name.endsWith(".zip"))) {
						zip.delete();
					}
					Logger.i("Log", "the journal was cleared");
					load();
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}
}
