package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import java.util.function.Consumer;

import ru.rezvorck.valence.R;

public final class InlineEdit {
	private static InlineEdit current;

	private final Activity activity;
	private final ViewGroup row;
	private final View[] hidden;
	private final int[] shown;
	private final Runnable rearm;
	private final Consumer<String> save;
	private final int left;
	private final int top;
	private final int right;
	private final int bottom;
	private EditText field;

	private LinearLayout line;
	private ImageButton check;

	private InlineEdit(Activity activity, ViewGroup row, View[] hidden, Runnable rearm, Consumer<String> save) {
		this.activity = activity;
		this.row = row;
		this.hidden = hidden;
		this.shown = new int[hidden.length];
		for (int i = 0; i < hidden.length; i++) {
			shown[i] = hidden[i].getVisibility();
		}
		this.rearm = rearm;
		this.save = save;
		this.left = row.getPaddingLeft();
		this.top = row.getPaddingTop();
		this.right = row.getPaddingRight();
		this.bottom = row.getPaddingBottom();
	}

	public static InlineEdit start(Activity activity, ViewGroup row, View[] hidden, Runnable rearm, int hintRes, String text, boolean multiline, int inputType, int[] padding, boolean vertical, Consumer<String> save) {
		return start(activity, row, hidden, rearm, activity.getString(hintRes), text, multiline, inputType, padding, vertical, save);
	}

	public static InlineEdit start(Activity activity, ViewGroup row, View[] hidden, Runnable rearm, CharSequence hint, String text, boolean multiline, int inputType, int[] padding, boolean vertical, Consumer<String> save) {
		if (current != null) {
			current.finish();
		}
		InlineEdit edit = new InlineEdit(activity, row, hidden, rearm, save);
		for (View view : hidden) {
			view.setVisibility(View.GONE);
		}
		row.setPadding(Screens.dp(activity, padding[0]), Screens.dp(activity, padding[1]), Screens.dp(activity, padding[2]), Screens.dp(activity, padding[3]));
		edit.field = Screens.formField(activity, multiline);
		edit.field.setHint(hint);
		if (inputType != 0) {
			edit.field.setInputType(inputType);
		}
		edit.field.setText(text == null ? "" : text);
		edit.field.setSelection(edit.field.length());
		edit.field.setImeOptions(EditorInfo.IME_ACTION_DONE);
		edit.field.setOnEditorActionListener((view, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_DONE) {
				edit.save();
				return true;
			}
			return false;
		});
		int at = row.indexOfChild(hidden[0]);
		if (at < 0) {
			at = row.getChildCount();
		}
		if (vertical) {
			edit.line = new LinearLayout(activity);
			edit.line.setOrientation(LinearLayout.HORIZONTAL);
			edit.line.setGravity(android.view.Gravity.CENTER_VERTICAL);
			row.addView(edit.line, at, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			at = 0;
		}
		ViewGroup into = edit.line != null ? edit.line : row;
		into.addView(edit.field, at, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
		edit.check = new ImageButton(activity, null, android.R.attr.borderlessButtonStyle);
		edit.check.setImageResource(R.drawable.ic_check);
		edit.check.setImageTintList(ColorStateList.valueOf(Screens.textColorSecondary(activity)));

		int check = Screens.dp(activity, 36);
		edit.check.setPadding(check / 6, check / 6, check / 6, check / 6);
		edit.check.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);
		edit.check.setContentDescription(activity.getString(R.string.action_save));
		edit.check.setOnClickListener(view -> edit.save());
		LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(check, check);
		if (vertical) {
			checkParams.gravity = android.view.Gravity.CENTER_HORIZONTAL;
		}
		into.addView(edit.check, at + 1, checkParams);
		row.setOnClickListener(null);
		row.setClickable(false);
		current = edit;
		edit.field.requestFocus();
		edit.field.post(() -> {
			InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
			if (imm != null) {
				imm.showSoftInput(edit.field, InputMethodManager.SHOW_IMPLICIT);
			}
		});
		return edit;
	}

	public void finish() {
		if (current == this) {
			current = null;
		}
		InputMethodManager imm = (InputMethodManager) activity.getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null) {
			imm.hideSoftInputFromWindow(field.getWindowToken(), 0);
		}
		if (line != null) {
			row.removeView(line);
		} else {
			row.removeView(field);
			row.removeView(check);
		}
		row.setPadding(left, top, right, bottom);
		for (int i = 0; i < hidden.length; i++) {
			hidden[i].setVisibility(shown[i]);
		}
		if (rearm != null) {
			row.setClickable(true);
			row.setOnClickListener(view -> rearm.run());
		}
	}

	public void save() {
		String text = field.getText().toString().trim();
		finish();
		save.accept(text);
	}

	public static boolean finishCurrent() {
		if (current == null) {
			return false;
		}
		current.finish();
		return true;
	}
}
