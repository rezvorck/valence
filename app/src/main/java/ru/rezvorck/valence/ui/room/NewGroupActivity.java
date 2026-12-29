package ru.rezvorck.valence.ui.room;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.matrix.api.ProfileApi;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public class NewGroupActivity extends BaseActivity {
	public static final String EXTRA_KIND = "kind";
	public static final int KIND_ROOM = 0;
	public static final int KIND_CHANNEL = 1;
	public static final int KIND_GROUP = 2;
	public static final int KIND_FORUM = 3;

	public static final String EXTRA_PARENT_SPACE = "parent_space";
	private static final int REQUEST_AVATAR = 11;
	private static final String TAG = "Room";

	private int kind = KIND_ROOM;
	private String parentSpace;

	private final Map<String, String> picked = new LinkedHashMap<>();
	private final Runnable searchTask = this::search;
	private LinearLayout results;
	private LinearLayout pickedList;
	private TextView pickedTitle;
	private EditText search;
	private ImageLoader images;
	private String lastTerm = "";
	private boolean busy;

	private EditText address;
	private boolean addressEdited;
	private boolean suggesting;

	private static final int ACCESS_PUBLIC = 0;
	private static final int ACCESS_FORUM = 1;
	private static final int ACCESS_INVITE = 2;
	private int access;
	private AvatarView avatar;

	private Uri picture;
	private android.widget.Switch encryption;
	private TextView encryptionHelp;
	private android.widget.Switch open;
	private TextView openHelp;

	private android.widget.Switch forum;
	private android.widget.Switch channel;
	private TextView historyValue;
	private String history = "shared";
	private android.widget.Switch guests;

	private TextView accessValue;
	private android.widget.Switch listed;

	private static final String[] VISIBILITIES = {"shared", "invited", "joined", "world_readable"};
	private static final int[] VISIBILITY_NAMES = {R.string.history_shared, R.string.history_invited, R.string.history_joined, R.string.history_world_readable};

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		kind = getIntent().getIntExtra(EXTRA_KIND, KIND_ROOM);
		parentSpace = getIntent().getStringExtra(EXTRA_PARENT_SPACE);
		setContentView(R.layout.activity_new_group);
		header(R.string.new_group_title);
		AppContainer container = container();
		images = new ImageLoader(this, container.executors(), container.api());
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		((TextView) findViewById(R.id.title)).setText(titleOf(kind));
		results = findViewById(R.id.results);
		pickedList = findViewById(R.id.picked);
		pickedTitle = findViewById(R.id.picked_title);
		search = findViewById(R.id.search);
		findViewById(R.id.pick_contacts).setOnClickListener(view -> pickContacts());
		avatar = findViewById(R.id.avatar);
		avatar.setOnClickListener(view -> pickPicture());
		findViewById(R.id.topic).setVisibility(showsTopic(kind) ? View.VISIBLE : View.GONE);
		View encryptionRow = findViewById(R.id.encryption_switch);
		encryptionRow.setVisibility(showsEncryption(kind) ? View.VISIBLE : View.GONE);
		encryption = encryptionRow.findViewById(R.id.switch_view);
		((TextView) encryptionRow.findViewById(android.R.id.text1)).setText(R.string.room_encryption);
		encryptionHelp = encryptionRow.findViewById(android.R.id.text2);
		encryption.setChecked(true);
		View openRow = findViewById(R.id.public_switch);
		((TextView) openRow.findViewById(android.R.id.text1)).setText(labelOf(kind));
		open = openRow.findViewById(R.id.switch_view);
		openHelp = openRow.findViewById(android.R.id.text2);

		openRow.setVisibility(View.VISIBLE);
		access = parentSpace != null ? ACCESS_FORUM : ACCESS_INVITE;
		View accessRow = findViewById(R.id.access_row);
		accessRow.setVisibility(kind == KIND_ROOM ? View.VISIBLE : View.GONE);
		((TextView) accessRow.findViewById(android.R.id.text1)).setText(R.string.room_access);
		accessValue = accessRow.findViewById(android.R.id.text2);
		accessRow.setOnClickListener(view -> pickAccess());
		View listedRow = findViewById(R.id.listed_switch);
		listedRow.setVisibility(kind == KIND_ROOM ? View.VISIBLE : View.GONE);
		((TextView) listedRow.findViewById(android.R.id.text1)).setText(R.string.room_directory_row);
		((TextView) listedRow.findViewById(android.R.id.text2)).setText(R.string.room_directory_help);
		listed = listedRow.findViewById(R.id.switch_view);
		listed.setChecked(true);

		address = findViewById(R.id.address);
		open.setOnCheckedChangeListener((button, checked) -> applyAccess());
		View direct = findViewById(R.id.direct_switch);
		direct.setVisibility(kind == KIND_ROOM ? View.VISIBLE : View.GONE);
		((TextView) direct.findViewById(android.R.id.text1)).setText(R.string.new_group_direct);
		((TextView) direct.findViewById(android.R.id.text2)).setText(R.string.new_group_direct_help);

		boolean universal = kind == KIND_ROOM;
		View forumRow = findViewById(R.id.forum_switch);
		forumRow.setVisibility(universal ? View.VISIBLE : View.GONE);
		((TextView) forumRow.findViewById(android.R.id.text1)).setText(R.string.new_group_forum);
		((TextView) forumRow.findViewById(android.R.id.text2)).setText(R.string.new_group_forum_help);
		forum = forumRow.findViewById(R.id.switch_view);
		View channelRow = findViewById(R.id.channel_switch);
		channelRow.setVisibility(universal ? View.VISIBLE : View.GONE);
		((TextView) channelRow.findViewById(android.R.id.text1)).setText(R.string.channel);
		((TextView) channelRow.findViewById(android.R.id.text2)).setText(R.string.channel_help);
		channel = channelRow.findViewById(R.id.switch_view);
		View historyRow = findViewById(R.id.history_row);
		historyRow.setVisibility(universal ? View.VISIBLE : View.GONE);
		((TextView) historyRow.findViewById(android.R.id.text1)).setText(R.string.room_history);
		historyValue = historyRow.findViewById(android.R.id.text2);
		historyValue.setText(R.string.history_shared);
		historyRow.setOnClickListener(view -> pickHistory());
		View guestRow = findViewById(R.id.guest_switch);
		guestRow.setVisibility(universal ? View.VISIBLE : View.GONE);
		((TextView) guestRow.findViewById(android.R.id.text1)).setText(R.string.room_guests_switch);
		((TextView) guestRow.findViewById(android.R.id.text2)).setText(R.string.room_guests_help);
		guests = guestRow.findViewById(R.id.switch_view);
		applyAccess();
		EditText nameField = findViewById(R.id.name);

		Screens.glassField(nameField, this);
		Screens.glassField(findViewById(R.id.topic), this);
		Screens.glassField(address, this);
		Screens.glassField(search, this);
		nameField.setHint(hintOf(kind));
		nameField.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {}

			@Override
			public void afterTextChanged(android.text.Editable editable) {
				if (picture == null) {
					avatar.bind(images, null, editable.toString());
				}
				if (addressEdited) {
					return;
				}
				suggesting = true;
				address.setText(RoomApi.suggestAddress(editable.toString()));
				address.setSelection(address.length());
				suggesting = false;
			}
		});
		address.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {}

			@Override
			public void afterTextChanged(android.text.Editable editable) {
				if (!suggesting) {
					addressEdited = true;
				}
			}
		});
		Button create = findViewById(R.id.button_create);
		create.setOnClickListener(view -> create());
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
	}

	private static int titleOf(int kind) {
		switch (kind) {
			case KIND_CHANNEL:
				return R.string.new_channel_title;
			case KIND_GROUP:
				return R.string.new_group_title;
			case KIND_FORUM:
				return R.string.new_forum_title;
			default:
				return R.string.new_room_title;
		}
	}

	private static int hintOf(int kind) {
		switch (kind) {
			case KIND_CHANNEL:
				return R.string.channel_name_hint;
			case KIND_GROUP:
				return R.string.group_name_hint;
			case KIND_FORUM:
				return R.string.forum_name_hint;
			default:
				return R.string.new_group_name_hint;
		}
	}

	private static int labelOf(int kind) {
		switch (kind) {
			case KIND_CHANNEL:
				return R.string.public_channel;
			case KIND_GROUP:
				return R.string.public_group;
			case KIND_FORUM:
				return R.string.public_forum;
			default:
				return R.string.group_public;
		}
	}

	private static int creatingOf(int kind) {
		switch (kind) {
			case KIND_CHANNEL:
				return R.string.new_channel_creating;
			case KIND_GROUP:
				return R.string.new_group_creating;
			case KIND_FORUM:
				return R.string.new_forum_creating;
			default:
				return R.string.new_room_creating;
		}
	}

	private static String nameOf(int kind) {
		switch (kind) {
			case KIND_CHANNEL:
				return "channel";
			case KIND_GROUP:
				return "group";
			case KIND_FORUM:
				return "forum";
			default:
				return "room";
		}
	}

	private static boolean showsTopic(int kind) {
		return kind != KIND_GROUP;
	}

	private static boolean showsEncryption(int kind) {
		return kind == KIND_GROUP || kind == KIND_ROOM;
	}

	private void pickAccess() {
		boolean inForum = parentSpace != null;
		String[] items = inForum ? new String[] {getString(R.string.room_access_public), getString(R.string.room_access_forum), getString(R.string.room_access_private)}
				: new String[] {getString(R.string.room_access_public), getString(R.string.room_access_private)};
		int checked = inForum ? access : access == ACCESS_PUBLIC ? 0 : 1;
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.room_access)
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					setAccess(inForum ? which : which == 0 ? ACCESS_PUBLIC : ACCESS_INVITE);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void setAccess(int which) {
		access = which;
		open.setChecked(which == ACCESS_PUBLIC);
		applyAccess();
	}

	private int accessName(int which) {
		return which == ACCESS_PUBLIC ? R.string.room_access_public : which == ACCESS_FORUM ? R.string.room_access_forum : R.string.room_access_private;
	}

	private void applyAccess() {
		boolean pub = open.isChecked();
		if (pub) {
			access = ACCESS_PUBLIC;
		} else if (access == ACCESS_PUBLIC) {
			access = parentSpace != null ? ACCESS_FORUM : ACCESS_INVITE;
		}
		address.setVisibility(pub ? View.VISIBLE : View.GONE);
		if (accessValue != null) {
			accessValue.setText(getString(accessName(access)));
			((View) listed.getParent()).setVisibility(pub ? View.VISIBLE : View.GONE);
			listed.setEnabled(pub);
		}
		openHelp.setText(pub ? R.string.group_public_help : access == ACCESS_FORUM ? R.string.access_forum_help : R.string.room_access_private);
		boolean locked = pub && showsEncryption(kind);
		encryptionHelp.setText(locked ? R.string.public_no_encryption : R.string.encryption_create_help);
		encryption.setEnabled(!locked);
		encryption.setChecked(!locked && showsEncryption(kind));
		findViewById(R.id.encryption_switch).setAlpha(locked ? 0.45f : 1f);
	}

	private void pickHistory() {
		String[] items = new String[VISIBILITIES.length];
		for (int i = 0; i < items.length; i++) {
			items[i] = getString(VISIBILITY_NAMES[i]);
		}
		int checked = 0;
		for (int i = 0; i < VISIBILITIES.length; i++) {
			if (VISIBILITIES[i].equals(history)) {
				checked = i;
			}
		}
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.room_history)
				.setSingleChoiceItems(items, checked, (dialog, which) -> {
					dialog.dismiss();
					history = VISIBILITIES[which];
					historyValue.setText(VISIBILITY_NAMES[which]);
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	public static android.content.Intent intent(android.content.Context context, int kind) {
		return new android.content.Intent(context, NewGroupActivity.class).putExtra(EXTRA_KIND, kind);
	}

	private void pickPicture() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
		intent.addCategory(Intent.CATEGORY_OPENABLE);
		intent.setType("image/*");
		startActivityForResult(intent, REQUEST_AVATAR);
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode != REQUEST_AVATAR || resultCode != RESULT_OK || data == null || data.getData() == null) {
			return;
		}
		Uri uri = data.getData();
		AppContainer container = container();
		container.executors().io.execute(() -> {
			Bitmap bitmap = null;
			try {
				BitmapFactory.Options bounds = new BitmapFactory.Options();
				bounds.inJustDecodeBounds = true;
				try (InputStream in = getContentResolver().openInputStream(uri)) {
					BitmapFactory.decodeStream(in, null, bounds);
				}
				int sample = 1;
				while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) {
					sample *= 2;
				}
				BitmapFactory.Options options = new BitmapFactory.Options();
				options.inSampleSize = sample;
				try (InputStream in = getContentResolver().openInputStream(uri)) {
					bitmap = BitmapFactory.decodeStream(in, null, options);
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the chosen picture could not be read", e);
			}
			Bitmap shown = bitmap;
			container.executors().postToMain(() -> {
				if (isDestroyed() || isFinishing()) {
					return;
				}
				if (shown == null) {
					Toast.makeText(this, R.string.picture_unreadable, Toast.LENGTH_SHORT).show();
					return;
				}
				picture = uri;
				avatar.setPicture(shown);
			});
		});
	}

	private void search() {
		String term = search.getText().toString().trim();
		if (term.equals(lastTerm) || term.length() < 2) {
			return;
		}
		lastTerm = term;
		AppContainer container = container();
		String self = container.sessions().get() == null ? "" : container.sessions().get().userId();
		container.executors().network.execute(() -> {
			List<JsonObject> found = new ArrayList<>();
			try {
				for (ru.rezvorck.valence.json.Json hit : new ProfileApi(container.api()).search(term, 12).values()) {
					JsonObject user = hit.asObject();
					if (!self.equals(user.stringOr("user_id", ""))) {
						found.add(user);
					}
				}
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the user search failed", e);
			}
			container.executors().postToMain(() -> {
				if (!term.equals(lastTerm)) {
					return;
				}
				results.removeAllViews();
				for (JsonObject user : found) {
					String id = user.stringOr("user_id", "");
					if (picked.containsKey(id)) {
						continue;
					}
					String name = RoomPreview.displayName(user.stringOr("display_name", null), id);
					results.addView(row(name, id, user.stringOr("avatar_url", null), () -> {
						picked.put(id, name);
						search.setText("");
						lastTerm = "";
						results.removeAllViews();
						renderPicked();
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
			List<ru.rezvorck.valence.ui.home.MainActivity.Contact> contacts = new ArrayList<>();
			for (ru.rezvorck.valence.ui.home.MainActivity.Contact contact : ru.rezvorck.valence.ui.home.MainActivity.contacts(dependencies, self)) {
				if (!picked.containsKey(contact.userId())) {
					contacts.add(contact);
				}
			}
			dependencies.executors().postToMain(() -> {
				if (isFinishing() || isDestroyed()) {
					return;
				}
				if (contacts.isEmpty()) {
					toast(R.string.new_group_no_contacts);
					return;
				}
				String[] names = new String[contacts.size()];
				boolean[] checked = new boolean[contacts.size()];
				for (int i = 0; i < contacts.size(); i++) {
					names[i] = contacts.get(i).displayName();
				}
				new android.app.AlertDialog.Builder(this)
						.setTitle(R.string.new_group_from_contacts)
						.setMultiChoiceItems(names, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
						.setPositiveButton(android.R.string.ok, (dialog, which) -> {
							for (int i = 0; i < contacts.size(); i++) {
								if (checked[i]) {
									picked.put(contacts.get(i).userId(), contacts.get(i).displayName());
								}
							}
							renderPicked();
						})
						.setNegativeButton(android.R.string.cancel, null)
						.show();
			});
		});
	}

	private void renderPicked() {
		pickedList.removeAllViews();
		pickedTitle.setVisibility(picked.isEmpty() ? View.GONE : View.VISIBLE);
		for (Map.Entry<String, String> user : picked.entrySet()) {
			pickedList.addView(row(user.getValue(), user.getKey(), null, () -> {
				picked.remove(user.getKey());
				renderPicked();
			}));
		}
	}

	private void create() {
		if (busy) {
			return;
		}
		EditText nameField = findViewById(R.id.name);
		String name = nameField.getText().toString().trim();
		if (name.isEmpty()) {
			nameField.requestFocus();
			return;
		}
		String topic = ((EditText) findViewById(R.id.topic)).getText().toString().trim();

		boolean pub = open.isChecked();
		boolean byForum = access == ACCESS_FORUM;
		String alias = pub ? address.getText().toString().trim() : "";
		boolean encrypt = showsEncryption(kind) && encryption.isChecked();

		boolean direct = kind == KIND_ROOM && ((android.widget.Switch) findViewById(R.id.direct_switch).findViewById(R.id.switch_view)).isChecked();

		boolean asForum = kind == KIND_FORUM || kind == KIND_ROOM && forum.isChecked();
		boolean asChannel = kind == KIND_CHANNEL || kind == KIND_ROOM && channel.isChecked();
		String asHistory = kind == KIND_ROOM ? history : "shared";
		boolean asGuests = kind == KIND_ROOM && guests.isChecked();
		busy = true;
		((Button) findViewById(R.id.button_create)).setText(creatingOf(kind));
		((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(search.getWindowToken(), 0);
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				JsonArray invite = Json.array();
				for (String id : picked.keySet()) {
					invite.add(id);
				}
				RoomApi rooms = new RoomApi(container.api());

				String pictureUrl = null;
				if (picture != null) {
					try {
						pictureUrl = uploadPicture(container);
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the new room's picture could not be uploaded", e);
					}
				}
				JsonArray initial = Json.array();
				JsonObject body = Json.object().put("preset", pub ? "public_chat" : "private_chat").put("name", name).put("invite", invite);
				if (!topic.isEmpty()) {
					body.put("topic", topic);
				}
				if (asForum) {
					body.put("creation_content", Json.object().put("type", "m.space"));
				}
				if (pub) {
					boolean inDirectory = kind == KIND_ROOM ? listed.isChecked() : true;
					body.put("visibility", inDirectory ? "public" : "private");
					if (!alias.isEmpty()) {
						body.put("room_alias_name", alias);
					}
				} else if (parentSpace != null && byForum) {
					initial.add(Json.object().put("type", "m.room.join_rules").put("state_key", "").put("content", Json.object().put("join_rule", "restricted").put("allow", Json.array().add(Json.object().put("type", "m.room_membership").put("room_id", parentSpace)))));
				}
				JsonObject override = Json.object();
				if (asChannel || asForum) {
					override.put("events_default", 50L);
				}

				override.put("events", Json.object().put("org.matrix.msc3401.call.member", 0L).put("m.call.member", 0L));
				body.put("power_level_content_override", override);
				if (!"shared".equals(asHistory)) {
					initial.add(Json.object().put("type", "m.room.history_visibility").put("state_key", "").put("content", Json.object().put("history_visibility", asHistory)));
				}
				if (asGuests) {
					initial.add(Json.object().put("type", "m.room.guest_access").put("state_key", "").put("content", Json.object().put("guest_access", "can_join")));
				}
				if (direct) {
					body.put("is_direct", true);
				}
				if (encrypt) {
					initial.add(Json.object().put("type", "m.room.encryption").put("state_key", "").put("content", Json.object().put("algorithm", "m.megolm.v1.aes-sha2")));
				}
				if (pictureUrl != null) {
					initial.add(Json.object().put("type", "m.room.avatar").put("state_key", "").put("content", Json.object().put("url", pictureUrl)));
				}
				if (initial.size() > 0) {
					body.put("initial_state", initial);
				}
				String roomId = rooms.createRoom(body);
				if (parentSpace != null) {
					try {
						Spaces.add(container, parentSpace, roomId, Spaces.serverOf(container.sessions().get().userId()), true);
					} catch (Exception e) {
						Logger.w(TAG, "the new room could not be added to the forum", e);
					}
				}
				if (direct) {
					for (String id : picked.keySet()) {
						NewChatActivity.markDirect(container, id, roomId);
					}
				}
				Logger.i(TAG, "a " + nameOf(kind) + " was created: " + picked.size() + " invited" + (direct ? ", a direct chat" : "") + (kind == KIND_ROOM && asForum ? ", a forum" : "") + (asForum ? ", only the administrators write" : "") + (kind == KIND_ROOM && asChannel ? ", a channel" : "") + (kind == KIND_ROOM && !"shared".equals(asHistory) ? ", history " + asHistory : "") + (parentSpace != null && byForum ? ", enterable by the forum's members" : "") + (asGuests ? ", guests" : "") + (pictureUrl == null ? (picture == null ? "" : ", without its picture") : ", with its picture"));
				final boolean pictureLost = picture != null && pictureUrl == null;
				NewChatActivity.openWhenStored(container, roomId, () -> {
					busy = false;
					startActivity(RoomActivity.intent(this, roomId));
					if (pictureLost) {
						Toast.makeText(this, R.string.avatar_upload_failed, Toast.LENGTH_LONG).show();
					}
					finish();
				}, () -> {
					busy = false;
					Toast.makeText(this, R.string.new_chat_created_open_later, Toast.LENGTH_LONG).show();
					finish();
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the " + nameOf(kind) + " could not be created", e);
				boolean taken = e instanceof ru.rezvorck.valence.net.ApiException api && "M_ROOM_IN_USE".equals(api.errcode);

				if (e instanceof ru.rezvorck.valence.net.ApiException limited && limited.status == 429) {
					long wait = limited.retryAfterMs > 0 ? Math.max(1, (limited.retryAfterMs + 999) / 1000) : 60;
					Toast.makeText(this, getString(R.string.room_create_limited, wait), Toast.LENGTH_LONG).show();
					return;
				}
				container.executors().postToMain(() -> {
					busy = false;
					Toast.makeText(this, taken ? getString(R.string.group_address_taken) : getString(R.string.room_request_failed, e.getMessage()), Toast.LENGTH_LONG).show();
					if (taken) {
						address.requestFocus();
					}
				});
			}
		});
	}

	private String uploadPicture(AppContainer container) throws IOException {
		File file = new File(getCacheDir(), "room-avatar-" + System.currentTimeMillis());
		String mime = getContentResolver().getType(picture);
		try (InputStream in = getContentResolver().openInputStream(picture); FileOutputStream out = new FileOutputStream(file)) {
			byte[] buffer = new byte[64 * 1024];
			int read;
			while ((read = in.read(buffer)) > 0) {
				out.write(buffer, 0, read);
			}
		}
		try {
			String mxc = Json.parse(container.api().upload(MediaApi.uploadPath("avatar"), file, mime == null ? "image/jpeg" : mime).body()).asObject().string("content_uri");
			Logger.i(TAG, "the new room's picture is uploaded: " + mxc);
			return mxc;
		} finally {
			file.delete();
		}
	}

	private View row(String name, String id, String avatarUrl, Runnable onClick) {
		View view = LayoutInflater.from(this).inflate(R.layout.item_pick, null, false);
		((AvatarView) view.findViewById(R.id.avatar)).bind(images, avatarUrl, name);
		((TextView) view.findViewById(R.id.name)).setText(name);
		((TextView) view.findViewById(R.id.id)).setText(id);
		view.setOnClickListener(v -> onClick.run());
		return view;
	}
}
