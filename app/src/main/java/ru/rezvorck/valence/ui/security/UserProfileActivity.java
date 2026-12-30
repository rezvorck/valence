package ru.rezvorck.valence.ui.security;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import java.io.IOException;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.Ignored;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.matrix.api.AccountDataApi;
import ru.rezvorck.valence.matrix.api.ProfileApi;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.room.ImageViewerActivity;
import ru.rezvorck.valence.ui.room.NewChatActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;
import ru.rezvorck.valence.R;

public class UserProfileActivity extends BaseActivity {
	private static final String TAG = "Profile";
	private static final String EXTRA_USER = "user";

	private AppContainer container;
	private String self;
	private String user;
	private String name;
	private boolean selfProfile;

	private UserEntity stored;
	private boolean verified;
	private boolean ignored;
	private boolean contact;

	private ImageLoader images;
	private AvatarView avatar;
	private TextView nameView;
	private TextView presenceView;
	private LinearLayout list;

	public static Intent intent(Context context, String userId) {
		return new Intent(context, UserProfileActivity.class).putExtra(EXTRA_USER, userId);
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		container = container();
		if (container.sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_user_profile);
		self = container.sessions().get().userId();
		user = getIntent().getStringExtra(EXTRA_USER);
		if (user == null || user.isEmpty()) {
			finish();
			return;
		}
		selfProfile = user.equals(self);
		images = new ImageLoader(this, container.executors(), container.api());
		avatar = findViewById(R.id.profile_avatar);
		nameView = findViewById(R.id.profile_name);
		presenceView = findViewById(R.id.profile_presence);
		header(R.string.profile_title);
		list = findViewById(R.id.profile_list);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		findViewById(R.id.profile_copy).setOnClickListener(view -> Screens.copy(this, user));
		findViewById(R.id.profile_id).setOnClickListener(view -> Screens.copy(this, user));
		avatar.setOnClickListener(view -> {
			String url = stored == null ? null : stored.avatarUrl;
			if (url != null && !url.isEmpty()) {
				startActivity(ImageViewerActivity.intent(this, url, null, name));
			}
		});
		load();
		refresh();
		loadPresence();
	}

	private final android.os.Handler presenceHandler = new android.os.Handler(android.os.Looper.getMainLooper());
	private static final long PRESENCE_MS = 15_000L;
	private final Runnable presenceTick = new Runnable() {
		@Override
		public void run() {
			loadPresence();
			presenceHandler.postDelayed(this, PRESENCE_MS);
		}
	};

	@Override
	protected void onStart() {
		super.onStart();
		presenceHandler.removeCallbacks(presenceTick);
		presenceHandler.postDelayed(presenceTick, PRESENCE_MS);
	}

	@Override
	protected void onStop() {
		presenceHandler.removeCallbacks(presenceTick);
		super.onStop();
	}

	private void loadPresence() {
		AppContainer dependencies = container;
		String who = user;
		if (dependencies.api() == null) {
			return;
		}
		dependencies.executors().network.execute(() -> {
			try {
				ru.rezvorck.valence.matrix.model.Presence presence = ru.rezvorck.valence.matrix.model.Presence.of(new ProfileApi(dependencies.api()).presence(who));
				long now = System.currentTimeMillis();
				Logger.i(TAG, "the presence of " + who + " is read: " + presence.state() + (presence.lastActiveAgo() == null ? "" : ", active " + presence.lastActiveAgo() / 60000 + " min ago"));
				dependencies.executors().postToMain(() -> {
					if (isDestroyed() || isFinishing()) {
						return;
					}
					presenceView.setText(presence.describe(this, now));
					presenceView.setVisibility(android.view.View.VISIBLE);
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the presence of " + who + " could not be read", e);
			}
		});
	}

	private void load() {
		AppContainer dependencies = container;
		String who = user;
		dependencies.executors().db.execute(() -> {
			UserEntity profile = dependencies.database().users().get(who);
			boolean trust = dependencies.crypto() != null && dependencies.crypto().userVerified(who);
			boolean blocked = Ignored.users(dependencies.database()).contains(who);
			boolean saved = ru.rezvorck.valence.data.SavedContacts.users(dependencies.database()).contains(who);
			dependencies.executors().postToMain(() -> {
				if (isDestroyed()) {
					return;
				}
				stored = profile;
				contact = saved;
				verified = trust;
				ignored = blocked;
				render();
			});
		});
	}

	private void refresh() {
		AppContainer dependencies = container;
		String who = user;
		dependencies.executors().network.execute(() -> {
			try {
				ru.rezvorck.valence.json.JsonObject json = new ProfileApi(dependencies.api()).profile(who);
				String display = json.stringOr("displayname", null);
				String avatarUrl = json.stringOr("avatar_url", null);
				UserEntity fresh = new UserEntity();
				fresh.userId = who;
				fresh.displayName = display == null || display.isBlank() ? null : display;
				fresh.avatarUrl = avatarUrl == null || avatarUrl.isEmpty() ? null : avatarUrl;
				dependencies.executors().db.execute(() -> {
					ru.rezvorck.valence.sync.SyncReducer.storeUser(dependencies.database(), who, fresh.displayName, fresh.avatarUrl);
					dependencies.db().touch("rooms", "events");
				});
				Logger.i(TAG, "the profile of " + who + " is read from the server: " + (fresh.displayName == null ? "no name" : "named") + (fresh.avatarUrl == null ? ", no photo" : ", a photo"));
				dependencies.executors().postToMain(this::load);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the profile of " + who + " could not be read", e);
			}
		});
	}

	private void render() {
		name = RoomPreview.displayName(stored == null ? null : stored.displayName, user);
		avatar.bind(images, stored == null ? null : stored.avatarUrl, name);
		nameView.setText(name);
		nameView.setCompoundDrawablesWithIntrinsicBounds(verified ? R.drawable.ic_star : 0, 0, ignored ? R.drawable.ic_muted : 0, 0);
		nameView.setContentDescription(name + (verified ? ", " + getString(R.string.profile_verified) : "") + (ignored ? ", " + getString(R.string.profile_ignored) : ""));
		((TextView) findViewById(R.id.profile_id)).setText(user);

		list.removeAllViews();
		if (!selfProfile) {
			Screens.row(this, list, R.drawable.ic_send, R.string.member_write, (dialog, which) -> NewChatActivity.write(this, user));
		}
		Screens.row(this, list, R.drawable.ic_shield, R.string.profile_devices, (dialog, which) -> startActivity(selfProfile
				? DeviceVerification.devicesIntent(this)
				: DevicesActivity.forUser(this, user, name)));
		if (!selfProfile) {
			Screens.row(this, list, contact ? R.drawable.ic_nav_contacts_fill : R.drawable.ic_nav_contacts, contact ? R.string.profile_contact_remove : R.string.profile_contact_add, (dialog, which) -> setContact(!contact));
			if (ignored) {
				Screens.row(this, list, R.drawable.ic_notifications, R.string.member_unignore, (dialog, which) -> Screens.setUserIgnored(container, this, user, name, false, this::load));
			} else {
				Screens.row(this, list, R.drawable.ic_muted, R.string.member_ignore, (dialog, which) -> new android.app.AlertDialog.Builder(this)
						.setMessage(getString(R.string.member_ignore_confirm, name))
						.setPositiveButton(R.string.member_ignore, (d, w) -> Screens.setUserIgnored(container, this, user, name, true, this::load))
						.setNegativeButton(android.R.string.cancel, null)
						.show());
			}
		}
	}

	private void setContact(boolean add) {
		AppContainer dependencies = container;
		String who = user;
		dependencies.executors().network.execute(() -> {
			try {
				AccountDataApi data = new AccountDataApi(dependencies.api(), self);
				JsonObject content = data.get(ru.rezvorck.valence.matrix.model.ContactList.TYPE);
				JsonObject updated = ru.rezvorck.valence.matrix.model.ContactList.with(content, who, add);
				data.put(ru.rezvorck.valence.matrix.model.ContactList.TYPE, updated);
				dependencies.executors().db.execute(() -> {
					ru.rezvorck.valence.sync.SyncReducer.storeAccountData(dependencies.database(), ru.rezvorck.valence.matrix.model.ContactList.TYPE, updated);
					dependencies.db().touch("rooms", "events");
				});
				Logger.i(TAG, (add ? "added to contacts: " : "removed from contacts: ") + who);
				dependencies.executors().postToMain(() -> {
					if (!isDestroyed()) {
						toast(add ? R.string.profile_contact_added : R.string.profile_contact_removed);
						load();
					}
				});
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the contact could not be changed", e);
				dependencies.executors().postToMain(() -> {
					if (!isDestroyed()) {
						toast(getString(R.string.room_request_failed, e.getMessage()));
					}
				});
			}
		});
	}

	public static void open(Activity activity, String userId) {
		if (userId == null || userId.isEmpty() || "@room".equals(userId)) {
			return;
		}
		activity.startActivity(intent(activity, userId));
	}
}
