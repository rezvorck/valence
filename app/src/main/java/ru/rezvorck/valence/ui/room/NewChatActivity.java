package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.AccountDataApi;
import ru.rezvorck.valence.matrix.api.ProfileApi;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.matrix.model.Membership;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public class NewChatActivity extends BaseActivity {
	private static final String TAG = "Room";

	public static final String EXTRA_PICK = "pick";
	public static final String EXTRA_USER = "user";
	public static final String EXTRA_USERS = "users";

	public static android.content.Intent pickIntent(Context context) {
		return new android.content.Intent(context, NewChatActivity.class).putExtra(EXTRA_PICK, true);
	}

	public static void write(Context context, String userId) {
		AppContainer container = ru.rezvorck.valence.app.ValenceApp.container(context);
		String self = container.sessions().get() == null ? "" : container.sessions().get().userId();
		if (userId == null || userId.equals(self)) {
			return;
		}
		container.executors().db.execute(() -> {
			String existing = directWith(container, self, userId);
			container.executors().postToMain(() -> {
				if (existing != null) {
					context.startActivity(RoomActivity.intent(context, existing));
				} else {
					context.startActivity(new Intent(context, NewChatActivity.class).putExtra(EXTRA_USER, userId));
				}
			});
		});
	}

	public static String directWith(AppContainer container, String self, String userId) {
		String byRule = null;
		for (RoomEntity room : container.database().rooms().all()) {
			if (!(Membership.JOIN.equals(room.membership) || Membership.INVITE.equals(room.membership)) || !room.isDm()) {
				continue;
			}
			int others = 0;
			boolean them = false;
			for (ru.rezvorck.valence.data.RoomMemberEntity other : container.database().roomMembers().ofRoom(room.roomId)) {
				if (other.userId.equals(self) || !(Membership.JOIN.equals(other.membership) || Membership.INVITE.equals(other.membership))) {
					continue;
				}
				others++;
				them |= other.userId.equals(userId);
			}
			if (!them || others != 1) {
				continue;
			}
			if (room.isDirect) {
				return room.roomId;
			}
			if (byRule == null) {
				byRule = room.roomId;
			}
		}
		return byRule;
	}

	private LinearLayout results;
	private EditText search;
	private TextView status;
	private ImageLoader images;
	private final Runnable searchTask = this::search;
	private String lastTerm = "";
	private boolean busy;
	private boolean pick;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_new_chat);
		header(R.string.new_chat_title);
		AppContainer container = container();
		images = new ImageLoader(this, container.executors(), container.api());
		pick = getIntent().getBooleanExtra(EXTRA_PICK, false);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		results = findViewById(R.id.results);
		status = findViewById(R.id.status);
		search = findViewById(R.id.search);
		findViewById(R.id.pick_contacts).setOnClickListener(view -> pickContacts());
		Screens.glassField(search, this);
		search.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {}

			@Override
			public void afterTextChanged(android.text.Editable editable) {
				search.removeCallbacks(searchTask);
				search.postDelayed(searchTask, 350);
			}
		});
		search.setOnEditorActionListener((view, actionId, event) -> {
			search.removeCallbacks(searchTask);
			search.post(searchTask);
			return true;
		});
		String write = pick ? null : getIntent().getStringExtra(EXTRA_USER);
		if (write != null) {
			search.setVisibility(View.GONE);
			directChat(write);
			return;
		}
		search.requestFocus();
		((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT);
	}

	private void search() {
		if (busy) {
			return;
		}
		String term = search.getText().toString().trim();
		if (term.equals(lastTerm)) {
			return;
		}
		lastTerm = term;
		results.removeAllViews();
		if (term.isEmpty()) {
			status.setVisibility(View.GONE);
			return;
		}
		String address = pick ? null : address(term);
		AppContainer container = container();
		if (address != null) {
			status.setVisibility(View.GONE);
			results.addView(row(address, getString(R.string.new_chat_join, address), null, () -> join(address)));
			return;
		}
		if (term.length() < 2) {
			status.setText(R.string.search_too_short);
			status.setVisibility(View.VISIBLE);
			return;
		}
		status.setText(R.string.search_searching);
		status.setVisibility(View.VISIBLE);
		String self = container.sessions().get() == null ? "" : container.sessions().get().userId();
		container.executors().network.execute(() -> {
			List<JsonObject> found = new ArrayList<>();
			try {
				JsonArray hits = new ProfileApi(container.api()).search(term, 12);
				for (ru.rezvorck.valence.json.Json hit : hits.values()) {
					JsonObject user = hit.asObject();
					if (!self.equals(user.stringOr("user_id", ""))) {
						found.add(user);
					}
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the user search failed", e);
				container.executors().postToMain(() -> status.setText(R.string.search_failed));
			}
			container.executors().postToMain(() -> {
				if (!term.equals(lastTerm)) {
					return;
				}
				results.removeAllViews();
				status.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
				if (found.isEmpty()) {
					status.setText(R.string.search_no_results);
					return;
				}
				for (JsonObject user : found) {
					String id = user.stringOr("user_id", "");
					results.addView(row(RoomPreview.displayName(user.stringOr("display_name", null), id), id, user.stringOr("avatar_url", null), () -> {
						if (pick) {
							setResult(RESULT_OK, new Intent().putExtra(EXTRA_USER, id));
							finish();
						} else {
							directChat(id);
						}
					}));
				}
			});
		});
	}

	private void pickContacts() {
		AppContainer dependencies = container();
		String self = dependencies.sessions().get() == null ? null : dependencies.sessions().get().userId();
		if (self == null) {
			return;
		}
		dependencies.executors().db.execute(() -> {
			List<ru.rezvorck.valence.ui.home.MainActivity.Contact> contacts = ru.rezvorck.valence.ui.home.MainActivity.contacts(dependencies, self);
			dependencies.executors().postToMain(() -> {
				if (isFinishing() || isDestroyed()) {
					return;
				}
				if (contacts.isEmpty()) {
					toast(R.string.new_group_no_contacts);
					return;
				}
				String[] names = new String[contacts.size()];
				for (int i = 0; i < contacts.size(); i++) {
					names[i] = contacts.get(i).displayName();
				}
				if (!pick) {
					new android.app.AlertDialog.Builder(this)
							.setTitle(R.string.new_group_from_contacts)
							.setItems(names, (dialog, which) -> directChat(contacts.get(which).userId()))
							.setNegativeButton(android.R.string.cancel, null)
							.show();
					return;
				}
				boolean[] checked = new boolean[contacts.size()];
				new android.app.AlertDialog.Builder(this)
						.setTitle(R.string.new_group_from_contacts)
						.setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
						.setPositiveButton(android.R.string.ok, (dialog, which) -> {
							ArrayList<String> chosen = new ArrayList<>();
							for (int i = 0; i < contacts.size(); i++) {
								if (checked[i]) {
									chosen.add(contacts.get(i).userId());
								}
							}
							if (chosen.isEmpty()) {
								return;
							}
							setResult(RESULT_OK, new Intent().putExtra(EXTRA_USERS, chosen));
							finish();
						})
						.setNegativeButton(android.R.string.cancel, null)
						.show();
			});
		});
	}

	static String address(String term) {
		String value = term.trim();
		if (value.startsWith("https://matrix.to/#/")) {
			value = value.substring("https://matrix.to/#/".length());
		} else if (value.startsWith("https://matrix.to/#")) {
			value = value.substring("https://matrix.to/#".length());
		} else if (value.startsWith("matrix.to/#/")) {
			value = value.substring("matrix.to/#/".length());
		}
		if (value.startsWith("#") || value.startsWith("!")) {
			return ru.rezvorck.valence.util.Forms.decodeComponent(value);
		}
		return null;
	}

	private void join(String address) {
		if (busy) {
			return;
		}
		busy = true;
		status.setText(R.string.new_chat_joining);
		status.setVisibility(View.VISIBLE);
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				String roomId = new RoomApi(container.api()).joinByAddress(address);
				Logger.i(TAG, "joined " + address);
				openWhenStored(roomId);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the room could not be joined", e);
				container.executors().postToMain(() -> failed(e));
			}
		});
	}

	private void directChat(String userId) {
		if (busy) {
			return;
		}
		busy = true;
		status.setText(R.string.new_chat_creating);
		status.setVisibility(View.VISIBLE);
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				String roomId = createDirect(container, userId);
				Logger.i(TAG, "a direct chat was created with " + userId);
				openWhenStored(roomId);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the direct chat could not be created", e);
				container.executors().postToMain(() -> failed(e));
			}
		});
	}

	public static String createDirect(AppContainer container, String userId) throws IOException {
		RoomApi rooms = new RoomApi(container.api());
		JsonObject body = Json.object()
				.put("preset", "trusted_private_chat")
				.put("is_direct", true)
				.put("invite", Json.array().add(userId))

				.put("initial_state", Json.array().add(Json.object().put("type", "m.room.encryption").put("state_key", "").put("content", Json.object().put("algorithm", "m.megolm.v1.aes-sha2"))));
		String roomId = rooms.createRoom(body);
		markDirect(container, userId, roomId);
		return roomId;
	}

	public static void markDirect(AppContainer container, String userId, String roomId) throws IOException {
		String self = container.sessions().get() == null ? null : container.sessions().get().userId();
		if (self == null) {
			return;
		}
		AccountDataApi data = new AccountDataApi(container.api(), self);
		JsonObject direct = data.get("m.direct");
		JsonArray rooms = direct.arrayOr(userId, Json.array());
		boolean known = false;
		for (ru.rezvorck.valence.json.Json id : rooms.values()) {
			known |= roomId.equals(id.asString());
		}
		if (!known) {
			rooms.add(roomId);
		}
		direct.put(userId, rooms);
		data.put("m.direct", direct);
		AppContainer dependencies = container;
		container.executors().db.execute(() -> {
			ru.rezvorck.valence.sync.SyncReducer.storeAccountData(dependencies.database(), "m.direct", direct);
			dependencies.db().touch("rooms", "events");
		});
	}

	public static void unmarkDirect(AppContainer container, String roomId) throws IOException {
		String self = container.sessions().get() == null ? null : container.sessions().get().userId();
		if (self == null) {
			return;
		}
		AccountDataApi data = new AccountDataApi(container.api(), self);
		JsonObject direct = data.get("m.direct");
		boolean changed = false;
		for (String user : new ArrayList<>(direct.keys())) {
			JsonArray rooms = direct.arrayOr(user, Json.array());
			JsonArray kept = Json.array();
			for (ru.rezvorck.valence.json.Json id : rooms.values()) {
				if (!roomId.equals(id.asString())) {
					kept.add(id);
				} else {
					changed = true;
				}
			}
			direct.put(user, kept);
		}
		if (changed) {
			data.put("m.direct", direct);
			AppContainer dependencies = container;
			container.executors().db.execute(() -> {
				ru.rezvorck.valence.sync.SyncReducer.storeAccountData(dependencies.database(), "m.direct", direct);
				dependencies.db().touch("rooms", "events");
			});
		}
	}

	public static void openWhenStored(AppContainer container, String roomId, Runnable open, Runnable failed) {
		container.executors().db.execute(() -> {
			RoomEntity room = null;
			for (int attempt = 0; attempt < 40 && room == null; attempt++) {
				room = container.database().rooms().get(roomId);
				if (room != null && !Membership.JOIN.equals(room.membership)) {
					room = null;
				}
				if (room == null) {
					try {
						Thread.sleep(250);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						break;
					}
				}
			}
			container.executors().postToMain(room == null ? failed : open);
		});
	}

	private void openWhenStored(String roomId) {
		String id = roomId;
		openWhenStored(container(), id, () -> {
			busy = false;
			startActivity(RoomActivity.intent(this, id));
			finish();
		}, () -> {
			busy = false;
			toast(getString(R.string.new_chat_created_open_later));
			finish();
		});
	}

	private void failed(Exception e) {
		busy = false;
		status.setVisibility(View.GONE);
		toast(getString(R.string.room_request_failed, e.getMessage()));
	}

	View row(String name, String id, String avatarUrl, Runnable onClick) {
		View view = LayoutInflater.from(this).inflate(R.layout.item_pick, results, false);
		AvatarView avatar = view.findViewById(R.id.avatar);
		avatar.bind(images, avatarUrl, name);
		((TextView) view.findViewById(R.id.name)).setText(name);
		((TextView) view.findViewById(R.id.id)).setText(id.startsWith("#") || id.startsWith("!") ? id : id);
		view.setOnClickListener(v -> onClick.run());
		return view;
	}
}
