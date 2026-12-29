package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.json.Json;
import ru.rezvorck.valence.json.JsonArray;
import ru.rezvorck.valence.json.JsonObject;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.util.Logger;

public class CreatePollActivity extends BaseActivity {
	private static final String TAG = "Room";
	private static final String ROOM = "room";
	private static final String EXTRA_META = "meta";
	private static final int MAX_OPTIONS = 10;

	private String roomId;
	private String meta;
	private EditText question;
	private LinearLayout options;
	private TextView votesMinus;
	private TextView votesPlus;
	private TextView votesValue;
	private android.widget.Switch hide;
	private final List<EditText> fields = new ArrayList<>();
	private int votes = 1;

	public static Intent intent(Context context, String roomId, JsonObject meta) {
		return new Intent(context, CreatePollActivity.class).putExtra(ROOM, roomId).putExtra(EXTRA_META, meta == null ? null : meta.write());
	}

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		roomId = getIntent().getStringExtra(ROOM);
		meta = getIntent().getStringExtra(EXTRA_META);
		if (roomId == null || container().sessions().get() == null) {
			finish();
			return;
		}
		setContentView(R.layout.activity_create_poll);
		header(R.string.poll_title);
		question = findViewById(R.id.question);
		Screens.glassField(question, this);
		options = findViewById(R.id.options);
		votesMinus = findViewById(R.id.votes_minus);
		votesPlus = findViewById(R.id.votes_plus);
		votesValue = findViewById(R.id.votes_value);
		hide = findViewById(R.id.hide_switch);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		findViewById(R.id.add_answer).setOnClickListener(view -> {
			if (fields.size() < MAX_OPTIONS) {
				addOption();
			}
		});
		votesMinus.setOnClickListener(view -> setVotes(votes - 1));
		votesPlus.setOnClickListener(view -> setVotes(votes + 1));
		findViewById(R.id.button_create).setOnClickListener(view -> create());
		addOption();
		addOption();
		question.requestFocus();
		((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(question, 0);
	}

	private void addOption() {
		Context context = this;
		LinearLayout row = new LinearLayout(context);
		row.setOrientation(LinearLayout.HORIZONTAL);
		row.setGravity(Gravity.CENTER_VERTICAL);

		LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
		rowParams.bottomMargin = Screens.dp(context, 10);
		row.setLayoutParams(rowParams);
		EditText field = new EditText(context);
		field.setBackgroundResource(R.drawable.bg_input);
		Screens.glassField(field, context);
		field.setSingleLine(true);
		field.setGravity(Gravity.CENTER_VERTICAL);
		field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
		field.setPadding(Screens.dp(context, 14), 0, Screens.dp(context, 14), 0);
		field.setHintTextColor(Screens.textColorSecondary(context));
		field.setTextColor(Screens.textColorPrimary(context));
		field.setTextSize(16);
		LinearLayout.LayoutParams fieldParams = new LinearLayout.LayoutParams(0, Screens.dp(context, 52), 1f);
		row.addView(field, fieldParams);
		android.widget.ImageButton bin = new android.widget.ImageButton(context, null, android.R.attr.borderlessButtonStyle);

		int inset = Screens.dp(context, 14);
		bin.setPadding(inset, inset, inset, inset);
		bin.setImageResource(R.drawable.ic_delete);
		bin.setImageTintList(android.content.res.ColorStateList.valueOf(Screens.textColorSecondary(context)));
		bin.setContentDescription(getText(R.string.poll_remove_answer));
		bin.setVisibility(fields.size() < 2 ? View.INVISIBLE : View.VISIBLE);
		bin.setOnClickListener(view -> removeOption(field));
		LinearLayout.LayoutParams binParams = new LinearLayout.LayoutParams(Screens.dp(context, 48), Screens.dp(context, 48));
		row.addView(bin, binParams);
		options.addView(row);
		fields.add(field);
		field.setTag(bin);
		rehint();
		setVotes(votes);
		((InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE)).showSoftInput(field, 0);
	}

	private void removeOption(EditText field) {
		if (fields.size() <= 2) {
			return;
		}
		ViewGroup row = (ViewGroup) field.getParent();
		options.removeView(row);
		fields.remove(field);
		rehint();
		setVotes(Math.min(votes, fields.size()));
	}

	private void rehint() {
		for (int i = 0; i < fields.size(); i++) {
			fields.get(i).setHint(getString(R.string.poll_answer_hint, i + 1));
			fields.get(i).getTag();
			((View) fields.get(i).getTag()).setVisibility(i < 2 ? View.INVISIBLE : View.VISIBLE);
		}
	}

	private void setVotes(int value) {
		votes = Math.max(1, Math.min(value, Math.max(1, fields.size())));
		votesValue.setText(String.valueOf(votes));
		float faded = 0.35f;
		votesMinus.setAlpha(votes <= 1 ? faded : 1f);
		votesPlus.setAlpha(votes >= fields.size() ? faded : 1f);
	}

	private void create() {
		String text = question.getText().toString().trim();
		List<String> answers = new ArrayList<>();
		for (EditText field : fields) {
			String option = field.getText().toString().trim();
			if (!option.isEmpty()) {
				answers.add(option);
			}
		}
		if (text.isEmpty() || answers.size() < 2) {
			Toast.makeText(this, R.string.poll_need_question, Toast.LENGTH_SHORT).show();
			return;
		}

		JsonArray list = Json.array();
		for (int i = 0; i < answers.size(); i++) {
			list.add(Json.object().put("id", "answer-" + (i + 1)).put("org.matrix.msc1767.text", answers.get(i)));
		}
		JsonObject start = Json.object()
				.put("question", Json.object().put("org.matrix.msc1767.text", text))
				.put("kind", hide.isChecked() ? "org.matrix.msc3381.poll.undisclosed" : "org.matrix.msc3381.poll.disclosed")
				.put("max_selections", Math.min(votes, answers.size()))
				.put("answers", list);
		JsonObject content = Json.object().put("org.matrix.msc3381.poll.start", start).put("org.matrix.msc1767.text", text);
		if (meta != null) {
			content.putAll(Json.parse(meta).asObject());
		}
		String self = container().sessions().get().userId();
		container().outbox().enqueue(roomId, "org.matrix.msc3381.poll.start", content, self);
		Logger.i(TAG, "a poll was created: " + text.length() + " chars of question, " + answers.size() + " answers, up to " + Math.min(votes, answers.size()) + " selectable"
				+ (hide.isChecked() ? ", votes hidden" : ""));
		finish();
	}
}
