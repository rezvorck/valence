package ru.rezvorck.valence.ui.room;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.Spanned;
import android.text.style.CharacterStyle;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.text.TextPaint;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import ru.rezvorck.valence.markdown.PillSpan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.shared.AvatarView;

final class MentionPicker {
	record Candidate(String userId, String name, String avatarUrl) {}

	static final class Mark extends CharacterStyle implements PillSpan.Pill {
		final String user;

		final int length;
		private final int background;

		Mark(String user, int length, int background) {
			this.user = user;
			this.length = length;
			this.background = background;
		}

		@Override
		public int background() {
			return background;
		}

		@Override
		public void updateDrawState(TextPaint ds) {
		}
	}

	private static final Pattern TOKEN = Pattern.compile("(?<![\\w@])@([^\\s@]{0,30})$");
	private static final int ROWS = 4;

	private final Activity activity;
	private final EditText input;
	private final BooleanSupplier roomAllowed;
	private final View strip;
	private final LinearLayout list;
	private final ImageLoader images;
	private final int pillBackground;
	private final int maxListHeight;
	private List<Candidate> members = List.of();

	private volatile String roomAvatar;
	private int tokenStart = -1;

	private boolean inserting;

	MentionPicker(Activity activity, EditText input, AppContainer container, BooleanSupplier roomAllowed) {
		this.activity = activity;
		this.input = input;
		this.roomAllowed = roomAllowed;
		images = new ImageLoader(activity, container.executors(), container.api());

		strip = activity.findViewById(R.id.mention_strip);
		list = activity.findViewById(R.id.mention_list);
		list.setOrientation(LinearLayout.VERTICAL);
		pillBackground = activity.getColor(R.color.mention_pill);
		maxListHeight = Screens.dp(activity, 64) * ROWS;
	}

	void roomAvatar(String avatarUrl) {
		roomAvatar = avatarUrl;
	}

	void members(List<Candidate> members) {
		List<Candidate> sorted = new ArrayList<>(members);
		sorted.sort(Comparator.comparing(Candidate::name, String.CASE_INSENSITIVE_ORDER));
		this.members = sorted;
		if (strip.getVisibility() == View.VISIBLE) {
			onChanged();
		}
	}

	void onChanged() {
		if (inserting) {
			return;
		}
		Editable text = input.getText();
		int cursor = input.getSelectionStart();
		Matcher token = cursor > 0 ? TOKEN.matcher(text.subSequence(0, cursor)) : null;
		if (token == null || !token.find()) {
			hide();
			return;
		}
		tokenStart = token.start();
		show(token.group(1));
	}

	void hide() {
		strip.setVisibility(View.GONE);
		tokenStart = -1;
	}

	void afterChanged() {
		if (inserting) {
			return;
		}
		Editable text = input.getText();
		for (Mark mark : text.getSpans(0, text.length(), Mark.class)) {
			int start = text.getSpanStart(mark);
			int end = text.getSpanEnd(mark);
			if (start < 0 || end <= start) {
				text.removeSpan(mark);
				continue;
			}
			if (end - start == mark.length) {
				continue;
			}
			inserting = true;
			try {
				int whole = end < text.length() && text.charAt(end) == ' ' ? end + 1 : end;
				text.delete(start, whole);
			} finally {
				inserting = false;
			}
			return;
		}
	}

	private void show(String query) {
		String needle = query.toLowerCase(Locale.ROOT);
		List<Candidate> found = new ArrayList<>();
		boolean room = roomAllowed.getAsBoolean() && (needle.isEmpty() || "room".startsWith(needle) || "@room".contains(needle));
		if (!room) {
			for (Candidate candidate : members) {
				String name = candidate.name().toLowerCase(Locale.ROOT);
				String local = candidate.userId().toLowerCase(Locale.ROOT);
				if (needle.isEmpty() || name.contains(needle) || local.contains(needle)) {
					found.add(candidate);
				}
			}
		}
		if (!room && found.isEmpty()) {
			hide();
			return;
		}
		list.removeAllViews();
		if (room) {
			list.addView(row(activity.getString(R.string.mention_whole_room), "@room", null, () -> insert("@room", "@room"), true));
		}
		for (Candidate candidate : found) {
			list.addView(row(candidate.name(), candidate.userId(), candidate.avatarUrl(), () -> insert("@" + candidate.name(), candidate.userId()), false));
		}
		int width = View.MeasureSpec.makeMeasureSpec(activity.getWindow().getDecorView().getWidth(), View.MeasureSpec.EXACTLY);
		list.measure(width, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));

		strip.getLayoutParams().height = Math.min(list.getMeasuredHeight(), maxListHeight);
		strip.requestLayout();
		strip.setVisibility(View.VISIBLE);
		strip.scrollTo(0, 0);
	}

	private View row(String name, String detail, String avatarUrl, Runnable onPick, boolean wholeRoom) {
		View view = LayoutInflater.from(activity).inflate(R.layout.item_pick, list, false);
		view.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
		AvatarView avatar = view.findViewById(R.id.avatar);
		if (wholeRoom && roomAvatar != null) {
			avatar.bind(images, roomAvatar, name);
		} else if (wholeRoom) {
			ViewGroup parent = (ViewGroup) avatar.getParent();
			int index = parent.indexOfChild(avatar);
			android.widget.ImageView icon = new android.widget.ImageView(activity);
			icon.setLayoutParams(avatar.getLayoutParams());
			icon.setImageDrawable(activity.getDrawable(R.drawable.ic_group));
			icon.setImageTintList(android.content.res.ColorStateList.valueOf(Screens.accentColor(activity)));
			parent.removeView(avatar);
			parent.addView(icon, index);
		} else {
			avatar.bind(images, avatarUrl, name);
		}
		((TextView) view.findViewById(R.id.name)).setText(name);
		((TextView) view.findViewById(R.id.id)).setText(detail);
		view.setOnClickListener(v -> onPick.run());
		return view;
	}

	private void insert(String label, String user) {
		Editable text = input.getText();
		int end = input.getSelectionStart();
		int start = tokenStart;
		if (start < 0 || end < start || end > text.length()) {
			hide();
			return;
		}
		inserting = true;
		try {
			text.replace(start, end, label + " ");
		} finally {
			inserting = false;
		}
		tokenStart = -1;
		int pillEnd = start + label.length();
		int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
		text.setSpan(new Mark(user, label.length(), pillBackground), start, pillEnd, flags);
		text.setSpan(new StyleSpan(Typeface.BOLD), start, pillEnd, flags);
		text.setSpan(new ForegroundColorSpan(activity.getColor(R.color.mention_text)), start, pillEnd, flags);
		input.invalidate();
		input.setSelection(Math.min(pillEnd + 1, text.length()));
		hide();
	}

	static String plainBody(Editable text) {
		StringBuilder out = new StringBuilder();
		int copied = 0;
		for (Mark mark : text.getSpans(0, text.length(), Mark.class)) {
			int start = text.getSpanStart(mark);
			int end = text.getSpanEnd(mark);
			if (start < copied || end <= start) {
				continue;
			}
			out.append(text, copied, start).append(mark.user);
			copied = end;
		}
		out.append(text, copied, text.length());
		return out.toString();
	}
}
