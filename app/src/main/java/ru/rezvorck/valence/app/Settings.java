package ru.rezvorck.valence.app;

import android.app.UiModeManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.os.Build;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.util.Logger;

public final class Settings {
	public enum ThemeMode { SYSTEM, LIGHT, DARK }

	public enum Accent {
		STANDARD("standard", R.style.Theme_Standard_Light, R.style.Theme_Standard_Dark, R.string.accent_standard),
		SYSTEM("monet", R.style.BaseTheme_Light, R.style.BaseTheme_Dark, R.string.accent_monet),

		CUSTOM("custom", 0, 0, R.string.accent_custom);

		public final String id;
		public final int lightStyle;
		public final int darkStyle;
		public final int nameRes;

		Accent(String id, int lightStyle, int darkStyle, int nameRes) {
			this.id = id;
			this.lightStyle = lightStyle;
			this.darkStyle = darkStyle;
			this.nameRes = nameRes;
		}

		public static Accent byId(String id) {
			for (Accent accent : values()) {
				if (accent.id.equals(id)) {
					return accent;
				}
			}
			return STANDARD;
		}
	}

	private static final String TAG = "Settings";
	private static final String FILE = "settings";
	private static final String KEY_THEME_MODE = "theme_mode";
	private static final String KEY_ACCENT = "accent";
	private static final String KEY_PALETTE = "palette";
	private static final String KEY_PORTRAIT = "portrait_only";
	private static final String KEY_BACKGROUND = "chat_background";
	private static final String KEY_FONT_SCALE = "font_scale";
	private static final String KEY_RECENT_EMOJI = "recent_emoji";
	private static final String KEY_RECENT_STICKERS = "recent_stickers";
	private static final String KEY_MEDIA = "media";
	private static final String KEY_FONT = "font_path";
	private static final String KEY_UPDATE_CHECK = "update_check";
	private static final String KEY_UPDATE_DISMISSED = "update_dismissed";
	private static final String KEY_UPDATE_DISMISSED_AT = "update_dismissed_at";
	private static final String KEY_FONT_NAME = "font_name";
	private static final String KEY_BACKGROUND_SYNC = "background_sync";
	private static final String KEY_NOTIFICATION_SOUND = "notification_sound";
	private static final String KEY_CALL_RINGTONE = "call_ringtone";
	private static final String KEY_CALL_SERVER = "call_server";
	private static final String KEY_TRANSLATE_WIFI = "translate_wifi";
	private static final String KEY_TRANSLATE_TARGET = "translate_target";
	private static final String KEY_TRANSLATE_ENABLED = "translate_enabled";
	private static final String KEY_LAST_HOMESERVER = "last_homeserver";

	private final SharedPreferences prefs;

	Settings(Context context) {
		prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
	}

	public ThemeMode themeMode() {
		String raw = prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.name());
		try {
			return ThemeMode.valueOf(String.valueOf(raw));
		} catch (IllegalArgumentException e) {
			Logger.w(TAG, "unknown theme mode '" + raw + "', using SYSTEM");
			return ThemeMode.SYSTEM;
		}
	}

	public void setThemeMode(ThemeMode mode) {
		prefs.edit().putString(KEY_THEME_MODE, mode.name()).apply();
	}

	public Accent accent() {
		return Accent.byId(prefs.getString(KEY_ACCENT, Accent.STANDARD.id));
	}

	public void setAccent(Accent accent) {
		prefs.edit().putString(KEY_ACCENT, accent.id).apply();
	}

	public Boolean forcedNight(Context context) {
		return switch (themeMode()) {
			case DARK -> Boolean.TRUE;
			case LIGHT -> Boolean.FALSE;
			case SYSTEM -> systemForcedNight(context);
		};
	}

	private static Boolean systemForcedNight(Context context) {
		UiModeManager manager = context.getSystemService(UiModeManager.class);
		if (manager == null) {
			return null;
		}
		int setting = manager.getNightMode();
		if (setting == UiModeManager.MODE_NIGHT_YES) {
			return Boolean.TRUE;
		}
		if (setting == UiModeManager.MODE_NIGHT_NO) {
			return Boolean.FALSE;
		}
		return null;
	}

	public enum MediaAutoLoad { ALWAYS, UNMETERED, NEVER }

	public MediaAutoLoad mediaAutoLoad() {
		try {
			return MediaAutoLoad.valueOf(prefs.getString(KEY_MEDIA, MediaAutoLoad.ALWAYS.name()));
		} catch (IllegalArgumentException | NullPointerException e) {
			return MediaAutoLoad.ALWAYS;
		}
	}

	public void setMediaAutoLoad(MediaAutoLoad mode) {
		prefs.edit().putString(KEY_MEDIA, mode.name()).apply();
	}

	public static boolean autoLoadsMedia(Context context) {
		MediaAutoLoad mode = ValenceApp.container(context).settings().mediaAutoLoad();
		if (mode == MediaAutoLoad.NEVER) {
			return false;
		}
		if (mode == MediaAutoLoad.UNMETERED) {
			android.net.ConnectivityManager manager = context.getSystemService(android.net.ConnectivityManager.class);
			if (manager != null && manager.isActiveNetworkMetered()) {
				return false;
			}
		}
		return true;
	}

	public void clearRecents() {
		prefs.edit().remove(KEY_RECENT_EMOJI).remove(KEY_RECENT_STICKERS).apply();
	}

	public java.util.List<String> recentEmoji() {
		String stored = prefs.getString(KEY_RECENT_EMOJI, "");
		java.util.List<String> out = new java.util.ArrayList<>();
		for (String item : stored.split("\u0001")) {
			if (!item.isEmpty()) {
				out.add(item);
			}
		}
		return out;
	}

	public java.util.List<String> recentStickers() {
		String stored = prefs.getString(KEY_RECENT_STICKERS, "");
		java.util.List<String> out = new java.util.ArrayList<>();
		for (String item : stored.split("\u0001")) {
			if (!item.isEmpty()) {
				out.add(item);
			}
		}
		return out;
	}

	public void addRecentSticker(String url, String body, int width, int height, long size) {
		java.util.List<String> recent = recentStickers();
		String item = url + "\u0002" + body + "\u0002" + width + "\u0002" + height + "\u0002" + size;
		recent.removeIf(one -> one.startsWith(url + "\u0002"));
		recent.add(0, item);
		if (recent.size() > 24) {
			recent = recent.subList(0, 24);
		}
		prefs.edit().putString(KEY_RECENT_STICKERS, String.join("\u0001", recent)).apply();
	}

	public void addRecentEmoji(String emoji) {
		java.util.List<String> recent = recentEmoji();
		recent.remove(emoji);
		recent.add(0, emoji);
		if (recent.size() > 32) {
			recent = recent.subList(0, 32);
		}
		prefs.edit().putString(KEY_RECENT_EMOJI, String.join("\u0001", recent)).apply();
	}

	public float fontScale() {
		return prefs.getFloat(KEY_FONT_SCALE, 1f);
	}

	public void setFontScale(float scale) {
		prefs.edit().putFloat(KEY_FONT_SCALE, scale).apply();
	}

	public long lastUpdateCheck() {
		return prefs.getLong(KEY_UPDATE_CHECK, 0L);
	}

	public void setLastUpdateCheck(long at) {
		prefs.edit().putLong(KEY_UPDATE_CHECK, at).apply();
	}

	public String updateDismissed() {
		return prefs.getString(KEY_UPDATE_DISMISSED, "");
	}

	public long updateDismissedAt() {
		return prefs.getLong(KEY_UPDATE_DISMISSED_AT, 0L);
	}

	public void setUpdateDismissed(String tag, long at) {
		prefs.edit().putString(KEY_UPDATE_DISMISSED, tag).putLong(KEY_UPDATE_DISMISSED_AT, at).apply();
	}

	public String fontPath() {
		return prefs.getString(KEY_FONT, "");
	}

	public String fontName() {
		return prefs.getString(KEY_FONT_NAME, "");
	}

	public void setFont(String path, String label) {
		prefs.edit().putString(KEY_FONT, path == null ? "" : path).putString(KEY_FONT_NAME, label == null ? "" : label).apply();
	}

	public boolean translatorEnabled() {
		return prefs.getBoolean(KEY_TRANSLATE_ENABLED, false);
	}

	public String translatorTarget() {
		String stored = prefs.getString(KEY_TRANSLATE_TARGET, "system");
		return stored == null || stored.isEmpty() ? "system" : stored;
	}

	public void setTranslatorTarget(String tag) {
		prefs.edit().putString(KEY_TRANSLATE_TARGET, tag == null || tag.isEmpty() ? "system" : tag).apply();
	}

	public void setTranslatorEnabled(boolean enabled) {
		prefs.edit().putBoolean(KEY_TRANSLATE_ENABLED, enabled).apply();
	}

	public boolean translatorWifi() {
		return prefs.getBoolean(KEY_TRANSLATE_WIFI, true);
	}

	public void setTranslatorWifi(boolean wifi) {
		prefs.edit().putBoolean(KEY_TRANSLATE_WIFI, wifi).apply();
	}

	public String callServer() {
		String stored = prefs.getString(KEY_CALL_SERVER, "").trim();
		return stored.isEmpty() ? ru.rezvorck.valence.matrix.model.ElementCallUrl.DEFAULT_SERVER : stored;
	}

	public void setCallServer(String url) {
		prefs.edit().putString(KEY_CALL_SERVER, url == null ? "" : url.trim()).apply();
	}

	public Context contextFor(Context base) {
		Boolean night = forcedNight(base);
		float scale = fontScale();
		if (night == null && scale == 1f) {
			return base;
		}
		Configuration config = new Configuration(base.getResources().getConfiguration());
		if (night != null) {
			config.uiMode = night ? (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES : config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK | Configuration.UI_MODE_NIGHT_NO;
		}
		config.fontScale = scale;
		return base.createConfigurationContext(config);
	}

	public int themeStyle(boolean night) {
		Accent accent = accent();
		if (accent == Accent.CUSTOM) {
			return night ? Palette.DARK_STYLES[paletteIndex()] : Palette.LIGHT_STYLES[paletteIndex()];
		}
		return night ? accent.darkStyle : accent.lightStyle;
	}

	public int paletteIndex() {
		return Palette.clamp(prefs.getInt(KEY_PALETTE, 0));
	}

	public void setPaletteIndex(int index) {
		prefs.edit().putInt(KEY_PALETTE, Palette.clamp(index)).apply();
	}

	public boolean portraitOnly() {
		return prefs.getBoolean(KEY_PORTRAIT, true);
	}

	public void setPortraitOnly(boolean value) {
		prefs.edit().putBoolean(KEY_PORTRAIT, value).apply();
	}

	public String chatBackground() {
		String name = prefs.getString(KEY_BACKGROUND, "");
		return name == null ? "" : name;
	}

	public void setChatBackground(String fileName) {
		prefs.edit().putString(KEY_BACKGROUND, fileName == null ? "" : fileName).apply();
	}

	@SuppressWarnings("deprecation")
	public void applyThemeMode(Context context) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
			return;
		}
		UiModeManager manager = context.getSystemService(UiModeManager.class);
		if (manager == null) {
			return;
		}
		int nightMode = switch (themeMode()) {
			case DARK -> UiModeManager.MODE_NIGHT_YES;
			case LIGHT -> UiModeManager.MODE_NIGHT_NO;
			case SYSTEM -> systemNightMode(manager);
		};
		manager.setApplicationNightMode(nightMode);
	}

	private static int systemNightMode(UiModeManager manager) {
		int setting = manager.getNightMode();
		return setting == UiModeManager.MODE_NIGHT_YES || setting == UiModeManager.MODE_NIGHT_NO ? setting : UiModeManager.MODE_NIGHT_AUTO;
	}

	public boolean backgroundSync() {
		return prefs.getBoolean(KEY_BACKGROUND_SYNC, false);
	}

	public boolean historyShared() {
		return prefs.getBoolean("history_shared", false);
	}

	public void setHistoryShared(boolean shared) {
		prefs.edit().putBoolean("history_shared", shared).apply();
	}

	public String notificationSound() {
		String stored = prefs.getString(KEY_NOTIFICATION_SOUND, "");
		return stored == null ? "" : stored;
	}

	public void setNotificationSound(String uri) {
		prefs.edit().putString(KEY_NOTIFICATION_SOUND, uri == null ? "" : uri).apply();
	}

	public String callRingtone() {
		String stored = prefs.getString(KEY_CALL_RINGTONE, "");
		return stored == null ? "" : stored;
	}

	public void setCallRingtone(String uri) {
		prefs.edit().putString(KEY_CALL_RINGTONE, uri == null ? "" : uri).apply();
	}

	public void setBackgroundSync(boolean enabled) {
		prefs.edit().putBoolean(KEY_BACKGROUND_SYNC, enabled).apply();
	}

	public boolean journal() {
		return prefs.getBoolean("journal", false);
	}

	public void setJournal(boolean value) {
		prefs.edit().putBoolean("journal", value).apply();
	}

	public String pushDistributor() {
		return prefs.getString("push_distributor", "");
	}

	public void setPushDistributor(String distributor) {
		prefs.edit().putString("push_distributor", distributor == null ? "" : distributor).apply();
	}

	public boolean pushUserChoice() {
		return prefs.getBoolean("push_user_choice", false);
	}

	public void setPushUserChoice(boolean chosen) {
		prefs.edit().putBoolean("push_user_choice", chosen).apply();
	}

	public String pushEndpoint() {
		return prefs.getString("push_endpoint", null);
	}

	public String pushFailure() {
		return prefs.getString("push_failure", null);
	}

	public long pushFailedAt() {
		return prefs.getLong("push_failed_at", 0L);
	}

	public boolean authDelegated(String homeserver) {
		return prefs.getBoolean("auth_delegated_" + homeserver, false);
	}

	public void setAuthDelegated(String homeserver, boolean delegated) {
		prefs.edit().putBoolean("auth_delegated_" + homeserver, delegated).apply();
	}

	public void setPushFailure(String reason) {
		prefs.edit().putString("push_failure", reason).putLong("push_failed_at", reason == null ? 0L : System.currentTimeMillis()).apply();
	}

	public long callConsumed(String roomId) {
		return prefs.getLong("call_consumed_" + roomId, 0L);
	}

	public void setCallConsumed(String roomId, long order) {
		prefs.edit().putLong("call_consumed_" + roomId, order).apply();
	}

	public String packLink(String packId) {
		return prefs.getString("sticker_pack_link_" + packId, null);
	}

	public void setPackLink(String packId, String link) {
		prefs.edit().putString("sticker_pack_link_" + packId, link).apply();
	}

	public void setPushEndpoint(String endpoint) {
		prefs.edit().putString("push_endpoint", endpoint).apply();
	}

	public void setPushGateway(String gateway) {
		prefs.edit().putString("push_gateway", gateway).apply();
	}

	public boolean notificationsAsked() {
		return prefs.getBoolean("notifications_asked", false);
	}

	public void setNotificationsAsked(boolean asked) {
		prefs.edit().putBoolean("notifications_asked", asked).apply();
	}

	public String lastHomeserver() {
		return prefs.getString(KEY_LAST_HOMESERVER, ru.rezvorck.valence.net.ServerName.DEFAULT_HOST);
	}

	public void setLastHomeserver(String host) {
		prefs.edit().putString(KEY_LAST_HOMESERVER, host).apply();
	}
}
