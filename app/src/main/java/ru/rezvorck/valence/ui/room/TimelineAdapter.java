package ru.rezvorck.valence.ui.room;

import android.text.style.UnderlineSpan;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import java.util.Collections;
import java.util.List;
import java.util.Map;import java.util.Locale;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.media.AudioPlayer;
import ru.rezvorck.valence.data.EventEntity;
import ru.rezvorck.valence.data.OutboxEntity;
import ru.rezvorck.valence.markdown.MarkdownSpans;
import ru.rezvorck.valence.markdown.PillSpan;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.shared.AvatarView;

public final class TimelineAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
	public interface Listener {
		void onMessageTap(TimelineRows.Message message);

		void onMessageLongClick(TimelineRows.Message message);

		void onReactionClick(EventEntity target, Map<String, TimelineRows.Reaction> reactions, TimelineRows.Reaction reaction);

		void onReplyClick(TimelineRows.Message message);

		void onRetry(TimelineRows.Message message);

		default void onSwipeReply(TimelineRows.Message message) {}

		default void onForwardedClick(TimelineRows.Message message) {}

		void onImageClick(TimelineRows.Message message);

		default void onCallClick(TimelineRows.Call call) {}

		void onFileClick(TimelineRows.Message message);

		void onLocationClick(String geoUri);

		void onMentionClick(String userId);

		default void onSenderClick(String userId) {}

		void onPollEnd(TimelineRows.Poll poll);

		void onThreadClick(TimelineRows.Message root);

		void onPollVote(TimelineRows.Poll poll, String answerId);
	}

	private static final int TYPE_DATE = 0;
	private static final int TYPE_DIVIDER = 1;
	private static final int TYPE_STATE = 2;
	private static final int TYPE_TEXT = 3;
	private static final int TYPE_IMAGE = 4;
	private static final int TYPE_FILE = 5;
	private static final int TYPE_CALL = 6;
	private static final int TYPE_POLL = 7;
	private static final int TYPE_AUDIO = 8;

	private final ImageLoader images;
	private final android.util.LruCache<String, android.graphics.Bitmap> sentCopies = new android.util.LruCache<String, android.graphics.Bitmap>(32 * 1024 * 1024) {
		@Override
		protected int sizeOf(String key, android.graphics.Bitmap value) {
			return value.getByteCount();
		}
	};
	private final Listener listener;

	@Nullable
	private final AudioPlayer player;
	private List<TimelineRows.Row> rows = Collections.emptyList();
	private boolean showSenders = true;

	private final java.util.Set<String> requestedMedia = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

	public record Translation(String text, String language) {}
	private final java.util.Map<String, Translation> translations = new java.util.HashMap<>();

	public void showTranslation(String eventId, String text, String language) {
		translations.put(eventId, new Translation(text, language));
		rebind(eventId);
	}

	public void removeTranslation(String eventId) {
		if (translations.remove(eventId) != null) {
			rebind(eventId);
		}
	}
	private void rebind(String eventId) {
		int position = positionOf(eventId);
		if (position >= 0) {
			notifyItemChanged(position, REBIND);
		}
	}

	private String selectedId;

	private String highlightId;

	public TimelineAdapter(ImageLoader images, Listener listener) {
		this(images, listener, null);
	}

	public TimelineAdapter(ImageLoader images, Listener listener, @Nullable AudioPlayer player) {
		this.images = images;
		this.listener = listener;
		this.player = player;
	}

	private static final Object REBIND = new Object();

	public void submit(List<TimelineRows.Row> next) {
		submit(next, null);
	}

	public void submit(List<TimelineRows.Row> next, @Nullable TimelineAnimator animator) {
		List<TimelineRows.Row> previous = rows;
		if (animator != null) {
			java.util.Set<String> beforeKeys = new java.util.HashSet<>();
			java.util.Set<String> afterKeys = new java.util.HashSet<>();
			for (TimelineRows.Row row : previous) {
				beforeKeys.add(key(row));
			}
			for (TimelineRows.Row row : next) {
				afterKeys.add(key(row));
			}
			int added = 0;
			for (String key : afterKeys) {
				if (!beforeKeys.contains(key)) {
					added++;
				}
			}
			int removedCount = 0;
			for (String key : beforeKeys) {
				if (!afterKeys.contains(key)) {
					removedCount++;
				}
			}
			animator.animateAdds(added <= 3);
			animator.animateRemoves(removedCount <= 3);
		}
		rows = next;
		DiffUtil.calculateDiff(new DiffUtil.Callback() {
			@Override
			public int getOldListSize() {
				return previous.size();
			}

			@Override
			public int getNewListSize() {
				return next.size();
			}

			@Override
			public boolean areItemsTheSame(int oldPosition, int newPosition) {
				return key(previous.get(oldPosition)).equals(key(next.get(newPosition)));
			}

			@Override
			public boolean areContentsTheSame(int oldPosition, int newPosition) {
				TimelineRows.Row before = previous.get(oldPosition);
				TimelineRows.Row after = next.get(newPosition);
				if (before instanceof TimelineRows.Message a && after instanceof TimelineRows.Message b) {
					return a.signature == null ? b.signature == null : a.signature.equals(b.signature);
				}
				if (before instanceof TimelineRows.Poll a && after instanceof TimelineRows.Poll b) {
					return a.signature == null ? b.signature == null : a.signature.equals(b.signature);
				}
				return before.equals(after);
			}

			@Override
			@Nullable
			public Object getChangePayload(int oldPosition, int newPosition) {
				return REBIND;
			}
		}).dispatchUpdatesTo(this);
	}

	@Nullable
	public Map<String, TimelineRows.Reaction> reactionsOf(String eventId) {
		if (eventId == null) {
			return null;
		}
		for (TimelineRows.Row row : rows) {
			if (row instanceof TimelineRows.Message m && eventId.equals(m.event.eventId)) {
				return m.reactions;
			}
			if (row instanceof TimelineRows.Poll p && eventId.equals(p.event.eventId)) {
				return p.reactions;
			}
		}
		return null;
	}

	public static String key(TimelineRows.Row row) {
		if (row instanceof TimelineRows.Message m) {
			return m.event.transactionId != null ? "~" + m.event.transactionId : "$" + m.event.eventId;
		}
		if (row instanceof TimelineRows.Poll p) {
			return p.event.transactionId != null ? "~" + p.event.transactionId : "$" + p.event.eventId;
		}
		if (row instanceof TimelineRows.State state) {
			return "s" + state.event.eventId;
		}
		if (row instanceof TimelineRows.DateHeader date) {
			return "d" + date.label;
		}
		if (row instanceof TimelineRows.Call call) {
			return "c" + call.event.eventId;
		}
		if (row instanceof TimelineRows.ForumRoom forum) {
			return "f" + forum.room.roomId;
		}
		return row.getClass().getName();
	}

	public void showSenders(boolean show) {
		showSenders = show;
	}

	private static int selectedRow(Context context) {
		return (Screens.accentColor(context) & 0x00FFFFFF) | 0x2E000000;
	}

	public ItemTouchHelper swipeHelper() {
		return new ItemTouchHelper(new ItemTouchHelper.Callback() {
			private Drawable icon;
			private boolean buzzed;

			private float lastDx;
			private float listWidth;
			private int swipedPosition = -1;

			@Override
			public int getMovementFlags(RecyclerView recyclerView, RecyclerView.ViewHolder holder) {
				int position = holder.getBindingAdapterPosition();
				if (!replyable(position)) {
					ru.rezvorck.valence.util.Logger.i("Room", "the swipe helper is asked about row " + position + describe(position) + ": not replyable");
				}
				return makeMovementFlags(0, replyable(position) ? ItemTouchHelper.LEFT : 0);
			}

			@Override
			public boolean onMove(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder, RecyclerView.ViewHolder target) {
				return false;
			}

			@Override
			public void onSwiped(RecyclerView.ViewHolder viewHolder, int direction) {
				viewHolder.itemView.setTranslationX(0f);
				commit(viewHolder.getBindingAdapterPosition());
			}

			@Override
			public float getSwipeThreshold(RecyclerView.ViewHolder viewHolder) {
				return 2f;
			}

			@Override
			public float getSwipeEscapeVelocity(float defaultVelocity) {
				return Float.MAX_VALUE;
			}

			private float commitThreshold(RecyclerView.ViewHolder viewHolder) {
				return listWidth * (outgoing(viewHolder.getBindingAdapterPosition()) ? 0.25f : 0.2f);
			}

			@Override
			public long getAnimationDuration(RecyclerView recyclerView, int animationType, float dX, float dY) {
				return 0L;
			}

			@Override
			public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
				super.onSelectedChanged(viewHolder, actionState);
				if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE && viewHolder != null) {
					buzzed = false;
					swipedPosition = viewHolder.getBindingAdapterPosition();
					lastDx = 0f;
					ru.rezvorck.valence.util.Logger.i("Room", "a swipe begins on row " + swipedPosition + " (" + (swipedPosition >= 0 && swipedPosition < rows.size() ? rows.get(swipedPosition).getClass().getSimpleName() : "?") + ")");
				}
			}

			@Override
			public void onChildDraw(Canvas c, RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder, float dX, float dY, int actionState, boolean isActive) {
				if (dX >= 0f) {
					super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isActive);
					return;
				}
				View view = viewHolder.itemView;
				if (!isActive) {
					view.setTranslationX(0f);
					return;
				}
				boolean out = outgoing(viewHolder.getBindingAdapterPosition());
				float width = recyclerView.getWidth();
				float limit = width * (out ? 0.35f : 0.2f);
				float threshold = width * (out ? 0.25f : 0.2f);
				listWidth = width;
				lastDx = dX;
				float moved = Math.min(-dX, limit);
				view.setTranslationX(-moved);
				if (!buzzed && -dX >= threshold) {
					buzzed = true;
					view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
				}
				if (icon == null) {
					icon = androidx.core.content.ContextCompat.getDrawable(recyclerView.getContext(), R.drawable.ic_reply).mutate();
				}
				int size = Screens.dp(recyclerView.getContext(), 24);
				int left = recyclerView.getWidth() - recyclerView.getPaddingRight() - Screens.dp(recyclerView.getContext(), 16) - size;
				int top = view.getTop() + (view.getHeight() - size) / 2;
				icon.setBounds(left, top, left + size, top + size);
				icon.setTint(Screens.accentColor(recyclerView.getContext()));
				icon.setAlpha((int) (255 * Math.min(1f, moved / threshold)));
				icon.draw(c);
			}

			@Override
			public void clearView(RecyclerView recyclerView, RecyclerView.ViewHolder viewHolder) {
				super.clearView(recyclerView, viewHolder);
				viewHolder.itemView.setTranslationX(0f);

				float dx = lastDx;
				lastDx = 0f;
				if (dx < 0f && -dx >= commitThreshold(viewHolder)) {
					commit(viewHolder.getBindingAdapterPosition());
				}
			}

			private void commit(int position) {
				if (position < 0 || position >= rows.size()) {
					return;
				}
				notifyItemChanged(position, REBIND);
				TimelineRows.Row row = rows.get(position);
				ru.rezvorck.valence.util.Logger.i("Room", "the swipe on row " + position + " is committed (" + row.getClass().getSimpleName() + ")");
				if (row instanceof TimelineRows.Message m) {
					listener.onSwipeReply(m);
				} else if (row instanceof TimelineRows.Poll poll) {
					listener.onSwipeReply(TimelineRows.replyTarget(poll));
				}
			}

			private boolean outgoing(int position) {
				if (position < 0 || position >= rows.size()) {
					return false;
				}
				TimelineRows.Row row = rows.get(position);
				return row instanceof TimelineRows.Message m ? m.mine : row instanceof TimelineRows.Poll poll && poll.mine;
			}

			private boolean replyable(int position) {
				if (position < 0 || position >= rows.size()) {
					return false;
				}
				TimelineRows.Row row = rows.get(position);
				boolean delivered = !(row instanceof TimelineRows.Message m) || (!m.pending() && !m.redacted());
				return delivered && (row instanceof TimelineRows.Message || row instanceof TimelineRows.Poll)
						&& ((row instanceof TimelineRows.Message m2 && m2.event.eventId != null && !m2.event.eventId.startsWith("~"))
						|| (row instanceof TimelineRows.Poll p && p.event.eventId != null && !p.event.eventId.startsWith("~")));
			}
		});
	}

	String describe(int position) {
		if (position < 0 || position >= rows.size()) {
			return "";
		}
		TimelineRows.Row row = rows.get(position);
		if (row instanceof TimelineRows.Message m) {
			return " (" + (m.mine ? "own " : "") + m.msgtype + (m.event.eventId != null && m.event.eventId.startsWith("~") ? ", echo " + m.event.sendState : "") + ")";
		}
		return " (" + row.getClass().getSimpleName() + ")";
	}

	public int positionOf(String eventId) {
		for (int i = 0; i < rows.size(); i++) {
			if (rows.get(i) instanceof TimelineRows.Message message && message.event.eventId.equals(eventId)) {
				return i;
			}

			if (rows.get(i) instanceof TimelineRows.Poll poll && poll.event.eventId != null && poll.event.eventId.equals(eventId)) {
				return i;
			}
		}
		return -1;
	}

	public void setSelected(@Nullable String eventId) {
		String before = selectedId;
		selectedId = eventId;
		rebindEvent(before);
		rebindEvent(eventId);
	}

	public boolean highlighted() {
		return highlightId != null;
	}

	public void setHighlight(@Nullable String eventId) {
		String before = highlightId;
		highlightId = eventId;
		rebindEvent(before);
		rebindEvent(eventId);
	}

	private void rebindEvent(@Nullable String eventId) {
		if (eventId == null) {
			return;
		}
		for (int i = 0; i < rows.size(); i++) {
			TimelineRows.Row row = rows.get(i);
			String id = row instanceof TimelineRows.Message m ? m.event.eventId : row instanceof TimelineRows.Poll poll ? poll.event.eventId : null;
			if (eventId.equals(id)) {
				notifyItemChanged(i, REBIND);
			}
		}
	}

	@Nullable
	public ru.rezvorck.valence.data.EventEntity lastEvent() {
		for (int i = rows.size() - 1; i >= 0; i--) {
			TimelineRows.Row row = rows.get(i);
			if (row instanceof TimelineRows.Message message) {
				return delivered(message.event);
			}
			if (row instanceof TimelineRows.State state) {
				return delivered(state.event);
			}
			if (row instanceof TimelineRows.Call call) {
				return delivered(call.endEvent != null ? call.endEvent : call.event);
			}
			if (row instanceof TimelineRows.Poll poll) {
				return delivered(poll.event);
			}
		}
		return null;
	}

	@Nullable
	private static EventEntity delivered(@Nullable EventEntity event) {
		return event == null || event.eventId == null || event.eventId.startsWith("~") ? null : event;
	}

	public boolean allowMedia(@Nullable String eventId) {
		if (eventId == null || !requestedMedia.add(eventId)) {
			return false;
		}
		int position = positionOf(eventId);
		if (position >= 0) {
			notifyItemChanged(position, REBIND);
		}
		return true;
	}

	@Override
	public int getItemCount() {
		return rows.size();
	}

	@Override
	public int getItemViewType(int position) {
		TimelineRows.Row row = rows.get(position);
		if (row instanceof TimelineRows.DateHeader) {
			return TYPE_DATE;
		}
		if (row instanceof TimelineRows.Divider) {
			return TYPE_DIVIDER;
		}
		if (row instanceof TimelineRows.State) {
			return TYPE_STATE;
		}
		if (row instanceof TimelineRows.Call) {
			return TYPE_CALL;
		}
		if (row instanceof TimelineRows.Poll) {
			return TYPE_POLL;
		}

		if (!(row instanceof TimelineRows.Message message) || message.redacted()
				|| (message.url == null && message.localPath == null && !"m.location".equals(message.msgtype))) {
			return TYPE_TEXT;
		}
		return switch (message.msgtype == null ? "" : message.msgtype) {
			case "m.image", "m.video" -> TYPE_IMAGE;
			case "m.audio" -> TYPE_AUDIO;
			case "m.file", "m.location" -> TYPE_FILE;
			default -> TYPE_TEXT;
		};
	}

	@NonNull
	@Override
	public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		LayoutInflater inflater = LayoutInflater.from(parent.getContext());
		return switch (viewType) {
			case TYPE_DATE -> new TextHolder(inflater.inflate(R.layout.item_date, parent, false), R.id.text);
			case TYPE_DIVIDER -> new TextHolder(inflater.inflate(R.layout.item_divider, parent, false), R.id.text);
			case TYPE_STATE -> new TextHolder(inflater.inflate(R.layout.item_state, parent, false), android.R.id.text1);
			case TYPE_IMAGE -> new Holder(inflater.inflate(R.layout.item_image, parent, false));
			case TYPE_AUDIO -> new Holder(inflater.inflate(R.layout.item_audio, parent, false));
			case TYPE_FILE -> new Holder(inflater.inflate(R.layout.item_file, parent, false));
			case TYPE_CALL -> new CallHolder(inflater.inflate(R.layout.item_call, parent, false));
			case TYPE_POLL -> new PollHolder(inflater.inflate(R.layout.item_poll, parent, false));
			default -> new Holder(inflater.inflate(R.layout.item_message, parent, false));
		};
	}

	@Override
	public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof Holder audio && audio.boundAudio != null && player != null) {
			if (audio.audioRow != null) {
				player.unbind(audio.boundAudio, audio.audioRow);
			}
			audio.boundAudio = null;
			audio.audioRow = null;
		}
		super.onViewRecycled(holder);
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
		TimelineRows.Row row = rows.get(position);
		if (holder instanceof TextHolder text) {
			if (row instanceof TimelineRows.DateHeader date) {
				text.view.setText(date.label);
			} else if (row instanceof TimelineRows.Divider) {
				text.view.setText(R.string.message_unread_divider);
			} else if (row instanceof TimelineRows.State state) {
				text.view.setText(state.text);

				boolean link = state.geoUri != null;
				if (link) {
					SpannableString styled = new SpannableString(state.text);
					styled.setSpan(new UnderlineSpan(), 0, styled.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					text.view.setText(styled);
				}
				text.view.setTextColor(link ? Screens.accentColor(text.view.getContext()) : Screens.textColorSecondary(text.view.getContext()));
				text.view.setOnClickListener(link ? view -> listener.onLocationClick(state.geoUri) : null);
				text.view.setTextColor(link ? Screens.accentColor(text.view.getContext()) : Screens.textColorSecondary(text.view.getContext()));
				text.view.setPaintFlags(link ? text.view.getPaintFlags() | android.graphics.Paint.UNDERLINE_TEXT_FLAG : text.view.getPaintFlags() & ~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
			}
		} else if (holder instanceof CallHolder call && row instanceof TimelineRows.Call c) {
			Context context = call.itemView.getContext();

			int colour = c.alert() ? context.getColor(R.color.error) : Screens.textColorSecondary(context);
			call.icon.setImageResource(c.video ? R.drawable.ic_videocam : R.drawable.ic_call);
			call.icon.setImageTintList(android.content.res.ColorStateList.valueOf(colour));

			call.text.setText(c.active ? context.getString(c.video ? R.string.call_in_progress_video : R.string.call_in_progress) : c.text(context));
			call.text.setTextColor(c.active ? Screens.accentColor(context) : colour);
			call.icon.setImageTintList(android.content.res.ColorStateList.valueOf(c.active ? Screens.accentColor(context) : colour));
			call.itemView.setOnClickListener(c.active ? view -> listener.onCallClick(c) : null);
		} else if (holder instanceof PollHolder poll && row instanceof TimelineRows.Poll p) {
			bind(poll, p);

			poll.itemView.setBackgroundColor(p.event.eventId != null && p.event.eventId.equals(selectedId) ? selectedRow(poll.itemView.getContext()) : Color.TRANSPARENT);
			TimelineRows.Message asMessage = new TimelineRows.Message(p.event, p.mine, null);
			asMessage.reactions.putAll(p.reactions);
			poll.card.setOnClickListener(view -> listener.onMessageTap(asMessage));
			poll.card.setOnLongClickListener(view -> {
				listener.onMessageLongClick(asMessage);
				return true;
			});
			poll.itemView.setOnClickListener(view -> listener.onMessageTap(asMessage));
		} else if (holder instanceof Holder message && row instanceof TimelineRows.Message m) {
			bind(message, m);
		}
	}

	private void bind(Holder holder, TimelineRows.Message m) {
		Context context = holder.itemView.getContext();
		boolean mine = m.mine;
		int primary = Screens.textColorPrimary(context);
		int secondary = Screens.textColorSecondary(context);
		int accent = Screens.accentColor(context);

		int outgoing = outgoingColor(context);
		int bubbleText = mine ? textOn(outgoing) : primary;
		int bubbleSecondary = mine ? (bubbleText & 0x00FFFFFF) | 0x8C000000 : secondary;

		int timeColor = bubbleSecondary;
		int overlayColor = 0xD9FFFFFF;

		align(holder, mine);
		holder.itemView.setBackgroundColor(m.event.eventId.equals(selectedId) || m.event.eventId.equals(highlightId) ? selectedRow(context) : Color.TRANSPARENT);
		holder.avatar.bind(images, m.avatarUrl, m.senderName);
		boolean showName = !mine && showSenders;
		if (showName && m.event.sender != null) {
			View.OnClickListener toProfile = view -> listener.onSenderClick(m.event.sender);
			holder.avatar.setOnClickListener(toProfile);
			holder.sender.setOnClickListener(toProfile);
		} else {
			holder.avatar.setOnClickListener(null);
			holder.sender.setOnClickListener(null);
		}
		holder.sender.setText(m.senderName == null ? "" : m.senderName);
		holder.sender.setCompoundDrawablePadding(m.senderVerified ? Screens.dp(context, 4) : 0);
		holder.sender.setCompoundDrawablesWithIntrinsicBounds(m.senderVerified ? R.drawable.ic_star : 0, 0, 0, 0);
		holder.senderRow.setVisibility(showName ? View.VISIBLE : View.GONE);

		ViewGroup bubbleColumn = holder.bubble instanceof ViewGroup group ? group : null;
		LinearLayout forwardedLine = holder.itemView.findViewWithTag("forwarded") instanceof LinearLayout line ? line : null;
		if (bubbleColumn != null && forwardedLine == null) {
			forwardedLine = new LinearLayout(context);
			forwardedLine.setTag("forwarded");
			forwardedLine.setOrientation(LinearLayout.HORIZONTAL);
			forwardedLine.setGravity(android.view.Gravity.CENTER_VERTICAL);
			forwardedLine.setPadding(0, Screens.dp(context, 2), 0, Screens.dp(context, 2));
			ImageView icon = new ImageView(context);
			icon.setTag("forwarded-icon");
			icon.setImageResource(R.drawable.ic_forward);
			int iconSize = Screens.dp(context, 14);
			forwardedLine.addView(icon, new LinearLayout.LayoutParams(iconSize, iconSize));
			((LinearLayout.LayoutParams) icon.getLayoutParams()).setMarginEnd(Screens.dp(context, 5));
			AvatarView avatar = new AvatarView(context, null);
			avatar.setTag("forwarded-avatar");
			int avatarSize = Screens.dp(context, 18);
			forwardedLine.addView(avatar, new LinearLayout.LayoutParams(avatarSize, avatarSize));
			((LinearLayout.LayoutParams) avatar.getLayoutParams()).setMarginEnd(Screens.dp(context, 6));
			TextView name = new TextView(context);
			name.setTag("forwarded-name");
			name.setTextAppearance(android.R.style.TextAppearance_Material_Small);
			name.setSingleLine(true);
			name.setEllipsize(android.text.TextUtils.TruncateAt.END);
			name.setMaxWidth(Screens.dp(context, 180));
			forwardedLine.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			TextView time = new TextView(context);
			time.setTag("forwarded-time");
			time.setTextAppearance(android.R.style.TextAppearance_Material_Small);
			time.setSingleLine(true);
			forwardedLine.addView(time, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			((LinearLayout.LayoutParams) time.getLayoutParams()).setMarginStart(Screens.dp(context, 6));

			int at = holder.replyBox == null ? 0 : Math.max(0, bubbleColumn.indexOfChild(holder.replyBox));
			bubbleColumn.addView(forwardedLine, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		if (forwardedLine != null) {
			forwardedLine.setVisibility(m.forwardedFrom == null ? View.GONE : View.VISIBLE);
			if (m.forwardedFrom != null) {
				forwardedLine.setContentDescription(context.getString(R.string.forwarded_from, m.forwardedFrom));
				((ImageView) forwardedLine.findViewWithTag("forwarded-icon")).setImageTintList(ColorStateList.valueOf(timeColor));
				((TextView) forwardedLine.findViewWithTag("forwarded-name")).setText(m.forwardedFrom);
				((TextView) forwardedLine.findViewWithTag("forwarded-name")).setTextColor(timeColor);
				TextView when = forwardedLine.findViewWithTag("forwarded-time");
				when.setText(m.forwardedTime > 0 ? Screens.timeWithClock(m.forwardedTime) : "");
				when.setVisibility(m.forwardedTime > 0 ? View.VISIBLE : View.GONE);
				when.setTextColor(timeColor);
				((AvatarView) forwardedLine.findViewWithTag("forwarded-avatar")).bind(images, m.forwardedAvatar, m.forwardedFrom);
			}

			boolean known = m.forwardedFrom != null && m.forwardedRoom != null && !m.forwardedRoom.isEmpty();
			forwardedLine.setClickable(known);
			forwardedLine.setOnClickListener(known ? view -> listener.onForwardedClick(m) : null);
		}

		if (m.replySnippet != null) {
			holder.replyBox.setVisibility(View.VISIBLE);
			holder.replyBar.setBackgroundColor(accent);
			holder.replySender.setText(m.replySender == null ? "" : m.replySender);
			holder.replySender.setTextColor(mine ? bubbleText : accent);
			holder.replyText.setText(quoteText(context, m));
			holder.replyText.setTextColor(bubbleSecondary);
			holder.replyBox.setOnClickListener(m.replyEventId == null ? null : view -> listener.onReplyClick(m));
		} else {
			holder.replyBox.setVisibility(View.GONE);
		}

		holder.pinnedBadge.setVisibility(m.pinned ? View.VISIBLE : View.GONE);
		holder.pinnedBadge.setTextColor(mine ? bubbleText : accent);

		holder.pinnedBadge.setCompoundDrawableTintList(ColorStateList.valueOf(mine ? bubbleText : accent));
		boolean threaded = m.threadCount > 0;
		if (holder.threadBar == null) {
			threaded = false;
		} else {
			holder.threadBar.setVisibility(threaded ? View.VISIBLE : View.GONE);
		}
		if (threaded) {
			String count = context.getResources().getQuantityString(R.plurals.thread_replies, m.threadCount, m.threadCount);
			holder.threadBar.setText("💬 " + count + (m.threadSnippet == null || m.threadSnippet.isEmpty() ? "" : " · " + m.threadSender + ": " + m.threadSnippet));
			holder.threadBar.setTextColor(primary);
			holder.threadBar.setOnClickListener(view -> listener.onThreadClick(m));
		} else if (holder.threadBar != null) {
			holder.threadBar.setOnClickListener(null);
		}
		drawReactions(holder.reactions, m.event, m.reactions, primary);

		boolean pending = mine && m.pending();
		boolean failed = pending && OutboxEntity.STATE_FAILED.equals(m.event.sendState);
		boolean read = mine && !m.redacted() && m.otherReaders > 0;
		String time = Screens.clock(m.event.originServerTs);
		BubbleTextView.Tail tail = failed ? BubbleTextView.Tail.FAILED : pending && !OutboxEntity.STATE_SENT.equals(m.event.sendState) ? BubbleTextView.Tail.SENDING
				: read ? BubbleTextView.Tail.READ : mine && !m.redacted() ? BubbleTextView.Tail.SENT : BubbleTextView.Tail.NONE;
		if (holder.time != null) {
			boolean overlay = holder.body == null && holder.image != null;
			holder.time.setTextColor(overlay ? overlayColor : timeColor);

			int color = overlay ? 0xFFFFFFFF : timeColor;
			holder.time.setText(BubbleTextView.tailText(context, time, tail, m.edited, overlay ? overlayColor : timeColor, color));

			if (failed) {
				holder.time.setOnClickListener(view -> listener.onRetry(m));
				holder.time.setOnLongClickListener(null);
			} else {
				holder.time.setOnClickListener(view -> listener.onMessageTap(m));
				holder.time.setOnLongClickListener(view -> {
					listener.onMessageLongClick(m);
					return true;
				});
			}
		}

		boolean video = "m.video".equals(m.msgtype);
		boolean image = holder.image != null && (video || "m.image".equals(m.msgtype)) && !m.redacted() && (m.url != null || m.localPath != null);
		boolean file = holder.fileBlock != null && !image;

		boolean audio = holder.audioBlock != null && "m.audio".equals(m.msgtype) && !m.redacted() && (m.url != null || m.localPath != null) && m.event.eventId != null;
		if (holder.image != null) {
			holder.image.setVisibility(image ? View.VISIBLE : View.GONE);
		}
		if (holder.play != null) {
			holder.play.setVisibility(image && video ? View.VISIBLE : View.GONE);

			holder.play.setOnClickListener(image && video ? view -> listener.onFileClick(m) : null);
		}
		boolean location = "m.location".equals(m.msgtype);
		if (holder.fileBlock != null) {
			holder.fileBlock.setVisibility(file ? View.VISIBLE : View.GONE);
			if (holder.fileDisc != null && holder.fileIcon != null) {
				holder.fileDisc.setBackgroundTintList(android.content.res.ColorStateList.valueOf(mine ? (bubbleText & 0x00FFFFFF) | 0x33000000 : context.getColor(R.color.pill)));

				boolean music = !location && m.mimeType != null && m.mimeType.toLowerCase(java.util.Locale.ROOT).startsWith("audio/");
				holder.fileIcon.setImageResource(location ? R.drawable.ic_place : music ? R.drawable.ic_music : R.drawable.ic_file);
				holder.fileIcon.setImageTintList(android.content.res.ColorStateList.valueOf(mine ? bubbleText : accent));
			}
			holder.fileName.setTextColor(bubbleText);
			holder.fileSize.setTextColor(bubbleSecondary);
		}
		if (holder.audioBlock != null) {
			holder.audioBlock.setVisibility(audio ? View.VISIBLE : View.GONE);
		}
		if (audio && player != null && holder.waveform != null && holder.audioPlay != null && holder.clock != null && holder.speed != null) {
			String id = m.event.eventId;

			holder.waveform.setColours(mine ? bubbleText : accent, ((mine ? bubbleText : accent) & 0x00FFFFFF) | (mine ? 0x80000000 : 0x59000000));
			holder.clock.setTextColor(bubbleText);
			holder.speed.setTextColor(mine ? bubbleText : accent);
			holder.audioPlay.setOnClickListener(view -> player.toggle(id, m.url, m.file, m.mimeType, m.localPath));
			holder.speed.setOnClickListener(view -> player.cycleSpeed());
			holder.waveform.setListener(share -> player.seekTo(id, share));

			holder.waveform.setSeekable(() -> player.status(id) == AudioPlayer.Status.PLAYING);
			AudioPlayer.Row row = new AudioPlayer.Row(holder.waveform, holder.audioPlay, holder.clock, holder.speed);
			holder.boundAudio = id;
			holder.audioRow = row;
			player.bind(id, row, (int) Math.min(Integer.MAX_VALUE, m.durationMs));
		} else if (holder.boundAudio != null) {
			if (holder.audioRow != null && player != null) {
				player.unbind(holder.boundAudio, holder.audioRow);
			}
			holder.boundAudio = null;
			holder.audioRow = null;
		}
		boolean[] translationState = bindTranslation(holder, m, timeColor, bubbleText, time, tail);
		if (holder.body != null) {
			holder.body.setVisibility(translationState[0] && !translationState[1] ? View.GONE : View.VISIBLE);
			holder.body.setTextColor(bubbleText);

			holder.body.setLinkTextColor(timeColor);
			boolean italic = m.redacted() || "m.room.encrypted".equals(m.event.type);
			holder.body.setAlpha(m.redacted() ? 0.6f : 1f);
			ru.rezvorck.valence.ui.Fonts.style(holder.body, italic ? Typeface.ITALIC : Typeface.NORMAL);
			holder.body.setBody(bodyText(context, m, pills(context, m)), time, tail, m.edited, timeColor, timeColor);
			holder.body.colorLinks(timeColor);
			holder.body.setOnClickListener(failed ? view -> listener.onRetry(m) : view -> listener.onMessageTap(m));
		}

		String caption = (image || file || audio) && !m.sticker && !location ? m.caption : null;
		if (holder.caption != null) {
			boolean show = caption != null && !caption.isBlank();
			boolean[] captionTranslation = {false, false};
			if (show) {
				holder.caption.setTextColor(bubbleText);
				holder.caption.setLinkTextColor(timeColor);

				boolean whiteText = holder.image != null && bubbleText == Color.WHITE;
				holder.caption.setBody(MarkdownSpans.render(context, caption, m.formattedBody, m.formattedBody == null ? null : m.format, pills(context, m)), time, tail, m.edited,
						whiteText ? overlayColor : timeColor, whiteText ? 0xFFFFFFFF : timeColor);
				holder.caption.colorLinks(timeColor);
				holder.caption.setOnClickListener(failed ? view -> listener.onRetry(m) : view -> listener.onMessageTap(m));
				captionTranslation = bindTranslation(holder, m, timeColor, bubbleText, time, tail);
			} else if (holder.itemView.findViewById(R.id.bubble) instanceof android.view.ViewGroup column) {
				android.view.View stale = column.findViewWithTag("translation");
				if (stale != null) {
					column.removeView(stale);
				}
			}
			holder.caption.setVisibility(show && !(captionTranslation[0] && !captionTranslation[1]) ? View.VISIBLE : View.GONE);
			if (holder.time != null) {
				holder.time.setVisibility(show ? View.GONE : View.VISIBLE);
			}
		}
		if (image) {
			holder.image.setOnClickListener(view -> {
				if (video) {
					listener.onFileClick(m);
				} else {
					listener.onImageClick(m);
				}
			});

			holder.image.setOnLongClickListener(view -> {
				listener.onMessageLongClick(m);
				return true;
			});

			int[] card = imageSize(context, m, null);
			sizeImage(holder, card);
			if (m.url == null && m.localPath != null) {
				holder.image.setTag(m.event.eventId);
				placeholder(holder, timeColor, video ? 0 : R.drawable.ic_image);
				ImageLoader.Target shown = bitmap -> {
					if (!m.event.eventId.equals(holder.image.getTag()) || bitmap == null) {
						return;
					}
					showPicture(holder, bitmap);
					sizeImage(holder, imageSize(context, m, bitmap));
					if (m.event.transactionId != null) {
						sentCopies.put(m.event.transactionId, bitmap);
					}
				};
				images.loadLocal(m.localPath, 1024, shown);
				return;
			}
			boolean byThumbnail = m.thumbnailUrl != null;
			String preview = byThumbnail ? m.thumbnailUrl : m.url;
			String encryption = byThumbnail ? m.thumbnailFile : m.file;
			android.graphics.Bitmap sent = m.event.transactionId == null ? null : sentCopies.get(m.event.transactionId);

			boolean off = !requestedMedia.contains(m.event.eventId) && !ru.rezvorck.valence.app.Settings.autoLoadsMedia(context);
			boolean held = off && !(m.sticker && encryption == null ? images.isFullCached(m.url, 512) : images.isPictureCached(preview, encryption, card[0], card[1]));
			if (held) {
				holder.image.setTag(null);

				if (sent != null) {
					showPicture(holder, sent);
				} else {
					placeholder(holder, timeColor, video ? 0 : m.sticker ? R.drawable.ic_sticker : R.drawable.ic_image);
				}
			} else {
				holder.image.setTag(m.event.eventId);
				if (sent != null) {
					showPicture(holder, sent);
				} else {
					placeholder(holder, timeColor, video ? 0 : m.sticker ? R.drawable.ic_sticker : R.drawable.ic_image);
				}

				ImageLoader.Target shown = bitmap -> {
					if (!m.event.eventId.equals(holder.image.getTag())) {
						return;
					}
					if (bitmap == null) {
						return;
					}
					if (m.event.transactionId != null) {
						sentCopies.remove(m.event.transactionId);
					}
					showPicture(holder, bitmap);
					sizeImage(holder, imageSize(context, m, bitmap));
				};
				if (m.sticker && encryption == null) {
					images.loadFull(m.url, 512, shown);
				} else {
					images.loadPicture(preview, encryption, card[0], card[1], shown);
				}
			}
		}
		if (file) {
			if (location) {
				holder.fileName.setText(context.getString(R.string.preview_location));

				holder.fileSize.setText(!m.liveLocation ? coordinates(m.geoUri, "")
						: m.geoUri == null ? context.getString(R.string.location_live_waiting)
						: coordinates(m.geoUri, "") + " · " + context.getString(m.liveEnded ? R.string.location_live_ended : R.string.location_live));
			} else {
				holder.fileName.setText(m.fileName == null ? "" : m.fileName);
				holder.fileSize.setText(m.size > 0 ? Screens.humanSize(m.size) : fileLabel(context, m.msgtype));
			}
			holder.fileBlock.setOnClickListener(view -> {
				if (location) {
					listener.onLocationClick(m.geoUri);
				} else {
					listener.onFileClick(m);
				}
			});
		}

		GradientDrawable bubble = new GradientDrawable();
		bubble.setCornerRadius(Screens.dp(context, 12));

		bubble.setColor(m.sticker ? Color.TRANSPARENT : mine ? outgoing : context.getColor(m.mentionsMe ? R.color.bubble_mention : R.color.bubble_in));
		holder.bubble.setBackground(bubble);
		holder.sender.setTextColor(accent);

		holder.bubble.setOnClickListener(view -> listener.onMessageTap(m));

		holder.bubble.setOnLongClickListener(view -> {
			listener.onMessageLongClick(m);
			return true;
		});
		holder.itemView.setOnLongClickListener(view -> {
			listener.onMessageLongClick(m);
			return true;
		});

		holder.itemView.setOnClickListener(view -> listener.onMessageTap(m));
	}

	private static int[] imageSize(Context context, TimelineRows.Message m, @Nullable android.graphics.Bitmap bitmap) {
		int maxW = Math.round(context.getResources().getDisplayMetrics().widthPixels * 0.75f);
		int maxH = Math.round(context.getResources().getDisplayMetrics().heightPixels * 0.6f);
		if (m.sticker) {
			maxW = Math.min(maxW, Screens.dp(context, 145));
			maxH = Math.min(maxH, Screens.dp(context, 145));
		}
		int w = m.width > 0 && m.height > 0 ? m.width : bitmap == null ? 0 : bitmap.getWidth();
		int h = m.width > 0 && m.height > 0 ? m.height : bitmap == null ? 0 : bitmap.getHeight();

		if (bitmap != null && w > 0 && h > 0 && bitmap.getWidth() > 0 && bitmap.getHeight() > 0 && (w > h) != (bitmap.getWidth() > bitmap.getHeight())) {
			w = bitmap.getWidth();
			h = bitmap.getHeight();
		}
		float scale = w <= 0 || h <= 0 ? 0f : Math.min((float) maxW / w, (float) maxH / h);
		int width = scale > 0f ? Math.max(1, Math.round(w * scale)) : Screens.dp(context, 240);
		int height = scale > 0f ? Math.max(1, Math.round(h * scale)) : Screens.dp(context, 135);
		return new int[] {width, height};
	}

	private static void sizeImage(Holder holder, int[] size) {
		holder.image.getLayoutParams().width = size[0];
		holder.image.getLayoutParams().height = size[1];
		holder.image.requestLayout();
	}

	private boolean[] bindTranslation(Holder holder, TimelineRows.Message m, int timeColor, int bubbleText, String time, BubbleTextView.Tail tail) {
		boolean[] state = {false, false};
		Context context = holder.itemView.getContext();

		BubbleTextView anchor = holder.body != null ? holder.body : holder.caption;
		if (anchor == null || !(holder.itemView.findViewById(R.id.bubble) instanceof android.view.ViewGroup column)) {
			return state;
		}
		Translation translation = m.redacted() || m.locked ? null : translations.get(m.event.eventId);
		LinearLayout block = (LinearLayout) column.findViewWithTag("translation");
		if (translation == null) {
			if (block != null) {
				column.removeView(block);
			}
			return state;
		}
		if (block == null) {
			block = new LinearLayout(context);
			block.setOrientation(LinearLayout.VERTICAL);
			block.setTag("translation");
			block.setPadding(0, Screens.dp(context, 6), 0, 0);
			TextView label = new TextView(context);
			label.setTag("translation-label");
			label.setTextAppearance(android.R.style.TextAppearance_Material_Small);
			label.setSingleLine(true);
			label.setEllipsize(android.text.TextUtils.TruncateAt.END);
			label.setPadding(0, 0, 0, Screens.dp(context, 2));

			label.setBackgroundResource(Screens.selectable(context));
			block.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			BubbleTextView text = new BubbleTextView(context, null);
			text.setTag("translation-text");
			text.setTextIsSelectable(true);
			text.setPadding(0, 0, 0, Screens.dp(context, 2));
			block.addView(text, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		int at = column.indexOfChild(anchor) + 1;
		if (column.indexOfChild(block) != at) {
			column.removeView(block);
			column.addView(block, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		}
		state[0] = true;
		state[1] = false;
		TextView label = block.findViewWithTag("translation-label");
		label.setText(context.getString(R.string.translate_show_original) + " · " + context.getString(R.string.translate_to, translation.language()));
		label.setTextColor(timeColor);
		label.setOnClickListener(view -> removeTranslation(m.event.eventId));
		BubbleTextView text = block.findViewWithTag("translation-text");
		text.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, anchor.getTextSize());
		text.setTextColor(bubbleText);
		text.setBody(translation.text(), time, tail, m.edited, timeColor, timeColor);
		return state;
	}

	private static void showPicture(Holder holder, android.graphics.Bitmap bitmap) {
		holder.image.setScaleType(ImageView.ScaleType.FIT_CENTER);
		holder.image.setImageTintList(null);
		holder.image.setImageBitmap(bitmap);
	}

	private static void placeholder(Holder holder, int colour, int icon) {
		holder.image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
		holder.image.setImageTintList(ColorStateList.valueOf(colour));
		if (icon == 0) {
			holder.image.setImageDrawable(null);
		} else {
			holder.image.setImageResource(icon);
		}
	}

	private PillSpan.Style pills(Context context, TimelineRows.Message m) {
		return new PillSpan.Style(m.names, id -> listener.onMentionClick(id), context.getColor(R.color.mention_text), context.getColor(R.color.mention_pill));
	}

	private static CharSequence bodyText(Context context, TimelineRows.Message m, PillSpan.Style pills) {
		if (m.redacted()) {
			return context.getText(R.string.message_deleted);
		}
		if (m.locked) {
			return context.getText(m.event.decryptionStatus == EventEntity.DECRYPTION_TOO_LATE ? R.string.message_undecryptable_history : m.event.decryptionStatus == EventEntity.DECRYPTION_ERROR ? R.string.message_undecryptable : R.string.message_encrypted);
		}
		if ("m.emote".equals(m.msgtype)) {
			return MarkdownSpans.render(context, (m.senderName == null ? "" : m.senderName) + " " + (m.body == null ? "" : m.body), null, null, pills);
		}
		return MarkdownSpans.render(context, m.body == null ? "" : m.body, m.formattedBody, m.formattedBody == null ? null : m.format, pills);
	}

	static int outgoingColor(Context context) {
		int accent = Screens.accentColor(context);
		boolean dark = Color.luminance(Screens.textColorPrimary(context)) > 0.5f;
		return blend(accent, 0xFFFFFFFF, dark ? 0.86f : 0.22f);
	}

	static int textOn(int bubble) {
		return Color.luminance(bubble) > 0.5f ? 0xFF0F0F0F : Color.WHITE;
	}

	private static int blend(int from, int to, float ratio) {
		float inv = 1f - ratio;
		int r = Math.round(Color.red(from) * ratio + Color.red(to) * inv);
		int g = Math.round(Color.green(from) * ratio + Color.green(to) * inv);
		int b = Math.round(Color.blue(from) * ratio + Color.blue(to) * inv);
		return Color.rgb(r, g, b);
	}

	private static void align(Holder holder, boolean mine) {
		FrameLayout.LayoutParams container = (FrameLayout.LayoutParams) holder.container.getLayoutParams();
		container.gravity = mine ? Gravity.END : Gravity.START;
		container.setMarginStart(Screens.dp(holder.itemView.getContext(), mine ? 56 : 12));
		container.setMarginEnd(Screens.dp(holder.itemView.getContext(), mine ? 12 : 56));
		holder.container.setLayoutParams(container);
		LinearLayout.LayoutParams reactions = (LinearLayout.LayoutParams) holder.reactions.getLayoutParams();
		reactions.gravity = mine ? Gravity.END : Gravity.START;
		holder.reactions.setLayoutParams(reactions);
		LinearLayout.LayoutParams bubble = (LinearLayout.LayoutParams) holder.bubble.getLayoutParams();
		bubble.gravity = reactions.gravity;
		holder.bubble.setLayoutParams(bubble);
		if (holder.threadBar != null) {
			LinearLayout.LayoutParams bar = (LinearLayout.LayoutParams) holder.threadBar.getLayoutParams();
			bar.gravity = reactions.gravity;
			holder.threadBar.setLayoutParams(bar);
		}
	}

	private static String quoteText(Context context, TimelineRows.Message m) {
		String type = m.replyMsgtype == null ? "" : m.replyMsgtype;
		if ("m.image".equals(type)) {
			return context.getString(R.string.preview_image);
		}
		if ("m.video".equals(type) || "m.audio".equals(type) || "m.file".equals(type) || "m.location".equals(type)) {
			return fileLabel(context, type);
		}
		return m.replySnippet == null ? "" : m.replySnippet;
	}

	private static String fileLabel(Context context, String msgtype) {
		return switch (msgtype == null ? "" : msgtype) {
			case "m.audio" -> context.getString(R.string.preview_audio);
			case "m.video" -> context.getString(R.string.preview_video);
			case "m.location" -> context.getString(R.string.preview_location);
			default -> context.getString(R.string.preview_file_generic);
		};
	}

	static String coordinates(String geoUri, String body) {
		if (geoUri == null || !geoUri.startsWith("geo:")) {
			return body == null ? "" : body;
		}
		String value = geoUri.substring(4).replaceAll(";.*$", "");
		String[] parts = value.split(",");
		if (parts.length < 2) {
			return body == null ? "" : body;
		}
		try {
			return String.format(Locale.getDefault(), "%.5f, %.5f", Double.parseDouble(parts[0]), Double.parseDouble(parts[1]));
		} catch (NumberFormatException e) {
			return value;
		}
	}

	static final class PollHolder extends RecyclerView.ViewHolder {
		final TextView question;
		final LinearLayout options;
		final TextView footer;
		final android.widget.Button end;
		final TextView time;

		final View card;
		final View container;
		final LinearLayout reactions;
		final TextView threadBar;

		PollHolder(View itemView) {
			super(itemView);
			question = itemView.findViewById(R.id.question);
			options = itemView.findViewById(R.id.options);
			footer = itemView.findViewById(R.id.footer);
			end = itemView.findViewById(R.id.poll_end);
			time = itemView.findViewById(R.id.poll_time);
			card = itemView.findViewById(R.id.poll_card);
		container = itemView.findViewById(R.id.container);
		reactions = itemView.findViewById(R.id.reactions);
		threadBar = itemView.findViewById(R.id.thread_bar);
		}
	}

	private void bind(PollHolder holder, TimelineRows.Poll poll) {
		Context context = holder.itemView.getContext();

		int outgoing = outgoingColor(context);
		int onOwn = textOn(outgoing);
		int primary = poll.mine ? onOwn : Screens.textColorPrimary(context);
		int secondary = poll.mine ? (onOwn & 0x00FFFFFF) | 0x8C000000 : Screens.textColorSecondary(context);
		int accent = Screens.accentColor(context);
		int dp = Math.round(context.getResources().getDisplayMetrics().density);
		holder.card.setBackgroundTintList(ColorStateList.valueOf(poll.mine ? outgoing : context.getColor(R.color.poll_card)));

		{
			FrameLayout.LayoutParams container = (FrameLayout.LayoutParams) holder.container.getLayoutParams();
			container.gravity = poll.mine ? Gravity.END : Gravity.START;
			container.setMarginStart(dp * (poll.mine ? 56 : 12));
			container.setMarginEnd(dp * (poll.mine ? 12 : 56));
			holder.container.setLayoutParams(container);
		}

		holder.question.setText(poll.question);
		holder.question.setTextColor(primary);

		holder.end.setVisibility(poll.mine && !poll.ended ? View.VISIBLE : View.GONE);
		holder.end.setOnClickListener(poll.mine && !poll.ended ? view -> listener.onPollEnd(poll) : null);
		holder.options.removeAllViews();
		holder.options.setVisibility(poll.options.isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
		holder.footer.setText("");

		boolean delivered = poll.event.eventId == null || !poll.event.eventId.startsWith("~");
		holder.time.setText(BubbleTextView.tailText(context, Screens.clock(poll.event.originServerTs),
				poll.mine && delivered ? BubbleTextView.Tail.SENT : poll.mine ? BubbleTextView.Tail.SENDING : BubbleTextView.Tail.NONE, false, secondary, poll.mine ? secondary : accent));
		try {
			drawOptions(holder, poll, primary, secondary, poll.mine ? onOwn : accent, dp, poll.mine);
		} catch (RuntimeException e) {
			ru.rezvorck.valence.util.Logger.e("Room", "the poll could not be drawn", e);
		}
		holder.footer.setTextColor(secondary);
		holder.end.setTextColor(poll.mine ? secondary : accent);
		holder.time.setTextColor(secondary);

		LinearLayout.LayoutParams reactions = (LinearLayout.LayoutParams) holder.reactions.getLayoutParams();
		reactions.gravity = poll.mine ? Gravity.END : Gravity.START;
		holder.reactions.setLayoutParams(reactions);
		LinearLayout.LayoutParams card = (LinearLayout.LayoutParams) holder.card.getLayoutParams();
		card.gravity = reactions.gravity;
		holder.card.setLayoutParams(card);
		LinearLayout.LayoutParams bar = (LinearLayout.LayoutParams) holder.threadBar.getLayoutParams();
		bar.gravity = reactions.gravity;
		holder.threadBar.setLayoutParams(bar);
		drawReactions(holder.reactions, poll.event, poll.reactions, primary);
		boolean threaded = poll.threadCount > 0;
		holder.threadBar.setVisibility(threaded ? View.VISIBLE : View.GONE);
		holder.threadBar.setOnClickListener(threaded ? view -> listener.onThreadClick(TimelineRows.replyTarget(poll)) : null);
		if (threaded) {
			String count = context.getResources().getQuantityString(R.plurals.thread_replies, poll.threadCount, poll.threadCount);
			holder.threadBar.setText("💬 " + count + (poll.threadSnippet == null || poll.threadSnippet.isEmpty() ? "" : " · " + poll.threadSender + ": " + poll.threadSnippet));
			holder.threadBar.setTextColor(primary);
		}
	}

	private void drawReactions(LinearLayout into, EventEntity target, Map<String, TimelineRows.Reaction> reactions, int primary) {
		Context context = into.getContext();

		String[] before = (String[]) into.getTag(ru.rezvorck.valence.ui.Motion.REACTION_KEYS);
		boolean sameMessage = before != null && before.length > 0 && before[0].equals(target.eventId);
		java.util.Set<String> beforeKeys = new java.util.HashSet<>();
		if (sameMessage) {
			beforeKeys.addAll(java.util.Arrays.asList(before).subList(1, before.length));
		}
		String[] now = new String[reactions.size() + 1];
		now[0] = target.eventId;
		int at = 1;
		for (String key : reactions.keySet()) {
			now[at++] = key;
		}
		into.setTag(ru.rezvorck.valence.ui.Motion.REACTION_KEYS, now);
		into.removeAllViews();
		into.setVisibility(reactions.isEmpty() ? View.GONE : View.VISIBLE);
		for (TimelineRows.Reaction reaction : reactions.values()) {
			TextView chip = (TextView) LayoutInflater.from(context).inflate(R.layout.reaction, into, false);
			chip.setText(reaction.key + " " + reaction.count);
			chip.setBackgroundResource(reaction.mine ? R.drawable.bg_reaction_mine : R.drawable.bg_reaction);
			chip.setTextColor(reaction.mine ? Color.WHITE : primary);
			chip.setOnClickListener(view -> {
				ru.rezvorck.valence.ui.Motion.pop(view);
				listener.onReactionClick(target, reactions, reaction);
			});
			into.addView(chip);
			if (sameMessage && !beforeKeys.contains(reaction.key)) {
				ru.rezvorck.valence.ui.Motion.appear(chip);
			}
		}
	}

	private void drawOptions(PollHolder holder, TimelineRows.Poll poll, int primary, int secondary, int chosen, int dp, boolean own) {
		Context context = holder.itemView.getContext();
		for (TimelineRows.Poll.Option option : poll.options) {
			boolean mine = poll.myVotes.contains(option.id());
			String text = option.text();
			if (poll.counts() && poll.voters > 0) {
				text += "  ·  " + Math.round(100f * option.votes() / poll.voters) + "%";
			}

			android.widget.LinearLayout line = new android.widget.LinearLayout(context);
			line.setOrientation(android.widget.LinearLayout.HORIZONTAL);
			line.setGravity(Gravity.CENTER_VERTICAL);
			line.setPadding(10 * dp, 7 * dp, 10 * dp, 7 * dp);
			line.setBackgroundResource(R.drawable.bg_poll_option);

			line.setBackgroundTintList(ColorStateList.valueOf(own ? (chosen & 0x00FFFFFF) | 0x1F000000 : Screens.glass(context)));
			ImageView mark = new ImageView(context);

			boolean several = poll.maxSelections > 1;
			mark.setImageResource(several ? (mine ? R.drawable.ic_check_box : R.drawable.ic_check_box_blank) : mine ? R.drawable.ic_radio_checked : R.drawable.ic_radio_unchecked);
			mark.setImageTintList(ColorStateList.valueOf(mine ? chosen : secondary));
			android.widget.LinearLayout.LayoutParams markPlace = new android.widget.LinearLayout.LayoutParams(20 * dp, 20 * dp);
			markPlace.setMarginEnd(8 * dp);
			line.addView(mark, markPlace);
			TextView words = new TextView(context);
			words.setText(text);
			words.setTextColor(mine ? chosen : primary);
			words.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15);
			ru.rezvorck.valence.ui.Fonts.style(words, mine && own ? Typeface.BOLD : Typeface.NORMAL);

			line.addView(words, new android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
			if (!poll.ended) {
				line.setOnClickListener(view -> listener.onPollVote(poll, option.id()));
			}
			android.widget.LinearLayout.LayoutParams margins = new android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
			margins.topMargin = 6 * dp;
			holder.options.addView(line, margins);
		}
		String footer = poll.ended ? context.getString(R.string.poll_ended)
						: poll.counts() ? context.getResources().getQuantityString(R.plurals.poll_votes, poll.voters, poll.voters)
						: context.getString(R.string.poll_results_later);
		holder.footer.setText(footer);
	}

	static final class CallHolder extends RecyclerView.ViewHolder {
		final ImageView icon;
		final TextView text;

		CallHolder(View itemView) {
			super(itemView);
			icon = itemView.findViewById(R.id.icon);
			text = itemView.findViewById(android.R.id.text1);
		}
	}

	static final class TextHolder extends RecyclerView.ViewHolder {
		final TextView view;

		TextHolder(View itemView, int id) {
			super(itemView);
			view = itemView.findViewById(id);
		}
	}

	static final class Holder extends RecyclerView.ViewHolder {
		final LinearLayout container;
		final View bubble;
		final View senderRow;
		final AvatarView avatar;
		final TextView sender;
		final View replyBox;
		final View replyBar;
		final TextView replySender;
		final TextView replyText;
		final View play;
		@Nullable
		final BubbleTextView body;

		@Nullable
		final BubbleTextView caption;

		@Nullable
		final TextView time;
		final LinearLayout reactions;
		final TextView threadBar;
		final TextView pinnedBadge;
		@Nullable
		final ImageView image;
		@Nullable
		final View fileBlock;
		@Nullable
		final TextView fileName;
		@Nullable
		final TextView fileSize;

		@Nullable
		final View fileDisc;
		@Nullable
		final android.widget.ImageView fileIcon;

		@Nullable
		final View audioBlock;
		@Nullable
		final android.widget.ImageView audioPlay;
		@Nullable
		final WaveformView waveform;
		@Nullable
		final TextView clock;
		@Nullable
		final TextView speed;

		@Nullable
		String boundAudio;
		@Nullable
		AudioPlayer.Row audioRow;

		Holder(View itemView) {
			super(itemView);
			container = itemView.findViewById(R.id.container);
			bubble = itemView.findViewById(R.id.bubble);
			senderRow = itemView.findViewById(R.id.sender_row);
			avatar = itemView.findViewById(R.id.avatar);
			sender = itemView.findViewById(R.id.sender);
			replyBox = itemView.findViewById(R.id.reply_box);
			replyBar = itemView.findViewById(R.id.reply_bar);
			replySender = itemView.findViewById(R.id.reply_sender);
			replyText = itemView.findViewById(R.id.reply_text);
			play = itemView.findViewById(R.id.play);
			body = itemView.findViewById(R.id.body);
			if (body != null) {
				body.setTextIsSelectable(true);
			}
			caption = itemView.findViewById(R.id.caption);
			if (caption != null) {
				caption.setTextIsSelectable(true);
			}
			time = itemView.findViewById(R.id.time);
			reactions = itemView.findViewById(R.id.reactions);
			threadBar = itemView.findViewById(R.id.thread_bar);
			pinnedBadge = itemView.findViewById(R.id.pinned_badge);
			image = itemView.findViewById(R.id.image);
			fileBlock = itemView.findViewById(R.id.file_block);
			fileName = itemView.findViewById(R.id.file_name);
			fileSize = itemView.findViewById(R.id.file_size);
			fileDisc = itemView.findViewById(R.id.file_disc);
			fileIcon = itemView.findViewById(R.id.file_icon);
			audioBlock = itemView.findViewById(R.id.audio_block);
	audioPlay = itemView.findViewById(R.id.audio_play);
			waveform = itemView.findViewById(R.id.waveform);
			clock = itemView.findViewById(R.id.audio_clock);
			speed = itemView.findViewById(R.id.speed);
		}
	}
}
