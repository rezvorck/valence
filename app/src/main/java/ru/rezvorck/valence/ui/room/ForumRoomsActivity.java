package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.app.AppContainer;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.BaseActivity;
import ru.rezvorck.valence.util.Live;

public final class ForumRoomsActivity extends BaseActivity {
	public static final String EXTRA_SPACE = "space";

	private AppContainer container;
	private String spaceId;
	private ForumRoomsAdapter adapter;
	private Live.Observer<Long> eventsWatcher;
	private Live.Observer<Long> roomsWatcher;
	private boolean loading;

	public static Intent intent(Context context, String spaceId) {
		return new Intent(context, ForumRoomsActivity.class).putExtra(EXTRA_SPACE, spaceId);
	}

	@Override
	protected void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		setContentView(R.layout.activity_forum_rooms);
		header(R.string.space_rooms_row);
		container = container();
		spaceId = getIntent().getStringExtra(EXTRA_SPACE);
		findViewById(R.id.button_back).setOnClickListener(view -> finish());
		adapter = new ForumRoomsAdapter(new ImageLoader(this, container.executors(), container.api()));
		RecyclerView list = findViewById(R.id.list);
		list.setLayoutManager(new LinearLayoutManager(this));
		list.setAdapter(adapter);
		list.setItemAnimator(null);
		eventsWatcher = tick -> load();
		roomsWatcher = tick -> load();
		container.db().watch("events").observe(eventsWatcher);
		container.db().watch("rooms").observe(roomsWatcher);
		load();
	}

	private void load() {
		if (loading || container.sessions().get() == null) {
			return;
		}
		loading = true;
		String self = container.sessions().get().userId();
		String forum = spaceId;
		container.executors().db.execute(() -> {
			List<TimelineRows.ForumRoom> rows = new TimelineRows(container.database()).forumRooms(this, forum, self);
			container.executors().postToMain(() -> {
				loading = false;
				if (!isFinishing()) {
					adapter.submit(rows);
				}
			});
		});
	}

	@Override
	protected void onDestroy() {
		container.db().watch("events").removeObserver(eventsWatcher);
		container.db().watch("rooms").removeObserver(roomsWatcher);
		super.onDestroy();
	}
}
