package ru.rezvorck.valence.ui.room;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.MotionEvent;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;
import android.widget.Toolbar;

import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutionException;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.AccountDataEntity;
import ru.rezvorck.valence.crypto.CryptoEngine;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.RoomAccountDataEntity;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.RoomMemberEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.data.Session;
import ru.rezvorck.valence.crypto.SecretStorage;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.json.JsonParseException;
import ru.rezvorck.valence.matrix.api.MediaApi;
import ru.rezvorck.valence.markdown.Markdown;
import ru.rezvorck.valence.markdown.MarkdownHtml;
import ru.rezvorck.valence.matrix.api.RoomApi;
import ru.rezvorck.valence.media.AudioPlayer;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.net.ApiClient;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Menus;
import ru.rezvorck.valence.ui.Router;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.SearchText;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.security.IdentityActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Live;
import ru.rezvorck.valence.util.Logger;

public class RoomActivity extends BaseActivity implements TimelineAdapter.Listener {
	private static final String TAG = "Room";
	private static final String EXTRA_ROOM = "room";

	private static final String EXTRA_NEEDLE = "needle";
	private static final String EXTRA_EVENT = "event";
	private static final String EXTRA_THREAD = "thread";
	private static final String STATE_MATCH = "match";
	private static final int PAGE = 100;

	private static final long ORDER_BASE = 1_000_000_000L;
	private static final long STALE_HISTORY_MS = 60_000L;

	private static final int FILL_PAGE_LIMIT = 12;

	private static final int EDGE = 8;
	private static final int REQUEST_PICK = 1;
	private static final int REQUEST_CAMERA = 2;
	private static final int REQUEST_VIDEO = 4;
	private static final int REQUEST_STICKER = 5;
	private static final int REQUEST_MICROPHONE = 41;
	private static final int REQUEST_CAMERA_PERMISSION = 42;
	private static final int REQUEST_FORWARD = 43;
	private static final int REQUEST_STICKER_PACK = 44;

	private record Forwarded(String type, JsonObject content) {}

	private List<Forwarded> pendingForward = List.of();
	private static final long TYPING_REPEAT_MS = 4_000;
	private static final long TYPING_STOP_MS = 6_000;
	private static final String[] QUICK_REACTIONS = {"\u2B50", "\uD83D\uDC4D", "\uD83D\uDC4E", "\u2764", "\uD83D\uDD25", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDC4F"};

	private String roomId;
	private String selfUserId;
	private AppContainer container;
	private RoomApi roomApi;
	private ru.rezvorck.valence.sync.Outbox outbox;
	private TimelineRows builder;
	private Toolbar toolbar;
	private AvatarView roomAvatar;
	private TextView roomTitle;

	private RoomPreview.Title roomTitleInfo;

	private volatile boolean left;

	private View composerRow;
	private View inviteBanner;

	private static final int EMOJI_ROWS = 6;
	private View emojiPanel;
	private android.widget.GridLayout emojiGrid;
	private android.widget.LinearLayout emojiCategories;

	private boolean stickerTab;
	private View emojiTabChip;
	private View stickerTabChip;
	private final Runnable stickerTyped = this::stickerSearch;
	private List<ru.rezvorck.valence.data.StickerPackEntity> stickerPacks = List.of();
	private String selectedPack;
	private android.widget.EditText emojiSearch;

	private MentionPicker picker;

	private volatile boolean roomMentionAllowed;

	private volatile boolean canPin;
	private volatile boolean canSend = true;
	private boolean composerLocked;

	private volatile JsonObject roomLevels;
	private volatile String roomCreator;
	private View pinnedBanner;
	private View readonlyBanner;
	private TextView pinnedText;

	private TextView pinnedCounter;
	private volatile boolean rightsRead;

	public String openRoomId() {
		return roomId;
	}
	private TextView roomSubtitle;
	private String memberSubtitle;
	private ImageLoader headerImages;
	private View jumpButton;
	private View recoveryBanner;

	private volatile Boolean storageLocked;
	private RecyclerView list;
	private LinearLayoutManager layout;
	private TimelineAdapter adapter;
	private ComposerEditText input;
	private View cancelButton;
	private View sendButton;
	private View micButton;
	private android.widget.ImageButton attachButton;
	private CharSequence attachDescription;
	private android.widget.TextView voiceTimer;
	private TextView composeHint;
	private File cameraFile;
	private boolean cameraForPhoto;

	private File cameraVideoFile;

	private record PendingAttachment(File file, String mime, String name, Keep keep) {}
	private PendingAttachment attachment;
	private View attachmentRow;
	private android.widget.ImageView attachmentIcon;
	private TextView attachmentName;

	private long fromOrder = 0;

	private long toOrder;
	private String fillToken;
	private boolean filling;
	private boolean contextLoading;

	private static final int CONTEXT_LIMIT = 40;
	private static final long CONTEXT_GAP = 2_000_000L;
	private boolean loadingHistory;
	private boolean atBottom;
	private String lastMarked;
	private TimelineRows.Message replyTo;
	private TimelineRows.Message editOf;
	private TimelineRows.Message selected;
	private PopupWindow popup;
	private String popupEventId;
	private String popupClosedEventId;
	private long popupClosedAt;
	private RoomEntity room;
	private int pendingAnchor = -1;

	private int pendingAnchorOffset;

	private volatile boolean historyExhausted;
	private boolean destroyed;
	private final Handler handler = new Handler(Looper.getMainLooper());
	private final Runnable typingStop = () -> setTyping(false);
	private long lastTypingSent;
	private volatile boolean typingActive;
	private Live.Observer<Long> eventsWatcher;
	private Live.Observer<Long> roomsWatcher;
	private Live.Observer<Map<String, List<String>>> typingWatcher;
	private Live.Observer<Session> sessionWatcher;

	private record Match(String eventId, long serverOrder, long ts) {}

	private int resumeMatch = -1;

	private volatile Map<String, String> latestEdits = Map.of();
	private android.widget.EditText searchField;
	private final Runnable typed = this::retyped;

	private void retyped() {
		needle = searchField == null ? "" : SearchText.normalize(searchField.getText().toString());
		matches.clear();
		matchIndex = -1;
		matchFloor = 0;
		adapter.setHighlight(null);
		searchUp.setVisibility(View.GONE);
		searchDown.setVisibility(View.GONE);
		if (!needle.isEmpty()) {
			loadMatches();
		}
	}

	private String needle = "";
	private final List<Match> matches = new ArrayList<>();
	private int matchIndex = -1;

	private String pendingTarget;

	private String pendingEvent;

	private volatile List<String> pinnedOrder = List.of();

	private volatile Map<String, CharSequence> pinnedLines = Map.of();

	private volatile String pinnedShownId;

	private String threadRoot;

	private volatile java.util.Set<String> pinned = new java.util.LinkedHashSet<>();
	private volatile boolean pinnedRead;

	private volatile long pinnedFailedAt;
	private static final long PINNED_RETRY_MS = 15_000;

	private volatile long matchFloor;

	private boolean positioned;
	private int fillPages;

	private boolean searchOpen;
	private View searchUp;
	private View searchDown;

	public static Intent intent(Context context, String roomId) {
		return new Intent(context, RoomActivity.class).putExtra(EXTRA_ROOM, roomId);
	}

	public static Intent intent(Context context, String roomId, @Nullable String needle) {
		Intent intent = intent(context, roomId);
		return needle == null || needle.isEmpty() ? intent : intent.putExtra(EXTRA_NEEDLE, needle);
	}

	public static Intent atEvent(Context context, String roomId, String eventId) {
		return intent(context, roomId).putExtra(EXTRA_EVENT, eventId);
	}

	public static Intent atThread(Context context, String roomId, String rootEventId) {
		return intent(context, roomId).putExtra(EXTRA_THREAD, rootEventId);
	}

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		roomId = getIntent().getStringExtra(EXTRA_ROOM);
		if (roomId == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_room);
		applyChatBackground();
		container = container();
		Session session = container.sessions().get();
		selfUserId = session != null ? session.userId() : null;
		ApiClient api = container.api();
		ImageLoader images = new ImageLoader(this, container.executors(), api);
		headerImages = images;
		roomApi = api == null ? null : new RoomApi(api);
		outbox = container.outbox();
		builder = new TimelineRows(container.database());
		builder.verifiedBy(user -> container.crypto() != null && container.crypto().userVerified(user));

		toolbar = findViewById(R.id.toolbar);
		toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
		toolbar.setNavigationOnClickListener(view -> finish());
		toolbar.inflateMenu(R.menu.room);
		searchField = findViewById(R.id.search_field);
		Screens.glassField(searchField, this);
		searchField.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {}

			@Override
			public void afterTextChanged(android.text.Editable s) {
				handler.removeCallbacks(typed);
				handler.postDelayed(typed, 400);
			}
		});
		searchField.setOnEditorActionListener((view, actionId, event) -> {
			handler.removeCallbacks(typed);
			typed.run();
			return true;
		});
		toolbar.setOnMenuItemClickListener(item -> {
			if (item.getItemId() == R.id.action_room_more) {
				showRoomMenu();
				return true;
			}
			return false;
		});
		roomAvatar = findViewById(R.id.room_avatar);
		roomTitle = findViewById(R.id.room_title);
		roomSubtitle = findViewById(R.id.room_subtitle);

		View.OnClickListener openSettings = view -> {
			if (room != null && ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(room.membership)) {
				startActivity(RoomSettingsActivity.intent(this, roomId));
			}
		};
		roomAvatar.setOnClickListener(openSettings);
		roomTitle.setOnClickListener(openSettings);

		roomSubtitle.setOnClickListener(openSettings);

		adapter = new TimelineAdapter(images, this, AudioPlayer.get(this));
		layout = new LinearLayoutManager(this);
		layout.setStackFromEnd(true);
		list = findViewById(R.id.list);

		View.OnLayoutChangeListener bars = (v, l, t, r, b, ol, ot, or, ob) -> insets();
		findViewById(R.id.composer_block).addOnLayoutChangeListener(bars);
		findViewById(R.id.header_block).addOnLayoutChangeListener(bars);
		findViewById(R.id.composer_block).post(this::insets);

		list.addOnItemTouchListener(new RecyclerView.OnItemTouchListener() {
			private boolean closing;

			@Override
			public boolean onInterceptTouchEvent(RecyclerView recyclerView, android.view.MotionEvent event) {
				if (event.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
					closing = emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE;
					if (closing) {
						showEmojiPanel(false);
					}
				}
				return closing;
			}

			@Override
			public void onTouchEvent(RecyclerView recyclerView, android.view.MotionEvent event) {}

			@Override
			public void onRequestDisallowInterceptTouchEvent(boolean disallow) {}
		});
		list.setLayoutManager(layout);

		list.setItemAnimator(new TimelineAnimator());
		list.setAdapter(adapter);
		adapter.swipeHelper().attachToRecyclerView(list);
		jumpButton = findViewById(R.id.jump);

		recoveryBanner = findViewById(R.id.recovery_banner);

		recoveryBanner.setOnClickListener(view -> startActivity(IdentityActivity.intent(this)));

		jumpButton.setOnClickListener(view -> {
			closeSearch();
			list.scrollToPosition(Math.max(0, adapter.getItemCount() - 1));
		});
		list.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrolled(@androidx.annotation.NonNull RecyclerView recyclerView, int dx, int dy) {
				int last = layout.findLastVisibleItemPosition();
				if (last == RecyclerView.NO_POSITION) {
					return;
				}
				View lastView = layout.findViewByPosition(last);
				int edge = list.getHeight() - list.getPaddingBottom();
				atBottom = positioned && last >= adapter.getItemCount() - 1 && lastView != null && lastView.getBottom() <= edge + Screens.dp(RoomActivity.this, 32);
				ru.rezvorck.valence.ui.Motion.scale(jumpButton, !atBottom);
				if (atBottom) {
					markRead();
				}

				if (toOrder > 0 && !filling && fillToken != null && last >= adapter.getItemCount() - 6) {
					loadNewerFill();
				}

				int first = layout.findFirstVisibleItemPosition();
				if (dy != 0) {
					fillPages = 0;
				}
				if (!loadingHistory && !historyExhausted && first != RecyclerView.NO_POSITION && first <= EDGE) {
					loadOlder();
				}
			}
		});

		input = findViewById(R.id.input);
		voiceTimer = findViewById(R.id.voice_timer);

		android.content.res.ColorStateList inputTint = android.content.res.ColorStateList.valueOf(isNightMode() ? getColor(R.color.input) : Screens.mix(getColor(R.color.window), Screens.accentColor(this), 0.12f));
		input.setBackgroundTintList(inputTint);
		voiceTimer.setBackgroundTintList(inputTint);
		composerRow = findViewById(R.id.composer_row);
		inviteBanner = findViewById(R.id.invite_banner);
		findViewById(R.id.invite_accept).setOnClickListener(view -> acceptInvite());
		findViewById(R.id.invite_decline).setOnClickListener(view -> declineInvite());
		cancelButton = findViewById(R.id.cancel_compose);
		composeHint = findViewById(R.id.compose_hint);
		sendButton = findViewById(R.id.button_send);
		micButton = findViewById(R.id.button_mic);
		sendButton.setOnClickListener(view -> send());
		attachButton = findViewById(R.id.button_attach);
		attachDescription = attachButton.getContentDescription();
		attachButton.setOnClickListener(view -> {
			if (recorder != null) {
				cancelVoice();
				return;
			}
			showAttachmentSheet();
		});
		attachmentRow = findViewById(R.id.attachment_row);
		attachmentIcon = findViewById(R.id.attachment_icon);
		attachmentName = findViewById(R.id.attachment_name);
		findViewById(R.id.attachment_cancel).setOnClickListener(view -> cancelAttachment());
		findViewById(R.id.button_emoji).setOnClickListener(view -> toggleEmojiPanel());
		micButton.setOnClickListener(view -> toggleVoice());
		cancelButton.setOnClickListener(view -> cancelCompose());

	findViewById(R.id.forum_rooms_bar).setOnClickListener(view -> startActivity(ru.rezvorck.valence.ui.room.ForumRoomsActivity.intent(this, roomId)));
		bindFormatting();

		findViewById(R.id.progress).setVisibility(View.VISIBLE);
		input.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				updateComposer();
				typing();
				if (picker != null) {
					picker.onChanged();
				}
			}

			@Override
			public void afterTextChanged(android.text.Editable s) {
				if (picker != null) {
					picker.afterChanged();
				}
				previewFormatting();
			}
		});
		updateComposer();
		picker = new MentionPicker(this, input, container, () -> roomMentionAllowed);
		pinnedBanner = findViewById(R.id.pinned_banner);
		readonlyBanner = findViewById(R.id.readonly_banner);
		pinnedText = findViewById(R.id.pinned_text);
		pinnedCounter = findViewById(R.id.pinned_counter);

		pinnedBanner.setOnClickListener(view -> jumpToPinned());
		pinnedBanner.setOnLongClickListener(view -> {
			startActivity(PinnedActivity.intent(this, roomId));
			return true;
		});

		eventsWatcher = tick -> render();
		roomsWatcher = tick -> loadRoomInfo();
		container.db().watch("events").observe(eventsWatcher);
		container.db().watch("rooms").observe(roomsWatcher);
		loadRoomInfo();

		ru.rezvorck.valence.sync.SyncEngine engine = container.syncEngine();
		typingWatcher = typing -> showTyping(typing == null ? null : typing.get(roomId));
		if (engine != null) {
			engine.typing.observe(typingWatcher);
		}
		sessionWatcher = s -> {
			if (s == null) {
				Router.login(this);
				finish();
			}
		};
		container.sessions().current.observe(sessionWatcher);
		outbox.flush();

		matchIndex = savedInstanceState == null ? -1 : savedInstanceState.getInt(STATE_MATCH, -1);
		searchUp = findViewById(R.id.search_up);
		searchDown = findViewById(R.id.search_down);
		searchUp.setOnClickListener(view -> stepMatch(-1));
		searchDown.setOnClickListener(view -> stepMatch(1));
		needle = SearchText.normalize(getIntent().getStringExtra(EXTRA_NEEDLE));
		pendingEvent = getIntent().getStringExtra(EXTRA_EVENT);
		threadRoot = getIntent().getStringExtra(EXTRA_THREAD);
		if (!needle.isEmpty()) {
			loadMatches();
		}
		render();
	}

	@Override
	protected void onResume() {
		super.onResume();

		if (container() != null && !container().settings().chatBackground().equals(appliedBackground)) {
			applyChatBackground();
		}
		if (list != null) {
			list.requestLayout();
		}
		render();
		refreshStorageState();
	}

	private void insets() {
		if (list == null) {
			return;
		}
		int header = findViewById(R.id.header_block).getHeight();
		if (header > 0) {
			int top = Math.max(Screens.dp(this, 80), header + Screens.dp(this, 4));
			if (list.getPaddingTop() != top) {
				list.setPadding(list.getPaddingLeft(), top, list.getPaddingRight(), list.getPaddingBottom());
			}
		}
		int composer = findViewById(R.id.composer_block).getHeight();
		if (composer > 0) {
			int bottom = composer + Screens.dp(this, 16);
			if (list.getPaddingBottom() != bottom) {
				list.setPadding(list.getPaddingLeft(), list.getPaddingTop(), list.getPaddingRight(), bottom);
			}
			View jump = findViewById(R.id.jump_block);
			android.widget.FrameLayout.LayoutParams params = (android.widget.FrameLayout.LayoutParams) jump.getLayoutParams();
			int margin = composer + Screens.dp(this, 12);
			if (params.bottomMargin != margin) {
				params.bottomMargin = margin;
				jump.setLayoutParams(params);
			}
		}
	}

	private void refreshStorageState() {
		AppContainer dependencies = container;

		dependencies.executors().io.execute(() -> {
			ru.rezvorck.valence.crypto.CryptoEngine crypto = dependencies.crypto();
			boolean locked = crypto == null || !(crypto.secretStorageUnlocked() || crypto.holdsBackupKey());
			dependencies.executors().postToMain(() -> {
				if (!destroyed && !Boolean.valueOf(locked).equals(storageLocked)) {
					storageLocked = locked;
					render();
				}
			});
		});
	}

	@Override
	protected void onSaveInstanceState(Bundle outState) {
		super.onSaveInstanceState(outState);
		outState.putInt(STATE_MATCH, matchIndex);
	}

	@Override
	protected void onDestroy() {
		destroyed = true;
		handler.removeCallbacks(typingStop);
		container.db().watch("events").removeObserver(eventsWatcher);
		container.db().watch("rooms").removeObserver(roomsWatcher);
		ru.rezvorck.valence.sync.SyncEngine engine = container.syncEngine();
		if (engine != null) {
			engine.typing.removeObserver(typingWatcher);
		}
		container.sessions().current.removeObserver(sessionWatcher);

		if (!isChangingConfigurations()) {
			AudioPlayer.get(this).stop();
		}
		super.onDestroy();
	}

	@Override
	protected void onPause() {
		handler.removeCallbacks(typingStop);
		if (typingActive) {
			setTyping(false);
		}
		super.onPause();
	}

	private void loadRoomInfo() {
		container.executors().db.execute(() -> {
			RoomEntity entity = container.database().rooms().get(roomId);
			if (entity == null) {
				return;
			}

			List<RoomMemberEntity> joined = container.database().roomMembers().ofRoom(roomId);
			RoomPreview.Title info = RoomPreview.title(entity, joined, selfUserId);
			String title = info.name();
			String subtitle = entity.joinedCount > 0 ? getResources().getQuantityString(R.plurals.room_members_count, entity.joinedCount, entity.joinedCount) : null;

			List<MentionPicker.Candidate> candidates = new ArrayList<>();
			for (RoomMemberEntity member : joined) {
				if (!ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(member.membership)) {
					continue;
				}
				UserEntity user = container.database().users().get(member.userId);
				candidates.add(new MentionPicker.Candidate(member.userId, RoomPreview.displayName(user == null ? member.displayName : user.displayName, member.userId),
						user == null || user.avatarUrl == null ? member.avatarUrl : user.avatarUrl));
			}

			if (!pinnedRead && roomApi != null && ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(entity.membership)
					&& System.currentTimeMillis() - pinnedFailedAt > PINNED_RETRY_MS) {
				pinnedRead = true;
				container.executors().io.execute(() -> {
					try {
						pinned = new java.util.LinkedHashSet<>(roomApi.pinned(roomId));
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the pinned messages could not be read", e);
						pinnedFailedAt = System.currentTimeMillis();
						pinnedRead = false;
					}
					showPinned(container);
				});
			}
			if (!rightsRead && ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(entity.membership)) {
				rightsRead = true;
				container.executors().io.execute(() -> {
					try {
						RoomApi api = new RoomApi(container.api());
						JsonObject levels = api.powerLevels(roomId);
						String creator = api.creator(roomId);
						roomMentionAllowed = ru.rezvorck.valence.matrix.model.PowerLevels.canMentionRoom(levels, creator, selfUserId);
						roomLevels = levels;
						roomCreator = creator;
						canPin = ru.rezvorck.valence.matrix.model.PowerLevels.level(levels, creator, selfUserId) >= ru.rezvorck.valence.matrix.model.PowerLevels.sendLevel(levels, "m.room.pinned_events", true);
						canSend = ru.rezvorck.valence.matrix.model.PowerLevels.canSendMessage(levels, creator, selfUserId);
						container.executors().postToMain(() -> applySendRights());
					} catch (IOException | RuntimeException e) {
						Logger.w(TAG, "the rights for mentioning the room could not be read", e);
					}
				});
			}
			container.executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				if (picker != null) {
					picker.members(candidates);
					picker.roomAvatar(info.avatarUrl());
				}
				roomTitle.setText(title);
				room = entity;
				roomTitleInfo = info;

				boolean invited = ru.rezvorck.valence.matrix.model.Membership.INVITE.equals(entity.membership);
				ru.rezvorck.valence.ui.Motion.show(inviteBanner, invited);
				composerInvited = invited;
			composerRow.setVisibility(invited || composerLocked || emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
			readonlyBanner.setVisibility(composerLocked && !invited ? View.VISIBLE : View.GONE);
				((android.widget.TextView) findViewById(R.id.invite_text)).setText(getString(R.string.invite_banner, title));
				roomAvatar.bind(headerImages, info.avatarUrl(), title);
				memberSubtitle = subtitle;
				if (!typingActive && roomSubtitle.getTag() == null) {
					roomSubtitle.setText(subtitle);
				}
				adapter.showSenders(!entity.isDirect && entity.joinedCount != 2);
			});
		});
	}

	private void showTyping(@Nullable List<String> typing) {
		List<String> users = new ArrayList<>();
		if (typing != null) {
			for (String user : typing) {
				if (!user.equals(selfUserId)) {
					users.add(user);
				}
			}
		}
		if (users.isEmpty()) {
			roomSubtitle.setTag(null);
			roomSubtitle.setText(memberSubtitle);
			return;
		}
		roomSubtitle.setTag("typing");
		String first = RoomPreview.displayName(null, users.get(0));
		roomSubtitle.setText(users.size() == 1 ? getString(R.string.typing_one, first) : getString(R.string.typing_many));
	}

	private String lastShownKey = "";
	private int shownRows;

	private void render() {
		long from = fromOrder;
		boolean locked = Boolean.TRUE.equals(storageLocked);
		final boolean opening = !positioned && threadRoot == null && !searchOpen && pendingEvent == null && pendingTarget == null;
		container.executors().db.execute(() -> {
			long window = from;
			if (opening) {
				RoomEntity entity = container.database().rooms().get(roomId);
				EventEntity marker = entity == null || entity.fullyRead == null ? null : container.database().events().get(roomId, entity.fullyRead);
				if (marker != null && window > marker.serverOrder) {
					final long widened = marker.serverOrder;
					container.executors().postToMain(() -> fromOrder = widened);
					window = widened;
				}
			}
			final long windowFrom = window;
			List<TimelineRows.Row> rows = threadRoot != null ? builder.buildThread(this, roomId, threadRoot, selfUserId) : builder.build(this, roomId, windowFrom, toOrder, selfUserId);
			boolean banner = locked && needsRecovery();

			int listed = threadRoot == null && ru.rezvorck.valence.ui.room.SpaceRoomsActivity.isForum(container.database(), roomId)
				? ru.rezvorck.valence.ui.room.SpaceRoomsActivity.listedRooms(container.database(), roomId).size() : -1;
			container.executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				recoveryBanner.setVisibility(banner ? View.VISIBLE : View.GONE);
					findViewById(R.id.forum_rooms_bar).setVisibility(listed >= 0 ? View.VISIBLE : View.GONE);
				((TextView) findViewById(R.id.forum_rooms_count)).setText(listed > 0 ? String.valueOf(listed) : "");
				if (!rows.isEmpty()) {
					findViewById(R.id.progress).setVisibility(View.GONE);
				}
				int before = adapter.getItemCount();
				adapter.submit(rows, list.getItemAnimator() instanceof TimelineAnimator animator ? animator : null);
				int added = rows.size() - before;
				boolean targeted = false;
				if (pendingTarget != null) {
					targeted = scrollToMatch(pendingTarget);
					pendingTarget = null;
				}
				if (pendingEvent != null) {
					int position = -1;
					for (int i = 0; i < rows.size(); i++) {
						TimelineRows.Row row = rows.get(i);
						String id = row instanceof TimelineRows.Message m ? m.event.eventId : row instanceof TimelineRows.Poll poll ? poll.event.eventId : null;
						if (pendingEvent.equals(id)) {
							position = i;
						}
					}
					if (position >= 0) {
						adapter.setHighlight(pendingEvent);
						list.scrollToPosition(position);
						targeted = true;
						pendingEvent = null;
					} else {
						String target = pendingEvent;
						pendingEvent = null;
						jumpTo(target);
					}
				}
				if (!targeted && !positioned && opening) {
					int divider = -1;
					for (int i = 0; i < rows.size(); i++) {
						if (rows.get(i) instanceof TimelineRows.Divider) {
							divider = i;
						}
					}
					if (divider >= 0 && divider < rows.size() - 1) {
						layout.scrollToPositionWithOffset(divider, 0);
						targeted = true;
					}
				}
				if (!targeted) {
					String lastKey = rows.isEmpty() ? "" : TimelineAdapter.key(rows.get(rows.size() - 1));
					boolean endChanged = !lastKey.equals(lastShownKey) || rows.size() > shownRows;

					boolean keep = searchOpen || toOrder > 0 || pendingTarget != null;
					if (!positioned || (atBottom && endChanged && !keep)) {
						list.scrollToPosition(Math.max(0, rows.size() - 1));
						if (!positioned) {
							atBottom = true;
						}
					} else if (pendingAnchor >= 0 && added > 0) {
						layout.scrollToPositionWithOffset(pendingAnchor + added, pendingAnchorOffset);
					}
				}
				positioned = true;
				pendingAnchor = -1;
				lastShownKey = rows.isEmpty() ? "" : TimelineAdapter.key(rows.get(rows.size() - 1));
				shownRows = rows.size();
				if (threadRoot != null && !typingActive && roomSubtitle.getTag() == null) {
					roomSubtitle.setText(getResources().getQuantityString(R.plurals.thread_header, adapter.getItemCount(), adapter.getItemCount()));
				}
				if (fromOrder == 0 && pendingTarget == null && toOrder == 0) {
					container.executors().db.execute(() -> {
						List<EventEntity> newest = container.database().events().latest(roomId, PAGE);
						long oldest = newest.isEmpty() ? 0 : newest.get(newest.size() - 1).serverOrder;
						if (matchFloor > 0 && (oldest == 0 || matchFloor < oldest)) {
							oldest = matchFloor;
						}
						long start = oldest;

						container.executors().postToMain(() -> fromOrder = matchFloor > 0 && matchFloor < start ? matchFloor : start);
					});
				}
				if (atBottom) {
					markRead();
				}
				fillScreen();
			});
		});
	}

	private boolean needsRecovery() {
		if (container.database().events().undecryptableCount(roomId) == 0) {
			return false;
		}
		AccountDataEntity defaultKey = container.database().accountData().get(SecretStorage.DEFAULT_KEY_TYPE);
		if (defaultKey == null) {
			return false;
		}
		try {
			return Json.parse(defaultKey.content).asObject().stringOr("key", null) != null;
		} catch (JsonParseException | IllegalStateException e) {
			return false;
		}
	}

	private void fillScreen() {
		list.post(() -> {
			int count = adapter.getItemCount();
			int budget = count == 0 ? FILL_PAGE_LIMIT * 4 : FILL_PAGE_LIMIT;
			if (destroyed || loadingHistory || historyExhausted || searchOpen || fillPages >= budget) {
				return;
			}
			int first = layout.findFirstVisibleItemPosition();
			int last = layout.findLastVisibleItemPosition();
			if (count == 0 || (first == 0 && last >= count - 1)) {
				fillPages++;
				loadOlder();
			}
		});
	}

	private int anchorOffset() {
		View first = list.getChildAt(0);
		return first == null ? 0 : first.getTop() - list.getPaddingTop();
	}

	private void loadOlder() {
		if (loadingHistory || threadRoot != null) {
			return;
		}
		loadingHistory = true;
		pendingAnchor = layout.findFirstVisibleItemPosition();
		pendingAnchorOffset = anchorOffset();
		RoomApi api = roomApi;
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				RoomEntity state = container.executors().db.submit(() -> container.database().rooms().get(roomId)).get();
				if (state == null || !ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(state.membership)) {
					container.executors().postToMain(() -> loadingHistory = false);
					return;
				}
				List<EventEntity> older = container.executors().db.submit(() -> container.database().events().before(roomId, fromOrder, PAGE)).get();
				if (!older.isEmpty()) {
					long oldest = older.get(older.size() - 1).serverOrder;
					container.executors().postToMain(() -> {
						fromOrder = oldest;
						loadingHistory = false;
						render();
					});
					return;
				}
				RoomEntity entity = container.executors().db.submit(() -> container.database().rooms().get(roomId)).get();
				String token = entity == null ? null : entity.messagesToken;
				JsonObject before = null;
				if (token == null && api != null) {
					JsonObject context = historyContext(api, container);
					if (context != null) {
						token = context.stringOr("start", null);
						ru.rezvorck.valence.json.JsonArray earlier = context.arrayOr("events_before", Json.array());
						before = earlier.size() > 0 ? earlier.get(0).asObject() : null;
					}
					if (token == null) {
						token = api.messagesFromTop(roomId).end();
					}
					if (token != null) {
						String top = token;
						container.executors().db.submit(() -> container.database().rooms().setMessagesToken(roomId, top)).get();
					}
				}
				String from = token;
				if (from == null || api == null) {
					historyExhausted = true;
					container.executors().postToMain(() -> loadingHistory = false);
					return;
				}
				container.executors().postToMain(() -> findViewById(R.id.history_progress).setVisibility(View.VISIBLE));
				long[] base = container.executors().db.submit(() -> {
					long min = container.database().events().minServerOrder(roomId);
					long lifted = 0;
					if (min <= PAGE + 1) {
						container.database().events().shiftOrders(roomId, ORDER_BASE);
						min += ORDER_BASE;
						lifted = ORDER_BASE;
					}
					EventEntity oldest = container.database().events().oldest(roomId);
					return new long[] {min, lifted, oldest == null ? 0L : oldest.originServerTs};
				}).get();
				RoomApi.MessagesPage page = api.messages(roomId, from, "b", PAGE);
				if (base[2] > 0 && newerThan(page, base[2] + STALE_HISTORY_MS)) {
					JsonObject context = historyContext(api, container);
					String start = context == null ? null : context.stringOr("start", null);
					if (start != null && !start.equals(from)) {
						Logger.i(TAG, "the history token of the room was stale: it is rebuilt from the context of the oldest stored event");
						page = api.messages(roomId, start, "b", PAGE);
						from = start;
						ru.rezvorck.valence.json.JsonArray earlier = context.arrayOr("events_before", Json.array());
						before = earlier.size() > 0 ? earlier.get(0).asObject() : null;
					}
				}
				long order = base[0];
				List<EventEntity> batch = new ArrayList<>();
				if (before != null && before.stringOr("event_id", null) != null) {
					EventEntity event = EventEntity.stored(roomId, before, --order);
					event.waitForDecryption();
					batch.add(event);
				}
				for (ru.rezvorck.valence.json.Json item : page.chunk().values()) {
					JsonObject json = item.asObject();
					if (json.stringOr("event_id", null) == null) {
						continue;
					}

					EventEntity event = EventEntity.stored(roomId, json, --order);
					event.waitForDecryption();
					batch.add(event);
				}
				String end = page.end();
				if (batch.isEmpty() || end == null || end.equals(from)) {
					historyExhausted = true;
				}
				container.executors().db.submit(() -> {
					container.database().events().insertAll(batch);
					container.database().rooms().setMessagesToken(roomId, end);
					container.db().touch("events");
				}).get();
				long oldest = container.executors().db.submit(() -> container.database().events().minServerOrder(roomId)).get();
				container.cryptoSync().decryptPending();
				container.executors().postToMain(() -> {
					findViewById(R.id.history_progress).setVisibility(View.GONE);
					fromOrder = oldest;
					matchFloor = matchFloor > 0 ? matchFloor + base[1] : 0;
					loadingHistory = false;
					render();
				});
			} catch (Exception e) {
				Logger.w(TAG, "history load failed", e);
				container.executors().postToMain(() -> {
					findViewById(R.id.history_progress).setVisibility(View.GONE);
					loadingHistory = false;
					toast(getString(R.string.room_request_failed, e.getMessage()));
				});
			}
		});
	}

	private JsonObject historyContext(RoomApi api, AppContainer container) throws Exception {
		String oldestId = container.executors().db.submit(() -> {
			EventEntity oldest = container.database().events().oldest(roomId);
			return oldest == null ? null : oldest.eventId;
		}).get();
		return oldestId == null ? null : api.context(roomId, oldestId, 1);
	}

	private static boolean newerThan(RoomApi.MessagesPage page, long ts) {
		for (ru.rezvorck.valence.json.Json item : page.chunk().values()) {
			if (item.isObject()) {
				Long at = item.asObject().longOr("origin_server_ts", 0L);
				return at != null && at > ts;
			}
		}
		return false;
	}

	private void ensureEmojiPanel() {
		if (emojiPanel != null) {
			return;
		}
		emojiPanel = findViewById(R.id.emoji_panel);
		emojiGrid = findViewById(R.id.emoji_grid);
		emojiCategories = new LinearLayout(this);
		emojiCategories.setOrientation(LinearLayout.HORIZONTAL);
		((android.widget.HorizontalScrollView) findViewById(R.id.emoji_categories)).addView(emojiCategories);
		emojiSearch = findViewById(R.id.emoji_search);
		Screens.glassField(emojiSearch, this);

		findViewById(R.id.emoji_scroll).getLayoutParams().height = Screens.dp(this, 8 + EMOJI_ROWS * 44);
		LinearLayout tabs = findViewById(R.id.emoji_tabs);
		emojiTabChip = chip(tabs, R.string.emoji_tab_emoji, view -> showStickerTab(false));
		stickerTabChip = chip(tabs, R.string.emoji_tab_stickers, view -> showStickerTab(true));

		styleTabs();
		emojiSearch.addTextChangedListener(new android.text.TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				String query = s == null ? "" : s.toString().trim();
				if (stickerTab) {
					handler.removeCallbacks(stickerTyped);
					handler.postDelayed(stickerTyped, 500);
					return;
				}
				if (query.isEmpty()) {
					showEmojiCategory(-1);
				} else {
					showEmoji(EmojiData.search(RoomActivity.this, query, 80), 0);
				}
			}

			@Override
			public void afterTextChanged(android.text.Editable s) {
			}
		});
	}

	private void openStickerPanel(String selectPack) {
		ensureEmojiPanel();
		if (emojiPanel.getVisibility() != View.VISIBLE) {
			showEmojiPanel(true);
			emojiSearch.setText("");
			input.clearFocus();
			hideKeyboard();
			if (picker != null) {
				picker.hide();
			}
		}
		if (selectPack != null) {
			selectedPack = selectPack;
		}
		showStickerTab(true);
	}

	private void openStickerPack(TimelineRows.Message m) {
		if (roomId == null) {
			return;
		}
		AppContainer c = container();
		String link = m.stickerPack;
		String byAddress = link == null ? null : StickerPacks.installedIdOf(link);
		c.executors().db.execute(() -> {
			String installed = m.url == null ? null : c.database().stickers().packOf(m.url);
			if (installed == null && byAddress != null && c.database().stickers().pack(byAddress) != null) {
				installed = byAddress;
			}
			if (installed == null && link != null) {
				for (ru.rezvorck.valence.data.StickerPackEntity pack : c.database().stickers().packs()) {
					if (link.equals(c.settings().packLink(pack.id))) {
						installed = pack.id;
						break;
					}
				}
			}
			final String packId = installed;
			final boolean known = link != null;
			runOnUiThread(() -> {
				if (packId != null) {
					openStickerPanel(packId);
					Logger.i(TAG, "a sticker's pack is installed already: its tab is shown");
					return;
				}
				if (!known) {
					openStickerPanel(null);
					showStickerNoteText(getString(R.string.stickers_pack_unknown));
					Logger.i(TAG, "the pack of a sticker is unknown: no pack link, not among the installed packs");
					return;
				}
				openStickerPanel(null);
				StickerPacks.openLink(c, link, m.stickerPackName, pack -> {
					if (emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE && stickerTab) {
						showPackLook(pack);
					}
				}, failure -> showStickerNoteText(getString(R.string.stickers_failed, failure)));
			});
		});
	}

	private boolean composerInvited;

	private void showEmojiPanel(boolean open) {
		ru.rezvorck.valence.ui.Motion.show(emojiPanel, open, 120f);
		if (composerRow != null) {
			composerRow.setVisibility(open || composerInvited || composerLocked ? View.GONE : View.VISIBLE);
		}
	}

	private void toggleEmojiPanel() {
		ensureEmojiPanel();
		boolean open = emojiPanel.getVisibility() != View.VISIBLE;
		showEmojiPanel(open);
		if (open) {
			emojiSearch.setText("");
			input.clearFocus();
			hideKeyboard();
			if (picker != null) {
				picker.hide();
			}
			if (stickerTab) {
				loadStickerPacks();
			} else {
				showEmojiCategory(-1);
			}
		} else {
			showKeyboard();
		}
	}

	private void hideKeyboard() {
		android.view.WindowInsetsController controller = getWindow().getInsetsController();
		if (controller != null) {
			controller.hide(WindowInsets.Type.ime());
		} else {
			android.view.inputmethod.InputMethodManager keyboard = (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
			if (keyboard != null) {
				keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
			}
		}
	}

	private void showKeyboard() {
		input.requestFocus();
		android.view.WindowInsetsController controller = getWindow().getInsetsController();
		if (controller != null) {
			controller.show(WindowInsets.Type.ime());
		} else {
			android.view.inputmethod.InputMethodManager keyboard = (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
			if (keyboard != null) {
				keyboard.showSoftInput(input, 0);
			}
		}
	}

	private void showEmojiCategory(int selected) {
		if (selected < 0) {
			emojiCategories.removeAllViews();
			java.util.List<String> recent = container().settings().recentEmoji();
			int index = 0;
			if (!recent.isEmpty()) {
				List<EmojiData.Emoji> lately = new ArrayList<>();
				for (String item : recent) {
					lately.add(new EmojiData.Emoji(item, "", ""));
				}
				emojiCategories.addView(emojiChip(R.drawable.ic_history, getString(R.string.emoji_recent), index, lately));
				index++;
			}
			for (EmojiData.Group group : EmojiData.groups(this)) {
				List<EmojiData.Emoji> emoji = new ArrayList<>();
				for (EmojiData.Emoji item : group.emoji()) {
					emoji.add(item);
				}
				emojiCategories.addView(emojiChip(groupIcon(group.english()), group.russian(), index, emoji));
				index++;
			}
			if (emojiCategories.getChildCount() > 0) {
				emojiCategories.getChildAt(0).performClick();
			}
			return;
		}
		View chip = emojiCategories.getChildAt(selected);
		if (chip != null) {
			chip.performClick();
		}
	}

	private static int groupIcon(String english) {
		return english.startsWith("Smileys") ? R.drawable.ic_emoji_mood
			: english.startsWith("People") ? R.drawable.ic_emoji_people
			: english.startsWith("Animals") ? R.drawable.ic_emoji_nature
			: english.startsWith("Food") ? R.drawable.ic_emoji_food
			: english.startsWith("Travel") ? R.drawable.ic_emoji_travel
			: english.startsWith("Activities") ? R.drawable.ic_emoji_activity
			: english.startsWith("Objects") ? R.drawable.ic_emoji_objects
			: english.startsWith("Symbols") ? R.drawable.ic_emoji_symbols
			: R.drawable.ic_emoji_flags;
	}

	private View emojiChip(int icon, String title, int index, List<EmojiData.Emoji> emoji) {
		Context context = this;
		android.widget.ImageView chip = new android.widget.ImageView(context);
		int size = Screens.dp(context, 36);
		chip.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
		((android.widget.LinearLayout.LayoutParams) chip.getLayoutParams()).setMargins(Screens.dp(context, 6), Screens.dp(context, 6), Screens.dp(context, 6), Screens.dp(context, 6));
		chip.setImageResource(icon);
		chip.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
		chip.setContentDescription(title);
		chip.setBackgroundResource(Screens.selectableBorderless(context));
		chip.setOnClickListener(view -> {
			for (int i = 0; i < emojiCategories.getChildCount(); i++) {
				android.widget.ImageView other = (android.widget.ImageView) emojiCategories.getChildAt(i);
				boolean picked = i == index;
				other.setImageTintList(android.content.res.ColorStateList.valueOf(picked ? Screens.accentColor(context) : Screens.textColorSecondary(context)));
				other.setAlpha(picked ? 1f : 0.7f);
			}
			showEmoji(emoji, 0);
		});
		chip.setImageTintList(android.content.res.ColorStateList.valueOf(Screens.textColorSecondary(context)));
		chip.setAlpha(0.7f);
		return chip;
	}

	private void showEmoji(List<EmojiData.Emoji> emoji, int emptyTitle) {
		Context context = this;
		emojiGrid.removeAllViews();
		if (emoji.isEmpty()) {
			android.widget.TextView note = new android.widget.TextView(context);
			note.setText(emptyTitle != 0 ? emptyTitle : R.string.emoji_nothing);
			note.setGravity(android.view.Gravity.CENTER);
			note.setPadding(Screens.dp(context, 12), Screens.dp(context, 24), Screens.dp(context, 12), Screens.dp(context, 24));
			note.setTextColor(Screens.textColorSecondary(context));
			android.widget.GridLayout.LayoutParams span = new android.widget.GridLayout.LayoutParams();
			span.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
			emojiGrid.addView(note, span);
			return;
		}
		int columns = 8;
		int width = getResources().getDisplayMetrics().widthPixels / columns;
		for (EmojiData.Emoji item : emoji) {
			android.widget.TextView cell = new android.widget.TextView(context);
			cell.setText(item.emoji());
			cell.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24);
			cell.setTextColor(0xFF000000);
			cell.setGravity(android.view.Gravity.CENTER);
			cell.setIncludeFontPadding(false);
			cell.setPadding(0, Screens.dp(context, 4), 0, Screens.dp(context, 4));

			TypedValue ripple = new TypedValue();
			context.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true);
			if (ripple.resourceId != 0) {
				cell.setBackgroundResource(ripple.resourceId);
			}
			cell.setOnClickListener(view -> insertEmoji(item.emoji()));
			android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
			params.width = width;
			params.height = Screens.dp(context, 44);
			params.setMargins(0, 0, 0, 0);
			emojiGrid.addView(cell, params);
		}
		findViewById(R.id.emoji_scroll).scrollTo(0, 0);
	}

	private View chip(LinearLayout tabs, int title, View.OnClickListener onClick) {
		View chip = getLayoutInflater().inflate(R.layout.chip, tabs, false);

		((TextView) chip.findViewById(R.id.label)).setText(title);
		chip.setOnClickListener(onClick);
		tabs.addView(chip);
		return chip;
	}

	private void showStickerTab(boolean stickers) {
		stickerTab = stickers;
		styleTabs();

		if (emojiSearch.getText().length() > 0) {
			emojiSearch.setText("");
		}
		emojiSearch.setHint(stickers ? R.string.stickers_search_hint : R.string.emoji_search_hint);
		if (stickers) {
			loadStickerPacks();
		} else {
			showEmojiCategory(-1);
		}
	}

	private void styleTabs() {
		int accent = Screens.accentColor(this);
		emojiTabChip.setSelected(!stickerTab);
		stickerTabChip.setSelected(stickerTab);
		((TextView) emojiTabChip.findViewById(R.id.label)).setTextColor(!stickerTab ? android.graphics.Color.WHITE : accent);
		((TextView) stickerTabChip.findViewById(R.id.label)).setTextColor(stickerTab ? android.graphics.Color.WHITE : accent);
	}

	private void stickerSearch() {
		String query = emojiSearch.getText().toString().trim();
		if (query.length() < 2) {
			if (selectedPack == null) {
				showStickerNote(R.string.stickers_empty);
			} else {
				showPack(selectedPack);
			}
			return;
		}
		showStickerNote(R.string.stickers_searching);
		if (query.startsWith("https://") && query.contains("contents.json")) {
			StickerPacks.pasted(container(), query, found -> showPackLook(found), failure -> showStickerNoteText(getString(R.string.stickers_failed, failure)));
			return;
		}
		StickerPacks.search(container(), query, 1, this::showStickerResults, failure -> showStickerNoteText(getString(R.string.stickers_failed, failure)));
	}

	private void showStickerResults(List<StickerPacks.Found> packs) {
		Context context = this;
		if (!stickerTab) {
			return;
		}
		emojiGrid.removeAllViews();
		if (packs.isEmpty()) {
			showStickerNote(R.string.stickers_not_found);
			return;
		}
		for (StickerPacks.Found pack : packs) {
			LinearLayout row = new LinearLayout(context);
			row.setOrientation(LinearLayout.HORIZONTAL);
			row.setGravity(android.view.Gravity.CENTER_VERTICAL);
			row.setPadding(Screens.dp(context, 12), Screens.dp(context, 10), Screens.dp(context, 12), Screens.dp(context, 10));
			row.setBackgroundResource(Screens.selectableBorderless(context));
			android.widget.ImageView icon = new android.widget.ImageView(context);
			int size = Screens.dp(context, 44);
			row.addView(icon, new LinearLayout.LayoutParams(size, size));
			icon.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
			icon.setTag(pack.icon());
			if (!pack.icon().isEmpty()) {
				StickerPacks.show(container(), pack.icon(), icon);
			}
			LinearLayout texts = new LinearLayout(context);
			texts.setOrientation(LinearLayout.VERTICAL);
			texts.setPadding(Screens.dp(context, 12), 0, 0, 0);
			TextView title = new TextView(context);
			title.setText(pack.title());
			title.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
			title.setTextColor(Screens.textColorPrimary(context));
			title.setSingleLine(true);
			title.setEllipsize(android.text.TextUtils.TruncateAt.END);
			texts.addView(title);
			TextView author = new TextView(context);
			author.setText(pack.author());
			author.setTextAppearance(android.R.style.TextAppearance_Material_Small);
			author.setTextColor(Screens.textColorSecondary(context));
			author.setSingleLine(true);
			author.setEllipsize(android.text.TextUtils.TruncateAt.END);
			texts.addView(author);
			row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
			row.setOnClickListener(view -> {
				showStickerNote(R.string.stickers_searching);
				StickerPacks.fetch(container(), pack, found -> showPackLook(found), failure -> showStickerNoteText(getString(R.string.stickers_failed, failure)));
			});
			android.widget.GridLayout.LayoutParams span = new android.widget.GridLayout.LayoutParams();
			span.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
			emojiGrid.addView(row, span);
		}
		findViewById(R.id.emoji_scroll).scrollTo(0, 0);
	}

	private void showPackLook(StickerPacks.Remote pack) {
		Context context = this;
		emojiGrid.removeAllViews();
		TextView status = new TextView(context);
		status.setText(pack.title() + " · " + pack.stickers().size());
		status.setTextAppearance(android.R.style.TextAppearance_Material_Medium);
		status.setTextColor(Screens.textColorPrimary(context));
		status.setSingleLine(true);
		status.setEllipsize(android.text.TextUtils.TruncateAt.END);
		status.setPadding(Screens.dp(context, 12), Screens.dp(context, 8), Screens.dp(context, 12), Screens.dp(context, 4));
		android.widget.GridLayout.LayoutParams statusSpan = new android.widget.GridLayout.LayoutParams();
		statusSpan.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
		statusSpan.width = getResources().getDisplayMetrics().widthPixels;
		emojiGrid.addView(status, statusSpan);
		int width = getResources().getDisplayMetrics().widthPixels / 4;
		int shown = Math.min(12, pack.stickers().size());
		for (int i = 0; i < shown; i++) {
			android.widget.ImageView cell = new android.widget.ImageView(context);
			cell.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
			cell.setPadding(Screens.dp(context, 2), Screens.dp(context, 2), Screens.dp(context, 2), Screens.dp(context, 2));
			cell.setTag(pack.stickers().get(i).url());
			StickerPacks.show(container(), pack.stickers().get(i).url(), cell);
			android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
			params.width = width;
			params.height = width;
			emojiGrid.addView(cell, params);
		}

		android.widget.Button add = new android.widget.Button(context, null, R.style.ActionButton);
		add.setText(getString(R.string.stickers_add_button, pack.stickers().size()));
		add.setAllCaps(false);
		android.widget.GridLayout.LayoutParams addSpan = new android.widget.GridLayout.LayoutParams();
		addSpan.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
		addSpan.width = getResources().getDisplayMetrics().widthPixels;
		addSpan.setMargins(Screens.dp(context, 12), Screens.dp(context, 10), Screens.dp(context, 12), Screens.dp(context, 10));
		emojiGrid.addView(add, addSpan);
		findViewById(R.id.emoji_scroll).scrollTo(0, 0);
		add.setOnClickListener(view -> {
			add.setEnabled(false);
			add.setVisibility(View.GONE);
			status.setText(getString(R.string.stickers_adding, 0, pack.stickers().size()));
			StickerPacks.install(container(), pack, done -> status.setText(getString(R.string.stickers_adding, done, pack.stickers().size())), () -> {
				toast(getString(R.string.stickers_added, pack.title()));
				selectedPack = pack.id();
				emojiSearch.setText("");
				loadStickerPacks();
			}, failure -> {
				add.setEnabled(true);
				add.setVisibility(View.VISIBLE);
				status.setText(getString(R.string.stickers_failed, failure));
			});
		});
	}

	private void showStickerNoteText(String text) {
		emojiGrid.removeAllViews();
		android.widget.TextView note = new android.widget.TextView(this);
		note.setText(text);
		note.setGravity(android.view.Gravity.CENTER);
		note.setPadding(Screens.dp(this, 12), Screens.dp(this, 24), Screens.dp(this, 12), Screens.dp(this, 24));
		note.setTextColor(Screens.textColorSecondary(this));
		android.widget.GridLayout.LayoutParams span = new android.widget.GridLayout.LayoutParams();
		span.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
		emojiGrid.addView(note, span);
	}

	private void loadStickerPacks() {
		container().executors().db.execute(() -> {
			List<ru.rezvorck.valence.data.StickerPackEntity> packs = container().database().stickers().packs();
			container().executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				stickerPacks = packs;
				boolean recent = !StickerPacks.recent(container()).isEmpty();
				if (selectedPack == null || (!"recent".equals(selectedPack) && packs.stream().noneMatch(pack -> pack.id.equals(selectedPack)))) {
					selectedPack = recent ? "recent" : packs.isEmpty() ? null : packs.get(0).id;
				}
				buildStickerStrip();
				if (selectedPack == null) {
					showStickerNote(R.string.stickers_empty);
				} else {
					showPack(selectedPack);
				}
			});
		});
	}

	private void buildStickerStrip() {
		Context context = this;
		emojiCategories.removeAllViews();

		java.util.List<ru.rezvorck.valence.data.StickerItemEntity> recent = StickerPacks.recent(container());
		if (!recent.isEmpty()) {
			android.widget.ImageView clock = stripIcon(context, R.drawable.ic_history, "recent");
			clock.setContentDescription(getText(R.string.stickers_recent));
			clock.setOnClickListener(view -> {
				selectedPack = "recent";
				selectStrip(clock);
				showPack("recent");
			});
			emojiCategories.addView(clock);
		}
		for (ru.rezvorck.valence.data.StickerPackEntity pack : stickerPacks) {
			android.widget.ImageView icon = stripIcon(context, 0, pack.id);
			icon.setContentDescription(pack.title);

			if (!pack.icon.isEmpty()) {
				headerImages.loadFull(pack.icon, 160, icon::setImageBitmap);
			}
			icon.setOnClickListener(view -> {
				selectedPack = pack.id;
				selectStrip(icon);
				showPack(pack.id);
			});
			icon.setOnLongClickListener(view -> {
				confirmRemovePack(pack);
				return true;
			});
			emojiCategories.addView(icon);
		}

		android.widget.ImageView add = stripIcon(context, R.drawable.ic_add, null);
		add.setContentDescription(getText(R.string.stickers_pick));
		add.setOnClickListener(view -> addStickers());
		emojiCategories.addView(add);

		for (int i = 0; i < emojiCategories.getChildCount(); i++) {
			View child = emojiCategories.getChildAt(i);
			child.setAlpha(selectedPack != null && selectedPack.equals(child.getTag()) ? 1f : 0.55f);
		}
	}

	private android.widget.ImageView stripIcon(Context context, int icon, Object tag) {
		android.widget.ImageView view = new android.widget.ImageView(context);
		int size = Screens.dp(context, 36);
		view.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size, size));
		((android.widget.LinearLayout.LayoutParams) view.getLayoutParams()).setMargins(Screens.dp(context, 6), Screens.dp(context, 6), Screens.dp(context, 6), Screens.dp(context, 6));
		view.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
		view.setBackgroundResource(Screens.selectableBorderless(context));
		view.setTag(tag);
		if (icon != 0) {
			view.setImageResource(icon);
			view.setImageTintList(android.content.res.ColorStateList.valueOf(Screens.accentColor(context)));
		}
		view.setAlpha(0.55f);
		return view;
	}

	private void selectStrip(View chosen) {
		for (int i = 0; i < emojiCategories.getChildCount(); i++) {
			emojiCategories.getChildAt(i).setAlpha(0.55f);
		}
		chosen.setAlpha(1f);
	}

	private void showPack(String id) {
		Context context = this;
		if ("recent".equals(id)) {
			showStickerCells(StickerPacks.recent(container()));
			return;
		}
		container().executors().db.execute(() -> {
			List<ru.rezvorck.valence.data.StickerItemEntity> items = container().database().stickers().items(id);
			container().executors().postToMain(() -> {
				if (destroyed || !id.equals(selectedPack)) {
					return;
				}
				showStickerCells(items);
			});
		});
	}

	private void showStickerCells(List<ru.rezvorck.valence.data.StickerItemEntity> items) {
		Context context = this;
		emojiGrid.removeAllViews();
		if (items.isEmpty()) {
			showStickerNote(R.string.emoji_nothing);
			return;
		}
		int width = getResources().getDisplayMetrics().widthPixels / 4;
		for (ru.rezvorck.valence.data.StickerItemEntity item : items) {
			android.widget.ImageView cell = new android.widget.ImageView(context);
			cell.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
			cell.setPadding(Screens.dp(context, 2), Screens.dp(context, 2), Screens.dp(context, 2), Screens.dp(context, 2));
			cell.setContentDescription(item.body);
			cell.setBackgroundResource(Screens.selectableBorderless(context));
			headerImages.loadFull(item.url, 512, cell::setImageBitmap);
			cell.setOnClickListener(view -> {
				StickerPacks.send(container(), roomId, roomEncrypted(container()), item, meta());
				if (emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE) {
					toggleEmojiPanel();
				}
			});
			android.widget.GridLayout.LayoutParams params = new android.widget.GridLayout.LayoutParams();
			params.width = width;
			params.height = width;
			emojiGrid.addView(cell, params);
		}
		findViewById(R.id.emoji_scroll).scrollTo(0, 0);
	}

	private void showStickerNote(int text) {
		emojiGrid.removeAllViews();
		android.widget.TextView note = new android.widget.TextView(this);
		note.setText(text);
		note.setGravity(android.view.Gravity.CENTER);
		note.setPadding(Screens.dp(this, 12), Screens.dp(this, 24), Screens.dp(this, 12), Screens.dp(this, 24));
		note.setTextColor(Screens.textColorSecondary(this));
		android.widget.GridLayout.LayoutParams span = new android.widget.GridLayout.LayoutParams();
		span.columnSpec = android.widget.GridLayout.spec(0, 8, 1f);
		emojiGrid.addView(note, span);
	}

	private void confirmRemovePack(ru.rezvorck.valence.data.StickerPackEntity pack) {
		new android.app.AlertDialog.Builder(this)
				.setMessage(getString(R.string.stickers_remove_confirm, pack.title))
				.setPositiveButton(R.string.stickers_remove, (dialog, which) -> {
					selectedPack = null;
					container().executors().db.execute(() -> {
						container().database().stickers().remove(pack.id);
						container().executors().postToMain(this::loadStickerPacks);
					});
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void insertEmoji(String emoji) {
		int start = Math.max(0, input.getSelectionStart());
		int end = Math.max(start, input.getSelectionEnd());
		input.getText().replace(start, end, emoji);
		input.setSelection(start + emoji.length());
		container().settings().addRecentEmoji(emoji);
		showEmojiPanel(false);
		showKeyboard();
	}

	private void jumpToPinned() {
		List<String> order = pinnedOrder;
		if (order.isEmpty()) {
			startActivity(PinnedActivity.intent(this, roomId));
			return;
		}
		String target = pinnedShownId != null && order.contains(pinnedShownId) ? pinnedShownId : order.get(0);
		pinnedShownId = order.get((order.indexOf(target) + 1) % order.size());
		showPinnedBanner();
		pendingEvent = target;
		render();
	}

	private void showPinned(AppContainer container) {
		java.util.Set<String> ids = pinned;
		builder.pinned(ids);
		container.executors().db.execute(() -> {
			List<EventEntity> found = new ArrayList<>();
			List<String> missing = new ArrayList<>();
			for (String id : ids) {
				EventEntity event = container.database().events().get(roomId, id);
				if (event == null) {
					missing.add(id);
				} else {
					found.add(event);
				}
			}
			if (missing.isEmpty()) {
				buildPinned(container, found);
				return;
			}
			container.executors().network.execute(() -> {
				RoomApi api = roomApi;
				if (api != null) {
					for (String id : missing) {
						try {
							JsonObject json = api.event(roomId, id);
							if (json.stringOr("event_id", null) == null) {
								continue;
							}
							EventEntity event = EventEntity.stored(roomId, json, 0);
							if ("m.room.encrypted".equals(event.type)) {
								CryptoEngine.Decrypted decrypted = container.cryptoSync().decrypt(roomId, event.type, Json.parse(event.content).asObject());
								if (decrypted.status() == CryptoEngine.Status.OK) {
									event.type = decrypted.type();
									event.content = decrypted.content().write();
									event.decryptionStatus = EventEntity.DECRYPTION_OK;
								}
							}
							found.add(event);
							Logger.i(TAG, "the pinned message " + id + " is read from the server");
						} catch (IOException | RuntimeException e) {
							Logger.w(TAG, "the pinned message " + id + " could not be read from the server", e);
						}
					}
				}
				container.executors().db.execute(() -> buildPinned(container, found));
			});
		});
	}

	private void buildPinned(AppContainer container, List<EventEntity> found) {
		found.sort((a, b) -> Long.compare(b.originServerTs, a.originServerTs));
		List<String> order = new ArrayList<>();
		Map<String, CharSequence> lines = new java.util.LinkedHashMap<>();
		for (EventEntity event : found) {
			order.add(event.eventId);
			try {
				UserEntity user = event.sender == null ? null : container.database().users().get(event.sender);
				String name = RoomPreview.displayName(user == null ? null : user.displayName, event.sender);

				String line = RoomPreview.text(this, event, null, name, mentioned -> {
					UserEntity u = container.database().users().get(mentioned);
					return u == null ? null : u.displayName;
				});
				lines.put(event.eventId, boldName(line == null ? getString(R.string.pinned_missing) : line, name));
			} catch (RuntimeException e) {
				Logger.w(TAG, "the preview of a pinned message could not be built", e);
			}
		}
		final List<String> newest = List.copyOf(order);
		final Map<String, CharSequence> ready = Map.copyOf(lines);
		container.executors().postToMain(() -> {
			if (destroyed) {
				return;
			}
			pinnedOrder = newest;
			pinnedLines = ready;

			if (pinnedShownId == null || !pinnedOrder.contains(pinnedShownId)) {
				pinnedShownId = pinnedOrder.isEmpty() ? null : pinnedOrder.get(0);
			}
			boolean visible = pinnedShownId != null && threadRoot == null;
			showPinnedBanner();
			if (visible && pendingEvent == null && !pinned.equals(renderedPins)) {
				renderedPins = pinned;
				render();
			}
		});
	}

	private void showPinnedBanner() {
		List<String> order = pinnedOrder;
		String shown = pinnedShownId;
		boolean visible = shown != null && threadRoot == null;
		ru.rezvorck.valence.ui.Motion.show(pinnedBanner, visible);
		if (!visible) {
			return;
		}
		CharSequence line = pinnedLines.get(shown);
		pinnedText.setText(line != null ? line : getString(R.string.pinned_missing));
		boolean several = order.size() > 1;
		pinnedCounter.setVisibility(several ? View.VISIBLE : View.GONE);
		if (several) {
			pinnedCounter.setText(getString(R.string.pinned_counter, order.indexOf(shown) + 1, order.size()));
		}
	}

	private static CharSequence boldName(CharSequence line, String name) {
		android.text.SpannableString text = new android.text.SpannableString(line);
		if (name != null && !name.isEmpty() && line.length() >= name.length() && line.toString().startsWith(name)) {
			text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, name.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		}
		return text;
	}

	private volatile java.util.Set<String> renderedPins = java.util.Set.of();

	@Override
	public void onThreadClick(TimelineRows.Message root) {
		if (root.event.eventId != null) {
			startActivity(atThread(this, roomId, root.event.eventId));
		}
	}

	private void markRead() {
		if (threadRoot != null) {
			return;
		}
		if (toOrder > 0) {
			return;
		}
		EventEntity last = adapter.lastEvent();
		if (last == null || last.eventId.equals(lastMarked)) {
			return;
		}
		lastMarked = last.eventId;
		ru.rezvorck.valence.notification.Notifications.dismiss(this, roomId);
		container.executors().db.execute(() -> {
			container.database().rooms().clearUnread(roomId);
			container.database().rooms().setFullyRead(roomId, last.eventId);
			container.db().touch("rooms");

			container.executors().postToMain(() -> {
				if (!destroyed) {
					render();
				}
			});
		});
		if (roomApi != null && !left) {
			container.executors().network.execute(() -> {
				try {
					RoomEntity row;
					try {
						row = container.executors().db.submit(() -> container.database().rooms().get(roomId)).get();
					} catch (InterruptedException | java.util.concurrent.ExecutionException e) {
						return;
					}
					if (row != null && !ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(row.membership)) {
						return;
					}
					roomApi.markRead(roomId, last.eventId);
				} catch (IOException | RuntimeException e) {
					Logger.w(TAG, "read marker failed", e);
				}
			});
		}
	}

	private boolean composerHadText;

	private void updateComposer() {
		boolean hasText = input.length() > 0 || attachment != null;
		if (hasText == composerHadText) {
			return;
		}
		composerHadText = hasText;

		ru.rezvorck.valence.ui.Motion.swap(hasText ? micButton : sendButton, hasText ? sendButton : micButton);
	}

	private static final java.util.Set<String> EDIT_DROP = java.util.Set.of("body", "format", "formatted_body", "m.relates_to", "m.mentions", "m.new_content");

	private String appliedBackground;

	private void applyChatBackground() {
		if (container() == null) {
			return;
		}
		appliedBackground = container().settings().chatBackground();
		android.view.View root = findViewById(R.id.room_root);
		if (root != null) {
			root.setBackground(new ChatBackground(this, isNightMode(), appliedBackground));

			int chat = Screens.chatBackground(this);
			android.graphics.drawable.GradientDrawable band = (android.graphics.drawable.GradientDrawable) findViewById(R.id.header_band).getBackground();
			band.setColors(new int[] {chat, android.graphics.Color.TRANSPARENT});
			android.graphics.drawable.GradientDrawable fade = (android.graphics.drawable.GradientDrawable) findViewById(R.id.composer_block).getBackground();
			fade.setColors(new int[] {android.graphics.Color.TRANSPARENT, chat});
		}
	}

	private void applySendRights() {
		if (destroyed || composerInvited || composerLocked == !canSend) {
			return;
		}
		composerLocked = !canSend;
		input.setEnabled(!composerLocked);
		input.setFocusable(!composerLocked);
		input.setFocusableInTouchMode(!composerLocked);
		input.setCursorVisible(!composerLocked);
		input.setLongClickable(!composerLocked);
		if (composerLocked) {
			cancelAttachment();
			cancelCompose();
			showEmojiPanel(false);
			hideKeyboard();
		}
		boolean buttons = !composerLocked && composerRow.getVisibility() == View.VISIBLE;
		micButton.setVisibility(buttons ? View.VISIBLE : View.GONE);
		sendButton.setVisibility(buttons && sendButton.getVisibility() == View.VISIBLE ? View.VISIBLE : View.GONE);
		attachButton.setVisibility(buttons ? View.VISIBLE : View.GONE);
		findViewById(R.id.button_emoji).setVisibility(buttons ? View.VISIBLE : View.GONE);
		composerRow.setVisibility(composerLocked ? View.GONE : composerInvited ? composerRow.getVisibility() : View.VISIBLE);
		readonlyBanner.setVisibility(composerLocked ? View.VISIBLE : View.GONE);
		JsonObject levels = roomLevels;
		boolean admins = levels != null && ru.rezvorck.valence.matrix.model.PowerLevels.sendLevel(levels, "m.room.message", false) > ru.rezvorck.valence.matrix.model.PowerLevels.MEMBER;
		((TextView) readonlyBanner).setText(composerLocked ? admins ? R.string.composer_read_only_admins : R.string.composer_read_only_muted : R.string.composer_read_only);
		container().executors().main.post(this::insets);
	}

	private void send() {
		if (!canSend) {
			toast(getString(R.string.composer_read_only));
			return;
		}
		if (attachment != null) {
			sendAttachment();
			return;
		}
		String text = MentionPicker.plainBody(input.getText()).trim();
		if (text.isEmpty() || roomId == null) {
			return;
		}
		JsonObject content = Json.object().put("msgtype", "m.text").put("body", text);

		java.util.Set<String> mentioned = ru.rezvorck.valence.matrix.model.Mentions.users(text);
		boolean room = ru.rezvorck.valence.matrix.model.Mentions.room(text);
		if (editOf != null && editOf.captionable()) {
			JsonObject original = Json.parse(editOf.event.content).asObject();
			JsonObject newContent = Json.object();
			for (String key : original.keys()) {
				if (!EDIT_DROP.contains(key)) {
					newContent.put(key, original.get(key));
				}
			}
			newContent.put("body", text.isEmpty() ? original.stringOr("filename", editOf.fileName) : text);
			if (!text.isEmpty()) {
				withFormatting(newContent, mentioned, room);
			}
			content = Json.parse(newContent.write()).asObject();
			content.put("m.new_content", newContent);
			content.put("m.relates_to", Json.object().put("rel_type", "m.replace").put("event_id", editOf.event.eventId));
			Logger.i(TAG, "the caption of " + editOf.event.eventId + " is edited: " + text.length() + " chars");
		} else if (editOf != null) {
			Logger.i(TAG, "the edit of " + editOf.event.eventId + " is sent: " + text.length() + " chars");
			JsonObject newContent = Json.object().put("msgtype", "m.text").put("body", text);
			withFormatting(newContent, mentioned, room);
			content.put("m.new_content", newContent);
			content.put("m.relates_to", Json.object().put("rel_type", "m.replace").put("event_id", editOf.event.eventId));
		} else {
			putRelation(content, mentioned);
		}
		putMentions(content, mentioned, room);
		withFormatting(content, mentioned, room);
		outbox.enqueue(roomId, RoomApi.TYPE_MESSAGE, content, selfUserId);
		input.setText("");
		cancelCompose();
		setTyping(false);
	}

	private void sendAttachment() {
		PendingAttachment pending = attachment;
		if (pending == null || roomId == null) {
			return;
		}
		String text = MentionPicker.plainBody(input.getText()).trim();
		JsonObject content = Json.object().put("body", text);
		java.util.Set<String> mentioned = ru.rezvorck.valence.matrix.model.Mentions.users(text);
		boolean room = ru.rezvorck.valence.matrix.model.Mentions.room(text);
		putRelation(content, mentioned);
		putMentions(content, mentioned, room);
		if (!text.isEmpty()) {
			withFormatting(content, mentioned, room);
		}
		Logger.i(TAG, "an attachment is sent with a caption of " + text.length() + " chars");
		attachment = null;
		ru.rezvorck.valence.ui.Motion.show(attachmentRow, false);
		input.setText("");
		input.setHint(R.string.composer_hint);
		cancelCompose();
		updateComposer();
		setTyping(false);
		upload(pending.file(), pending.mime(), pending.name(), null, null, pending.keep(), content);
	}

	private void putRelation(JsonObject content, java.util.Set<String> mentioned) {
		JsonObject relation = relation(mentioned);
		if (relation != null) {
			content.put("m.relates_to", relation);
		}
	}

	private JsonObject relation(java.util.Set<String> mentioned) {
		if (replyTo != null && threadRoot != null) {
			if (replyTo.event.sender != null) {
				mentioned.add(replyTo.event.sender);
			}
			return ru.rezvorck.valence.matrix.model.Threads.relation(threadRoot, replyTo.event.eventId, false);
		}
		if (replyTo != null) {
			if (replyTo.event.sender != null) {
				mentioned.add(replyTo.event.sender);
			}
			return Json.object().put("m.in_reply_to", Json.object().put("event_id", replyTo.event.eventId));
		}
		if (threadRoot != null) {
			EventEntity latest = adapter.lastEvent();
			return ru.rezvorck.valence.matrix.model.Threads.relation(threadRoot, latest == null ? threadRoot : latest.eventId, true);
		}
		return null;
	}

	private JsonObject meta() {
		java.util.Set<String> mentioned = new java.util.HashSet<>();
		JsonObject meta = Json.object();
		putRelation(meta, mentioned);
		putMentions(meta, mentioned, false);
		return meta.keys().isEmpty() ? null : meta;
	}

	private static void putMentions(JsonObject content, java.util.Set<String> mentioned, boolean room) {
		if (mentioned.isEmpty() && !room) {
			return;
		}
		JsonObject mentions = Json.object();
		if (!mentioned.isEmpty()) {
			ru.rezvorck.valence.json.JsonArray ids = ru.rezvorck.valence.json.Json.array();
			for (String id : mentioned) {
				ids.add(id);
			}
			mentions.put("user_ids", ids);
		}
		if (room) {
			mentions.put("room", true);
		}
		content.put("m.mentions", mentions);
	}

	private void holdAttachment(File file, String mime, String name, Keep keep) {
		if (attachment != null && !attachment.file().equals(file)) {
			attachment.file().delete();
		}
		attachment = new PendingAttachment(file, mime, name, keep);
		attachmentName.setText(name);
		boolean image = mime.startsWith("image/");
		boolean video = mime.startsWith("video/");
		boolean audio = mime.startsWith("audio/");
		attachmentIcon.setImageResource(image ? R.drawable.ic_image : video ? R.drawable.ic_videocam : audio ? R.drawable.ic_music : R.drawable.ic_file);
		ru.rezvorck.valence.ui.Motion.show(attachmentRow, true, 120f);
		input.setHint(R.string.composer_hint_caption);
		updateComposer();
		input.requestFocus();
	}

	private void cancelAttachment() {
		if (attachment == null) {
			return;
		}
		attachment.file().delete();
		attachment = null;
		ru.rezvorck.valence.ui.Motion.show(attachmentRow, false);
		input.setHint(R.string.composer_hint);
		updateComposer();
	}

	private void cancelCompose() {
		replyTo = null;
		editOf = null;
		ru.rezvorck.valence.ui.Motion.show(findViewById(R.id.compose_hint_row), false);
	}

	private void typing() {
		long now = System.currentTimeMillis();
		if (now - lastTypingSent > TYPING_REPEAT_MS) {
			lastTypingSent = now;
			setTyping(true);
		}
		handler.removeCallbacks(typingStop);
		handler.postDelayed(typingStop, TYPING_STOP_MS);
	}

	private void setTyping(boolean typing) {
		if (roomApi == null || selfUserId == null || typingActive == typing) {
			return;
		}
		typingActive = typing;
		container.executors().network.execute(() -> {
			try {
				roomApi.setTyping(roomId, selfUserId, typing, 30_000);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "typing notification failed", e);
			}
		});
	}

	private void bindFormatting() {
		input.setCustomSelectionActionModeCallback(new android.view.ActionMode.Callback() {
			@Override
			public boolean onCreateActionMode(android.view.ActionMode mode, android.view.Menu menu) {
				for (int id : new int[] {android.R.id.shareText, android.R.id.replaceText, android.R.id.autofill, android.R.id.pasteAsPlainText}) {
					menu.removeItem(id);
				}
				for (int i = 0; i < FORMAT_TITLES.length; i++) {
					android.view.MenuItem item = menu.add(android.view.Menu.NONE, FORMAT_FIRST + i, android.view.Menu.NONE, formatTitle(i));
					if (FORMAT_ICONS[i] != 0) {
						item.setIcon(FORMAT_ICONS[i]);
					}
					item.setShowAsAction(i < 4 ? android.view.MenuItem.SHOW_AS_ACTION_IF_ROOM : android.view.MenuItem.SHOW_AS_ACTION_NEVER);
				}
				return true;
			}

			@Override
			public boolean onPrepareActionMode(android.view.ActionMode mode, android.view.Menu menu) {
				return false;
			}

			@Override
			public boolean onActionItemClicked(android.view.ActionMode mode, android.view.MenuItem item) {
				int which = item.getItemId() - FORMAT_FIRST;
				if (which < 0 || which >= FORMAT_TITLES.length) {
					return false;
				}
				switch (which) {
					case 0 -> formatting("**", "**");
					case 1 -> formatting("*", "*");
					case 2 -> formatting("++", "++");
					case 3 -> formatting("~~", "~~");
					case 4 -> formatting("||", "||");
					case 5 -> formatting("`", "`");
					case 6 -> formatting("```\n", "\n```");
					case 7 -> linkDialog();
					case 8 -> linePrefix("> ", false);
					case 9 -> linePrefix("- ", false);
					case 10 -> linePrefix("1. ", true);
					default -> linePrefix("# ", false);
				}
				mode.finish();
				return true;
			}

			@Override
			public void onDestroyActionMode(android.view.ActionMode mode) {
			}
		});
	}

	private CharSequence formatTitle(int which) {
		String title = getString(FORMAT_TITLES[which]);
		android.text.SpannableString text = new android.text.SpannableString(title);
		int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
		switch (which) {
			case 0 -> text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, title.length(), flags);
			case 1 -> text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.ITALIC), 0, title.length(), flags);
			case 2 -> text.setSpan(new android.text.style.UnderlineSpan(), 0, title.length(), flags);
			case 3 -> text.setSpan(new android.text.style.StrikethroughSpan(), 0, title.length(), flags);
			case 4 -> text.setSpan(new android.text.style.BackgroundColorSpan(0x33FFFFFF), 0, title.length(), flags);
			case 5, 6 -> text.setSpan(new android.text.style.TypefaceSpan("monospace"), 0, title.length(), flags);
			case 7 -> {
				text.setSpan(new android.text.style.UnderlineSpan(), 0, title.length(), flags);
				text.setSpan(new android.text.style.ForegroundColorSpan(Screens.accentColor(this)), 0, title.length(), flags);
			}
			case 11 -> {
				text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, title.length(), flags);
				text.setSpan(new android.text.style.RelativeSizeSpan(1.15f), 0, title.length(), flags);
			}
			default -> {
			}
		}
		return text;
	}

	private static final int FORMAT_FIRST = 0x00010000;
	private static final int[] FORMAT_ICONS = {R.drawable.ic_format_bold, R.drawable.ic_format_italic, R.drawable.ic_format_underline, R.drawable.ic_format_strike, R.drawable.ic_format_spoiler,
			R.drawable.ic_format_code, R.drawable.ic_format_pre, R.drawable.ic_format_link, R.drawable.ic_format_quote, R.drawable.ic_format_list, R.drawable.ic_format_numbered, R.drawable.ic_format_heading};
	private static final int[] FORMAT_TITLES = {R.string.format_bold, R.string.format_italic, R.string.format_underline, R.string.format_strike, R.string.format_spoiler,
			R.string.format_code, R.string.format_pre, R.string.format_link, R.string.format_quote, R.string.format_list, R.string.format_numbered, R.string.format_heading};

	private void linePrefix(String marker, boolean numbered) {
		{
			android.text.Editable text = input.getText();
			int start = Math.max(0, input.getSelectionStart());
			int end = Math.max(start, input.getSelectionEnd());
			int lineStart = start;
			while (lineStart > 0 && text.charAt(lineStart - 1) != '\n') {
				lineStart--;
			}
			int lineEnd = end;
			while (lineEnd < text.length() && text.charAt(lineEnd) != '\n') {
				lineEnd++;
			}
			String[] lines = text.subSequence(lineStart, lineEnd).toString().split("\n", -1);
			boolean allMarked = true;
			for (String line : lines) {
				if (!line.isEmpty() && !(numbered ? line.matches("\\d{1,3}\\. .*") : line.startsWith(marker))) {
					allMarked = false;
				}
			}
			StringBuilder out = new StringBuilder();
			int number = 1;
			for (String line : lines) {
				if (out.length() > 0) {
					out.append('\n');
				}
				if (line.isEmpty()) {
					continue;
				}
				if (allMarked) {
					int cut = numbered ? line.indexOf(". ") + 2 : marker.length();
					out.append(cut > 0 ? line.substring(cut) : line);
				} else if (numbered ? line.matches("\\d{1,3}\\. .*") : line.startsWith(marker)) {
					out.append(line);
				} else {
					out.append(numbered ? number + ". " : marker).append(line);
					if (numbered) {
						number++;
					}
				}
			}
			text.replace(lineStart, lineEnd, out);
			input.setSelection(lineStart, lineStart + out.length());
			input.requestFocus();
		}
	}

	private void linkDialog() {
		int start = Math.max(0, input.getSelectionStart());
		int end = Math.max(start, input.getSelectionEnd());
		String selected = input.getText().subSequence(start, end).toString();
		android.widget.EditText url = Screens.formField(this, false);
		url.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
		url.setHint(R.string.link_hint);
		url.setSingleLine(true);
		if (selected.startsWith("http://") || selected.startsWith("https://")) {
			url.setText(selected);
			selected = "";
		}
		float density = getResources().getDisplayMetrics().density;
		android.widget.FrameLayout wrap = new android.widget.FrameLayout(this);
		wrap.setPadding((int) (20 * density), (int) (8 * density), (int) (20 * density), 0);
		wrap.addView(url);
		final String label = selected;
		final int from = start;
		final int to = end;
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.link_dialog_title)
				.setView(wrap)
				.setPositiveButton(R.string.action_save, (dialog, which) -> {
					String target = url.getText().toString().trim();
					if (!target.isEmpty() && !target.contains("://")) {
						target = "https://" + target;
					}
					if (target.isEmpty()) {
						target = "https://";
					}
					String text = label.isEmpty() ? target : label;

					input.getText().replace(from, to, "[" + text + "](" + target + ")");
					input.setSelection(Math.min(input.length(), from + text.length() + target.length() + 4));
					input.requestFocus();
				})
				.setNegativeButton(android.R.string.cancel, (dialog, which) -> input.requestFocus())
				.show();
		url.requestFocus();
	}

	private void formatting(String marker, String endMarker) {
		{
			int start = Math.max(0, input.getSelectionStart());
			int end = Math.max(start, input.getSelectionEnd());
			android.text.Editable text = input.getText();

			boolean around = start >= marker.length() && end + endMarker.length() <= text.length()
					&& marker.contentEquals(text.subSequence(start - marker.length(), start))
					&& endMarker.contentEquals(text.subSequence(end, end + endMarker.length()))
					&& (start - marker.length() == 0 || text.charAt(start - marker.length() - 1) != marker.charAt(0))
					&& (end + endMarker.length() >= text.length() || text.charAt(end + endMarker.length()) != endMarker.charAt(0));
			boolean inside = end - start >= marker.length() + endMarker.length()
					&& marker.contentEquals(text.subSequence(start, start + marker.length()))
					&& endMarker.contentEquals(text.subSequence(end - endMarker.length(), end))
					&& (end - start <= marker.length() || text.charAt(start + marker.length()) != marker.charAt(0))
					&& (end - start <= endMarker.length() || text.charAt(end - endMarker.length() - 1) != endMarker.charAt(0));
			if (around) {
				text.replace(end, end + endMarker.length(), "");
				text.replace(start - marker.length(), start, "");
				input.setSelection(start - marker.length(), end - marker.length());
			} else if (inside) {
				text.replace(end - endMarker.length(), end, "");
				text.replace(start, start + marker.length(), "");
				input.setSelection(start, end - endMarker.length() - marker.length());
			} else {
				CharSequence selected = text.subSequence(start, end);
				text.replace(start, end, marker + selected + endMarker);
				if (selected.length() == 0) {
					input.setSelection(start + marker.length());
				} else {
					input.setSelection(start + marker.length(), end + marker.length());
				}
			}
			input.requestFocus();
		}
	}

	private void previewFormatting() {
		android.text.Editable text = input.getText();
		for (Class<?> type : ComposerEditText.PREVIEW) {
			for (Object span : text.getSpans(0, text.length(), type)) {
				text.removeSpan(span);
			}
		}
		int dim = Screens.textColorSecondary(this);
		String body = text.toString();
		for (Markdown.Span span : Markdown.parse(body)) {
			int start = span.start();
			int end = span.end();
			int flags = android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
			switch (span.kind()) {
				case BOLD, UNDERLINE, STRIKE, SPOILER -> {
					int inner = end - 2 > start + 2 ? start + 2 : start;
					int innerEnd = Math.max(inner, end - 2);
					if (span.kind() == Markdown.Kind.BOLD) {
						text.setSpan(new ComposerEditText.PreviewBold(), inner, innerEnd, flags);
					} else if (span.kind() == Markdown.Kind.UNDERLINE) {
						text.setSpan(new ComposerEditText.PreviewUnderline(), inner, innerEnd, flags);
					} else if (span.kind() == Markdown.Kind.STRIKE) {
						text.setSpan(new ComposerEditText.PreviewStrike(), inner, innerEnd, flags);
					} else {
						text.setSpan(new ComposerEditText.PreviewDim(dim), inner, innerEnd, flags);
					}
					if (inner > start) {
						text.setSpan(new ComposerEditText.PreviewDim(dim), start, inner, flags);
					}
					if (innerEnd < end) {
						text.setSpan(new ComposerEditText.PreviewDim(dim), innerEnd, end, flags);
					}
				}
				case ITALIC, CODE -> {
					int marker = span.kind() == Markdown.Kind.ITALIC ? 1 : 1;
					int inner = Math.min(start + marker, end);
					int innerEnd = Math.max(inner, end - marker);
					if (span.kind() == Markdown.Kind.ITALIC) {
						text.setSpan(new ComposerEditText.PreviewItalic(), inner, innerEnd, flags);
					} else {
						text.setSpan(new ComposerEditText.PreviewCode(), inner, innerEnd, flags);
					}
					if (inner > start) {
						text.setSpan(new ComposerEditText.PreviewDim(dim), start, inner, flags);
					}
					if (innerEnd < end) {
						text.setSpan(new ComposerEditText.PreviewDim(dim), innerEnd, end, flags);
					}
				}
				case HEADING -> {
					String line = body.substring(start, end);
					int head = line.length() - line.trim().length() + Markdown.headingLevel(line.trim()) + 1;
					int inner = Math.min(start + head, end);
					text.setSpan(new ComposerEditText.PreviewDim(dim), start, inner, flags);
					if (inner < end) {
						text.setSpan(new ComposerEditText.PreviewBold(), inner, end, flags);
						text.setSpan(new ComposerEditText.PreviewSize(1.3f - 0.05f * Markdown.headingLevel(line.trim())), inner, end, flags);
					}
				}
				case LIST -> {
					String line = body.substring(start, end);
					int head = line.length() - line.trim().length() + Markdown.listMarker(line.trim());
					text.setSpan(new ComposerEditText.PreviewDim(dim), start, Math.min(start + head, end), flags);
				}
				case QUOTE -> text.setSpan(new ComposerEditText.PreviewDim(dim), start, Math.min(start + 1, end), flags);
				default -> {}
			}
		}
	}

	private void showAttachmentSheet() {
		Dialog sheet = new Dialog(this);
		sheet.setContentView(R.layout.sheet_attachments);
		sheet.getWindow().setBackgroundDrawableResource(R.drawable.bg_sheet);
		sheet.getWindow().setWindowAnimations(R.style.Animation_Sheet);
		sheet.getWindow().setGravity(Gravity.BOTTOM);
		sheet.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
		sheet.show();
		sheet.getWindow().setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
		sheet.findViewById(R.id.attach_photo).setOnClickListener(view -> {
			sheet.dismiss();
			pick("image/*", "video/*");
		});
		sheet.findViewById(R.id.attach_file).setOnClickListener(view -> {
			sheet.dismiss();
			pick("*/*");
		});
		sheet.findViewById(R.id.attach_camera).setOnClickListener(view -> {
			sheet.dismiss();
			takePhoto();
		});
		sheet.findViewById(R.id.attach_video).setOnClickListener(view -> {
			sheet.dismiss();
			recordVideo();
		});
		sheet.findViewById(R.id.attach_poll).setOnClickListener(view -> {
			sheet.dismiss();
			startActivity(CreatePollActivity.intent(this, roomId, meta()));
		});
		sheet.findViewById(R.id.attach_location).setOnClickListener(view -> {
			sheet.dismiss();
			startActivity(LocationActivity.intent(this, roomId, canShareLive(), meta()));
		});
	}

	private boolean canShareLive() {
		JsonObject levels = roomLevels;
		return levels == null || ru.rezvorck.valence.matrix.model.PowerLevels.canShareLiveLocation(levels, roomCreator, selfUserId);
	}

	private void pick(String... types) {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
		intent.putExtra(Intent.EXTRA_MIME_TYPES, types);
		startActivityForResult(intent, REQUEST_PICK);
	}

	private android.media.MediaRecorder recorder;
	private File voiceFile;
	private long voiceStarted;
	private final Runnable voiceTick = new Runnable() {
		@Override
		public void run() {
			if (recorder == null) {
				return;
			}
			long seconds = (System.currentTimeMillis() - voiceStarted) / 1000;
			voiceTimer.setText(getString(R.string.voice_recording, seconds / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", seconds % 60)));
			if (seconds >= 5 * 60) {
				toggleVoice();
				return;
			}
			input.postDelayed(this, 500);
		}
	};

	private void toggleVoice() {
		if (recorder != null) {
			android.media.MediaRecorder stop = recorder;
			long duration = System.currentTimeMillis() - voiceStarted;
			recorder = null;
			input.removeCallbacks(voiceTick);
			try {
				stop.stop();
			} catch (RuntimeException e) {
				Logger.w(TAG, "the recording failed", e);
			}
			stop.release();
			((android.widget.ImageView) micButton).setImageTintList(android.content.res.ColorStateList.valueOf(Screens.resolveColor(this, android.R.attr.colorAccent)));
			voiceUi(false);
			if (duration < 700) {
				voiceFile.delete();
				return;
			}
			File file = voiceFile;
			JsonObject extras = Json.object().put("org.matrix.msc3245.voice", Json.object())
					.put("org.matrix.msc1767.audio", Json.object().put("duration", duration));
			upload(file, file.getName().endsWith(".ogg") ? "audio/ogg" : "audio/mp4", file.getName(), null, extras, Keep.ORIGINAL, meta());
			return;
		}
		if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
			requestPermissions(new String[] {android.Manifest.permission.RECORD_AUDIO}, REQUEST_MICROPHONE);
			return;
		}
		startVoice();
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == REQUEST_MICROPHONE && grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
			startVoice();
		} else if (requestCode == REQUEST_MICROPHONE) {
			toast(getString(R.string.voice_permission));
		} else if (requestCode == REQUEST_CAMERA_PERMISSION && grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
			if (cameraForPhoto) {
				takePhoto();
			} else {
				recordVideo();
			}
		} else if (requestCode == REQUEST_CAMERA_PERMISSION) {
			toast(getString(R.string.camera_permission));
		}
	}

	private void voiceUi(boolean recording) {
		input.setVisibility(recording ? View.GONE : View.VISIBLE);
		voiceTimer.setVisibility(recording ? View.VISIBLE : View.GONE);
		attachButton.setImageResource(recording ? R.drawable.ic_close : R.drawable.ic_attach);
		attachButton.setContentDescription(recording ? getString(R.string.composer_cancel) : attachDescription);
		if (recording) {
			android.view.inputmethod.InputMethodManager keyboard = (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
			if (keyboard != null) {
				keyboard.hideSoftInputFromWindow(input.getWindowToken(), 0);
			}
		}
	}

	private void cancelVoice() {
		if (recorder == null) {
			return;
		}
		android.media.MediaRecorder stop = recorder;
		recorder = null;
		input.removeCallbacks(voiceTick);
		try {
			stop.stop();
		} catch (RuntimeException e) {
			Logger.w(TAG, "the recording failed", e);
		}
		stop.release();
		voiceFile.delete();
		((android.widget.ImageView) micButton).setImageTintList(android.content.res.ColorStateList.valueOf(Screens.resolveColor(this, android.R.attr.colorAccent)));
		voiceUi(false);
	}

	private void startVoice() {
		boolean ogg = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q;
		voiceFile = new File(ru.rezvorck.valence.media.Downloads.outgoing(this), "voice-" + System.currentTimeMillis() + (ogg ? ".ogg" : ".m4a"));
		try {
			android.media.MediaRecorder media = new android.media.MediaRecorder();
			media.setAudioSource(android.media.MediaRecorder.AudioSource.MIC);
			if (ogg) {
				media.setOutputFormat(android.media.MediaRecorder.OutputFormat.OGG);
				media.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.OPUS);
			} else {
				media.setOutputFormat(android.media.MediaRecorder.OutputFormat.MPEG_4);
				media.setAudioEncoder(android.media.MediaRecorder.AudioEncoder.AAC);
			}
			media.setAudioSamplingRate(48000);
			media.setAudioEncodingBitRate(32000);
			media.setOutputFile(voiceFile.getPath());
			media.prepare();
			media.start();
			recorder = media;
		} catch (RuntimeException | IOException e) {
			Logger.w(TAG, "the recorder could not start", e);
			toast(getString(R.string.voice_failed));
			return;
		}
		voiceStarted = System.currentTimeMillis();
		((android.widget.ImageView) micButton).setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.error)));
		voiceTimer.setText(getString(R.string.voice_recording, "0:00"));
		voiceUi(true);
		input.removeCallbacks(voiceTick);
		input.post(voiceTick);
	}

	private void takePhoto() {
		if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
			cameraForPhoto = true;
			requestPermissions(new String[] {android.Manifest.permission.CAMERA}, REQUEST_CAMERA_PERMISSION);
			return;
		}
		File directory = sharedDirectory();
		cameraFile = new File(directory, "camera-" + System.currentTimeMillis() + ".jpg");
		Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", cameraFile);
		Intent intent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		try {
			startActivityForResult(intent, REQUEST_CAMERA);
		} catch (ActivityNotFoundException | SecurityException e) {
			Logger.w(TAG, "the camera app could not be asked for a photo", e);
			toast(getString(R.string.file_open_failed));
		}
	}

	private void addStickers() {
		String[] items = {getString(R.string.stickers_pick), getString(R.string.stickers_pick_archive)};
		new android.app.AlertDialog.Builder(this)
				.setTitle(R.string.stickers_add_title)
				.setItems(items, (dialog, which) -> {
					dialog.dismiss();
					if (which == 0) {
						pickSticker();
					} else {
						pickStickerPack();
					}
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void pickSticker() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
		try {
			startActivityForResult(intent, REQUEST_STICKER);
		} catch (ActivityNotFoundException e) {
			toast(getString(R.string.file_open_failed));
		}
	}

	private void pickStickerPack() {
		Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
				.putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"application/zip", "application/x-zip-compressed", "application/octet-stream"});
		try {
			startActivityForResult(intent, REQUEST_STICKER_PACK);
		} catch (ActivityNotFoundException e) {
			toast(getString(R.string.file_open_failed));
		}
	}

	private void recordVideo() {
		cameraForPhoto = false;
		if (checkSelfPermission(android.Manifest.permission.CAMERA) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
			requestPermissions(new String[] {android.Manifest.permission.CAMERA}, REQUEST_CAMERA_PERMISSION);
			return;
		}
		File directory = sharedDirectory();
		cameraVideoFile = new File(directory, "camera-" + System.currentTimeMillis() + ".mp4");
		Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", cameraVideoFile);
		Intent intent = new Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE)
				.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, uri)
				.putExtra(android.provider.MediaStore.EXTRA_VIDEO_QUALITY, 1)
				.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
		try {
			startActivityForResult(intent, REQUEST_VIDEO);
		} catch (ActivityNotFoundException | SecurityException e) {
			Logger.w(TAG, "the camera app could not be asked for a video", e);
			toast(getString(R.string.file_open_failed));
		}
	}

	@Override
	protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
		super.onActivityResult(requestCode, resultCode, data);
		if (requestCode == REQUEST_FORWARD) {
			List<String> targets = data == null ? null : data.getStringArrayListExtra(ForwardPickerActivity.EXTRA_ROOM_IDS);
			if (resultCode == RESULT_OK && targets != null && !targets.isEmpty()) {
				forwardAnswered(targets);
			} else {
				pendingForward = List.of();
			}
			return;
		}
		if (resultCode != RESULT_OK) {
			return;
		}
		if (requestCode == REQUEST_STICKER && data != null && data.getData() != null) {
			uploadPicked(data.getData(), "m.sticker");
		} else if (requestCode == REQUEST_STICKER_PACK && data != null && data.getData() != null) {
			showStickerNote(R.string.stickers_searching);
			StickerPacks.importArchive(container(), data.getData(), found -> {
				if (stickerTab) {
					showPackLook(found);
				}
			}, failure -> showStickerNoteText(getString(R.string.stickers_failed, failure)));
		} else if (requestCode == REQUEST_PICK && data != null && data.getData() != null) {
			uploadPicked(data.getData(), null);
		} else if (requestCode == REQUEST_CAMERA && cameraFile != null) {
			holdAttachment(cameraFile, "image/jpeg", cameraFile.getName(), Keep.ORIGINAL);
		} else if (requestCode == REQUEST_VIDEO) {
			Uri taken = data == null ? null : data.getData();
			if (cameraVideoFile != null && cameraVideoFile.length() > 0) {
				holdAttachment(cameraVideoFile, "video/mp4", cameraVideoFile.getName(), Keep.ORIGINAL);
			} else if (taken != null) {
				uploadPicked(taken, null);
			} else {
				toast(getString(R.string.file_open_failed));
			}
		}
	}

	private void uploadPicked(Uri uri, String type) {
		container.executors().io.execute(() -> {
			String name = "file";
			String mime = getContentResolver().getType(uri);
			try (android.database.Cursor cursor = getContentResolver().query(uri, null, null, null, null)) {
				if (cursor != null && cursor.moveToFirst()) {
					int column = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
					if (column >= 0) {
						name = cursor.getString(column);
					}
				}
			} catch (Exception ignored) {
			}
			File target = new File(sharedDirectory(), System.currentTimeMillis() + "-" + name.replaceAll("[/\\\\]", "_"));
			try (InputStream in = getContentResolver().openInputStream(uri); FileOutputStream out = new FileOutputStream(target)) {
				if (in == null) {
					throw new IOException("unreadable " + uri);
				}
				byte[] buffer = new byte[64 * 1024];
				int read;
				while ((read = in.read(buffer)) != -1) {
					out.write(buffer, 0, read);
				}
			} catch (IOException e) {
				Logger.w(TAG, "copy failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.attachment_upload_failed, e.getMessage())));
				return;
			}
			String type0 = type;
			String mime0 = mime == null ? "application/octet-stream" : mime;
			String name0 = name;
			if (type0 == null) {
				container.executors().postToMain(() -> holdAttachment(target, mime0, name0, Keep.COPY));
				return;
			}
			upload(target, mime0, name0, type0, null, Keep.COPY, null);
		});
	}

	private enum Keep {
		COPY,

		ORIGINAL
	}

	private void upload(File file, String mime, String name, String type, JsonObject extras, Keep keep, JsonObject caption) {
		if (roomId == null || container().api() == null) {
			return;
		}
		boolean sticker = "m.sticker".equals(type);
		JsonObject content = Json.object().put("body", name);
		if (caption != null) {
			boolean empty = caption.stringOr("body", "").isEmpty();
			for (String key : caption.keys()) {
				if (empty && ("body".equals(key) || "format".equals(key) || "formatted_body".equals(key))) {
					continue;
				}
				content.put(key, caption.get(key));
			}
		}
		if (mime.startsWith("image/") && !sticker) {
			content.put("msgtype", "m.image").put("filename", name);
		} else if (mime.startsWith("video/")) {
			content.put("msgtype", "m.video").put("filename", name);
		} else if (mime.startsWith("audio/")) {
			content.put("msgtype", "m.audio").put("filename", name);
		} else if (!sticker) {
			content.put("msgtype", "m.file").put("filename", name);
		}
		if (extras != null) {
			for (String key : extras.keys()) {
				content.put(key, extras.get(key));
			}
		}
		content.put(ru.rezvorck.valence.sync.Outbox.LOCAL,
				Json.object().put("path", file.getAbsolutePath()).put("mime", mime).put("name", name).put("size", file.length()).put("type", type == null ? RoomApi.TYPE_MESSAGE : type));
		Logger.i(TAG, "an attachment is queued: " + mime + ", " + file.length() + " bytes, " + keep);
		outbox.enqueue(roomId, type == null ? RoomApi.TYPE_MESSAGE : type, content, selfUserId);
	}

	private boolean roomEncrypted(AppContainer dependencies) {
		try {
			return dependencies.executors().db.submit(() -> {
				RoomEntity room = dependencies.database().rooms().get(roomId);
				return room != null && room.isEncrypted;
			}).get();
		} catch (ExecutionException | InterruptedException | RuntimeException e) {
			return false;
		}
	}

	private void openSearch() {
		if (searchOpen) {
			searchField.requestFocus();
			return;
		}
		searchOpen = true;
		needle = "";
		matches.clear();
		matchIndex = -1;
		findViewById(R.id.room_header).setVisibility(View.GONE);
		searchField.setVisibility(View.VISIBLE);
		searchField.setText("");
		toolbar.getMenu().clear();
		toolbar.setNavigationIcon(R.drawable.ic_close);
		toolbar.setNavigationOnClickListener(view -> closeSearch());
		searchField.requestFocus();
		android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null) {
			imm.showSoftInput(searchField, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
		}
	}

	private void loadMatches() {
		String needle = this.needle;
		RoomApi api = roomApi;
		container.executors().db.execute(() -> {
			List<EventEntity> stored = container.database().events().messageEvents(roomId);
			stored.sort((a, b) -> Long.compare(a.serverOrder, b.serverOrder));
			Map<String, String> edits = SearchText.latestEdits(stored);
			latestEdits = edits;
			List<Match> found = new ArrayList<>();
			java.util.Set<String> seen = new java.util.HashSet<>();
			for (EventEntity event : stored) {
				if (event.redacted || event.eventId == null || seen.contains(event.eventId)) {
					continue;
				}
				if (SearchText.matches(SearchText.shown(SearchText.effective(event, edits)), needle)) {
					found.add(new Match(event.eventId, event.serverOrder, event.originServerTs));
					seen.add(event.eventId);
				}
			}
			container.executors().postToMain(() -> {
				if (destroyed || !needle.equals(this.needle)) {
					return;
				}
				matches.clear();
				matches.addAll(found);
				if (!matches.isEmpty()) {
					showMatch(matchIndex >= 0 && matchIndex < matches.size() ? matchIndex : matches.size() - 1);
				}
			});
			if (api == null || needle.length() < 3) {
				return;
			}

			List<Match> extra = new ArrayList<>();
			try {
				for (ru.rezvorck.valence.matrix.api.SearchApi.Hit hit : new ru.rezvorck.valence.matrix.api.SearchApi(container.api()).search(needle, null, roomId).hits()) {
					if (hit.eventId() == null || "m.room.encrypted".equals(hit.type()) || seen.contains(hit.eventId())) {
						continue;
					}
					EventEntity known = container.database().events().get(roomId, hit.eventId());
					if (known != null && !SearchText.matches(SearchText.shown(SearchText.effective(known, edits)), needle)) {
						continue;
					}
					extra.add(new Match(hit.eventId(), known == null ? 0 : known.serverOrder, hit.ts()));
					seen.add(hit.eventId());
				}
			} catch (java.io.IOException | RuntimeException e) {
				Logger.w(TAG, "the server's search of the room failed", e);
			}
			container.executors().postToMain(() -> {
				if (destroyed || !needle.equals(this.needle)) {
					return;
				}
				String current = matchIndex >= 0 && matchIndex < matches.size() ? matches.get(matchIndex).eventId() : null;
				matches.addAll(extra);
				matches.sort((x, y) -> Long.compare(x.ts(), y.ts()));
				matchIndex = current == null ? matches.size() - 1 : indexMatch(current);
				if (matchIndex >= 0) {
					updateSearchNav();
				}
				Logger.i(TAG, "the room's search: " + matches.size() + " match(es), " + extra.size() + " of them the server's");
			});
		});
	}

	private int indexMatch(String eventId) {
		for (int i = 0; i < matches.size(); i++) {
			if (matches.get(i).eventId().equals(eventId)) {
				return i;
			}
		}
		return -1;
	}

	private void showMatch(int index) {
		Match match = matches.get(index);
		if (match.serverOrder() <= 0) {
			final int at = index;
			container.executors().db.execute(() -> {
				EventEntity stored = container.database().events().get(roomId, match.eventId());
				long order = stored == null ? 0 : stored.serverOrder;
				container.executors().postToMain(() -> {
					if (destroyed) {
						return;
					}
					if (order > 0) {
						matches.set(at, new Match(match.eventId(), order, match.ts()));
						showMatch(at);
					} else {
						resumeMatch = at;
						loadContext(match.eventId());
					}
				});
			});
			return;
		}
		matchIndex = index;
		pendingTarget = match.eventId();
		if (matchFloor == 0 || matchFloor > match.serverOrder()) {
			matchFloor = match.serverOrder();
		}
		if (fromOrder > match.serverOrder()) {
			fromOrder = match.serverOrder();
		}
		searchOpen = true;
		searchUp.setVisibility(View.VISIBLE);
		searchDown.setVisibility(View.VISIBLE);
		updateSearchNav();
		render();
	}

	private void stepMatch(int step) {
		int next = matchIndex + step;
		if (next >= 0 && next < matches.size()) {
			showMatch(next);
		}
	}

	private void updateSearchNav() {
		searchUp.setAlpha(matchIndex > 0 ? 1f : 0.4f);
		searchDown.setAlpha(matchIndex < matches.size() - 1 ? 1f : 0.4f);
	}

	private void closeSearch() {
		needle = "";
		getIntent().removeExtra(EXTRA_NEEDLE);
		handler.removeCallbacks(typed);
		matches.clear();
		matchIndex = -1;
		matchFloor = 0;
		adapter.setHighlight(null);
		searchOpen = false;
		searchUp.setVisibility(View.GONE);
		searchDown.setVisibility(View.GONE);
		if (searchField.getVisibility() == View.VISIBLE) {
			searchField.setVisibility(View.GONE);
			searchField.setText("");
			findViewById(R.id.room_header).setVisibility(View.VISIBLE);
			toolbar.getMenu().clear();
			toolbar.inflateMenu(R.menu.room);
			toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
			toolbar.setNavigationOnClickListener(view -> finish());
		}
		ru.rezvorck.valence.ui.Motion.scale(jumpButton, !atBottom);
	}

	private void loadContext(String eventId) {
		if (contextLoading || threadRoot != null || eventId == null) {
			return;
		}
		RoomApi api = roomApi;
		if (api == null) {
			toast(getString(R.string.pinned_missing));
			return;
		}
		contextLoading = true;
		AppContainer container = container();
		findViewById(R.id.history_progress).setVisibility(View.VISIBLE);
		container.executors().network.execute(() -> {
			try {
				JsonObject context = api.context(roomId, eventId, CONTEXT_LIMIT);
				List<JsonObject> chunk = new ArrayList<>();
				ru.rezvorck.valence.json.JsonArray before = context.arrayOr("events_before", Json.array());
				for (int i = before.size() - 1; i >= 0; i--) {
					chunk.add(before.get(i).asObject());
				}
				if (context.objectOr("event", null) != null) {
					chunk.add(context.objectOr("event", null));
				}
				for (ru.rezvorck.valence.json.Json item : context.arrayOr("events_after", Json.array()).values()) {
					chunk.add(item.asObject());
				}
				String start = context.stringOr("start", null);
				long[] span = container.executors().db.submit(() -> {
					long min = container.database().events().minServerOrder(roomId);
					long lifted = 0;
					if (min <= CONTEXT_GAP + PAGE + 1) {
						container.database().events().shiftOrders(roomId, ORDER_BASE);
						min += ORDER_BASE;
						lifted = ORDER_BASE;
					}
					long order = min - CONTEXT_GAP - chunk.size();
					List<EventEntity> batch = new ArrayList<>();
					for (JsonObject json : chunk) {
						if (json.stringOr("event_id", null) == null) {
							continue;
						}
						EventEntity event = EventEntity.stored(roomId, json, ++order);
						event.waitForDecryption();
						batch.add(event);
					}
					container.database().events().insertAll(batch);
					if (start != null) {
						container.database().rooms().setMessagesToken(roomId, start);
					}
					container.db().touch("events");
					EventEntity target = container.database().events().get(roomId, eventId);
					return new long[] {batch.isEmpty() ? 0 : batch.get(0).serverOrder, batch.isEmpty() ? 0 : batch.get(batch.size() - 1).serverOrder, lifted, target == null ? 0 : target.serverOrder};
				}).get();
				container.cryptoSync().decryptPending();
				String end = context.stringOr("end", null);
				container.executors().postToMain(() -> {
					findViewById(R.id.history_progress).setVisibility(View.GONE);
					contextLoading = false;
					if (span[0] == 0) {
						toast(getString(R.string.pinned_missing));
						return;
					}
					matchFloor = matchFloor > 0 ? matchFloor + span[2] : 0;
					historyExhausted = false;
					fromOrder = span[0];
					toOrder = span[1];
					fillToken = end;
					pendingTarget = eventId;
					render();
					if (resumeMatch >= 0 && span[3] > 0) {
						Match match = matches.get(resumeMatch);
						int at = resumeMatch;
						resumeMatch = -1;
						matches.set(at, new Match(match.eventId(), span[3], match.ts()));
						list.post(() -> showMatch(at));
					}

					list.postDelayed(() -> {
						if (toOrder > 0 && !filling && fillToken != null && layout.findLastVisibleItemPosition() >= adapter.getItemCount() - 6) {
							loadNewerFill();
						}
					}, 600);
					Logger.i(TAG, "the window around " + eventId + " is loaded: " + (span[1] - span[0] + 1) + " event(s)");
				});
			} catch (Exception e) {
				Logger.w(TAG, "context load failed", e);
				container.executors().postToMain(() -> {
					findViewById(R.id.history_progress).setVisibility(View.GONE);
					contextLoading = false;
					toast(getString(R.string.pinned_missing));
				});
			}
		});
	}

	private void loadNewerFill() {
		if (filling || fillToken == null || toOrder <= 0 || roomApi == null) {
			return;
		}
		filling = true;
		String from = fillToken;
		long after = toOrder;
		pendingAnchor = layout.findFirstVisibleItemPosition();
		pendingAnchorOffset = anchorOffset();
		RoomApi api = roomApi;
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				RoomApi.MessagesPage page = api.messages(roomId, from, "f", PAGE);
				long[] result = container.executors().db.submit(() -> {
					long min = container.database().events().minServerOrder(roomId);
					long order = after;
					int fresh = 0;
					boolean met = false;
					List<EventEntity> batch = new ArrayList<>();
					for (ru.rezvorck.valence.json.Json item : page.chunk().values()) {
						JsonObject json = item.asObject();
						String id = json.stringOr("event_id", null);
						if (id == null) {
							continue;
						}
						if (order + 1 >= min - 1 || container.database().events().get(roomId, id) != null) {
							met = true;
							break;
						}
						EventEntity event = EventEntity.stored(roomId, json, ++order);
						event.waitForDecryption();
						batch.add(event);
						fresh++;
					}
					container.database().events().insertAll(batch);
					container.db().touch("events");
					return new long[] {fresh, met || page.end() == null || page.end().equals(from) ? 1 : 0, order};
				}).get();
				container.cryptoSync().decryptPending();
				String end = page.end();
				container.executors().postToMain(() -> {
					filling = false;
					if (result[1] == 1 || result[0] == 0) {
						toOrder = 0;
						fillToken = null;
					} else {
						toOrder = result[2];
						fillToken = end;
					}
					render();
				});
			} catch (Exception e) {
				Logger.w(TAG, "newer fill failed", e);
				container.executors().postToMain(() -> filling = false);
			}
		});
	}

	private void jumpTo(String eventId) {
		if (eventId == null) {
			return;
		}
		AppContainer dependencies = container;
		dependencies.executors().db.execute(() -> {
			EventEntity target = dependencies.database().events().get(roomId, eventId);
			long order = target == null || target.serverOrder <= 0 ? -1 : target.serverOrder;
			dependencies.executors().postToMain(() -> {
				if (destroyed) {
					return;
				}
				if (order >= 0 && (fromOrder == 0 || order < fromOrder)) {
					fromOrder = order;
					pendingTarget = eventId;
					render();
				} else if (order < 0) {
					loadContext(eventId);
				} else if (!scrollToMatch(eventId)) {
					toast(getString(R.string.reply_not_loaded));
				}
			});
		});
	}

	private boolean scrollToMatch(String eventId) {
		int position = adapter.positionOf(eventId);
		if (position < 0) {
			return false;
		}
		adapter.setHighlight(eventId);
		atBottom = false;
		ru.rezvorck.valence.ui.Motion.scale(jumpButton, true);
		if (list.getHeight() == 0) {
			list.post(() -> {
				int later = adapter.positionOf(eventId);
				if (later >= 0) {
					layout.scrollToPositionWithOffset(later, centerOffset());
				}
			});
		} else {
			layout.scrollToPositionWithOffset(position, centerOffset());
		}
		return true;
	}

	private int centerOffset() {
		return Math.max(0, list.getHeight() / 2 - Screens.dp(this, 56));
	}

	@Override
	public void onBackPressed() {
		if (clearSelection()) {
			return;
		}
		if (adapter.highlighted()) {
			adapter.setHighlight(null);
			return;
		}
		if (recorder != null) {
			cancelVoice();
			return;
		}
		if (ru.rezvorck.valence.ui.Menus.isShown()) {
			ru.rezvorck.valence.ui.Menus.dismissShown();
			return;
		}
		if (popup != null && popup.isShowing()) {
			dismissPopup();
			return;
		}
		if (findViewById(R.id.compose_hint_row).getVisibility() == View.VISIBLE) {
			cancelCompose();
			return;
		}
		if (attachment != null) {
			cancelAttachment();
			return;
		}
		if (emojiPanel != null && emojiPanel.getVisibility() == View.VISIBLE) {
			showEmojiPanel(false);
			return;
		}
		if (searchOpen) {
			closeSearch();
			return;
		}
		super.onBackPressed();
	}

	private boolean clearSelection() {
		View focused = getCurrentFocus();
		if (focused instanceof BubbleTextView selected && selected.hasSelection()) {
			selected.endSelection();
			return true;
		}
		for (int i = 0; i < list.getChildCount(); i++) {
			View child = list.getChildAt(i);
			for (int id : new int[] {R.id.body, R.id.caption}) {
				View text = child.findViewById(id);
				if (text instanceof BubbleTextView selected && selected.hasSelection()) {
					selected.endSelection();
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent event) {
		if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
			View focused = getCurrentFocus();
			if (focused instanceof BubbleTextView selected && selected.hasSelection()) {
				int[] at = new int[2];
				selected.getLocationOnScreen(at);
				boolean inside = event.getRawX() >= at[0] && event.getRawX() < at[0] + selected.getWidth()
						&& event.getRawY() >= at[1] && event.getRawY() < at[1] + selected.getHeight();
				if (!inside) {
					selected.endSelection();
				}
			}
		}
		return super.dispatchTouchEvent(event);
	}

	@Override
	public void onSwipeReply(TimelineRows.Message m) {
		startReply(m);
	}

	@Override
	public void onMessageTap(TimelineRows.Message m) {
		showMessageMenu(m);
	}

	@Override
	public void onMessageLongClick(TimelineRows.Message m) {
		showMessageMenu(m);
	}

	private static boolean forwardable(TimelineRows.Message m) {
		if (m.redacted() || m.locked || m.event.stateKey != null || m.event.content == null) {
			return false;
		}
		return "m.room.message".equals(m.event.type) || "m.sticker".equals(m.event.type)
				|| "m.poll.start".equals(m.event.type) || "org.matrix.msc3381.poll.start".equals(m.event.type);
	}

	private JsonObject forwarded(TimelineRows.Message m) {
		JsonObject original;
		try {
			original = Json.parse(m.event.content).asObject();
		} catch (JsonParseException | IllegalStateException e) {
			return null;
		}
		if (original.size() == 0) {
			return null;
		}
		JsonObject content = Json.object();
		for (String key : original.keys()) {
			boolean relation = key.equals("m.relates_to") || key.equals("m.mentions");
			boolean words = m.edited && (key.equals("body") || key.equals("formatted_body") || key.equals("format"));
			if (!relation && !words) {
				content.put(key, original.get(key));
			}
		}

		if (!content.has(TimelineRows.FORWARDED_FROM) && m.event.sender != null) {
			JsonObject from = Json.object().put("sender", m.event.sender).put("room_id", roomId).put("event_id", m.event.eventId);
			if (m.senderName != null && !m.senderName.isEmpty()) {
				from.put("sender_name", m.senderName);
			}
			if (m.avatarUrl != null) {
				from.put("avatar_url", m.avatarUrl);
			}
			from.put("ts", m.event.originServerTs);
			String roomName = roomTitle.getText().toString();
			if (!roomName.isEmpty()) {
				from.put("room_name", roomName);
			}
			content.put(TimelineRows.FORWARDED_FROM, from);
		}
		if (m.edited && m.body != null) {
			content.put("body", m.body);
			if (m.formattedBody != null) {
				content.put("formatted_body", m.formattedBody).put("format", m.format == null ? "org.matrix.custom.html" : m.format);
			}
		}
		return content;
	}

	private void forwardTo(TimelineRows.Message m) {
		dismissPopup();
		JsonObject content = forwarded(m);
		if (content == null) {
			toast(getString(R.string.forward_failed));
			return;
		}
		pickForwardRoom(List.of(new Forwarded(m.event.type, content)));
	}

	private void pickForwardRoom(List<Forwarded> batch) {
		if (batch.isEmpty()) {
			return;
		}
		pendingForward = batch;
		dismissPopup();
		startActivityForResult(ForwardPickerActivity.intent(this), REQUEST_FORWARD);
	}

	private void forwardAnswered(List<String> targets) {
		List<Forwarded> batch = pendingForward;
		pendingForward = List.of();
		for (String target : targets) {
			for (Forwarded item : batch) {
				outbox.enqueue(target, item.type(), item.content(), selfUserId);
			}
				Logger.i(TAG, "forwarded " + batch.size() + " message(s) to " + target + ": " + batch.get(0).type() + (batch.get(0).content().stringOr("msgtype", null) == null ? "" : "/" + batch.get(0).content().stringOr("msgtype", null)) + ", body=" + batch.get(0).content().stringOr("body", "").length() + " chars");
		}
		toast(targets.size() == 1 ? getString(R.string.forwarded_done) : getResources().getQuantityString(R.plurals.forwarded_to_rooms, targets.size(), targets.size()));
	}

	@Override
	public void onForwardedClick(TimelineRows.Message m) {
		if (m.forwardedRoom == null || m.forwardedRoom.isEmpty()) {
			return;
		}
		if (m.forwardedRoom.equals(roomId) && m.forwardedEvent != null) {
			jumpTo(m.forwardedEvent);
			return;
		}
		Logger.i(TAG, "the header of a forwarded message opens " + m.forwardedRoom + (m.forwardedEvent == null ? "" : " at its message"));
		startActivity(m.forwardedEvent == null ? intent(this, m.forwardedRoom) : atEvent(this, m.forwardedRoom, m.forwardedEvent));
	}

	private void shareLink(TimelineRows.Message m) {
		dismissPopup();
		String link = "https://matrix.to/#/" + roomId + "/" + m.event.eventId;
		Intent intent = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link);
		startActivity(Intent.createChooser(intent, getString(R.string.message_menu_share)));
		Logger.i(TAG, "a link to " + m.event.eventId + " is shared");
	}

	private void showMessageMenu(TimelineRows.Message m) {
		String eventId = m.event.eventId;
		if (popup != null && popup.isShowing()) {
			if (eventId != null && eventId.equals(popupEventId)) {
				dismissPopup();
				return;
			}
			dismissPopup();
		} else if (eventId != null && eventId.equals(popupClosedEventId) && android.os.SystemClock.uptimeMillis() - popupClosedAt < 600) {
			adapter.setSelected(null);
			return;
		}
		int position = adapter.positionOf(m.event.eventId);
		RecyclerView.ViewHolder holder = position < 0 ? null : list.findViewHolderForAdapterPosition(position);
		View bubble = holder == null ? null : holder.itemView.findViewById(R.id.bubble);
		if (bubble == null && holder instanceof TimelineAdapter.PollHolder) {
			bubble = holder.itemView.findViewById(R.id.poll_card);
		}
		if (bubble == null) {
			return;
		}
		adapter.setSelected(m.event.eventId);

		boolean mine = m.mine && !m.redacted() && !m.pending();
		boolean editable = mine && (("m.text".equals(m.msgtype) && m.body != null) || m.captionable());
		boolean reactable = !m.redacted() && !m.pending();
		List<Menus.Item> items = new ArrayList<>();
		items.add(new Menus.Item(R.drawable.ic_reply, getString(R.string.message_menu_reply), () -> startReply(m)));
		if (m.liveLocation && m.mine && !m.liveEnded && ru.rezvorck.valence.location.LiveShare.isSharing(roomId)) {
			items.add(new Menus.Item(R.drawable.ic_close, getString(R.string.live_stop), () -> ru.rezvorck.valence.location.LiveShare.stop(container(), () -> {
				toast(getString(R.string.live_stopped));
				dismissPopup();
			})));
		}
		if (reactable && threadRoot == null && m.event.stateKey == null && m.event.eventId != null && !m.event.eventId.startsWith("~")) {
			items.add(new Menus.Item(R.drawable.ic_chats, getString(R.string.message_menu_thread), () -> startActivity(atThread(this, roomId, m.event.eventId))));
		}

		if (m.body != null && !m.redacted() && !m.locked) {
			items.add(new Menus.Item(R.drawable.ic_copy, getString(R.string.message_menu_copy), () -> copyText(m)));

			if (ru.rezvorck.valence.translate.Translate.ready(this) && (m.plainText() || m.caption != null)) {
				items.add(new Menus.Item(R.drawable.ic_translate, getString(R.string.message_menu_translate), () -> translateMessage(m)));
			}
		}
		if (editable) {
			items.add(new Menus.Item(R.drawable.ic_edit, getString(R.string.message_menu_edit), () -> startEdit(m)));
		}

		boolean delivered = !m.pending() && eventId != null && !eventId.startsWith("~");
		if (delivered && forwardable(m)) {
			items.add(new Menus.Item(R.drawable.ic_forward, getString(R.string.message_menu_forward), () -> forwardTo(m)));
		}
		if (delivered) {
			items.add(new Menus.Item(R.drawable.ic_share, getString(R.string.message_menu_share), () -> shareLink(m)));
		}
		if (delivered && !m.redacted() && m.url != null && m.event.stateKey == null) {
			items.add(new Menus.Item(R.drawable.ic_download, getString(R.string.message_menu_save), () -> saveAttachment(m)));
		}

		boolean moderatorDelete = !mine && !m.redacted() && !m.pending()
				&& ru.rezvorck.valence.matrix.model.PowerLevels.canRedact(roomLevels, roomCreator, selfUserId, m.event.sender);
		if (mine || moderatorDelete) {
			items.add(new Menus.Item(R.drawable.ic_delete, getString(R.string.message_menu_delete), () -> confirmDelete(m)));
		}
		if (canPin && !m.pending() && m.event.stateKey == null && m.event.eventId != null && !m.event.eventId.startsWith("~")) {
			items.add(new Menus.Item(R.drawable.ic_pin, getString(pinned.contains(m.event.eventId) ? R.string.message_menu_unpin : R.string.message_menu_pin), () -> togglePin(m)));
		}

		int margin = Screens.dp(this, 8);
		int screenWidth = getResources().getDisplayMetrics().widthPixels;
		int available = screenWidth - 2 * margin;
		android.widget.HorizontalScrollView stripScroll = null;
		int stripWidth = 0;
		int stripHeight = 0;
		if (reactable) {
			View reactions = reactionStrip(m);
			reactions.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
			stripWidth = reactions.getMeasuredWidth();
			stripHeight = reactions.getMeasuredHeight();
			stripScroll = new android.widget.HorizontalScrollView(this);
			stripScroll.setHorizontalScrollBarEnabled(false);
			stripScroll.setBackground(getResources().getDrawable(R.drawable.bg_popup));
			stripScroll.setClipToOutline(true);
			stripScroll.addView(reactions, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		View rows = Menus.rows(this, items, this::dismissPopup);
		rows.measure(View.MeasureSpec.makeMeasureSpec(available, View.MeasureSpec.AT_MOST), View.MeasureSpec.UNSPECIFIED);

		int cardWidth = Math.min(rows.getMeasuredWidth(), available);
		int width = cardWidth;
		if (stripScroll != null) {
			stripWidth = Math.min(stripWidth, cardWidth);
		}

		LinearLayout content = new LinearLayout(this);
		content.setOrientation(LinearLayout.VERTICAL);

		content.setGravity(m.mine ? Gravity.END : Gravity.START);
		int above = stripScroll == null ? 0 : Screens.dp(this, 6);
		if (stripScroll != null) {
			content.addView(stripScroll, new LinearLayout.LayoutParams(stripWidth, stripHeight));
		}
		View gap = new View(this);
		content.addView(gap, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, above));
		LinearLayout menuBox = new LinearLayout(this);
		menuBox.setBackground(getResources().getDrawable(R.drawable.bg_popup));
		menuBox.addView(rows, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		content.addView(menuBox, new LinearLayout.LayoutParams(cardWidth, ViewGroup.LayoutParams.WRAP_CONTENT));
		content.setPadding(0, 0, 0, Screens.dp(this, 8));

		content.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
		int height = content.getMeasuredHeight();
		int[] location = new int[2];
		bubble.getLocationOnScreen(location);

		int edge = m.mine ? location[0] + bubble.getWidth() - width : location[0];
		int x = Math.max(margin, Math.min(edge, screenWidth - width - margin));
		int y = location[1] - above - stripHeight;
		y = Math.max(Screens.dp(this, 40), y);
		popupEventId = eventId;
		popup = Menus.window(content, () -> {
			popup = null;
			popupClosedEventId = popupEventId;
			popupClosedAt = android.os.SystemClock.uptimeMillis();
			popupEventId = null;
			adapter.setSelected(null);
		});
		popup.setWidth(width);
		popup.setHeight(height);
		popup.showAtLocation(getWindow().getDecorView(), Gravity.NO_GRAVITY, x, y);
	}

	private View reactionStrip(TimelineRows.Message m) {
		LinearLayout strip = new LinearLayout(this);
		strip.setOrientation(LinearLayout.HORIZONTAL);
		strip.setGravity(Gravity.CENTER);
		strip.setPadding(Screens.dp(this, 10), Screens.dp(this, 6), Screens.dp(this, 10), Screens.dp(this, 6));
		for (String key : QUICK_REACTIONS) {
			TextView emoji = new TextView(this);
			emoji.setText(key);
			emoji.setTextSize(26);
			emoji.setTextColor(0xFF000000);
			int pad = Screens.dp(this, 5);
			emoji.setPadding(pad, 0, pad, 0);
			emoji.setBackgroundResource(Screens.selectableBorderless(this));
			emoji.setOnClickListener(view -> {
				dismissPopup();
				toggleReaction(m.event.eventId, m.reactions, key);
			});
			strip.addView(emoji);
		}
		return strip;
	}

	private void dismissPopup() {
		if (popup != null) {
			popup.dismiss();
		}
	}

	private void startReply(TimelineRows.Message m) {
		replyTo = m;
		editOf = null;
		showComposeHint(getString(R.string.composer_replying, m.senderName));
	}

	private void startEdit(TimelineRows.Message m) {
		editOf = m;
		replyTo = null;
		if (m.captionable()) {
			Logger.i(TAG, "an edit of the caption of " + m.event.eventId + " begins: " + (m.caption == null ? 0 : m.caption.length()) + " chars");
			input.setText(m.caption == null ? "" : m.caption);
			input.setSelection(input.length());
			showComposeHint(getString(R.string.composer_editing_caption));
			return;
		}
		Logger.i(TAG, "an edit of " + m.event.eventId + " begins: " + m.body.length() + " chars | formatted=" + (m.formattedBody == null ? "-" : "html") + (m.edited ? " | edited before" : ""));
		input.setText(m.body);
		input.setSelection(input.length());
		showComposeHint(getString(R.string.composer_editing));
	}

	private void copyText(TimelineRows.Message m) {
		ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
		clipboard.setPrimaryClip(ClipData.newPlainText("message", m.body));
		Logger.i(TAG, "copied " + m.body.length() + " chars of " + m.event.eventId);
		toast(getString(R.string.message_copied));
	}

	private void confirmDelete(TimelineRows.Message m) {
		new android.app.AlertDialog.Builder(this)
				.setMessage(R.string.message_delete_confirm)
				.setPositiveButton(R.string.message_menu_delete, (dialog, which) -> redact(m.event.eventId, null))
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void showRoomMenu() {
		RoomEntity current = room;
		if (current == null) {
			return;
		}
		List<Menus.Item> items = new ArrayList<>();
		if ("join".equals(current.membership)) {
			items.add(new Menus.Item(R.drawable.ic_videocam, getString(R.string.room_action_video_call), () -> ru.rezvorck.valence.call.Calls.start(this, container(), current.roomId, current.isDm(), true)));
			items.add(new Menus.Item(R.drawable.ic_call, getString(R.string.room_action_voice_call), () -> ru.rezvorck.valence.call.Calls.start(this, container(), current.roomId, current.isDm(), false)));

			items.add(new Menus.Item(R.drawable.ic_search, getString(R.string.room_action_search), this::openSearch));
		}
		items.add(new Menus.Item(R.drawable.ic_star, getString(current.isFavorite ? R.string.room_action_unfavourite : R.string.room_action_favourite),
				() -> setTag(current, RoomApi.TAG_FAVOURITE, !current.isFavorite)));

		items.add(new Menus.Item(R.drawable.ic_notifications, getString(R.string.room_action_notifications), () -> ru.rezvorck.valence.ui.RoomNotifications.pick(this, container(), current)));
		items.add(new Menus.Item(R.drawable.ic_logout, getString(R.string.room_action_leave), () -> confirmLeave(current)));
		Menus.dropdown(this, toolbar, items);
	}

	private void setTag(RoomEntity target, String tag, boolean enabled) {
		if (roomApi == null || selfUserId == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				JsonObject tags = container.executors().db.submit(() -> {
					RoomAccountDataEntity stored = container.database().roomAccountData().get(target.roomId, "m.tag");
					try {
						return stored == null ? Json.object() : Json.parse(stored.content).asObject().objectOr("tags", Json.object());
					} catch (JsonParseException e) {
						return Json.object();
					}
				}).get();
				JsonObject updated = Json.object();
				for (String key : tags.keys()) {
					if (!key.equals(tag)) {
						updated.put(key, tags.get(key));
					}
				}
				if (enabled) {
					updated.put(tag, Json.object().put("order", "0.5"));
				}
				roomApi.setTags(selfUserId, target.roomId, updated);
			} catch (Exception e) {
				Logger.w(TAG, "tag update failed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void acceptInvite() {
		if (roomApi == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				roomApi.join(roomId);
				Logger.i(TAG, "invitation accepted: " + roomId);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the invitation could not be accepted", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void declineInvite() {
		if (roomApi == null) {
			return;
		}
		AppContainer container = container();
		container.executors().network.execute(() -> {
			try {
				roomApi.leave(roomId);
				roomApi.forget(roomId);
				Logger.i(TAG, "invitation declined: " + roomId);
				left = true;
				container.executors().postToMain(this::finish);
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the invitation could not be declined", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	private void confirmLeave(RoomEntity target) {
		String title = roomTitleInfo != null ? roomTitleInfo.name() : target.name != null ? target.name : target.roomId;

		int colon = selfUserId == null ? -1 : selfUserId.indexOf(':');
		String domain = colon < 0 ? "" : selfUserId.substring(colon + 1);
		boolean address = target.joinedCount <= 1 && target.canonicalAlias != null && target.canonicalAlias.endsWith(":" + domain);
		String question = getString(R.string.leave_confirm, title) + (address ? "\n\n" + getString(R.string.leave_confirm_address, target.canonicalAlias) : "");
		new android.app.AlertDialog.Builder(this)
				.setMessage(question)
				.setPositiveButton(R.string.room_action_leave, (dialog, which) -> {
					if (roomApi == null) {
						return;
					}
					AppContainer container = container();
					container.executors().network.execute(() -> {
						try {
							if (address) {
								try {
									roomApi.deleteAlias(target.canonicalAlias);
									Logger.i(TAG, "the address " + target.canonicalAlias + " is removed: the room is left alone");
								} catch (IOException | RuntimeException e) {
									Logger.w(TAG, "the address could not be removed", e);
								}
							}
							roomApi.leave(target.roomId);
							left = true;
							container.executors().postToMain(RoomActivity.this::finish);
						} catch (IOException | RuntimeException e) {
							Logger.w(TAG, "leave failed", e);
							container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
						}
					});
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void showComposeHint(String hint) {
		composeHint.setText(hint);
		ru.rezvorck.valence.ui.Motion.show(findViewById(R.id.compose_hint_row), true);

		input.runWhenFocused(this::showKeyboard);
	}

	private final java.util.Set<String> pendingReactions = new java.util.HashSet<>();

	private void toggleReaction(String eventId, Map<String, TimelineRows.Reaction> reactions, String key) {
		Map<String, TimelineRows.Reaction> current = adapter.reactionsOf(eventId);
		if (current != null) {
			reactions = current;
		}
		TimelineRows.Reaction reaction = reactions.get(key);
		Logger.i(TAG, "a reaction " + key + " on " + eventId + ": " + (reaction == null ? "none yet" : "count=" + reaction.count + ", mine=" + reaction.mine + ", id=" + reaction.myEventId));
		if (reaction != null && reaction.mine && reaction.myEventId != null) {
			if (reaction.myEventId.startsWith("~")) {
				return;
			}
			redact(reaction.myEventId, null);
			return;
		}
		String pending = eventId + " " + key;
		if (!pendingReactions.add(pending)) {
			return;
		}
		list.postDelayed(() -> pendingReactions.remove(pending), 3000);

		JsonObject relates = Json.object().put("rel_type", "m.annotation").put("event_id", eventId).put("key", key);
		outbox.enqueue(roomId, "m.reaction", Json.object().put("m.relates_to", relates), selfUserId);
	}

	private final java.util.Set<String> redacting = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

	private void redact(String eventId, String reason) {
		RoomApi api = roomApi;
		if (api == null || !redacting.add(eventId)) {
			return;
		}
		AppContainer dependencies = container;
		dependencies.executors().db.execute(() -> {
			dependencies.database().events().markRedacted(roomId, eventId);
			dependencies.db().touch("events");
		});
		dependencies.executors().network.execute(() -> {
			try {
				api.redact(roomId, eventId, UUID.randomUUID().toString(), reason);
				Logger.i(TAG, "the event " + eventId + " is redacted on the server");
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "redaction failed: the event is read anew", e);
				restore(api, eventId);
				dependencies.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			} finally {
				redacting.remove(eventId);
			}
		});
	}

	private void restore(RoomApi api, String eventId) {
		AppContainer dependencies = container;
		try {
			JsonObject json = api.event(roomId, eventId);
			if (json.stringOr("event_id", null) == null) {
				return;
			}
			EventEntity event = EventEntity.stored(roomId, json, 0);
			event.waitForDecryption();
			dependencies.executors().db.execute(() -> {
				EventEntity known = dependencies.database().events().get(roomId, eventId);
				if (known == null) {
					return;
				}
				event.serverOrder = known.serverOrder;
				dependencies.database().events().insertAll(java.util.Collections.singletonList(event));
				dependencies.db().touch("events");
			});
			dependencies.cryptoSync().decryptPending();
		} catch (IOException | RuntimeException e) {
			Logger.w(TAG, "the redacted event could not be read back", e);
		}
	}

	@Override
	public void onReactionClick(EventEntity target, Map<String, TimelineRows.Reaction> reactions, TimelineRows.Reaction reaction) {
		toggleReaction(target.eventId, reactions, reaction.key);
	}

	@Override
	public void onReplyClick(TimelineRows.Message message) {
		jumpTo(message.replyEventId);
	}

	public void onRetry(TimelineRows.Message message) {
		if (message.event.transactionId != null) {
			outbox.retry(message.event.transactionId);
		}
	}

	public String roomId() {
		return roomId;
	}

	public boolean direct() {
		return room != null && room.isDm();
	}

	@Override
	public void onCallClick(TimelineRows.Call call) {
		ru.rezvorck.valence.call.Calls.start(this, container(), call.event.roomId, room != null && room.isDm(), call.video);
	}

	@Override
	public void onImageClick(TimelineRows.Message message) {
		if (message.url == null && message.localPath != null) {
			startActivity(ImageViewerActivity.local(this, message.localPath, message.fileName));
			return;
		}
		if (message.url == null) {
			return;
		}

		if (!ru.rezvorck.valence.app.Settings.autoLoadsMedia(this) && adapter.allowMedia(message.event.eventId)) {
			return;
		}
		if (message.sticker) {
			openStickerPack(message);
			return;
		}
		startActivity(ImageViewerActivity.intent(this, message.url, message.file, message.fileName));
	}

	@Override
	public void onFileClick(TimelineRows.Message message) {
		if (message.url == null && message.localPath != null) {
			openLocal(new File(message.localPath), message.fileName == null ? "file" : message.fileName);
			return;
		}
		if (message.url != null && message.event.eventId != null) {
			adapter.allowMedia(message.event.eventId);
		}
		openMedia(message, message.fileName == null ? "file" : message.fileName);
	}

	private void openLocal(File target, String name) {
		Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", target);
		String type = getContentResolver().getType(uri);
		Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type == null ? "*/*" : type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
		try {
			startActivity(intent);
		} catch (ActivityNotFoundException e) {
			toast(getString(R.string.file_open_failed));
		}
	}

	private void saveAttachment(TimelineRows.Message m) {
		ApiClient api = container.api();
		if (api == null || m.url == null) {
			return;
		}
		ru.rezvorck.valence.media.Downloads.Kind kind = ru.rezvorck.valence.media.Downloads.kindOf(m.mimeType != null ? m.mimeType : m.msgtype, m.fileName);
		String name = m.fileName == null || m.fileName.isBlank() ? kind.name().toLowerCase(java.util.Locale.ROOT) : m.fileName.replaceAll("[/\\\\]", "_");
		if (!name.matches(".*\\.[A-Za-z0-9]{1,5}")) {
			name += extensionOf(m.mimeType != null ? m.mimeType : m.msgtype);
		}
		File folder = ru.rezvorck.valence.media.Downloads.folder(this, kind);
		File target = new File(folder, name);
		if (target.exists()) {
			target = new File(folder, System.currentTimeMillis() + "-" + name);
		}
		File out = target;
		container.executors().io.execute(() -> {
			boolean ok = m.file != null ? headerImages.decryptTo(m.file, out)
					: api.download(MediaApi.downloadPath(m.url, true), out) || api.download(MediaApi.downloadPath(m.url, false), out);
			container.executors().postToMain(() -> {
				if (!ok) {
					out.delete();
					toast(getString(R.string.file_open_failed));
					return;
				}
				Logger.i(TAG, "an attachment is saved as " + kind.name().toLowerCase(java.util.Locale.ROOT));
				toast(getString(R.string.message_saved, out.getParentFile().getName()));
			});
		});
	}

	private static String extensionOf(String mime) {
		if (mime == null) {
			return "";
		}
		int slash = mime.indexOf('/');
		if (slash < 0 || slash == mime.length() - 1) {
			return "";
		}
		String sub = mime.substring(slash + 1);
		int parameter = sub.indexOf(';');
		if (parameter >= 0) {
			sub = sub.substring(0, parameter);
		}
		sub = sub.trim().toLowerCase(java.util.Locale.ROOT);
		if (sub.startsWith("x-")) {
			sub = sub.substring(2);
		}
		if (sub.startsWith("vnd.")) {
			sub = sub.substring(4);
		}
		int end = 0;
		while (end < sub.length() && Character.isLetterOrDigit(sub.charAt(end))) {
			end++;
		}
		if (end == 0) {
			return "";
		}
		return "." + ("jpeg".equals(sub.substring(0, end)) ? "jpg" : sub.substring(0, end));
	}

	private File sharedDirectory() {
		return ru.rezvorck.valence.media.Downloads.outgoing(this);
	}

	private void translateMessage(TimelineRows.Message m) {
		String text = ru.rezvorck.valence.markdown.MarkdownSpans.render(this, m.body == null ? "" : m.body, m.formattedBody, m.formattedBody == null ? null : m.format).toString().trim();
		if (text.isEmpty() || m.event.eventId == null) {
			toast(getString(R.string.translate_nothing));
			return;
		}
		ru.rezvorck.valence.translate.Translate.translate(this, text, new ru.rezvorck.valence.translate.Engine.Callback() {
			@Override
			public void downloading() {
				toast(getString(R.string.translate_downloading));
			}

			@Override
			public void done(String translated, String languageName) {
				if (destroyed) {
					return;
				}
				adapter.showTranslation(m.event.eventId, translated, languageName);
			}

			@Override
			public void failed(String reason) {
				if (destroyed) {
					return;
				}
				toast(getString(switch (reason) {
					case ru.rezvorck.valence.translate.Engine.SAME_LANGUAGE -> R.string.translate_same;
					case ru.rezvorck.valence.translate.Engine.UNSUPPORTED -> R.string.translate_unsupported;
					case ru.rezvorck.valence.translate.Engine.DOWNLOAD_FAILED -> R.string.translate_download_failed;
					case ru.rezvorck.valence.translate.Engine.UNIDENTIFIED -> R.string.translate_unidentified;
					case ru.rezvorck.valence.translate.Translate.NOT_READY -> R.string.translate_not_ready;
					default -> R.string.translate_failed;
				}));
			}
		});
	}

	private static void withFormatting(JsonObject content, java.util.Set<String> mentioned, boolean room) {
		String body = content.stringOr("body", "");
		boolean mentions = !mentioned.isEmpty() || room;
		if (MarkdownHtml.formatted(body) || mentions) {
			String html = MarkdownHtml.toHtml(body);
			if (mentions) {
				html = ru.rezvorck.valence.matrix.model.Mentions.link(html, mentioned, room);
			}
			content.put("format", MarkdownHtml.FORMAT).put("formatted_body", html);
		}
	}

	@Override
	public void onPollEnd(TimelineRows.Poll poll) {
		new android.app.AlertDialog.Builder(this)
				.setMessage(R.string.poll_end_confirm)
				.setPositiveButton(R.string.poll_end, (dialog, which) -> {
					boolean unstable = poll.event.type != null && poll.event.type.startsWith("org.matrix.msc3381.");
					String type = unstable ? "org.matrix.msc3381.poll.end" : "m.poll.end";

					JsonObject content = Json.object().put(type, Json.object())
							.put(unstable ? "org.matrix.msc1767.text" : "m.text", getString(R.string.poll_end_text))
							.put("m.relates_to", Json.object().put("rel_type", "m.reference").put("event_id", poll.event.eventId));
					outbox.enqueue(roomId, type, content, selfUserId);
					Logger.i(TAG, "the poll " + poll.event.eventId + " is ended");
				})
				.setNegativeButton(android.R.string.cancel, null)
				.show();
	}

	private void togglePin(TimelineRows.Message m) {
		if (roomApi == null) {
			return;
		}
		AppContainer container = container();
		String id = m.event.eventId;
		boolean unpin = pinned.contains(id);
		container.executors().network.execute(() -> {
			try {
				List<String> list = new ArrayList<>(roomApi.pinned(roomId));
				list.remove(id);
				if (!unpin) {
				list.add(id);
				}
				roomApi.setPinned(roomId, list);
				pinned = new java.util.LinkedHashSet<>(list);
				Logger.i(TAG, (unpin ? "unpinned: " : "pinned: ") + id);
				showPinned(container);
				container.executors().postToMain(() -> toast(getString(unpin ? R.string.unpinned_done : R.string.pinned_done)));
			} catch (IOException | RuntimeException e) {
				Logger.w(TAG, "the pinned messages could not be changed", e);
				container.executors().postToMain(() -> toast(getString(R.string.room_request_failed, e.getMessage())));
			}
		});
	}

	@Override
	public void onMentionClick(String userId) {
		openProfile(userId);
	}

	@Override
	public void onSenderClick(String userId) {
		openProfile(userId);
	}

	private void openProfile(String userId) {
		ru.rezvorck.valence.ui.security.UserProfileActivity.open(this, userId);
	}

	@Override
	public void onLocationClick(String geoUri) {
		if (geoUri == null || geoUri.isEmpty()) {
			return;
		}
		try {
			startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(geoUri)));
		} catch (android.content.ActivityNotFoundException e) {
			android.widget.Toast.makeText(this, R.string.location_open_failed, android.widget.Toast.LENGTH_SHORT).show();
		}
	}

	@Override
	public void onPollVote(TimelineRows.Poll poll, String answerId) {
		if (roomId == null) {
			return;
		}

		java.util.List<String> chosen = new java.util.ArrayList<>();
		if (poll.maxSelections > 1) {
			chosen.addAll(poll.myVotes);
			if (chosen.contains(answerId)) {
				chosen.remove(answerId);
			} else {
				if (chosen.size() >= poll.maxSelections) {
					android.widget.Toast.makeText(this, getString(R.string.poll_max_reached, poll.maxSelections), android.widget.Toast.LENGTH_SHORT).show();
					return;
				}
				chosen.add(answerId);
			}
		}
		if (chosen.isEmpty()) {
			chosen.add(answerId);
		}
		ru.rezvorck.valence.json.JsonArray answers = Json.array();
		for (String id : chosen) {
			answers.add(id);
		}

		boolean unstable = poll.event.type != null && poll.event.type.startsWith("org.matrix.msc3381.");
		String type = unstable ? "org.matrix.msc3381.poll.response" : "m.poll.response";
		JsonObject content = Json.object().put(type, Json.object().put("answers", answers))
				.put("m.relates_to", Json.object().put("rel_type", "m.reference").put("event_id", poll.event.eventId));
		outbox.enqueue(roomId, type, content, selfUserId);
	}

	private void openMedia(TimelineRows.Message message, String name) {
		String mxc = message.url;
		ApiClient api = container.api();
		if (api == null || mxc == null) {
			return;
		}
		ru.rezvorck.valence.media.Downloads.Kind kind = ru.rezvorck.valence.media.Downloads.kindOf(message.mimeType, name);
		File target = new File(ru.rezvorck.valence.media.Downloads.folder(this, kind), System.currentTimeMillis() + "-" + (name == null ? "file" : name.replaceAll("[/\\\\]", "_")));
		container.executors().io.execute(() -> {
			boolean ok = message.file != null ? headerImages.decryptTo(message.file, target)
					: api.download(MediaApi.downloadPath(mxc, true), target) || api.download(MediaApi.downloadPath(mxc, false), target);
			container.executors().postToMain(() -> {
				if (!ok) {
					toast(getString(R.string.file_open_failed));
					return;
				}
				Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".files", target);
				String type = getContentResolver().getType(uri);
				Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, type == null ? "*/*" : type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
				try {
					startActivity(intent);
				} catch (ActivityNotFoundException e) {
					toast(getString(R.string.file_open_failed));
				}
			});
		});
	}

	public static String dayLabel(Context context, long ts) {
		ZonedDateTime day = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault());
		ZonedDateTime today = ZonedDateTime.now(ZoneId.systemDefault());
		if (day.toLocalDate().equals(today.toLocalDate())) {
			return context.getString(R.string.message_today);
		}
		if (day.toLocalDate().equals(today.minusDays(1).toLocalDate())) {
			return context.getString(R.string.message_yesterday);
		}
		return day.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault()));
	}
}
