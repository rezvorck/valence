package ru.rezvorck.valence.ui.security;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Locale;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.crypto.SasVerification;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.Logger;

public class VerificationActivity extends BaseActivity {
	private static final String TAG = "Verify";

	private static final long EXTRA_REQUEST_AFTER_MS = 10_000;
	private static final long EXTRA_REQUEST_EVERY_MS = 20_000;
	private static final int EXTRA_REQUESTS = 2;

	private AppContainer container;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private TextView title;
	private TextView help;
	private View emojiRows;
	private LinearLayout rowTop;
	private LinearLayout rowBottom;
	private Button primary;
	private Button secondary;
	private CryptoEngine.VerificationEvent step;

	private int extraRequests;

	public static Intent intent(Context context) {
		return new Intent(context, VerificationActivity.class);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		if (container.sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_verification);
		title = findViewById(R.id.text_title);
		help = findViewById(R.id.text_help);
		emojiRows = findViewById(R.id.emoji_rows);
		rowTop = findViewById(R.id.emoji_row_top);
		rowBottom = findViewById(R.id.emoji_row_bottom);
		primary = findViewById(R.id.button_primary);
		secondary = findViewById(R.id.button_secondary);
		findViewById(R.id.button_back).setOnClickListener(view -> leave());
		primary.setOnClickListener(view -> {
			if (step != null && "SHOWING_SAS".equals(step.stage())) {
				confirm(true);
			}
		});
		secondary.setOnClickListener(view -> confirm(false));
		DeviceVerification.push(this);
		DeviceVerification.screen(this);
		CryptoEngine.VerificationEvent first = DeviceVerification.takePending();
		render(first != null ? first : DeviceVerification.last());
	}

	@Override
	protected void onResume() {
		super.onResume();

		CryptoEngine.VerificationEvent waiting = DeviceVerification.takePending();
		if (waiting != null) {
			render(waiting);
		}
	}

	@Override
	protected void onDestroy() {
		handler.removeCallbacksAndMessages(null);
		DeviceVerification.pop(this);
		if (DeviceVerification.isScreen(this)) {
			DeviceVerification.screen(null);
		}
		super.onDestroy();
	}

	@Override
	public void onBackPressed() {
		leave();
	}

	void render(CryptoEngine.VerificationEvent event) {
		String stage = event.stage();
		boolean other = step != null && !step.transactionId().equals(event.transactionId());
		if (other && "CANCELLED".equals(stage)) {
			return;
		}
		step = event;
		handler.removeCallbacks(extraRequest);
		if ("DONE".equals(stage)) {
			startActivity(DoneActivity.success(this, getString(R.string.verify_done), getString(R.string.verify_done_help)));
			finish();
			return;
		}
		if ("CANCELLED".equals(stage)) {
			startActivity(DoneActivity.failure(this, getString(R.string.verify_failed), event.reason()));
			finish();
			return;
		}
		boolean comparing = "SHOWING_SAS".equals(stage);
		boolean emoji = event.display() != null && (comparing || "MAC_SENT".equals(stage));
		emojiRows.setVisibility(emoji ? View.VISIBLE : View.GONE);
		if (emoji) {
			fillEmoji(event.display());
		}
		primary.setVisibility(comparing ? View.VISIBLE : View.GONE);
		secondary.setVisibility(comparing ? View.VISIBLE : View.GONE);
		if (comparing) {
			title.setText(R.string.verify_compare);
			help.setText(R.string.verify_compare_help);
			primary.setText(R.string.verify_match);
			secondary.setText(R.string.verify_mismatch);
		} else if ("MAC_SENT".equals(stage)) {
			title.setText(R.string.verify_compare);
			help.setText(R.string.verify_finishing);
		} else {
			title.setText(R.string.verify_title);
			help.setText("REQUESTED".equals(stage) ? R.string.verify_waiting : R.string.verify_exchanging);
			if ("REQUESTED".equals(stage)) {
				handler.postDelayed(extraRequest, EXTRA_REQUEST_AFTER_MS);
			}
		}
	}

	private void fillEmoji(SasVerification.Display display) {
		if (rowTop.getChildCount() == 0) {
			for (int i = 0; i < 4; i++) {
				rowTop.addView(cell());
			}
			for (int i = 0; i < 3; i++) {
				rowBottom.addView(cell());
			}
		}
		boolean russian = "ru".equals(Locale.getDefault().getLanguage());
		int[] emoji = display.emoji();
		for (int i = 0; i < emoji.length; i++) {
			LinearLayout cell = (LinearLayout) (i < 4 ? rowTop.getChildAt(i) : rowBottom.getChildAt(i - 4));
			((TextView) cell.getChildAt(0)).setText(SasVerification.emoji(emoji[i]));
			((TextView) cell.getChildAt(1)).setText(SasVerification.emojiName(emoji[i], russian));
		}
	}

	private LinearLayout cell() {
		LinearLayout cell = new LinearLayout(this);
		cell.setOrientation(LinearLayout.VERTICAL);
		cell.setGravity(Gravity.CENTER_HORIZONTAL);
		cell.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		TextView emoji = new TextView(this);
		emoji.setGravity(Gravity.CENTER);
		emoji.setTextSize(34f);
		cell.addView(emoji);
		TextView name = new TextView(this);
		name.setGravity(Gravity.CENTER);
		name.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		TypedValue colour = new TypedValue();
		getTheme().resolveAttribute(android.R.attr.textColorSecondary, colour, true);
		name.setTextColor(colour.data);
		name.setPadding(0, Screens.dp(this, 6), 0, 0);
		cell.addView(name);
		return cell;
	}

	private final Runnable extraRequest = new Runnable() {
		@Override
		public void run() {
			if (step == null || !"REQUESTED".equals(step.stage()) || extraRequests >= EXTRA_REQUESTS || isFinishing()) {
				return;
			}
			extraRequests++;
			AppContainer dependencies = container;
			dependencies.executors().io.execute(() -> {
				try {
					Logger.i(TAG, "another verification request for the device that did not accept yet: " + dependencies.crypto().repeatVerificationRequests());
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "the request could not be repeated", e);
				}
			});
			handler.postDelayed(this, EXTRA_REQUEST_EVERY_MS);
		}
	};

	private void confirm(boolean match) {
		AppContainer dependencies = container;
		dependencies.executors().io.execute(() -> {
			try {
				dependencies.crypto().confirmVerification(match);
			} catch (IOException | SasVerification.VerificationException | RuntimeException e) {
				Logger.w(TAG, "confirmation failed", e);
				dependencies.executors().postToMain(() -> Toast.makeText(this, R.string.verify_cancelled_generic, Toast.LENGTH_LONG).show());
			}
		});
	}

	private void leave() {
		AppContainer dependencies = container;
		dependencies.executors().io.execute(() -> {
			try {
				dependencies.crypto().cancelVerification();
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "cancel failed", e);
			}
		});
		finish();
	}
}
