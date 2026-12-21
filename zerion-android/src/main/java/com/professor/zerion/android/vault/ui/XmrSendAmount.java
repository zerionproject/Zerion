package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.FiatText;
import com.professor.zerion.android.vault.wallet.xmr.MoneroUri;
import com.professor.zerion.android.vault.wallet.xmr.XmrError;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class XmrSendAmount {

	static final int DECIMALS = 12;
	static final int SHOWN_DECIMALS = 8;
	static final String SYMBOL = "XMR";

	interface Source {
		@Nullable
		XmrPrice.Rates rates();

		String currency();

		long unlocked();

		boolean synced();

		void notSynced();
	}

	private final Context ctx;
	private final TextInputLayout layout;
	private final EditText field;
	final AmountRow row;
	private final Source source;
	private boolean fiat;
	private boolean all;
	private boolean setting;

	XmrSendAmount(View form, Source source) {
		this.ctx = form.getContext();
		this.layout = form.findViewById(R.id.xmr_til_amount);
		this.field = form.findViewById(R.id.xmr_send_amount);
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
				if (!setting) all = false;
				refresh();
			}
		});
	}

	boolean all() {
		return all;
	}

	boolean fiat() {
		return fiat;
	}

	String text() {
		Editable e = field.getText();
		return e == null ? "" : e.toString().trim();
	}

	void start(@Nullable String coinText, boolean sendAll) {
		fiat = false;
		setting = true;
		try {
			if (coinText != null) field.setText(coinText);
			all = sendAll;
		} finally {
			setting = false;
		}
		refresh();
	}

	@Nullable
	private BigDecimal price() {
		XmrPrice.Rates r = source.rates();
		return r == null ? null : AmountRow.price(r.get(source.currency()));
	}

	long atomic(String text) {
		String t = text.trim();
		if (t.isEmpty()) return -1;
		if (!fiat) {
			try {
				return MoneroUri.parseXmrToAtomic(t);
			} catch (XmrError.XmrException e) {
				return -1;
			}
		}
		BigDecimal p = price();
		if (p == null) return -1;
		BigInteger exact = AmountRow.coinFromFiat(t, p, DECIMALS);
		if (exact == null) return -1;
		BigInteger v = AmountRow.roundDown(exact, DECIMALS, SHOWN_DECIMALS);
		if (v.signum() <= 0 || v.bitLength() > 62) return -1;
		return v.longValue();
	}

	static String coinText(long atomic) {
		long whole = atomic / 1_000_000_000_000L;
		long frac = atomic % 1_000_000_000_000L;
		String f = String.format(java.util.Locale.US, "%012d", frac);
		while (f.length() > 4 && f.endsWith("0")) {
			f = f.substring(0, f.length() - 1);
		}
		return whole + "." + f;
	}

	private void setQuietly(String text) {
		setting = true;
		try {
			AmountRow.fill(field, text);
		} finally {
			setting = false;
		}
	}

	private void fillPercent(int percent) {
		long unlocked = source.unlocked();
		if (unlocked <= 0) return;
		long share = AmountRow.percentOf(BigInteger.valueOf(unlocked), percent,
				DECIMALS, DECIMALS).longValue();
		all = false;
		fiat = false;
		setQuietly(coinText(share));
		refresh();
	}

	private void toggleMax() {
		if (all) {
			all = false;
			refresh();
			return;
		}
		long unlocked = source.unlocked();
		if (!source.synced() || unlocked <= 0) {
			refresh();
			source.notSynced();
			return;
		}
		fiat = false;
		all = true;
		setQuietly(coinText(unlocked));
		refresh();
	}

	private void switchUnit() {
		BigDecimal p = price();
		if (p == null) {
			fiat = false;
			refresh();
			return;
		}
		long atomic = atomic(text());
		all = false;
		fiat = !fiat;
		if (atomic > 0) {
			setQuietly(fiat ? AmountRow.fiatOf(BigInteger.valueOf(atomic),
					DECIMALS, p).toPlainString() : coinText(atomic));
		}
		refresh();
	}

	void refresh() {
		BigDecimal p = price();
		if (p == null && fiat) {
			fiat = false;
			all = false;
			setQuietly("");
		}
		String currency = source.currency();
		row.toggle(p != null, fiat ? currency : SYMBOL,
				fiat ? SYMBOL : currency);
		layout.setSuffixText(fiat ? currency : SYMBOL);
		long typed = atomic(text());
		long shown = Math.max(typed, 0);
		if (p == null) {
			row.other(null);
		} else if (fiat) {
			row.other(FiatText.ABOUT + coinText(shown) + " " + SYMBOL);
		} else {
			row.other(FiatText.about(AmountRow.fiatOf(
					BigInteger.valueOf(shown), DECIMALS, p), currency));
		}
		row.percentsEnabled(source.unlocked() > 0);
		row.maxState(true, all);
		row.note(all ? ctx.getString(R.string.xr_send_max_helper) : null);
	}
}
