package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.btc.BtcAmountText;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class BtcTxViews {

	private BtcTxViews() {
	}

	static boolean pending(BtcWallet.TxSummary tx) {
		if (BtcWallet.STATE_FAILED.equals(tx.state)) return false;
		return tx.isPending();
	}

	static boolean holdsCoins(BtcWallet.TxSummary tx) {
		return pending(tx) && tx.outgoing() && tx.createdAt > 0;
	}

	static WalletTxView of(Context ctx, BtcWallet.TxSummary tx,
			WalletTxDates dates, long now) {
		boolean received = !tx.outgoing();
		WalletTxView.Builder b = new WalletTxView.Builder(WalletCoin.BTC,
				tx.txid).received(received).txid(tx.txid);
		String amount = tx.netKnown ? BtcAmountText.formatBtc(tx.amountSat())
				: ctx.getString(R.string.wtx_fee_unknown);
		b.amount(amount);
		b.headline(tx.netKnown ? (received ? "+" : "-") + amount : amount);
		state(ctx, b, tx);
		date(ctx, b, tx, dates);
		if (received) {
			b.fee(ctx.getString(R.string.wtx_fee_by_sender));
		} else if (tx.feeKnown()) {
			b.fee(BtcAmountText.formatBtc(tx.feeSat));
			b.total(BtcAmountText.formatBtc(-tx.netSat));
		} else {
			b.fee(ctx.getString(R.string.wtx_fee_unknown));
		}
		if (tx.height > 0) {
			b.confirmations(String.valueOf(tx.confirmations));
			b.block(String.valueOf(tx.height));
		}
		for (String a : tx.addresses) {
			b.address(WalletTxView.Party.TO, a, a);
		}
		if (holdsCoins(tx)) b.note(ctx.getString(R.string.uw7_coins_held));
		b.action(WalletTxView.Action.VIEW_ON_MEMPOOL);
		if (tx.canStopWaiting(now)) {
			b.action(WalletTxView.Action.STOP_WAITING);
		}
		return b.build();
	}

	private static void state(Context ctx, WalletTxView.Builder b,
			BtcWallet.TxSummary tx) {
		if (BtcWallet.STATE_BROADCASTING.equals(tx.state)) {
			String s = ctx.getString(R.string.wallet_tx_state_broadcasting);
			b.state(WalletTxView.Group.PENDING, s, s, s,
					WalletTxView.Tone.WARN);
		} else if (BtcWallet.STATE_POSSIBLY_SENT.equals(tx.state)) {
			String s = ctx.getString(R.string.wallet_tx_state_possibly_sent);
			b.state(WalletTxView.Group.PENDING, s, s, s,
					WalletTxView.Tone.WARN);
		} else if (BtcWallet.STATE_FAILED.equals(tx.state)) {
			String s = ctx.getString(R.string.wallet_tx_state_failed);
			b.state(WalletTxView.Group.HISTORY, s, s, s,
					WalletTxView.Tone.BAD);
		} else if (tx.isPending()) {
			String s = ctx.getString(R.string.eth_state_pending);
			b.state(WalletTxView.Group.PENDING, s, s, s,
					WalletTxView.Tone.PLAIN);
		} else {
			String s = ctx.getString(R.string.wallet_xmr_tx_state_confirmed);
			b.state(WalletTxView.Group.HISTORY, ctx.getString(
					R.string.wallet_confirmations, tx.confirmations), s, s,
					WalletTxView.Tone.GOOD);
		}
	}

	private static void date(Context ctx, WalletTxView.Builder b,
			BtcWallet.TxSummary tx, WalletTxDates dates) {
		long recorded = tx.createdAt > 0 ? tx.createdAt
				: dates.firstSeenMs(tx.txid);
		if (tx.height > 0) {
			long seconds = dates.blockSeconds(tx.height);
			if (seconds > 0) {
				b.date(WalletTxView.dateTime(seconds * 1000L));
				return;
			}
			b.dateBlock(tx.height);
			if (dates.reading(tx.height)) {
				b.date(ctx.getString(R.string.wtx_date_reading));
				return;
			}
		}
		b.date(recorded > 0 ? WalletTxView.dateTime(recorded)
				: ctx.getString(R.string.wtx_not_known_yet));
	}
}
