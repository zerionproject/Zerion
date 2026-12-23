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
	private boolean refusePartlyCovered;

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

	public void setRefusePartlyCovered(boolean refuse) {
		refusePartlyCovered = refuse;
	}

	public static void refuseCoveredTaps(View button,
			@Nullable OnTapFilteredListener listener) {
		button.setOnTouchListener((touched, e) -> {
			if (!covered(e.getFlags(), true, SDK_INT)) return false;
			if (e.getActionMasked() == MotionEvent.ACTION_DOWN
					&& listener != null) {
				listener.shouldAllowTap();
			}
			return true;
		});
	}

	static boolean covered(int flags, boolean refusePartlyCovered, int sdk) {
		if ((flags & FLAG_WINDOW_IS_OBSCURED) != 0) return true;
		return refusePartlyCovered && sdk < PARTLY_COVERED_HIDDEN_FROM_SDK
				&& (flags & FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0;
	}

	@Override
	public boolean onFilterTouchEventForSecurity(MotionEvent e) {
		boolean obscured =
				covered(e.getFlags(), refusePartlyCovered, SDK_INT);
		if (!obscured) return true;
		if (listener == null) return false;
		boolean allowed = listener.shouldAllowTap();
		return allowed && !refusePartlyCovered;
	}

	public interface OnTapFilteredListener {
		boolean shouldAllowTap();
	}
}
