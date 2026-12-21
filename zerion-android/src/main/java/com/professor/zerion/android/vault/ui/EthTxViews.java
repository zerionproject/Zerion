package com.professor.zerion.android.vault.ui;

import android.content.Context;

import androidx.annotation.StringRes;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthPendingTracker;
import com.professor.zerion.android.vault.wallet.eth.EthPoisonGuard;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthTxViews {

	interface Replacer {

		void speedUp(byte[] hash);

		void cancel(byte[] hash);
	}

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

	static boolean failed(EthWallet.HistoryRow r) {
		EthJournal.State s = r.state;
		if (r.direction != EthWallet.HistoryRow.Direction.OUT || s == null) {
			return false;
		}
		return s == EthJournal.State.FAILED_ONCHAIN || (s.included()
				&& EthText.outcome(r) == EthJournal.Outcome.FAILED);
	}

	static boolean neverLeft(EthWallet.HistoryRow r) {
		EthJournal.State s = r.state;
		if (r.direction != EthWallet.HistoryRow.Direction.OUT) return false;
		return s == EthJournal.State.NOT_SENT || s == EthJournal.State.DROPPED
				|| s == EthJournal.State.REPLACED;
	}

	static String key(EthWallet.HistoryRow r) {
		byte[] hash = r.txHash();
		StringBuilder sb = new StringBuilder(r.direction.name()).append(':')
				.append(r.asset.name()).append(':');
		if (hash != null) {
			sb.append(EthText.hash(hash));
			if (r.logIndex >= 0) sb.append(':').append(r.logIndex);
			return sb.toString();
		}
		return sb.append(r.fromBlock).append(':').append(r.block).append(':')
				.append(r.amount).toString();
	}

	@Nullable
	static EthWallet.HistoryRow successor(@Nullable String key,
			@Nullable List<EthWallet.HistoryRow> rows) {
		if (key == null || rows == null) return null;
		String[] parts = key.split(":", -1);
		if (parts.length != 5
				|| !parts[0].equals(EthWallet.HistoryRow.Direction.IN.name())
				|| !parts[1].equals(WalletBalanceCache.Asset.ETH.name())) {
			return null;
		}
		BigInteger from;
		BigInteger to;
		BigInteger amount;
		try {
			from = new BigInteger(parts[2]);
			to = new BigInteger(parts[3]);
			amount = new BigInteger(parts[4]);
		} catch (NumberFormatException e) {
			return null;
		}
		EthWallet.HistoryRow found = null;
		EthWallet.HistoryRow change = null;
		int named = 0;
		int changes = 0;
		for (EthWallet.HistoryRow r : rows) {
			if (r.direction != EthWallet.HistoryRow.Direction.IN
					|| r.asset != WalletBalanceCache.Asset.ETH
					|| r.visibility != EthPoisonGuard.Row.SHOWN
					|| r.block == null) {
				continue;
			}
			if (r.txHash() == null) {
				BigInteger start = r.fromBlock == null ? r.block : r.fromBlock;
				if (start.compareTo(to) <= 0 && r.block.compareTo(from) >= 0) {
					changes++;
					change = r;
				}
				continue;
			}
			if (r.block.compareTo(from) < 0 || r.block.compareTo(to) > 0) {
				continue;
			}
			named++;
			found = r;
		}
		if (changes > 0) return changes == 1 ? change : null;
		return named == 1 && found.amount.equals(amount) ? found : null;
	}

	static boolean gone(@Nullable String key,
			@Nullable List<EthWallet.HistoryRow> rows) {
		return key != null && rows != null && key.startsWith(
				EthWallet.HistoryRow.Direction.IN.name() + ':'
						+ WalletBalanceCache.Asset.ETH.name() + ':');
	}

	@Nullable
	static byte[] actionHash(WalletTxView shown) {
		if (shown.coin != WalletCoin.ETH || shown.txids.size() != 1) {
			return null;
		}
		String id = shown.txids.get(0);
		if (id.length() != 66 || !id.startsWith("0x")) return null;
		try {
			return org.bouncycastle.util.encoders.Hex.decode(id.substring(2));
		} catch (RuntimeException e) {
			return null;
		}
	}

	static boolean act(WalletTxView.Action action, WalletTxView shown,
			Replacer to) {
		if (action != WalletTxView.Action.SPEED_UP
				&& action != WalletTxView.Action.CANCEL_SEND) {
			return false;
		}
		byte[] hash = actionHash(shown);
		if (hash == null) return false;
		if (action == WalletTxView.Action.SPEED_UP) {
			to.speedUp(hash);
		} else {
			to.cancel(hash);
		}
		return true;
	}

	static WalletTxView of(Context ctx, EthWallet.HistoryRow r,
			WalletTxDates dates) {
		boolean received = r.direction == EthWallet.HistoryRow.Direction.IN;
		boolean own = r.direction == EthWallet.HistoryRow.Direction.OUT;
		boolean kept = failed(r) || neverLeft(r);
		String amount = EthText.amount(r.asset, r.amount);
		String pill = ctx.getString(pill(r));
		WalletTxView.Builder b = new WalletTxView.Builder(WalletCoin.ETH,
				key(r)).received(received).amount(amount);
		int kind = EthText.kindLabel(r);
		if (kept) {
			b.headline(amount).spoken(ctx.getString(
					R.string.wtx_amount_and_state, amount, pill));
		} else if (EthText.movesNothing(r)) {
			b.headline(amount).spoken(ctx.getString(
					R.string.wtx_amount_and_state, ctx.getString(kind),
					amount));
		} else {
			b.headline((received ? "+" : "-") + amount).spoken(ctx.getString(
					received ? R.string.wtx_received_amount
							: R.string.wtx_sent_amount, amount));
		}
		String label = statusText(ctx, r);
		b.state(pending(r) ? WalletTxView.Group.PENDING
				: WalletTxView.Group.HISTORY, kind == 0 ? label
				: ctx.getString(R.string.wt9_tx_kind_state,
				ctx.getString(kind), label), pill, label, tone(r));
		date(ctx, b, r, dates, own);
		fee(ctx, b, r, received, own);
		byte[] hash = r.txHash();
		if (hash != null) {
			b.txid(EthText.hash(hash));
		} else if (received && (!r.provisional
				|| r.asset == WalletBalanceCache.Asset.ETH)) {
			b.txidNote(ctx.getString(R.string.wt9_txid_balance_change));
		} else {
			b.txidNote(ctx.getString(R.string.wtx_txid_not_known_yet));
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
		if (kind != 0) b.note(ctx.getString(EthText.kindNote(r)));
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
		if (failed(r)) return ctx.getString(R.string.eth_state_failed);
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

	@StringRes
	static int pill(EthWallet.HistoryRow r) {
		switch (r.direction) {
			case IN:
				if (r.provisional) return R.string.wtx_pill_pending;
				return r.confirming ? R.string.wtx_pill_confirming
						: R.string.eth_state_confirmed;
			case OUT_OTHER:
				return R.string.eth_result_sent;
			case GAP:
				return R.string.wtx_pill_unclear;
			default:
				break;
		}
		EthJournal.State s = r.state;
		if (s == null) return R.string.wtx_pill_unclear;
		if (failed(r)) return R.string.wallet_tx_state_failed;
		if (s.unmined() && r.stuck) return R.string.eth_state_stuck;
		switch (s) {
			case SIGNED:
			case SENT:
				return R.string.wtx_pill_pending;
			case POSSIBLY_SENT:
				return R.string.wtx_pill_unclear;
			case NOT_SENT:
				return R.string.eth_state_not_sent;
			case REPLACED:
				return R.string.eth_state_replaced;
			case DROPPED:
				return R.string.wtx_pill_dropped;
			default:
				break;
		}
		if (EthText.outcome(r) == EthJournal.Outcome.UNCLEAR) {
			return R.string.wtx_pill_unclear;
		}
		return s == EthJournal.State.INCLUDED ? R.string.wtx_pill_confirming
				: R.string.eth_state_confirmed;
	}

	static WalletTxView.Tone tone(EthWallet.HistoryRow r) {
		EthJournal.State s = r.state;
		if (failed(r) || s == EthJournal.State.DROPPED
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
		String recorded = own && r.createdAt > 0
				? WalletTxView.dateTime(r.createdAt)
				: ctx.getString(R.string.wtx_not_known_yet);
		BigInteger block = r.block;
		if (block == null || block.bitLength() > 62) {
			b.date(recorded);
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
		b.date(dates.reading(number)
				? ctx.getString(R.string.wtx_date_reading) : recorded);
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
		if (neverLeft(r)) {
			b.fee(ctx.getString(R.string.wtx_fee_none));
			return;
		}
		String paid = r.feePaid == null ? null
				: EthText.amount(WalletBalanceCache.Asset.ETH, r.feePaid);
		if (paid != null) {
			b.fee(paid);
			if (failed(r) || (EthText.movesNothing(r)
					&& r.outcome == EthJournal.Outcome.SUCCEEDED)) {
				b.total(paid);
			} else if (EthText.outcome(r) == EthJournal.Outcome.SUCCEEDED) {
				b.total(r.asset == WalletBalanceCache.Asset.ETH
						? EthText.amount(WalletBalanceCache.Asset.ETH,
						r.amount.add(r.feePaid))
						: ctx.getString(R.string.wtx_total_two,
						EthText.amount(r.asset, r.amount), paid));
			}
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
