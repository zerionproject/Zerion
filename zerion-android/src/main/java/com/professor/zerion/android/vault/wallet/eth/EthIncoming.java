package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthIncoming {

	private static final int MAX_BITS = 256;
	private static final BigInteger REACH =
			BigInteger.valueOf(EthPendingTracker.CONFIRMATIONS);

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
				|| h.behind().containsKey(asset)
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
		List<EthHistory.Entry> fresh = new ArrayList<>();
		for (EthHistory.Entry e : recent) {
			if (e.asset != asset || e.kind != EthHistory.Kind.TOKEN_IN
					|| stored(h, e)) {
				continue;
			}
			fresh.add(e);
		}
		List<EthHistory.Pending> kept = explained(h, asset, out, fresh);
		EthHistory.Reading seen = h.last().get(asset);
		if (fresh.isEmpty() || seen == null) return kept;
		boolean fitted = journal != null && token(h, journal, asset) != null;
		if (!fitted) return kept;
		BigInteger used = sum(explained(h, asset, out, new ArrayList<>()))
				.subtract(sum(kept));
		BigInteger cut = received(asset, new ArrayList<>(), fresh,
				BigInteger.ZERO, seen.block).subtract(used);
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

	private static BigInteger sum(List<EthHistory.Pending> rows) {
		BigInteger sum = BigInteger.ZERO;
		for (EthHistory.Pending p : rows) sum = sum.add(p.amount);
		return sum;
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
			List<EthHistory.Pending> mine = explained(h, a, h.pending(a),
					new ArrayList<>());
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
			next.addAll(explained(h, a, h.pending(a), new ArrayList<>()));
		}
		return h.withPending(next);
	}

	private static List<EthHistory.Pending> explained(EthHistory h,
			WalletBalanceCache.Asset asset, List<EthHistory.Pending> mine,
			List<EthHistory.Entry> fresh) {
		if (asset == WalletBalanceCache.Asset.ETH || mine.isEmpty()) return mine;
		List<EthHistory.Entry> stored = h.entries();
		int n = mine.size();
		BigInteger[] need = new BigInteger[n];
		BigInteger[] spare = new BigInteger[n];
		BigInteger[] low = new BigInteger[n];
		BigInteger[] high = new BigInteger[n];
		for (int i = 0; i < n; i++) {
			EthHistory.Pending p = mine.get(i);
			TreeMap<BigInteger, BigInteger> inside = transfers(asset, stored,
					fresh, p.from, p.to);
			BigInteger now = BigInteger.ZERO;
			for (BigInteger v : inside.values()) now = now.add(v);
			BigInteger own = now.bitLength() > MAX_BITS ? BigInteger.ZERO
					: now.subtract(p.seen).max(BigInteger.ZERO);
			BigInteger used = own.min(p.amount);
			need[i] = p.amount.subtract(used);
			spare[i] = own.subtract(used);
			low[i] = inside.isEmpty() ? p.from : inside.firstKey();
			high[i] = inside.isEmpty() ? p.to : inside.lastKey();
		}
		TreeMap<BigInteger, BigInteger> free = transfers(asset, stored, fresh,
				mine.get(n - 1).to.add(BigInteger.ONE), null);
		BigInteger reach = null;
		for (int i = n - 1; i >= 0; i--) {
			BigInteger limit = mine.get(i).to.add(REACH);
			while (need[i].signum() > 0 && !free.isEmpty()) {
				Map.Entry<BigInteger, BigInteger> e = free.firstEntry();
				if (e.getKey().compareTo(limit) > 0) break;
				BigInteger take = e.getValue().min(need[i]);
				need[i] = need[i].subtract(take);
				reach = reach == null ? e.getKey() : reach.max(e.getKey());
				if (take.equals(e.getValue())) {
					free.pollFirstEntry();
				} else {
					free.put(e.getKey(), e.getValue().subtract(take));
				}
			}
			for (int j = i + 1; j < n && need[i].signum() > 0; j++) {
				if (low[j].compareTo(limit) > 0) break;
				BigInteger take = spare[j].min(need[i]);
				need[i] = need[i].subtract(take);
				spare[j] = spare[j].subtract(take);
			}
		}
		for (int i = 0; i < n; i++) {
			BigInteger floor = mine.get(i).from.subtract(REACH);
			for (int j = i - 1; j >= 0 && need[i].signum() > 0; j--) {
				if (high[j].compareTo(floor) < 0) break;
				BigInteger take = spare[j].min(need[i]);
				need[i] = need[i].subtract(take);
				spare[j] = spare[j].subtract(take);
			}
		}
		List<EthHistory.Pending> out = new ArrayList<>();
		BigInteger from = mine.get(0).from;
		for (int i = 0; i < n; i++) {
			if (need[i].signum() == 0) continue;
			EthHistory.Pending p = mine.get(i);
			int next = i + 1;
			while (next < n && need[next].signum() == 0) next++;
			BigInteger to = next < n ? mine.get(next - 1).to
					: reach == null ? mine.get(n - 1).to
					: reach.max(mine.get(n - 1).to);
			BigInteger start = out.isEmpty() ? from : p.from;
			if (need[i].equals(p.amount) && to.equals(p.to)
					&& start.equals(p.from)) {
				out.add(p);
				continue;
			}
			if (!fresh.isEmpty()) {
				out.add(new EthHistory.Pending(asset, p.from, p.to, need[i],
						p.seen));
				continue;
			}
			BigInteger known = received(asset, stored, new ArrayList<>(),
					start, to);
			out.add(known.bitLength() > MAX_BITS ? p
					: new EthHistory.Pending(asset, start, to, need[i], known));
		}
		return out;
	}

	private static TreeMap<BigInteger, BigInteger> transfers(
			WalletBalanceCache.Asset asset, List<EthHistory.Entry> stored,
			List<EthHistory.Entry> fresh, BigInteger from,
			@Nullable BigInteger to) {
		TreeMap<BigInteger, BigInteger> out = new TreeMap<>();
		Set<String> counted = new HashSet<>();
		for (int pass = 0; pass < 2; pass++) {
			for (EthHistory.Entry e : pass == 0 ? stored : fresh) {
				if (e.asset != asset || e.kind != EthHistory.Kind.TOKEN_IN) {
					continue;
				}
				if (e.toBlock.compareTo(from) < 0
						|| (to != null && e.toBlock.compareTo(to) > 0)) {
					continue;
				}
				byte[] hash = e.txHash();
				if (hash == null) continue;
				if (!counted.add(Hex.toHexString(hash) + ":" + e.logIndex)) {
					continue;
				}
				BigInteger known = out.get(e.toBlock);
				out.put(e.toBlock, known == null ? e.amount
						: known.add(e.amount));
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
		BigInteger top = null;
		while (over.signum() > 0 && !out.isEmpty()) {
			EthHistory.Pending p = out.remove(out.size() - 1);
			if (top == null) top = p.to;
			if (p.amount.compareTo(over) > 0) {
				out.add(new EthHistory.Pending(asset, p.from, p.to,
						p.amount.subtract(over), p.seen));
				over = BigInteger.ZERO;
			} else {
				over = over.subtract(p.amount);
			}
		}
		if (top != null && !out.isEmpty()) {
			EthHistory.Pending p = out.get(out.size() - 1);
			BigInteger known = received(asset, h.entries(), new ArrayList<>(),
					p.from, top);
			if (p.to.compareTo(top) < 0 && known.bitLength() <= MAX_BITS) {
				out.set(out.size() - 1, new EthHistory.Pending(asset, p.from,
						top, p.amount, known));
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
