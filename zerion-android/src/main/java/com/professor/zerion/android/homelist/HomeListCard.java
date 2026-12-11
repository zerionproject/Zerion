package com.professor.zerion.android.homelist;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import androidx.annotation.ColorInt;
import androidx.recyclerview.widget.RecyclerView;

import static com.professor.zerion.android.util.UiUtils.resolveColorAttribute;

@NotNullByDefault
final class HomeListCard extends RecyclerView.ItemDecoration {

	static final int RADIUS_DP = 24;

	private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF rect = new RectF();
	private final float radius;

	HomeListCard(Context ctx) {
		float density = ctx.getResources().getDisplayMetrics().density;
		radius = RADIUS_DP * density;
		fill.setStyle(Paint.Style.FILL);
		fill.setColor(resolveColorAttribute(ctx, R.attr.zerionColorSurface));
		edge.setStyle(Paint.Style.STROKE);
		edge.setStrokeWidth(Math.max(1f, density));
		edge.setColor(resolveColorAttribute(ctx, R.attr.zerionColorOutline));
	}

	@ColorInt
	int getFillColor() {
		return fill.getColor();
	}

	@ColorInt
	int getEdgeColor() {
		return edge.getColor();
	}

	private static boolean isRow(RecyclerView.Adapter<?> adapter,
			int position) {
		return position >= 0 && position < adapter.getItemCount()
				&& adapter.getItemViewType(position) == HomeItem.TYPE_ROW;
	}

	static boolean startsCard(RecyclerView.Adapter<?> adapter, int position) {
		return isRow(adapter, position) && !isRow(adapter, position - 1);
	}

	static boolean endsCard(RecyclerView.Adapter<?> adapter, int position) {
		return isRow(adapter, position) && !isRow(adapter, position + 1);
	}

	static List<float[]> cards(List<int[]> rows, boolean[] starts,
			boolean[] ends, float overshoot) {
		List<float[]> out = new ArrayList<>();
		int i = 0;
		while (i < rows.size()) {
			int first = i;
			while (i + 1 < rows.size() && !ends[i]
					&& rows.get(i + 1)[0] == rows.get(i)[0] + 1) {
				i++;
			}
			float top = rows.get(first)[1]
					- (starts[first] ? 0f : overshoot);
			float bottom = rows.get(i)[2] + (ends[i] ? 0f : overshoot);
			out.add(new float[] {top, bottom});
			i++;
		}
		return out;
	}

	@Override
	public void onDraw(Canvas c, RecyclerView parent,
			RecyclerView.State state) {
		RecyclerView.Adapter<?> adapter = parent.getAdapter();
		if (adapter == null) return;
		List<int[]> rows = new ArrayList<>();
		for (int i = 0; i < parent.getChildCount(); i++) {
			View child = parent.getChildAt(i);
			int position = parent.getChildAdapterPosition(child);
			if (!isRow(adapter, position)) continue;
			int shift = Math.round(child.getTranslationY());
			rows.add(new int[] {position, child.getTop() + shift,
					child.getBottom() + shift});
		}
		if (rows.isEmpty()) return;
		Collections.sort(rows, (a, b) -> Integer.compare(a[0], b[0]));
		boolean[] starts = new boolean[rows.size()];
		boolean[] ends = new boolean[rows.size()];
		for (int i = 0; i < rows.size(); i++) {
			starts[i] = startsCard(adapter, rows.get(i)[0]);
			ends[i] = endsCard(adapter, rows.get(i)[0]);
		}
		float half = edge.getStrokeWidth() / 2f;
		float left = parent.getPaddingLeft() + half;
		float right = parent.getWidth() - parent.getPaddingRight() - half;
		for (float[] card : cards(rows, starts, ends, radius * 2f)) {
			rect.set(left, card[0] + half, right, card[1] - half);
			c.drawRoundRect(rect, radius, radius, fill);
			c.drawRoundRect(rect, radius, radius, edge);
		}
	}
}
