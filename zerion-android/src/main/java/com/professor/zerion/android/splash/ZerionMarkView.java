package com.professor.zerion.android.splash;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.provider.Settings;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import com.professor.zerion.R;
import com.professor.zerion.android.util.UiUtils;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import javax.annotation.Nullable;

import androidx.core.graphics.ColorUtils;
import androidx.core.graphics.PathParser;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
public class ZerionMarkView extends View {

	static final String[] STROKES = {
			"M2 7 H68 L4 93 H70",
			"M162 7 H99 V93 H162",
			"M99 50 H156",
			"M190 100 V7 H221 A21.5 21.5 0 0 1 221 50 H190",
			"M219 50 L250 100",
			"M281 0 V100",
			"M364 7 A43 43 0 1 1 363.99 7",
			"M440 100 V9 L492 91 V0"
	};
	private static final float[] ORDER = {0f, 1f, 1.5f, 2f, 2.5f, 3f, 4f, 5f};

	static final float BOX_LEFT = -11f;
	static final float BOX_WIDTH = 514f;
	static final float BOX_HEIGHT = 100f;
	private static final float CLIP_LEFT = -12f;
	private static final float CLIP_RIGHT = 508f;
	private static final float STROKE_WIDTH = 14f;
	private static final float GRADIENT_END = 500f;
	private static final float BAND_WIDTH = 120f;
	private static final float BAND_FROM = -200f;
	private static final float BAND_TO = 600f;

	static final long DRAW_START = 100;
	static final long DRAW_STEP = 90;
	static final long DRAW_LENGTH = 650;
	static final long DRAW_END = DRAW_START
			+ (long) (ORDER[ORDER.length - 1] * DRAW_STEP) + DRAW_LENGTH;
	static final long SHINE_START = 1250;
	static final long SHINE_LENGTH = 850;
	static final long SHINE_END = SHINE_START + SHINE_LENGTH;
	static final long GLOW_START = 950;
	static final long GLOW_LENGTH = 1450;
	static final long TOTAL = Math.max(SHINE_END, GLOW_START + GLOW_LENGTH);

	private static final float MARK_SHARE = 0.64f;
	private static final float MARK_MAX_DP = 300f;
	private static final float GLOW_RX_DP = 360f;
	private static final float GLOW_RY_DP = 160f;
	private static final float GLOW_RX_SHARE = 0.6f;
	private static final float GLOW_LIFT_DP = 16f;

	private final Interpolator drawEase =
			new PathInterpolator(0.65f, 0f, 0.35f, 1f);
	private final Interpolator shineEase =
			new PathInterpolator(0.45f, 0f, 0.2f, 1f);
	private final Interpolator glowEase =
			new PathInterpolator(0.22f, 1f, 0.36f, 1f);

	private final Path[] paths = new Path[STROKES.length];
	private final PathMeasure[] measures = new PathMeasure[STROKES.length];
	private final float[] lengths = new float[STROKES.length];
	private final Path segment = new Path();
	private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint shinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Matrix bandMatrix = new Matrix();
	private final LinearGradient band;
	private final int accent;
	private final int accentLight;
	private final float density;

	@Nullable
	private ValueAnimator animator;
	private long elapsed = TOTAL;
	private boolean still = true;

	public ZerionMarkView(Context context) {
		this(context, null);
	}

	public ZerionMarkView(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
		density = getResources().getDisplayMetrics().density;
		accent = UiUtils.resolveColorAttribute(context,
				R.attr.zerionColorAccent);
		accentLight = UiUtils.resolveColorAttribute(context,
				R.attr.zerionColorAccentIcon);
		int light = UiUtils.resolveColorAttribute(context,
				R.attr.zerionColorOnAccent);
		for (int i = 0; i < STROKES.length; i++) {
			paths[i] = PathParser.createPathFromPathData(STROKES[i]);
			measures[i] = new PathMeasure(paths[i], false);
			lengths[i] = measures[i].getLength();
		}
		setUp(strokePaint);
		strokePaint.setShader(new LinearGradient(0f, 0f, GRADIENT_END, 0f,
				accentLight, accent, Shader.TileMode.CLAMP));
		setUp(shinePaint);
		int clear = ColorUtils.setAlphaComponent(light, 0);
		band = new LinearGradient(0f, 0f, BAND_WIDTH, 0f,
				new int[] {clear, ColorUtils.setAlphaComponent(light, 217),
						clear},
				new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
		shinePaint.setShader(band);
		glowPaint.setStyle(Paint.Style.FILL);
	}

	private static void setUp(Paint p) {
		p.setStyle(Paint.Style.STROKE);
		p.setStrokeWidth(STROKE_WIDTH);
		p.setStrokeJoin(Paint.Join.MITER);
		p.setStrokeCap(Paint.Cap.BUTT);
	}

	public static boolean motionAllowed(Context context) {
		if (!ValueAnimator.areAnimatorsEnabled()) return false;
		try {
			return Settings.Global.getFloat(context.getContentResolver(),
					Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f;
		} catch (RuntimeException e) {
			return false;
		}
	}

	public void play() {
		stopAnimator();
		still = false;
		elapsed = 0;
		ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
		a.setDuration(TOTAL);
		a.setInterpolator(new LinearInterpolator());
		a.addUpdateListener(v -> {
			elapsed = (long) (v.getAnimatedFraction() * TOTAL);
			invalidate();
		});
		a.addListener(new AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(Animator animation) {
				elapsed = TOTAL;
				invalidate();
			}
		});
		animator = a;
		a.start();
		invalidate();
	}

	public void showStill() {
		stopAnimator();
		still = true;
		elapsed = TOTAL;
		invalidate();
	}

	public void stop() {
		stopAnimator();
		elapsed = TOTAL;
	}

	public boolean isPlaying() {
		ValueAnimator a = animator;
		return a != null && a.isStarted();
	}

	public boolean isStill() {
		return still;
	}

	private void stopAnimator() {
		ValueAnimator a = animator;
		animator = null;
		if (a != null) {
			a.removeAllUpdateListeners();
			a.removeAllListeners();
			a.cancel();
		}
	}

	@Override
	protected void onDetachedFromWindow() {
		stopAnimator();
		elapsed = TOTAL;
		super.onDetachedFromWindow();
	}

	private float markWidth(int width) {
		return Math.min(MARK_MAX_DP * density, width * MARK_SHARE);
	}

	@Override
	protected void onMeasure(int widthSpec, int heightSpec) {
		int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
				? Math.round(MARK_MAX_DP * density / MARK_SHARE)
				: MeasureSpec.getSize(widthSpec);
		int height = Math.round(markWidth(width) * BOX_HEIGHT / BOX_WIDTH);
		setMeasuredDimension(width, resolveSize(height, heightSpec));
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		float ry = GLOW_RY_DP * density;
		glowPaint.setShader(new RadialGradient(0f, 0f, ry,
				new int[] {ColorUtils.setAlphaComponent(accentLight, 56),
						ColorUtils.setAlphaComponent(accent, 31),
						ColorUtils.setAlphaComponent(accent, 0)},
				new float[] {0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
	}

	private static float phase(long t, long start, long length) {
		if (t <= start) return 0f;
		if (t >= start + length) return 1f;
		return (t - start) / (float) length;
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		int w = getWidth();
		int h = getHeight();
		if (w == 0 || h == 0) return;
		long t = still ? TOTAL : elapsed;
		float markW = markWidth(w);
		float scale = markW / BOX_WIDTH;
		float cx = w / 2f;
		float cy = h / 2f;

		float glow = still ? 1f : glowEase.getInterpolation(
				phase(t, GLOW_START, GLOW_LENGTH));
		if (glow > 0f) {
			float ry = GLOW_RY_DP * density;
			float rx = Math.min(GLOW_RX_DP * density, w * GLOW_RX_SHARE);
			glowPaint.setAlpha(Math.round(255 * glow));
			canvas.save();
			canvas.translate(cx, cy - GLOW_LIFT_DP * density);
			canvas.scale(rx / ry, 1f);
			canvas.drawCircle(0f, 0f, ry, glowPaint);
			canvas.restore();
		}

		canvas.save();
		canvas.translate(cx - markW / 2f, cy - BOX_HEIGHT * scale / 2f);
		canvas.scale(scale, scale);
		canvas.translate(-BOX_LEFT, 0f);
		canvas.clipRect(CLIP_LEFT, 0f, CLIP_RIGHT, BOX_HEIGHT);
		for (int i = 0; i < paths.length; i++) {
			float p = still ? 1f : drawEase.getInterpolation(phase(t,
					DRAW_START + (long) (ORDER[i] * DRAW_STEP),
					DRAW_LENGTH));
			if (p >= 1f) {
				canvas.drawPath(paths[i], strokePaint);
			} else if (p > 0f && lengths[i] > 0f) {
				segment.rewind();
				measures[i].getSegment(0f, lengths[i] * p, segment, true);
				canvas.drawPath(segment, strokePaint);
			}
		}
		if (!still && t > SHINE_START && t < SHINE_START + SHINE_LENGTH) {
			float s = shineEase.getInterpolation(
					phase(t, SHINE_START, SHINE_LENGTH));
			bandMatrix.setTranslate(BAND_FROM + (BAND_TO - BAND_FROM) * s,
					0f);
			band.setLocalMatrix(bandMatrix);
			for (Path path : paths) canvas.drawPath(path, shinePaint);
		}
		canvas.restore();
	}
}
