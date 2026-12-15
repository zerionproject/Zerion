package com.professor.zerion.android.flightdeck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.google.android.material.color.MaterialColors;
import com.professor.zerion.R;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class FlightDeckChartView extends View {

	private static final int FILL_ALPHA = 48;

	private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Path linePath = new Path();
	private final Path fillPath = new Path();
	private final float density;
	private long[] values = new long[0];

	public FlightDeckChartView(Context context) {
		this(context, null);
	}

	public FlightDeckChartView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		density = getResources().getDisplayMetrics().density;
		int accent = MaterialColors.getColor(context, R.attr.zerionColorAccent,
				0);
		int divider = MaterialColors.getColor(context,
				R.attr.zerionColorDivider, 0);
		line.setStyle(Paint.Style.STROKE);
		line.setStrokeWidth(2.5f * density);
		line.setStrokeJoin(Paint.Join.ROUND);
		line.setStrokeCap(Paint.Cap.ROUND);
		line.setColor(accent);
		fill.setStyle(Paint.Style.FILL);
		fill.setColor(ColorUtils.setAlphaComponent(accent, FILL_ALPHA));
		base.setStyle(Paint.Style.STROKE);
		base.setStrokeWidth(density);
		base.setColor(divider);
		dot.setStyle(Paint.Style.FILL);
		dot.setColor(accent);
		setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
	}

	void setValues(long[] hourly) {
		values = hourly.clone();
		invalidate();
	}

	long[] getValues() {
		return values.clone();
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		float pad = 6f * density;
		float left = getPaddingLeft() + pad;
		float right = getWidth() - getPaddingRight() - pad;
		float top = getPaddingTop() + pad;
		float bottom = getHeight() - getPaddingBottom() - pad;
		if (right <= left || bottom <= top) return;
		canvas.drawLine(left, bottom, right, bottom, base);
		int n = values.length;
		if (n == 0) return;
		long max = 0;
		for (long v : values) max = Math.max(max, v);
		linePath.reset();
		fillPath.reset();
		float lastX = left;
		float lastY = bottom;
		int points = Math.max(n, 2);
		for (int i = 0; i < points; i++) {
			long v = values[Math.min(i, n - 1)];
			float x = left + (right - left) * i / (points - 1);
			float y = max == 0 ? bottom
					: bottom - (bottom - top) * ((float) v / max);
			if (i == 0) {
				linePath.moveTo(x, y);
				fillPath.moveTo(x, bottom);
				fillPath.lineTo(x, y);
			} else {
				linePath.lineTo(x, y);
				fillPath.lineTo(x, y);
			}
			lastX = x;
			lastY = y;
		}
		fillPath.lineTo(lastX, bottom);
		fillPath.close();
		canvas.drawPath(fillPath, fill);
		canvas.drawPath(linePath, line);
		canvas.drawCircle(lastX, lastY, 4f * density, dot);
	}
}
