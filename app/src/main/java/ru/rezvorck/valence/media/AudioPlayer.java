package ru.rezvorck.valence.media;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.os.Handler;
import android.os.Looper;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.AppExecutors;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.ui.room.WaveformView;
import ru.rezvorck.valence.util.Logger;

public final class AudioPlayer {
	public enum Status { IDLE, LOADING, PLAYING, PAUSED, FAILED }

	public record Row(WaveformView waveform, ImageView button, TextView clock, TextView speed) {}

	private static final String TAG = "Media";
	private static final float[] SPEEDS = {1f, 1.5f, 2f};

	private static AudioPlayer instance;

	private final Context app;
	private final AppExecutors executors;
	private final Handler main;
	private final Map<String, Row> rows = new HashMap<>();

	private final Map<String, float[]> bars = new LinkedHashMap<String, float[]>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, float[]> eldest) {
			return size() > 300;
		}
	};
	private MediaFiles files;

	private MediaPlayer player;

	@Nullable
	private String current;

	private final Map<String, Integer> told = new LinkedHashMap<String, Integer>(64, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Integer> eldest) {
			return size() > 2000;
		}
	};
	private int duration;
	private int position;
	private float speed = 1f;
	private float download = -1f;
	private Status status = Status.IDLE;
	private final Runnable tick = new Runnable() {
		@Override
		public void run() {
			if (status == Status.PLAYING && player != null) {
				try {
					position = Math.min(duration, player.getCurrentPosition());
				} catch (IllegalStateException e) {
					position = 0;
				}
				render(current);
				main.postDelayed(this, 200);
			}
		}
	};

	private AudioPlayer(Context app) {
		this.app = app;
		AppContainer container = ValenceApp.container(app);
		executors = container.executors();
		main = new Handler(Looper.getMainLooper());
	}

	public static synchronized AudioPlayer get(Context context) {
		if (instance == null) {
			instance = new AudioPlayer(context.getApplicationContext());
		}
		return instance;
	}

	private MediaFiles files() {
		AppContainer container = ValenceApp.container(app);
		if (files == null || container.api() == null) {
			files = new MediaFiles(app, executors, container.api());
		}
		return files;
	}

	public void bind(String eventId, Row row, int durationMs) {
		if (durationMs > 0) {
			told.put(eventId, durationMs);
		}
		rows.put(eventId, row);
		if (eventId.equals(current)) {
			render(eventId);
		} else {
			draw(row, eventId, Status.IDLE, 0, told.getOrDefault(eventId, 0), -1f);
		}
	}

	public void unbind(String eventId, Row row) {
		if (rows.get(eventId) == row) {
			rows.remove(eventId);
		}
	}

	public void toggle(String eventId, String mxc, String encrypted, String mime) {
		toggle(eventId, mxc, encrypted, mime, null);
	}

	public void toggle(String eventId, String mxc, String encrypted, String mime, @Nullable String localPath) {
		boolean local = mxc == null && localPath != null && new File(localPath).isFile();
		if ((mxc == null && !local) || ValenceApp.container(app).api() == null) {
			return;
		}
		if (eventId.equals(current)) {
			switch (status) {
				case PLAYING -> pause();
				case PAUSED -> resume();
				case IDLE, FAILED -> {
					if (local) {
						download = -1f;
						prepare(eventId, new File(localPath));
					} else {
						load(eventId, mxc, encrypted, mime);
					}
				}
				default -> {
				}
			}
			return;
		}
		release();
		String previous = current;
		current = null;
		position = 0;
		if (previous != null) {
			render(previous);
		}
		current = eventId;
		status = Status.LOADING;
		download = -1f;
		position = 0;
		duration = told.getOrDefault(eventId, 0);
		render(eventId);
		if (local) {
			prepare(eventId, new File(localPath));
		} else {
			load(eventId, mxc, encrypted, mime);
		}
	}

	public void seekTo(String eventId, float share) {
		if (!eventId.equals(current) || player == null || duration <= 0) {
			return;
		}
		position = (int) Math.max(0, Math.min(duration, share * duration));
		try {
			player.seekTo(position);
		} catch (IllegalStateException e) {
			Logger.w(TAG, "the voice message could not be sought", e);
			return;
		}
		render(eventId);
	}

	public void cycleSpeed() {
		int at = 0;
		for (int i = 0; i < SPEEDS.length; i++) {
			if (SPEEDS[i] == speed) {
				at = i;
			}
		}
		speed = SPEEDS[(at + 1) % SPEEDS.length];
		if (player != null && current != null && status != Status.LOADING) {
			boolean playing = status == Status.PLAYING;
			applySpeed();
			if (!playing) {
				pausePlayer();
			}
		}
		if (current != null) {
			render(current);
		}

		for (String id : new java.util.ArrayList<>(rows.keySet())) {
			if (!id.equals(current)) {
				render(id);
			}
		}
	}

	public Status status(String eventId) {
		return eventId.equals(current) ? status : Status.IDLE;
	}

	public void stop() {
		release();
		if (current != null) {
			status = Status.IDLE;
			position = 0;
			render(current);
		}
		current = null;
	}

	private void load(String eventId, String mxc, String encrypted, String mime) {
		files().load(mxc, encrypted, extension(mime), new MediaFiles.Listener() {
			@Override
			public void onProgress(float done) {
				if (eventId.equals(current)) {
					download = done;
					render(eventId);
				}
			}

			@Override
			public void onFile(@Nullable File file) {
				if (!eventId.equals(current)) {
					return;
				}
				if (file == null) {
					fail(eventId);
				} else {
					prepare(eventId, file);
				}
			}
		});
	}

	private void prepare(String eventId, File file) {
		MediaPlayer next;
		try {
			next = new MediaPlayer();
			next.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
			next.setDataSource(file.getPath());
		} catch (IOException | RuntimeException e) {
			Logger.w(TAG, "the voice message could not be opened", e);
			fail(eventId);
			return;
		}
		player = next;
		next.setOnPreparedListener(media -> {
			if (!eventId.equals(current) || player != media) {
				release(media);
				return;
			}
			duration = Math.max(1, media.getDuration());
			told.put(eventId, duration);
			download = -1f;
			status = Status.PLAYING;
			applySpeed();
			startPlayer();
			main.removeCallbacks(tick);
			main.post(tick);
			render(eventId);
			measure(eventId, file);
		});
		next.setOnCompletionListener(media -> {
			if (eventId.equals(current) && player == media) {
				release();
				position = 0;
				status = Status.IDLE;
				render(eventId);
			}
		});
		next.setOnErrorListener((media, what, extra) -> {
			Logger.w(TAG, "the voice message could not be played: " + what + "/" + extra);
			if (eventId.equals(current)) {
				fail(eventId);
			}
			return true;
		});
		try {
			next.prepareAsync();
		} catch (IllegalStateException e) {
			fail(eventId);
		}
	}

	private void measure(String eventId, File file) {
		if (bars.containsKey(eventId)) {
			return;
		}
		executors.io.execute(() -> {
			float[] measured = AudioDecoder.bars(file, Waveform.BARS);
			main.post(() -> {
				bars.put(eventId, measured != null ? measured : new float[0]);
				render(eventId);
			});
		});
	}

	private void pause() {
		pausePlayer();
		status = Status.PAUSED;
		main.removeCallbacks(tick);
		render(current);
	}

	private void resume() {
		if (player == null) {
			return;
		}
		applySpeed();
		startPlayer();
		status = Status.PLAYING;
		main.removeCallbacks(tick);
		main.post(tick);
		render(current);
	}

	private void startPlayer() {
		try {
			player.start();
		} catch (IllegalStateException e) {
			Logger.w(TAG, "the voice message could not be started", e);
		}
	}

	private void pausePlayer() {
		try {
			player.pause();
		} catch (IllegalStateException e) {
			Logger.w(TAG, "the voice message could not be paused", e);
		}
	}

	private void applySpeed() {
		try {
			player.setPlaybackParams(new PlaybackParams().setSpeed(speed));
		} catch (RuntimeException e) {
			Logger.w(TAG, "the speed could not be set", e);
		}
	}

	private void release() {
		main.removeCallbacks(tick);
		if (player != null) {
			release(player);
			player = null;
		}
	}

	private static void release(MediaPlayer media) {
		try {
			media.stop();
		} catch (RuntimeException ignored) {
		}
		media.release();
	}

	private void fail(String eventId) {
		release();
		if (eventId.equals(current)) {
			status = Status.FAILED;
			download = -1f;
			render(eventId);
			Toast.makeText(app, R.string.audio_failed, Toast.LENGTH_SHORT).show();
		}
	}

	private void render(String eventId) {
		if (eventId == null) {
			return;
		}
		Row row = rows.get(eventId);
		if (row == null) {
			return;
		}
		int length = eventId.equals(current) && duration > 0 ? duration : told.getOrDefault(eventId, 0);
		Status state = eventId.equals(current) ? status : Status.IDLE;
		draw(row, eventId, state, eventId.equals(current) ? position : 0, length, eventId.equals(current) ? download : -1f);
	}

	private void draw(Row row, String eventId, Status state, int at, int length, float loaded) {
		float[] measured = bars.get(eventId);
		row.waveform.setBars(measured != null && measured.length > 0 ? measured : null);
		row.waveform.setProgress(length > 0 ? Math.min(1f, at / (float) length) : 0f);
		row.waveform.setDownload(loaded);

		row.clock.setText(Waveform.clock(length > 0 ? length - at : 0));
		row.button.setImageResource(state == Status.PLAYING ? R.drawable.ic_pause : R.drawable.ic_play);
		row.button.setContentDescription(app.getString(state == Status.PLAYING ? R.string.audio_pause : R.string.audio_play));
		row.speed.setText(speedLabel());
		row.speed.setAlpha(speed == 1f ? 0.7f : 1f);
	}

	private String speedLabel() {
		return speed == (int) speed ? (int) speed + "×" : speed + "×";
	}

	private static String extension(String mime) {
		if (mime == null) {
			return "";
		}
		return switch (mime) {
			case "audio/ogg", "application/ogg", "audio/opus" -> ".ogg";
			case "audio/mp4", "audio/m4a", "audio/aac" -> ".m4a";
			case "audio/mpeg" -> ".mp3";
			case "audio/webm" -> ".webm";
			default -> "";
		};
	}
}
