package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.util.Logger;

public class PinnedActivity extends BaseActivity {
	private static final String TAG = "Room";
	private static final String ROOM = "room";

	private record Item(String eventId, String sender, String text, long time) {}

	private LinearLayout list;
	private View progress;
	private String roomId;

	public static Intent intent(Context context, String roomId) {
		return new Intent(context, PinnedActivity.class).putExtra(ROOM, roomId);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		String id = getIntent().getStringExtra(ROOM);
		if (id == null || container().api() == null) {
			finish();
			return;
		}
		roomId = id;
		LinearLayout column = new LinearLayout(this);
		column.setOrientation(LinearLayout.VERTICAL);
		column.setFitsSystemWindows(true);
		FrameLayout header = new FrameLayout(this);
		ImageButton back = new ImageButton(this, null, android.R.attr.borderlessButtonStyle);
		back.setImageResource(R.drawable.ic_arrow_back);
		back.setContentDescription(getText(R.string.action_back));
		back.setOnClickListener(view -> finish());
		FrameLayout.LayoutParams backParams = new FrameLayout.LayoutParams(Screens.dp(this, 48), Screens.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL);
		backParams.leftMargin = Screens.dp(this, 8);
		header.addView(back, backParams);
		TextView title = new TextView(this);
		title.setText(R.string.pinned_title);
		title.setTextAppearance(android.R.style.TextAppearance_Material_Large);
		ru.rezvorck.valence.ui.Fonts.style(title, android.graphics.Typeface.BOLD);
		title.setTextColor(Screens.textColorPrimary(this));
		title.setGravity(Gravity.CENTER);
		header.addView(title, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
		column.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Screens.dp(this, 56)));
		progress = new android.widget.ProgressBar(this);
		LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		progressParams.gravity = Gravity.CENTER_HORIZONTAL;
		progressParams.topMargin = Screens.dp(this, 24);
		column.addView(progress, progressParams);
		list = new LinearLayout(this);
		list.setOrientation(LinearLayout.VERTICAL);
		list.setPadding(Screens.dp(this, 16), Screens.dp(this, 12), Screens.dp(this, 16), Screens.dp(this, 24));
		ScrollView scroll = new ScrollView(this);
		scroll.addView(list);
		column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
		setContentView(column);
		load();
	}

	private void load() {
		AppContainer dependencies = container();
		String room = roomId;
		Context context = this;
		dependencies.executors().network.execute(() -> {
			List<Item> items = new ArrayList<>();
			try {
				List<String> ids = new RoomApi(dependencies.api()).pinned(room);
				items = dependencies.executors().db.submit(() -> {
					List<Item> rows = new ArrayList<>();
					for (String eventId : ids) {
						EventEntity event = dependencies.database().events().get(room, eventId);
						if (event == null) {
							rows.add(new Item(eventId, null, null, 0));
							continue;
						}
						UserEntity user = dependencies.database().users().get(event.sender);
						String name = RoomPreview.displayName(user == null ? null : user.displayName, event.sender);
						String text = RoomPreview.text(context, event, null, name, mentioned -> {
							UserEntity u = dependencies.database().users().get(mentioned);
							return u == null ? null : u.displayName;
						});
						rows.add(new Item(eventId, name, text, event.originServerTs));
					}
					return rows;
				}).get();
			} catch (Exception e) {
				Logger.w(TAG, "the pinned messages could not be read", e);
			}
			List<Item> found = items;
			dependencies.executors().postToMain(() -> {
				if (isDestroyed()) {
					return;
				}
				progress.setVisibility(View.GONE);
				list.removeAllViews();
				if (found.isEmpty()) {
					TextView note = new TextView(this);
					note.setText(R.string.pinned_none);
					note.setGravity(Gravity.CENTER);
					note.setTextColor(Screens.textColorSecondary(this));
					list.addView(note);
				}
				for (Item item : found) {
					list.addView(row(item));
				}
			});
		});
	}

	private View row(Item item) {
		LinearLayout row = new LinearLayout(this);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.TOP);
		int padding = Screens.dp(this, 12);
		row.setPadding(padding, padding, padding, padding);
		row.setBackgroundResource(R.drawable.bg_input);
		Screens.glassField(row, this);
		LinearLayout.LayoutParams margins = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		margins.bottomMargin = Screens.dp(this, 10);
		row.setLayoutParams(margins);
		LinearLayout texts = new LinearLayout(this);
		texts.setOrientation(LinearLayout.VERTICAL);
		texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		TextView sender = new TextView(this);
		sender.setText(item.sender() == null ? getString(R.string.pinned_missing) : item.sender());
		sender.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
		sender.setTextColor(item.sender() == null ? Screens.textColorSecondary(this) : Screens.accentColor(this));
		texts.addView(sender);
		if (item.text() != null) {
			TextView text = new TextView(this);
			text.setText(item.text());
			text.setTextAppearance(android.R.style.TextAppearance_Material_Body1);
			text.setTextColor(Screens.textColorPrimary(this));
			texts.addView(text);
		}
		row.addView(texts);
		if (item.text() != null) {
			TextView time = new TextView(this);
			time.setText(Screens.timeWithClock(item.time()));
			time.setTextAppearance(android.R.style.TextAppearance_Material_Small);
			time.setTextColor(Screens.textColorSecondary(this));
			time.setPadding(Screens.dp(this, 8), 0, 0, 0);
			row.addView(time);
		}
		Screens.foregroundRipple(row);
		row.setOnClickListener(view -> {
			startActivity(RoomActivity.atEvent(this, roomId, item.eventId()));
			finish();
		});
		return row;
	}
}
