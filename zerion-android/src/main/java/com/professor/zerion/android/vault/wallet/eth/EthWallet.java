package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthWallet {

	public static final BigInteger GAS_MARGIN_NUMERATOR = BigInteger.valueOf(12);
	public static final BigInteger GAS_MARGIN_DENOMINATOR = BigInteger.TEN;
	public static final int FEE_RATIO_PERCENT = 10;
	public static final long RENEW_AFTER_MS = 10L * 60L * 1000L;

	public static final class SendRequest {

		public final WalletBalanceCache.Asset asset;
		public final String destination;
		public final BigInteger amount;
		public final boolean noChecksumConfirmed;
		public final boolean contractConfirmed;
		@Nullable
		public final String lookalikeRetyped;
		public final boolean fast;

		public SendRequest(WalletBalanceCache.Asset asset, String destination,
				BigInteger amount, boolean noChecksumConfirmed,
				boolean contractConfirmed, @Nullable String lookalikeRetyped,
				boolean fast) {
			this.asset = asset;
			this.destination = destination;
			this.amount = amount;
			this.noChecksumConfirmed = noChecksumConfirmed;
			this.contractConfirmed = contractConfirmed;
			this.lookalikeRetyped = lookalikeRetyped;
			this.fast = fast;
		}
	}

	public static final class RouterDeposit {

		@Nullable
		public final EthTokens.Token token;
		public final BigInteger amount;
		public final EthAddress router;
		public final EthAddress vault;
		public final String memo;
		public final BigInteger expiry;
		private final byte[] swapFingerprint;

		public RouterDeposit(@Nullable EthTokens.Token token, BigInteger amount,
				EthAddress router, EthAddress vault, String memo,
				BigInteger expiry, byte[] swapFingerprint) {
			this.token = token;
			this.amount = amount;
			this.router = router;
			this.vault = vault;
			this.memo = memo;
			this.expiry = expiry;
			this.swapFingerprint = swapFingerprint.clone();
		}

		public byte[] swapFingerprint() {
			return swapFingerprint.clone();
		}
	}

	public static final class SendResult {

		private final List<byte[]> txHashes;
		public final List<EthJournal.State> states;

		SendResult(List<byte[]> txHashes, List<EthJournal.State> states) {
			this.txHashes = txHashes;
			this.states = Collections.unmodifiableList(states);
		}

		public List<byte[]> txHashes() {
			List<byte[]> out = new ArrayList<>();
			for (byte[] h : txHashes) out.add(h.clone());
			return out;
		}

		public boolean anySent() {
			for (EthJournal.State s : states) {
				if (s != EthJournal.State.NOT_SENT) return true;
			}
			return false;
		}
	}

	public static final class HistoryRow {

		public enum Direction {
			OUT,
			IN,
			OUT_OTHER,
			GAP
		}

		public final Direction direction;
		public final WalletBalanceCache.Asset asset;
		public final BigInteger amount;
		@Nullable
		public final EthAddress counterparty;
		@Nullable
		private final byte[] txHash;
		@Nullable
		public final EthJournal.State state;
		public final EthJournal.Outcome outcome;
		@Nullable
		public final BigInteger block;
		@Nullable
		public final BigInteger fromBlock;
		public final EthPoisonGuard.Row visibility;
		public final boolean stuck;
		public final boolean replaceable;
		public final long createdAt;
		public final boolean confirming;
		public final boolean provisional;
		@Nullable
		public final BigInteger feePaid;
		@Nullable
		public final BigInteger feeCap;
		@Nullable
		public final BigInteger head;
		public final long blockTime;
		public final long logIndex;
		@Nullable
		public final EthJournal.Kind kind;

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt) {
			this(direction, asset, amount, counterparty, txHash, state, outcome,
					block, fromBlock, visibility, stuck, replaceable, createdAt,
					false);
		}

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt,
				boolean confirming) {
			this(direction, asset, amount, counterparty, txHash, state, outcome,
					block, fromBlock, visibility, stuck, replaceable, createdAt,
					confirming, false);
		}

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt,
				boolean confirming, boolean provisional) {
			this(direction, asset, amount, counterparty, txHash, state, outcome,
					block, fromBlock, visibility, stuck, replaceable, createdAt,
					confirming, provisional, null, null, null, 0L);
		}

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt,
				boolean confirming, boolean provisional,
				@Nullable BigInteger feePaid, @Nullable BigInteger feeCap,
				@Nullable BigInteger head, long blockTime) {
			this(direction, asset, amount, counterparty, txHash, state, outcome,
					block, fromBlock, visibility, stuck, replaceable, createdAt,
					confirming, provisional, feePaid, feeCap, head, blockTime,
					-1L);
		}

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt,
				boolean confirming, boolean provisional,
				@Nullable BigInteger feePaid, @Nullable BigInteger feeCap,
				@Nullable BigInteger head, long blockTime, long logIndex) {
			this(direction, asset, amount, counterparty, txHash, state, outcome,
					block, fromBlock, visibility, stuck, replaceable, createdAt,
					confirming, provisional, feePaid, feeCap, head, blockTime,
					logIndex, null);
		}

		HistoryRow(Direction direction, WalletBalanceCache.Asset asset,
				BigInteger amount, @Nullable EthAddress counterparty,
				@Nullable byte[] txHash, @Nullable EthJournal.State state,
				EthJournal.Outcome outcome, @Nullable BigInteger block,
				@Nullable BigInteger fromBlock, EthPoisonGuard.Row visibility,
				boolean stuck, boolean replaceable, long createdAt,
				boolean confirming, boolean provisional,
				@Nullable BigInteger feePaid, @Nullable BigInteger feeCap,
				@Nullable BigInteger head, long blockTime, long logIndex,
				@Nullable EthJournal.Kind kind) {
			this.direction = direction;
			this.asset = asset;
			this.amount = amount;
			this.counterparty = counterparty;
			this.txHash = txHash == null ? null : txHash.clone();
			this.state = state;
			this.outcome = outcome;
			this.block = block;
			this.fromBlock = fromBlock;
			this.visibility = visibility;
			this.stuck = stuck;
			this.replaceable = replaceable;
			this.createdAt = createdAt;
			this.confirming = confirming;
			this.provisional = provisional;
			this.feePaid = feePaid;
			this.feeCap = feeCap;
			this.head = head;
			this.blockTime = Math.max(0L, blockTime);
			this.logIndex = logIndex < 0 ? -1L : logIndex;
			this.kind = kind;
		}

		HistoryRow seen(@Nullable BigInteger atHead, long atBlockTime) {
			return new HistoryRow(direction, asset, amount, counterparty,
					txHash, state, outcome, block, fromBlock, visibility, stuck,
					replaceable, createdAt, confirming, provisional, feePaid,
					feeCap, atHead, atBlockTime, logIndex, kind);
		}

		HistoryRow logged(long index) {
			return new HistoryRow(direction, asset, amount, counterparty,
					txHash, state, outcome, block, fromBlock, visibility, stuck,
					replaceable, createdAt, confirming, provisional, feePaid,
					feeCap, head, blockTime, index, kind);
		}

		HistoryRow as(@Nullable EthJournal.Kind journalKind) {
			return new HistoryRow(direction, asset, amount, counterparty,
					txHash, state, outcome, block, fromBlock, visibility, stuck,
					replaceable, createdAt, confirming, provisional, feePaid,
					feeCap, head, blockTime, logIndex, journalKind);
		}

		public boolean singleBlock() {
			return block != null && (fromBlock == null
					|| fromBlock.equals(block));
		}

		public long confirmations() {
			if (block == null || head == null || !singleBlock()
					|| head.compareTo(block) < 0) {
				return -1L;
			}
			BigInteger n = head.subtract(block).add(BigInteger.ONE);
			return n.bitLength() > 62 ? -1L : n.longValue();
		}

		@Nullable
		public byte[] txHash() {
			return txHash == null ? null : txHash.clone();
		}
	}

	public static final class Pass<T> {

		@Nullable
		public final T value;
		public final boolean gaveWay;

		Pass(@Nullable T value, boolean gaveWay) {
			this.value = value;
			this.gaveWay = gaveWay;
		}
	}

	private static final class Memory {

		static final Memory NONE = new Memory(Collections.emptyList(),
				Collections.emptyList(), null, -1L);

		final List<EthHistory.Entry> recent;
		final List<EthChainSource.Received> receipts;
		@Nullable
		final BigInteger head;
		final long epoch;

		Memory(List<EthHistory.Entry> recent,
				List<EthChainSource.Received> receipts,
				@Nullable BigInteger head, long epoch) {
			this.recent = recent;
			this.receipts = receipts;
			this.head = head;
			this.epoch = epoch;
		}
	}

	private static final class Stored {

		final Memory memory;
		final EthJournalStore.Status status;
		@Nullable
		final EthHistory history;

		Stored(Memory memory, EthJournalStore.Status status,
				@Nullable EthHistory history) {
			this.memory = memory;
			this.status = status;
			this.history = history;
		}
	}

	static final int YIELDS_BEFORE_FIRM = 3;
	private static final int READ_TRIES = 8;

	private final String walletId;
	private final EthAddress own;
	private final EthChainSource source;
	private final EthTogether.Runner runner;
	private final boolean together;
	private final EthJournalStore journals;
	@Nullable
	private final WalletBalanceCache cache;
	@Nullable
	private final BigInteger startBlock;
	private final LongSupplier clock;
	private final BooleanSupplier live;
	private final EthTurn turn = new EthTurn();
	private final Object state = new Object();
	private final AtomicLong reads = new AtomicLong();
	private Set<WalletBalanceCache.Asset> readHidden = Collections.emptySet();
	private final Set<EthTokens.Token> verified = new LinkedHashSet<>();
	private final Set<EthTokens.Token> failed = new LinkedHashSet<>();
	private final Map<WalletBalanceCache.Asset, EthHistory.Reading> readings =
			new EnumMap<>(WalletBalanceCache.Asset.class);
	private final Map<WalletBalanceCache.Asset, EthHistory.Reading> candidates =
			new EnumMap<>(WalletBalanceCache.Asset.class);
	private EthBalances lastGood;
	@Nullable
	private BigInteger freshHead;
	@Nullable
	private volatile BigInteger shownHead;
	private List<EthHistory.Entry> recent = Collections.emptyList();
	private final Map<BigInteger, EthChainSource.BlockMoves> blockMoves =
			new HashMap<>();
	private final Map<BigInteger, List<EthChainSource.Received>> judged =
			new HashMap<>();
	private List<EthChainSource.Received> freshReceipts =
			Collections.emptyList();
	private long receiptEpoch;
	private boolean receiptsMoved;
	private boolean readVerified;
	private int yields;
	private int sections;
	private volatile long writing;
	@Nullable
	private volatile Stored stable;
	private volatile boolean closed;
	private volatile Set<WalletBalanceCache.Asset> hidden =
			Collections.emptySet();

	public EthWallet(String walletId, EthAddress address, EthChainSource source,
			EthJournalStore journals, @Nullable WalletBalanceCache cache,
			@Nullable BigInteger startBlock, LongSupplier clock) {
		this(walletId, address, source, journals, cache, startBlock, clock,
				() -> true);
	}

	public EthWallet(String walletId, EthAddress address, EthChainSource source,
			EthJournalStore journals, @Nullable WalletBalanceCache cache,
			@Nullable BigInteger startBlock, LongSupplier clock,
			BooleanSupplier live) {
		this(walletId, address, source, journals, cache, startBlock, clock,
				live, EthTogether.INLINE);
	}

	public EthWallet(String walletId, EthAddress address, EthChainSource source,
			EthJournalStore journals, @Nullable WalletBalanceCache cache,
			@Nullable BigInteger startBlock, LongSupplier clock,
			BooleanSupplier live, EthTogether.Runner runner) {
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		this.walletId = walletId;
		this.own = address;
		this.source = source;
		this.runner = runner;
		this.together = runner != EthTogether.INLINE;
		this.journals = journals;
		this.cache = cache;
		this.startBlock = startBlock;
		this.clock = clock;
		this.live = live;
		EthBalances initial = lastSeen(journals.readHistory(walletId));
		if (initial.isEmpty() && cache != null) {
			WalletBalanceCache.Seen seen = cache.read(walletId);
			if (seen != null && seen.hasAssets()) {
				initial = EthBalances.fromSeen(seen);
			}
		}
		this.lastGood = initial;
	}

	private static EthBalances lastSeen(@Nullable EthHistory stored) {
		if (stored == null || stored.last().isEmpty()) {
			return EthBalances.none();
		}
		Map<WalletBalanceCache.Asset, BigInteger> amounts =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		Map<WalletBalanceCache.Asset, Long> times =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		long at = 0;
		BigInteger block = null;
		for (Map.Entry<WalletBalanceCache.Asset, EthHistory.Reading> e
				: stored.last().entrySet()) {
			amounts.put(e.getKey(), e.getValue().amount);
			times.put(e.getKey(), e.getValue().at);
			if (e.getKey() == WalletBalanceCache.Asset.ETH || at == 0) {
				at = e.getValue().at;
				block = e.getValue().block;
			}
		}
		try {
			return new EthBalances(amounts, amounts.keySet(), block, at, times);
		} catch (IllegalArgumentException e) {
			return EthBalances.none();
		}
	}

	public String walletId() {
		return walletId;
	}

	public EthAddress address() {
		return own;
	}

	public void forgetMemory() {
		synchronized (state) {
			verified.clear();
			failed.clear();
			recent = Collections.emptyList();
			lastGood = EthBalances.none();
			readings.clear();
			candidates.clear();
			freshHead = null;
			shownHead = null;
			blockMoves.clear();
			judged.clear();
			freshReceipts = Collections.emptyList();
			receiptEpoch++;
			readVerified = false;
			stable = null;
		}
	}

	@Nullable
	private Stored stored() {
		Stored last = null;
		for (int i = 0; i < READ_TRIES; i++) {
			long w = writing;
			if ((w & 1L) != 0) {
				Stored s = stable;
				if (writing == w) return s;
				continue;
			}
			Memory m;
			synchronized (state) {
				m = new Memory(recent, freshReceipts, shownHead, receiptEpoch);
			}
			EthJournalStore.Status status = journals.read(walletId);
			EthHistory history = journals.readHistory(walletId);
			synchronized (state) {
				if (m.epoch != receiptEpoch) m = Memory.NONE;
			}
			last = new Stored(m, status, history);
			if (writing == w) return last;
		}
		return last;
	}

	private void open() {
		if (sections > 0) {
			sections++;
			return;
		}
		open(journals.read(walletId), journals.readHistory(walletId));
	}

	private void open(EthJournalStore.Status status,
			@Nullable EthHistory history) {
		if (sections++ > 0) return;
		synchronized (state) {
			stable = new Stored(new Memory(recent, freshReceipts, shownHead,
					receiptEpoch), status, history);
		}
		writing = writing + 1L;
	}

	private void shut() {
		if (--sections > 0) return;
		writing = writing + 1L;
		synchronized (state) {
			stable = null;
		}
	}

	private EthGiveWay way(boolean toCallers) {
		boolean firm;
		synchronized (state) {
			firm = yields >= YIELDS_BEFORE_FIRM;
		}
		EthGiveWay way = new EthGiveWay(source, turn, firm, toCallers);
		turn.hold(way);
		return way;
	}

	private boolean yielded(EthGiveWay way) {
		synchronized (state) {
			if (way.gaveWay()) {
				yields++;
				return true;
			}
			yields = 0;
			return false;
		}
	}

	private <T> Pass<T> pass(@Nullable T value, EthGiveWay way) {
		return new Pass<>(value, yielded(way));
	}

	public void setHiddenTokens(Set<WalletBalanceCache.Asset> assets) {
		Set<WalletBalanceCache.Asset> next =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		for (WalletBalanceCache.Asset a : assets) {
			if (EthTokens.hideable(a)) next.add(a);
		}
		hidden = Collections.unmodifiableSet(next);
	}

	public Set<WalletBalanceCache.Asset> hiddenTokens() {
		return hidden;
	}

	private static List<EthTokens.Token> hiddenTokenList(
			Set<WalletBalanceCache.Asset> h) {
		List<EthTokens.Token> out = new ArrayList<>();
		for (EthTokens.Token t : EthTokens.enabled()) {
			if (h.contains(t.asset)) out.add(t);
		}
		return out;
	}

	public Set<EthTokens.Token> verifyTokens() {
		turn.enterCaller();
		try {
			return verifyTokens(hidden, source);
		} finally {
			turn.exit();
		}
	}

	private Set<EthTokens.Token> verifyTokens(Set<WalletBalanceCache.Asset> h,
			EthChainSource src) {
		long epoch;
		Set<EthTokens.Token> settled = new LinkedHashSet<>();
		synchronized (state) {
			epoch = receiptEpoch;
			settled.addAll(verified);
			settled.addAll(failed);
		}
		for (EthTokens.Token t : EthTokens.shown(h)) {
			if (settled.contains(t)) continue;
			EthTokens.Verdict v = EthTokens.check(t, src);
			synchronized (state) {
				if (epoch != receiptEpoch) break;
				if (v == EthTokens.Verdict.OK) verified.add(t);
				else if (v == EthTokens.Verdict.MISMATCH) failed.add(t);
			}
		}
		synchronized (state) {
			return Collections.unmodifiableSet(new LinkedHashSet<>(verified));
		}
	}

	private boolean isVerified(EthTokens.Token token) {
		synchronized (state) {
			return verified.contains(token);
		}
	}

	public Map<WalletBalanceCache.Asset, BigInteger> hiddenBalancesNow()
			throws EthWalletException {
		turn.enterUser();
		try {
			return hiddenNow();
		} finally {
			turn.exit();
		}
	}

	private Map<WalletBalanceCache.Asset, BigInteger> hiddenNow()
			throws EthWalletException {
		Set<WalletBalanceCache.Asset> h = hidden;
		Map<WalletBalanceCache.Asset, BigInteger> out =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		List<EthTokens.Token> list = hiddenTokenList(h);
		if (list.isEmpty()) return out;
		requireMainnet();
		try {
			BigInteger head = source.head();
			EthChainSource at = together ? new EthPinnedHead(source, head)
					: source;
			for (EthTokens.Token t : list) {
				if (!EthTokens.verify(t, at)) {
					throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
				}
				BigInteger v = Abi.decodeUint256(source.call(t.contract,
						Erc20Calls.balanceOf(own), head));
				out.put(t.asset, v);
			}
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		} catch (EthDecodeException | RuntimeException e) {
			throw fail(EthWalletException.Reason.SOURCES_UNAVAILABLE);
		}
		return out;
	}

	public Set<EthTokens.Token> unavailableTokens() {
		if (closed) return Collections.emptySet();
		synchronized (state) {
			return Collections.unmodifiableSet(new LinkedHashSet<>(failed));
		}
	}

	public EthBalances balances() {
		if (closed) return EthBalances.none();
		Set<WalletBalanceCache.Asset> h = hidden;
		synchronized (state) {
			return lastGood.without(h);
		}
	}

	public EthBalances lastKnownBalances() {
		if (closed) return EthBalances.none();
		synchronized (state) {
			return lastGood;
		}
	}

	@Nullable
	public BigInteger takeFreshHead() {
		synchronized (state) {
			BigInteger head = freshHead;
			freshHead = null;
			return head;
		}
	}

	public boolean refreshedNow() {
		synchronized (state) {
			return freshHead != null;
		}
	}

	public EthBalances refreshBalances() {
		long before = reads.get();
		turn.enterCaller();
		try {
			Set<WalletBalanceCache.Asset> h = hidden;
			synchronized (state) {
				if (reads.get() > before && h.equals(readHidden)) {
					return lastGood.without(h);
				}
			}
			return readBalances(source, null);
		} finally {
			turn.exit();
		}
	}

	public long readCount() {
		return reads.get();
	}

	public EthBalances refreshBalancesSince(long count) {
		turn.enterCaller();
		try {
			EthBalances joined = joined(count);
			return joined != null ? joined : readBalances(source, null);
		} finally {
			turn.exit();
		}
	}

	public Pass<EthBalances> backgroundBalances(long count) {
		turn.enterBackground();
		try {
			EthBalances joined = joined(count);
			if (joined != null) return new Pass<>(joined, false);
			EthGiveWay way = way(false);
			return pass(readBalances(way, way), way);
		} finally {
			turn.exit();
		}
	}

	@Nullable
	private EthBalances joined(long count) {
		Set<WalletBalanceCache.Asset> h = hidden;
		synchronized (state) {
			if (count >= 0 && reads.get() > count && freshHead != null
					&& h.equals(readHidden)) {
				return lastGood.without(h);
			}
		}
		return null;
	}

	private EthBalances unread(Set<WalletBalanceCache.Asset> h, long epoch,
			Set<EthTokens.Token> good, Set<EthTokens.Token> bad,
			boolean gaveWay) {
		synchronized (state) {
			if (epoch != receiptEpoch) return lastGood.without(h);
			verified.addAll(good);
			failed.addAll(bad);
			if (!gaveWay) {
				freshHead = null;
				readVerified = false;
				lastGood = lastGood.asUnconfirmed();
			}
			return lastGood.without(h);
		}
	}

	private EthBalances readBalances(EthChainSource src,
			@Nullable EthGiveWay way) {
		Set<WalletBalanceCache.Asset> h = hidden;
		Map<WalletBalanceCache.Asset, BigInteger> fresh =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		BigInteger head;
		long epoch;
		Set<EthTokens.Token> good = new LinkedHashSet<>();
		Set<EthTokens.Token> bad = new LinkedHashSet<>();
		synchronized (state) {
			epoch = receiptEpoch;
			good.addAll(verified);
			bad.addAll(failed);
		}
		try {
			requireMainnet(src);
			head = src.head();
			List<EthTokens.Token> asked = new ArrayList<>();
			List<EthChainSource.Query> queries = new ArrayList<>();
			queries.add(EthChainSource.Query.balance(own, head));
			for (EthTokens.Token t : EthTokens.shown(h)) {
				if (bad.contains(t)) continue;
				asked.add(t);
				if (!good.contains(t)) {
					queries.addAll(EthTokens.checkQueries(t, head));
				}
				queries.add(EthChainSource.Query.call(t.contract,
						Erc20Calls.balanceOf(own), head));
			}
			List<EthChainSource.Answer> answers = src.readAll(queries);
			if (answers.size() != queries.size()) {
				throw new EthSourceException(
						EthSourceException.Reason.MALFORMED);
			}
			int i = 0;
			fresh.put(WalletBalanceCache.Asset.ETH, answers.get(i++).number());
			for (EthTokens.Token t : asked) {
				if (!good.contains(t)) {
					EthTokens.Verdict v = EthTokens.check(t, answers.get(i),
							answers.get(i + 1), answers.get(i + 2));
					i += 3;
					if (v == EthTokens.Verdict.OK) good.add(t);
					else if (v == EthTokens.Verdict.MISMATCH) bad.add(t);
				}
				EthChainSource.Answer held = answers.get(i++);
				if (good.contains(t)) {
					fresh.put(t.asset, Abi.decodeUint256(held.bytes()));
				}
			}
		} catch (EthSourceException | EthDecodeException
				| EthWalletException | RuntimeException e) {
			return unread(h, epoch, good, bad, way != null && way.gaveWay());
		}
		if (way != null && way.gaveWay()) {
			return unread(h, epoch, good, bad, true);
		}
		long seenAt = clock.getAsLong();
		Map<WalletBalanceCache.Asset, EthHistory.Reading> read =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		try {
			for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
					: fresh.entrySet()) {
				read.put(e.getKey(), new EthHistory.Reading(head, e.getValue(),
						Math.max(0, seenAt)));
			}
		} catch (IllegalArgumentException e) {
			return unread(h, epoch, good, bad, false);
		}
		Map<WalletBalanceCache.Asset, BigInteger> kept = new EnumMap<>(fresh);
		EthBalances out;
		synchronized (EthJournalStore.lockFor(walletId)) {
			open();
			try {
				EthHistory.Reading earlier;
				synchronized (state) {
					if (epoch != receiptEpoch) return lastGood.without(h);
					verified.addAll(good);
					failed.addAll(bad);
					earlier = readings.get(WalletBalanceCache.Asset.ETH);
					readings.putAll(read);
				}
				try {
					rememberReadings(read, h, earlier, epoch);
				} catch (RuntimeException ignored) {
				}
				synchronized (state) {
					if (epoch != receiptEpoch) return lastGood.without(h);
					freshHead = head;
					shownHead = head;
					readVerified = true;
					Map<WalletBalanceCache.Asset, BigInteger> shown =
							new EnumMap<>(fresh);
					Map<WalletBalanceCache.Asset, Long> times =
							new EnumMap<>(WalletBalanceCache.Asset.class);
					for (WalletBalanceCache.Asset a : fresh.keySet()) {
						times.put(a, seenAt);
					}
					Set<WalletBalanceCache.Asset> carried =
							EnumSet.noneOf(WalletBalanceCache.Asset.class);
					for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
							: lastGood.amounts().entrySet()) {
						if (!shown.containsKey(e.getKey())) {
							shown.put(e.getKey(), e.getValue());
							carried.add(e.getKey());
							times.put(e.getKey(), lastGood.seenAt(e.getKey()));
							if (h.contains(e.getKey())) {
								kept.put(e.getKey(), e.getValue());
							}
						}
					}
					lastGood = new EthBalances(shown, carried, head, seenAt,
							times);
					readHidden = h;
					reads.incrementAndGet();
					out = lastGood.without(h);
				}
			} finally {
				shut();
			}
		}
		if (cache != null) cache.remember(walletId, kept);
		return out;
	}

	private static Set<WalletBalanceCache.Asset> shownAssets(
			Set<WalletBalanceCache.Asset> h) {
		Set<WalletBalanceCache.Asset> out =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		for (EthTokens.Token t : EthTokens.shown(h)) out.add(t.asset);
		return out;
	}

	private void rememberReadings(
			Map<WalletBalanceCache.Asset, EthHistory.Reading> read,
			Set<WalletBalanceCache.Asset> h,
			@Nullable EthHistory.Reading earlier, long epoch) {
		if (closed || !live.getAsBoolean()) return;
		EthHistory stored = journals.readHistory(walletId);
		if (stored == null) return;
		EthHistory next = EthReceipts.noted(stored.withReadings(read),
				EthReceipts.later(earlier, stored.last().get(
						WalletBalanceCache.Asset.ETH)),
				read.get(WalletBalanceCache.Asset.ETH));
		synchronized (state) {
			if (epoch == receiptEpoch) {
				for (Map.Entry<WalletBalanceCache.Asset, EthHistory.Reading> e
						: read.entrySet()) {
					if (e.getKey() == WalletBalanceCache.Asset.ETH) continue;
					if (EthIncoming.expected(next, e.getKey(), recent,
							e.getValue().block).equals(e.getValue().amount)) {
						candidates.remove(e.getKey());
					} else if (!candidates.containsKey(e.getKey())) {
						candidates.put(e.getKey(), e.getValue());
					}
				}
			}
		}
		EthJournalStore.Status status = journals.read(walletId);
		next = EthIncoming.reconcile(next,
				status.usable() ? status.journal : null, shownAssets(h));
		if (!next.sameStored(stored) || aged(stored, read)) {
			journals.writeHistory(walletId, next);
		}
	}

	private static boolean aged(EthHistory stored,
			Map<WalletBalanceCache.Asset, EthHistory.Reading> read) {
		for (Map.Entry<WalletBalanceCache.Asset, EthHistory.Reading> e
				: read.entrySet()) {
			EthHistory.Reading known = stored.last().get(e.getKey());
			if (known == null) continue;
			long now = e.getValue().at;
			if (now < known.at || now - known.at >= RENEW_AFTER_MS) return true;
		}
		return false;
	}

	private EthHistory withReadings(EthHistory stored) {
		synchronized (state) {
			return stored.withReadings(readings);
		}
	}

	public boolean resolveReceipts() {
		Boolean moved = backgroundReceipts().value;
		return moved != null && moved;
	}

	public Pass<Boolean> backgroundReceipts() {
		long started = clock.getAsLong();
		int reads = EthReceipts.BLOCKS_PER_CYCLE;
		int confirms = EthReceipts.CONFIRMS_PER_CYCLE;
		boolean worked = false;
		boolean gave = false;
		Set<BigInteger> unsettled = new LinkedHashSet<>();
		while (true) {
			boolean done;
			turn.enterBackground();
			try {
				EthReceipts.Step step = planReceipts(reads > 0, confirms > 0,
						unsettled);
				if (step == null) break;
				worked = true;
				EthGiveWay way = way(true);
				BigInteger block = step.block;
				EthChainSource.Received confirm = step.confirm;
				if (block != null) {
					reads--;
					EthChainSource.BlockMoves moves = null;
					boolean disputed = false;
					try {
						moves = way.blockMoves(own, block, EthReceipts.FLOOR);
					} catch (EthSourceException e) {
						disputed = e.reason()
								== EthSourceException.Reason.DISAGREE;
					} catch (RuntimeException e) {
						moves = null;
					}
					if (yielded(way)) {
						gave = true;
						break;
					}
					if (disputed) unsettled.add(step.window.to);
					done = blockRead(step, block, moves, disputed);
				} else if (confirm != null) {
					confirms--;
					EthChainSource.Receipt receipt = null;
					boolean failed = false;
					try {
						receipt = way.receipt(confirm.txHash());
					} catch (EthSourceException e) {
						failed = e.reason()
								!= EthSourceException.Reason.DISAGREE;
					} catch (RuntimeException e) {
						failed = true;
					}
					if (yielded(way)) {
						gave = true;
						break;
					}
					if (!failed && !EthReceipts.settled(confirm, receipt)) {
						unsettled.add(step.window.to);
					}
					done = receiptRead(step, confirm, receipt, failed);
				} else {
					break;
				}
			} finally {
				turn.exit();
			}
			if (!done) break;
			long spent = clock.getAsLong() - started;
			if (spent < 0 || spent > EthReceipts.CYCLE_BUDGET_MS) break;
		}
		if (worked) {
			turn.enterBackground();
			try {
				planReceipts(false, false, unsettled);
			} finally {
				turn.exit();
			}
		}
		return new Pass<>(receiptsMoved(), gave);
	}

	private boolean receiptsMoved() {
		synchronized (state) {
			boolean moved = receiptsMoved;
			receiptsMoved = false;
			return moved;
		}
	}

	@Nullable
	private EthReceipts.Step planReceipts(boolean mayRead,
			boolean mayConfirm, Set<BigInteger> unsettled) {
		if (closed || !live.getAsBoolean()) return null;
		synchronized (state) {
			if (!readVerified) return null;
		}
		synchronized (EthJournalStore.lockFor(walletId)) {
			if (closed || !live.getAsBoolean()) return null;
			EthHistory history = journals.readHistory(walletId);
			if (history == null) return null;
			if (history.windows().isEmpty()) {
				synchronized (state) {
					forgetReceipts(Collections.emptyList());
				}
				return null;
			}
			EthJournalStore.Status status = journals.read(walletId);
			if (!status.usable()) return null;
			List<EthHistory.Window> kept = new ArrayList<>();
			EthReceipts.Step step;
			open(status, history);
			try {
				synchronized (state) {
					step = planned(history, status.journal, mayRead,
							mayConfirm, unsettled, kept);
				}
				if (kept.size() != history.windows().size()) {
					journals.writeHistory(walletId, history.withWindows(kept));
				}
			} finally {
				shut();
			}
			return step;
		}
	}

	@Nullable
	private EthReceipts.Step planned(EthHistory history, EthJournal journal,
			boolean mayRead, boolean mayConfirm, Set<BigInteger> unsettled,
			List<EthHistory.Window> kept) {
		BigInteger head = shownHead;
		BigInteger depth = BigInteger.valueOf(
				EthPendingTracker.CONFIRMATIONS);
		List<EthChainSource.Received> shown = new ArrayList<>();
		EthReceipts.Step step = null;
		for (EthHistory.Window w : history.windows()) {
			boolean rests = unsettled.contains(w.to);
			List<EthChainSource.Received> found = judged.get(w.to);
			if (found == null) {
				BigInteger increase = EthReceipts.increase(w, journal);
				if (increase == null) {
					kept.add(w);
					continue;
				}
				if (increase.signum() <= 0) continue;
				List<EthChainSource.BlockMoves> blocks = new ArrayList<>();
				BigInteger missing = null;
				for (BigInteger b = w.from.add(BigInteger.ONE);
						b.compareTo(w.to) <= 0; b = b.add(BigInteger.ONE)) {
					EthChainSource.BlockMoves m = blockMoves.get(b);
					if (m == null) {
						missing = b;
						break;
					}
					blocks.add(m);
				}
				if (missing != null) {
					kept.add(w);
					if (step == null && mayRead && !rests) {
						step = new EthReceipts.Step(w, missing, null,
								receiptEpoch);
					}
					continue;
				}
				found = new ArrayList<>();
				if (EthReceipts.judge(w, journal, blocks, found)
						!= EthReceipts.Verdict.EXACT) {
					continue;
				}
				judged.put(w.to, found);
			}
			boolean open = false;
			for (EthChainSource.Received r : found) {
				if (EthReceipts.stored(history, r.txHash())) continue;
				open = true;
				shown.add(r);
				if (step == null && mayConfirm && !rests && head != null
						&& r.block.add(depth).compareTo(head) <= 0) {
					step = new EthReceipts.Step(w, null, r, receiptEpoch);
				}
			}
			if (open) kept.add(w);
		}
		forgetReceipts(kept);
		if (!sameReceipts(freshReceipts, shown)) receiptsMoved = true;
		freshReceipts = Collections.unmodifiableList(shown);
		return step;
	}

	private static boolean sameReceipts(List<EthChainSource.Received> a,
			List<EthChainSource.Received> b) {
		if (a.size() != b.size()) return false;
		for (int i = 0; i < a.size(); i++) {
			if (!Arrays.equals(a.get(i).txHash(), b.get(i).txHash())) {
				return false;
			}
		}
		return true;
	}

	private void forgetReceipts(List<EthHistory.Window> kept) {
		if (kept.isEmpty()) {
			if (!freshReceipts.isEmpty()) receiptsMoved = true;
			blockMoves.clear();
			judged.clear();
			freshReceipts = Collections.emptyList();
			return;
		}
		blockMoves.keySet().removeIf(b -> {
			for (EthHistory.Window w : kept) {
				if (b.compareTo(w.from) > 0 && b.compareTo(w.to) <= 0) {
					return false;
				}
			}
			return true;
		});
		judged.keySet().removeIf(to -> {
			for (EthHistory.Window w : kept) {
				if (w.to.equals(to)) return false;
			}
			return true;
		});
	}

	private boolean blockRead(EthReceipts.Step step,
			BigInteger block, @Nullable EthChainSource.BlockMoves moves,
			boolean disputed) {
		if (closed || !live.getAsBoolean()) return false;
		synchronized (state) {
			if (step.epoch != receiptEpoch) return false;
			if (moves != null) {
				blockMoves.put(block, moves);
				return true;
			}
		}
		receiptFailed(step.window);
		return disputed;
	}

	private boolean receiptRead(EthReceipts.Step step,
			EthChainSource.Received r,
			@Nullable EthChainSource.Receipt receipt, boolean failed) {
		if (closed || !live.getAsBoolean()) return false;
		synchronized (state) {
			if (step.epoch != receiptEpoch) return false;
		}
		if (failed) return false;
		if (!EthReceipts.settled(r, receipt)) {
			synchronized (state) {
				judged.remove(step.window.to);
				blockMoves.keySet().removeIf(
						b -> b.compareTo(step.window.from) > 0
								&& b.compareTo(step.window.to) <= 0);
			}
			receiptFailed(step.window);
			return true;
		}
		synchronized (EthJournalStore.lockFor(walletId)) {
			if (closed || !live.getAsBoolean()) return false;
			EthHistory history = journals.readHistory(walletId);
			if (history == null) return false;
			if (!EthReceipts.stored(history, r.txHash())) {
				journals.writeHistory(walletId,
						history.withExact(EthReceipts.entry(r)));
			}
		}
		synchronized (state) {
			receiptsMoved = true;
		}
		return true;
	}

	private void receiptFailed(EthHistory.Window w) {
		synchronized (EthJournalStore.lockFor(walletId)) {
			if (closed || !live.getAsBoolean()) return;
			EthHistory history = journals.readHistory(walletId);
			if (history == null) return;
			journals.writeHistory(walletId, history.withWindows(
					EthReceipts.tried(history.windows(), w)));
		}
	}

	public EthSendPlan prepare(SendRequest request,
			@Nullable EthPrice.Rates rates, String currency)
			throws EthWalletException {
		turn.enterUser();
		try {
			return review(request, rates, currency);
		} finally {
			turn.exit();
		}
	}

	private EthSendPlan review(SendRequest request,
			@Nullable EthPrice.Rates rates, String currency)
			throws EthWalletException {
		EthJournal journal = usableJournal();
		if (journal.hasQueued()) {
			throw fail(EthWalletException.Reason.QUEUED_SEND_PENDING);
		}
		if (journal.active().size() >= EthJournal.MAX_ACTIVE) {
			throw fail(EthWalletException.Reason.TOO_MANY_PENDING);
		}
		EthTokens.Token token = null;
		if (request.asset != WalletBalanceCache.Asset.ETH) {
			token = EthTokens.forAsset(request.asset);
			if (token == null || !token.enabled
					|| hidden.contains(request.asset)) {
				throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
			}
		}
		requireMainnet();
		if (token != null) {
			verifyTokens(hidden, source);
			if (!isVerified(token)) {
				throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
			}
		}
		if (request.amount.signum() <= 0 || request.amount.bitLength() > 256) {
			throw fail(EthWalletException.Reason.INVALID_AMOUNT);
		}
		Set<EthSendPlan.Warning> warnings =
				EnumSet.noneOf(EthSendPlan.Warning.class);
		EthAddressGuard.Result input = EthAddressGuard.checkInput(
				request.destination, own, false, request.noChecksumConfirmed);
		if (!input.ok() || input.address == null) {
			throw fail(EthAddressGuard.reasonFor(input.verdict));
		}
		EthAddress dest = input.address;
		if (!input.checksummed) warnings.add(EthSendPlan.Warning.NO_CHECKSUM);
		if (EthPoisonGuard.lookalike(dest, knownAddresses(journal)) != null) {
			if (!EthPoisonGuard.retypeMatches(dest, request.lookalikeRetyped)) {
				throw fail(EthWalletException.Reason.LOOKALIKE);
			}
			warnings.add(EthSendPlan.Warning.LOOKALIKE_CONFIRMED);
		}
		EthChainSource asked = source;
		if (together) {
			EthAhead ahead = new EthAhead(source, runner);
			EthTokens.Token wanted = token;
			ahead.wantHead().wantNonces(own, journal.unconsumedNonces())
					.wantFees();
			try {
				if (wanted == null) {
					ahead.wantSimulate(own, dest, request.amount, new byte[0]);
				} else {
					ahead.wantSimulate(own, wanted.contract, BigInteger.ZERO,
							Erc20Calls.transfer(dest, request.amount));
				}
			} catch (RuntimeException ignored) {
			}
			ahead.atHead(() -> {
				ahead.wantCode(dest).wantBalance(own);
				if (wanted != null) {
					for (byte[] call : EthTokenGuard.calls(wanted, own, dest)) {
						ahead.wantCall(wanted.contract, call);
					}
					ahead.wantCallAtHead(wanted.contract,
							Erc20Calls.balanceOf(own));
				}
			});
			ahead.ask();
			asked = ahead;
		}
		EthAddressGuard.Result code = EthAddressGuard.checkCode(input, asked,
				request.contractConfirmed);
		if (!code.ok()) throw fail(EthAddressGuard.reasonFor(code.verdict));
		if (code.contract) warnings.add(EthSendPlan.Warning.CONTRACT_DESTINATION);
		if (token != null) {
			EthTokenGuard.Verdict v = EthTokenGuard.check(asked, token, own,
					dest);
			if (v != EthTokenGuard.Verdict.OK) {
				throw fail(EthTokenGuard.reasonFor(token, v));
			}
		}
		BigInteger nonce = nextNonce(journal, asked);
		if (nonce.compareTo(journal.localFloor()) < 0) {
			warnings.add(EthSendPlan.Warning.GOES_BEFORE_EARLIER);
		} else if (journal.hasUnmined()) {
			warnings.add(EthSendPlan.Warning.PREVIOUS_PENDING);
		}
		EthChainSource.Fees fees = fees(asked);
		if (fees.disagree) warnings.add(EthSendPlan.Warning.FEE_SOURCES_DISAGREE);
		BigInteger tip = request.fast ? fees.fastTip : fees.normalTip;
		BigInteger maxFee = fees.baseFee.shiftLeft(1).add(tip);
		checkFeeCaps(tip, maxFee);
		EthAddress to;
		BigInteger value;
		byte[] data;
		EthJournal.Kind kind;
		if (token == null) {
			to = dest;
			value = request.amount;
			data = new byte[0];
			kind = EthJournal.Kind.ETH_TRANSFER;
		} else {
			to = token.contract;
			value = BigInteger.ZERO;
			data = Erc20Calls.transfer(dest, request.amount);
			kind = EthJournal.Kind.TOKEN_TRANSFER;
		}
		Funds funds = funds(asked, journal, token);
		requireFunds(funds, request.amount,
				EthSendPlan.GAS_PLAIN.multiply(maxFee));
		BigInteger gas = gasFor(asked, kind, code.contract, to, value,
				data);
		BigInteger feeCap = gas.multiply(maxFee);
		if (feeCap.compareTo(EthSendPlan.TX_FEE_CAP) > 0) {
			throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
		}
		requireFunds(funds, request.amount, feeCap);
		if (highFeeRatio(token, request.amount, feeCap, rates, currency)) {
			warnings.add(EthSendPlan.Warning.HIGH_FEE_RATIO);
		}
		EthTx tx = EthTx.mainnet(nonce, tip, maxFee, gas, to, value, data);
		EthSendPlan.Step step = new EthSendPlan.Step(kind, tx, token, dest,
				request.amount, code.contract);
		return EthSendPlan.create(walletId, own, token == null
						? EthSendPlan.Purpose.ETH_TRANSFER
						: EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(step), null, null, null, warnings,
				fees.baseFee);
	}

	public BigInteger maxEth(@Nullable String destination, boolean fast,
			boolean swap) throws EthWalletException {
		turn.enterUser();
		try {
			return maxEthNow(destination, fast, swap);
		} finally {
			turn.exit();
		}
	}

	private BigInteger maxEthNow(@Nullable String destination, boolean fast,
			boolean swap) throws EthWalletException {
		EthJournal journal = usableJournal();
		requireMainnet();
		EthChainSource asked = source;
		if (together) {
			EthAhead ahead = new EthAhead(source, runner);
			EthAddress a = swap || destination == null ? null
					: EthAddress.tryParse(destination.trim());
			ahead.wantHead().wantFees().atHead(() -> {
				if (a != null) ahead.wantCode(a);
				ahead.wantBalance(own);
			});
			ahead.ask();
			asked = ahead;
		}
		EthChainSource.Fees fees = fees(asked);
		BigInteger tip = swap || fast ? fees.fastTip : fees.normalTip;
		BigInteger maxFee = fees.baseFee.shiftLeft(1).add(tip);
		checkFeeCaps(tip, maxFee);
		if (EthSendPlan.GAS_PLAIN.multiply(maxFee)
				.compareTo(EthSendPlan.TX_FEE_CAP) > 0) {
			throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
		}
		BigInteger gas = swap ? EthSendPlan.GAS_ROUTER_CAP
				: contractDestination(asked, destination)
				? EthSendPlan.GAS_ETH_CONTRACT_CAP : EthSendPlan.GAS_PLAIN;
		BigInteger reserve = gas.multiply(maxFee.add(maxFee.shiftRight(2)))
				.min(EthSendPlan.TX_FEE_CAP);
		BigInteger eth;
		try {
			BigInteger head = asked.head();
			eth = asked.balance(own, head).subtract(pendingEth(journal));
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
		BigInteger amount = eth.subtract(reserve);
		if (amount.signum() <= 0) {
			throw fail(EthWalletException.Reason.INSUFFICIENT_FUNDS);
		}
		return amount;
	}

	private static boolean contractDestination(EthChainSource asked,
			@Nullable String destination) throws EthWalletException {
		EthAddress a = destination == null ? null
				: EthAddress.tryParse(destination.trim());
		if (a == null) return false;
		try {
			return asked.code(a).length > 0;
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
	}

	private static BigInteger pendingEth(EthJournal journal) {
		Map<BigInteger, BigInteger> ethOut = new HashMap<>();
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.unmined()) continue;
			ethOut.merge(r.nonce, r.value.add(r.feeCap), BigInteger::max);
		}
		BigInteger pending = BigInteger.ZERO;
		for (BigInteger v : ethOut.values()) pending = pending.add(v);
		return pending;
	}

	public byte[] code(EthAddress address) throws EthWalletException {
		turn.enterUser();
		try {
			requireMainnet();
			try {
				return source.code(address);
			} catch (EthSourceException e) {
				throw sourceFailure(e);
			}
		} finally {
			turn.exit();
		}
	}

	public EthSendPlan prepareRouterDeposit(RouterDeposit d)
			throws EthWalletException {
		turn.enterUser();
		try {
			return reviewDeposit(d);
		} finally {
			turn.exit();
		}
	}

	private EthSendPlan reviewDeposit(RouterDeposit d)
			throws EthWalletException {
		EthJournal journal = usableJournal();
		if (journal.hasQueued()) {
			throw fail(EthWalletException.Reason.QUEUED_SEND_PENDING);
		}
		if (journal.active().size() >= EthJournal.MAX_ACTIVE) {
			throw fail(EthWalletException.Reason.TOO_MANY_PENDING);
		}
		EthTokens.Token token = d.token;
		if (token != null) {
			if (!token.enabled || EthTokens.byContract(token.contract) != token
					|| hidden.contains(token.asset)) {
				throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
			}
		}
		requireMainnet();
		if (token != null) {
			verifyTokens(hidden, source);
			if (!isVerified(token)) {
				throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
			}
		}
		if (d.amount.signum() <= 0 || d.amount.bitLength() > 256) {
			throw fail(EthWalletException.Reason.INVALID_AMOUNT);
		}
		if (journal.hasUnmined()) {
			throw fail(EthWalletException.Reason.UNMINED_BEFORE_SWAP);
		}
		if (!Erc20Calls.expiryInWindow(d.expiry, clock.getAsLong() / 1000L)) {
			throw fail(EthWalletException.Reason.INVALID_PLAN);
		}
		if (!EthAddressGuard.depositRouters().contains(d.router)
				|| EthAddressGuard.forbidden(d.vault, own, false) != null) {
			throw fail(EthWalletException.Reason.INVALID_PLAN);
		}
		EthChainSource asked = source;
		if (together) {
			EthAhead ahead = new EthAhead(source, runner);
			ahead.wantHead().wantNonces(own, journal.unconsumedNonces())
					.wantFees();
			if (token == null) {
				try {
					ahead.wantSimulate(own, d.router, d.amount,
							Erc20Calls.depositWithExpiry(d.vault,
									EthAddress.fromBytes(
											new byte[EthAddress.LENGTH]),
									d.amount, d.memo, d.expiry));
				} catch (RuntimeException ignored) {
				}
			}
			ahead.atHead(() -> {
				ahead.wantBalance(own);
				if (token != null) {
					for (byte[] call : EthTokenGuard.calls(token, own,
							d.router)) {
						ahead.wantCall(token.contract, call);
					}
					ahead.wantCall(token.contract,
							Erc20Calls.allowance(own, d.router));
					ahead.wantCallAtHead(token.contract,
							Erc20Calls.balanceOf(own));
				}
			});
			ahead.ask();
			asked = ahead;
		}
		if (token != null) {
			EthTokenGuard.Verdict v = EthTokenGuard.check(asked, token, own,
					d.router);
			if (v != EthTokenGuard.Verdict.OK) {
				throw fail(EthTokenGuard.reasonFor(token, v));
			}
		}
		byte[] depositData;
		try {
			depositData = Erc20Calls.depositWithExpiry(d.vault,
					token == null ? EthAddress.fromBytes(
							new byte[EthAddress.LENGTH]) : token.contract,
					d.amount, d.memo, d.expiry);
		} catch (IllegalArgumentException e) {
			throw fail(EthWalletException.Reason.INVALID_PLAN);
		}
		Set<EthSendPlan.Warning> warnings =
				EnumSet.noneOf(EthSendPlan.Warning.class);
		BigInteger nonce = nextNonce(journal, asked);
		EthChainSource.Fees fees = fees(asked);
		if (fees.disagree) warnings.add(EthSendPlan.Warning.FEE_SOURCES_DISAGREE);
		BigInteger tip = fees.fastTip;
		BigInteger maxFee = fees.baseFee.shiftLeft(1).add(tip);
		checkFeeCaps(tip, maxFee);
		Funds funds = funds(asked, journal, token);
		requireFunds(funds, d.amount, EthSendPlan.GAS_PLAIN.multiply(maxFee));
		List<EthSendPlan.Step> steps = new ArrayList<>();
		BigInteger n = nonce;
		if (token == null) {
			BigInteger gas = gasFor(asked, EthJournal.Kind.ROUTER_DEPOSIT,
					true, d.router, d.amount, depositData);
			steps.add(new EthSendPlan.Step(EthJournal.Kind.ROUTER_DEPOSIT,
					EthTx.mainnet(n, tip, maxFee, gas, d.router, d.amount,
							depositData), null, d.vault, d.amount, true));
		} else {
			BigInteger allowance;
			try {
				allowance = Abi.decodeUint256(asked.call(token.contract,
						Erc20Calls.allowance(own, d.router), null));
			} catch (EthSourceException e) {
				throw sourceFailure(e);
			} catch (EthDecodeException e) {
				throw fail(EthWalletException.Reason.SOURCES_UNAVAILABLE);
			}
			List<BigInteger> approvals = approvalsFor(token, allowance,
					d.amount);
			for (int i = 0; i < approvals.size(); i++) {
				BigInteger a = approvals.get(i);
				byte[] data;
				try {
					data = Erc20Calls.approve(d.router, a, d.amount,
							token.decimals);
				} catch (IllegalArgumentException e) {
					throw fail(EthWalletException.Reason.INVALID_PLAN);
				}
				BigInteger gas = i == 0 ? gasFor(asked,
						EthJournal.Kind.APPROVE, false, token.contract,
						BigInteger.ZERO, data)
						: EthSendPlan.GAS_TOKEN_CAP;
				steps.add(new EthSendPlan.Step(EthJournal.Kind.APPROVE,
						EthTx.mainnet(n, tip, maxFee, gas, token.contract,
								BigInteger.ZERO, data), token, d.router, a,
						false));
				n = n.add(BigInteger.ONE);
			}
			BigInteger gas = approvals.isEmpty()
					? gasFor(asked, EthJournal.Kind.ROUTER_DEPOSIT, true,
					d.router, BigInteger.ZERO, depositData)
					: EthSendPlan.GAS_ROUTER_CAP;
			steps.add(new EthSendPlan.Step(EthJournal.Kind.ROUTER_DEPOSIT,
					EthTx.mainnet(n, tip, maxFee, gas, d.router, BigInteger.ZERO,
							depositData), token, d.vault, d.amount, true));
		}
		BigInteger feeCap = BigInteger.ZERO;
		for (EthSendPlan.Step s : steps) {
			if (s.tx.maxFeeTotal().compareTo(EthSendPlan.TX_FEE_CAP) > 0) {
				throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
			}
			feeCap = feeCap.add(s.tx.maxFeeTotal());
		}
		requireFunds(funds, d.amount, feeCap);
		return EthSendPlan.create(walletId, own,
				EthSendPlan.Purpose.ROUTER_DEPOSIT, steps, null,
				d.swapFingerprint(), token == null ? null : d.amount, warnings,
				fees.baseFee);
	}

	static List<BigInteger> approvalsFor(EthTokens.Token token,
			BigInteger allowance, BigInteger amount) {
		List<BigInteger> out = new ArrayList<>();
		if (allowance.equals(amount)) return out;
		if (allowance.signum() > 0 && token.resetApprovalFirst) {
			out.add(BigInteger.ZERO);
		}
		out.add(amount);
		return out;
	}

	public EthSendPlan prepareSpeedUp(byte[] txHash)
			throws EthWalletException {
		turn.enterUser();
		try {
			return replacement(txHash, false);
		} finally {
			turn.exit();
		}
	}

	public EthSendPlan prepareCancel(byte[] txHash)
			throws EthWalletException {
		turn.enterUser();
		try {
			return replacement(txHash, true);
		} finally {
			turn.exit();
		}
	}

	private EthSendPlan replacement(byte[] txHash, boolean cancel)
			throws EthWalletException {
		EthJournal journal = usableJournal();
		EthJournal.Record r = journal.find(txHash);
		if (r == null || !EthPendingTracker.offersReplacement(journal, r)) {
			throw fail(EthWalletException.Reason.CANNOT_REPLACE);
		}
		requireMainnet();
		EthChainSource asked = source;
		if (together) {
			EthAhead ahead = new EthAhead(source, runner);
			EthTokens.Token guarded = cancel || r.asset == null ? null
					: EthTokens.forAsset(r.asset);
			ahead.wantHead();
			for (EthJournal.Record o : journal.withNonce(r.nonce)) {
				ahead.wantReceipt(o.txHash);
			}
			ahead.wantFees().atHead(() -> {
				ahead.wantBalance(own);
				if (guarded != null) {
					for (byte[] call : EthTokenGuard.calls(guarded, own,
							r.counterparty)) {
						ahead.wantCall(guarded.contract, call);
					}
				}
			});
			ahead.ask();
			asked = ahead;
		}
		for (EthJournal.Record o : journal.withNonce(r.nonce)) {
			try {
				if (asked.receipt(o.txHash) != null) {
					throw fail(EthWalletException.Reason.CANNOT_REPLACE);
				}
			} catch (EthSourceException e) {
				throw fail(EthWalletException.Reason.CANNOT_REPLACE);
			}
		}
		EthTx original = originalTx(r);
		if (!cancel && r.kind == EthJournal.Kind.ROUTER_DEPOSIT) {
			try {
				Erc20Calls.Deposit dep =
						Erc20Calls.decodeDepositWithExpiry(original.data());
				if (!Erc20Calls.expiryInWindow(dep.expiration,
						clock.getAsLong() / 1000L)) {
					throw fail(EthWalletException.Reason.CANNOT_REPLACE);
				}
			} catch (EthDecodeException e) {
				throw fail(EthWalletException.Reason.CANNOT_REPLACE);
			}
		}
		EthChainSource.Fees fees = fees(asked);
		EthPendingTracker.Fees bumped =
				EthPendingTracker.replacementFees(original, fees);
		checkFeeCaps(bumped.tip, bumped.maxFee);
		Set<EthSendPlan.Warning> warnings =
				EnumSet.noneOf(EthSendPlan.Warning.class);
		if (fees.disagree) warnings.add(EthSendPlan.Warning.FEE_SOURCES_DISAGREE);
		EthSendPlan.Step step;
		if (cancel) {
			EthTx tx = EthTx.mainnet(r.nonce, bumped.tip, bumped.maxFee,
					EthSendPlan.GAS_PLAIN, own, BigInteger.ZERO, new byte[0]);
			if (tx.maxFeeTotal().compareTo(EthSendPlan.TX_FEE_CAP) > 0) {
				throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
			}
			step = new EthSendPlan.Step(EthJournal.Kind.CANCEL, tx, null, own,
					BigInteger.ZERO, false);
		} else {
			EthTx tx = EthTx.mainnet(r.nonce, bumped.tip, bumped.maxFee,
					original.gasLimit(), original.to(), original.value(),
					original.data());
			if (tx.maxFeeTotal().compareTo(EthSendPlan.TX_FEE_CAP) > 0) {
				throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
			}
			EthTokens.Token token = r.asset == null ? null
					: EthTokens.forAsset(r.asset);
			if (token != null) {
				EthTokenGuard.Verdict v = EthTokenGuard.check(asked, token,
						own, r.counterparty);
				if (v != EthTokenGuard.Verdict.OK) {
					throw fail(EthTokenGuard.reasonFor(token, v));
				}
			}
			boolean contract = r.kind == EthJournal.Kind.ETH_TRANSFER
					&& !original.gasLimit().equals(EthSendPlan.GAS_PLAIN);
			step = new EthSendPlan.Step(r.kind, tx, token, r.counterparty,
					r.amount, contract);
		}
		if (!EthPendingTracker.bumpedEnough(original, step.tx)) {
			throw fail(EthWalletException.Reason.CANNOT_REPLACE);
		}
		BigInteger ethNeeded = step.tx.maxFeeTotal().add(step.tx.value());
		try {
			BigInteger head = asked.head();
			if (asked.balance(own, head).compareTo(ethNeeded) < 0) {
				throw fail(EthWalletException.Reason.INSUFFICIENT_FUNDS);
			}
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
		return EthSendPlan.create(walletId, own, cancel
						? EthSendPlan.Purpose.CANCEL
						: EthSendPlan.Purpose.SPEED_UP,
				Collections.singletonList(step), r.txHash, null,
				!cancel && r.kind == EthJournal.Kind.APPROVE ? r.amount : null,
				warnings, fees.baseFee);
	}

	private EthTx originalTx(EthJournal.Record r) throws EthWalletException {
		byte[] raw = r.raw();
		if (raw == null) throw fail(EthWalletException.Reason.CANNOT_REPLACE);
		try {
			EthTx.Signed signed = EthTx.decodeSigned(raw);
			EthAddress sender = signed.recoverSender();
			if (sender == null || !sender.equals(own)
					|| !Arrays.equals(signed.hash(), r.txHash)
					|| !signed.tx().nonce().equals(r.nonce)) {
				throw fail(EthWalletException.Reason.CANNOT_REPLACE);
			}
			return signed.tx();
		} catch (EthDecodeException e) {
			throw fail(EthWalletException.Reason.CANNOT_REPLACE);
		} finally {
			Arrays.fill(raw, (byte) 0);
		}
	}

	public SendResult send(EthSendGate gate,
			EthSendGate.Authorization auth, EthSendPlan plan)
			throws EthWalletException {
		turn.enterUser();
		try {
			synchronized (EthJournalStore.lockFor(walletId)) {
				open();
				try {
					return sendLocked(gate, auth, plan);
				} finally {
					shut();
				}
			}
		} finally {
			turn.exit();
		}
	}

	void close() {
		synchronized (EthJournalStore.lockFor(walletId)) {
			closed = true;
		}
		synchronized (state) {
			stable = null;
		}
	}

	public boolean isClosed() {
		return closed;
	}

	private void requireOpen() throws EthWalletException {
		if (closed) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	private SendResult sendLocked(EthSendGate gate,
			EthSendGate.Authorization auth, EthSendPlan plan)
			throws EthWalletException {
		requireOpen();
		EthJournal journal;
		try {
			if (!plan.walletId().equals(walletId) || !plan.sender().equals(own)) {
				throw fail(EthWalletException.Reason.TRANSACTION_MUTATED);
			}
			journal = usableJournal();
			requireCurrent(journal, plan);
			requireShown(plan, hidden);
		} catch (EthWalletException e) {
			gate.discard(auth);
			throw e;
		}
		List<byte[]> bytes = gate.consume(auth, plan);
		List<byte[]> hashes = new ArrayList<>();
		List<EthJournal.State> states = new ArrayList<>();
		try {
			String bundle = newBundleId();
			long now = clock.getAsLong();
			List<EthJournal.Record> records = new ArrayList<>();
			for (int i = 0; i < bytes.size(); i++) {
				EthSendPlan.Step s = plan.steps().get(i);
				byte[] hash = Keccak.hash(bytes.get(i));
				hashes.add(hash);
				records.add(EthJournal.Record.signed(hash, s.tx, s.kind,
						s.token == null ? (s.kind == EthJournal.Kind.CANCEL
								? null : WalletBalanceCache.Asset.ETH)
								: s.token.asset,
						s.counterparty, s.amount, bytes.get(i), plan.replaces(),
						bundle, null, now));
			}
			EthJournal stored = journal.putAll(records);
			journals.writeDurably(walletId, stored);
			boolean stop = false;
			for (int i = 0; i < bytes.size(); i++) {
				EthJournal.State state;
				if (stop) {
					state = EthJournal.State.NOT_SENT;
				} else {
					state = broadcastState(bytes.get(i), hashes.get(i));
					if (state == EthJournal.State.NOT_SENT) stop = true;
				}
				Arrays.fill(bytes.get(i), (byte) 0);
				EthJournal.Record r = stored.find(hashes.get(i));
				if (r == null) {
					states.add(EthJournal.State.SIGNED);
					continue;
				}
				long at = clock.getAsLong();
				EthJournal next = stored.put(state == EthJournal.State.NOT_SENT
						? r.notSent(at) : r.unmined(state, at));
				try {
					journals.writeDurably(walletId, next);
					stored = next;
					states.add(state);
				} catch (EthWalletException e) {
					states.add(EthJournal.State.SIGNED);
				}
			}
			return new SendResult(hashes, states);
		} finally {
			for (byte[] b : bytes) Arrays.fill(b, (byte) 0);
		}
	}

	private static void requireShown(EthSendPlan plan,
			Set<WalletBalanceCache.Asset> h) throws EthWalletException {
		EthSendPlan.Purpose p = plan.purpose();
		if (p == EthSendPlan.Purpose.SPEED_UP
				|| p == EthSendPlan.Purpose.CANCEL) {
			return;
		}
		for (EthSendPlan.Step s : plan.steps()) {
			if (s.token != null && h.contains(s.token.asset)) {
				throw fail(EthWalletException.Reason.TOKEN_UNAVAILABLE);
			}
		}
	}

	private static void requireCurrent(EthJournal journal, EthSendPlan plan)
			throws EthWalletException {
		EthSendPlan.Purpose p = plan.purpose();
		if (p == EthSendPlan.Purpose.SPEED_UP
				|| p == EthSendPlan.Purpose.CANCEL) {
			byte[] replaces = plan.replaces();
			EthJournal.Record r = replaces == null ? null
					: journal.find(replaces);
			if (r == null || !r.nonce.equals(plan.firstNonce())
					|| !EthPendingTracker.offersReplacement(journal, r)) {
				throw fail(EthWalletException.Reason.REVIEW_AGAIN);
			}
			return;
		}
		if (journal.hasQueued()) {
			throw fail(EthWalletException.Reason.QUEUED_SEND_PENDING);
		}
		if (plan.firstNonce().compareTo(journal.localFloor()) < 0
				&& !(plan.warnings().contains(
						EthSendPlan.Warning.GOES_BEFORE_EARLIER)
				&& plan.steps().size() == 1
				&& journal.waitsAbove(plan.firstNonce()))) {
			throw fail(EthWalletException.Reason.REVIEW_AGAIN);
		}
		for (EthSendPlan.Step s : plan.steps()) {
			for (EthJournal.Record o : journal.withNonce(s.tx.nonce())) {
				if (o.state != EthJournal.State.NOT_SENT) {
					throw fail(EthWalletException.Reason.REVIEW_AGAIN);
				}
			}
		}
	}

	private EthJournal.State broadcastState(byte[] signed, byte[] hash) {
		EthChainSource.Broadcast b;
		try {
			b = source.broadcast(signed.clone());
		} catch (RuntimeException e) {
			return EthJournal.State.POSSIBLY_SENT;
		}
		if (b.outcome == EthChainSource.Broadcast.Outcome.NOT_SENT) {
			return EthJournal.State.NOT_SENT;
		}
		byte[] echo = b.echoedHash();
		if (b.outcome == EthChainSource.Broadcast.Outcome.ACCEPTED
				&& echo != null && Arrays.equals(echo, hash)) {
			return EthJournal.State.SENT;
		}
		return EthJournal.State.POSSIBLY_SENT;
	}

	public EthJournal poll() throws EthWalletException {
		return poll(null);
	}

	public EthJournal poll(@Nullable BigInteger head)
			throws EthWalletException {
		turn.enterCaller();
		try {
			synchronized (EthJournalStore.lockFor(walletId)) {
				requireOpen();
				open();
				try {
					EthJournal next = track(source, null, false);
					scan(source, null, next, head);
					return next;
				} finally {
					shut();
				}
			}
		} finally {
			turn.exit();
		}
	}

	public Pass<EthJournal> backgroundTrack() throws EthWalletException {
		turn.enterBackground();
		try {
			EthGiveWay way = way(true);
			return pass(track(way, way, true), way);
		} finally {
			turn.exit();
		}
	}

	public Pass<EthJournal> backgroundScan(@Nullable BigInteger head)
			throws EthWalletException {
		turn.enterBackground();
		try {
			requireOpen();
			EthJournal journal = usableJournal();
			EthGiveWay way = way(true);
			scan(way, way, journal, head);
			return pass(journal, way);
		} finally {
			turn.exit();
		}
	}

	private EthJournal track(EthChainSource src, @Nullable EthGiveWay way,
			boolean alone) throws EthWalletException {
		requireOpen();
		EthAhead ahead = null;
		EthJournal seen = null;
		if (together) {
			seen = usableJournal();
			if (!seen.watched().isEmpty()) {
				ahead = new EthAhead(src, runner);
				ahead.wantHead().wantFinalized().wantNonces(own,
						seen.unconsumedNonces());
				for (byte[] hash : EthPendingTracker.receiptsRead(seen)) {
					ahead.wantReceipt(hash);
				}
				ahead.ask();
			}
		}
		synchronized (EthJournalStore.lockFor(walletId)) {
			requireOpen();
			EthJournal journal = usableJournal();
			long now = clock.getAsLong();
			EthJournal next = journal;
			if (!journal.watched().isEmpty()) {
				EthChainSource asked = ahead != null && seen != null
						&& journal.sameAs(seen) ? ahead : src;
				try {
					next = EthPendingTracker.poll(journal, asked, own, now);
					if (way != null && way.gaveWay()) next = journal;
					else next = rebroadcastSigned(next, now, src);
				} catch (EthSourceException | RuntimeException e) {
					next = journal;
				}
			}
			if (!next.sameAs(journal)) {
				open();
				try {
					journals.writeDurably(walletId, next);
					if (alone) reconcile(next);
				} finally {
					shut();
				}
			}
			return next;
		}
	}

	private void reconcile(EthJournal next) {
		EthHistory history = journals.readHistory(walletId);
		if (history == null) return;
		if (history.startBlock == null && startBlock != null) {
			history = history.withStart(startBlock);
		}
		EthHistory before = history;
		history = withReadings(history);
		history = EthIncoming.reconcile(history, next, shownAssets(hidden));
		if (live.getAsBoolean() && !history.sameStored(before)) {
			journals.writeHistory(walletId, history);
		}
	}

	private void scan(EthChainSource src, @Nullable EthGiveWay way,
			EthJournal next, @Nullable BigInteger head) {
		Set<WalletBalanceCache.Asset> h = hidden;
		verifyTokens(h, src);
		long epoch;
		Set<EthTokens.Token> good;
		Set<EthTokens.Token> bad;
		Map<WalletBalanceCache.Asset, EthHistory.Reading> wanted;
		synchronized (state) {
			epoch = receiptEpoch;
			good = new LinkedHashSet<>(verified);
			bad = new LinkedHashSet<>(failed);
			wanted = new EnumMap<>(candidates);
		}
		List<EthTokens.Token> usable = new ArrayList<>();
		List<EthTokens.Token> skipped = new ArrayList<>(hiddenTokenList(h));
		List<EthTokens.Token> unanswered = new ArrayList<>();
		for (EthTokens.Token t : EthTokens.shown(h)) {
			if (good.contains(t)) usable.add(t);
			else if (bad.contains(t)) skipped.add(t);
			else unanswered.add(t);
		}
		EthChainSource base = together ? new EthAhead(src, runner) : src;
		EthChainSource reads = head == null ? base
				: new EthPinnedHead(base, head);
		EthHistory stored = journals.readHistory(walletId);
		if (stored == null) {
			synchronized (state) {
				recent = Collections.emptyList();
			}
			return;
		}
		EthHistory history = stored;
		if (history.startBlock == null && startBlock != null) {
			history = history.withStart(startBlock);
		}
		EthHistory before = history;
		boolean scanned = false;
		try {
			history = EthHistoryScanner.scan(history, next, reads, own, usable,
					skipped, unanswered);
			scanned = true;
		} catch (EthSourceException | RuntimeException ignored) {
		}
		history = withReadings(history);
		Set<WalletBalanceCache.Asset> settled =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		if (scanned) {
			history = settled(EthIncoming.withoutExplained(history), reads,
					usable, wanted, settled);
		}
		List<EthHistory.Entry> seen = Collections.unmodifiableList(
				EthHistoryScanner.recent(reads, own, usable));
		history = EthIncoming.reconcile(history, next, shownAssets(h));
		if (way != null && way.gaveWay()) return;
		synchronized (EthJournalStore.lockFor(walletId)) {
			if (closed) return;
			EthHistory now = journals.readHistory(walletId);
			EthJournalStore.Status status = journals.read(walletId);
			if (now == null || !status.usable()
					|| !status.journal.sameAs(next)
					|| !now.serialize().equals(stored.serialize())) {
				return;
			}
			open(status, now);
			try {
				if (live.getAsBoolean()
						&& (scanned || !history.sameStored(before))) {
					journals.writeHistory(walletId, history);
				}
				synchronized (state) {
					if (epoch == receiptEpoch) {
						recent = seen;
						candidates.keySet().removeAll(settled);
					}
				}
			} finally {
				shut();
			}
		}
	}

	private EthHistory settled(EthHistory history,
			EthChainSource reads, List<EthTokens.Token> usable,
			Map<WalletBalanceCache.Asset, EthHistory.Reading> wanted,
			Set<WalletBalanceCache.Asset> done) {
		BigInteger scanned = history.scannedTo;
		EthHistory out = history;
		BigInteger head = null;
		for (EthTokens.Token t : usable) {
			if (out.behind().containsKey(t.asset)) continue;
			EthHistory.Reading ref = out.refs().get(t.asset);
			EthHistory.Reading c = wanted.get(t.asset);
			boolean due = ref == null || out.flow(t.asset) == null
					|| (c != null && scanned != null
					&& scanned.compareTo(c.block) >= 0);
			if (!due) continue;
			try {
				if (head == null) head = reads.head();
				BigInteger safe = head.subtract(BigInteger.valueOf(
						EthPendingTracker.CONFIRMATIONS));
				if (safe.signum() < 0) return out;
				boolean near = scanned != null && safe.subtract(scanned)
						.compareTo(EthHistoryScanner.NEAR_HEAD) <= 0;
				if (!near && ref != null) continue;
				BigInteger at = near ? scanned : safe;
				BigInteger held = Abi.decodeUint256(reads.call(t.contract,
						Erc20Calls.balanceOf(own), at));
				out = out.settledRef(t.asset, at, held);
				done.add(t.asset);
			} catch (EthSourceException | EthDecodeException
					| RuntimeException e) {
				continue;
			}
		}
		return out;
	}

	private EthJournal rebroadcastSigned(EthJournal journal, long now,
			EthChainSource reads) throws EthSourceException {
		List<EthJournal.Record> signed = new ArrayList<>();
		for (EthJournal.Record r : journal.records()) {
			if (r.state == EthJournal.State.SIGNED) signed.add(r);
		}
		if (signed.isEmpty()) return journal;
		EthChainSource.Nonces nonces = reads.nonces(own,
				journal.unconsumedNonces());
		EthJournal j = journal;
		for (EthJournal.Record r : signed) {
			if (nonces.latestHigh.compareTo(r.nonce) > 0) continue;
			if (j.replacementRecorded(r)) continue;
			byte[] raw = r.raw();
			if (raw == null) continue;
			try {
				EthTx.Signed decoded = EthTx.decodeSigned(raw);
				byte[] hash = EthSelfCheck.verifySigned(raw, decoded.tx(), own);
				if (!Arrays.equals(hash, r.txHash)) continue;
				EthJournal.State state = broadcastState(raw, hash);
				j = j.put(state == EthJournal.State.NOT_SENT ? r
						: r.unmined(state, now));
			} catch (EthDecodeException | GeneralSecurityException e) {
				continue;
			} finally {
				Arrays.fill(raw, (byte) 0);
			}
		}
		return j;
	}

	public List<HistoryRow> history() {
		if (closed) return Collections.emptyList();
		Stored s = stored();
		if (s == null) return Collections.emptyList();
		EthJournalStore.Status status = s.status;
		EthJournal journal = status.journal;
		long now = clock.getAsLong();
		List<HistoryRow> pending = new ArrayList<>();
		List<HistoryRow> rows = new ArrayList<>();
		for (EthJournal.Record r : journal.records()) {
			WalletBalanceCache.Asset asset = r.asset == null
					? WalletBalanceCache.Asset.ETH : r.asset;
			HistoryRow row = new HistoryRow(HistoryRow.Direction.OUT, asset,
					r.amount, r.counterparty, r.txHash, r.state, r.outcome,
					r.block, null, EthPoisonGuard.Row.SHOWN,
					EthPendingTracker.isStuck(r, now),
					EthPendingTracker.offersReplacement(journal, r),
					r.createdAt, false, false, r.feePaid, r.feeCap, null, 0L)
					.as(r.kind);
			if (r.state.unmined()) pending.add(row);
			else rows.add(row);
		}
		EthHistory history = s.history;
		EthReceipts.Shown exact = new EthReceipts.Shown(history,
				s.memory.receipts);
		if (history != null) {
			addProvisional(rows, history, status.usable() ? journal : null,
					exact, s.memory.recent);
			for (EthHistory.Entry e : history.entries()) {
				EthTokens.Token token = EthTokens.forAsset(e.asset);
				HistoryRow.Direction d = e.kind == EthHistory.Kind.TOKEN_OUT_OTHER
						? HistoryRow.Direction.OUT_OTHER
						: HistoryRow.Direction.IN;
				if (e.kind == EthHistory.Kind.GAP) {
					rows.add(new HistoryRow(HistoryRow.Direction.GAP, e.asset,
							e.amount, null, null, null,
							EthJournal.Outcome.UNCLEAR, e.toBlock, e.fromBlock,
							EthPoisonGuard.Row.SHOWN, false, false, 0));
					continue;
				}
				BigInteger amount = e.amount;
				if (e.kind == EthHistory.Kind.ETH_IN && amount.signum() > 0) {
					amount = exact.rest(e.fromBlock, e.toBlock, amount);
					if (amount.signum() == 0) continue;
				}
				EthPoisonGuard.Row visibility = EthPoisonGuard.rowFor(
						d == HistoryRow.Direction.IN, token, amount);
				rows.add(new HistoryRow(d, e.asset, amount, e.counterparty,
						e.txHash(), null, EthJournal.Outcome.SUCCEEDED,
						e.toBlock, e.fromBlock, visibility, false, false, 0)
						.logged(e.logIndex));
			}
		}
		for (EthChainSource.Received r : s.memory.receipts) {
			if (EthReceipts.stored(history, r.txHash())) continue;
			rows.add(new HistoryRow(HistoryRow.Direction.IN,
					WalletBalanceCache.Asset.ETH, r.value, r.from, r.txHash(),
					null, EthJournal.Outcome.SUCCEEDED, r.block, r.block,
					EthPoisonGuard.Row.SHOWN, false, false, 0, true));
		}
		for (EthHistory.Entry e : s.memory.recent) {
			byte[] hash = e.txHash();
			if (hash != null && known(history, hash, e.logIndex)) continue;
			EthPoisonGuard.Row visibility = EthPoisonGuard.rowFor(true,
					EthTokens.forAsset(e.asset), e.amount);
			rows.add(new HistoryRow(HistoryRow.Direction.IN, e.asset, e.amount,
					e.counterparty, hash, null, EthJournal.Outcome.SUCCEEDED,
					e.toBlock, e.fromBlock, visibility, false, false, 0, true)
					.logged(e.logIndex));
		}
		Collections.sort(pending, (a, b) -> Long.compare(b.createdAt,
				a.createdAt));
		Map<Long, Long> times = journals.readBlockTimes(walletId);
		List<long[]> anchors = anchors(journal, history, times);
		Map<HistoryRow, BigInteger> places = new IdentityHashMap<>();
		for (HistoryRow r : rows) places.put(r, place(r, anchors));
		Collections.sort(rows, (a, b) -> {
			BigInteger x = places.get(a);
			BigInteger y = places.get(b);
			if (x == null || y == null) {
				if (x != null) return 1;
				if (y != null) return -1;
			} else {
				int c = y.compareTo(x);
				if (c != 0) return c;
			}
			int c = Long.compare(b.createdAt, a.createdAt);
			return c != 0 ? c : Long.compare(b.logIndex, a.logIndex);
		});
		BigInteger head = s.memory.head;
		List<HistoryRow> out = new ArrayList<>();
		for (HistoryRow r : pending) out.add(r.seen(head, 0L));
		for (HistoryRow r : rows) {
			Long at = r.block != null && r.block.bitLength() < 63
					? times.get(r.block.longValue()) : null;
			out.add(r.seen(head, at == null ? 0L : at));
		}
		if (closed) return Collections.emptyList();
		return Collections.unmodifiableList(out);
	}

	static final long BLOCK_MILLIS = 12_000L;

	private static List<long[]> anchors(EthJournal journal,
			@Nullable EthHistory history, Map<Long, Long> times) {
		List<long[]> out = new ArrayList<>();
		for (Map.Entry<Long, Long> e : times.entrySet()) {
			if (e.getKey() >= 0 && e.getValue() > 0) {
				out.add(new long[] {e.getKey(), e.getValue() * 1000L});
			}
		}
		if (history != null) {
			for (EthHistory.Reading r : history.last().values()) {
				if (r.at > 0 && r.block.bitLength() < 63) {
					out.add(new long[] {r.block.longValue(), r.at});
				}
			}
		}
		for (EthJournal.Record r : journal.records()) {
			if (r.block != null && r.block.bitLength() < 63
					&& r.createdAt > 0 && !r.state.unmined()) {
				out.add(new long[] {r.block.longValue(), r.createdAt});
			}
		}
		return out;
	}

	@Nullable
	private static BigInteger place(HistoryRow r, List<long[]> anchors) {
		if (r.block != null) return r.block;
		if (r.createdAt <= 0) return BigInteger.ZERO;
		long[] near = null;
		for (long[] a : anchors) {
			if (near == null || Math.abs(a[1] - r.createdAt)
					< Math.abs(near[1] - r.createdAt)) {
				near = a;
			}
		}
		if (near == null) return null;
		BigInteger at = BigInteger.valueOf(near[0]).add(BigInteger.valueOf(
				Math.floorDiv(r.createdAt - near[1], BLOCK_MILLIS)));
		return at.signum() < 0 ? BigInteger.ZERO : at;
	}

	static final long BLOCK_TIME_AHEAD_SECONDS = 2L * 3600L;

	public long blockTime(BigInteger block) throws EthSourceException {
		if (block.signum() < 0 || block.bitLength() > 62) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		long number = block.longValue();
		if (closed || !live.getAsBoolean()) {
			throw new EthSourceException(
					EthSourceException.Reason.UNREACHABLE);
		}
		Long known = journals.readBlockTimes(walletId).get(number);
		if (known != null) return known;
		long seconds = source.blockTime(block);
		if (seconds <= 0 || seconds > clock.getAsLong() / 1000L
				+ BLOCK_TIME_AHEAD_SECONDS) {
			throw new EthSourceException(EthSourceException.Reason.MALFORMED);
		}
		BigInteger head = shownHead;
		boolean settled = head != null && head.subtract(block).compareTo(
				BigInteger.valueOf(EthPendingTracker.CONFIRMATIONS)) >= 0;
		if (settled) {
			synchronized (EthJournalStore.lockFor(walletId)) {
				if (!closed && live.getAsBoolean()) {
					journals.rememberBlockTime(walletId, number, seconds);
				}
			}
		}
		return seconds;
	}

	private void addProvisional(List<HistoryRow> rows, EthHistory history,
			@Nullable EthJournal journal, EthReceipts.Shown exact,
			List<EthHistory.Entry> seen) {
		List<WalletBalanceCache.Asset> assets = new ArrayList<>();
		assets.add(WalletBalanceCache.Asset.ETH);
		assets.addAll(shownAssets(hidden));
		for (WalletBalanceCache.Asset a : assets) {
			for (EthHistory.Pending p : EthIncoming.visible(history, journal,
					a, seen)) {
				BigInteger amount = a == WalletBalanceCache.Asset.ETH
						? exact.rest(p.from, p.to, p.amount) : p.amount;
				if (amount.signum() == 0) continue;
				rows.add(new HistoryRow(HistoryRow.Direction.IN, a, amount,
						null, null, null, EthJournal.Outcome.SUCCEEDED, p.to,
						p.from, EthPoisonGuard.rowFor(true,
						EthTokens.forAsset(a), amount), false, false, 0,
						false, true));
			}
		}
	}

	private static boolean known(@Nullable EthHistory history, byte[] hash,
			long logIndex) {
		if (history == null) return false;
		for (EthHistory.Entry e : history.entries()) {
			byte[] h = e.txHash();
			if (h != null && e.logIndex == logIndex && Arrays.equals(h, hash)) {
				return true;
			}
		}
		return false;
	}

	public List<EthAddress> knownAddresses() {
		if (closed) return new ArrayList<>();
		Stored s = stored();
		if (s == null) return new ArrayList<>();
		return knownAddresses(s.status.journal, s.history);
	}

	private List<EthAddress> knownAddresses(EthJournal journal) {
		return knownAddresses(journal, journals.readHistory(walletId));
	}

	private List<EthAddress> knownAddresses(EthJournal journal,
			@Nullable EthHistory history) {
		Set<EthAddress> out = new LinkedHashSet<>();
		for (EthJournal.Record r : journal.records()) {
			if (r.kind != EthJournal.Kind.CANCEL) out.add(r.counterparty);
		}
		if (history != null) {
			for (EthHistory.Entry e : history.entries()) {
				if (e.counterparty != null) out.add(e.counterparty);
			}
		}
		out.remove(own);
		return new ArrayList<>(out);
	}

	private BigInteger nextNonce(EthJournal journal, EthChainSource asked)
			throws EthWalletException {
		try {
			EthChainSource.Nonces n = asked.nonces(own,
					journal.unconsumedNonces());
			boolean agreed = n.latestLow.equals(n.latestHigh)
					&& n.pendingLow.max(n.latestLow).equals(n.pending);
			if (!journal.hasUnmined()) {
				if (!agreed) {
					asked.noncesDiffered();
					throw fail(EthWalletException.Reason.SOURCES_DISAGREE);
				}
				return n.pending.max(journal.localFloor());
			}
			if (agreed && n.pending.equals(n.latestHigh)) {
				BigInteger gap = journal.openGap(n.pending, n.latestHigh);
				if (gap != null) return gap;
			}
			return n.pending.max(journal.localFloor());
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
	}

	private static EthChainSource.Fees fees(EthChainSource asked)
			throws EthWalletException {
		try {
			return asked.fees();
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
	}

	private static void checkFeeCaps(BigInteger tip, BigInteger maxFee)
			throws EthWalletException {
		if (tip.compareTo(EthSendPlan.TIP_CAP) > 0
				|| maxFee.compareTo(EthSendPlan.MAX_FEE_CAP) > 0) {
			throw fail(EthWalletException.Reason.FEE_TOO_HIGH);
		}
	}

	private BigInteger gasFor(EthChainSource asked, EthJournal.Kind kind,
			boolean contract, EthAddress to, BigInteger value, byte[] data)
			throws EthWalletException {
		BigInteger estimate;
		try {
			estimate = asked.simulate(own, to, value, data);
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
		if (kind == EthJournal.Kind.ETH_TRANSFER && !contract) {
			if (estimate.compareTo(EthSendPlan.GAS_PLAIN) > 0) {
				throw fail(EthWalletException.Reason.SOURCES_DISAGREE);
			}
			return EthSendPlan.GAS_PLAIN;
		}
		BigInteger[] qr = estimate.multiply(GAS_MARGIN_NUMERATOR)
				.divideAndRemainder(GAS_MARGIN_DENOMINATOR);
		BigInteger gas = qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
		gas = gas.max(EthSendPlan.GAS_PLAIN);
		if (gas.compareTo(EthSendPlan.gasCap(kind, contract)) > 0) {
			throw fail(EthWalletException.Reason.GAS_TOO_HIGH);
		}
		return gas;
	}

	private static final class Funds {

		final BigInteger eth;
		@Nullable
		final BigInteger held;

		Funds(BigInteger eth, @Nullable BigInteger held) {
			this.eth = eth;
			this.held = held;
		}
	}

	private static void requireFunds(Funds funds, BigInteger amount,
			BigInteger feeCap) throws EthWalletException {
		BigInteger held = funds.held;
		if (held == null) {
			if (funds.eth.compareTo(amount.add(feeCap)) < 0) {
				throw fail(EthWalletException.Reason.INSUFFICIENT_FUNDS);
			}
			return;
		}
		if (held.compareTo(amount) < 0 || funds.eth.compareTo(feeCap) < 0) {
			throw fail(EthWalletException.Reason.INSUFFICIENT_FUNDS);
		}
	}

	private Funds funds(EthChainSource asked, EthJournal journal,
			@Nullable EthTokens.Token token) throws EthWalletException {
		Map<BigInteger, BigInteger> ethOut = new HashMap<>();
		Map<BigInteger, BigInteger> tokenOut = new HashMap<>();
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.unmined()) continue;
			ethOut.merge(r.nonce, r.value.add(r.feeCap), BigInteger::max);
			if (token != null && r.asset == token.asset
					&& (r.kind == EthJournal.Kind.TOKEN_TRANSFER
					|| r.kind == EthJournal.Kind.ROUTER_DEPOSIT)) {
				tokenOut.merge(r.nonce, r.amount, BigInteger::max);
			}
		}
		BigInteger pendingEth = BigInteger.ZERO;
		for (BigInteger v : ethOut.values()) pendingEth = pendingEth.add(v);
		BigInteger pendingToken = BigInteger.ZERO;
		for (BigInteger v : tokenOut.values()) {
			pendingToken = pendingToken.add(v);
		}
		try {
			BigInteger head = asked.head();
			BigInteger eth = asked.balance(own, head).subtract(pendingEth);
			if (token == null) return new Funds(eth, null);
			BigInteger held = Abi.decodeUint256(asked.call(token.contract,
					Erc20Calls.balanceOf(own), head)).subtract(pendingToken);
			return new Funds(eth, held);
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		} catch (EthDecodeException e) {
			throw fail(EthWalletException.Reason.SOURCES_UNAVAILABLE);
		}
	}

	static boolean highFeeRatio(@Nullable EthTokens.Token token,
			BigInteger amount, BigInteger feeCap,
			@Nullable EthPrice.Rates rates, String currency) {
		BigInteger hundred = BigInteger.valueOf(100);
		BigInteger percent = BigInteger.valueOf(FEE_RATIO_PERCENT);
		if (token == null) {
			return feeCap.multiply(hundred).compareTo(amount.multiply(percent))
					> 0;
		}
		if (rates == null) return true;
		BigDecimal feeFiat = rates.fiatValue(WalletBalanceCache.Asset.ETH,
				feeCap, currency);
		BigDecimal amountFiat = rates.fiatValue(token.asset, amount, currency);
		if (feeFiat == null || amountFiat == null) return true;
		return feeFiat.multiply(new BigDecimal(hundred)).compareTo(
				amountFiat.multiply(new BigDecimal(percent))) > 0;
	}

	private void requireMainnet() throws EthWalletException {
		requireMainnet(source);
	}

	private static void requireMainnet(EthChainSource asked)
			throws EthWalletException {
		BigInteger id;
		try {
			id = asked.chainId();
		} catch (EthSourceException e) {
			throw sourceFailure(e);
		}
		if (!id.equals(BigInteger.valueOf(EthTx.MAINNET_CHAIN_ID))) {
			throw fail(EthWalletException.Reason.WRONG_CHAIN);
		}
	}

	private EthJournal usableJournal() throws EthWalletException {
		EthJournalStore.Status status = journals.read(walletId);
		if (!status.usable()) {
			throw fail(EthWalletException.Reason.JOURNAL_UNREADABLE);
		}
		return status.journal;
	}

	private static String newBundleId() {
		byte[] b = new byte[8];
		new SecureRandom().nextBytes(b);
		return Hex.toHexString(b);
	}

	static EthWalletException sourceFailure(EthSourceException e) {
		switch (e.reason()) {
			case WRONG_CHAIN:
				return fail(EthWalletException.Reason.WRONG_CHAIN);
			case DISAGREE:
				return fail(EthWalletException.Reason.SOURCES_DISAGREE);
			case REVERTED:
				return fail(EthWalletException.Reason.WOULD_FAIL);
			default:
				return fail(EthWalletException.Reason.SOURCES_UNAVAILABLE);
		}
	}

	private static EthWalletException fail(EthWalletException.Reason r) {
		return new EthWalletException(r);
	}
}
