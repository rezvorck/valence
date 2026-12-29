package ru.rezvorck.valence.ui.security;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.ui.BaseActivity;

public class DoneActivity extends BaseActivity {
	private static final String KIND = "kind";
	private static final String TITLE = "title";
	private static final String TEXT = "text";
	private static final String SUCCESS = "success";
	private static final String FAILURE = "failure";

	public static Intent success(Context context, String title, String text) {
		return intent(context, SUCCESS, title, text);
	}

	public static Intent failure(Context context, String title, String text) {
		return intent(context, FAILURE, title, text);
	}

	private static Intent intent(Context context, String kind, String title, String text) {
		return new Intent(context, DoneActivity.class).putExtra(KIND, kind).putExtra(TITLE, title).putExtra(TEXT, text);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container();
		setContentView(R.layout.activity_done);
		boolean ok = SUCCESS.equals(getIntent().getStringExtra(KIND));
		findViewById(R.id.tile).setBackgroundResource(ok ? R.drawable.bg_tile_done : R.drawable.bg_tile_error);
		ImageView icon = findViewById(R.id.tile_icon);
		icon.setImageResource(ok ? R.drawable.ic_lock_open : R.drawable.ic_lock);
		icon.setColorFilter(ok ? getColor(R.color.verified) : getColor(R.color.error));
		((TextView) findViewById(R.id.text_title)).setText(getIntent().getStringExtra(TITLE));
		TextView text = findViewById(R.id.text_text);
		String outcome = getIntent().getStringExtra(TEXT);
		text.setText(outcome == null ? "" : outcome);
		text.setVisibility(outcome == null ? View.GONE : View.VISIBLE);
		findViewById(R.id.button_done).setOnClickListener(view -> done());
		DeviceVerification.push(this);
	}

	@Override
	public void onBackPressed() {
		done();
	}

	@Override
	protected void onDestroy() {
		DeviceVerification.pop(this);
		super.onDestroy();
	}

	private void done() {
		DeviceVerification.finishFlow();
		finish();
	}
}
