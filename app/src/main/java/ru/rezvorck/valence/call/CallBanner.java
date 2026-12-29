package ru.rezvorck.valence.call;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.app.ValenceApp;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.data.UserEntity;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.room.RoomActivity;
import ru.rezvorck.valence.ui.shared.AvatarView;
import ru.rezvorck.valence.util.Logger;

public final class CallBanner {
	private static final String TAG = "Call";

	private static final int PAGE = 1, ROOM = 2, RINGING = 3;

	private static View banner;
	private static int kind;
	private static String ongoing;
	private static Calls.Ringing shown;
	private static TextView timer;
	private static int seconds;
	private static boolean checking;
	private static String hidden;
	private static float downX, downY, lastX;
	private static boolean dragging;
	private static final Handler MAIN = new Handler(Looper.getMainLooper());
	private static Runnable tick;

	private CallBanner() {}

	public static void show(Activity activity, Calls.Ringing call) {
		dismiss();
		Context context = activity;
		AppContainer container = ValenceApp.container(context);
		LinearLayout card = new LinearLayout(context);
		card.setOrientation(LinearLayout.HORIZONTAL);
		card.setGravity(Gravity.CENTER_VERTICAL);
		int pad = Screens.dp(context, 12);
		card.setPadding(pad, pad, pad, pad);
		card.setBackground(ripple(context, 0));
		card.setElevation(Screens.dp(context, 6));
		card.setClipToOutline(true);

		AvatarView avatar = new AvatarView(context, null);
		String who = call.sender();
		avatar.bind(new ImageLoader(context, container.executors(), container.api()), null, who);
		card.addView(avatar, new LinearLayout.LayoutParams(Screens.dp(context, 48), Screens.dp(context, 48)));

		LinearLayout words = new LinearLayout(context);
		words.setOrientation(LinearLayout.VERTICAL);
		TextView title = new TextView(context);
		title.setText(call.video() ? R.string.call_incoming_video : R.string.call_incoming);
		title.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		title.setTextColor(Screens.textColorSecondary(context));
		title.setSingleLine(true);
		title.setEllipsize(android.text.TextUtils.TruncateAt.END);
		words.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		TextView name = new TextView(context);
		name.setText(who);
		name.setTextAppearance(android.R.style.TextAppearance_Material_Subhead);
		name.setTextColor(Screens.textColorPrimary(context));
		name.setSingleLine(true);
		name.setEllipsize(android.text.TextUtils.TruncateAt.END);
		words.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		wordsParams.setMarginStart(Screens.dp(context, 12));
		card.addView(words, wordsParams);

		ImageView decline = button(context, R.drawable.ic_call_end, R.drawable.bg_call_decline, R.string.call_decline_action);
		decline.setOnClickListener(view -> {
			Logger.i(TAG, "declined from the banner");
			Calls.decline(activity, call);
			dismiss();
		});
		card.addView(decline);
		ImageView answer = button(context, R.drawable.ic_call, R.drawable.bg_call_answer, R.string.call_answer);
		LinearLayout.LayoutParams answerParams = new LinearLayout.LayoutParams(Screens.dp(context, 56), Screens.dp(context, 56));
		answerParams.setMarginStart(Screens.dp(context, 12));
		answer.setOnClickListener(view -> {
			Logger.i(TAG, "answered from the banner");
			Calls.answer(activity, call, call.video());
			dismiss();
		});
		card.addView(answer, answerParams);

		card.setOnClickListener(view -> activity.startActivity(new Intent(activity, IncomingCallActivity.class)
				.putExtra(IncomingCallActivity.EXTRA_ROOM, call.roomId())));

		container.executors().db.execute(() -> {
			String display = who;
			String picture = null;
			try {
				UserEntity user = container.database().users().get(call.sender());
				RoomEntity room = container.database().rooms().get(call.roomId());
				if (user != null && user.displayName != null && !user.displayName.isEmpty()) {
					display = user.displayName;
				} else if (room != null && room.name != null && !room.name.isEmpty()) {
					display = room.name;
				}
				picture = room != null && room.avatarUrl != null ? room.avatarUrl : user == null ? null : user.avatarUrl;
			} catch (RuntimeException e) {
			}
			String shownName = display;
			String shownPicture = picture;
			container.executors().postToMain(() -> {
				if (banner != card) {
					return;
				}
				name.setText(shownName);
				avatar.bind(new ImageLoader(context, container.executors(), container.api()), shownPicture, shownName);
			});
		});

		place(activity, card);
		kind = RINGING;
		hidden = null;
		shown = call;
		Logger.i(TAG, "the banner of the incoming call is shown over " + activity.getClass().getSimpleName());
	}

	public static void showOngoing(Activity activity, String roomId, boolean join) {
		dismiss();
		Context context = activity;
		AppContainer container = ValenceApp.container(context);
		LinearLayout card = new LinearLayout(context);
		card.setOrientation(LinearLayout.HORIZONTAL);
		card.setGravity(Gravity.CENTER_VERTICAL);
		int pad = Screens.dp(context, 10);
		card.setPadding(pad, pad, pad, pad);
		card.setBackground(ripple(context, Screens.accentColor(context)));
		card.setElevation(Screens.dp(context, 6));
		card.setClipToOutline(true);

		AvatarView avatar = new AvatarView(context, null);
		card.addView(avatar, new LinearLayout.LayoutParams(Screens.dp(context, 40), Screens.dp(context, 40)));

		LinearLayout words = new LinearLayout(context);
		words.setOrientation(LinearLayout.VERTICAL);
		TextView title = new TextView(context);
		title.setText(R.string.call_return);
		title.setTextAppearance(android.R.style.TextAppearance_Material_Small);
		title.setTextColor(0xB3FFFFFF);
		title.setSingleLine(true);
		words.addView(title, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		TextView name = new TextView(context);
		name.setTextAppearance(android.R.style.TextAppearance_Material_Subhead);
		name.setTextColor(0xFFFFFFFF);
		name.setSingleLine(true);
		name.setEllipsize(android.text.TextUtils.TruncateAt.END);
		words.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		LinearLayout.LayoutParams wordsParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
		wordsParams.setMarginStart(Screens.dp(context, 10));
		card.addView(words, wordsParams);

		TextView clock = new TextView(context);
		clock.setTextAppearance(android.R.style.TextAppearance_Material_Subhead);
		clock.setTextColor(0xFFFFFFFF);
		clock.setSingleLine(true);
		LinearLayout.LayoutParams clockParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		clockParams.setMarginStart(Screens.dp(context, 10));
		if (join) {
			clock.setVisibility(View.GONE);
		}
		card.addView(clock, clockParams);

		FrameLayout icon = new FrameLayout(context);
		icon.setBackgroundResource(R.drawable.bg_icon_circle);
		ImageView phone = new ImageView(context);
		phone.setImageResource(R.drawable.ic_call);
		phone.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
		icon.addView(phone, new FrameLayout.LayoutParams(Screens.dp(context, 20), Screens.dp(context, 20), Gravity.CENTER));
		icon.setContentDescription(context.getString(R.string.call_return));
		LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(Screens.dp(context, 40), Screens.dp(context, 40));
		iconParams.setMarginStart(Screens.dp(context, 10));
		card.addView(icon, iconParams);

		ImageView end = new ImageView(context);
		end.setImageResource(R.drawable.ic_call_end);
		end.setImageTintList(ColorStateList.valueOf(0xFFFFFFFF));
		end.setBackgroundResource(R.drawable.bg_call_decline);
		end.setContentDescription(context.getString(R.string.call_decline_action));
		LinearLayout.LayoutParams endParams = new LinearLayout.LayoutParams(Screens.dp(context, 44), Screens.dp(context, 44));
		endParams.setMarginStart(Screens.dp(context, 8));
		end.setPadding(Screens.dp(context, 13), Screens.dp(context, 13), Screens.dp(context, 13), Screens.dp(context, 13));
		end.setClickable(true);
		end.setFocusable(true);
		end.setOnClickListener(view -> {
			Logger.i(TAG, join ? "the call in the room is ended from the banner" : "our call is ended from the banner");
			hidden = keyOf(join ? ROOM : PAGE, roomId);
			if (join) {
				Calls.endFromBanner(activity, roomId);
			} else {
				activity.startActivity(new Intent(activity, CallActivity.class).putExtra(CallActivity.EXTRA_ROOM, roomId)
						.putExtra(CallActivity.EXTRA_HANGUP, true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
			}
			dismiss();
		});
		card.addView(end, endParams);

		card.setOnClickListener(view -> {
			Logger.i(TAG, join ? "the call in the room is joined from the banner" : "returned to the call from the banner");
			if (join) {
				Calls.start(activity, container, roomId, true, true);
			} else {
				activity.startActivity(new Intent(activity, CallActivity.class).putExtra(CallActivity.EXTRA_ROOM, roomId)
						.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
			}
		});
		swipable(activity, card, join ? ROOM : PAGE, roomId);

		container.executors().db.execute(() -> {
			String shownName = roomId;
			String shownPicture = null;
			try {
				RoomEntity room = container.database().rooms().get(roomId);
				if (room != null) {
					ru.rezvorck.valence.data.Session session = container.sessions().get();
					RoomPreview.Title info = RoomPreview.title(room, container.database().roomMembers().ofRoom(roomId), session == null ? null : session.userId());
					shownName = info.name();
					shownPicture = info.avatarUrl();
				}
			} catch (RuntimeException e) {
			}
			String n = shownName;
			String p = shownPicture;
			container.executors().postToMain(() -> {
				if (banner != card) {
					return;
				}
				name.setText(n);
				avatar.bind(new ImageLoader(context, container.executors(), container.api()), p, n);
			});
		});

		place(activity, card);
		kind = join ? ROOM : PAGE;
		ongoing = roomId;
		timer = clock;
		seconds = 0;
		tick = new Runnable() {
			@Override
			public void run() {
				if (banner != card) {
					return;
				}
				seconds++;
				if (!join) {
					long elapsed = Math.max(0, android.os.SystemClock.elapsedRealtime() - Calls.pageOpenedAt()) / 1000;
					timer.setText(elapsed / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", elapsed % 60));
				} else if (seconds % 15 == 0) {
					check(activity, roomId, true);
				}
				MAIN.postDelayed(this, 1000);
			}
		};
		MAIN.post(tick);
		Logger.i(TAG, (join ? "the banner of the call in the room is shown over " : "the banner of the ongoing call is shown over ") + activity.getClass().getSimpleName());
	}

	private static String keyOf(int ofKind, String roomId) {
		return ofKind + ":" + roomId;
	}

	private static void swipable(Activity activity, View card, int ofKind, String roomId) {
		card.setOnTouchListener((view, event) -> {
			switch (event.getActionMasked()) {
				case android.view.MotionEvent.ACTION_DOWN -> {
					downX = event.getRawX();
					downY = event.getRawY();
					lastX = 0;
					dragging = false;
					return false;
				}
				case android.view.MotionEvent.ACTION_MOVE -> {
					float dx = event.getRawX() - downX;
					float dy = event.getRawY() - downY;
					if (!dragging && Math.abs(dx) > Screens.dp(activity, 12) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
						dragging = true;
						view.getParent().requestDisallowInterceptTouchEvent(true);
					}
					if (dragging) {
						view.setTranslationX(dx);
						view.setAlpha(Math.max(0.2f, 1f - Math.abs(dx) / view.getWidth()));
						lastX = dx;
					}
					return dragging;
				}
				case android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
					if (!dragging) {
						return false;
					}
					if (Math.abs(lastX) > view.getWidth() / 3f) {
						hidden = keyOf(ofKind, roomId);
						Logger.i(TAG, "the banner is swiped away");
						view.animate().alpha(0f).translationX(lastX > 0 ? view.getWidth() : -view.getWidth()).setDuration(180).withEndAction(CallBanner::dismiss).start();
					} else {
						view.animate().alpha(1f).translationX(0f).setDuration(150).start();
					}
					dragging = false;
					return true;
				}
				default -> {
					return false;
				}
			}
		});
	}

	private static void place(Activity activity, View card) {
		ViewGroup root = activity.findViewById(android.R.id.content);
		if (!(root instanceof FrameLayout frame)) {
			return;
		}
		Context context = activity;
		FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
		params.setMargins(Screens.dp(context, 8), statusBar(context) + Screens.dp(context, 8), Screens.dp(context, 8), 0);
		frame.addView(card, params);
		banner = card;
		card.setAlpha(0f);
		card.setTranslationY(-Screens.dp(context, 32));
		card.animate().alpha(1f).translationY(0f).setDuration(220).start();
	}

	public static void dismiss() {
		View card = banner;
		if (card == null) {
			return;
		}
		banner = null;
		shown = null;
		ongoing = null;
		timer = null;
		kind = 0;
		if (tick != null) {
			MAIN.removeCallbacks(tick);
			tick = null;
		}
		if (card.getParent() instanceof ViewGroup parent) {
			parent.removeView(card);
		}
	}

	@Nullable
	public static Calls.Ringing shown() {
		return shown;
	}

	public static void sync(Activity activity) {
		if (activity instanceof CallActivity || activity instanceof IncomingCallActivity) {
			dismiss();
			return;
		}
		String current = Calls.openRoom();
		if (current != null) {
			if (!keyOf(PAGE, current).equals(hidden) && (banner == null || kind != PAGE || !current.equals(ongoing) || banner.getContext() != activity)) {
				showOngoing(activity, current, false);
			}
			return;
		}
		if (kind == PAGE) {
			dismiss();
			hidden = null;
		}
		Calls.Ringing call = Calls.ringing();
		if (call != null) {
			if (banner == null || kind != RINGING || banner.getContext() != activity || (shown != null && !shown.eventId().equals(call.eventId()))) {
				show(activity, call);
			}
			return;
		}
		if (kind == RINGING) {
			dismiss();
		}
		if (activity instanceof RoomActivity) {
			String room = ((RoomActivity) activity).roomId();
			if (room != null) {
				check(activity, room, false);
				if (banner != null && kind == ROOM && banner.getContext() == activity) {
					return;
				}
			}
		}
		if (banner != null && banner.getContext() == activity) {
			dismiss();
		}
	}

	private static void check(Activity activity, String roomId, boolean again) {
		if (checking && !again) {
			return;
		}
		checking = true;
		AppContainer container = ValenceApp.container(activity);
		container.executors().db.execute(() -> {
			RoomEntity room = container.database().rooms().get(roomId);
			boolean running = room != null && room.isDm() ? Calls.activeOnDb(container, roomId, true) : Calls.activeOnDb(container, roomId, false);
			container.executors().postToMain(() -> {
				checking = false;
				if (BaseActivity.front() != activity) {
					return;
				}
				if (running && Calls.endedRecently(roomId)) {
					if (banner != null && kind == ROOM && banner.getContext() == activity) {
						dismiss();
					}
					return;
				}
				if (running) {
					if (banner == null && !keyOf(ROOM, roomId).equals(hidden)) {
						showOngoing(activity, roomId, true);
					}
				} else if (banner != null && banner.getContext() == activity && Calls.openRoom() == null && Calls.ringing() == null) {
					Logger.i(TAG, "no call runs in the room: the banner goes");
					dismiss();
					hidden = null;
				}
			});
		});
	}

	private static ImageView button(Context context, int icon, int background, int description) {
		ImageView view = new ImageView(context);
		view.setImageResource(icon);
		view.setImageTintList(ColorStateList.valueOf(0xffffffff));
		view.setBackgroundResource(background);
		view.setContentDescription(context.getString(description));
		view.setLayoutParams(new LinearLayout.LayoutParams(Screens.dp(context, 56), Screens.dp(context, 56)));
		view.setPadding(Screens.dp(context, 16), Screens.dp(context, 16), Screens.dp(context, 16), Screens.dp(context, 16));
		view.setClickable(true);
		view.setFocusable(true);
		return view;
	}

	private static RippleDrawable ripple(Context context, int colour) {
		if (colour == 0) {
			TypedValue value = new TypedValue();
			context.getTheme().resolveAttribute(android.R.attr.colorBackground, value, true);
			colour = value.resourceId != 0 ? context.getColor(value.resourceId) : value.data;
		}
		GradientDrawable surface = new GradientDrawable();
		surface.setCornerRadius(Screens.dp(context, 28));
		surface.setColor(colour);
		GradientDrawable mask = new GradientDrawable();
		mask.setCornerRadius(Screens.dp(context, 28));
		mask.setColor(0xffffffff);
		return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), surface, mask);
	}

	private static int statusBar(Context context) {
		int id = context.getResources().getIdentifier("status_bar_height", "dimen", "android");
		return id == 0 ? Screens.dp(context, 24) : context.getResources().getDimensionPixelSize(id);
	}
}
