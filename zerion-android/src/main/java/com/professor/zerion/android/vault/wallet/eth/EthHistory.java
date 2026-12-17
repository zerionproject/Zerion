package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthHistory {

	public static final int MAX_ENTRIES = 1000;
	public static final int MAX_FAILURES = 1000;

	private static final String MAGIC = "ZETHH1";
	private static final String NONE = "-";
	private static final Pattern HASH = Pattern.compile("^[0-9a-f]{64}$");
	private static final Pattern ADDRESS = Pattern.compile("^[0-9a-f]{40}$");
	private static final Pattern DECIMAL =
			Pattern.compile("^(0|[1-9][0-9]{0,77})$");

	public enum Kind {
		TOKEN_IN,
		TOKEN_OUT_OTHER,
		ETH_IN,
		GAP,
		PLAIN_IN
	}

	public static final class Reading {

		public final BigInteger block;
		public final BigInteger amount;
		public final long at;

		public Reading(BigInteger block, BigInteger amount, long at) {
			if (block.signum() < 0 || amount.signum() < 0
					|| amount.bitLength() > 256 || at < 0) {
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
			if (amount.signum() < 0 || amount.bitLength() > 256
					|| fromBlock.signum() < 0
					|| toBlock.compareTo(fromBlock) < 0) {
				throw bad();
			}
			boolean plain = kind == Kind.PLAIN_IN;
			boolean blockRange = kind == Kind.ETH_IN || kind == Kind.GAP
					|| plain;
			if ((blockRange && !plain)
					!= (asset == WalletBalanceCache.Asset.ETH)) {
				throw bad();
			}
			if (plain && amount.signum() == 0) throw bad();
			if (blockRange && (txHash != null || counterparty != null
					|| logIndex != -1)) {
				throw bad();
			}
			if (kind == Kind.GAP && amount.signum() != 0) throw bad();
			if (!blockRange && (txHash == null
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
				entries, behind, Collections.emptyMap(), Collections.emptyMap());
	}

	EthHistory(@Nullable BigInteger startBlock, @Nullable BigInteger scannedTo,
			@Nullable BigInteger baselineBlock, @Nullable BigInteger baselineWei,
			int failures, List<Entry> entries,
			Map<WalletBalanceCache.Asset, BigInteger> behind,
			Map<WalletBalanceCache.Asset, Reading> last,
			Map<WalletBalanceCache.Asset, Reading> refs) {
		if ((baselineBlock == null) != (baselineWei == null)) throw bad();
		if (refs.containsKey(WalletBalanceCache.Asset.ETH)) throw bad();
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
		this.startBlock = startBlock;
		this.scannedTo = scannedTo;
		this.baselineBlock = baselineBlock;
		this.baselineWei = baselineWei;
		this.failures = failures;
		this.entries = Collections.unmodifiableList(new ArrayList<>(entries));
		this.behind = Collections.unmodifiableMap(b);
		Map<WalletBalanceCache.Asset, Reading> l =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		l.putAll(last);
		this.last = Collections.unmodifiableMap(l);
		Map<WalletBalanceCache.Asset, Reading> r =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		r.putAll(refs);
		this.refs = Collections.unmodifiableMap(r);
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

	public static EthHistory fresh(BigInteger block) {
		Map<WalletBalanceCache.Asset, Reading> r =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (EthTokens.Token t : EthTokens.enabled()) {
			r.put(t.asset, new Reading(block, BigInteger.ZERO, 0));
		}
		return new EthHistory(null, null, block, BigInteger.ZERO, 0,
				Collections.emptyList(), Collections.emptyMap(),
				Collections.emptyMap(), r);
	}

	public EthHistory withReadings(
			Map<WalletBalanceCache.Asset, Reading> read) {
		if (read.isEmpty()) return this;
		Map<WalletBalanceCache.Asset, Reading> l =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		l.putAll(last);
		Map<WalletBalanceCache.Asset, Reading> r =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		r.putAll(refs);
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e
				: read.entrySet()) {
			Reading known = l.get(e.getKey());
			if (known != null
					&& known.block.compareTo(e.getValue().block) > 0) {
				continue;
			}
			l.put(e.getKey(), e.getValue());
			if (e.getKey() != WalletBalanceCache.Asset.ETH
					&& !r.containsKey(e.getKey())) {
				r.put(e.getKey(), new Reading(e.getValue().block,
						e.getValue().amount, 0));
			}
		}
		return new EthHistory(startBlock, scannedTo, baselineBlock, baselineWei,
				failures, entries, behind, l, r);
	}

	public EthHistory seededBaseline(BigInteger block, BigInteger wei) {
		if (baselineBlock != null) return this;
		return new EthHistory(startBlock, scannedTo, block, wei, failures,
				entries, behind, last, refs);
	}

	EthHistory advancedRef(WalletBalanceCache.Asset asset, Reading ref,
			@Nullable Entry plain) {
		Map<WalletBalanceCache.Asset, Reading> r =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		r.putAll(refs);
		r.put(asset, new Reading(ref.block, ref.amount, 0));
		EthHistory moved = new EthHistory(startBlock, scannedTo, baselineBlock,
				baselineWei, failures, entries, behind, last, r);
		if (plain == null) return moved;
		return moved.merged(scannedTo, baselineBlock, baselineWei, failures,
				Collections.singletonList(plain));
	}

	boolean sameShown(EthHistory o) {
		if (last.size() != o.last.size() || refs.size() != o.refs.size()) {
			return false;
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e : last.entrySet()) {
			if (!e.getValue().sameAmount(o.last.get(e.getKey()))) return false;
		}
		for (Map.Entry<WalletBalanceCache.Asset, Reading> e : refs.entrySet()) {
			if (!e.getValue().same(o.refs.get(e.getKey()))) return false;
		}
		return java.util.Objects.equals(baselineBlock, o.baselineBlock)
				&& java.util.Objects.equals(baselineWei, o.baselineWei)
				&& entries.size() == o.entries.size();
	}

	public EthHistory withStart(BigInteger start) {
		return new EthHistory(start, scannedTo, baselineBlock, baselineWei,
				failures, entries, behind, last, refs);
	}

	EthHistory markedBehind(WalletBalanceCache.Asset asset, BigInteger next) {
		if (behind.containsKey(asset)) return this;
		Map<WalletBalanceCache.Asset, BigInteger> b = new EnumMap<>(
				WalletBalanceCache.Asset.class);
		b.putAll(behind);
		b.put(asset, next);
		return new EthHistory(startBlock, scannedTo, baselineBlock, baselineWei,
				failures, entries, b, last, refs);
	}

	EthHistory behindFrom(WalletBalanceCache.Asset asset, BigInteger block) {
		if (!behind.containsKey(asset)) return this;
		Map<WalletBalanceCache.Asset, BigInteger> b = new EnumMap<>(
				WalletBalanceCache.Asset.class);
		b.putAll(behind);
		b.put(asset, block);
		return new EthHistory(startBlock, scannedTo, baselineBlock, baselineWei,
				failures, entries, b, last, refs);
	}

	EthHistory caughtUp(WalletBalanceCache.Asset asset) {
		if (!behind.containsKey(asset)) return this;
		Map<WalletBalanceCache.Asset, BigInteger> b = new EnumMap<>(
				WalletBalanceCache.Asset.class);
		b.putAll(behind);
		b.remove(asset);
		return new EthHistory(startBlock, scannedTo, baselineBlock, baselineWei,
				failures, entries, b, last, refs);
	}

	EthHistory backfilled(WalletBalanceCache.Asset asset, BigInteger to,
			List<Entry> added) {
		Map<WalletBalanceCache.Asset, BigInteger> b = new EnumMap<>(
				WalletBalanceCache.Asset.class);
		b.putAll(behind);
		BigInteger next = to.add(BigInteger.ONE);
		if (scannedTo == null || next.compareTo(scannedTo) > 0) {
			b.remove(asset);
		} else {
			b.put(asset, next);
		}
		return merged(scannedTo, baselineBlock, baselineWei, 0, added, b);
	}

	EthHistory backfillGap(WalletBalanceCache.Asset asset, BigInteger from,
			BigInteger to) {
		return backfilled(asset, to, Collections.singletonList(new Entry(
				Kind.GAP, WalletBalanceCache.Asset.ETH, BigInteger.ZERO, null,
				null, -1, from, to)));
	}

	EthHistory withBaseline(@Nullable BigInteger block,
			@Nullable BigInteger wei, List<Entry> added) {
		return merged(scannedTo, block, wei, 0, added);
	}

	EthHistory failed() {
		return new EthHistory(startBlock, scannedTo, baselineBlock, baselineWei,
				Math.min(failures + 1, MAX_FAILURES), entries, behind, last,
				refs);
	}

	EthHistory gap(BigInteger from, BigInteger to) {
		return merged(to, baselineBlock, baselineWei, 0,
				Collections.singletonList(new Entry(Kind.GAP,
						WalletBalanceCache.Asset.ETH, BigInteger.ZERO, null, null,
						-1, from, to)));
	}

	EthHistory advanced(BigInteger scanned, List<Entry> added) {
		return merged(scanned, baselineBlock, baselineWei, 0, added);
	}

	EthHistory advanced(BigInteger scanned, @Nullable BigInteger baseBlock,
			@Nullable BigInteger baseWei, List<Entry> added) {
		return merged(scanned, baseBlock, baseWei, 0, added);
	}

	private EthHistory merged(@Nullable BigInteger scanned,
			@Nullable BigInteger baseBlock, @Nullable BigInteger baseWei,
			int failureCount, List<Entry> added) {
		return merged(scanned, baseBlock, baseWei, failureCount, added, behind);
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
				failureCount, all, nextBehind, last, refs);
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
			for (int i = 2; i < lines.length; i++) {
				String[] f = lines[i].split(",", -1);
				if (f[0].equals("L")) {
					if (f.length != 5 || !entries.isEmpty()) throw bad();
					WalletBalanceCache.Asset a =
							WalletBalanceCache.Asset.valueOf(f[1]);
					if (last.containsKey(a)) throw bad();
					last.put(a, new Reading(decimal(f[2]), decimal(f[3]),
							longValue(f[4])));
					continue;
				}
				if (f[0].equals("R")) {
					if (f.length != 4 || !entries.isEmpty()) throw bad();
					WalletBalanceCache.Asset a =
							WalletBalanceCache.Asset.valueOf(f[1]);
					if (a == WalletBalanceCache.Asset.ETH
							|| refs.containsKey(a)) {
						throw bad();
					}
					refs.put(a, new Reading(decimal(f[2]), decimal(f[3]), 0));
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
					behind, last, refs);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("history");
		}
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
