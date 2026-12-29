package ru.rezvorck.valence.ui;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.PopupWindow;
import android.widget.TextView;

import androidx.annotation.DrawableRes;

import java.util.ArrayList;
import java.util.List;

import ru.rezvorck.valence.R;

public final class Menus {
	public record Item(@DrawableRes int icon, CharSequence title, Runnable action) {}

	private Menus() {}

	public static ListPopupWindow dropdown(Activity activity, View anchor, List<Item> items) {
		dismissShown();
		ListPopupWindow popup = new ListPopupWindow(activity);
		shown = popup;
		popup.setAdapter(new Adapter(activity, items));
		popup.setAnchorView(anchor);
		popup.setDropDownGravity(Gravity.END);

		int width = 0;
		for (Item item : items) {
			View row = android.view.LayoutInflater.from(activity).inflate(R.layout.item_menu, null, false);
			((android.widget.ImageView) row.findViewById(R.id.icon)).setImageResource(item.icon());
			((android.widget.TextView) row.findViewById(android.R.id.text1)).setText(item.title());
			row.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
			width = Math.max(width, row.getMeasuredWidth());
		}
		android.graphics.Rect background = new android.graphics.Rect();
		activity.getDrawable(R.drawable.bg_popup).getPadding(background);
		popup.setWidth(width > 0 ? width + background.left + background.right : ListPopupWindow.WRAP_CONTENT);
		popup.setHorizontalOffset(-Screens.dp(activity, 6));
		popup.setVerticalOffset(Screens.dp(activity, 2));
		popup.setBackgroundDrawable(activity.getDrawable(R.drawable.bg_popup));
		popup.setOnDismissListener(() -> { if (shown == popup) shown = null; });
		popup.setOnItemClickListener((parent, view, position, id) -> {
			popup.dismiss();
			items.get(position).action().run();
		});
		popup.show();
		return popup;
	}

	private static ListPopupWindow shown;

	public static boolean isShown() {
		return shown != null && shown.isShowing();
	}

	public static void dismissShown() {
		ListPopupWindow popup = shown;
		shown = null;
		if (popup != null && popup.isShowing()) {
			popup.dismiss();
		}
	}

	public static View rows(Context context, List<Item> items, Runnable onClose) {
		LinearLayout layout = new LinearLayout(context);
		layout.setOrientation(LinearLayout.VERTICAL);
		for (Item item : items) {
			View row = LayoutInflater.from(context).inflate(R.layout.item_menu, layout, false);
			((ImageView) row.findViewById(R.id.icon)).setImageResource(item.icon());
			((TextView) row.findViewById(android.R.id.text1)).setText(item.title());
			row.setOnClickListener(view -> {
				onClose.run();
				item.action().run();
			});
			layout.addView(row);
		}
		return layout;
	}

	public static PopupWindow window(View content, Runnable onDismiss) {
		PopupWindow window = new PopupWindow(content, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
		window.setOutsideTouchable(true);
		window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
		window.setAnimationStyle(R.style.Animation_Menu);
		window.setOnDismissListener(onDismiss::run);
		return window;
	}

	private static final class Adapter extends BaseAdapter {
		private final Context context;
		private final List<Item> items;

		Adapter(Context context, List<Item> items) {
			this.context = context;
			this.items = new ArrayList<>(items);
		}

		@Override
		public int getCount() {
			return items.size();
		}

		@Override
		public Item getItem(int position) {
			return items.get(position);
		}

		@Override
		public long getItemId(int position) {
			return position;
		}

		@Override
		public View getView(int position, View convertView, ViewGroup parent) {
			if (convertView == null) {
				convertView = LayoutInflater.from(context).inflate(R.layout.item_menu, parent, false);
			}
			Item item = items.get(position);
			((ImageView) convertView.findViewById(R.id.icon)).setImageResource(item.icon());
			((TextView) convertView.findViewById(android.R.id.text1)).setText(item.title());
			return convertView;
		}
	}
}
