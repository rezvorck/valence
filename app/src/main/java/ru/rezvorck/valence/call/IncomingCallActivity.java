package ru.rezvorck.valence.call;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.TextView;

import java.util.concurrent.Callable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;

public final class IncomingCallActivity extends BaseActivity {
	public static final String EXTRA_ROOM = "room";
	public static final String EXTRA_ANSWER = "answer";
	public static final String EXTRA_DECLINE = "decline";
	private static final long WATCH_MS = 500;

	private final Handler main = new Handler(Looper.getMainLooper());
	private final Runnable watch = new Runnable() {
		@Override
		public void run() {
			if (Calls.ringing() == null) {
				finish();
			} else {
				main.postDelayed(this, WATCH_MS);
			}
		}
	};

	@Override
	protected void onCreate(Bundle state) {
		super.onCreate(state);
		getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
				| WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON);
		Calls.Ringing call = Calls.ringing();
		if (getIntent().getBooleanExtra(EXTRA_DECLINE, false)) {
			if (call != null) {
				Calls.decline(this, call);
			}
			finish();
			return;
		}
		if (getIntent().getBooleanExtra(EXTRA_ANSWER, false)) {
			if (call != null) {
				Calls.answer(this, call, call.video());
			}
			finish();
			return;
		}
		if (call == null || container() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_call_incoming);
		((TextView) findViewById(R.id.call_state)).setText(call.video() ? R.string.call_incoming_screen_video : R.string.call_incoming_screen);
		String name = name(call);
		((TextView) findViewById(R.id.call_name)).setText(name);
		AvatarView avatar = findViewById(R.id.call_avatar);
		avatar.bind(new ImageLoader(this, container().executors(), container().api()), avatarUrl(call), name);
		findViewById(R.id.call_answer).setOnClickListener(view -> {
			Calls.answer(this, call, call.video());
			finish();
		});
		findViewById(R.id.call_decline).setOnClickListener(view -> {
			Calls.decline(this, call);
			finish();
		});
	}

	private String name(Calls.Ringing call) {
		String name = call.sender();
		try {
			UserEntity user = container().executors().db.submit((Callable<UserEntity>) () -> container().database().users().get(call.sender())).get();
			if (user != null && user.displayName != null && !user.displayName.isEmpty()) {
				return user.displayName;
			}
			RoomEntity room = container().executors().db.submit(() -> container().database().rooms().get(call.roomId())).get();
			if (room != null && room.name != null && !room.name.isEmpty()) {
				name = room.name;
			}
		} catch (Exception e) {
		}
		return name;
	}

	private String avatarUrl(Calls.Ringing call) {
		try {
			RoomEntity room = container().executors().db.submit(() -> container().database().rooms().get(call.roomId())).get();
			if (room != null && room.avatarUrl != null) {
				return room.avatarUrl;
			}
			UserEntity user = container().executors().db.submit((Callable<UserEntity>) () -> container().database().users().get(call.sender())).get();
			return user == null ? null : user.avatarUrl;
		} catch (Exception e) {
			return null;
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		main.removeCallbacks(watch);
		main.postDelayed(watch, WATCH_MS);
	}

	@Override
	protected void onPause() {
		main.removeCallbacks(watch);
		super.onPause();
	}

	@Override
	public void onBackPressed() {
	}
}
