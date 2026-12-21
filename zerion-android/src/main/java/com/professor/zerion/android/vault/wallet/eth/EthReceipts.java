package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthReceipts {

	static final int MAX_WINDOW_BLOCKS = 16;
	static final int BLOCKS_PER_CYCLE = 4;
	static final int CONFIRMS_PER_CYCLE = 8;
	static final long CYCLE_BUDGET_MS = 20_000L;
	static final BigInteger FLOOR = BigInteger.TEN.pow(14);

	enum Verdict {
		WAIT,
		NONE,
		EXACT
	}

	static final class Step {

		final EthHistory.Window window;
		@Nullable
		final BigInteger block;
		@Nullable
		final EthChainSource.Received confirm;
		final long epoch;

		Step(EthHistory.Window window, @Nullable BigInteger block,
				@Nullable EthChainSource.Received confirm, long epoch) {
			this.window = window;
			this.block = block;
			this.confirm = confirm;
			this.epoch = epoch;
		}
	}

	static final class Shown {

		private final List<BigInteger> blocks = new ArrayList<>();
		private final List<BigInteger> left = new ArrayList<>();

		Shown(@Nullable EthHistory history,
				List<EthChainSource.Received> fresh) {
			if (history != null) {
				for (EthHistory.Entry e : history.entries()) {
					if (e.kind != EthHistory.Kind.NATIVE_IN) continue;
					blocks.add(e.toBlock);
					left.add(e.amount);
				}
			}
			for (EthChainSource.Received r : fresh) {
				if (stored(history, r.txHash())) continue;
				blocks.add(r.block);
				left.add(r.value);
			}
		}

		BigInteger rest(BigInteger from, BigInteger to, BigInteger amount) {
			BigInteger rest = amount;
			for (int i = 0; i < blocks.size() && rest.signum() > 0; i++) {
				BigInteger at = blocks.get(i);
				if (at.compareTo(from) < 0 || at.compareTo(to) > 0) continue;
				BigInteger take = left.get(i).min(rest);
				left.set(i, left.get(i).subtract(take));
				rest = rest.subtract(take);
			}
			return rest;
		}
	}

	private EthReceipts() {
	}

	@Nullable
	static EthHistory.Reading later(@Nullable EthHistory.Reading a,
			@Nullable EthHistory.Reading b) {
		if (a == null) return b;
		if (b == null) return a;
		return b.block.compareTo(a.block) > 0 ? b : a;
	}

	static EthHistory noted(EthHistory stored,
			@Nullable EthHistory.Reading before,
			@Nullable EthHistory.Reading after) {
		if (before == null || after == null) return stored;
		BigInteger width = after.block.subtract(before.block);
		if (width.signum() <= 0 || width.compareTo(
				BigInteger.valueOf(MAX_WINDOW_BLOCKS)) > 0) {
			return stored;
		}
		if (after.amount.equals(before.amount)) return stored;
		List<EthHistory.Window> next = new ArrayList<>(stored.windows());
		for (EthHistory.Window w : next) {
			if (w.to.compareTo(before.block) > 0) return stored;
		}
		next.add(new EthHistory.Window(before.block, after.block,
				before.amount, after.amount, 0));
		while (next.size() > EthHistory.MAX_WINDOWS) next.remove(0);
		return stored.withWindows(next);
	}

	@Nullable
	static BigInteger increase(EthHistory.Window w, EthJournal journal) {
		BigInteger spent = EthIncoming.ethSpent(journal, w.from, w.to);
		if (spent == null) return null;
		return w.after.subtract(w.before).add(spent);
	}

	static Verdict judge(EthHistory.Window w, EthJournal journal,
			List<EthChainSource.BlockMoves> blocks,
			List<EthChainSource.Received> out) {
		BigInteger increase = increase(w, journal);
		if (increase == null) return Verdict.WAIT;
		if (increase.signum() <= 0) return Verdict.NONE;
		BigInteger sum = BigInteger.ZERO;
		List<EthChainSource.Received> found = new ArrayList<>();
		for (EthChainSource.BlockMoves b : blocks) {
			for (byte[] hash : b.sent()) {
				if (journal.find(hash) == null) return Verdict.NONE;
			}
			for (EthChainSource.Received r : b.received) {
				if (r.block.compareTo(w.from) <= 0
						|| r.block.compareTo(w.to) > 0
						|| r.value.compareTo(FLOOR) < 0) {
					return Verdict.NONE;
				}
				for (EthChainSource.Received known : found) {
					if (Arrays.equals(known.txHash(), r.txHash())) {
						return Verdict.NONE;
					}
				}
				sum = sum.add(r.value);
				found.add(r);
			}
		}
		if (found.isEmpty() || sum.compareTo(increase) > 0) return Verdict.NONE;
		out.addAll(found);
		return Verdict.EXACT;
	}

	static boolean settled(EthChainSource.Received r,
			@Nullable EthChainSource.Receipt receipt) {
		return receipt != null && receipt.status == 1
				&& receipt.blockNumber.equals(r.block)
				&& Arrays.equals(receipt.blockHash, r.blockHash())
				&& Arrays.equals(receipt.txHash, r.txHash());
	}

	static EthHistory.Entry entry(EthChainSource.Received r) {
		return new EthHistory.Entry(EthHistory.Kind.NATIVE_IN,
				WalletBalanceCache.Asset.ETH, r.value, r.from, r.txHash(), -1,
				r.block, r.block);
	}

	static boolean stored(@Nullable EthHistory history, byte[] hash) {
		if (history == null) return false;
		for (EthHistory.Entry e : history.entries()) {
			if (e.kind != EthHistory.Kind.NATIVE_IN) continue;
			byte[] known = e.txHash();
			if (known != null && Arrays.equals(known, hash)) return true;
		}
		return false;
	}

	static List<EthHistory.Window> without(List<EthHistory.Window> all,
			EthHistory.Window gone) {
		List<EthHistory.Window> out = new ArrayList<>();
		for (EthHistory.Window w : all) {
			if (!w.sameBlocks(gone)) out.add(w);
		}
		return out;
	}

	static List<EthHistory.Window> tried(List<EthHistory.Window> all,
			EthHistory.Window failed) {
		List<EthHistory.Window> out = new ArrayList<>();
		for (EthHistory.Window w : all) {
			if (!w.sameBlocks(failed)) {
				out.add(w);
			} else if (w.tries + 1 < EthHistory.MAX_WINDOW_TRIES) {
				out.add(w.tried());
			}
		}
		return out;
	}
}
