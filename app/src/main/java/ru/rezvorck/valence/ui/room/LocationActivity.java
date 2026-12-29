package ru.rezvorck.valence.ui.room;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.widget.EditText;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.Locale;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.location.LiveShare;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.Logger;

public class LocationActivity extends BaseActivity {
	private static final String EXTRA_ROOM = "room";

	private static final String EXTRA_CAN_SHARE_LIVE = "can_share_live";
	private static final String EXTRA_META = "meta";
	private static final int REQUEST_PERMISSION = 7;
	private static final String TAG = "Location";

	private String roomId;
	private String meta;
	private EditText latitude;
	private EditText longitude;
	private TextView status;

	private float accuracy = 50f;
	private boolean busy;
	private boolean canShareLive = true;

	public static Intent intent(Context context, String roomId, boolean canShareLive, JsonObject meta) {
		return new Intent(context, LocationActivity.class).putExtra(EXTRA_ROOM, roomId).putExtra(EXTRA_CAN_SHARE_LIVE, canShareLive)
				.putExtra(EXTRA_META, meta == null ? null : meta.write());
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_location);
		header(R.string.location_title);
		roomId = getIntent().getStringExtra(EXTRA_ROOM);
		meta = getIntent().getStringExtra(EXTRA_META);
		canShareLive = getIntent().getBooleanExtra(EXTRA_CAN_SHARE_LIVE, true);
		latitude = findViewById(R.id.latitude);
		longitude = findViewById(R.id.longitude);
		Screens.glassField(latitude, this);
		Screens.glassField(longitude, this);
		status = findViewById(R.id.status);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		findViewById(R.id.button_send).setOnClickListener(view -> send(false));
		findViewById(R.id.button_live).setOnClickListener(view -> send(true));
		if (!canShareLive) {
			findViewById(R.id.button_live).setAlpha(0.45f);
		}
		if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
				|| ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
			find();
		} else {
			ActivityCompat.requestPermissions(this, new String[] {Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_PERMISSION);
		}
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode != REQUEST_PERMISSION) {
			return;
		}
		boolean granted = false;
		for (int result : grantResults) {
			granted |= result == PackageManager.PERMISSION_GRANTED;
		}
		if (granted) {
			find();
		} else {
			status.setText(R.string.location_no_permission);
		}
	}

	private void find() {
		status.setText(R.string.location_searching);
		LiveShare.position(this, fix -> {
			if (isDestroyed() || isFinishing() || fix == null) {
				if (!isDestroyed() && !isFinishing() && fix == null) {
					status.setText(R.string.location_not_found);
				}
				return;
			}
			accuracy = fix[2];
			latitude.setText(String.format(Locale.US, "%.7f", fix[0]));
			longitude.setText(String.format(Locale.US, "%.7f", fix[1]));
			status.setText(getString(R.string.location_found, coordinates(fix[0], fix[1]), Math.max(1, Math.round(fix[2]))));
			Logger.i(TAG, "the position is found ± " + Math.round(fix[2]) + " m");
		});
	}

	private static String coordinates(double lat, double lon) {
		return String.format(Locale.US, "%.5f", lat) + ", " + String.format(Locale.US, "%.5f", lon);
	}

	private double[] fields() {
		try {
			double lat = Double.parseDouble(latitude.getText().toString().trim().replace(',', '.'));
			double lon = Double.parseDouble(longitude.getText().toString().trim().replace(',', '.'));
			if (Math.abs(lat) <= 90 && Math.abs(lon) <= 180) {
				return new double[] {lat, lon};
			}
		} catch (NumberFormatException e) {
		}
		return null;
	}

	private void send(boolean live) {
		if (live && !canShareLive) {
			Logger.i(TAG, "the live location share of " + roomId + " is not allowed by the rights");
			Toast.makeText(this, R.string.location_live_forbidden, Toast.LENGTH_LONG).show();
			return;
		}
		if (busy) {
			return;
		}
		double[] point = fields();
		if (point == null) {
			Toast.makeText(this, R.string.location_invalid, Toast.LENGTH_SHORT).show();
			return;
		}
		AppContainer container = container();
		if (live) {
			RadioGroup durations = findViewById(R.id.durations);
			long minutes = durations.getCheckedRadioButtonId() == R.id.duration_60 ? 60 : durations.getCheckedRadioButtonId() == R.id.duration_480 ? 480 : 15;
			busy = true;
			findViewById(R.id.button_live).setEnabled(false);
			LiveShare.start(container, roomId, minutes * 60_000L, point[0], point[1], accuracy, new LiveShare.Callback() {
				@Override
				public void started() {
					Toast.makeText(LocationActivity.this, R.string.location_live_started, Toast.LENGTH_SHORT).show();
					finish();
				}

				@Override
				public void failed(Exception error) {
					busy = false;
					findViewById(R.id.button_live).setEnabled(true);
					Toast.makeText(LocationActivity.this, getString(R.string.room_request_failed, error.getMessage()), Toast.LENGTH_LONG).show();
				}
			});
			return;
		}
		String geo = "geo:" + point[0] + "," + point[1];
		JsonObject content = Json.object().put("msgtype", "m.location").put("geo_uri", geo).put("body", geo);
		if (meta != null) {
			content.putAll(Json.parse(meta).asObject());
		}
		String self = container.sessions().get() == null ? "" : container.sessions().get().userId();
		container.outbox().enqueue(roomId, "m.room.message", content, self);
		Logger.i(TAG, "a location is sent");
		finish();
	}
}
