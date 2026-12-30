package ru.rezvorck.valence.ui.room;

import android.app.Activity;
import android.content.Context;
import android.graphics.Typeface;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;
import ru.rezvorck.valence.media.ImageLoader;
import ru.rezvorck.valence.ui.Screens;
import ru.rezvorck.valence.ui.shared.AvatarView;

public final class ForumRoomsAdapter extends RecyclerView.Adapter<ForumRoomsAdapter.Holder> {
	private final ImageLoader images;
	private List<TimelineRows.ForumRoom> rows = new ArrayList<>();

	public ForumRoomsAdapter(ImageLoader images) {
		this.images = images;
	}

	public void submit(List<TimelineRows.ForumRoom> next) {
		List<TimelineRows.ForumRoom> previous = rows;
		rows = next;
		DiffUtil.DiffResult diff = DiffUtil.calculateDiff(new DiffUtil.Callback() {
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
				return previous.get(oldPosition).room.roomId.equals(next.get(newPosition).room.roomId);
			}

			@Override
			public boolean areContentsTheSame(int oldPosition, int newPosition) {
				return previous.get(oldPosition).signature.equals(next.get(newPosition).signature);
			}
		});
		diff.dispatchUpdatesTo(this);
	}

	@NonNull
	@Override
	public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_room, parent, false));
	}

	@Override
	public void onBindViewHolder(@NonNull Holder holder, int position) {
		TimelineRows.ForumRoom row = rows.get(position);
		Context context = holder.itemView.getContext();
		ru.rezvorck.valence.data.RoomEntity room = row.room;
		holder.title.setText(row.title);
		holder.avatar.bind(images, row.avatarUrl, row.title);
		int accent = Screens.accentColor(context);
		int secondary = Screens.textColorSecondary(context);
		boolean unread = room.notificationCount > 0 || room.highlightCount > 0;
		boolean invite = ru.rezvorck.valence.matrix.model.Membership.INVITE.equals(room.membership);
		ru.rezvorck.valence.ui.Fonts.style(holder.title, unread || invite ? Typeface.BOLD : Typeface.NORMAL);
		holder.time.setText(Screens.time(row.timestamp));
		holder.time.setTextColor(unread ? accent : secondary);
		holder.pin.setVisibility(room.isFavorite ? View.VISIBLE : View.GONE);
		holder.muted.setVisibility(row.muted ? View.VISIBLE : View.GONE);
		holder.preview.setText(row.preview != null ? row.preview : room.topic != null && !room.topic.isBlank() ? room.topic : holder.preview.getContext().getString(R.string.preview_none));
		holder.preview.setTextColor(secondary);
		if (invite || unread) {
			holder.badge.setVisibility(View.VISIBLE);
			holder.badge.setText(invite ? "?" : String.valueOf(room.notificationCount));
			holder.badge.setBackgroundResource(room.highlightCount > 0 || invite ? R.drawable.bg_badge_highlight : R.drawable.bg_badge);
		} else {
			holder.badge.setVisibility(View.GONE);
		}
		holder.itemView.setOnClickListener(view -> context.startActivity(RoomActivity.intent(context, room.roomId)));
		holder.itemView.setOnLongClickListener(view -> {
			if (!(context instanceof Activity activity) || !ru.rezvorck.valence.matrix.model.Membership.JOIN.equals(room.membership)) {
				return false;
			}
			ru.rezvorck.valence.ui.home.RoomMenu.show(activity, ru.rezvorck.valence.app.ValenceApp.container(activity), room, row.muted, row.title);
			return true;
		});
	}

	@Override
	public int getItemCount() {
		return rows.size();
	}

	static final class Holder extends RecyclerView.ViewHolder {
		final AvatarView avatar;
		final android.widget.TextView title;
		final android.widget.TextView preview;
		final android.widget.TextView time;
		final android.widget.ImageView pin;
		final View muted;
		final android.widget.TextView badge;

		Holder(View itemView) {
			super(itemView);
			avatar = itemView.findViewById(R.id.avatar);
			title = itemView.findViewById(android.R.id.text1);
			preview = itemView.findViewById(android.R.id.text2);
			time = itemView.findViewById(R.id.time);
			pin = itemView.findViewById(R.id.pin);
			muted = itemView.findViewById(R.id.muted);
			badge = itemView.findViewById(R.id.badge);
		}
	}
}
