package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthHistory {

	public static final int MAX_ENTRIES = 1000;
	public static final int MAX_FAILURES = 1000;
	public static final int MAX_PENDING_PER_ASSET = 8;
	public static final int MAX_WINDOWS = 8;
	public static final int MAX_WINDOW_TRIES = 6;

	private static final String MAGIC = "ZETHH1";
	private static final String NONE = "-";
	private static final Pattern HASH = Pattern.compile("^[0-9a-f]{64}$");
	private static final Pattern ADDRESS = Pattern.compile("^[0-9a-f]{40}$");
	private static final Pattern DECIMAL =
			Pattern.compile("^(0|[1-9][0-9]{0,77})$");
	private static final int MAX_BITS = 256;

	public enum Kind {
		TOKEN_IN,
		TOKEN_OUT_OTHER,
		ETH_IN,
		GAP,
		PLAIN_IN,
		NATIVE_IN
	}

	public static final class Window {

		public final BigInteger from;
		public final BigInteger to;
		public final BigInteger before;
		public final BigInteger after;
		public final int tries;

		public Window(BigInteger from, BigInteger to, BigInteger before,
				BigInteger after, int tries) {
			if (from.signum() < 0 || to.compareTo(from) <= 0
					|| to.subtract(from).compareTo(BigInteger.valueOf(
							EthReceipts.MAX_WINDOW_BLOCKS)) > 0
					|| before.signum() < 0 || before.bitLength() > MAX_BITS
					|| after.signum() < 0 || after.bitLength() > MAX_BITS
					|| tries < 0 || tries > MAX_WINDOW_TRIES) {
				throw bad();
			}
			this.from = from;
			this.to = to;
			this.before = before;
			this.after = after;
			this.tries = tries;
		}

		public boolean sameBlocks(Window o) {
			return from.equals(o.from) && to.equals(o.to);
		}

		boolean same(Window o) {
			return sameBlocks(o) && before.equals(o.before)
					&& after.equals(o.after) && tries == o.tries;
		}

		Window tried() {
			return new Window(from, to, before, after, tries + 1);
		}
	}

	public static final class Reading {

		public final BigInteger block;
		public final BigInteger amount;
		public final long at;

		public Reading(BigInteger block, BigInteger amount, long at) {
			if (block.signum() < 0 || amount.signum() < 0
					|| amount.bitLength() > MAX_BITS || at < 0) {
				throw bad();
			}
			this.block = block;
			this.amount = amount;
			this.at = at;
		}

		boolean sameAmount(@Nullable Reading o) {
			return o != null && amount.equals(o.amount);
		}

		boolean same(@Nullable Reading o) {
			return o != null && amount.equals(o.amount) && block.equals(o.block)
					&& at == o.at;
		}
	}

	public static final class Flow {

		static final Flow NONE = new Flow(BigInteger.ZERO, BigInteger.ZERO);

		public final BigInteger in;
		public final BigInteger out;

		Flow(BigInteger in, BigInteger out) {
			if (in.signum() < 0 || out.signum() < 0
					|| in.bitLength() > MAX_BITS || out.bitLength() > MAX_BITS) {
				throw bad();
			}
			this.in = in;
			this.out = out;
		}

		boolean same(@Nullable Flow o) {
			return o != null && in.equals(o.in) && out.equals(o.out);
		}
	}

	public static final class Pending {

		public final WalletBalanceCache.Asset asset;
		public final BigInteger from;
		public final BigInteger to;
		public final BigInteger amount;
		public final BigInteger seen;

		public Pending(WalletBalanceCache.Asset asset, BigInteger from,
				BigInteger to, BigInteger amount, BigInteger seen) {
			if (from.signum() < 0 || to.compareTo(from) < 0
					|| amount.signum() <= 0 || amount.bitLength() > MAX_BITS
					|| seen.signum() < 0 || seen.bitLength() > MAX_BITS) {
				throw bad();
			}
			this.asset = asset;
			this.from = from;
			this.to = to;
			this.amount = amount;
			this.seen = seen;
		}

		boolean same(Pending o) {
			return asset == o.asset && from.equals(o.from) && to.equals(o.to)
					&& amount.equals(o.amount) && seen.equals(o.seen);
		}
	}

	public static final class Entry {

		public final Kind kind;
		public final WalletBalanceCache.Asset asset;
		public final BigInteger amount;
		@Nullable
		public final EthAddress counterparty;
		@Nullable
		private final byte[] txHash;
		public final long logIndex;
		public final BigInteger fromBlock;
		public final BigInteger toBlock;

		public Entry(Kind kind, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, long logIndex, BigInteger fromBlock,
				BigInteger toBlock) {
			if (amount.signum() < 0 || amount.bitLength() > MAX_BITS
					|| fromBlock.signum() < 0
					|| toBlock.compareTo(fromBlock) < 0) {
				throw bad();
			}
			boolean plain = kind == Kind.PLAIN_IN;
			boolean exact = kind == Kind.NATIVE_IN;
			boolean blockRange = kind == Kind.ETH_IN || kind == Kind.GAP
					|| plain;
			if ((exact || (blockRange && !plain))
					!= (asset == WalletBalanceCache.Asset.ETH)) {
				throw bad();
			}
			if (exact && (amount.signum() == 0 || txHash == null
					|| txHash.length != Keccak.HASH_LENGTH
					|| counterparty == null || logIndex != -1
					|| !fromBlock.equals(toBlock))) {
				throw bad();
			}
			if (plain && amount.signum() == 0) throw bad();
			if (blockRange && (txHash != null || counterparty != null
					|| logIndex != -1)) {
				throw bad();
			}
			if (kind == Kind.GAP && amount.signum() != 0) throw bad();
			if (!blockRange && !exact && (txHash == null
					|| txHash.length != Keccak.HASH_LENGTH || logIndex < 0
					|| counterparty == null)) {
				throw bad();
			}
			this.kind = kind;
			this.asset = asset;
			this.amount = amount;
			this.counterparty = counterparty;
			this.txHash = txHash == null ? null : txHash.clone();
			this.logIndex = logIndex;
			this.fromBlock = fromBlock;
			this.toBlock = toBlock;
		}

		@Nullable
		public byte[] txHash() {
			return txHash == null ? null : txHash.clone();
		}

		boolean sameEvent(Entry o) {
			if (kind != o.kind) return false;
			if (kind == Kind.ETH_IN) return toBlock.equals(o.toBlock);
			if (kind == Kind.PLAIN_IN) {
				return asset == o.asset && toBlock.equals(o.toBlock);
			}
			if (kind == Kind.GAP) {
				return fromBlock.equals(o.fromBlock) && toBlock.equals(o.toBlock);
			}
			return Arrays.equals(txHash, o.txHash) && logIndex == o.logIndex;
		}

		String serialize() {
			return String.join(",", "E", kind.name(), asset.name(),
					amount.toString(),
					counterparty == null ? NONE
							: Hex.toHexString(counterparty.bytes()),
					txHash == null ? NONE : Hex.toHexString(txHash),
					Long.toString(logIndex), fromBlock.toString(),
					toBlock.toString());
		}

		static Entry parse(String[] f) {
			if (f.length != 9 || !f[0].equals("E")) throw bad();
			long index = f[6].equals("-1") ? -1 : longValue(f[6]);
			return new Entry(Kind.valueOf(f[1]),
					WalletBalanceCache.Asset.valueOf(f[2]), decimal(f[3]),
					f[4].equals(NONE) ? null : address(f[4]),
					f[5].equals(NONE) ? null : hash(f[5]), index,
					decimal(f[7]), decimal(f[8]));
		}
	}

	private static final class Draft {

		@Nullable
		BigInteger startBlock;
		@Nullable
		BigInteger scannedTo;
		@Nullable
		BigInteger baselineBlock;
		@Nullable
		BigInteger baselineWei;
		int failures;
		List<Entry> entries;
		Map<WalletBalanceCache.Asset, BigInteger> behind;
		Map<WalletBalanceCache.Asset, Reading> last;
		Map<WalletBalanceCache.Asset, Reading> refs;
		Map<WalletBalanceCache.Asset, Flow> flows;
		List<Pending> pending;
		List<Window> windows;

		Draft(EthHistory h) {
			startBlock = h.startBlock;
			scannedTo = h.scannedTo;
			baselineBlock = h.baselineBlock;
			baselineWei = h.baselineWei;
			failures = h.failures;
			entries = new ArrayList<>(h.entries);
			behind = assetMap(h.behind);
			last = assetMap(h.last);
			refs = assetMap(h.refs);
			flows = assetMap(h.flows);
			pending = new ArrayList<>(h.pending);
			windows = new ArrayList<>(h.windows);
		}

		EthHistory build() {
			return new EthHistory(startBlock, scannedTo, baselineBlock,
					baselineWei, failures, entries, behind, last, refs, flows,
					pending, windows);
		}
	}

	private static <V> Map<WalletBalanceCache.Asset, V> assetMap(
			Map<WalletBalanceCache.Asset, V> from) {
		Map<WalletBalanceCache.Asset, V> out =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		out.putAll(from);
		return out;
	}

	@Nullable
	public final BigInteger startBlock;
	@Nullable
	public final BigInteger scannedTo;
	@Nullable
	public final BigInteger baselineBlock;
	@Nullable
	public final BigInteger baselineWei;
	public final int failures;
	private final List<Entry> entries;
	private final Map<WalletBalanceCache.Asset, BigInteger> behind;
	private final Map<WalletBalanceCache.Asset, Reading> last;
	private final Map<WalletBalanceCache.Asset, Reading> refs;
	private final Map<WalletBalanceCache.Asset, Flow> flows;
	private final List<Pending> pending;
	private final List<Window> windows;

	EthHistory(@Nullable BigInteger startBlock, @Nullable BigInteger scannedTo,
			@Nullable BigInteger baselineBlock, @Nullable BigInteger baselineWei,
			int failures, List<Entry> entries) {
		this(startBlock, scannedTo, baselineBlock, baselineWei, failures,
				entries, Collections.emptyMap());
	}

	EthHistory(@Nullable BigInteger startBlock, @Nullable BigInteger scannedTo,
			@Nullable BigInteger baselineBlock, @Nullable BigInteger baselineWei,
			int failures, List<Entry> entries,
			Map<WalletBalanceCache.Asset, BigInteger> behind) {
		this(startBlock, scannedTo, baselineBlock, baselineWei, failures,
				entries, behind, Collections.emptyMap(), Collections.emptyMap(),
				Collections.emptyMap(), Collections.emptyList());
	}

	EthHistory(@Nullable BigInteger startBlock, @Nullable BigInteger scannedTo,
			@Nullable BigInteger baselineBlock, @Nullable BigInteger baselineWei,
			int failures, List<Entry> entries,
			Map<WalletBalanceCache.Asset, BigInteger> behind,
			Map<WalletBalanceCache.Asset, Reading> last,
			Map<WalletBalanceCache.Asset, Reading> refs,
			Map<WalletBalanceCache.Asset, Flow> flows, List<Pending> pending) {
		this(startBlock, scannedTo, baselineBlock, baselineWei, failures,
				entries, behind, last, refs, flows, pending,
				Collections.emptyList());
	}

	EthHistory(@Nullable BigInteger startBlock, @Nullable BigInteger scannedTo,
			@Nullable BigInteger baselineBlock, @Nullable BigInteger baselineWei,
			int failures, List<Entry> entries,
			Map<WalletBalanceCache.Asset, BigInteger> behind,
			Map<WalletBalanceCache.Asset, Reading> last,
			Map<WalletBalanceCache.Asset, Reading> refs,
			Map<WalletBalanceCache.Asset, Flow> flows, List<Pending> pending,
			List<Window> windows) {
		if ((baselineBlock == null) != (baselineWei == null)) throw bad();
		if (windows.size() > MAX_WINDOWS) throw bad();
		if (refs.containsKey(WalletBalanceCache.Asset.ETH)
				|| flows.containsKey(WalletBalanceCache.Asset.ETH)) {
			throw bad();
		}
		if (entries.size() > MAX_ENTRIES) throw bad();
		if (failures < 0 || failures > MAX_FAILURES) throw bad();
		Map<WalletBalanceCache.Asset, BigInteger> b =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: behind.entrySet()) {
			if (e.getKey() == WalletBalanceCache.Asset.ETH
					|| e.getValue().signum() < 0) {
				throw bad();
			}
			if (EthTokens.hideable(e.getKey())) b.put(e.getKey(), e.getValue());
		}
		Map<WalletBalanceCache.Asset, Integer> counts =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Pending p : pending) {
			Integer n = counts.get(p.asset);
			int next = n == null ? 1 : n + 1;
			if (next > MAX_PENDING_PER_ASSET) throw bad();
			counts.put(p.asset, next);
		}
		this.startBlock = startBlock;
		this.scannedTo = scannedTo;
		this.baselineBlock = baselineBlock;
		this.baselineWei = baselineWei;
		this.failures = failures;
		this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
		this.behind = Collections.unmodifiableMap(b);
		this.last = Collections.unmodifiableMap(assetMap(last));
		this.refs = Collections.unmodifiableMap(assetMap(refs));
		this.flows = Collections.unmodifiableMap(assetMap(flows));
		List<Pending> sorted = new ArrayList<>(pending);
		Collections.sort(sorted, (x, y) -> {
			int c = x.asset.compareTo(y.asset);
			return c != 0 ? c : x.to.compareTo(y.to);
		});
		this.pending = Collections.unmodifiableList(sorted);
		List<Window> ordered = new ArrayList<>(windows);
		Collections.sort(ordered, (x, y) -> x.to.compareTo(y.to));
		for (int i = 1; i < ordered.size(); i++) {
			if (ordered.get(i).from.compareTo(ordered.get(i - 1).to) < 0) {
				throw bad();
			}
		}
		this.windows = Collections.unmodifiableList(ordered);
	}

	public static EthHistory empty() {
		return new EthHistory(null, null, null, null, 0,
				Collections.emptyList());
	}

	public List<Entry> entries() {
		return entries;
	}

	public Map<WalletBalanceCache.Asset, BigInteger> behind() {
		return behind;
	}

	public Map<WalletBalanceCache.Asset, Reading> last() {
		return last;
	}

	public Map<WalletBalanceCache.Asset, Reading> refs() {
		return refs;
	}

	@Nullable
	public Flow flow(WalletBalanceCache.Asset asset) {
		return flows.get(asset);
	}

	public List<Pending> pending() {
		return pending;
	}

	public List<Window> windows() {
		return windows;
	}

	public EthHistory withWindows(List<Window> next) {
		Draft d = new Draft(this);
		d.windows = new ArrayList<>(next);
		return d.build();
	}

	public EthHistory withExact(Entry entry) {
		if (entry.kind != Kind.NATIVE_IN) throw bad();
		return merged(scannedTo, baselineBlock, baselineWei, failures,
				Collections.singletonList(entry), behind);
	}

	public List<Pending> pending(WalletBalanceCache.Asset asset) {
		List<Pending> out = new ArrayList<>();
		for (Pending p : pending) if (p.asset == asset) out.add(p);
		return out;
	}

	public static EthHistory fresh(BigInteger block) {
		Draft d = new Draft(empty());
		d.baselineBlock = block;
		d.baselineWei = BigInteger.ZERO;
		for (EthTokens.Token t : EthTokens.enabled()) {
			d.refs.put(t.asset, new Reading(block, BigInteger.ZERO, 0));
			d.flows.put(t.asset, Flow.NONE);
		}
		return d.build();
	}

	public EthHistory withReadings(
			Map<WalletBalanceCache.Asset, Reading> read) {
		if (read.isEmpty()) return this;
		Draft d = new Draft(this);
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e
				: read.entrySet()) {
			Reading known = d.last.get(e.getKey());
			if (known != null
					&& known.block.compareTo(e.getValue().block) > 0) {
				continue;
			}
			d.last.put(e.getKey(), e.getValue());
		}
		return d.build();
	}

	EthHistory withPending(List<Pending> next) {
		if (next.size() == pending.size()) {
			List<Pending> sorted = new ArrayList<>(next);
			Collections.sort(sorted, (x, y) -> {
				int c = x.asset.compareTo(y.asset);
				return c != 0 ? c : x.to.compareTo(y.to);
			});
			boolean same = true;
			for (int i = 0; i < sorted.size(); i++) {
				if (!sorted.get(i).same(pending.get(i))) same = false;
			}
			if (same) return this;
		}
		Draft d = new Draft(this);
		d.pending = new ArrayList<>(next);
		return d.build();
	}

	EthHistory settledRef(WalletBalanceCache.Asset asset, BigInteger block,
			BigInteger held) {
		Reading ref = refs.get(asset);
		Flow flow = flows.get(asset);
		BigInteger rest = BigInteger.ZERO;
		BigInteger from = block;
		if (ref != null && flow != null && ref.block.compareTo(block) <= 0) {
			rest = held.subtract(ref.amount).subtract(flow.in).add(flow.out);
			if (rest.signum() < 0 || rest.bitLength() > MAX_BITS) {
				rest = BigInteger.ZERO;
			}
			from = ref.block.add(BigInteger.ONE).min(block);
		}
		Draft d = new Draft(this);
		d.refs.put(asset, new Reading(block, held, 0));
		d.flows.put(asset, Flow.NONE);
		return d.build().absorbed(asset, Kind.PLAIN_IN, from, block, rest);
	}

	EthHistory settledEth(BigInteger block, BigInteger wei,
			BigInteger increase) {
		BigInteger base = baselineBlock;
		BigInteger from = base == null || base.compareTo(block) >= 0 ? block
				: base.add(BigInteger.ONE);
		Draft d = new Draft(this);
		d.baselineBlock = block;
		d.baselineWei = wei;
		return d.build().absorbed(WalletBalanceCache.Asset.ETH, Kind.ETH_IN,
				from, block, increase.signum() > 0 ? increase
						: BigInteger.ZERO);
	}

	private EthHistory absorbed(WalletBalanceCache.Asset asset, Kind kind,
			BigInteger from, BigInteger upTo, BigInteger amount) {
		List<Pending> kept = new ArrayList<>();
		TreeMap<BigInteger, BigInteger> parts = new TreeMap<>();
		BigInteger rest = amount;
		for (Pending p : pending) {
			if (p.asset != asset || p.from.compareTo(upTo) > 0) {
				kept.add(p);
				continue;
			}
			BigInteger take = p.amount.min(rest);
			rest = rest.subtract(take);
			boolean inside = p.to.compareTo(upTo) <= 0;
			if (take.signum() > 0) {
				BigInteger at = inside ? p.to : upTo;
				BigInteger known = parts.get(at);
				parts.put(at, known == null ? take : known.add(take));
			}
			BigInteger left = p.amount.subtract(take);
			if (!inside && left.signum() > 0) {
				BigInteger start = upTo.add(BigInteger.ONE);
				BigInteger known = EthIncoming.received(asset, entries,
						Collections.emptyList(), start, p.to);
				kept.add(new Pending(asset, start, p.to, left,
						known.bitLength() > MAX_BITS ? p.seen : known));
			}
		}
		if (rest.signum() > 0) {
			BigInteger known = parts.get(upTo);
			parts.put(upTo, known == null ? rest : known.add(rest));
			BigInteger limit = upTo.add(BigInteger.valueOf(
					EthPendingTracker.CONFIRMATIONS));
			for (int i = 0; i < kept.size() && rest.signum() > 0; i++) {
				Pending p = kept.get(i);
				if (p.asset != asset || p.from.compareTo(upTo) <= 0
						|| p.from.compareTo(limit) > 0) {
					continue;
				}
				BigInteger cut = p.amount.min(rest);
				rest = rest.subtract(cut);
				if (cut.equals(p.amount)) {
					kept.remove(i--);
				} else {
					kept.set(i, new Pending(asset, p.from, p.to,
							p.amount.subtract(cut), p.seen));
				}
			}
		}
		BigInteger floor = upTo.add(BigInteger.ONE);
		for (int i = 0; i < kept.size(); i++) {
			Pending p = kept.get(i);
			if (p.asset != asset) continue;
			if (p.from.compareTo(floor) > 0) {
				BigInteger known = EthIncoming.received(asset, entries,
						Collections.emptyList(), floor, p.to);
				kept.set(i, new Pending(asset, floor, p.to, p.amount,
						known.bitLength() > MAX_BITS ? p.seen : known));
			}
			break;
		}
		List<Entry> added = new ArrayList<>();
		BigInteger next = from;
		for (Map.Entry<BigInteger, BigInteger> e : parts.entrySet()) {
			if (e.getValue().bitLength() > MAX_BITS) continue;
			added.add(new Entry(kind, asset, e.getValue(), null, null, -1,
					next.min(e.getKey()), e.getKey()));
			next = e.getKey().add(BigInteger.ONE);
		}
		Draft d = new Draft(this);
		d.pending = kept;
		return d.build().merged(scannedTo, baselineBlock, baselineWei,
				failures, added, behind);
	}

	boolean sameStored(EthHistory o) {
		if (last.size() != o.last.size() || refs.size() != o.refs.size()
				|| flows.size() != o.flows.size()
				|| pending.size() != o.pending.size()
				|| windows.size() != o.windows.size()) {
			return false;
		}
		for (int i = 0; i < windows.size(); i++) {
			if (!windows.get(i).same(o.windows.get(i))) return false;
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e : last.entrySet()) {
			if (!e.getValue().sameAmount(o.last.get(e.getKey()))) return false;
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e : refs.entrySet()) {
			if (!e.getValue().same(o.refs.get(e.getKey()))) return false;
		}
		for (Map.Entry<WalletBalanceCache.Asset, Flow> e : flows.entrySet()) {
			if (!e.getValue().same(o.flows.get(e.getKey()))) return false;
		}
		for (int i = 0; i < pending.size(); i++) {
			if (!pending.get(i).same(o.pending.get(i))) return false;
		}
		return java.util.Objects.equals(baselineBlock, o.baselineBlock)
				&& java.util.Objects.equals(baselineWei, o.baselineWei)
				&& java.util.Objects.equals(scannedTo, o.scannedTo)
				&& behind.equals(o.behind)
				&& entries.size() == o.entries.size();
	}

	public EthHistory withStart(BigInteger start) {
		Draft d = new Draft(this);
		d.startBlock = start;
		return d.build();
	}

	EthHistory markedBehind(WalletBalanceCache.Asset asset, BigInteger next) {
		if (behind.containsKey(asset) && !flows.containsKey(asset)) return this;
		Draft d = new Draft(this);
		if (!d.behind.containsKey(asset)) d.behind.put(asset, next);
		d.flows.remove(asset);
		return d.build();
	}

	EthHistory waiting(WalletBalanceCache.Asset asset, BigInteger next) {
		if (behind.containsKey(asset)) return this;
		Draft d = new Draft(this);
		d.behind.put(asset, next);
		return d.build();
	}

	EthHistory unreadFrom(WalletBalanceCache.Asset asset, BigInteger start) {
		if (scannedTo == null || scannedTo.compareTo(start) < 0
				|| behind.containsKey(asset) || refs.containsKey(asset)
				|| flows.containsKey(asset)) {
			return this;
		}
		for (Entry e : entries) {
			if (e.asset == asset) return this;
		}
		Draft d = new Draft(this);
		d.behind.put(asset, start);
		return d.build();
	}

	EthHistory behindFrom(WalletBalanceCache.Asset asset, BigInteger block) {
		if (!behind.containsKey(asset)) return this;
		Draft d = new Draft(this);
		d.behind.put(asset, block);
		return d.build();
	}

	EthHistory caughtUp(WalletBalanceCache.Asset asset) {
		if (!behind.containsKey(asset)) return this;
		Draft d = new Draft(this);
		d.behind.remove(asset);
		return d.build();
	}

	EthHistory backfilled(WalletBalanceCache.Asset asset, BigInteger to,
			List<Entry> added, @Nullable Flow moved) {
		Map<WalletBalanceCache.Asset, BigInteger> b = assetMap(behind);
		BigInteger next = to.add(BigInteger.ONE);
		if (scannedTo == null || next.compareTo(scannedTo) > 0) {
			b.remove(asset);
		} else {
			b.put(asset, next);
		}
		Draft d = new Draft(this);
		Flow known = d.flows.get(asset);
		if (known != null && moved != null) {
			BigInteger in = known.in.add(moved.in);
			BigInteger out = known.out.add(moved.out);
			if (in.bitLength() > MAX_BITS || out.bitLength() > MAX_BITS) {
				d.flows.remove(asset);
			} else {
				d.flows.put(asset, new Flow(in, out));
			}
		}
		return d.build().merged(scannedTo, baselineBlock, baselineWei, 0,
				added, b);
	}

	EthHistory backfillGap(WalletBalanceCache.Asset asset, BigInteger from,
			BigInteger to) {
		Draft d = new Draft(this);
		d.flows.remove(asset);
		return d.build().backfilled(asset, to, Collections.singletonList(
				new Entry(Kind.GAP, WalletBalanceCache.Asset.ETH,
						BigInteger.ZERO, null, null, -1, from, to)), null);
	}

	EthHistory failed() {
		Draft d = new Draft(this);
		d.failures = Math.min(failures + 1, MAX_FAILURES);
		return d.build();
	}

	EthHistory gap(BigInteger from, BigInteger to,
			Collection<WalletBalanceCache.Asset> unread) {
		Draft d = new Draft(this);
		for (WalletBalanceCache.Asset a : unread) {
			Reading ref = refs.get(a);
			if (ref == null || to.compareTo(ref.block) > 0) d.flows.remove(a);
		}
		return d.build().merged(to, baselineBlock, baselineWei, 0,
				Collections.singletonList(new Entry(Kind.GAP,
						WalletBalanceCache.Asset.ETH, BigInteger.ZERO, null, null,
						-1, from, to)), behind);
	}

	EthHistory advanced(BigInteger scanned, List<Entry> added,
			Map<WalletBalanceCache.Asset, Flow> moved) {
		Draft d = new Draft(this);
		for (Map.Entry<WalletBalanceCache.Asset, Flow> e : moved.entrySet()) {
			Flow known = d.flows.get(e.getKey());
			if (known == null) continue;
			BigInteger in = known.in.add(e.getValue().in);
			BigInteger out = known.out.add(e.getValue().out);
			if (in.bitLength() > MAX_BITS || out.bitLength() > MAX_BITS) {
				d.flows.remove(e.getKey());
			} else {
				d.flows.put(e.getKey(), new Flow(in, out));
			}
		}
		return d.build().merged(scanned, baselineBlock, baselineWei, 0, added,
				behind);
	}

	private EthHistory merged(@Nullable BigInteger scanned,
			@Nullable BigInteger baseBlock, @Nullable BigInteger baseWei,
			int failureCount, List<Entry> added,
			Map<WalletBalanceCache.Asset, BigInteger> nextBehind) {
		List<Entry> all = new ArrayList<>(entries);
		for (Entry e : added) {
			boolean dup = false;
			for (Entry o : all) {
				if (o.sameEvent(e)) {
					dup = true;
					break;
				}
			}
			if (!dup) all.add(e);
		}
		while (all.size() > MAX_ENTRIES) {
			int oldest = 0;
			for (int i = 1; i < all.size(); i++) {
				if (all.get(i).toBlock.compareTo(all.get(oldest).toBlock) < 0) {
					oldest = i;
				}
			}
			all.remove(oldest);
		}
		return new EthHistory(startBlock, scanned, baseBlock, baseWei,
				failureCount, all, nextBehind, last, refs, flows, pending,
				windows);
	}

	public String serialize() {
		StringBuilder sb = new StringBuilder(MAGIC).append('\n');
		sb.append(String.join(",", "S", opt(startBlock), opt(scannedTo),
				opt(baselineBlock), opt(baselineWei), Integer.toString(failures)))
				.append('\n');
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> b
				: behind.entrySet()) {
			sb.append(String.join(",", "B", b.getKey().name(),
					b.getValue().toString())).append('\n');
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> l
				: last.entrySet()) {
			sb.append(String.join(",", "L", l.getKey().name(),
					l.getValue().block.toString(),
					l.getValue().amount.toString(),
					Long.toString(l.getValue().at))).append('\n');
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> r
				: refs.entrySet()) {
			sb.append(String.join(",", "R", r.getKey().name(),
					r.getValue().block.toString(),
					r.getValue().amount.toString())).append('\n');
		}
		for (Map.Entry<WalletBalanceCache.Asset, Flow> f : flows.entrySet()) {
			sb.append(String.join(",", "F", f.getKey().name(),
					f.getValue().in.toString(), f.getValue().out.toString()))
					.append('\n');
		}
		for (Pending p : pending) {
			sb.append(String.join(",", "P", p.asset.name(), p.from.toString(),
					p.to.toString(), p.amount.toString(), p.seen.toString()))
					.append('\n');
		}
		for (Window w : windows) {
			sb.append(String.join(",", "W", w.from.toString(), w.to.toString(),
					w.before.toString(), w.after.toString(),
					Integer.toString(w.tries))).append('\n');
		}
		for (Entry e : entries) sb.append(e.serialize()).append('\n');
		return sb.toString();
	}

	public byte[] toBytes() {
		return serialize().getBytes(StandardCharsets.US_ASCII);
	}

	public static EthHistory fromBytes(byte[] stored) throws EthDecodeException {
		for (byte b : stored) {
			if (b != '\n' && (b < 0x20 || b > 0x7e)) {
				throw new EthDecodeException("history");
			}
		}
		return parse(new String(stored, StandardCharsets.US_ASCII));
	}

	public static EthHistory parse(String text) throws EthDecodeException {
		try {
			if (!text.endsWith("\n")) throw bad();
			String[] lines = text.substring(0, text.length() - 1)
					.split("\n", -1);
			if (lines.length < 2 || !lines[0].equals(MAGIC)) throw bad();
			String[] s = lines[1].split(",", -1);
			if (s.length != 6 || !s[0].equals("S")) throw bad();
			List<Entry> entries = new ArrayList<>();
			Map<WalletBalanceCache.Asset, BigInteger> behind =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			Map<WalletBalanceCache.Asset, Reading> last =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			Map<WalletBalanceCache.Asset, Reading> refs =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			Map<WalletBalanceCache.Asset, Flow> flows =
					new EnumMap<>(WalletBalanceCache.Asset.class);
			List<Pending> pending = new ArrayList<>();
			List<Window> windows = new ArrayList<>();
			for (int i = 2; i < lines.length; i++) {
				String[] f = lines[i].split(",", -1);
				if (f[0].equals("W")) {
					if (f.length != 6 || !entries.isEmpty()) throw bad();
					long tries = longValue(f[5]);
					if (tries > MAX_WINDOW_TRIES) throw bad();
					windows.add(new Window(decimal(f[1]), decimal(f[2]),
							decimal(f[3]), decimal(f[4]), (int) tries));
					continue;
				}
				if (f[0].equals("L")) {
					if (f.length != 5 || !entries.isEmpty()) throw bad();
					Reading r = new Reading(decimal(f[2]), decimal(f[3]),
							longValue(f[4]));
					WalletBalanceCache.Asset a = known(f[1]);
					if (a == null) continue;
					if (last.containsKey(a)) throw bad();
					last.put(a, r);
					continue;
				}
				if (f[0].equals("R")) {
					if (f.length != 4 || !entries.isEmpty()) throw bad();
					Reading r = new Reading(decimal(f[2]), decimal(f[3]), 0);
					WalletBalanceCache.Asset a = known(f[1]);
					if (a == null) continue;
					if (a == WalletBalanceCache.Asset.ETH
							|| refs.containsKey(a)) {
						throw bad();
					}
					refs.put(a, r);
					continue;
				}
				if (f[0].equals("F")) {
					if (f.length != 4 || !entries.isEmpty()) throw bad();
					Flow flow = new Flow(decimal(f[2]), decimal(f[3]));
					WalletBalanceCache.Asset a = known(f[1]);
					if (a == null) continue;
					if (a == WalletBalanceCache.Asset.ETH
							|| flows.containsKey(a)) {
						throw bad();
					}
					flows.put(a, flow);
					continue;
				}
				if (f[0].equals("P")) {
					if (f.length != 6 || !entries.isEmpty()) throw bad();
					BigInteger from = decimal(f[2]);
					BigInteger to = decimal(f[3]);
					BigInteger amount = decimal(f[4]);
					BigInteger seen = decimal(f[5]);
					WalletBalanceCache.Asset a = known(f[1]);
					Pending p = new Pending(a == null
							? WalletBalanceCache.Asset.ETH : a, from, to, amount,
							seen);
					if (a == null) continue;
					pending.add(p);
					continue;
				}
				if (f[0].equals("B")) {
					if (f.length != 3 || !entries.isEmpty()) throw bad();
					WalletBalanceCache.Asset a =
							WalletBalanceCache.Asset.valueOf(f[1]);
					BigInteger block = decimal(f[2]);
					if (a == WalletBalanceCache.Asset.ETH) throw bad();
					if (!EthTokens.hideable(a)) continue;
					if (behind.containsKey(a)) throw bad();
					behind.put(a, block);
					continue;
				}
				entries.add(Entry.parse(f));
			}
			long count = longValue(s[5]);
			if (count > MAX_FAILURES) throw bad();
			return new EthHistory(optDecimal(s[1]), optDecimal(s[2]),
					optDecimal(s[3]), optDecimal(s[4]), (int) count, entries,
					behind, last, refs, flows, pending, windows);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("history");
		}
	}

	@Nullable
	private static WalletBalanceCache.Asset known(String name) {
		for (WalletBalanceCache.Asset a : WalletBalanceCache.Asset.values()) {
			if (a.name().equals(name)) return a;
		}
		return null;
	}

	private static String opt(@Nullable BigInteger v) {
		return v == null ? NONE : v.toString();
	}

	@Nullable
	private static BigInteger optDecimal(String s) {
		return s.equals(NONE) ? null : decimal(s);
	}

	private static IllegalArgumentException bad() {
		return new IllegalArgumentException("history");
	}

	private static byte[] hash(String s) {
		if (!HASH.matcher(s).matches()) throw bad();
		return Hex.decode(s);
	}

	private static EthAddress address(String s) {
		if (!ADDRESS.matcher(s).matches()) throw bad();
		return EthAddress.fromBytes(Hex.decode(s));
	}

	private static BigInteger decimal(String s) {
		if (!DECIMAL.matcher(s).matches()) throw bad();
		return new BigInteger(s);
	}

	private static long longValue(String s) {
		if (!DECIMAL.matcher(s).matches() || s.length() > 18) throw bad();
		return Long.parseLong(s);
	}
}
