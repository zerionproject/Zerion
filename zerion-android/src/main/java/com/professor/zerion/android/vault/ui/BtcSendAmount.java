package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class BtcSendAmount {

	static final int DECIMALS = 8;

	interface Source {
		@Nullable
		BtcPrice.Rates rates();

		String currency();

		@Nullable
		Long balance();
	}

	private final Context ctx;
	private final TextInputLayout layout;
	private final EditText field;
	final AmountRow row;
	private final Source source;
	private int unit = BtcAmountText.UNIT_BTC;
	private boolean sweep;
	private boolean ignore;

	BtcSendAmount(View form, Source source) {
		this.ctx = form.getContext();
		this.layout = form.findViewById(R.id.uw_btc_til_amount);
		this.field = form.findViewById(R.id.uw_btc_amount);
		this.source = source;
		row = AmountRow.bind(form, new AmountRow.Actions() {
			@Override
			public void percent(int percent) {
				fillPercent(percent);
			}

			@Override
			public void max() {
				toggleMax();
			}

			@Override
			public void switched() {
				switchUnit();
			}
		});
		row.available(null);
		field.addTextChangedListener(new TextWatcher() {
			@Override
			public void beforeTextChanged(CharSequence s, int start, int count,
					int after) {
			}

			@Override
			public void onTextChanged(CharSequence s, int start, int before,
					int count) {
			}

			@Override
			public void afterTextChanged(Editable s) {
				if (!ignore) sweep = false;
				layout.setError(null);
				refresh();
			}
		});
	}

	int unit() {
		return unit;
	}

	boolean sweep() {
		return sweep;
	}

	String text() {
		Editable e = field.getText();
		return e == null ? "" : e.toString().trim();
	}

	long sats() {
		return BtcAmountText.toSats(unit, text(), source.rates());
	}

	void restore(int priorUnit, String text, boolean priorSweep) {
		unit = priorUnit;
		ignore = true;
		try {
			field.setText(text);
			sweep = priorSweep;
		} finally {
			ignore = false;
		}
	}

	void scanned(String text) {
		unit = BtcAmountText.UNIT_BTC;
		field.setText(text);
	}

	private boolean canSwitch() {
		BtcPrice.Rates r = source.rates();
		return r != null && r.get(source.currency()) > 0;
	}

	private static String btcText(long sat) {
		return BigDecimal.valueOf(sat).movePointLeft(DECIMALS)
				.stripTrailingZeros().toPlainString();
	}

	private void setQuietly(String text) {
		ignore = true;
		try {
			AmountRow.fill(field, text);
		} finally {
			ignore = false;
		}
	}

	private void fillPercent(int percent) {
		Long b = source.balance();
		if (b == null || b <= 0) return;
		long sat = AmountRow.percentOf(BigInteger.valueOf(b), percent,
				DECIMALS, DECIMALS).longValue();
		sweep = false;
		unit = BtcAmountText.UNIT_BTC;
		setQuietly(btcText(sat));
		refresh();
	}

	private void toggleMax() {
		if (sweep) {
			sweep = false;
			refresh();
			return;
		}
		Long b = source.balance();
		if (b == null || b <= 0) {
			refresh();
			return;
		}
		sweep = true;
		unit = BtcAmountText.UNIT_BTC;
		setQuietly(btcText(b));
		refresh();
	}

	private void switchUnit() {
		BtcPrice.Rates rates = source.rates();
		long sat = sats();
		int next = canSwitch()
				? BtcAmountText.nextUnit(unit, source.currency())
				: BtcAmountText.UNIT_BTC;
		unit = next;
		sweep = false;
		if (sat > 0) {
			String text;
			if (next == BtcAmountText.UNIT_BTC) {
				text = btcText(sat);
			} else {
				BigDecimal price = rates == null ? null : AmountRow.price(
						next == BtcAmountText.UNIT_EUR ? rates.eur : rates.usd);
				text = price == null ? "" : AmountRow.fiatOf(
						BigInteger.valueOf(sat), DECIMALS, price).toPlainString();
			}
			setQuietly(text);
		}
		refresh();
	}

	void refresh() {
		boolean canSwitch = canSwitch();
		if (!canSwitch && unit != BtcAmountText.UNIT_BTC) {
			unit = BtcAmountText.UNIT_BTC;
			sweep = false;
			setQuietly("");
		}
		String name = BtcAmountText.unitName(unit);
		row.toggle(canSwitch, name, BtcAmountText.unitName(
				BtcAmountText.nextUnit(unit, source.currency())));
		layout.setSuffixText(name);
		String other = BtcAmountText.equivalent(unit, text(), source.rates(),
				source.currency());
		if (other.isEmpty() && canSwitch) {
			other = BtcAmountText.equivalent(unit, "0", source.rates(),
					source.currency());
		}
		row.other(other);
		Long b = source.balance();
		boolean known = b != null && b > 0;
		row.percentsEnabled(known);
		row.maxState(true, sweep);
		row.note(sweep ? ctx.getString(R.string.uw_btc_max_helper) : null);
	}
}
