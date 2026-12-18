package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;

import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSendAmount {

	static final long NO_REQUEST = -1L;
	static final int SHOWN_DECIMALS = 8;

	interface MaxAsk {
		long ask(@Nullable String destination, boolean fast);
	}

	private final Context ctx;
	private final TextInputLayout layout;
	private final EditText field;
	final AmountRow row;
	private final MaxAsk maxAsk;
	private final Supplier<String> destination;
	private final BooleanSupplier fast;
	private WalletBalanceCache.Asset asset = WalletBalanceCache.Asset.ETH;
	private AmountRow.Units units = units(asset);
	@Nullable
	private EthViewModel.Fiat fiat;
	@Nullable
	private EthBalances balances;
	private long maxRequest = NO_REQUEST;
	private boolean maxed;
	private boolean filling;

	EthSendAmount(View form, MaxAsk maxAsk, Supplier<String> destination,
			BooleanSupplier fast) {
		this.ctx = form.getContext();
		this.layout = form.findViewById(R.id.eth_til_amount);
		this.field = form.findViewById(R.id.eth_send_amount);
		this.maxAsk = maxAsk;
		this.destination = destination;
		this.fast = fast;
		row = AmountRow.bind(form, new AmountRow.Actions() {
			@Override
			public void percent(int percent) {
				fillPercent(percent);
			}

			@Override
			public void max() {
				fillMax();
			}

			@Override
			public void switched() {
				switchUnit();
			}
		});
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
				if (!filling) {
					maxed = false;
					maxRequest = NO_REQUEST;
				}
				render();
			}
		});
		render();
	}

	static int shownDecimals(WalletBalanceCache.Asset a) {
		return Math.min(a.decimals, SHOWN_DECIMALS);
	}

	private static AmountRow.Units units(WalletBalanceCache.Asset a) {
		return new AmountRow.Units(a.decimals, shownDecimals(a));
	}

	WalletBalanceCache.Asset asset() {
		return asset;
	}

	void asset(WalletBalanceCache.Asset next) {
		if (next == asset) return;
		asset = next;
		units = units(next);
		maxed = false;
		maxRequest = NO_REQUEST;
		row.note(null);
		price();
		render();
	}

	void fiat(@Nullable EthViewModel.Fiat next) {
		fiat = next;
		price();
		render();
	}

	void balances(@Nullable EthBalances next) {
		balances = next;
		render();
	}

	void speedChanged() {
		if (maxed && asset == WalletBalanceCache.Asset.ETH) fillMax();
	}

	boolean fiatTyped() {
		return units.fiat();
	}

	@Nullable
	BigInteger amount() {
		return units.atomic(text());
	}

	@Nullable
	String typedFiat() {
		String v = units.typedFiat(text());
		if (v == null) return null;
		String c = units.currency();
		return BtcAmountText.symbolFor(c) + v + " " + c;
	}

	void maxResult(EthViewModel.Max m) {
		if (m.request != maxRequest) return;
		maxRequest = NO_REQUEST;
		BigInteger amount = m.amount;
		if (amount == null || asset != WalletBalanceCache.Asset.ETH) {
			maxed = false;
			row.note(m.message == 0 ? null : ctx.getString(
					R.string.amt_max_failed, ctx.getString(m.message)));
			render();
			return;
		}
		row.note(null);
		fillCoin(amount);
		maxed = true;
		render();
	}

	private void price() {
		EthViewModel.Fiat f = fiat;
		EthPrice.Rates r = f == null || !f.shown ? null : f.rates;
		BigDecimal p = r == null ? null : r.get(asset, f.currency);
		if (units.price(p, f == null ? "" : f.currency)) {
			filling = true;
			try {
				AmountRow.fill(field, "");
			} finally {
				filling = false;
			}
		}
	}

	@Nullable
	private BigInteger spendable() {
		EthBalances b = EthWalletDetailFragment.spendable(balances);
		return b == null ? null : b.get(asset);
	}

	private String text() {
		Editable e = field.getText();
		return e == null ? "" : e.toString();
	}

	private void fillCoin(BigInteger atomic) {
		filling = true;
		try {
			units.coin();
			AmountRow.fill(field, AmountRow.coinText(atomic, asset.decimals));
		} finally {
			filling = false;
		}
	}

	private void fillPercent(int percent) {
		BigInteger have = spendable();
		if (have == null || have.signum() <= 0) return;
		row.note(null);
		fillCoin(AmountRow.percentOf(have, percent, asset.decimals,
				shownDecimals(asset)));
	}

	private void fillMax() {
		if (asset != WalletBalanceCache.Asset.ETH) {
			BigInteger have = spendable();
			if (have == null || have.signum() <= 0) return;
			row.note(null);
			fillCoin(have);
			maxed = true;
			render();
			return;
		}
		String to = destination.get();
		maxRequest = maxAsk.ask(to.trim().isEmpty() ? null : to.trim(),
				fast.getAsBoolean());
		row.note(ctx.getString(R.string.amt_max_checking));
		render();
	}

	private void switchUnit() {
		if (!units.canSwitch()) return;
		filling = true;
		try {
			String next = units.switchText(text());
			AmountRow.fill(field, next);
		} finally {
			filling = false;
		}
		render();
	}

	private void render() {
		boolean canSwitch = units.canSwitch();
		String symbol = asset.symbol;
		String currency = units.currency();
		row.toggle(canSwitch, units.fiat() ? currency : symbol,
				units.fiat() ? symbol : currency);
		layout.setSuffixText(units.fiat() ? currency : symbol);
		BigInteger typed = units.atomic(text());
		BigInteger shownAmount = typed == null ? BigInteger.ZERO : typed;
		if (!canSwitch) {
			row.other(null);
		} else if (units.fiat()) {
			row.other("≈ " + EthText.amount(asset, shownAmount));
		} else {
			EthViewModel.Fiat f = fiat;
			row.other(f == null ? null : EthText.fiatLine(f.rates, asset,
					shownAmount, f.currency));
		}
		row.available(EthWalletDetailFragment.availableText(ctx, asset,
				balances));
		BigInteger have = spendable();
		boolean known = have != null && have.signum() > 0;
		row.percentsEnabled(known);
		boolean waiting = maxRequest != NO_REQUEST;
		row.maxState(!waiting && (asset == WalletBalanceCache.Asset.ETH
				|| known), false);
	}
}
