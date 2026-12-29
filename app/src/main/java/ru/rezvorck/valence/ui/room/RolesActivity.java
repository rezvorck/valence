package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.PowerLevels;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.security.MembersActivity;
import ru.rezvorck.valence.util.Logger;

public class RolesActivity extends BaseActivity {
	private static final String TAG = "Room";
	private static final String EXTRA_ROOM = "room";

	private record Right(int title, String key, boolean event, boolean state, long absent, String[] also) {
		Right(int title, String key, boolean event, boolean state, long absent) {
			this(title, key, event, state, absent, new String[0]);
		}
	}

	private static final List<Right> RIGHTS = List.of(
			new Right(R.string.right_messages, "events_default", false, false, 0),
			new Right(R.string.right_stickers, "m.sticker", true, false, 0),
			new Right(R.string.right_reactions, "m.reaction", true, false, 0),
			new Right(R.string.right_name, "m.room.name", true, true, 0),
			new Right(R.string.right_avatar, "m.room.avatar", true, true, 0),
			new Right(R.string.right_topic, "m.room.topic", true, true, 0),
			new Right(R.string.right_pin, "m.room.pinned_events", true, true, 0),
			new Right(R.string.right_invite, "invite", false, false, 0),
			new Right(R.string.right_kick, "kick", false, false, 50),
			new Right(R.string.right_ban, "ban", false, false, 50),
			new Right(R.string.right_redact, "redact", false, false, 50),
			new Right(R.string.right_mention, "notifications.room", false, false, 50),

	new Right(R.string.right_calls, "m.call.invite", true, false, 0,
		new String[] {"m.call.notify", "org.matrix.msc4075.call.notify", "org.matrix.msc4075.rtc.notification", "org.matrix.msc3401.call.member", "m.call.member", "org.matrix.msc3401.call"}),
			new Right(R.string.right_settings, "state_default", false, false, 50),
			new Right(R.string.right_forum, "m.space.child", true, true, 0),
			new Right(R.string.right_levels, "m.room.power_levels", true, true, 0));

	private String roomId;
	private String selfUserId;
	private JsonObject levels;
	private String creator;
	private boolean editable;
	private final List<String> values = new ArrayList<>();

	public static Intent intent(Context context, String roomId) {
		return new Intent(context, RolesActivity.class).putExtra(EXTRA_ROOM, roomId);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_roles);
		header(R.string.room_rights_row);
		AppContainer container = container();
		roomId = getIntent().getStringExtra(EXTRA_ROOM);
		selfUserId = container.sessions().get() == null ? null : container.sessions().get().userId();
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		ListView list = findViewById(R.id.list);
		list.setAdapter(new BaseAdapter() {
			@Override
			public int getCount() {
				return RIGHTS.size() + 1;
			}

			@Override
			public Object getItem(int position) {
				return position;
			}

			@Override
			public long getItemId(int position) {
				return position;
			}

			@Override
			public View getView(int position, View convertView, ViewGroup parent) {
				View view = convertView;
				if (view == null) {
					view = getLayoutInflater().inflate(android.R.layout.simple_list_item_2, parent, false);
					view.setMinimumHeight((int) (52 * getResources().getDisplayMetrics().density));
				}
				TextView title = view.findViewById(android.R.id.text1);
				TextView value = view.findViewById(android.R.id.text2);

				title.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
				android.util.TypedValue description = new android.util.TypedValue();
				getTheme().resolveAttribute(android.R.attr.textColorSecondary, description, true);
				value.setTextColor(description.resourceId != 0 ? getColor(description.resourceId) : description.data);
				if (position == 0) {
					title.setText(R.string.right_members);
					value.setText(R.string.right_members_help);
				} else {
					Right right = RIGHTS.get(position - 1);
					title.setText(right.title());
					value.setText(position - 1 < values.size() ? values.get(position - 1) : "");
				}
				view.setAlpha(position == 0 || editable ? 1f : 0.45f);
				return view;
			}
		});
		list.setOnItemClickListener((parent, view, position, id) -> {
			if (position == 0) {
				startActivity(MembersActivity.intent(this, roomId));
				return;
			}
			if (!editable) {
				return;
			}
			pick(RIGHTS.get(position - 1));
		});
		load();
	}

	private void load() {
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				RoomApi api = new RoomApi(container.api());
				JsonObject content = api.powerLevels(roomId);
				creator = api.creator(roomId);
				levels = content;
				editable = PowerLevels.canChangeLevels(content, creator, selfUserId);
				List<String> shown = new ArrayList<>();
				for (Right right : RIGHTS) {
					shown.add(getString(label(levelOf(content, right))));
				}
				List<String> fresh = shown;
				container.executors().postToMain(() -> {
					if (isDestroyed() || isFinishing()) {
						return;
					}
					values.clear();
					values.addAll(fresh);
					((ListView) findViewById(R.id.list)).invalidateViews();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the power levels could not be read", e);
				container.executors().postToMain(() -> {
					Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
					finish();
				});
			}
		});
	}

	private static long levelOf(JsonObject content, Right right) {
		if (right.event()) {
			return PowerLevels.sendLevel(content, right.key(), right.state());
		}
		if ("notifications.room".equals(right.key())) {
			return PowerLevels.roomMentionLevel(content);
		}
		Long own = content.longOr(right.key(), null);
		return own == null ? right.absent() : own;
	}

	private static int label(long level) {
		return level >= PowerLevels.ADMIN ? R.string.rights_administrators : level >= PowerLevels.MODERATOR ? R.string.rights_moderators : R.string.rights_everyone;
	}

	private void pick(Right right) {
		long current = levelOf(levels, right);
		String[] items = {getString(R.string.rights_everyone), getString(R.string.rights_moderators), getString(R.string.rights_administrators)};
		int checked = current >= PowerLevels.ADMIN ? 2 : current >= PowerLevels.MODERATOR ? 1 : 0;
		new android.app.AlertDialog.Builder(this)
				.setTitle(right.title())
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					long level = which == 2 ? PowerLevels.ADMIN : which == 1 ? PowerLevels.MODERATOR : PowerLevels.MEMBER;
					if (level != levelOf(levels, right)) {
						save(right, level);
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void save(Right right, long level) {
		AppContainer container = container();
		JsonObject content = Json.parse(levels.write()).asObject();
		if (right.event()) {
			JsonObject events = content.objectOr("events", null);
			events = events == null ? Json.object() : Json.parse(events.write()).asObject();
			events.put(right.key(), level);
			for (String type : right.also()) {
				events.put(type, level);
			}
			content.put("events", events);
		} else if ("notifications.room".equals(right.key())) {
			JsonObject notifications = content.objectOr("notifications", null);
			notifications = notifications == null ? Json.object() : Json.parse(notifications.write()).asObject();
			notifications.put("room", level);
			content.put("notifications", notifications);
		} else {
			content.put(right.key(), level);
		}
		JsonObject updated = content;
		container.executors().network.execute(() -> {
			try {
				new RoomApi(container.api()).setState(roomId, "m.room.power_levels", "", updated);
				levels = updated;
				Logger.i(TAG, "the permission " + right.key() + " of the room " + roomId + " now needs level " + level);
				container.executors().postToMain(() -> {
					Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
					load();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the permission could not be changed", e);
				container.executors().postToMain(() -> Toast.makeText(this, getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show());
			}
		});
	}
}
