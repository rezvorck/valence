package ru.rezvorck.valence.ui;

import android.view.MotionEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

import ru.rezvorck.valence.R;

public final class Motion {
	private static final long SHOW_MS = 220;
	private static final long HIDE_MS = 160;

	private Motion() {}

	public static void show(View view, boolean show) {
		show(view, show, 12f);
	}

	public static void show(View view, boolean show, float riseDp) {
		if (view == null) {
			return;
		}
		float rise = riseDp * view.getResources().getDisplayMetrics().density;
		boolean visible = view.getVisibility() == View.VISIBLE;
		view.animate().cancel();
		if (show == visible) {
			view.setAlpha(1f);
			view.setTranslationY(0f);
			return;
		}
		if (show) {
			view.setVisibility(View.VISIBLE);
			view.setAlpha(0f);
			view.setTranslationY(rise);
			view.animate().alpha(1f).translationY(0f).setDuration(SHOW_MS).setInterpolator(new DecelerateInterpolator()).start();
		} else {
			view.animate().alpha(0f).translationY(rise).setDuration(HIDE_MS).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
				view.setVisibility(View.GONE);
				view.setAlpha(1f);
				view.setTranslationY(0f);
			}).start();
		}
	}

	public static void scale(View view, boolean show) {
		if (view == null) {
			return;
		}
		boolean visible = view.getVisibility() == View.VISIBLE;
		view.animate().cancel();
		if (show == visible) {
			view.setAlpha(1f);
			view.setScaleX(1f);
			view.setScaleY(1f);
			return;
		}
		if (show) {
			view.setVisibility(View.VISIBLE);
			view.setAlpha(0f);
			view.setScaleX(0.6f);
			view.setScaleY(0.6f);
			view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(SHOW_MS).setInterpolator(new OvershootInterpolator(1.2f)).start();
		} else {
			view.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(HIDE_MS).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
				view.setVisibility(View.GONE);
				view.setAlpha(1f);
				view.setScaleX(1f);
				view.setScaleY(1f);
			}).start();
		}
	}

	public static void pop(View view) {
		if (view == null) {
			return;
		}
		view.animate().cancel();
		view.animate().scaleX(1.12f).scaleY(1.12f).setDuration(110).setInterpolator(new DecelerateInterpolator()).withEndAction(() -> view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(new OvershootInterpolator()).start()).start();
	}

	public static void appear(View view) {
		if (view == null) {
			return;
		}
		view.animate().cancel();
		view.setAlpha(0f);
		view.setScaleX(0.6f);
		view.setScaleY(0.6f);
		view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(new OvershootInterpolator(1.2f)).start();
	}

	public static void fab(View view, boolean show) {
		if (view == null) {
			return;
		}
		float down = view.getHeight() + 24f * view.getResources().getDisplayMetrics().density;
		boolean visible = view.getVisibility() == View.VISIBLE;
		view.animate().cancel();
		if (show == visible) {
			return;
		}
		if (show) {
			view.setVisibility(View.VISIBLE);
			view.setAlpha(0f);
			view.setTranslationY(down);
			view.setScaleX(0.6f);
			view.setScaleY(0.6f);
			view.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(new DecelerateInterpolator()).start();
		} else {
			view.animate().alpha(0f).translationY(down).scaleX(0.6f).scaleY(0.6f).setDuration(180).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
				view.setVisibility(View.GONE);
				view.setAlpha(1f);
				view.setTranslationY(0f);
				view.setScaleX(1f);
				view.setScaleY(1f);
			}).start();
		}
	}

	public static void swap(View outgoing, View incoming) {
		if (outgoing != null && outgoing.getVisibility() == View.VISIBLE) {
			outgoing.animate().cancel();
			outgoing.animate().alpha(0f).rotation(90f).scaleX(0.5f).scaleY(0.5f).setDuration(120).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
				outgoing.setVisibility(View.GONE);
				outgoing.setAlpha(1f);
				outgoing.setRotation(0f);
				outgoing.setScaleX(1f);
				outgoing.setScaleY(1f);
			}).start();
		}
		if (incoming != null) {
			incoming.animate().cancel();
			incoming.setVisibility(View.VISIBLE);
			incoming.setAlpha(0f);
			incoming.setRotation(-90f);
			incoming.setScaleX(0.5f);
			incoming.setScaleY(0.5f);
			incoming.animate().alpha(1f).rotation(0f).scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(new OvershootInterpolator(1.2f)).start();
		}
	}

	public static void press(View view) {
		if (view == null) {
			return;
		}
		view.setOnTouchListener((touched, event) -> {
			switch (event.getActionMasked()) {
				case MotionEvent.ACTION_DOWN -> touched.animate().scaleX(0.92f).scaleY(0.92f).setDuration(100).start();
				case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touched.animate().scaleX(1f).scaleY(1f).setDuration(160).setInterpolator(new OvershootInterpolator()).start();
				default -> {
				}
			}
			return false;
		});
	}

	public static boolean shown(View view) {
		return view != null && view.getVisibility() == View.VISIBLE;
	}

	public static final int REACTION_KEYS = R.id.reactions;
}
