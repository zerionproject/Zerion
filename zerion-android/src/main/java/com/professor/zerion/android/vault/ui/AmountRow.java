package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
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
	static final int FIAT_DECIMALS = 2;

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

		@Nullable
		BigInteger atomic(String typed) {
			BigDecimal p = price;
			if (fiat) return p == null ? null : coinFromFiat(typed, p, decimals);
			return parseCoin(typed, decimals);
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
		return row;
	}

	void toggle(boolean shown, String typedUnit, String otherUnit) {
		toggle.setVisibility(shown ? View.VISIBLE : View.GONE);
		toggle.setContentDescription(root.getContext().getString(shown
				? R.string.amt_switch : R.string.amt_switch_unit, typedUnit,
				otherUnit));
	}

	void other(@Nullable CharSequence text) {
		other.setText(text == null ? "" : text);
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
		try {
			BigInteger cents = EthTokens.parseAmount(typed, FIAT_DECIMALS);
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

	@Nullable
	static BigDecimal price(double value) {
		return value > 0 && !Double.isInfinite(value) && !Double.isNaN(value)
				? BigDecimal.valueOf(value) : null;
	}
}
