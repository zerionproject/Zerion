package com.professor.zerion.android.vault.ui;

import android.content.res.Resources;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcPrice;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.xmr.XmrPrice;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class VaultHomeWallets {

	static final long BTC_PRICE_FRESH_MS = 15L * 60L * 1000L;
	static final long XMR_PRICE_FRESH_MS = 20L * 60L * 1000L;
	private static final long MINUTE_MS = 60_000L;
	private static final long HOUR_MS = 60L * MINUTE_MS;
	private static final long DAY_MS = 24L * HOUR_MS;

	public enum State { CLOSED, NO_WALLET, NOT_OPENED, OWN_PASSWORD, SEEN }

	public static final class Row {

		public final WalletCoin coin;
		@Nullable
		public final String walletId;
		public final String name;
		public final State state;
		public final long amount;
		public final long at;
		public final double fiatRate;
		public final String currency;

		Row(WalletCoin coin, @Nullable String walletId, String name,
				State state, long amount, long at, double fiatRate,
				String currency) {
			this.coin = coin;
			this.walletId = walletId;
			this.name = name;
			this.state = state;
			this.amount = amount;
			this.at = at;
			this.fiatRate = fiatRate;
			this.currency = currency;
		}

		public boolean showsAmount() {
			return state == State.SEEN;
		}

		public boolean showsFiat() {
			return state == State.SEEN && fiatRate > 0;
		}
	}

	public static final class Fiat {

		static final Fiat NONE = new Fiat("", 0, 0);

		final String currency;
		final double btcRate;
		final double xmrRate;

		Fiat(String currency, double btcRate, double xmrRate) {
			this.currency = currency;
			this.btcRate = btcRate;
			this.xmrRate = xmrRate;
		}

		double rateFor(WalletCoin coin) {
			return coin == WalletCoin.BTC ? btcRate : xmrRate;
		}
	}

	private VaultHomeWallets() {
	}

	public static List<Row> closed() {
		List<Row> out = new ArrayList<>();
		for (WalletCoin coin : WalletCoin.values()) {
			out.add(new Row(coin, null, "", State.CLOSED, 0, 0, 0, ""));
		}
		return Collections.unmodifiableList(out);
	}

	static List<Row> closeCoin(List<Row> rows, WalletCoin closing) {
		List<Row> out = new ArrayList<>();
		for (WalletCoin coin : WalletCoin.values()) {
			boolean any = false;
			if (coin != closing) {
				for (Row r : rows) {
					if (r.coin != coin) continue;
					out.add(r);
					any = true;
				}
			}
			if (!any) {
				out.add(new Row(coin, null, "", State.CLOSED, 0, 0, 0, ""));
			}
		}
		return Collections.unmodifiableList(out);
	}

	public static List<Row> rows(List<WalletRecord> wallets,
			Map<String, WalletBalanceCache.Seen> seen,
			@Nullable JSONObject settings, Fiat fiat,
			java.util.function.Predicate<String> moneroViewable) {
		return rows(wallets, seen, settings, fiat, moneroViewable,
				java.util.EnumSet.allOf(WalletCoin.class));
	}

	public static List<Row> rows(List<WalletRecord> wallets,
			Map<String, WalletBalanceCache.Seen> seen,
			@Nullable JSONObject settings, Fiat fiat,
			java.util.function.Predicate<String> moneroViewable,
			java.util.Set<WalletCoin> open) {
		List<Row> out = new ArrayList<>();
		for (WalletCoin coin : WalletCoin.values()) {
			if (!open.contains(coin)) {
				out.add(new Row(coin, null, "", State.CLOSED, 0, 0, 0, ""));
				continue;
			}
			boolean any = false;
			for (WalletRecord w : wallets) {
				if (w.coin != coin) continue;
				any = true;
				String name = displayName(settings, w);
				WalletBalanceCache.Seen s = seen.get(w.id);
				if (!WalletBalanceCache.shownWithoutOwnPassword(w,
						moneroViewable)) {
					out.add(new Row(coin, w.id, name, State.OWN_PASSWORD, 0, 0,
							0, ""));
				} else if (s == null) {
					out.add(new Row(coin, w.id, name, State.NOT_OPENED, 0, 0,
							0, ""));
				} else {
					out.add(new Row(coin, w.id, name, State.SEEN, s.amount,
							s.at, fiat.rateFor(coin), fiat.currency));
				}
			}
			if (!any) {
				out.add(new Row(coin, null, "", State.NO_WALLET, 0, 0, 0, ""));
			}
		}
		return Collections.unmodifiableList(out);
	}

	static String displayName(@Nullable JSONObject settings, WalletRecord w) {
		if (settings != null) {
			JSONObject section = settings.optJSONObject(
					w.coin == WalletCoin.BTC ? "btc" : "xmr");
			JSONObject entry = section == null ? null
					: section.optJSONObject(w.id);
			String nm = entry == null ? "" : entry.optString("nm", "");
			if (!nm.isEmpty()) return nm;
		}
		return w.name;
	}

	static Fiat fiatFrom(@Nullable JSONObject settings, long now) {
		if (settings == null
				|| !settings.optBoolean(BtcWalletSettings.SHOW_FIAT, true)) {
			return Fiat.NONE;
		}
		String currency = settings.optString("currency", "EUR");
		double btc = 0;
		String btcJson = settings.optString("priceRates", "");
		if (!btcJson.isEmpty() && fresh(settings.optLong("priceAt", 0), now,
				BTC_PRICE_FRESH_MS)) {
			try {
				btc = Math.max(0, BtcPrice.Rates.fromJson(btcJson)
						.get(currency));
			} catch (RuntimeException e) {
				btc = 0;
			}
		}
		double xmr = 0;
		String xmrJson = settings.optString("xmrPriceRates", "");
		boolean xmrCurrency = "EUR".equals(currency) || "USD".equals(currency);
		if (xmrCurrency && !xmrJson.isEmpty() && fresh(
				settings.optLong("xmrPriceAt", 0), now, XMR_PRICE_FRESH_MS)) {
			try {
				xmr = Math.max(0, XmrPrice.Rates.fromJson(xmrJson)
						.get(currency));
			} catch (RuntimeException e) {
				xmr = 0;
			}
		}
		if (btc <= 0 && xmr <= 0) return Fiat.NONE;
		return new Fiat(currency, btc, xmr);
	}

	private static boolean fresh(long at, long now, long maxAge) {
		return at > 0 && now >= at && now - at <= maxAge;
	}

	static String amountText(WalletCoin coin, long amount) {
		if (coin == WalletCoin.BTC) return BtcAmountText.formatBtc(amount);
		return xmrText(amount) + " XMR";
	}

	static String xmrText(long atomic) {
		if (atomic == 0) return "0";
		return BigDecimal.valueOf(atomic).movePointLeft(12)
				.stripTrailingZeros().toPlainString();
	}

	static String fiatText(Row row) {
		double units = row.coin == WalletCoin.BTC ? row.amount / 1e8
				: row.amount / 1e12;
		return BtcAmountText.symbolFor(row.currency)
				+ String.format(Locale.US, "%,.2f", units * row.fiatRate);
	}

	static String seenText(Resources res, long at, long now) {
		long age = now - at;
		if (age < MINUTE_MS) return res.getString(R.string.vh_seen_just_now);
		if (age < HOUR_MS) {
			int minutes = (int) (age / MINUTE_MS);
			return res.getQuantityString(R.plurals.vh_seen_minutes, minutes,
					minutes);
		}
		if (age < DAY_MS) {
			int hours = (int) (age / HOUR_MS);
			return res.getQuantityString(R.plurals.vh_seen_hours, hours, hours);
		}
		long d = age / DAY_MS;
		int days = d > 9999 ? 9999 : (int) d;
		return res.getQuantityString(R.plurals.vh_seen_days, days, days);
	}

	static String lineText(Resources res, Row row, long now) {
		switch (row.state) {
			case SEEN:
				return seenText(res, row.at, now);
			case NOT_OPENED:
				return res.getString(R.string.vh_wallet_not_opened);
			case OWN_PASSWORD:
				return res.getString(R.string.vh_wallet_own_password);
			case NO_WALLET:
				return res.getString(R.string.vh_wallet_none);
			default:
				return res.getString(R.string.uw_home_wallet_locked);
		}
	}

	static String nameText(Resources res, Row row) {
		if (!row.name.isEmpty()) return row.name;
		return res.getString(row.coin == WalletCoin.BTC
				? R.string.wallet_asset_bitcoin : R.string.wallet_asset_monero);
	}
}
