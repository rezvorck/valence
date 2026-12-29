package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.data.RoomEntity;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.SearchText;
import ru.rezvorck.valence.ui.home.RoomPreview;
import ru.rezvorck.valence.ui.shared.AvatarView;

public final class ForwardPickerActivity extends BaseActivity {
	public static final String EXTRA_ROOM_IDS = "roomIds";

	public static Intent intent(Context context) {
		return new Intent(context, ForwardPickerActivity.class);
	}

	private record Choice(String roomId, String title, String avatarUrl) {}

	private final List<Choice> all = new ArrayList<>();
	private final Adapter adapter = new Adapter();
	private final Set<String> chosen = new LinkedHashSet<>();
	private ImageLoader images;
	private EditText search;
	private TextView title;
	private ImageButton send;
	private boolean selecting;

	@Override
	protected void onCreate(@Nullable Bundle savedInstanceState) {
		super.onCreate(savedInstanceState);
		setContentView(R.layout.activity_forward_picker);
		header(R.string.forward_to);
		title = findViewById(R.id.title);
		send = findViewById(R.id.send);
		findViewById(R.id.button_back).setOnClickListener(view -> {
			if (selecting) {
				stopSelection();
			} else {
				finish();
			}
		});
		send.setOnClickListener(view -> {
			if (!chosen.isEmpty()) {
				answer(new ArrayList<>(chosen));
			}
		});
		RecyclerView list = findViewById(R.id.rooms);
		list.setLayoutManager(new LinearLayoutManager(this));
		list.setAdapter(adapter);
		search = findViewById(R.id.search);

		Screens.glassField(search, this);
		search.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

			@Override
			public void onTextChanged(CharSequence s, int start, int before, int count) {
				show(s.toString());
			}

			@Override
			public void afterTextChanged(Editable s) {}
		});
		AppContainer container = container();
		images = new ImageLoader(this, container.executors(), container.api());
		container.executors().db.execute(() -> {
			List<RoomEntity> rooms = new ArrayList<>();
			for (RoomEntity room : container.database().rooms().joinedOrInvited()) {
				if (ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(room.membership)) {
					rooms.add(room);
				}
			}
			rooms.sort((a, b) -> Long.compare(b.lastEventTs, a.lastEventTs));
			List<Choice> loaded = new ArrayList<>();
			String self = container.sessions().get() == null ? "" : container.sessions().get().userId();
			for (RoomEntity room : rooms) {
				RoomPreview.Title name = RoomPreview.title(room, container.database().roomMembers().ofRoom(room.roomId), self);
				loaded.add(new Choice(room.roomId, name.name(), name.avatarUrl()));
			}
			container.executors().postToMain(() -> {
				if (isFinishing() || isDestroyed()) {
					return;
				}
				all.clear();
				all.addAll(loaded);
				show(search.getText().toString());
			});
		});
	}

	@Override
	public void onBackPressed() {
		if (selecting) {
			stopSelection();
			return;
		}
		super.onBackPressed();
	}

	private void show(String query) {
		String needle = SearchText.normalize(query);
		List<Choice> shown = new ArrayList<>();
		for (Choice choice : all) {
			if (needle.isEmpty() || SearchText.matches(choice.title(), needle)) {
				shown.add(choice);
			}
		}
		adapter.submit(shown);
	}

	private void answer(Choice choice) {
		List<String> ids = new ArrayList<>();
		ids.add(choice.roomId());
		answer(ids);
	}

	private void answer(List<String> roomIds) {
		setResult(RESULT_OK, new Intent().putStringArrayListExtra(EXTRA_ROOM_IDS, new ArrayList<>(roomIds)));
		finish();
	}

	private void toggle(Choice choice) {
		if (!selecting) {
			selecting = true;
			chosen.add(choice.roomId());
		} else if (!chosen.remove(choice.roomId())) {
			chosen.add(choice.roomId());
		}
		if (chosen.isEmpty()) {
			stopSelection();
			return;
		}
		title.setText(getString(R.string.selection_count, chosen.size()));
		send.setVisibility(View.VISIBLE);
		adapter.notifyDataSetChanged();
	}

	private void stopSelection() {
		selecting = false;
		chosen.clear();
		title.setText(R.string.forward_to);
		send.setVisibility(View.GONE);
		adapter.notifyDataSetChanged();
	}

	private final class Adapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
		private List<Choice> rows = new ArrayList<>();

		void submit(List<Choice> next) {
			rows = next;
			notifyDataSetChanged();
		}

		@NonNull
		@Override
		public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
			Context context = parent.getContext();
			View row = LayoutInflater.from(context).inflate(R.layout.item_pick, parent, false);

			android.widget.FrameLayout shell = new android.widget.FrameLayout(context);

			shell.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
			shell.addView(row);
			ImageView mark = new ImageView(context);
			mark.setTag("mark");
			int size = Screens.dp(context, 28);

			android.widget.FrameLayout.LayoutParams place = new android.widget.FrameLayout.LayoutParams(size, size, Gravity.END | Gravity.CENTER_VERTICAL);
			place.setMarginEnd(Screens.dp(context, 16));
			mark.setLayoutParams(place);
			mark.setElevation(Screens.dp(context, 4));
			shell.addView(mark);
			return new RecyclerView.ViewHolder(shell) {};
		}

		@Override
		public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
			Choice choice = rows.get(position);
			Context context = holder.itemView.getContext();
			AvatarView avatar = holder.itemView.findViewById(R.id.avatar);
			avatar.bind(images, choice.avatarUrl(), choice.title());
			((TextView) holder.itemView.findViewById(R.id.name)).setText(choice.title());
			holder.itemView.findViewById(R.id.id).setVisibility(View.GONE);
			ImageView mark = (ImageView) holder.itemView.findViewWithTag("mark");
			mark.setVisibility(selecting ? View.VISIBLE : View.GONE);
			boolean chosenHere = chosen.contains(choice.roomId());
			mark.setImageResource(chosenHere ? R.drawable.ic_check_circle_fill : R.drawable.ic_check_circle);
			mark.setImageTintList(android.content.res.ColorStateList.valueOf(chosenHere ? Screens.accentColor(context) : Screens.textColorSecondary(context)));
			holder.itemView.setOnClickListener(view -> {
				if (selecting) {
					toggle(choice);
				} else {
					answer(choice);
				}
			});
			holder.itemView.setOnLongClickListener(view -> {
				toggle(choice);
				return true;
			});
		}

		@Override
		public int getItemCount() {
			return rows.size();
		}
	}
}
