package com.professor.zerion.android.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import com.professor.zerion.android.util.UiUtils;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import androidx.annotation.AttrRes;

import static android.os.Build.VERSION.SDK_INT;
import static android.view.MotionEvent.FLAG_WINDOW_IS_OBSCURED;
import static android.view.MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED;

@NotNullByDefault
public class TapSafeFrameLayout extends FrameLayout {

	static final int PARTLY_COVERED_HIDDEN_FROM_SDK = 31;

	@Nullable
	private OnTapFilteredListener listener;

	public TapSafeFrameLayout(Context context) {
		super(context);
		UiUtils.setFilterTouchesWhenObscured(this, false);
	}

	public TapSafeFrameLayout(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		UiUtils.setFilterTouchesWhenObscured(this, false);
	}

	public TapSafeFrameLayout(Context context, @Nullable AttributeSet attrs,
			@AttrRes int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		UiUtils.setFilterTouchesWhenObscured(this, false);
	}

	public void setOnTapFilteredListener(OnTapFilteredListener listener) {
		this.listener = listener;
	}

	public static void refusePartlyCoveredTaps(View button,
			@Nullable OnTapFilteredListener listener) {
		button.setOnTouchListener((touched, e) -> {
			if (!partlyCovered(e.getFlags(), SDK_INT)) return false;
			if (e.getActionMasked() == MotionEvent.ACTION_DOWN
					&& listener != null) {
				listener.shouldAllowTap();
			}
			return true;
		});
	}

	static boolean partlyCovered(int flags, int sdk) {
		return sdk < PARTLY_COVERED_HIDDEN_FROM_SDK
				&& (flags & FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0;
	}

	@Override
	public boolean onFilterTouchEventForSecurity(MotionEvent e) {
		boolean obscured = (e.getFlags() & FLAG_WINDOW_IS_OBSCURED) != 0;
		if (obscured && listener != null) return listener.shouldAllowTap();
		else return !obscured;
	}

	public interface OnTapFilteredListener {
		boolean shouldAllowTap();
	}
}
