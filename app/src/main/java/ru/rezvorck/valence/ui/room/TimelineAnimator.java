package ru.rezvorck.valence.ui.room;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

public final class TimelineAnimator extends DefaultItemAnimator {
	private static final long ADD_MS = 220;
	private static final long REMOVE_MS = 160;
	private static final long WATCHDOG_MS = 600;

	public TimelineAnimator() {
		setAddDuration(ADD_MS);
		setRemoveDuration(REMOVE_MS);
		setMoveDuration(0);
	}

	public void animateAdds(boolean animate) {
		adds = animate;
	}

	public void animateRemoves(boolean animate) {
		removes = animate;
	}

	private boolean adds = true;
	private boolean removes = true;

	private final Set<RecyclerView.ViewHolder> removing = new HashSet<>();
	private final Set<RecyclerView.ViewHolder> adding = new HashSet<>();

	@Override
	public boolean animateAdd(RecyclerView.ViewHolder holder) {
		if (!adds) {
			dispatchAddStarting(holder);
			dispatchAddFinished(holder);
			return false;
		}
		View view = holder.itemView;
		holder.itemView.animate().cancel();
		adding.add(holder);
		view.setAlpha(0f);
		view.setTranslationY(24f * view.getResources().getDisplayMetrics().density);
		view.animate().alpha(1f).translationY(0f).setDuration(ADD_MS).setInterpolator(new DecelerateInterpolator())
				.setListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationStart(Animator animator) {
						dispatchAddStarting(holder);
					}

					@Override
					public void onAnimationEnd(Animator animator) {
						finishAdd(holder, false);
					}

					@Override
					public void onAnimationCancel(Animator animator) {
						view.setTranslationY(0f);
						view.setAlpha(1f);
					}
				}).start();
		view.postDelayed(() -> finishAdd(holder, true), ADD_MS + WATCHDOG_MS);
		return true;
	}

	@Override
	public boolean animateChange(RecyclerView.ViewHolder oldHolder, RecyclerView.ViewHolder newHolder, int fromX, int fromY, int toX, int toY) {
		if (oldHolder != null && oldHolder != newHolder) {
			dispatchChangeStarting(oldHolder, true);
			dispatchChangeFinished(oldHolder, true);
		}
		if (newHolder != null) {
			dispatchChangeStarting(newHolder, false);
			dispatchChangeFinished(newHolder, false);
		}
		return false;
	}

	@Override
	public boolean animateRemove(RecyclerView.ViewHolder holder) {
		if (!removes) {
			dispatchRemoveStarting(holder);
			dispatchRemoveFinished(holder);
			return false;
		}
		View view = holder.itemView;
		holder.itemView.animate().cancel();
		removing.add(holder);
		view.animate().alpha(0f).setDuration(REMOVE_MS).setInterpolator(new AccelerateInterpolator())
				.setListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationStart(Animator animator) {
						dispatchRemoveStarting(holder);
					}

					@Override
					public void onAnimationEnd(Animator animator) {
						finishRemoval(holder, false);
					}

					@Override
					public void onAnimationCancel(Animator animator) {
						view.setAlpha(1f);
					}
				}).start();
		view.postDelayed(() -> finishRemoval(holder, true), REMOVE_MS + WATCHDOG_MS);
		return true;
	}

	private void finishRemoval(RecyclerView.ViewHolder holder, boolean watchdog) {
		if (!removing.remove(holder)) {
			return;
		}
		holder.itemView.animate().cancel();
		holder.itemView.setAlpha(1f);
		if (watchdog) {
			ru.rezvorck.valence.util.Logger.w("Room", "a timeline row's removal animation did not end: finished by hand");
		}
		dispatchRemoveFinished(holder);
	}

	private void finishAdd(RecyclerView.ViewHolder holder, boolean watchdog) {
		if (!adding.remove(holder)) {
			return;
		}
		holder.itemView.animate().cancel();
		holder.itemView.setAlpha(1f);
		holder.itemView.setTranslationY(0f);
		if (watchdog) {
			ru.rezvorck.valence.util.Logger.w("Room", "a timeline row's appearance animation did not end: finished by hand");
		}
		dispatchAddFinished(holder);
	}

	@Override
	public boolean animateMove(RecyclerView.ViewHolder holder, int fromX, int fromY, int toX, int toY) {
		dispatchMoveFinished(holder);
		return false;
	}

	@Override
	public void endAnimation(RecyclerView.ViewHolder item) {
		item.itemView.animate().cancel();
		finishRemoval(item, false);
		finishAdd(item, false);
		item.itemView.setAlpha(1f);
		item.itemView.setTranslationY(0f);
		super.endAnimation(item);
	}

	@Override
	public void endAnimations() {
		for (RecyclerView.ViewHolder holder : new ArrayList<>(removing)) {
			holder.itemView.animate().cancel();
			finishRemoval(holder, false);
		}
		for (RecyclerView.ViewHolder holder : new ArrayList<>(adding)) {
			holder.itemView.animate().cancel();
			finishAdd(holder, false);
		}
		super.endAnimations();
	}
}
