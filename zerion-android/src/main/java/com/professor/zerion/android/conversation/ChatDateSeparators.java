package com.professor.zerion.android.conversation;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.res.ResourcesCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.professor.zerion.R;

import java.util.TimeZone;

final class ChatDateSeparators extends RecyclerView.ItemDecoration {

	interface Times {
		long timeAt(int position);
	}

	private final Context ctx;
	private final Times times;
	private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
	private final int height;

	ChatDateSeparators(Context ctx, Times times) {
		this.ctx = ctx;
		this.times = times;
		float sp = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f,
				ctx.getResources().getDisplayMetrics());
		paint.setTextSize(sp);
		paint.setTextAlign(Paint.Align.CENTER);
		paint.setLetterSpacing(0.08f);
		Typeface inter = null;
		try {
			inter = ResourcesCompat.getFont(ctx, R.font.inter);
		} catch (RuntimeException e) {
			inter = null;
		}
		paint.setTypeface(Typeface.create(inter == null
				? Typeface.DEFAULT : inter, Typeface.BOLD));
		paint.setColor(com.professor.zerion.android.util.UiUtils
				.resolveColorAttribute(ctx,
						R.attr.zerionColorOnSurfaceMuted));
		float pad = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,
				12f, ctx.getResources().getDisplayMetrics());
		height = Math.round(paint.getFontSpacing() + 2 * pad);
	}

	static void install(RecyclerView list, RecyclerView.Adapter<?> adapter,
			Times times) {
		list.addItemDecoration(new ChatDateSeparators(list.getContext(),
				times));
		Runnable refresh = () -> {
			if (!list.isComputingLayout()) list.invalidateItemDecorations();
		};
		adapter.registerAdapterDataObserver(
				new RecyclerView.AdapterDataObserver() {
					@Override
					public void onChanged() {
						list.post(refresh);
					}

					@Override
					public void onItemRangeInserted(int start, int count) {
						list.post(refresh);
					}

					@Override
					public void onItemRangeRemoved(int start, int count) {
						list.post(refresh);
					}

					@Override
					public void onItemRangeMoved(int from, int to, int count) {
						list.post(refresh);
					}
				});
	}

	boolean startsDay(int position) {
		if (position < 0) return false;
		long time = times.timeAt(position);
		if (time < 0) return false;
		long previous = position == 0 ? -1 : times.timeAt(position - 1);
		return ChatDays.startsDay(time, previous, TimeZone.getDefault());
	}

	@Override
	public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
			@NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
		int position = parent.getChildAdapterPosition(view);
		outRect.top = startsDay(position) ? height : 0;
	}

	@Override
	public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent,
			@NonNull RecyclerView.State state) {
		long now = System.currentTimeMillis();
		float x = parent.getWidth() / 2f;
		Paint.FontMetrics metrics = paint.getFontMetrics();
		for (int i = 0; i < parent.getChildCount(); i++) {
			View child = parent.getChildAt(i);
			int position = parent.getChildAdapterPosition(child);
			if (!startsDay(position)) continue;
			RecyclerView.LayoutParams lp =
					(RecyclerView.LayoutParams) child.getLayoutParams();
			float top = child.getTop() - lp.topMargin - height
					+ child.getTranslationY();
			float baseline = top + height / 2f
					- (metrics.ascent + metrics.descent) / 2f;
			c.drawText(ChatDays.label(ctx, times.timeAt(position), now), x,
					baseline, paint);
		}
	}
}
