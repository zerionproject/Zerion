package com.professor.zerion.android.decoy;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.TextView;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import androidx.annotation.Nullable;

@NotNullByDefault
public class DecoyCalculatorActivity extends Activity {

	private static final java.util.concurrent.atomic.AtomicBoolean
			DECOY_PASSED_TOKEN =
			new java.util.concurrent.atomic.AtomicBoolean(false);

	public static boolean consumeDecoyPassed() {
		return DECOY_PASSED_TOKEN.getAndSet(false);
	}

	private static final char OP_ADD = '+';
	private static final char OP_SUB = '-';
	private static final char OP_MUL = '*';
	private static final char OP_DIV = '/';

	private TextView display;
	private TextView expression;
	private String shownExpression = "";
	private final StringBuilder input = new StringBuilder();
	private final List<Character> rawInput = new ArrayList<>();

	private final java.util.concurrent.ExecutorService decoyExecutor =
			java.util.concurrent.Executors.newSingleThreadExecutor();
	private final java.util.concurrent.atomic.AtomicBoolean verifying =
			new java.util.concurrent.atomic.AtomicBoolean(false);
	@Nullable
	private volatile DecoyUnlockThrottle unlockThrottle = null;

	@Override
	protected void onCreate(@Nullable Bundle state) {
		super.onCreate(state);
		if (com.professor.zerion.android.util.AppTasks.startsAfresh(this,
				state != null)) {
			com.professor.zerion.android.util.AppTasks
					.finishOtherTasks(this, false);
		}
		decoyExecutor.execute(this::throttle);
		setContentView(R.layout.activity_decoy_calculator);
		android.view.View root = ((android.view.ViewGroup) findViewById(
				android.R.id.content)).getChildAt(0);
		keepClearOfSystemBars(root);
		matchSystemBars(root);
		roundKeys(findViewById(R.id.decoyKeys));
		display = findViewById(R.id.decoyDisplay);
		expression = findViewById(R.id.decoyExpression);
		bindDigit(R.id.btn0, '0');
		bindDigit(R.id.btn1, '1');
		bindDigit(R.id.btn2, '2');
		bindDigit(R.id.btn3, '3');
		bindDigit(R.id.btn4, '4');
		bindDigit(R.id.btn5, '5');
		bindDigit(R.id.btn6, '6');
		bindDigit(R.id.btn7, '7');
		bindDigit(R.id.btn8, '8');
		bindDigit(R.id.btn9, '9');
		bindDigit(R.id.btnDot, '.');
		bindOp(R.id.btnAdd, OP_ADD);
		bindOp(R.id.btnSub, OP_SUB);
		bindOp(R.id.btnMul, OP_MUL);
		bindOp(R.id.btnDiv, OP_DIV);
		findViewById(R.id.btnClear).setOnClickListener(v -> onClear());
		findViewById(R.id.btnDel).setOnClickListener(v -> onDel());
		findViewById(R.id.btnPercent).setOnClickListener(v -> onPercent());
		findViewById(R.id.btnSign).setOnClickListener(v -> onSign());
		findViewById(R.id.btnEq).setOnClickListener(v -> onEquals());
		refresh();
	}

	static void keepClearOfSystemBars(android.view.View root) {
		int left = root.getPaddingLeft();
		int top = root.getPaddingTop();
		int right = root.getPaddingRight();
		int bottom = root.getPaddingBottom();
		androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(root,
				(v, insets) -> {
					androidx.core.graphics.Insets bars = insets.getInsets(
							androidx.core.view.WindowInsetsCompat.Type
									.systemBars()
									| androidx.core.view.WindowInsetsCompat
									.Type.displayCutout());
					v.setPadding(left + bars.left, top + bars.top,
							right + bars.right, bottom + bars.bottom);
					return insets;
				});
		androidx.core.view.ViewCompat.requestApplyInsets(root);
	}

	private void matchSystemBars(android.view.View root) {
		int screen = 0;
		if (root.getBackground()
				instanceof android.graphics.drawable.ColorDrawable) {
			screen = ((android.graphics.drawable.ColorDrawable)
					root.getBackground()).getColor();
		}
		if (screen == 0) return;
		android.view.Window window = getWindow();
		window.setStatusBarColor(screen);
		window.setNavigationBarColor(screen);
		androidx.core.view.WindowInsetsControllerCompat bars =
				androidx.core.view.WindowCompat.getInsetsController(window,
						root);
		boolean light = androidx.core.graphics.ColorUtils
				.calculateLuminance(screen) > 0.5;
		bars.setAppearanceLightStatusBars(light);
		bars.setAppearanceLightNavigationBars(light);
	}

	static void roundKeys(android.view.ViewGroup keys) {
		android.view.ViewOutlineProvider round =
				new android.view.ViewOutlineProvider() {
					@Override
					public void getOutline(android.view.View view,
							android.graphics.Outline outline) {
						int w = view.getWidth();
						int h = view.getHeight();
						outline.setRoundRect(0, 0, w, h,
								Math.min(w, h) / 2f);
					}
				};
		float density = keys.getResources().getDisplayMetrics().density;
		int smallest = Math.round(48 * density);
		int tallest = Math.max(smallest, keys.getResources()
				.getDisplayMetrics().heightPixels / 9);
		for (int r = 0; r < keys.getChildCount(); r++) {
			if (!(keys.getChildAt(r) instanceof android.view.ViewGroup)) {
				continue;
			}
			android.view.ViewGroup row =
					(android.view.ViewGroup) keys.getChildAt(r);
			for (int k = 0; k < row.getChildCount(); k++) {
				android.view.View key = row.getChildAt(k);
				key.setOutlineProvider(round);
				key.setClipToOutline(true);
				key.addOnLayoutChangeListener((v, left, top, right, bottom,
						oldLeft, oldTop, oldRight, oldBottom) -> {
					int wanted = keyHeight(right - left, smallest, tallest);
					android.view.ViewGroup.LayoutParams lp =
							v.getLayoutParams();
					if (wanted > 0 && lp.height != wanted) {
						lp.height = wanted;
						v.post(() -> v.setLayoutParams(lp));
					}
					v.invalidateOutline();
				});
			}
		}
	}

	static int keyHeight(int width, int smallest, int tallest) {
		if (width <= 0) return 0;
		return Math.max(smallest, Math.min(width, tallest));
	}

	private void bindDigit(int id, char digit) {
		findViewById(id).setOnClickListener(v -> {
			shownExpression = "";
			input.append(digit);
			rawInput.add(digit);
			refresh();
		});
	}

	private void bindOp(int id, char op) {
		findViewById(id).setOnClickListener(v -> {
			if (input.length() == 0) return;
			shownExpression = "";
			char last = input.charAt(input.length() - 1);
			if (isOp(last)) {
				input.setLength(input.length() - 1);
				if (!rawInput.isEmpty()) {
					rawInput.remove(rawInput.size() - 1);
				}
			}
			input.append(op);
			rawInput.add(op);
			refresh();
		});
	}

	private void onClear() {
		shownExpression = "";
		input.setLength(0);
		Arrays.fill(toChars(rawInput), '\0');
		rawInput.clear();
		refresh();
	}

	private void onDel() {
		if (input.length() == 0) return;
		shownExpression = "";
		input.setLength(input.length() - 1);
		if (!rawInput.isEmpty()) {
			rawInput.remove(rawInput.size() - 1);
		}
		if (endsWithSign(input)) input.setLength(input.length() - 1);
		refresh();
	}

	private void onSign() {
		if (input.length() == 0) return;
		shownExpression = "";
		String flipped = toggleSign(input.toString());
		input.setLength(0);
		input.append(flipped);
		refresh();
	}

	static boolean endsWithSign(CharSequence expr) {
		int n = expr.length();
		if (n == 0 || expr.charAt(n - 1) != OP_SUB) return false;
		return n == 1 || isOp(expr.charAt(n - 2));
	}

	static String toggleSign(String expr) {
		int start = expr.length();
		while (start > 0 && !isOp(expr.charAt(start - 1))) start--;
		if (start == expr.length()) return expr;
		if (endsWithSign(expr.substring(0, start))) {
			return expr.substring(0, start - 1) + expr.substring(start);
		}
		return expr.substring(0, start) + OP_SUB + expr.substring(start);
	}

	static String pretty(String expr) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < expr.length(); i++) {
			char c = expr.charAt(i);
			boolean between = isOp(c) && i > 0
					&& !isOp(expr.charAt(i - 1));
			if (between) out.append(' ').append(symbol(c)).append(' ');
			else out.append(symbol(c));
		}
		return out.toString();
	}

	private static char symbol(char c) {
		if (c == OP_MUL) return '\u00d7';
		if (c == OP_DIV) return '\u00f7';
		if (c == OP_SUB) return '\u2212';
		return c;
	}

	char[] typedSoFar() {
		return toChars(rawInput);
	}

	private void onPercent() {
		if (input.length() == 0) return;
		shownExpression = "";
		try {
			double v = Double.parseDouble(input.toString()) / 100d;
			input.setLength(0);
			input.append(format(v));
		} catch (NumberFormatException ignored) {
		}
		refresh();
	}

	@Nullable
	private DecoyUnlockThrottle throttle() {
		DecoyUnlockThrottle t = unlockThrottle;
		if (t != null) return t;
		try {
			t = new DecoyUnlockThrottle(
					com.professor.zerion.android.AppModule
							.getAndroidComponent(this).lockoutStores().open(
									new java.io.File(getFilesDir(),
											"decoy.lockout")));
		} catch (RuntimeException e) {
			return null;
		}
		unlockThrottle = t;
		return t;
	}

	private void onEquals() {
		char[] candidate = toChars(rawInput);

		String typed = input.toString();
		Double result = evaluate(typed);
		input.setLength(0);
		rawInput.clear();
		if (result != null) {
			input.append(format(result));
			shownExpression = pretty(typed);
		} else {
			input.append("0");
			shownExpression = "";
		}
		refresh();

		if (verifying.compareAndSet(false, true)) {
			decoyExecutor.execute(() -> {
				boolean ok = false;
				try {
					DecoyUnlockThrottle throttle = throttle();
					if (throttle != null && throttle.allow()) {
						ok = DecoyConfig.verify(this, candidate);
						if (ok) throttle.passed();
						else throttle.failed();
					}
				} finally {
					Arrays.fill(candidate, '\0');
					verifying.set(false);
				}
				if (ok) runOnUiThread(this::enterRealApp);
			});
		} else {
			Arrays.fill(candidate, '\0');
		}
	}

	private void enterRealApp() {
		if (isFinishing() || isDestroyed()) return;
		DECOY_PASSED_TOKEN.set(true);
		DecoyGate.markPassed();
		startActivity(realAppIntent(this));
		finish();
	}

	static Intent realAppIntent(android.content.Context context) {
		Intent i = com.professor.zerion.android.settings.AppIconManager
				.launchIntent(context);
		i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
				| Intent.FLAG_ACTIVITY_CLEAR_TASK);
		return i;
	}

	private void refresh() {
		display.setText(input.length() == 0 ? "0"
				: pretty(input.toString()));
		expression.setText(shownExpression);
	}

	@Override
	protected void onPause() {
		super.onPause();
		shownExpression = "";
		expression.setText("");
	}

	private static boolean isOp(char c) {
		return c == OP_ADD || c == OP_SUB
				|| c == OP_MUL || c == OP_DIV;
	}

	private static char[] toChars(List<Character> src) {
		char[] out = new char[src.size()];
		for (int i = 0; i < out.length; i++) out[i] = src.get(i);
		return out;
	}

	@Nullable
	private static Double evaluate(String expr) {
		if (expr.isEmpty()) return null;
		List<Double> nums = new ArrayList<>();
		List<Character> ops = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (int i = 0; i < expr.length(); i++) {
			char c = expr.charAt(i);
			if (isOp(c) && cur.length() > 0) {
				try {
					nums.add(Double.parseDouble(cur.toString()));
				} catch (NumberFormatException e) {
					return null;
				}
				cur.setLength(0);
				ops.add(c);
			} else {
				cur.append(c);
			}
		}
		if (cur.length() > 0) {
			try {
				nums.add(Double.parseDouble(cur.toString()));
			} catch (NumberFormatException e) {
				return null;
			}
		}
		if (nums.isEmpty()) return null;
		if (nums.size() != ops.size() + 1) return null;
		for (int i = 0; i < ops.size(); i++) {
			char op = ops.get(i);
			if (op == OP_MUL || op == OP_DIV) {
				double a = nums.get(i);
				double b = nums.get(i + 1);
				double r;
				if (op == OP_DIV) {
					if (b == 0d) return null;
					r = a / b;
				} else {
					r = a * b;
				}
				nums.set(i, r);
				nums.remove(i + 1);
				ops.remove(i);
				i--;
			}
		}
		double acc = nums.get(0);
		for (int i = 0; i < ops.size(); i++) {
			double b = nums.get(i + 1);
			acc = ops.get(i) == OP_ADD ? acc + b : acc - b;
		}
		return acc;
	}

	private static String format(double v) {
		if (v == (long) v) {
			return Long.toString((long) v);
		}
		return String.format(java.util.Locale.US, "%.10g", v)
				.replaceAll("0+$", "")
				.replaceAll("\\.$", "");
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		decoyExecutor.shutdownNow();
	}

	@Override
	public void onBackPressed() {
	}
}
