package ru.rezvorck.valence.ui.room;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.widget.EditText;

import ru.rezvorck.valence.markdown.PillSpan;

public final class ComposerEditText extends EditText {
	public static final class PreviewBold extends android.text.style.StyleSpan {
		public PreviewBold() {
			super(Typeface.BOLD);
		}
	}

	public static final class PreviewItalic extends android.text.style.StyleSpan {
		public PreviewItalic() {
			super(Typeface.ITALIC);
		}
	}

	public static final class PreviewUnderline extends android.text.style.UnderlineSpan {
	}

	public static final class PreviewStrike extends android.text.style.StrikethroughSpan {
	}

	public static final class PreviewCode extends android.text.style.TypefaceSpan {
		public PreviewCode() {
			super("monospace");
		}
	}

	public static final class PreviewDim extends android.text.style.ForegroundColorSpan {
		public PreviewDim(int colour) {
			super(colour);
		}
	}

	public static final class PreviewSize extends android.text.style.RelativeSizeSpan {
		public PreviewSize(float proportion) {
			super(proportion);
		}
	}

	public static final Class<?>[] PREVIEW = {PreviewBold.class, PreviewItalic.class, PreviewUnderline.class, PreviewStrike.class, PreviewCode.class, PreviewDim.class, PreviewSize.class};

	public ComposerEditText(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	private Runnable whenFocused;

	public void runWhenFocused(Runnable action) {
		if (hasWindowFocus()) {
			action.run();
			return;
		}
		whenFocused = action;
	}

	@Override
	public void onWindowFocusChanged(boolean hasWindowFocus) {
		super.onWindowFocusChanged(hasWindowFocus);
		if (hasWindowFocus && whenFocused != null) {
			Runnable action = whenFocused;
			whenFocused = null;

			post(action);
		}
	}

	@Override
	protected void onDraw(Canvas canvas) {
		PillSpan.drawPills(this, canvas);
		super.onDraw(canvas);
	}
}
