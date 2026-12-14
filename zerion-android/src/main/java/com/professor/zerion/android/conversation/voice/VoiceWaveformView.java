package com.professor.zerion.android.conversation.voice;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import com.professor.zerion.R;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.NotNullByDefault;

import androidx.annotation.Nullable;
import androidx.annotation.UiThread;

@UiThread
@NotNullByDefault
public class VoiceWaveformView extends View {

	private static final float BAR_DP = 3f;
	private static final float GAP_DP = 2f;

	private final WaveformLevels levels = new WaveformLevels();
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final float barWidth;
	private final float gap;

	public VoiceWaveformView(Context context) {
		this(context, null);
	}

	public VoiceWaveformView(Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public VoiceWaveformView(Context context, @Nullable AttributeSet attrs,
			int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		float density = context.getResources().getDisplayMetrics().density;
		barWidth = BAR_DP * density;
		gap = GAP_DP * density;
		paint.setStyle(Paint.Style.FILL);
		paint.setColor(UiUtils.resolveColorAttribute(context,
				R.attr.zerionColorDanger));
	}

	public void addLevel(int level) {
		levels.add(level);
		invalidate();
	}

	public void reset() {
		levels.clear();
		invalidate();
	}

	int levelCount() {
		return levels.size();
	}

	static int barsThatFit(float width, float barWidth, float gap) {
		if (width < barWidth || barWidth <= 0f) return 0;
		return (int) ((width + gap) / (barWidth + gap));
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		float width = getWidth() - getPaddingStart() - getPaddingEnd();
		float height = getHeight() - getPaddingTop() - getPaddingBottom();
		if (width <= 0f || height <= 0f) return;
		float[] heights = levels.heights(barsThatFit(width, barWidth, gap));
		boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
		float middle = getPaddingTop() + height / 2f;
		float radius = barWidth / 2f;
		for (int i = 0; i < heights.length; i++) {
			float offset = i * (barWidth + gap);
			float left = rtl
					? getWidth() - getPaddingStart() - offset - barWidth
					: getPaddingStart() + offset;
			float half = Math.max(radius, heights[i] * height / 2f);
			canvas.drawRoundRect(left, middle - half, left + barWidth,
					middle + half, radius, radius, paint);
		}
	}
}
