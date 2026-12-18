package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPendingTracker;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;

@NotNullByDefault
final class EthTxViews {

	private EthTxViews() {
	}

	static boolean shown(EthWallet.HistoryRow r) {
		return r.direction != EthWallet.HistoryRow.Direction.GAP;
	}

	static boolean pending(EthWallet.HistoryRow r) {
		switch (r.direction) {
			case IN:
				return r.confirming || r.provisional;
			case OUT:
				return r.state != null && r.state.unmined();
			default:
				return false;
		}
	}

	static String key(EthWallet.HistoryRow r) {
		byte[] hash = r.txHash();
		StringBuilder sb = new StringBuilder(r.direction.name()).append(':')
				.append(r.asset.name()).append(':');
		if (hash != null) return sb.append(EthText.hash(hash)).toString();
		return sb.append(r.fromBlock).append(':').append(r.block).append(':')
				.append(r.amount).toString();
	}

	static WalletTxView of(Context ctx, EthWallet.HistoryRow r,
			WalletTxDates dates) {
		boolean received = r.direction == EthWallet.HistoryRow.Direction.IN;
		boolean own = r.direction == EthWallet.HistoryRow.Direction.OUT;
		String amount = EthText.amount(r.asset, r.amount);
		WalletTxView.Builder b = new WalletTxView.Builder(WalletCoin.ETH,
				key(r)).received(received).amount(amount)
				.headline((received ? "+" : "-") + amount);
		String label = statusText(ctx, r);
		b.state(pending(r) ? WalletTxView.Group.PENDING
				: WalletTxView.Group.HISTORY, label, label, label, tone(r));
		date(ctx, b, r, dates, own);
		fee(ctx, b, r, received, own);
		byte[] hash = r.txHash();
		if (hash != null) {
			b.txid(EthText.hash(hash));
		} else if (r.asset == WalletBalanceCache.Asset.ETH && received) {
			b.txidNote(ctx.getString(R.string.wtx_txid_plain_eth));
		} else {
			b.txidNote(ctx.getString(R.string.wtx_not_known_yet));
		}
		long confirmations = r.confirmations();
		if (confirmations >= 0) b.confirmations(String.valueOf(confirmations));
		if (r.block != null) {
			b.block(r.singleBlock() ? r.block.toString()
					: ctx.getString(R.string.wtx_block_range,
					String.valueOf(r.fromBlock), r.block.toString()));
		}
		if (r.counterparty != null) {
			b.address(received ? WalletTxView.Party.FROM
							: WalletTxView.Party.TO,
					EthText.grouped(r.counterparty),
					r.counterparty.toChecksumString());
		}
		if (r.stuck) b.note(ctx.getString(R.string.eth_tx_stuck_note));
		if (r.state == EthJournal.State.POSSIBLY_SENT) {
			b.note(ctx.getString(R.string.eth_tx_possibly_note));
		}
		if (r.replaceable && hash != null) {
			b.action(WalletTxView.Action.SPEED_UP);
			b.action(WalletTxView.Action.CANCEL_SEND);
		}
		return b.build();
	}

	static String statusText(Context ctx, EthWallet.HistoryRow r) {
		if (r.direction == EthWallet.HistoryRow.Direction.IN && r.confirming
				&& !r.provisional) {
			long n = r.confirmations();
			if (n >= 0) {
				return ctx.getString(R.string.wtx_in_block_progress,
						(int) Math.min(n, EthPendingTracker.CONFIRMATIONS),
						EthPendingTracker.CONFIRMATIONS);
			}
		}
		return ctx.getString(EthText.stateLabel(r));
	}

	static WalletTxView.Tone tone(EthWallet.HistoryRow r) {
		EthJournal.State s = r.state;
		if (s == EthJournal.State.FAILED_ONCHAIN
				|| s == EthJournal.State.DROPPED
				|| s == EthJournal.State.NOT_SENT) {
			return WalletTxView.Tone.BAD;
		}
		if (EthText.warns(r)) return WalletTxView.Tone.WARN;
		if (pending(r)) return WalletTxView.Tone.PLAIN;
		if (r.direction == EthWallet.HistoryRow.Direction.IN) {
			return WalletTxView.Tone.GOOD;
		}
		if (s == EthJournal.State.CONFIRMED || s == EthJournal.State.FINAL) {
			return WalletTxView.Tone.GOOD;
		}
		return WalletTxView.Tone.PLAIN;
	}

	private static void date(Context ctx, WalletTxView.Builder b,
			EthWallet.HistoryRow r, WalletTxDates dates, boolean own) {
		if (own) {
			b.date(r.createdAt > 0 ? WalletTxView.dateTime(r.createdAt)
					: ctx.getString(R.string.wtx_not_known_yet));
			return;
		}
		BigInteger block = r.block;
		if (block == null || block.bitLength() > 62) {
			b.date(ctx.getString(R.string.wtx_not_known_yet));
			return;
		}
		long number = block.longValue();
		long seconds = r.blockTime > 0 ? r.blockTime
				: dates.blockSeconds(number);
		if (seconds > 0) {
			String at = WalletTxView.dateTime(seconds * 1000L);
			b.date(r.singleBlock() ? at
					: ctx.getString(R.string.wtx_date_no_later, at));
			return;
		}
		b.dateBlock(number);
		b.date(ctx.getString(dates.reading(number)
				? R.string.wtx_date_reading : R.string.wtx_not_known_yet));
	}

	private static void fee(Context ctx, WalletTxView.Builder b,
			EthWallet.HistoryRow r, boolean received, boolean own) {
		if (received) {
			b.fee(ctx.getString(R.string.wtx_fee_by_sender));
			return;
		}
		EthJournal.State s = r.state;
		if (!own || s == null) {
			b.fee(ctx.getString(R.string.wtx_fee_unknown));
			return;
		}
		if (r.feePaid != null) {
			String fee = EthText.amount(WalletBalanceCache.Asset.ETH,
					r.feePaid);
			b.fee(fee);
			if (r.asset == WalletBalanceCache.Asset.ETH) {
				b.total(EthText.amount(WalletBalanceCache.Asset.ETH,
						r.amount.add(r.feePaid)));
			} else {
				b.total(ctx.getString(R.string.wtx_total_two,
						EthText.amount(r.asset, r.amount), fee));
			}
			return;
		}
		if (s == EthJournal.State.NOT_SENT || s == EthJournal.State.DROPPED
				|| s == EthJournal.State.REPLACED) {
			b.fee(ctx.getString(R.string.wtx_fee_none));
			return;
		}
		if (r.feeCap != null) {
			b.fee(ctx.getString(R.string.wtx_fee_up_to, EthText.amount(
					WalletBalanceCache.Asset.ETH, r.feeCap)));
			return;
		}
		b.fee(ctx.getString(R.string.wtx_fee_unknown));
	}
}
