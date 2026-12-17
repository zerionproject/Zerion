package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthIncoming {

	private static final int MAX_BITS = 256;

	private EthIncoming() {
	}

	@Nullable
	static BigInteger eth(EthHistory h, EthJournal journal) {
		EthHistory.Reading seen = h.last().get(WalletBalanceCache.Asset.ETH);
		BigInteger base = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (seen == null || base == null || baseWei == null
				|| seen.block.compareTo(base) <= 0) {
			return null;
		}
		BigInteger spent = ethSpent(journal, base, seen.block);
		if (spent == null) return null;
		return bounded(seen.amount.subtract(baseWei).add(spent));
	}

	@Nullable
	static BigInteger ethSpent(EthJournal journal, BigInteger after,
			BigInteger upTo) {
		if (journal.hasUnmined()) return null;
		BigInteger spent = BigInteger.ZERO;
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.included()) continue;
			BigInteger block = r.block;
			if (block == null) return null;
			if (block.compareTo(after) <= 0 || block.compareTo(upTo) > 0) {
				continue;
			}
			if (r.state == EthJournal.State.INCLUDED) return null;
			BigInteger fee = r.feePaid;
			if (fee == null) return null;
			BigInteger value = r.outcome == EthJournal.Outcome.FAILED
					? BigInteger.ZERO : r.value;
			spent = spent.add(value).add(fee);
		}
		return spent;
	}

	@Nullable
	static BigInteger token(EthHistory h, EthJournal journal,
			WalletBalanceCache.Asset asset) {
		EthHistory.Reading ref = h.refs().get(asset);
		EthHistory.Reading seen = h.last().get(asset);
		EthHistory.Flow flow = h.flow(asset);
		if (asset == WalletBalanceCache.Asset.ETH || ref == null
				|| seen == null || flow == null
				|| seen.block.compareTo(ref.block) <= 0) {
			return null;
		}
		BigInteger read = read(h, ref);
		if (seen.block.compareTo(read) < 0) return null;
		if (!ownMovesRead(journal, asset, read)) return null;
		return bounded(seen.amount.subtract(ref.amount).subtract(flow.in)
				.add(flow.out));
	}

	static List<EthHistory.Pending> visible(EthHistory h,
			@Nullable EthJournal journal, WalletBalanceCache.Asset asset,
			List<EthHistory.Entry> recent) {
		List<EthHistory.Pending> out = new ArrayList<>(h.pending(asset));
		if (asset == WalletBalanceCache.Asset.ETH || out.isEmpty()) return out;
		EthHistory.Reading seen = h.last().get(asset);
		if (seen == null) return out;
		List<EthHistory.Entry> fresh = new ArrayList<>();
		for (EthHistory.Entry e : recent) {
			if (e.asset != asset || e.kind != EthHistory.Kind.TOKEN_IN
					|| e.toBlock.compareTo(seen.block) > 0 || stored(h, e)) {
				continue;
			}
			fresh.add(e);
		}
		if (fresh.isEmpty()) return out;
		boolean fitted = journal != null && token(h, journal, asset) != null;
		BigInteger cut = received(asset, new ArrayList<>(), fresh,
				BigInteger.ZERO, seen.block);
		List<EthHistory.Pending> kept = new ArrayList<>();
		for (EthHistory.Pending p : out) {
			BigInteger own = received(asset, new ArrayList<>(), fresh, p.from,
					p.to).min(p.amount);
			cut = cut.subtract(own);
			BigInteger left = p.amount.subtract(own);
			if (left.signum() > 0) {
				kept.add(new EthHistory.Pending(asset, p.from, p.to, left,
						p.seen));
			}
		}
		if (!fitted) return kept;
		while (cut.signum() > 0 && !kept.isEmpty()) {
			EthHistory.Pending p = kept.remove(kept.size() - 1);
			if (p.amount.compareTo(cut) > 0) {
				kept.add(new EthHistory.Pending(asset, p.from, p.to,
						p.amount.subtract(cut), p.seen));
				cut = BigInteger.ZERO;
			} else {
				cut = cut.subtract(p.amount);
			}
		}
		return kept;
	}

	private static boolean stored(EthHistory h, EthHistory.Entry e) {
		byte[] hash = e.txHash();
		if (hash == null) return false;
		for (EthHistory.Entry o : h.entries()) {
			byte[] other = o.txHash();
			if (other != null && o.logIndex == e.logIndex
					&& java.util.Arrays.equals(other, hash)) {
				return true;
			}
		}
		return false;
	}

	static BigInteger expected(EthHistory h, WalletBalanceCache.Asset asset,
			List<EthHistory.Entry> recent, BigInteger upTo) {
		EthHistory.Reading ref = h.refs().get(asset);
		EthHistory.Flow flow = h.flow(asset);
		if (ref == null || flow == null) return BigInteger.ONE.negate();
		BigInteger near = received(asset, new ArrayList<>(), recent,
				read(h, ref).add(BigInteger.ONE), upTo);
		return ref.amount.add(flow.in).subtract(flow.out).add(near);
	}

	private static BigInteger read(EthHistory h, EthHistory.Reading ref) {
		BigInteger scanned = h.scannedTo;
		return scanned == null ? ref.block : scanned.max(ref.block);
	}

	static boolean ownMovesRead(EthJournal journal,
			WalletBalanceCache.Asset asset, BigInteger read) {
		for (EthJournal.Record r : journal.records()) {
			if (r.asset != asset) continue;
			if (r.kind != EthJournal.Kind.TOKEN_TRANSFER
					&& r.kind != EthJournal.Kind.ROUTER_DEPOSIT) {
				continue;
			}
			if (r.state.unmined()) return false;
			if (!r.state.included()) continue;
			BigInteger block = r.block;
			if (block == null || block.compareTo(read) > 0) return false;
		}
		return true;
	}

	static BigInteger received(WalletBalanceCache.Asset asset,
			List<EthHistory.Entry> stored, List<EthHistory.Entry> recent,
			BigInteger from, BigInteger to) {
		BigInteger sum = BigInteger.ZERO;
		Set<String> counted = new HashSet<>();
		for (int pass = 0; pass < 2; pass++) {
			for (EthHistory.Entry e : pass == 0 ? stored : recent) {
				if (e.asset != asset || e.kind != EthHistory.Kind.TOKEN_IN) {
					continue;
				}
				if (e.toBlock.compareTo(from) < 0
						|| e.toBlock.compareTo(to) > 0) {
					continue;
				}
				byte[] hash = e.txHash();
				if (hash == null) continue;
				if (!counted.add(Hex.toHexString(hash) + ":" + e.logIndex)) {
					continue;
				}
				sum = sum.add(e.amount);
			}
		}
		return sum;
	}

	static EthHistory reconcile(EthHistory h, @Nullable EthJournal journal,
			Set<WalletBalanceCache.Asset> shown) {
		List<EthHistory.Pending> next = new ArrayList<>();
		List<WalletBalanceCache.Asset> assets = new ArrayList<>();
		assets.add(WalletBalanceCache.Asset.ETH);
		for (WalletBalanceCache.Asset a : shown) {
			if (a != WalletBalanceCache.Asset.ETH) assets.add(a);
		}
		for (WalletBalanceCache.Asset a : assets) {
			List<EthHistory.Pending> mine = explained(h, a, h.pending(a));
			BigInteger total = null;
			if (journal != null) {
				total = a == WalletBalanceCache.Asset.ETH ? eth(h, journal)
						: token(h, journal, a);
			}
			if (total != null) mine = fitted(h, a, mine, total);
			next.addAll(mine);
		}
		return h.withPending(next);
	}

	static EthHistory withoutExplained(EthHistory h) {
		List<EthHistory.Pending> next = new ArrayList<>();
		for (WalletBalanceCache.Asset a : WalletBalanceCache.Asset.values()) {
			next.addAll(explained(h, a, h.pending(a)));
		}
		return h.withPending(next);
	}

	private static List<EthHistory.Pending> explained(EthHistory h,
			WalletBalanceCache.Asset asset, List<EthHistory.Pending> mine) {
		if (asset == WalletBalanceCache.Asset.ETH) return mine;
		List<EthHistory.Pending> out = new ArrayList<>();
		for (EthHistory.Pending p : mine) {
			BigInteger now = received(asset, h.entries(), new ArrayList<>(),
					p.from, p.to);
			if (now.compareTo(p.seen) <= 0 || now.bitLength() > MAX_BITS) {
				out.add(p);
				continue;
			}
			BigInteger left = p.amount.subtract(now.subtract(p.seen));
			if (left.signum() > 0) {
				out.add(new EthHistory.Pending(asset, p.from, p.to, left, now));
			}
		}
		return out;
	}

	private static List<EthHistory.Pending> fitted(EthHistory h,
			WalletBalanceCache.Asset asset, List<EthHistory.Pending> mine,
			BigInteger total) {
		List<EthHistory.Pending> out = new ArrayList<>(mine);
		BigInteger sum = BigInteger.ZERO;
		for (EthHistory.Pending p : out) sum = sum.add(p.amount);
		BigInteger over = sum.subtract(total);
		while (over.signum() > 0 && !out.isEmpty()) {
			EthHistory.Pending p = out.remove(out.size() - 1);
			if (p.amount.compareTo(over) > 0) {
				out.add(new EthHistory.Pending(asset, p.from, p.to,
						p.amount.subtract(over), p.seen));
				over = BigInteger.ZERO;
			} else {
				over = over.subtract(p.amount);
			}
		}
		BigInteger more = total.subtract(sum);
		EthHistory.Reading seen = h.last().get(asset);
		if (more.signum() <= 0 || seen == null) return out;
		BigInteger anchor;
		if (asset == WalletBalanceCache.Asset.ETH) {
			anchor = h.baselineBlock;
		} else {
			EthHistory.Reading ref = h.refs().get(asset);
			anchor = ref == null ? null : ref.block;
		}
		if (anchor == null) return out;
		EthHistory.Pending newest = out.isEmpty() ? null
				: out.get(out.size() - 1);
		BigInteger from = (newest == null ? anchor : newest.to.max(anchor))
				.add(BigInteger.ONE);
		if (newest != null && from.compareTo(seen.block) > 0) {
			out.set(out.size() - 1, new EthHistory.Pending(asset, newest.from,
					newest.to, newest.amount.add(more), newest.seen));
			return out;
		}
		if (from.compareTo(seen.block) > 0) return out;
		BigInteger known = asset == WalletBalanceCache.Asset.ETH
				? BigInteger.ZERO
				: received(asset, h.entries(), new ArrayList<>(), from,
						seen.block);
		if (known.bitLength() > MAX_BITS) return out;
		out.add(new EthHistory.Pending(asset, from, seen.block, more, known));
		while (out.size() > EthHistory.MAX_PENDING_PER_ASSET) {
			EthHistory.Pending a = out.remove(0);
			EthHistory.Pending b = out.remove(0);
			BigInteger both = a.amount.add(b.amount);
			BigInteger counted = a.seen.add(b.seen);
			if (both.bitLength() > MAX_BITS || counted.bitLength() > MAX_BITS) {
				out.add(0, b);
				continue;
			}
			out.add(0, new EthHistory.Pending(asset, a.from, b.to, both,
					counted));
		}
		return out;
	}

	private static BigInteger bounded(BigInteger v) {
		return v.signum() > 0 && v.bitLength() <= MAX_BITS ? v
				: BigInteger.ZERO;
	}
}
