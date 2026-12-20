package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.Nullable;

public final class EthSwapPairRow extends ViewGroup {

	private boolean stacked;
	private boolean even;

	public EthSwapPairRow(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	boolean stacked() {
		return stacked;
	}

	void even(boolean on) {
		if (even == on) return;
		even = on;
		requestLayout();
	}

	static boolean cramped(View v) {
		if (v.getVisibility() != VISIBLE) return false;
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				if (cramped(g.getChildAt(i))) return true;
			}
			return false;
		}
		if (!(v instanceof TextView) || v.getLayoutParams().width > 0) {
			return false;
		}
		TextView t = (TextView) v;
		Layout l = t.getLayout();
		if (l == null || t.length() == 0) return false;
		int room = t.getMeasuredWidth() - t.getCompoundPaddingLeft()
				- t.getCompoundPaddingRight();
		CharSequence text = l.getText();
		int lines = l.getLineCount();
		for (int i = 0; i < lines; i++) {
			if (l.getEllipsisCount(i) > 0 || l.getLineMax(i) > room) return true;
			int end = l.getLineEnd(i);
			if (i < lines - 1 && end > 0 && end < text.length()
					&& !Character.isWhitespace(text.charAt(end - 1))
					&& !Character.isWhitespace(text.charAt(end))) {
				return true;
			}
		}
		return false;
	}

	@Override
	public LayoutParams generateLayoutParams(AttributeSet attrs) {
		return new MarginLayoutParams(getContext(), attrs);
	}

	@Override
	protected LayoutParams generateDefaultLayoutParams() {
		return new MarginLayoutParams(LayoutParams.WRAP_CONTENT,
				LayoutParams.WRAP_CONTENT);
	}

	@Override
	protected LayoutParams generateLayoutParams(LayoutParams p) {
		return new MarginLayoutParams(p);
	}

	@Override
	protected boolean checkLayoutParams(LayoutParams p) {
		return p instanceof MarginLayoutParams;
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int sides = getPaddingLeft() + getPaddingRight();
		int ends = getPaddingTop() + getPaddingBottom();
		if (getChildCount() != 2) {
			setMeasuredDimension(resolveSize(sides, widthSpec),
					resolveSize(ends, heightSpec));
			return;
		}
		int free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
		View first = getChildAt(0);
		View second = getChildAt(1);
		MarginLayoutParams gap = (MarginLayoutParams) second.getLayoutParams();
		first.measure(free, free);
		second.measure(free, free);
		int beside = first.getMeasuredWidth() + gap.getMarginStart()
				+ second.getMeasuredWidth();
		int room = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
				? beside
				: Math.max(0, MeasureSpec.getSize(widthSpec) - sides);
		if (even) {
			int half = MeasureSpec.makeMeasureSpec(Math.max(0,
					(room - gap.getMarginStart()) / 2), MeasureSpec.EXACTLY);
			first.measure(half, free);
			second.measure(half, free);
			stacked = cramped(first) || cramped(second);
		} else {
			int rest = room - gap.getMarginStart() - second.getMeasuredWidth();
			if (rest > 0) {
				first.measure(MeasureSpec.makeMeasureSpec(rest,
						MeasureSpec.EXACTLY), free);
			}
			stacked = rest <= 0 || cramped(first);
		}
		int height;
		if (stacked) {
			first.measure(MeasureSpec.makeMeasureSpec(room,
					MeasureSpec.EXACTLY), free);
			second.measure(MeasureSpec.makeMeasureSpec(room,
					even ? MeasureSpec.EXACTLY : MeasureSpec.AT_MOST), free);
			height = first.getMeasuredHeight() + gap.topMargin
					+ second.getMeasuredHeight();
		} else {
			height = Math.max(first.getMeasuredHeight(),
					second.getMeasuredHeight());
		}
		setMeasuredDimension(room + sides, resolveSize(Math.max(height + ends,
				getSuggestedMinimumHeight()), heightSpec));
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		if (getChildCount() != 2) return;
		View first = getChildAt(0);
		View second = getChildAt(1);
		MarginLayoutParams gap = (MarginLayoutParams) second.getLayoutParams();
		boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
		int left = getPaddingLeft();
		int right = r - l - getPaddingRight();
		int top = getPaddingTop();
		int inner = b - t - top - getPaddingBottom();
		if (stacked) {
			int used = first.getMeasuredHeight() + gap.topMargin
					+ second.getMeasuredHeight();
			int y = top + Math.max(0, (inner - used) / 2);
			place(first, rtl ? right - first.getMeasuredWidth() : left, y);
			place(second, rtl ? right - second.getMeasuredWidth() : left,
					y + first.getMeasuredHeight() + gap.topMargin);
			return;
		}
		place(first, rtl ? right - first.getMeasuredWidth() : left,
				even ? top : top + (inner - first.getMeasuredHeight()) / 2);
		place(second, rtl ? left : right - second.getMeasuredWidth(),
				even ? top : top + (inner - second.getMeasuredHeight()) / 2);
	}

	private static void place(View v, int x, int y) {
		v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
	}
}
