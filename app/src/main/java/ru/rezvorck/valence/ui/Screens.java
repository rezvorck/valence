package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;
import android.app.UiModeManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.graphics.Outline;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.Palette;
import ru.rezvorck.valence.app.Settings;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.ui.security.DeviceVerification;
import ru.rezvorck.valence.ui.security.KeyFiles;
import ru.rezvorck.valence.ui.security.RecoveryKeyActivity;
import ru.rezvorck.valence.net.ServerName;
import ru.rezvorck.valence.sync.SyncEngine;
import ru.rezvorck.valence.data.Session;
import androidx.annotation.Nullable;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.AccountDataApi;
import ru.rezvorck.valence.matrix.model.IgnoredUsers;
import ru.rezvorck.valence.matrix.auth.OidcApi;
import ru.rezvorck.valence.matrix.auth.OidcClient;
import ru.rezvorck.valence.matrix.auth.OidcProvider;
import ru.rezvorck.valence.sync.SyncService;
import ru.rezvorck.valence.util.Logger;

public final class Screens {
	private static final String TAG = "SignOut";
	private static final String THEME_TAG = "Theme";

	private Screens() {}

	public static TextView header(Context context, ViewGroup list, int titleRes) {
		TextView view = new TextView(context);
		view.setText(titleRes);
		view.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		view.setTextColor(textColorSecondary(context));
		int padding = dp(context, 16);
		view.setPadding(padding, dp(context, 20), padding, dp(context, 6));
		list.addView(view);
		return view;
	}

	public static View row(Context context, ViewGroup list, int titleRes, String value, DialogInterface.OnClickListener onClick) {
		View view = LayoutInflater.from(context).inflate(R.layout.item_setting, list, false);
		((TextView) view.findViewById(android.R.id.text1)).setText(titleRes);
		TextView text2 = view.findViewById(android.R.id.text2);
		text2.setText(value == null ? "" : value);
		text2.setVisibility(value == null ? View.GONE : View.VISIBLE);
		if (onClick == null) {
			view.setBackgroundResource(android.R.color.transparent);
			view.setClickable(false);
		} else {
			view.setOnClickListener(v -> onClick.onClick(null, 0));
		}
		list.addView(view);
		return view;
	}

	public static View row(Context context, ViewGroup list, int iconRes, int titleRes, DialogInterface.OnClickListener onClick) {
		View view = row(context, list, titleRes, null, onClick);
		icon(view, iconRes);
		return view;
	}

	public static void icon(View row, int iconRes) {
		android.widget.ImageView icon = row.findViewById(R.id.icon);
		if (icon != null) {
			icon.setImageResource(iconRes);
			icon.setVisibility(View.VISIBLE);
		}
	}

	public static View switchRow(Context context, ViewGroup list, int titleRes, int summaryRes, boolean checked, boolean enabled, OnToggle listener) {
		View view = LayoutInflater.from(context).inflate(R.layout.item_setting_switch, list, false);
		((TextView) view.findViewById(android.R.id.text1)).setText(titleRes);
		TextView summary = view.findViewById(android.R.id.text2);
		summary.setVisibility(summaryRes == 0 ? View.GONE : View.VISIBLE);
		if (summaryRes != 0) {
			summary.setText(summaryRes);
		}
		Switch toggle = view.findViewById(R.id.switch_view);

		toggle.setSaveEnabled(false);
		toggle.setChecked(checked);
		toggle.setEnabled(enabled);
		toggle.setOnCheckedChangeListener((buttonView, isChecked) -> listener.onChanged(isChecked));
		view.setOnClickListener(v -> toggle.setChecked(!toggle.isChecked()));
		list.addView(view);
		return view;
	}

	public interface OnToggle {
		void onChanged(boolean checked);
	}

	public static void signOut(Context context, AppContainer container, Runnable onDone) {
		Session session = container.sessions().get();
		String distributor = container.settings().pushDistributor();
		if (!distributor.isEmpty()) {
			ru.rezvorck.valence.push.UnifiedPushConnector.unregister(context, distributor);
			ru.rezvorck.valence.push.Pushers.remove(container);
			container.settings().setPushDistributor("");
		}
		container.stopSync();
		SyncService.apply(context, false);
		container.executors().network.execute(() -> {
			if (session != null) {
				boolean ended = false;
				try {
					container.auth().logout(session.homeserverUrl(), session.accessToken(), session.logoutToken());
					ended = true;
					Logger.i(TAG, "logged out on the server: device " + session.deviceId() + (session.logoutToken() == null ? ", without a logout token" : ""));
				} catch (IOException e) {
					Logger.w(TAG, "logout request failed, dropping the local session anyway", e);
				}
				if (!ended && session.isOidc()) {
					revokeOidc(container, session);
				}
			}
			try {
				container.executors().db.submit(() -> container.database().clearAllTables()).get();
			} catch (Exception e) {
				Logger.w(TAG, "local data wipe failed", e);
			}
			container.sessions().clear();
			ru.rezvorck.valence.ui.home.MainActivity.forgetRooms();
			container.executors().postToMain(onDone);
		});
	}

	private static void revokeOidc(AppContainer container, Session session) {
		try {
			OidcProvider provider = container.oidc().discover(session.oidcIssuer());
			container.oidc().revoke(provider, new OidcClient(session.oidcClientId(), OidcApi.REDIRECT_URI), session.refreshToken());
		} catch (IOException e) {
			Logger.w(TAG, "token revocation failed", e);
		}
	}

	public static final int SECTION_NOTIFICATIONS = 0;
	public static final int SECTION_SECURITY = 1;
	public static final int SECTION_DATA = 2;
	public static final int SECTION_APPEARANCE = 3;
	public static final int SECTION_CALLS = 4;
	public static final int SECTION_ABOUT = 5;

	public static final int SECTION_TRANSLATE = 6;

	public static int sectionTitle(int section) {
		return switch (section) {
			case SECTION_NOTIFICATIONS -> R.string.settings_section_notifications;
			case SECTION_SECURITY -> R.string.settings_section_security;
			case SECTION_DATA -> R.string.settings_section_data;
			case SECTION_APPEARANCE -> R.string.settings_section_appearance;
			case SECTION_CALLS -> R.string.settings_section_calls;
			case SECTION_TRANSLATE -> R.string.settings_section_translate;
			default -> R.string.settings_section_about;
		};
	}

	public static void buildSettings(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();
		String[] media = activity.getResources().getStringArray(R.array.media_autoload_names);
		rootRow(activity, list, R.drawable.ic_palette, R.string.settings_section_appearance,
				themeName(activity, settings.themeMode()) + ", " + activity.getString(settings.accent().nameRes),
				view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_APPEARANCE)));
		View notifications = rootRow(activity, list, R.drawable.ic_notifications, R.string.settings_section_notifications, pushState(activity, container),
				view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_NOTIFICATIONS)));
		notifications.setTag(PUSH_ROW);
		View calls = rootRow(activity, list, R.drawable.ic_call, R.string.settings_section_calls, callServerName(activity, settings),
				view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_CALLS)));
		calls.setTag(CALLS_ROW);
		if (container.sessions().get() != null) {
			rootRow(activity, list, R.drawable.ic_shield, R.string.settings_section_security, activity.getString(R.string.settings_security_summary),
					view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_SECURITY)));
		}

		if (ru.rezvorck.valence.translate.Translate.available(activity)) {
			View translate = rootRow(activity, list, R.drawable.ic_translate, R.string.settings_section_translate, translateDescription(activity),
					view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_TRANSLATE)));

			translate.setTag(TRANSLATE_ROW);
		}
		rootRow(activity, list, R.drawable.ic_database, R.string.settings_section_data, media[settings.mediaAutoLoad().ordinal()] + ", " + android.text.format.Formatter.formatShortFileSize(activity, ru.rezvorck.valence.media.Downloads.cacheSize(activity) + ru.rezvorck.valence.media.Downloads.size(activity)),
				view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_DATA)));
		rootRow(activity, list, R.drawable.ic_info, R.string.settings_section_about, container.versionName(),
				view -> activity.startActivity(SettingsSectionActivity.intent(activity, SECTION_ABOUT)));
	}

	public static View rootRow(Context context, ViewGroup list, int iconRes, int titleRes, String description, View.OnClickListener onClick) {
		View view = LayoutInflater.from(context).inflate(R.layout.item_setting_root, list, false);
		((android.widget.ImageView) view.findViewById(R.id.icon)).setImageResource(iconRes);
		((TextView) view.findViewById(android.R.id.text1)).setText(titleRes);
		TextView text2 = view.findViewById(android.R.id.text2);
		text2.setText(description == null ? "" : description);
		text2.setVisibility(description == null ? View.GONE : View.VISIBLE);
		view.setOnClickListener(onClick);
		list.addView(view);
		return view;
	}

	public static void buildSection(Activity activity, AppContainer container, ViewGroup list, int section) {
		switch (section) {
			case SECTION_NOTIFICATIONS -> notifications(activity, container, list);
			case SECTION_SECURITY -> security(activity, container, list);
			case SECTION_DATA -> data(activity, container, list);
			case SECTION_APPEARANCE -> appearance(activity, container, list);
			case SECTION_CALLS -> calls(activity, container, list);
			case SECTION_TRANSLATE -> {
				if (ru.rezvorck.valence.translate.Translate.available(activity)) {
					translate(activity, container, list);
				}
			}
			default -> about(activity, container, list);
		}
	}

	private static String downloaded(Context context, ru.rezvorck.valence.media.Downloads.Kind kind) {
		return android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.media.Downloads.size(context, kind))
				+ ", " + ru.rezvorck.valence.media.Downloads.percent(context, kind) + " %";
	}

	private static void refreshStorage(List<View> rows, Context context) {
		for (int i = 0; i < rows.size() && i < ru.rezvorck.valence.media.Downloads.Kind.values().length; i++) {
			((TextView) rows.get(i).findViewById(android.R.id.text2)).setText(downloaded(context, ru.rezvorck.valence.media.Downloads.Kind.values()[i]));
		}
	}

	public static void refreshSoundRow(Context context, ViewGroup list, String tag, int kind) {
		View row = list == null ? null : list.findViewWithTag(tag);
		if (row != null) {
			((TextView) row.findViewById(android.R.id.text2)).setText(ru.rezvorck.valence.notification.Sounds.name(context, kind));
		}
	}

	public static void refreshSyncRow(Context context, AppContainer container, ViewGroup list) {
		View row = list == null ? null : list.findViewWithTag(SYNC_ROW);
		if (row != null) {
			((TextView) row.findViewById(android.R.id.text2)).setText(syncStateText(context, container.syncEngine()));
		}
	}

	public static final String BACKGROUND_ROW = "background";
	public static final int REQUEST_BACKGROUND = 48;

	public static String pickName(android.content.ContentResolver resolver, android.net.Uri uri) {
		String name = null;
		try (android.database.Cursor cursor = resolver.query(uri, null, null, null, null)) {
			if (cursor != null && cursor.moveToFirst()) {
				int column = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
				if (column >= 0) {
					name = cursor.getString(column);
				}
			}
		} catch (Exception ignored) {
		}
		return name == null ? "" : name.replaceAll("\\.[A-Za-z0-9]{1,5}$", "");
	}

	public static final String BATTERY_ROW = "battery";
	public static final int REQUEST_BATTERY = 49;

	private static boolean backgroundAllowed(Context context) {
		android.os.PowerManager manager = context.getSystemService(android.os.PowerManager.class);
		return manager == null || manager.isIgnoringBatteryOptimizations(context.getPackageName());
	}

	private static String batterySummary(Context context) {
		return context.getString(backgroundAllowed(context) ? R.string.settings_battery_ok : R.string.settings_battery_ask);
	}

	public static void refreshBatteryRow(Context context, ViewGroup list) {
		View row = list == null ? null : list.findViewWithTag(BATTERY_ROW);
		if (row != null) {
			((TextView) row.findViewById(android.R.id.text2)).setText(batterySummary(context));
		}
	}

	private static void askBackground(Activity activity) {
		Intent intent;
		if (backgroundAllowed(activity)) {
			intent = new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + activity.getPackageName()));
		} else {
			intent = new Intent("android.settings.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", android.net.Uri.parse("package:" + activity.getPackageName()));
		}
		try {
			activity.startActivityForResult(intent, REQUEST_BATTERY);
		} catch (android.content.ActivityNotFoundException e) {
			Logger.w(THEME_TAG, "the background permission page is not on this device", e);
		}
	}

	private static final int BACKGROUND_PX = 1600;

	private static String chatBackgroundName(Context context, Settings settings) {
		return context.getString(settings.chatBackground().isEmpty() ? R.string.chat_background_default : R.string.chat_background_custom);
	}

	public static void refreshBackgroundRow(Context context, Settings settings, ViewGroup list) {
		View row = list == null ? null : list.findViewWithTag(BACKGROUND_ROW);
		if (row != null) {
			((TextView) row.findViewById(android.R.id.text2)).setText(chatBackgroundName(context, settings));
		}
	}

	private static void pickChatBackground(Activity activity, Settings settings) {
		String[] items = {activity.getString(R.string.chat_background_default), activity.getString(R.string.chat_background_pick)};
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_chat_background)
				.setItems(items, (dialog, which) -> {
					dialog.dismiss();
					if (which == 0) {
						if (!settings.chatBackground().isEmpty()) {
							deleteChatBackground(activity, settings.chatBackground());
							settings.setChatBackground("");
							Logger.i(THEME_TAG, "the chat background is the default pattern again");
						}
						refreshBackgroundRow(activity, settings, activity.findViewById(R.id.settings_list));
						return;
					}
					Intent intent = new Intent(Intent.ACTION_GET_CONTENT)
							.addCategory(Intent.CATEGORY_OPENABLE)
							.setType("image/*");
					try {
						activity.startActivityForResult(intent, REQUEST_BACKGROUND);
					} catch (android.content.ActivityNotFoundException e) {
						android.widget.Toast.makeText(activity, R.string.chat_background_failed, android.widget.Toast.LENGTH_SHORT).show();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	public static void chatBackgroundPicked(Activity activity, Intent data) {
		if (data == null || data.getData() == null) {
			return;
		}
		android.net.Uri uri = data.getData();
		AppContainer container = ValenceApp.container(activity);
		Settings settings = container.settings();
		container.executors().io.execute(() -> {
			try (java.io.InputStream in = activity.getContentResolver().openInputStream(uri)) {
				if (in == null) {
					throw new IOException("unreadable " + uri);
				}
				android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options();
				bounds.inJustDecodeBounds = true;
				android.graphics.BitmapFactory.decodeStream(in, null, bounds);
				try (java.io.InputStream again = activity.getContentResolver().openInputStream(uri)) {
					int sample = 1;
					while (Math.max(bounds.outWidth, bounds.outHeight) / sample > BACKGROUND_PX) {
						sample *= 2;
					}
					android.graphics.BitmapFactory.Options options = new android.graphics.BitmapFactory.Options();
					options.inSampleSize = sample;
					android.graphics.Bitmap bitmap = android.graphics.BitmapFactory.decodeStream(again, null, options);
					if (bitmap == null) {
						throw new IOException("not a picture");
					}
					File folder = new File(activity.getFilesDir(), "backgrounds");
					if (!folder.isDirectory() && !folder.mkdirs()) {
						throw new IOException("no folder for the background");
					}
					String name = System.currentTimeMillis() + ".jpg";
					File file = new File(folder, name);
					try (FileOutputStream out = new FileOutputStream(file)) {
						if (!bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out)) {
							throw new IOException("the picture could not be written");
						}
					} finally {
						bitmap.recycle();
					}
					String before = settings.chatBackground();
					if (!before.isEmpty() && !before.equals(name)) {
						deleteChatBackground(activity, before);
					}
					settings.setChatBackground(name);
					Logger.i(THEME_TAG, "the chat background is a picture of the user's (" + bounds.outWidth + "x" + bounds.outHeight + ")");
					container.executors().postToMain(() -> refreshBackgroundRow(activity, settings, activity.findViewById(R.id.settings_list)));
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(THEME_TAG, "the chosen chat background could not be read", e);
				container.executors().postToMain(() -> android.widget.Toast.makeText(activity, R.string.chat_background_failed, android.widget.Toast.LENGTH_SHORT).show());
			}
		});
	}

	private static void pruneTempFiles(Context context) {
		File[] entries = context.getCacheDir().listFiles();
		if (entries == null) {
			return;
		}
		long dayAgo = System.currentTimeMillis() - 24 * 3600_000L;
		for (File entry : entries) {
			String name = entry.getName();
			if (entry.isDirectory()) {
				if ("Crash Reports".equals(name)) {
					deleteTree(entry);
				} else if (name.matches("[0-9]+") && (entry.listFiles() == null || entry.listFiles().length == 0)) {
					deleteTree(entry);
				}
			} else if (entry.lastModified() < dayAgo && (name.startsWith("avatar-") || name.startsWith("room-avatar-") || name.startsWith("thumbnail")
					|| name.startsWith("encrypted") || name.startsWith("pack-") || name.endsWith(".part") || name.endsWith(".enc"))) {
				entry.delete();
			}
		}
	}

	private static void deleteTree(File file) {
		File[] children = file.listFiles();
		if (children != null) {
			for (File child : children) {
				deleteTree(child);
			}
		}
		file.delete();
	}

	private static void clearCache(Context context, AppContainer container, View cacheRow) {
		Settings settings = container.settings();

		boolean calling = ru.rezvorck.valence.call.Calls.openRoom() != null;
		container.executors().io.execute(() -> {
			ru.rezvorck.valence.media.Downloads.clearCache(context);
			pruneTempFiles(context);
			if (!calling) {
				deleteTree(new File(context.getCacheDir(), "WebView"));
				container.executors().postToMain(() -> android.webkit.WebStorage.getInstance().deleteAllData());
			}
			boolean archive = ru.rezvorck.valence.translate.Module.forgetArchive(context);
			boolean fonts = Fonts.forget(context);
			if (fonts) {
				container.executors().postToMain(BaseActivity::recreateAllForAppearance);
			}
			int backgrounds = 0;
			String kept = settings.chatBackground();
			File[] earlier = new File(context.getFilesDir(), "backgrounds").listFiles((dir, name) -> !name.equals(kept));
			if (earlier != null) {
				for (File file : earlier) {
					if (file.delete()) {
						backgrounds++;
					}
				}
			}
			settings.clearRecents();
			long bytes = ru.rezvorck.valence.media.Downloads.cacheSize(context);
			container.executors().postToMain(() -> {
				if (cacheRow.isAttachedToWindow()) {
					((TextView) cacheRow.findViewById(android.R.id.text2)).setText(android.text.format.Formatter.formatShortFileSize(context, bytes));
				}
				Toast.makeText(context, R.string.settings_cache_cleared, Toast.LENGTH_SHORT).show();
			});
			Logger.i(TAG, "the cache is cleared: " + (archive ? "the archive, " : "") + (fonts ? "the fonts, " : "") + backgrounds + " background(s), the recents");
		});
	}

	private static void deleteChatBackground(Context context, String name) {
		File file = new File(new File(context.getFilesDir(), "backgrounds"), name);
		if (file.exists() && !file.delete()) {
			Logger.w(THEME_TAG, "the earlier chat background could not be deleted");
		}
	}

	private static void appearance(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();

		row(activity, list, R.string.settings_theme, themeName(activity, settings.themeMode()), (dialog, which) -> pickTheme(activity, settings));
		row(activity, list, R.string.settings_accent, activity.getString(settings.accent().nameRes), (dialog, which) -> pickAccent(activity, settings));
		row(activity, list, R.string.settings_text_size, textSizeName(activity, settings.fontScale()), (dialog, which) -> pickTextSize(activity, settings));
		row(activity, list, R.string.settings_font, Fonts.name(activity, settings), (dialog, which) -> Fonts.pick(activity, settings));

		View background = row(activity, list, R.string.settings_chat_background, chatBackgroundName(activity, settings), (dialog, which) -> pickChatBackground(activity, settings));
		background.setTag(BACKGROUND_ROW);

		switchRow(activity, list, R.string.settings_portrait, R.string.settings_portrait_summary, settings.portraitOnly(), true, checked -> {
			settings.setPortraitOnly(checked);
			BaseActivity.applyOrientation();
			Logger.i(THEME_TAG, "portrait only: " + checked);
		});
	}

	private static void data(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();
		Context context = activity;

		View[] cacheRow = new View[1];
		cacheRow[0] = row(activity, list, R.string.settings_cache, android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.media.Downloads.cacheSize(context)),
				(dialog, which) -> {
					clearCache(context, container, cacheRow[0]);
				});

		List<View> kindRows = new ArrayList<>();
		int[] titles = {R.string.settings_storage_images, R.string.settings_storage_video, R.string.settings_storage_audio, R.string.settings_storage_files};
		for (int i = 0; i < titles.length; i++) {
			ru.rezvorck.valence.media.Downloads.Kind kind = ru.rezvorck.valence.media.Downloads.Kind.values()[i];
			kindRows.add(row(activity, list, titles[i], downloaded(context, kind), (dialog, which) -> {
				ru.rezvorck.valence.media.Downloads.clear(context, kind);
				refreshStorage(kindRows, context);
				Logger.i(TAG, "the downloaded " + kind.name().toLowerCase(java.util.Locale.ROOT) + " are cleared");
				android.widget.Toast.makeText(activity, R.string.settings_storage_cleared, android.widget.Toast.LENGTH_SHORT).show();
			}));
		}
		View[] all = new View[1];
		all[0] = row(activity, list, R.string.settings_storage_clear, android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.media.Downloads.size(context)), (dialog, which) -> {
			ru.rezvorck.valence.media.Downloads.clearAll(context);
			refreshStorage(kindRows, context);
			((TextView) all[0].findViewById(android.R.id.text2)).setText(android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.media.Downloads.size(context)));
			Logger.i(TAG, "the downloaded data is cleared");
			android.widget.Toast.makeText(activity, R.string.settings_storage_cleared, android.widget.Toast.LENGTH_SHORT).show();
		});

		String[] media = activity.getResources().getStringArray(R.array.media_autoload_names);
		row(activity, list, R.string.settings_media, media[settings.mediaAutoLoad().ordinal()], (dialog, which) -> {
			String[] items = activity.getResources().getStringArray(R.array.media_autoload_names);
			new AlertDialog.Builder(activity)
					.setTitle(R.string.settings_media)
					.setSingleChoiceItems(items, settings.mediaAutoLoad().ordinal(), (d, choice) -> {
						d.dismiss();
						if (choice != settings.mediaAutoLoad().ordinal()) {
							settings.setMediaAutoLoad(Settings.MediaAutoLoad.values()[choice]);
							activity.recreate();
						}
					})
					.setNegativeButton(android.R.string.cancel, null)
					.show();
		});
	}

	private static void calls(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();

		View ringtone = row(activity, list, R.string.settings_call_ringtone, ru.rezvorck.valence.notification.Sounds.name(activity, ru.rezvorck.valence.notification.Sounds.RINGTONE), (dialog, which) -> ru.rezvorck.valence.notification.Sounds.pick(activity, ru.rezvorck.valence.notification.Sounds.RINGTONE, ru.rezvorck.valence.notification.Sounds.PICK_RINGTONE));
		ringtone.setTag(ru.rezvorck.valence.notification.Sounds.RINGTONE_ROW);

		boolean own = !settings.callServer().equals(ru.rezvorck.valence.matrix.model.ElementCallUrl.DEFAULT_SERVER);
		View callServer = row(activity, list, R.string.settings_call_server, callServerName(activity, settings), null);
		Runnable[] editServer = new Runnable[1];

		editServer[0] = () -> InlineEdit.start(activity, (ViewGroup) callServer, new View[] {callServer.findViewById(android.R.id.text2)}, editServer[0],
			"", own ? settings.callServer() : ru.rezvorck.valence.matrix.model.ElementCallUrl.UPSTREAM, false,
			android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI, new int[] {8, 4, 4, 4}, true, value -> {
				if (value.isEmpty()) {
					value = ru.rezvorck.valence.matrix.model.ElementCallUrl.DEFAULT_SERVER;
				}
				if (!value.startsWith("https://")) {
					android.widget.Toast.makeText(activity, R.string.settings_call_server_invalid, android.widget.Toast.LENGTH_SHORT).show();
					return;
				}
				if (!value.equals(settings.callServer())) {
					settings.setCallServer(value);
					activity.recreate();
				}
		});

		String[] servers = {activity.getString(R.string.settings_call_server_default), activity.getString(R.string.settings_call_server_own)};
		callServer.setOnClickListener(view -> new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_call_server)
				.setSingleChoiceItems(servers, own ? 1 : 0, (dialog, which) -> {
					dialog.dismiss();
					if (which == 1) {
						editServer[0].run();
						return;
					}
					if (own) {
						settings.setCallServer("");
						activity.recreate();
					}
				})
				.show());
	}

	private static void notifications(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();
		Session session = container.sessions().get();
		SyncEngine engine = container.syncEngine();

		switchRow(activity, list, R.string.settings_background_sync, R.string.settings_background_sync_summary,
				settings.backgroundSync(), session != null, checked -> {
					settings.setBackgroundSync(checked);
					container.applyBackgroundSyncSetting();
				});

		View[] batteryRow = new View[1];
		batteryRow[0] = row(activity, list, R.string.settings_battery, batterySummary(activity), (dialog, which) -> askBackground(activity));
		batteryRow[0].setTag(BATTERY_ROW);

		View push = row(activity, list, R.string.settings_push, pushState(activity, container), (dialog, which) -> pickPush(activity, container, list));
		push.setTag(PUSH_ROW);

		View sound = row(activity, list, R.string.settings_notification_sound, ru.rezvorck.valence.notification.Sounds.name(activity, ru.rezvorck.valence.notification.Sounds.NOTIFICATION), (dialog, which) -> ru.rezvorck.valence.notification.Sounds.pick(activity, ru.rezvorck.valence.notification.Sounds.NOTIFICATION, ru.rezvorck.valence.notification.Sounds.PICK_NOTIFICATION));
		sound.setTag(ru.rezvorck.valence.notification.Sounds.NOTIFICATION_ROW);

		View sync = row(activity, list, R.string.settings_sync, syncStateText(activity, engine), null);
		sync.setTag(SYNC_ROW);
	}

	private static void security(Activity activity, AppContainer container, ViewGroup list) {
		if (container.sessions().get() == null) {
			return;
		}

		row(activity, list, R.string.settings_recovery, null, (dialog, which) -> activity.startActivity(RecoveryKeyActivity.intent(activity)));
		row(activity, list, R.string.settings_keys_import, null, (dialog, which) -> KeyFiles.pickImport(activity));
		row(activity, list, R.string.settings_keys_export, null, (dialog, which) -> KeyFiles.pickExport(activity));
		row(activity, list, R.string.settings_devices, null, (dialog, which) -> activity.startActivity(DeviceVerification.devicesIntent(activity)));

		final View[] ignoredRow = new View[1];
		ignoredRow[0] = row(activity, list, R.string.settings_ignored, "", (dialog, which) -> pickIgnored(activity, container, ignoredRow[0]));
		updateIgnoredCount(container, ignoredRow[0]);
	}

	private static boolean updateAsked;

	private static void askModuleUpdate(Activity activity, Context context, View state) {
		String have = ru.rezvorck.valence.translate.Translate.installedVersion(context);
		String size = android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.translate.Translate.updateBytes(context));
		new AlertDialog.Builder(activity)
				.setTitle(R.string.translate_update_title)
				.setMessage(have == null || ru.rezvorck.valence.translate.Translate.version().equals(have) ? activity.getString(R.string.translate_tampered_text, size)
					: activity.getString(R.string.translate_update_text, have == null ? "?" : have, ru.rezvorck.valence.translate.Translate.version(), size))
				.setPositiveButton(R.string.translate_update_download, (dialog, which) -> ru.rezvorck.valence.translate.Module.install(context, percent -> {
					if (state != null) {
						((TextView) state).setText(activity.getString(R.string.settings_translate_progress, percent));
					}
				}, () -> activity.runOnUiThread(() -> new AlertDialog.Builder(activity)
						.setTitle(R.string.translate_update_done_title)
						.setMessage(R.string.translate_update_done_text)
						.setPositiveButton(R.string.translate_update_restart, (d, w) -> restartApp(context))
						.setNegativeButton(R.string.translate_update_later, null)
						.show()), failure -> activity.runOnUiThread(() -> Toast.makeText(activity, activity.getString(R.string.settings_translate_download_failed), Toast.LENGTH_LONG).show())))
				.setNegativeButton(R.string.translate_update_later, null)
				.show();
	}

	public static void restartApp(Context context) {
		android.content.Context app = context.getApplicationContext();
		android.content.Intent launch = app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());
		if (launch != null) {
			launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
			app.startActivity(launch);
		}
		Logger.i("App", "the app restarts for the new translator module");
		Runtime.getRuntime().exit(0);
	}

	private static void translate(Activity activity, AppContainer container, ViewGroup list) {
		Settings settings = container.settings();
		Context context = activity;
		if (ru.rezvorck.valence.translate.Translate.enabled(context) && ru.rezvorck.valence.translate.Translate.outdated(context) && !updateAsked) {
			updateAsked = true;
			askModuleUpdate(activity, context, null);
		}
		View[] switchRow = new View[1];
		switchRow[0] = switchRow(activity, list, R.string.settings_translate_switch, 0, ru.rezvorck.valence.translate.Translate.enabled(context), true, checked -> {
			android.widget.Switch toggle = switchRow[0].findViewById(R.id.switch_view);
			TextView state = switchRow[0].findViewById(android.R.id.text2);
			if (checked) {
				Runnable install = () -> {
					toggle.setEnabled(false);
					state.setText(R.string.settings_translate_installing);
					ru.rezvorck.valence.translate.Translate.enable(context, percent -> state.setText(activity.getString(R.string.settings_translate_progress, percent)), activity::recreate, reason -> {
						toggle.setEnabled(true);
						toggle.setChecked(false);
						state.setText(R.string.settings_translate_download_failed);
					});
				};

				if (!ru.rezvorck.valence.translate.Translate.downloaded(context)) {
					new AlertDialog.Builder(activity)
							.setTitle(R.string.settings_translate_confirm_title)
							.setMessage(R.string.settings_translate_confirm_text)
							.setPositiveButton(R.string.settings_translate_confirm_download, (dialog, which) -> install.run())
							.setNegativeButton(android.R.string.cancel, (dialog, which) -> toggle.setChecked(false))
							.setOnCancelListener(dialog -> toggle.setChecked(false))
							.show();
					return;
				}
				install.run();
			} else if (ru.rezvorck.valence.translate.Translate.enabled(context)) {
				ru.rezvorck.valence.translate.Translate.disable(context);
				activity.recreate();
			}
		});
		TextView summary = switchRow[0].findViewById(android.R.id.text2);
		summary.setVisibility(View.VISIBLE);

		boolean installed = ru.rezvorck.valence.translate.Translate.installed(context);
		summary.setText(ru.rezvorck.valence.translate.Translate.outdated(context) ? (ru.rezvorck.valence.translate.Translate.installedVersion(context) == null || ru.rezvorck.valence.translate.Translate.version().equals(ru.rezvorck.valence.translate.Translate.installedVersion(context)) ? activity.getString(R.string.settings_translate_tampered) : activity.getString(R.string.settings_translate_outdated, ru.rezvorck.valence.translate.Translate.installedVersion(context) == null ? "?" : ru.rezvorck.valence.translate.Translate.installedVersion(context), ru.rezvorck.valence.translate.Translate.version()))
				: installed ? activity.getString(R.string.settings_translate_installed, android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.translate.Translate.installedBytes(context)))
				: ru.rezvorck.valence.translate.Translate.downloaded(context) ? activity.getString(R.string.settings_translate_downloaded, android.text.format.Formatter.formatShortFileSize(context, ru.rezvorck.valence.translate.Translate.downloadedBytes(context)))
				: activity.getString(R.string.settings_translate_download_size));
		if (!ru.rezvorck.valence.translate.Translate.ready(context)) {
			return;
		}

		View[] languageRow = new View[1];
		languageRow[0] = row(activity, list, R.string.settings_translate_language, translateLanguageName(activity), (dialog, which) -> pickTranslateLanguage(activity, settings, languageRow[0]));
		switchRow(activity, list, R.string.settings_translate_wifi, 0, settings.translatorWifi(), true, checked -> settings.setTranslatorWifi(checked));

		LinearLayout models = new LinearLayout(activity);
		models.setOrientation(LinearLayout.VERTICAL);
		list.addView(models);
		showModels(activity, models);
	}

	private static String translateLanguageName(Context context) {
		Settings settings = ValenceApp.container(context).settings();
		if ("system".equals(settings.translatorTarget())) {
			String name = ru.rezvorck.valence.translate.Translate.languageName(ru.rezvorck.valence.translate.Translate.targetTag(context));

			return ru.rezvorck.valence.translate.Translate.systemUnsupported(context) ? context.getString(R.string.settings_translate_system_unsupported, name)
					: context.getString(R.string.settings_translate_app_language, name);
		}
		return ru.rezvorck.valence.translate.Translate.languageName(settings.translatorTarget());
	}

	private static void pickTranslateLanguage(Activity activity, Settings settings, View row) {
		List<String> tags = ru.rezvorck.valence.translate.Translate.languages(activity);
		String[] items = new String[tags.size() + 1];
		items[0] = translateLanguageName(activity);
		int checked = 0;
		for (int i = 0; i < tags.size(); i++) {
			items[i + 1] = ru.rezvorck.valence.translate.Translate.languageName(tags.get(i));
			if (tags.get(i).equals(settings.translatorTarget())) {
				checked = i + 1;
			}
		}
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_translate_language)
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					settings.setTranslatorTarget(which == 0 ? "system" : tags.get(which - 1));
					((TextView) row.findViewById(android.R.id.text2)).setText(translateLanguageName(activity));
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static void showModels(Activity activity, LinearLayout block) {
		ru.rezvorck.valence.translate.Translate.models(activity, (models, bytes) -> {
			block.removeAllViews();
			String caption = activity.getString(R.string.settings_translate_models) + ", " + (models.isEmpty() ? activity.getString(R.string.settings_translate_no_models)
					: activity.getResources().getQuantityString(R.plurals.translate_models, models.size(), models.size()) + ", " + android.text.format.Formatter.formatShortFileSize(activity, bytes));
			block.addView(caption(activity, caption));
			for (ru.rezvorck.valence.translate.Engine.Model model : models) {
				block.addView(modelRow(activity, block, model));
			}
		});
	}

	private static View modelRow(Activity activity, LinearLayout block, ru.rezvorck.valence.translate.Engine.Model model) {
		Context context = activity;
		LinearLayout row = new LinearLayout(context);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);
		row.setPadding(dp(context, 16), dp(context, 6), dp(context, 4), dp(context, 6));
		TextView name = new TextView(context);
		name.setText(model.name());
		name.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
		name.setTextColor(textColorPrimary(context));
		row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

		boolean english = "en".equals(model.tag());
		if (!english) {
			TextView size = new TextView(context);
			size.setText(android.text.format.Formatter.formatShortFileSize(context, model.bytes()));
			size.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
			size.setTextColor(textColorSecondary(context));
			row.addView(size, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		if (english) {
			row.setPadding(dp(context, 16), dp(context, 6), dp(context, 16), dp(context, 6));
			return row;
		}
		ImageView delete = new ImageView(context);
		delete.setImageResource(R.drawable.ic_delete);
		delete.setImageTintList(android.content.res.ColorStateList.valueOf(textColorSecondary(context)));
		delete.setContentDescription(context.getString(R.string.settings_translate_model_delete, model.name()));
		int target = dp(context, 48);
		delete.setLayoutParams(new LinearLayout.LayoutParams(target, target));
		int pad = dp(context, 12);
		delete.setPadding(pad, pad, pad, pad);
		delete.setBackgroundResource(selectableBorderless(context));
		delete.setOnClickListener(view -> ru.rezvorck.valence.translate.Translate.delete(activity, model.tag(), () -> {
			Logger.i("Translate", "a model is deleted: " + model.tag());
			Toast.makeText(activity, R.string.settings_translate_model_deleted, Toast.LENGTH_SHORT).show();
			showModels(activity, block);
		}, e -> Toast.makeText(activity, R.string.settings_translate_model_kept, Toast.LENGTH_SHORT).show()));
		row.addView(delete);
		return row;
	}

	private static void about(Activity activity, AppContainer container, ViewGroup list) {
		aboutHeader(activity, container, list);
		row(activity, list, R.string.update_check, null, (dialog, which) -> ru.rezvorck.valence.util.Updates.check(activity, true, tag -> {
			if (tag == null) {
				android.widget.Toast.makeText(activity, activity.getString(R.string.update_none, container.versionName()), android.widget.Toast.LENGTH_SHORT).show();
			} else {
				ru.rezvorck.valence.util.Updates.open(activity, ru.rezvorck.valence.util.Updates.RELEASES + "/tag/" + tag);
			}
		}));
		row(activity, list, R.string.settings_website, ServerName.withoutScheme(SITE), (dialog, which) -> open(activity, SITE));
		row(activity, list, R.string.settings_privacy, null, (dialog, which) -> open(activity, SITE + "privacy.html"));
		row(activity, list, R.string.settings_terms, null, (dialog, which) -> open(activity, SITE + "terms.html"));

		row(activity, list, R.string.settings_license, activity.getString(R.string.settings_license_value), (dialog, which) -> open(activity, "https://github.com/rezvorck/valence/blob/main/LICENSE"));

		row(activity, list, R.string.settings_log, null,
				(dialog, which) -> activity.startActivity(new android.content.Intent(activity, ru.rezvorck.valence.ui.LogActivity.class)));
		row(activity, list, R.string.about_contact, AUTHOR_ID, (dialog, which) -> open(activity, "https://matrix.to/#/" + AUTHOR_ID));

		header(activity, list, R.string.about_support);

		for (int[] wallet : new int[][] {{R.drawable.ic_usdt_trc20, R.string.about_usdt_address, R.string.about_usdt_network}}) {
			walletRow(activity, list, wallet[0], wallet[1], wallet[2]);
		}
	}

	private static final String AUTHOR_ID = "@rezvorck:matrix.org";

	private static void aboutHeader(Activity activity, AppContainer container, ViewGroup list) {
		Context context = activity;
		LinearLayout head = new LinearLayout(context);
		head.setOrientation(LinearLayout.VERTICAL);
		head.setGravity(Gravity.CENTER_HORIZONTAL);
		int pad = dp(context, 24);
		head.setPadding(pad, dp(context, 40), pad, dp(context, 16));
		android.widget.ImageView logo = new android.widget.ImageView(context);
		logo.setImageResource(R.drawable.ic_app_logo);
		logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
		int size = dp(context, 112);
		logo.setOutlineProvider(new ViewOutlineProvider() {
			@Override
			public void getOutline(View view, Outline outline) {
				outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), dp(context, 26));
			}
		});
		logo.setClipToOutline(true);
		head.addView(logo, new LinearLayout.LayoutParams(size, size));
		TextView name = new TextView(context);
		name.setText(R.string.app_name);
		name.setTextAppearance(android.R.style.TextAppearance_Material_Headline);
		name.setTextColor(textColorPrimary(context));
		name.setPadding(0, dp(context, 16), 0, 0);
		head.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		TextView version = new TextView(context);
		version.setText(activity.getString(R.string.about_version, container.versionName()));
		version.setTextAppearance(android.R.style.TextAppearance_Material_Caption);
		version.setTextColor(textColorSecondary(context));
		version.setPadding(0, dp(context, 2), 0, 0);
		head.addView(version, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		TextView tagline = new TextView(context);
		tagline.setText(R.string.about_tagline);
		tagline.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
		tagline.setTextColor(textColorSecondary(context));
		tagline.setGravity(Gravity.CENTER);
		tagline.setPadding(dp(context, 8), dp(context, 14), dp(context, 8), 0);
		head.addView(tagline, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		list.addView(head);
	}

	private static void header(Activity activity, ViewGroup list, int titleRes) {
		list.addView(caption(activity, activity.getString(titleRes)), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
	}

	private static TextView caption(Context context, String text) {
		TextView title = new TextView(context);
		title.setText(text);
		title.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		title.setTextColor(textColorSecondary(context));
		title.setPadding(dp(context, 16), dp(context, 24), dp(context, 16), dp(context, 4));
		return title;
	}

	private static void walletRow(Activity activity, ViewGroup list, int iconRes, int addressRes, int networkRes) {
		String address = activity.getString(addressRes);
		View row = LayoutInflater.from(activity).inflate(R.layout.item_wallet, list, false);
		android.widget.ImageView icon = row.findViewById(R.id.icon);
		icon.setImageResource(iconRes);
		icon.setContentDescription(activity.getString(networkRes));
		android.widget.EditText field = row.findViewById(R.id.address);
		field.setText(address);
		glassField(field, activity);
		row.findViewById(R.id.copy).setOnClickListener(view -> copy(activity, address));
		row.setOnClickListener(view -> copy(activity, address));
		list.addView(row);
	}

	public static void openAccountManagement(Activity activity, AppContainer container, @Nullable String action, @Nullable String deviceId) {
		Session session = container.sessions().get();
		if (session == null) {
			return;
		}
		container.executors().network.execute(() -> {
			String url = null;
			String domain = session.userId().substring(session.userId().indexOf(':') + 1);
			String issuer = session.isOidc() ? session.oidcIssuer() : null;
			if (issuer == null) {
				try {
					issuer = container.discovery().resolve(domain).authIssuer();
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "the account service of " + domain + " is unknown; the web client's settings open", e);
				}
			}
			if (issuer == null) {
				issuer = "https://account." + domain + "/";
			}
			try {
				OidcProvider provider = container.oidc().discover(issuer);
				String base = provider.accountManagementUri();
				if (base != null) {
					url = base;
					if (action != null && provider.accountManagementActions().contains(action)) {
						url = accountAction(base, action, deviceId);
					}
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "no account service at " + issuer + "; the web client's settings open");
			}
			if (url == null) {
				url = "https://app.element.io/#/user/" + session.userId() + "/settings";
			}
			String target = url;
			Logger.i(TAG, "the account page opens: " + (target.startsWith("https://app.element.io") ? "the web client" : "the server's account service") + (action == null ? "" : ", " + action) + (deviceId == null ? "" : ", device " + deviceId));
			container.executors().postToMain(() -> {
				if (activity.isDestroyed() || activity.isFinishing()) {
					return;
				}
				try {
					activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(target)));
				} catch (android.content.ActivityNotFoundException e) {
					Toast.makeText(activity, R.string.no_browser, Toast.LENGTH_SHORT).show();
				}
			});
		});
	}

	private static String accountAction(String base, String action, @Nullable String deviceId) {
		java.net.URL url;
		try {
			url = new java.net.URL(base);
		} catch (java.net.MalformedURLException e) {
			return ServerName.trimSlash(base) + "/" + action;
		}
		String origin = url.getProtocol() + "://" + url.getHost() + (url.getPort() > 0 ? ":" + url.getPort() : "");
		if ("org.matrix.device_delete".equals(action) || "org.matrix.device_view".equals(action) || "org.matrix.sessions_list".equals(action)) {
			return origin + url.getPath().replaceFirst("/$", "") + "/sessions";
		}
		return ServerName.trimSlash(base) + "/" + action;
	}

	public static void setUserIgnored(AppContainer container, Activity activity, String userId, String name, boolean ignored, Runnable onDone) {
		container.executors().network.execute(() -> {
			try {
				AccountDataApi data = new AccountDataApi(container.api(), container.sessions().get() == null ? null : container.sessions().get().userId());
				JsonObject content = data.get(IgnoredUsers.TYPE);
				JsonObject updated = IgnoredUsers.with(content, userId, ignored);
				data.put(IgnoredUsers.TYPE, updated);
				container.executors().db.execute(() -> {
					ru.rezvorck.valence.sync.SyncReducer.storeAccountData(container.database(), IgnoredUsers.TYPE, updated);
					container.db().touch("events", "rooms");
				});
				Logger.i(TAG, (ignored ? "ignored: " : "no longer ignored: ") + userId);
				container.executors().postToMain(() -> {
					if (!activity.isDestroyed()) {
						Toast.makeText(activity, activity.getString(ignored ? R.string.member_ignored : R.string.member_unignored, name), Toast.LENGTH_SHORT).show();
					}
					if (onDone != null) {
						onDone.run();
					}
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the ignored list could not be changed", e);
				container.executors().postToMain(() -> {
					if (!activity.isDestroyed()) {
						Toast.makeText(activity, activity.getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
					}
				});
			}
		});
	}

	public static void copy(Context context, String text) {
		android.content.ClipboardManager clipboard = (android.content.ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
		if (clipboard != null) {
			clipboard.setPrimaryClip(android.content.ClipData.newPlainText("address", text));
			android.widget.Toast.makeText(context, R.string.message_copied, android.widget.Toast.LENGTH_SHORT).show();
		}
	}

	private static void updateIgnoredCount(AppContainer container, View row) {
		AppContainer dependencies = container;
		container.executors().db.execute(() -> {
			int count = ru.rezvorck.valence.data.Ignored.users(dependencies.database()).size();
			container.executors().postToMain(() -> {
				TextView value = row.findViewById(android.R.id.text2);
				value.setVisibility(count == 0 ? View.GONE : View.VISIBLE);
				value.setText(row.getContext().getString(R.string.settings_ignored_count, count));
			});
		});
	}

	private static void pickIgnored(Activity activity, AppContainer container, View row) {
		Session session = container.sessions().get();
		if (session == null) {
			return;
		}
		String self = session.userId();
		container.executors().network.execute(() -> {
			java.util.Set<String> users = null;
			String failure = null;
			try {
				users = ru.rezvorck.valence.matrix.model.IgnoredUsers.of(new ru.rezvorck.valence.matrix.api.AccountDataApi(container.api(), self).get(ru.rezvorck.valence.matrix.model.IgnoredUsers.TYPE));
			} catch (IOException | RuntimeException e) {
				Logger.w("Settings", "the ignored users could not be read", e);
				failure = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
			}
			java.util.Set<String> found = users;
			String error = failure;
			container.executors().postToMain(() -> {
				if (activity.isDestroyed() || activity.isFinishing()) {
					return;
				}
				if (found == null) {
					Toast.makeText(activity, activity.getString(R.string.room_request_failed, error), Toast.LENGTH_LONG).show();
				} else if (found.isEmpty()) {
					Toast.makeText(activity, R.string.settings_ignored_none, Toast.LENGTH_SHORT).show();
				} else {
					String[] ids = found.toArray(new String[0]);
					new AlertDialog.Builder(activity)
							.setTitle(R.string.settings_ignored)
							.setItems(ids, (dialog, which) -> new AlertDialog.Builder(activity)
									.setMessage(activity.getString(R.string.member_unignore_confirm, ids[which]))
									.setPositiveButton(R.string.member_unignore, (d, w) -> unignore(activity, container, row, self, ids[which]))
									.setNegativeButton(android.R.string.cancel, null)
									.show())
							.setNegativeButton(android.R.string.cancel, null)
							.show();
				}
			});
		});
	}

	private static void unignore(Activity activity, AppContainer container, View row, String self, String user) {
		container.executors().network.execute(() -> {
			try {
				ru.rezvorck.valence.matrix.api.AccountDataApi data = new ru.rezvorck.valence.matrix.api.AccountDataApi(container.api(), self);
				data.put(ru.rezvorck.valence.matrix.model.IgnoredUsers.TYPE,
						ru.rezvorck.valence.matrix.model.IgnoredUsers.with(data.get(ru.rezvorck.valence.matrix.model.IgnoredUsers.TYPE), user, false));
				Logger.i("Settings", "no longer ignored: " + user);
				container.executors().postToMain(() -> {
					if (!activity.isDestroyed() && !activity.isFinishing()) {
						Toast.makeText(activity, activity.getString(R.string.member_unignored, user), Toast.LENGTH_SHORT).show();
						updateIgnoredCount(container, row);
					}
				});
			} catch (IOException | RuntimeException e) {
				Logger.w("Settings", "the ignored list could not be changed", e);
				container.executors().postToMain(() -> {
					if (!activity.isDestroyed() && !activity.isFinishing()) {
						Toast.makeText(activity, activity.getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
					}
				});
			}
		});
	}

	private static final String SITE = "https://valence.rezvorck.ru/";

	public static final String RECOVERY_ROW = "recovery";
	public static final String RESTORE_ROW = "restore";
	public static final String SYNC_ROW = "sync";
	public static final String TRANSLATE_ROW = "translate";

	public static String translateDescription(Context context) {
		return ru.rezvorck.valence.translate.Translate.ready(context) ? context.getString(R.string.settings_section_translate_summary) : context.getString(R.string.settings_section_translate_off);
	}
	public static final String PUSH_ROW = "push";
	public static final String CALLS_ROW = "calls";

	public static String callServerName(Context context, Settings settings) {
		return settings.callServer().equals(ru.rezvorck.valence.matrix.model.ElementCallUrl.DEFAULT_SERVER) ? context.getString(R.string.settings_call_server_default)
				: ServerName.withoutScheme(settings.callServer());
	}

	public static void refreshCallsRow(Context context, AppContainer container, ViewGroup list) {
		View row = list == null ? null : list.findViewWithTag(CALLS_ROW);
		if (row != null) {
			((android.widget.TextView) row.findViewById(android.R.id.text2)).setText(callServerName(context, container.settings()));
		}
	}

	public static String syncStateText(Context context, SyncEngine engine) {
		if (engine == null) {
			return "-";
		}
		SyncEngine.State state = engine.state.get();
		return switch (state == null ? SyncEngine.State.IDLE : state) {
			case INITIAL -> context.getString(R.string.sync_state_initial);
			case LIVE -> context.getString(R.string.sync_state_live);
			case OFFLINE -> context.getString(R.string.sync_state_offline);
			case ERROR -> context.getString(R.string.sync_state_error);
			case IDLE -> context.getString(R.string.sync_state_idle);
		};
	}

	private static final float[] TEXT_SCALES = {0.85f, 1f, 1.15f, 1.3f};
	private static final int[] TEXT_SIZE_NAMES = {R.string.text_size_small, R.string.text_size_normal, R.string.text_size_large, R.string.text_size_huge};

	private static String textSizeName(Context context, float scale) {
		int nearest = 0;
		for (int i = 1; i < TEXT_SCALES.length; i++) {
			if (Math.abs(TEXT_SCALES[i] - scale) < Math.abs(TEXT_SCALES[nearest] - scale)) {
				nearest = i;
			}
		}
		return context.getString(TEXT_SIZE_NAMES[nearest]);
	}

	private static void pickTextSize(Activity activity, Settings settings) {
		float current = settings.fontScale();
		int checked = 0;
		for (int i = 0; i < TEXT_SCALES.length; i++) {
			if (TEXT_SCALES[i] == current) {
				checked = i;
			}
		}
		String[] items = new String[TEXT_SCALES.length];
		for (int i = 0; i < items.length; i++) {
			items[i] = activity.getString(TEXT_SIZE_NAMES[i]);
		}
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_text_size)
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					if (TEXT_SCALES[which] != current) {
						settings.setFontScale(TEXT_SCALES[which]);

						if (activity instanceof BaseActivity) {
							BaseActivity.recreateAllForAppearance();
						} else {
							activity.recreate();
						}
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static String themeName(Context context, Settings.ThemeMode mode) {
		return context.getString(switch (mode) {
			case LIGHT -> R.string.settings_theme_light;
			case DARK -> R.string.settings_theme_dark;
			default -> R.string.settings_theme_system;
		});
	}

	public static void refreshPushRow(Context context, AppContainer container, ViewGroup list) {
		View row = list == null ? null : list.findViewWithTag(PUSH_ROW);
		if (row != null) {
			((android.widget.TextView) row.findViewById(android.R.id.text2)).setText(pushState(context, container));
		}
	}

	private static String pushState(Context context, AppContainer container) {
		String distributor = container.settings().pushDistributor();
		if (ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(distributor)) {
			if (container.settings().pushEndpoint() != null) {
				return context.getString(R.string.push_google);
			}
			String failure = container.settings().pushFailure();
			return context.getString(R.string.push_google) + ", " + (failure == null ? context.getString(R.string.push_unregistered) : pushFailureText(context, failure));
		}

		if (distributor.isEmpty() || !ru.rezvorck.valence.push.UnifiedPushConnector.distributors(context).contains(distributor)) {
			return context.getString(R.string.push_off);
		}
		String label = ru.rezvorck.valence.push.UnifiedPushConnector.label(context, distributor);
		if (container.settings().pushEndpoint() != null) {
			return label;
		}
		String failure = container.settings().pushFailure();
		return label + ", " + (failure == null ? context.getString(R.string.push_unregistered) : pushFailureText(context, failure));
	}

	private static String pushFailureText(Context context, String reason) {
		return switch (reason) {
			case "NETWORK" -> context.getString(R.string.push_failed_network);
			case "ACTION_REQUIRED" -> context.getString(R.string.push_failed_action);
			case "INTERNAL_ERROR" -> context.getString(R.string.push_failed_internal);
			case "SILENT" -> context.getString(R.string.push_failed_silent);
			case "RATE_LIMIT" -> context.getString(R.string.push_failed_rate_limit);
			default -> reason;
		};
	}

	private static final long[] PUSH_AGAIN_MS = {5000, 10000, 20000, 35000, 60000, 90000, 120000, 180000};
	private static int pushAsks;
	private static android.os.Handler pushHandler;

	public static void askPushAgain(Context context, AppContainer container, String why) {
		String distributor = container.settings().pushDistributor();
		if (distributor.isEmpty() || ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(distributor) || container.settings().pushEndpoint() != null
				|| container.sessions().get() == null) {
			return;
		}
		if (why.startsWith("the settings") && System.currentTimeMillis() - container.settings().pushFailedAt() < 60_000) {
			return;
		}
		Logger.i("Push", "the distributor " + ru.rezvorck.valence.push.UnifiedPushConnector.label(context, distributor) + " is asked for an endpoint again: " + why);
		if (!why.startsWith("the settings") && (++pushAsks == 3 || pushAsks == 6)) {
			Logger.i("Push", "the distributor is asked anew: unregistered first - a registration it holds silently would never answer");
			ru.rezvorck.valence.push.UnifiedPushConnector.unregister(context.getApplicationContext(), distributor);
		}
		if (!why.startsWith("the settings") && pushAsks == PUSH_AGAIN_MS.length && container.settings().pushFailure() == null) {
			container.settings().setPushFailure("SILENT");
			container.db().touch("push");
			Logger.w("Push", "the distributor answered nothing to " + pushAsks + " asks");
		}
		ru.rezvorck.valence.push.UnifiedPushConnector.register(context.getApplicationContext(), distributor, container.sessions().get().userId());
	}

	private static void pickPush(Activity activity, AppContainer container, ViewGroup list) {
		java.util.List<String> distributors = ru.rezvorck.valence.push.UnifiedPushConnector.distributors(activity);
		boolean google = ru.rezvorck.valence.push.GooglePush.available(activity);
		if (distributors.isEmpty() && !google) {
			new AlertDialog.Builder(activity)
					.setTitle(R.string.settings_push)
					.setMessage(R.string.push_no_distributor)
					.setPositiveButton(android.R.string.ok, null)
					.show();
			return;
		}
		String current = container.settings().pushDistributor();
		boolean googleNow = ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(current) && google;
		if (!current.isEmpty() && !ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(current) && !distributors.contains(current)) {
			current = "";
			container.settings().setPushDistributor("");
			ru.rezvorck.valence.push.Pushers.remove(container);
		}
		final String before = current;
		List<String> items = new ArrayList<>();
		items.add(activity.getString(R.string.push_off));
		if (google) {
			items.add(activity.getString(R.string.push_google));
		}
		for (String distributor : distributors) {
			items.add(ru.rezvorck.valence.push.UnifiedPushConnector.label(activity, distributor));
		}
		int googleIndex = google ? 1 : 0;
		int checked = current.isEmpty() ? 0 : googleNow ? googleIndex : 1 + googleIndex + distributors.indexOf(current);
		new AlertDialog.Builder(activity)
				.setTitle(R.string.push_pick)
				.setSingleChoiceItems(items.toArray(new String[0]), Math.max(0, checked), (dialog, which) -> {
					String chosen = which == 0 ? "" : google && which == googleIndex ? ru.rezvorck.valence.push.GooglePush.PROVIDER : distributors.get(which - 1 - googleIndex);
					dialog.dismiss();
					if (chosen.equals(before)) {
						return;
					}
					if (ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(before)) {
						ru.rezvorck.valence.push.GooglePush.forgetToken();
					} else if (!before.isEmpty()) {
						ru.rezvorck.valence.push.UnifiedPushConnector.unregister(activity, before);
					}
					ru.rezvorck.valence.push.Pushers.remove(container);
					container.settings().setPushDistributor(chosen);
					container.settings().setPushUserChoice(true);
					container.settings().setPushFailure(null);
					container.db().touch("push");
					pushAsks = 0;
					Logger.i("Push", "the push provider is chosen: " + (chosen.isEmpty() ? "off" : ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(chosen)
							? "Google (FCM)" : ru.rezvorck.valence.push.UnifiedPushConnector.label(activity, chosen)) + " (before: " + (before.isEmpty() ? "off" : before) + ")");
					if (ru.rezvorck.valence.push.GooglePush.PROVIDER.equals(chosen)) {
						ru.rezvorck.valence.push.GooglePush.start(container);
					} else if (!chosen.isEmpty()) {
						ru.rezvorck.valence.push.UnifiedPushConnector.unregister(activity, chosen);
						ru.rezvorck.valence.push.UnifiedPushConnector.register(activity, chosen, container.sessions().get() == null ? "" : container.sessions().get().userId());
					}

					if (pushHandler == null) {
						pushHandler = new android.os.Handler(android.os.Looper.getMainLooper());
					}
					pushHandler.removeCallbacksAndMessages(null);
					android.content.Context app = activity.getApplicationContext();
					for (int attempt = 0; attempt < PUSH_AGAIN_MS.length; attempt++) {
						final long delay = PUSH_AGAIN_MS[attempt];
						final String why = "ask " + (attempt + 2) + ", " + (delay / 1000) + " s after the choice";
						pushHandler.postDelayed(() -> askPushAgain(app, container, why), delay);
					}
					list.removeAllViews();
					buildSection(activity, container, list, SECTION_NOTIFICATIONS);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private static void pickTheme(Activity activity, Settings settings) {
		String[] items = { activity.getString(R.string.settings_theme_system), activity.getString(R.string.settings_theme_light), activity.getString(R.string.settings_theme_dark) };
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_theme)
				.setSingleChoiceItems(items, settings.themeMode().ordinal(), (dialog, which) -> {
					settings.setThemeMode(Settings.ThemeMode.values()[which]);
					dialog.dismiss();
					applyThemeChange(activity, settings);
				})
				.show();
	}

	private static void pickAccent(Activity activity, Settings settings) {
		Settings.Accent[] accents = Settings.Accent.values();
		String[] items = new String[accents.length];
		for (int i = 0; i < accents.length; i++) {
			items[i] = activity.getString(accents[i].nameRes);
		}
		new AlertDialog.Builder(activity)
				.setTitle(R.string.settings_accent)
				.setSingleChoiceItems(items, settings.accent().ordinal(), (dialog, which) -> {
				dialog.dismiss();
				if (accents[which] == Settings.Accent.CUSTOM) {
					pickPalette(activity, settings);
					return;
				}
				settings.setAccent(accents[which]);
				applyThemeChange(activity, settings);
				})
				.show();
	}

	private static void pickPalette(Activity activity, Settings settings) {
		int count = Palette.count();
		android.widget.LinearLayout grid = new android.widget.LinearLayout(activity);
		grid.setOrientation(android.widget.LinearLayout.VERTICAL);
		int pad = dp(activity, 8);
		grid.setPadding(pad, 0, pad, 0);
		android.widget.ImageView[] checks = new android.widget.ImageView[count];
		int[] chosen = {-1};
		AlertDialog[] holder = new AlertDialog[1];
		for (int index = 0; index < count; index++) {
			if (index % 6 == 0) {
				android.widget.LinearLayout line = new android.widget.LinearLayout(activity);
				line.setOrientation(android.widget.LinearLayout.HORIZONTAL);
				grid.addView(line, new android.view.ViewGroup.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
			}
			android.widget.LinearLayout line = (android.widget.LinearLayout) grid.getChildAt(grid.getChildCount() - 1);
			android.widget.FrameLayout cell = new android.widget.FrameLayout(activity);
			cell.setLayoutParams(new android.widget.LinearLayout.LayoutParams(0, dp(activity, 56), 1f));
			View swatch = new View(activity);
			android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
			circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
			circle.setColor(Palette.COLOURS[index]);
			circle.setStroke(dp(activity, 1), 0x33000000);
			swatch.setBackground(circle);
			android.widget.FrameLayout.LayoutParams swatchParams = new android.widget.FrameLayout.LayoutParams(dp(activity, 40), dp(activity, 40));
			swatchParams.gravity = Gravity.CENTER;
			cell.addView(swatch, swatchParams);
			android.widget.ImageView check = new android.widget.ImageView(activity);
			check.setImageResource(R.drawable.ic_check);
			check.setImageTintList(android.content.res.ColorStateList.valueOf(0xFFFFFFFF));
			android.widget.FrameLayout.LayoutParams checkParams = new android.widget.FrameLayout.LayoutParams(dp(activity, 20), dp(activity, 20));
			checkParams.gravity = Gravity.CENTER;
			cell.addView(check, checkParams);
			checks[index] = check;
			final int at = index;
			cell.setOnClickListener(view -> {
				chosen[0] = at;
				for (int i = 0; i < count; i++) {
					checks[i].setVisibility(i == at ? View.VISIBLE : View.INVISIBLE);
				}
				settings.setPaletteIndex(at);
				settings.setAccent(Settings.Accent.CUSTOM);
				Logger.i(THEME_TAG, "the custom accent: colour " + at + " of the palette");
				holder[0].dismiss();
				applyThemeChange(activity, settings);
			});
			cell.setContentDescription(String.format("#%06X", Palette.COLOURS[index] & 0xFFFFFF));
			line.addView(cell);
		}
		for (int i = 0; i < count; i++) {
			checks[i].setVisibility(i == chosen[0] ? View.VISIBLE : View.INVISIBLE);
		}
		holder[0] = new AlertDialog.Builder(activity)
				.setTitle(R.string.palette_title)
				.setView(grid)
				.setNegativeButton(android.R.string.cancel, null)
				.create();
		holder[0].show();
	}

	private static boolean night(Context context) {
		return (context.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
	}

	private static void applyThemeChange(Activity activity, Settings settings) {
		Logger.i(THEME_TAG, "theme change: mode=" + settings.themeMode() + " accent=" + settings.accent()
				+ (settings.accent() == Settings.Accent.CUSTOM ? "(" + settings.paletteIndex() + ")" : "")
				+ " system=" + systemNightSetting(activity) + " forced=" + settings.forcedNight(activity)
				+ " activityNight=" + night(activity));
		settings.applyThemeMode(activity);
		if (activity instanceof BaseActivity) {
			BaseActivity.recreateAllForAppearance();
		} else {
			activity.recreate();
		}
	}

	@SuppressWarnings("deprecation")
	private static String systemNightSetting(Context context) {
		UiModeManager manager = context.getSystemService(UiModeManager.class);
		if (manager == null) {
			return "none";
		}
		return switch (manager.getNightMode()) {
			case UiModeManager.MODE_NIGHT_YES -> "always-dark";
			case UiModeManager.MODE_NIGHT_NO -> "always-light";
			case UiModeManager.MODE_NIGHT_AUTO -> "schedule";
			default -> "other(" + manager.getNightMode() + ")";
		};
	}

	private static void open(Activity activity, String url) {
		try {
			activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
		} catch (ActivityNotFoundException noBrowser) {
			Toast.makeText(activity, url, Toast.LENGTH_LONG).show();
		}
	}

	public static int glass(Context context) {
		return (accentColor(context) & 0x00FFFFFF) | 0x12000000;
	}

	public static int chatBackground(Context context) {
		boolean night = (context.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
		return night ? context.getColor(R.color.window) : mix(context.getColor(R.color.window), accentColor(context), 0.12f);
	}

	public static int mix(int a, int b, float t) {
		a &= 0x00FFFFFF;
		b &= 0x00FFFFFF;
		return android.graphics.Color.rgb(Math.round(android.graphics.Color.red(a) * (1 - t) + android.graphics.Color.red(b) * t),
				Math.round(android.graphics.Color.green(a) * (1 - t) + android.graphics.Color.green(b) * t),
				Math.round(android.graphics.Color.blue(a) * (1 - t) + android.graphics.Color.blue(b) * t));
	}

	public static void glassField(android.view.View field, Context context) {
		if (field != null) {
			field.setBackgroundTintList(android.content.res.ColorStateList.valueOf(glass(context)));
		}
	}

	public static android.widget.EditText formField(Context context, boolean multiline) {
		android.widget.EditText field = new android.widget.EditText(context);
		field.setBackgroundResource(R.drawable.bg_input);
		glassField(field, context);

		field.setSingleLine(!multiline);
		int flags = android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
		if (multiline) {
			field.setInputType(flags | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
			field.setMaxLines(3);
			field.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
		} else {
			field.setInputType(flags);
			field.setGravity(android.view.Gravity.CENTER_VERTICAL);
		}
		field.setMinimumHeight(dp(context, 40));
		int horizontal = dp(context, 14);
		field.setPadding(horizontal, dp(context, multiline ? 10 : 0), horizontal, dp(context, multiline ? 10 : 0));
		field.setHintTextColor(textColorSecondary(context));
		field.setTextColor(textColorPrimary(context));
		field.setTextSize(16);
		return field;
	}

	public static int textColorSecondary(Context context) {
		return resolveColor(context, android.R.attr.textColorSecondary);
	}

	public static View dialogFields(Context context, View... fields) {
		android.widget.LinearLayout layout = new android.widget.LinearLayout(context);
		layout.setOrientation(android.widget.LinearLayout.VERTICAL);
		int padding = dp(context, 20);
		layout.setPadding(padding, dp(context, 12), padding, dp(context, 4));
		for (View field : fields) {
			android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
			if (layout.getChildCount() > 0) {
				params.topMargin = dp(context, 10);
			}
			layout.addView(field, params);
		}
		return layout;
	}

	public static int selectable(Context context) {
		TypedValue value = new TypedValue();
		context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
		return value.resourceId != 0 ? value.resourceId : android.R.color.transparent;
	}

	public static int selectableBorderless(Context context) {
		TypedValue value = new TypedValue();
		context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true);
		return value.resourceId != 0 ? value.resourceId : android.R.color.transparent;
	}

	public static int accentColor(Context context) {
		return resolveColor(context, android.R.attr.colorAccent);
	}

	public static int textColorPrimary(Context context) {
		return resolveColor(context, android.R.attr.textColorPrimary);
	}

	public static int resolveColor(Context context, int attribute) {
		TypedValue value = new TypedValue();
		context.getTheme().resolveAttribute(attribute, value, true);
		return value.resourceId != 0 ? context.getColor(value.resourceId) : value.data;
	}

	public static String humanSize(long bytes) {
		if (bytes < 1024) {
			return bytes + " B";
		}
		if (bytes < 1024 * 1024) {
			return String.format(java.util.Locale.ROOT, "%.0f KB", bytes / 1024.0);
		}
		return String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024));
	}

	public static String clock(long ts) {
		return ts <= 0 ? "" : java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
	}

	public static String time(long ts) {
		if (ts <= 0) {
			return "";
		}
		java.time.ZoneId zone = java.time.ZoneId.systemDefault();
		java.time.ZonedDateTime time = java.time.Instant.ofEpochMilli(ts).atZone(zone);
		java.time.ZonedDateTime now = java.time.ZonedDateTime.now(zone);
		if (time.toLocalDate().equals(now.toLocalDate())) {
			return clock(ts);
		}
		if (time.getYear() == now.getYear()) {
			return time.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.getDefault()));
		}
		return time.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
	}

	public static String timeWithClock(long ts) {
		if (ts <= 0) {
			return "";
		}
		java.time.ZonedDateTime time = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault());
		if (time.toLocalDate().equals(java.time.ZonedDateTime.now().toLocalDate())) {
			return clock(ts);
		}
		return time.format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.getDefault())) + ", " + clock(ts);
	}

	public static void foregroundRipple(View row) {
		TypedValue value = new TypedValue();
		row.getContext().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, value, true);
		android.graphics.drawable.Drawable ripple = androidx.core.content.ContextCompat.getDrawable(row.getContext(), value.resourceId);
		if (ripple != null) {
			row.setForeground(ripple);
		}
		row.setClickable(true);
	}

	public static int dp(Context context, int dp) {
		return Math.round(dp * context.getResources().getDisplayMetrics().density);
	}
}
