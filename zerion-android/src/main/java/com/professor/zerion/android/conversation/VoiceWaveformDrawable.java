package com.professor.zerion.android.conversation;

import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class VoiceWaveformDrawable extends Drawable {

	private static final int FULL = 10000;

	private final float[] bars;
	private final ColorStateList played;
	private final ColorStateList rest;
	private final int height;
	private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final RectF bar = new RectF();
	private int playedColor;
	private int restColor;
	private int alpha = 255;

	VoiceWaveformDrawable(float[] bars, ColorStateList played,
			ColorStateList rest, int heightPx) {
		this.bars = bars.clone();
		this.played = played;
		this.rest = rest;
		this.height = heightPx;
		playedColor = played.getDefaultColor();
		restColor = rest.getDefaultColor();
	}

	int barCount() {
		return bars.length;
	}

	int playedBars() {
		return playedBars(getLevel(), bars.length);
	}

	static int playedBars(int level, int count) {
		if (level <= 0) return 0;
		if (level >= FULL) return count;
		return (int) ((long) level * count / FULL);
	}

	int colorOfBar(int index) {
		return index < playedBars() ? playedColor : restColor;
	}

	@Override
	public void draw(Canvas canvas) {
		Rect b = getBounds();
		int n = bars.length;
		if (n == 0 || b.width() <= 0 || b.height() <= 0) return;
		float slot = b.width() / (float) n;
		float width = slot * 0.55f;
		float radius = width / 2f;
		float middle = b.exactCenterY();
		int done = playedBars();
		for (int i = 0; i < n; i++) {
			float h = Math.max(width, bars[i] * b.height());
			float left = b.left + i * slot + (slot - width) / 2f;
			bar.set(left, middle - h / 2f, left + width, middle + h / 2f);
			int color = i < done ? playedColor : restColor;
			paint.setColor(color);
			paint.setAlpha(Color.alpha(color) * alpha / 255);
			canvas.drawRoundRect(bar, radius, radius, paint);
		}
	}

	@Override
	public int getIntrinsicHeight() {
		return height;
	}

	@Override
	public boolean isStateful() {
		return true;
	}

	@Override
	protected boolean onStateChange(int[] state) {
		int p = played.getColorForState(state, played.getDefaultColor());
		int r = rest.getColorForState(state, rest.getDefaultColor());
		if (p == playedColor && r == restColor) return false;
		playedColor = p;
		restColor = r;
		invalidateSelf();
		return true;
	}

	@Override
	protected boolean onLevelChange(int level) {
		invalidateSelf();
		return true;
	}

	@Override
	public void setTintList(@Nullable ColorStateList tint) {
	}

	@Override
	public void setAlpha(int alpha) {
		this.alpha = alpha;
		invalidateSelf();
	}

	@Override
	public void setColorFilter(@Nullable ColorFilter filter) {
		paint.setColorFilter(filter);
		invalidateSelf();
	}

	@Override
	public int getOpacity() {
		return PixelFormat.TRANSLUCENT;
	}
}
