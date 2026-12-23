package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;

@NotNullByDefault
final class XmrTxViews {

	private XmrTxViews() {
	}

	static String amount(long atomic) {
		long whole = atomic / 1_000_000_000_000L;
		long frac = atomic % 1_000_000_000_000L;
		String f = String.format(Locale.US, "%012d", frac);
		while (f.length() > 4 && f.endsWith("0")) {
			f = f.substring(0, f.length() - 1);
		}
		return whole + "." + f + " XMR";
	}

	static WalletTxView of(Context ctx, XmrTxInfo tx) {
		return of(ctx, tx, System.currentTimeMillis() / 1000L);
	}

	static WalletTxView of(Context ctx, XmrTxInfo tx, long nowSec) {
		boolean received = tx.direction == XmrTxInfo.Direction.IN;
		String amount = amount(tx.amountAtomic);
		WalletTxView.Builder b = new WalletTxView.Builder(WalletCoin.XMR,
				tx.txid).received(received).txid(tx.txid).amount(amount);
		b.date(tx.timestamp > 0 ? WalletTxView.dateTime(tx.timestamp * 1000L)
				: ctx.getString(R.string.wtx_not_known_yet));
		if (tx.failed) {
			String s = ctx.getString(R.string.wallet_xmr_tx_state_failed);
			b.state(WalletTxView.Group.HISTORY, s, s, s,
					WalletTxView.Tone.BAD);
			b.headline(amount).spoken(ctx.getString(
					R.string.wtx_amount_and_state, amount, s));
			b.fee(ctx.getString(received ? R.string.wtx_fee_by_sender
					: R.string.wtx_fee_none));
			return b.build();
		}
		b.headline((received ? "+" : "-") + amount).spoken(ctx.getString(
				received ? R.string.wtx_received_amount
						: R.string.wtx_sent_amount, amount));
		if (tx.uncertain) {
			String s = ctx.getString(R.string.wallet_xmr_tx_state_unresolved);
			b.state(WalletTxView.Group.PENDING, s,
					ctx.getString(R.string.wtx_pill_unclear), s,
					WalletTxView.Tone.WARN);
			b.note(ctx.getString(R.string.wallet_xmr_send_unresolved_body));
		} else if (tx.pending) {
			String s = ctx.getString(R.string.eth_state_pending);
			b.state(WalletTxView.Group.PENDING, s,
					ctx.getString(R.string.wtx_pill_pending), s,
					WalletTxView.Tone.PLAIN);
		} else if (tx.lockedBySender(nowSec)) {
			String s = ctx.getString(R.string.rem12_xmr_tx_locked);
			b.state(WalletTxView.Group.HISTORY, s, s, s,
					WalletTxView.Tone.WARN);
			b.note(ctx.getString(R.string.rem12_xmr_tx_locked_note));
			b.confirmations(String.valueOf(tx.confirmations));
			if (tx.height > 0) b.block(String.valueOf(tx.height));
		} else {
			String s = ctx.getString(R.string.wallet_xmr_tx_state_confirmed);
			b.state(WalletTxView.Group.HISTORY, ctx.getString(
					R.string.wallet_confirmations, tx.confirmations), s, s,
					WalletTxView.Tone.GOOD);
			b.confirmations(String.valueOf(tx.confirmations));
			if (tx.height > 0) b.block(String.valueOf(tx.height));
		}
		if (received) {
			b.fee(ctx.getString(R.string.wtx_fee_by_sender));
		} else if (tx.feeAtomic > 0) {
			b.fee(amount(tx.feeAtomic));
			long total = tx.amountAtomic + tx.feeAtomic;
			if (total >= tx.amountAtomic) b.total(amount(total));
		} else {
			b.fee(ctx.getString(R.string.wtx_fee_unknown));
		}
		return b.build();
	}
}
