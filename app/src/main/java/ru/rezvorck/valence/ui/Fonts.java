package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.util.AttributeSet;
import android.graphics.Typeface;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Map;
import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.crypto.primitives.ConstantTime;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.util.Logger;

public final class Fonts {
	private static final String TAG = "Fonts";
	private static final String INDEX = "index.json";
	private static final String CUSTOM = "custom.ttf";
	private static final long OWN_LIMIT = 16L * 1024 * 1024;
	private static final String[] SOURCES = {"https://valence.rezvorck.ru/valence/fonts/", "https://rezvorck.github.io/valence/fonts/"};
	public static final int REQUEST_PICK = 71;

	public record Entry(String name, String file, long bytes, String sha256) {}

	private static final Map<String, Typeface> CACHE = new ConcurrentHashMap<>();
	private static volatile List<Entry> catalog = List.of();

	private Fonts() {}

	public static File folder(Context context) {
		File folder = new File(context.getFilesDir(), "fonts");
		if (!folder.isDirectory() && !folder.mkdirs()) {
			Logger.w(TAG, "the fonts folder is unavailable");
		}
		return folder;
	}

	public static Typeface typeface(Context context) {
		String path = ValenceApp.container(context).settings().fontPath();
		if (path == null || path.isEmpty()) {
			return null;
		}
		Typeface typeface = CACHE.get(path);
		if (typeface == null && new File(path).isFile()) {
			try {
				typeface = Typeface.createFromFile(path);
			} catch (RuntimeException e) {
				typeface = null;
			}
			if (typeface != null) {
				CACHE.put(path, typeface);
			}
		}
		return typeface;
	}

	public static void apply(TextView view) {
		Typeface typeface = typeface(view.getContext());
		if (typeface == null) {
			return;
		}
		Typeface current = view.getTypeface();
		view.setTypeface(typeface, current == null ? Typeface.NORMAL : current.getStyle());
	}

	public static void style(TextView view, int style) {
		view.setTypeface(typeface(view.getContext()), style);
	}

	public static boolean forget(Context context) {
		File folder = folder(context);
		File[] files = folder.listFiles();
		if (files != null) {
			for (File file : files) {
				file.delete();
			}
		}
		CACHE.clear();
		boolean used = !ValenceApp.container(context).settings().fontPath().isEmpty();
		ValenceApp.container(context).settings().setFont("", "");
		return used;
	}

	public static void paint(android.graphics.Paint paint, Context context) {
		Typeface typeface = typeface(context);
		if (typeface != null) {
			paint.setTypeface(typeface);
		}
	}

	public static String name(Context context, Settings settings) {
		String path = settings.fontPath();
		if (path == null || path.isEmpty()) {
			return context.getString(R.string.font_system);
		}
		File file = new File(path);
		for (Entry entry : catalog) {
			if (file.getName().equals(entry.file())) {
				return entry.name();
			}
		}
		String label = settings.fontName();
		return label == null || label.isEmpty() ? context.getString(R.string.font_custom) : label;
	}

	public static void install(Activity activity) {
		try {
			activity.getLayoutInflater().setFactory2(new Factory());
		} catch (IllegalStateException e) {
			Logger.w(TAG, "the layout factory is taken: the font is applied to the inflated views only");
		}
	}

	private static final class Factory implements LayoutInflater.Factory2 {
		@Override
		public View onCreateView(View parent, String name, Context context, AttributeSet attrs) {
			View view = create(name, context, attrs);
			if (view instanceof TextView text && !explicitFamily(attrs)) {
				apply(text);
			}
			return view;
		}

		@Override
		public View onCreateView(String name, Context context, AttributeSet attrs) {
			return onCreateView(null, name, context, attrs);
		}
	}

	private static boolean explicitFamily(AttributeSet attrs) {
		String family = attrs.getAttributeValue("http://schemas.android.com/apk/res/android", "fontFamily");
		return family != null && !family.equals("sans-serif") && !family.equals("sans") && !family.equals("roboto");
	}

	private static View create(String name, Context context, AttributeSet attrs) {
		try {
			if (name.equals("view")) {
				name = attrs.getAttributeValue("http://schemas.android.com/apk/res/android", "class");
				if (name == null) {
					return null;
				}
			}
			if (!name.contains(".")) {
				for (String prefix : new String[] {"android.widget.", "android.view.", "android.webkit."}) {
					try {
						return (View) Class.forName(prefix + name).getConstructor(Context.class, AttributeSet.class).newInstance(context, attrs);
					} catch (ClassNotFoundException ignored) {
					}
				}
				return null;
			}
			return (View) Class.forName(name).getConstructor(Context.class, AttributeSet.class).newInstance(context, attrs);
		} catch (Exception e) {
			return null;
		}
	}

	public static void pick(Activity activity, Settings settings) {
		if (!catalog.isEmpty()) {
			showPicker(activity, settings, catalog);
			return;
		}
		android.widget.Toast.makeText(activity, R.string.font_loading, android.widget.Toast.LENGTH_SHORT).show();
		ru.rezvorck.valence.app.AppContainer container = ValenceApp.container(activity);
		container.executors().network.execute(() -> {
			List<Entry> entries = catalog(activity, container);
			container.executors().postToMain(() -> {
				if (activity.isFinishing() || activity.isDestroyed()) {
					return;
				}
				showPicker(activity, settings, entries);
			});
		});
	}

	private static List<Entry> catalog(Context context, ru.rezvorck.valence.app.AppContainer container) {
		List<Entry> cached = catalog;
		if (!cached.isEmpty()) {
			return cached;
		}
		for (String source : SOURCES) {
			File temp = new File(folder(context), INDEX);
			if (!container.http().download(source + INDEX, Map.of(), temp, 64 * 1024)) {
				continue;
			}
			try {
				List<Entry> entries = new ArrayList<>();
				for (ru.rezvorck.valence.json.Json item : Json.parse(new String(Files.readAllBytes(temp.toPath()), StandardCharsets.UTF_8)).asArray().values()) {
					JsonObject json = item.asObject();
					entries.add(new Entry(json.stringOr("name", ""), json.stringOr("file", ""), json.longOr("bytes", 0L), json.stringOr("sha256", "")));
				}
				catalog = entries;
				return entries;
			} catch (Exception e) {
				Logger.w(TAG, "the font list could not be read", e);
			}
		}
		return List.of();
	}

	private static boolean installed(Context context, Entry entry) {
		File file = new File(folder(context), entry.file());
		if (!file.isFile() || file.length() != entry.bytes()) {
			return false;
		}
		try {
			return entry.sha256().isEmpty() || entry.sha256().equals(ConstantTime.sha256Hex(file));
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}

	private static void showPicker(Activity activity, Settings settings, List<Entry> entries) {
		if (activity.isFinishing() || activity.isDestroyed()) {
			return;
		}
		List<String> items = new ArrayList<>();
		items.add(activity.getString(R.string.font_system));
		for (Entry entry : entries) {
			items.add(entry.name() + (installed(activity, entry) ? "" : activity.getString(R.string.font_download, entry.bytes() / 1024)));
		}
		items.add(activity.getString(R.string.font_own));
		String current = settings.fontPath();
		int checked = current == null || current.isEmpty() ? 0 : -1;
		for (int i = 0; i < entries.size(); i++) {
			if (current != null && current.endsWith("/" + entries.get(i).file())) {
				checked = i + 1;
			}
		}
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_font)
				.setSingleChoiceItems(items.toArray(new String[0]), checked, (dialog, which) -> {
					dialog.dismiss();
					if (which == 0) {
						use(activity, settings, "", null);
					} else if (which == items.size() - 1) {
						Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
						intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"font/ttf", "font/otf", "application/x-font-ttf", "application/x-font-otf", "application/octet-stream"});
						activity.startActivityForResult(intent, REQUEST_PICK);
					} else {
						Entry entry = entries.get(which - 1);
						File file = new File(folder(activity), entry.file());
						if (installed(activity, entry)) {
							use(activity, settings, file.getAbsolutePath(), entry.name());
						} else {
							download(activity, settings, entry, file);
						}
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
		Logger.i(TAG, "the font list is shown: " + entries.size() + " preset(s)");
	}

	private static void download(Activity activity, Settings settings, Entry entry, File file) {
		ru.rezvorck.valence.app.AppContainer container = ValenceApp.container(activity);
		android.widget.Toast.makeText(activity, activity.getString(R.string.font_downloading, entry.name()), android.widget.Toast.LENGTH_SHORT).show();
		container.executors().network.execute(() -> {
			File temp = new File(folder(activity), "download.ttf");
			boolean ready = false;
			for (String source : SOURCES) {
				if (container.http().download(source + entry.file(), Map.of(), temp, Math.max(1, entry.bytes() + 1024)) && temp.renameTo(file)) {
					ready = installed(activity, entry);
					break;
				}
			}
			if (!ready) {
				file.delete();
			}
			Logger.i(TAG, "the font " + entry.name() + (ready ? " is downloaded" : " could not be downloaded"));
			final boolean taken = ready;
			container.executors().postToMain(() -> {
				if (taken) {
					use(activity, settings, file.getAbsolutePath(), entry.name());
				} else {
					android.widget.Toast.makeText(activity, R.string.font_failed, android.widget.Toast.LENGTH_LONG).show();
				}
			});
		});
	}

	public static boolean picked(Activity activity, Settings settings, int request, int result, Intent data) {
		if (request != REQUEST_PICK) {
			return false;
		}
		if (result == Activity.RESULT_OK && data != null && data.getData() != null) {
			copy(activity, settings, data.getData());
		}
		return true;
	}

	private static void copy(Activity activity, Settings settings, Uri uri) {
		ru.rezvorck.valence.app.AppContainer container = ValenceApp.container(activity);
		container.executors().io.execute(() -> {
			File target = new File(folder(activity), CUSTOM);
			boolean ok;
			try (InputStream in = activity.getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(target)) {
				byte[] buffer = new byte[64 * 1024];
				int read;
				long written = 0;
				while (in != null && (read = in.read(buffer)) != -1 && written < OWN_LIMIT) {
					out.write(buffer, 0, read);
					written += read;
				}
				ok = in != null && written < OWN_LIMIT && Typeface.createFromFile(target) != null;
			} catch (IOException | RuntimeException e) {
				ok = false;
			}
			if (!ok) {
				target.delete();
			}
			Logger.i(TAG, "the chosen font " + (ok ? "is taken" : "could not be read"));
			final boolean taken = ok;
			container.executors().postToMain(() -> {
				if (taken) {
					String label = ru.rezvorck.valence.ui.Screens.pickName(activity.getContentResolver(), uri);
					use(activity, settings, target.getAbsolutePath(), label);
				} else {
					android.widget.Toast.makeText(activity, R.string.font_failed, android.widget.Toast.LENGTH_LONG).show();
				}
			});
		});
	}

	private static void use(Activity activity, Settings settings, String path, String label) {
		settings.setFont(path, label);
		Logger.i(TAG, "the font is " + (path.isEmpty() ? "the system's" : "chosen"));
		BaseActivity.recreateAllForAppearance();
	}
}
