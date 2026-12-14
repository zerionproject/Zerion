package com.professor.zerion.android.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import androidx.annotation.UiThread;

@UiThread
public class TileGrid extends ViewGroup {

	private static final int COLUMNS = 3;

	private final int gap;

	public TileGrid(Context context) {
		this(context, null);
	}

	public TileGrid(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		gap = Math.round(8 * context.getResources().getDisplayMetrics()
				.density);
	}

	private List<View> shown() {
		List<View> out = new ArrayList<>();
		for (int i = 0; i < getChildCount(); i++) {
			View child = getChildAt(i);
			if (child.getVisibility() != GONE) out.add(child);
		}
		return out;
	}

	private int cellWidth(int width) {
		int inner = width - getPaddingLeft() - getPaddingRight()
				- gap * (COLUMNS - 1);
		return Math.max(0, inner / COLUMNS);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getSize(widthSpec);
		int cell = cellWidth(width);
		List<View> shown = shown();
		int height = getPaddingTop() + getPaddingBottom();
		for (int start = 0; start < shown.size(); start += COLUMNS) {
			int end = Math.min(shown.size(), start + COLUMNS);
			int row = 0;
			for (int i = start; i < end; i++) {
				View child = shown.get(i);
				child.measure(MeasureSpec.makeMeasureSpec(cell,
						MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0,
						MeasureSpec.UNSPECIFIED));
				row = Math.max(row, child.getMeasuredHeight());
			}
			for (int i = start; i < end; i++) {
				shown.get(i).measure(MeasureSpec.makeMeasureSpec(cell,
						MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(row,
						MeasureSpec.EXACTLY));
			}
			height += row;
			if (start > 0) height += gap;
		}
		setMeasuredDimension(width, resolveSize(height, heightSpec));
	}

	@Override
	protected void onLayout(boolean changed, int l, int t, int r, int b) {
		int cell = cellWidth(r - l);
		boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
		List<View> shown = shown();
		int top = getPaddingTop();
		for (int start = 0; start < shown.size(); start += COLUMNS) {
			int end = Math.min(shown.size(), start + COLUMNS);
			int row = 0;
			for (int i = start; i < end; i++) {
				View child = shown.get(i);
				int column = i - start;
				int left = rtl
						? r - l - getPaddingRight() - cell
						- column * (cell + gap)
						: getPaddingLeft() + column * (cell + gap);
				child.layout(left, top, left + cell,
						top + child.getMeasuredHeight());
				row = Math.max(row, child.getMeasuredHeight());
			}
			top += row + gap;
		}
	}
}
