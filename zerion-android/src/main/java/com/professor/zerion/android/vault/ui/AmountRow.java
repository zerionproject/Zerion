package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.FiatText;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class AmountRow {

	static final int[] PERCENTS = {25, 50, 75};
	static final int FIAT_DECIMALS = FiatText.DECIMALS;

	interface Actions {
		void percent(int percent);

		void max();

		void switched();
	}

	static final class Units {

		final int decimals;
		final int shownDecimals;
		@Nullable
		private BigDecimal price;
		private String currency = "";
		private boolean fiat;

		Units(int decimals, int shownDecimals) {
			this.decimals = decimals;
			this.shownDecimals = shownDecimals;
		}

		boolean price(@Nullable BigDecimal next, String nextCurrency) {
			price = next == null || next.signum() <= 0 ? null : next;
			boolean lost = fiat && (price == null
					|| !currency.equals(nextCurrency));
			currency = nextCurrency;
			if (lost) fiat = false;
			return lost;
		}

		boolean canSwitch() {
			return price != null;
		}

		boolean fiat() {
			return fiat;
		}

		String currency() {
			return currency;
		}

		@Nullable
		BigDecimal price() {
			return price;
		}

		void coin() {
			fiat = false;
		}

		void fiat(boolean wanted) {
			fiat = wanted && price != null;
		}

		@Nullable
		BigInteger atomic(String typed) {
			BigDecimal p = price;
			if (!fiat) return parseCoin(typed, decimals);
			BigInteger exact = p == null ? null
					: coinFromFiat(typed, p, decimals);
			if (exact == null) return null;
			BigInteger shown = roundDown(exact, decimals, shownDecimals);
			return shown.signum() > 0 ? shown : null;
		}

		@Nullable
		String other(String typed, String symbol) {
			BigDecimal p = price;
			if (p == null) return null;
			BigInteger atomic = atomic(typed);
			BigInteger shown = atomic == null ? BigInteger.ZERO : atomic;
			if (fiat) return aboutCoin(shown, decimals, shownDecimals, symbol);
			return FiatText.about(fiatOf(shown, decimals, p), currency);
		}

		@Nullable
		String fiatLine(String typed) {
			BigDecimal p = price;
			BigInteger atomic = atomic(typed);
			if (p == null || atomic == null) return null;
			BigDecimal v = fiat ? parseFiat(typed)
					: fiatOf(atomic, decimals, p);
			return v == null ? null : FiatText.about(v, currency);
		}

		@Nullable
		BigDecimal fiatValue(BigInteger atomic) {
			BigDecimal p = price;
			return p == null ? null : fiatOf(atomic, decimals, p);
		}

		@Nullable
		String typedFiat(String typed) {
			if (!fiat) return null;
			BigDecimal v = parseFiat(typed);
			return v == null ? null : v.setScale(FIAT_DECIMALS,
					RoundingMode.DOWN).toPlainString();
		}

		String switchText(String typed) {
			BigDecimal p = price;
			if (p == null) {
				fiat = false;
				return typed;
			}
			BigInteger atomic = atomic(typed);
			fiat = !fiat;
			if (atomic == null) return typed.trim().isEmpty() ? "" : typed;
			if (fiat) {
				BigDecimal v = fiatOf(atomic, decimals, p);
				return v.toPlainString();
			}
			return coinText(roundDown(atomic, decimals, shownDecimals),
					decimals);
		}
	}

	final View root;
	final ImageButton toggle;
	final TextView other;
	final TextView available;
	final MaterialButton[] percents = new MaterialButton[PERCENTS.length];
	final MaterialButton max;
	final TextView note;
	@Nullable
	private TextView field;
	private int inset;
	private final View.OnLayoutChangeListener moved =
			(v, l, t, r, b, ol, ot, or, ob) -> align();

	private AmountRow(View root) {
		this.root = root;
		toggle = root.findViewById(R.id.amt_switch);
		other = root.findViewById(R.id.amt_other);
		available = root.findViewById(R.id.amt_available);
		percents[0] = root.findViewById(R.id.amt_pct_25);
		percents[1] = root.findViewById(R.id.amt_pct_50);
		percents[2] = root.findViewById(R.id.amt_pct_75);
		max = root.findViewById(R.id.amt_max);
		note = root.findViewById(R.id.amt_note);
		root.addOnLayoutChangeListener(moved);
	}

	static AmountRow bind(View root, Actions actions) {
		AmountRow row = new AmountRow(root.findViewById(R.id.amt_row));
		Context ctx = root.getContext();
		for (int i = 0; i < PERCENTS.length; i++) {
			int p = PERCENTS[i];
			MaterialButton b = row.percents[i];
			b.setText(ctx.getString(R.string.amt_percent, p));
			b.setContentDescription(ctx.getString(R.string.amt_percent_desc, p));
			b.setOnClickListener(v -> actions.percent(p));
		}
		row.max.setContentDescription(ctx.getString(R.string.amt_max_desc));
		row.max.setOnClickListener(v -> actions.max());
		row.toggle.setOnClickListener(v -> actions.switched());
		row.follow(typedField(row.root));
		return row;
	}

	@Nullable
	static TextView typedField(View row) {
		ViewParent parent = row.getParent();
		if (!(parent instanceof ViewGroup)) return null;
		ViewGroup group = (ViewGroup) parent;
		for (int i = group.indexOfChild(row) - 1; i >= 0; i--) {
			EditText found = lastField(group.getChildAt(i));
			if (found != null) return found;
		}
		return null;
	}

	@Nullable
	private static EditText lastField(View v) {
		if (v instanceof EditText) return (EditText) v;
		if (!(v instanceof ViewGroup)) return null;
		ViewGroup group = (ViewGroup) v;
		for (int i = group.getChildCount() - 1; i >= 0; i--) {
			EditText found = lastField(group.getChildAt(i));
			if (found != null) return found;
		}
		return null;
	}

	void follow(@Nullable TextView next) {
		TextView old = field;
		if (old != null) old.removeOnLayoutChangeListener(moved);
		field = next;
		if (next != null) next.addOnLayoutChangeListener(moved);
		align();
	}

	int inset() {
		return inset;
	}

	private void align() {
		TextView f = field;
		if (f == null) return;
		int next = Math.max(0, startInset(f));
		if (next == inset) return;
		inset = next;
		if (root.isInLayout()) {
			root.post(this::applyInset);
		} else {
			applyInset();
		}
	}

	private void applyInset() {
		for (TextView t : new TextView[] {other, available, note}) {
			if (t.getPaddingStart() == inset) continue;
			t.setPaddingRelative(inset, t.getPaddingTop(), t.getPaddingEnd(),
					t.getPaddingBottom());
		}
	}

	private int startInset(TextView f) {
		boolean rtl = root.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
		int padding = f.getTotalPaddingStart();
		View shared = sharedAncestor(f);
		if (shared == null || f.getWidth() == 0 || root.getWidth() == 0) {
			return padding;
		}
		int fieldLeft = leftIn(f, shared);
		int rowLeft = leftIn(root, shared);
		if (rtl) {
			return rowLeft + root.getWidth()
					- (fieldLeft + f.getWidth() - padding);
		}
		return fieldLeft + padding - rowLeft;
	}

	@Nullable
	private View sharedAncestor(View f) {
		for (ViewParent p = f.getParent(); p instanceof View;
				p = p.getParent()) {
			for (ViewParent q = root.getParent(); q instanceof View;
					q = q.getParent()) {
				if (p == q) return (View) p;
			}
		}
		return null;
	}

	private static int leftIn(View v, View ancestor) {
		int x = 0;
		View at = v;
		while (at != ancestor) {
			x += at.getLeft();
			ViewParent p = at.getParent();
			if (!(p instanceof View)) break;
			at = (View) p;
			if (at != ancestor) x -= at.getScrollX();
		}
		return x;
	}

	void toggle(boolean shown, String typedUnit, String otherUnit) {
		toggle.setVisibility(shown ? View.VISIBLE : View.INVISIBLE);
		toggle.setContentDescription(root.getContext().getString(shown
				? R.string.amt_switch : R.string.amt_switch_unit, typedUnit,
				otherUnit));
	}

	void other(@Nullable CharSequence text) {
		boolean none = text == null || text.length() == 0;
		other.setText(none ? "" : text);
		other.setVisibility(none ? View.INVISIBLE : View.VISIBLE);
	}

	void available(@Nullable CharSequence text) {
		available.setText(text == null ? "" : text);
		available.setVisibility(text == null ? View.GONE : View.VISIBLE);
	}

	void maxState(boolean enabled, boolean checked) {
		max.setEnabled(enabled);
		max.setChecked(checked);
	}

	void percentsEnabled(boolean enabled) {
		for (MaterialButton b : percents) b.setEnabled(enabled);
	}

	void note(@Nullable CharSequence text) {
		note.setText(text == null ? "" : text);
		note.setVisibility(text == null ? View.GONE : View.VISIBLE);
	}

	static void fill(EditText field, String text) {
		field.setText(text);
		field.setSelection(field.length());
	}

	static BigInteger roundDown(BigInteger atomic, int decimals,
			int shownDecimals) {
		if (atomic.signum() <= 0) return BigInteger.ZERO;
		if (shownDecimals >= decimals) return atomic;
		BigInteger unit = BigInteger.TEN.pow(decimals - Math.max(0,
				shownDecimals));
		return atomic.subtract(atomic.mod(unit));
	}

	static BigInteger percentOf(BigInteger spendable, int percent,
			int decimals, int shownDecimals) {
		if (spendable.signum() <= 0 || percent <= 0) return BigInteger.ZERO;
		BigInteger share = spendable.multiply(BigInteger.valueOf(
				Math.min(percent, 100))).divide(BigInteger.valueOf(100));
		return roundDown(share, decimals, shownDecimals);
	}

	@Nullable
	static BigInteger parseCoin(String typed, int decimals) {
		try {
			BigInteger v = EthTokens.parseAmount(typed, decimals);
			return v.signum() > 0 ? v : null;
		} catch (IllegalArgumentException | ArithmeticException e) {
			return null;
		}
	}

	@Nullable
	static BigDecimal parseFiat(String typed) {
		String plain = FiatText.typed(typed);
		if (plain == null) return null;
		try {
			BigInteger cents = EthTokens.parseAmount(plain, FIAT_DECIMALS);
			return cents.signum() > 0
					? new BigDecimal(cents, FIAT_DECIMALS) : null;
		} catch (IllegalArgumentException | ArithmeticException e) {
			return null;
		}
	}

	@Nullable
	static BigInteger coinFromFiat(String typed, BigDecimal price,
			int decimals) {
		BigDecimal fiat = parseFiat(typed);
		if (fiat == null || price.signum() <= 0) return null;
		BigInteger atomic = fiat.movePointRight(decimals)
				.divide(price, 0, RoundingMode.DOWN).toBigIntegerExact();
		return atomic.signum() > 0 ? atomic : null;
	}

	static BigDecimal fiatOf(BigInteger atomic, int decimals, BigDecimal price) {
		return new BigDecimal(atomic).movePointLeft(decimals).multiply(price)
				.setScale(FIAT_DECIMALS, RoundingMode.DOWN);
	}

	static String coinText(BigInteger atomic, int decimals) {
		return EthTokens.format(atomic.signum() < 0 ? BigInteger.ZERO : atomic,
				decimals);
	}

	static String aboutCoin(BigInteger atomic, int decimals,
			int shownDecimals, String symbol) {
		return FiatText.ABOUT + coinText(roundDown(atomic, decimals,
				shownDecimals), decimals) + " " + symbol;
	}

	@Nullable
	static BigDecimal price(double value) {
		return value > 0 && !Double.isInfinite(value) && !Double.isNaN(value)
				? BigDecimal.valueOf(value) : null;
	}
}
