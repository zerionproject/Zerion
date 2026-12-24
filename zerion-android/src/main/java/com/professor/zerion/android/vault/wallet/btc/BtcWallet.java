package com.professor.zerion.android.vault.wallet.btc;

import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.TransactionOutPoint;
import org.bitcoinj.core.TransactionOutput;
import org.bitcoinj.core.Utils;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.script.Script;
import org.briarproject.nullsafety.NotNullByDefault;

import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyEngine;
import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMeta;
import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyStore;

import javax.annotation.Nullable;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@NotNullByDefault
public class BtcWallet {
	public static final String ERR_FROZEN_COIN =
			"A frozen coin cannot be spent";
	public static final String ERR_COIN_GONE =
			"A selected coin is no longer available";
	public static final String ERR_INVALID_ADDRESS =
			"Not a valid Bitcoin address";
	public static final String ERR_AMOUNT_RANGE =
			"Amount out of range";
	public static final String ERR_NO_COINS =
			"No spendable coins";
	public static final String ERR_BALANCE_AFTER_FEE =
			"Balance is too low to send after the fee";
	public static final String ERR_DUST =
			"Amount is below the dust limit";
	public static final String ERR_INSUFFICIENT =
			"Insufficient balance for amount plus fee";
	public static final String ERR_FEE_TOO_LOW =
			"Fee below the relay minimum";
	public static final String ERR_ORACLE_UNREACHABLE =
			"Could not reach the oracle over Tor";
	public static final String ERR_SP_SELF_CHECK =
			"Silent Payments self-check failed";
	public static final String ERR_SP_NONE =
			"No unspent silent payments found";
	public static final String ERR_AMOUNT_AFTER_FEE =
			"Amount is too low to send after the fee";
	public static final String ERR_PLAN_CHANGED =
			"The transaction changed; review again";
	public static final String ERR_PENDING_UNREADABLE =
			"The payment records could not be read";
	public static final String ERR_NOT_RECORDED =
			"The payment could not be recorded; nothing was sent";
	public static final String ERR_WALLET_CLOSED =
			"The wallet was closed";
	public static final String ERR_SWAP_FEE_RATE =
			"The fee rate is below what the swap needs";

	public static final int GAP_LIMIT = 20;
	static final int MAX_CHAIN_INDEX = 2000;
	static final int MAX_USE_PROOF_TRIES = 4;
	static final int MAX_SCAN_ITEMS = 50_000;
	static final int MAX_TX_CACHE = 512;
	static final int MAX_CACHED_TX_BYTES = 64 * 1024;
	static final int MAX_HISTORY_TXS = 1000;
	static final long MAX_HISTORY_BYTES = 8L * 1024 * 1024;

	private volatile int minReceiveProbe = -1;
	private volatile int minChangeProbe = -1;

	public void setMinReceiveProbe(int index) {
		if (index > minReceiveProbe) minReceiveProbe = index;
	}

	public void setMinChangeProbe(int index) {
		if (index > minChangeProbe) minChangeProbe = index;
	}

	public int minChangeProbe() {
		return minChangeProbe;
	}

	public String walletId() {
		return isolationTag;
	}

	public static int nextUnusedAtOrAbove(Set<Integer> used, int shown) {
		int i = Math.max(shown, 0);
		while (used.contains(i)) i++;
		return i;
	}

	public int lastReceiveUsedIndex() {
		return lastReceiveUsed;
	}
	private static final long DUST = 294L;
	static final double MIN_FEE_RATE = 2.0;
	static final double MAX_FEE_RATE = 100.0;
	public static final int HIGH_FEE_PERCENT = 20;
	private static final long PENDING_GRACE_MS = 30L * 60L * 1000L;
	private static final int PENDING_FAIL_MISSES = 3;
	static final long MISS_INTERVAL_MS = 10L * 60L * 1000L;
	static final long SINGLE_HOST_WAIT_MS = 24L * 60L * 60L * 1000L;
	static final long ELSEWHERE_INTERVAL_MS = 10L * 60L * 1000L;
	public static final long STOP_WAITING_AFTER_MS = 60L * 60L * 1000L;
	static final int SETTLE_DEPTH = 6;
	static final int DEPOSIT_SETTLE_DEPTH = 2;
	public static final String ERR_CANNOT_STOP_WAITING =
			"This payment cannot be released";
	public static final String ERR_CHECK_LATER =
			"This payment cannot be checked now";
	public static final int STOP_RELEASED = 0;
	public static final int STOP_ALREADY_FREE = 1;
	public static final int STOP_RESOLVED = 2;

	interface Clock {
		long now();
	}

	private volatile Clock clock = System::currentTimeMillis;

	void setClock(Clock c) {
		clock = c;
	}

	private final Map<String, Long> lastElsewhere =
			new java.util.concurrent.ConcurrentHashMap<>();

	public static final class PaymentRefusedException extends IOException {
		public final boolean feeTooLow;

		PaymentRefusedException(boolean feeTooLow, Throwable cause) {
			super("payment refused", cause);
			this.feeTooLow = feeTooLow;
		}
	}

	static final long PROOF_MAX_AGE_MS = 10L * 60L * 1000L;

	private volatile Set<String> lastUnspent = new java.util.HashSet<>();
	private volatile long lastUnspentAt = 0L;
	private volatile String lastUnspentHost = "";
	private static final int POLL_LOOKAHEAD = 3;

	public static final class OwnedUtxo {
		public final String txHash;
		public final int txPos;
		public final long value;
		final DeterministicKey key;
		public final String address;
		public final com.professor.zerion.android.vault.wallet.btc.privacy
				.UtxoOrigin origin;

		OwnedUtxo(String txHash, int txPos, long value, DeterministicKey key,
				String address, com.professor.zerion.android.vault.wallet.btc
						.privacy.UtxoOrigin origin) {
			this.txHash = txHash;
			this.txPos = txPos;
			this.value = value;
			this.key = key;
			this.address = address;
			this.origin = origin;
		}
	}

	public static final class ScanResult {
		public final long balanceSat;
		public final String receiveAddress;
		public final int receiveIndex;
		public final String changeAddress;
		public final int changeIndex;
		public final List<ElectrumClient.HistItem> history;
		public final List<OwnedUtxo> utxos;
		public final Set<String> ownedAddresses;
		public final Set<Integer> usedReceiveIndexes;
		public final long heldSat;
		public final int tipHeight;

		ScanResult(long balanceSat, String receiveAddress, int receiveIndex,
				String changeAddress, int changeIndex,
				List<ElectrumClient.HistItem> history, List<OwnedUtxo> utxos,
				Set<String> ownedAddresses, Set<Integer> usedReceiveIndexes) {
			this(balanceSat, receiveAddress, receiveIndex, changeAddress,
					changeIndex, history, utxos, ownedAddresses,
					usedReceiveIndexes, 0);
		}

		ScanResult(long balanceSat, String receiveAddress, int receiveIndex,
				String changeAddress, int changeIndex,
				List<ElectrumClient.HistItem> history, List<OwnedUtxo> utxos,
				Set<String> ownedAddresses, Set<Integer> usedReceiveIndexes,
				long heldSat) {
			this(balanceSat, receiveAddress, receiveIndex, changeAddress,
					changeIndex, history, utxos, ownedAddresses,
					usedReceiveIndexes, heldSat, 0);
		}

		ScanResult(long balanceSat, String receiveAddress, int receiveIndex,
				String changeAddress, int changeIndex,
				List<ElectrumClient.HistItem> history, List<OwnedUtxo> utxos,
				Set<String> ownedAddresses, Set<Integer> usedReceiveIndexes,
				long heldSat, int tipHeight) {
			this.balanceSat = balanceSat;
			this.receiveAddress = receiveAddress;
			this.receiveIndex = receiveIndex;
			this.changeAddress = changeAddress;
			this.changeIndex = changeIndex;
			this.history = history;
			this.utxos = utxos;
			this.ownedAddresses = ownedAddresses;
			this.usedReceiveIndexes = usedReceiveIndexes;
			this.heldSat = heldSat;
			this.tipHeight = Math.max(0, tipHeight);
		}

		public String historyKey() {
			java.util.TreeSet<String> rows = new java.util.TreeSet<>();
			for (ElectrumClient.HistItem h : history) {
				rows.add(h.txHash + ':' + Math.max(0, h.height));
			}
			StringBuilder sb = new StringBuilder();
			for (String row : rows) sb.append(row).append(';');
			return sb.toString();
		}
	}

	public static final String STATE_BROADCASTING = "broadcasting";
	public static final String STATE_POSSIBLY_SENT = "possibly_sent";
	public static final String STATE_PENDING = "pending";
	public static final String STATE_CONFIRMED = "confirmed";
	public static final String STATE_FAILED = "failed";
	public static final long FEE_UNKNOWN = -1L;
	static final int MAX_SHOWN_ADDRESSES = 8;

	public static final class TxSummary {
		public final String txid;
		public final int height;
		public final long netSat;
		public final int confirmations;
		public final boolean netKnown;
		public final String state;
		public final long waitingSince;
		public final boolean releasable;
		public final long feeSat;
		public final List<String> addresses;
		public final long createdAt;
		public final long paidSat;
		public final boolean holdsCoins;

		TxSummary(String txid, int height, long netSat, int confirmations,
				boolean netKnown, String state) {
			this(txid, height, netSat, confirmations, netKnown, state, 0L,
					false);
		}

		TxSummary(String txid, int height, long netSat, int confirmations,
				boolean netKnown, String state, long waitingSince,
				boolean releasable) {
			this(txid, height, netSat, confirmations, netKnown, state,
					waitingSince, releasable, FEE_UNKNOWN,
					java.util.Collections.emptyList(), 0L);
		}

		TxSummary(String txid, int height, long netSat, int confirmations,
				boolean netKnown, String state, long waitingSince,
				boolean releasable, long feeSat, List<String> addresses,
				long createdAt) {
			this(txid, height, netSat, confirmations, netKnown, state,
					waitingSince, releasable, feeSat, addresses, createdAt,
					-1L, false);
		}

		TxSummary(String txid, int height, long netSat, int confirmations,
				boolean netKnown, String state, long waitingSince,
				boolean releasable, long feeSat, List<String> addresses,
				long createdAt, long paidSat, boolean holdsCoins) {
			this.txid = txid;
			this.height = height;
			this.netSat = netSat;
			this.confirmations = confirmations;
			this.netKnown = netKnown;
			this.state = state;
			this.waitingSince = waitingSince;
			this.releasable = releasable;
			this.feeSat = feeSat < 0 ? FEE_UNKNOWN : feeSat;
			this.addresses = java.util.Collections.unmodifiableList(
					new ArrayList<>(addresses));
			this.createdAt = Math.max(0L, createdAt);
			this.paidSat = paidSat < 0 ? -1L : paidSat;
			this.holdsCoins = holdsCoins;
		}

		TxSummary withRecorded(TxSummary own) {
			boolean recorded = !feeKnown() && own.recordedFor(netSat);
			return new TxSummary(txid, height, netSat, confirmations, netKnown,
					state, waitingSince, releasable,
					recorded ? own.feeSat : feeSat,
					addresses.isEmpty() ? own.addresses : addresses,
					createdAt > 0 ? createdAt : own.createdAt,
					recorded ? own.paidSat : paidSat,
					holdsCoins || own.holdsCoins);
		}

		boolean recordedFor(long net) {
			return paidSat >= 0 && feeSat >= 0 && net < 0
					&& paidSat <= -net && feeSat == -net - paidSat;
		}

		public boolean amountIncludesFee() {
			return outgoing() && !feeKnown();
		}

		public boolean feeKnown() {
			return feeSat >= 0;
		}

		public boolean outgoing() {
			return netKnown && netSat < 0;
		}

		public long amountSat() {
			long net = Math.abs(netSat);
			if (!outgoing() || !feeKnown() || feeSat > net) return net;
			return net - feeSat;
		}

		public boolean canStopWaiting(long now) {
			return releasable && waitingSince > 0 && now >= waitingSince
					&& now - waitingSince >= STOP_WAITING_AFTER_MS;
		}

		public boolean isPending() {
			return height <= 0;
		}
	}

	private final BtcKeys.Account keys;
	private final Object planOwner = new Object();
	private final int account;
	private final int socksPort;
	private volatile ElectrumEndpoint scanEndpoint;
	private volatile ElectrumEndpoint broadcastEndpoint;
	private final String isolationTag;
	private final ElectrumRpc.Factory electrumFactory;
	private final SilentPaymentScanner.Fetcher spFetcher;
	private final Map<String, Transaction> txCache =
			java.util.Collections.synchronizedMap(
					new LinkedHashMap<String, Transaction>(64, 0.75f, true) {
				@Override
				protected boolean removeEldestEntry(
						Map.Entry<String, Transaction> eldest) {
					return size() > MAX_TX_CACHE;
				}
			});
	@Nullable
	private volatile ScanResult lastScan;
	private PendingLog pendingLog = PendingLog.NONE;
	private volatile int lastReceiveUsed = -1;
	private volatile int lastChangeUsed = -1;
	private volatile List<ElectrumEndpoint> scanFallbacks =
			new ArrayList<>();
	private volatile List<ElectrumEndpoint> broadcastFallbacks =
			new ArrayList<>();
	private PrivacyStore privacyStore = PrivacyStore.NONE;
	private final FeeGuard feeGuard = new FeeGuard();
	static final long SECOND_OPINION_CACHE_MS = 5L * 60 * 1000;
	static final long SECOND_OPINION_DEADLINE_MS = 8_000L;
	long secondOpinionDeadlineMs = SECOND_OPINION_DEADLINE_MS;
	private FeeGuard.Clock feeClock = System::currentTimeMillis;
	@Nullable
	private volatile ElectrumEndpoint feeCheckEndpoint;
	private final Map<Integer, double[]> secondOpinionCache =
			new java.util.concurrent.ConcurrentHashMap<>();
	private PrivacyEngine.Policy privacyPolicy = PrivacyEngine.Policy.STANDARD;
	private volatile boolean silentPaymentsEnabled = false;

	public void setPendingLog(PendingLog log) {
		this.pendingLog = log;
	}

	public void setSilentPaymentsEnabled(boolean enabled) {
		this.silentPaymentsEnabled = enabled;
	}

	public boolean isSilentPaymentsEnabled() {
		return silentPaymentsEnabled;
	}

	public void setPrivacyStore(PrivacyStore store) {
		this.privacyStore = store;
	}

	public void setPrivacyPolicy(PrivacyEngine.Policy policy) {
		this.privacyPolicy = policy;
	}

	public void setFallback(@Nullable ElectrumEndpoint scanFb,
			@Nullable ElectrumEndpoint broadcastFb) {
		List<ElectrumEndpoint> s = new ArrayList<>();
		if (scanFb != null) {
			s.add(scanFb);
		}
		List<ElectrumEndpoint> b = new ArrayList<>();
		if (broadcastFb != null) {
			b.add(broadcastFb);
		}
		setFallbacks(s, b);
	}

	private final java.util.concurrent.atomic.AtomicLong endpointsGeneration =
			new java.util.concurrent.atomic.AtomicLong();

	public void setFallbacks(List<ElectrumEndpoint> scanFbs,
			List<ElectrumEndpoint> broadcastFbs) {
		this.scanFallbacks = new ArrayList<>(scanFbs);
		this.broadcastFallbacks = new ArrayList<>(broadcastFbs);
		endpointsGeneration.incrementAndGet();
	}

	public String network() {
		return BtcNodeRouting.networkOf(scanEndpoint, broadcastEndpoint);
	}

	public void updateEndpoints(ElectrumEndpoint scan,
			ElectrumEndpoint broadcast, List<ElectrumEndpoint> scanFbs,
			List<ElectrumEndpoint> broadcastFbs) {
		this.scanEndpoint = scan;
		this.broadcastEndpoint = broadcast;
		endpointsGeneration.incrementAndGet();
		setFallbacks(scanFbs, broadcastFbs);
		setFeeCheckEndpoint(broadcast);
		invalidateCachedScan();
	}

	private ElectrumRpc openScan() throws IOException {
		return openWithFallback(scanEndpoint, scanFallbacks, isolationTag);
	}

	private ElectrumRpc openWithFallback(ElectrumEndpoint primary,
			List<ElectrumEndpoint> fallbacks, String tag) throws IOException {
		return openWithFallback(primary, fallbacks, tag,
				new ElectrumEndpoint[1]);
	}

	private ElectrumRpc openWithFallback(ElectrumEndpoint primary,
			List<ElectrumEndpoint> fallbacks, String tag,
			ElectrumEndpoint[] used) throws IOException {
		IOException last;
		try {
			ElectrumRpc c = electrumFactory.open(primary, socksPort, tag);
			used[0] = primary;
			return c;
		} catch (IOException e) {
			last = e;
		}
		for (ElectrumEndpoint fb : fallbacks) {
			if (fb == null || fb.equals(primary)) {
				continue;
			}
			try {
				ElectrumRpc c = electrumFactory.open(fb, socksPort, tag);
				used[0] = fb;
				return c;
			} catch (IOException e) {
				last = e;
			}
		}
		throw last;
	}

	public BtcWallet(char[] mnemonic, int account, int socksPort, String host,
			int port, String isolationTag) {
		this(mnemonic, account, socksPort,
				ElectrumEndpoint.parse(host + ":" + port),
				ElectrumEndpoint.parse(host + ":" + port), isolationTag);
	}

	public BtcWallet(char[] mnemonic, int account, int socksPort,
			ElectrumEndpoint scanEndpoint, ElectrumEndpoint broadcastEndpoint,
			String isolationTag) {
		this(mnemonic, account, socksPort, scanEndpoint, broadcastEndpoint,
				isolationTag, ElectrumClient::new,
				(url, tag) -> TorHttp.get(url, socksPort, tag));
	}

	BtcWallet(char[] mnemonic, int account, int socksPort, String host,
			int port, String isolationTag, ElectrumRpc.Factory electrumFactory,
			SilentPaymentScanner.Fetcher spFetcher) {
		this(mnemonic, account, socksPort,
				ElectrumEndpoint.parse(host + ":" + port),
				ElectrumEndpoint.parse(host + ":" + port), isolationTag,
				electrumFactory, spFetcher);
	}

	BtcWallet(char[] mnemonic, int account, int socksPort,
			ElectrumEndpoint scanEndpoint, ElectrumEndpoint broadcastEndpoint,
			String isolationTag, ElectrumRpc.Factory electrumFactory,
			SilentPaymentScanner.Fetcher spFetcher) {
		this.keys = deriveAccount(mnemonic, account);
		this.account = account;
		this.socksPort = socksPort;
		this.scanEndpoint = scanEndpoint;
		this.broadcastEndpoint = broadcastEndpoint;
		this.isolationTag = isolationTag;
		this.electrumFactory = electrumFactory;
		this.spFetcher = spFetcher;
		setFeeCheckEndpoint(broadcastEndpoint);
	}

	private static BtcKeys.Account deriveAccount(char[] mnemonic, int account) {
		try {
			return BtcKeys.Account.fromMnemonic(mnemonic, account);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	public int account() {
		return account;
	}

	public String firstReceiveAddress() {
		return keys.address(0);
	}

	public String receiveAddressAt(int index) {
		return keys.address(index);
	}

	private final Object closeLock = new Object();
	private boolean closed = false;

	public void close() {
		synchronized (closeLock) {
			closed = true;
			keys.close();
		}
		txCache.clear();
		knownOutputs = new HashMap<>();
		knownOwned = new java.util.HashSet<>();
		invalidateCachedScan();
	}

	public boolean isClosed() {
		synchronized (closeLock) {
			return closed || keys.isClosed();
		}
	}

	private void requireOpen() throws IOException {
		if (isClosed()) throw new IOException(ERR_PLAN_CHANGED);
	}

	private void requireOpenForScan() throws IOException {
		if (isClosed()) throw new IOException(ERR_WALLET_CLOSED);
	}

	public ScanResult scan() throws IOException {
		return scanAndConfirm(-1, -1);
	}

	public ScanResult scanLight() throws IOException {
		if (lastReceiveUsed < 0) {
			return scan();
		}
		return scanAndConfirm(Math.max(lastReceiveUsed + POLL_LOOKAHEAD,
				minReceiveProbe), Math.max(lastChangeUsed + POLL_LOOKAHEAD,
				minChangeProbe));
	}

	private ScanResult scanAndConfirm(int receiveBound, int changeBound)
			throws IOException {
		List<PendingTx> later = new ArrayList<>();
		String[] scanHost = {""};
		ScanResult result = doScan(receiveBound, changeBound, later, scanHost);
		if (!later.isEmpty()) confirmElsewhere(later, scanHost[0]);
		return result;
	}

	private void confirmElsewhere(List<PendingTx> later, String scanHost) {
		boolean released = false;
		for (PendingTx p : later) {
			if (isClosed()) return;
			lastElsewhere.put(p.id, clock.now());
			Boolean seen = confirmOnAnotherServer(p.txid, scanHost);
			if (seen == null) continue;
			synchronized (this) {
				PendingTx fresh = null;
				for (PendingTx q : pendingLog.all()) {
					if (q.id.equals(p.id)) fresh = q;
				}
				if (fresh == null || !fresh.state.equals(p.state)
						|| fresh.misses != p.misses
						|| (!seen && isDeposit(fresh))) {
					continue;
				}
				if (seen) {
					safePut(fresh.withoutMisses().withState(PendingTx.SENT));
				} else {
					safePut(fresh.withState(PendingTx.FAILED));
					released = true;
				}
			}
		}
		if (released) invalidateCachedScan();
	}

	private boolean hasOtherHost(String scanHost) {
		String own = scanHost.toLowerCase(java.util.Locale.ROOT);
		for (ElectrumEndpoint ep : otherCandidates()) {
			if (ep != null && !ep.host.toLowerCase(java.util.Locale.ROOT)
					.equals(own)) {
				return true;
			}
		}
		return false;
	}

	private List<ElectrumEndpoint> otherCandidates() {
		List<ElectrumEndpoint> candidates = new ArrayList<>();
		candidates.add(broadcastEndpoint);
		candidates.addAll(broadcastFallbacks);
		candidates.add(scanEndpoint);
		candidates.addAll(scanFallbacks);
		return candidates;
	}

	public int stopWaiting(String txid) throws IOException {
		PendingTx p = null;
		String proofKey;
		long endpointsThen;
		List<String> mustAsk = new ArrayList<>();
		synchronized (this) {
			requireOpen();
			long now = clock.now();
			boolean free = false;
			boolean resolved = false;
			for (PendingTx q : readPending()) {
				if (!q.txid.equalsIgnoreCase(txid)) continue;
				if (q.isUnconfirmed()) {
					p = q;
				} else if (PendingTx.FAILED.equals(q.state)) {
					free = true;
				} else if (PendingTx.SETTLED.equals(q.state)) {
					resolved = true;
				}
			}
			if (p == null) {
				if (free) return STOP_ALREADY_FREE;
				if (resolved) return STOP_RESOLVED;
				throw new IOException(ERR_CANNOT_STOP_WAITING);
			}
			if (p.firstSeenAt <= 0 || now < p.firstSeenAt
					|| now - p.firstSeenAt < STOP_WAITING_AFTER_MS
					|| !provesUnspent(p, now)) {
				throw new IOException(ERR_CANNOT_STOP_WAITING);
			}
			proofKey = lastUnspentHost;
			endpointsThen = endpointsGeneration.get();
			String accepting = acceptingKey(p);
			Set<String> configured = configuredKeys();
			if (accepting.isEmpty()) {
				mustAsk.addAll(configured);
			} else if (!configured.contains(accepting)) {
				if (configured.isEmpty()) {
					throw new IOException(ERR_CHECK_LATER);
				}
				mustAsk.addAll(configured);
			} else if (!accepting.equals(proofKey)) {
				mustAsk.add(accepting);
			}
		}
		boolean unreachable = false;
		for (String key : mustAsk) {
			requireOpen();
			Boolean seen = askKey(key, p.txid);
			if (Boolean.TRUE.equals(seen)) return STOP_RESOLVED;
			if (seen == null) unreachable = true;
		}
		if (unreachable) throw new IOException(ERR_CHECK_LATER);
		synchronized (this) {
			requireOpen();
			PendingTx fresh = null;
			for (PendingTx q : readPending()) {
				if (q.id.equals(p.id)) fresh = q;
			}
			if (fresh == null) throw new IOException(ERR_CHECK_LATER);
			if (PendingTx.FAILED.equals(fresh.state)) return STOP_ALREADY_FREE;
			if (PendingTx.SETTLED.equals(fresh.state)) return STOP_RESOLVED;
			if (!fresh.state.equals(p.state) || fresh.misses != p.misses
					|| fresh.abandoned != p.abandoned
					|| !fresh.broadcastHost.equals(p.broadcastHost)) {
				if (PendingTx.SENT.equals(fresh.state)
						&& !PendingTx.SENT.equals(p.state)) {
					return STOP_RESOLVED;
				}
				throw new IOException(ERR_CHECK_LATER);
			}
			long now = clock.now();
			if (endpointsGeneration.get() != endpointsThen
					|| fresh.firstSeenAt <= 0 || now < fresh.firstSeenAt
					|| now - fresh.firstSeenAt < STOP_WAITING_AFTER_MS
					|| !proofKey.equals(lastUnspentHost)
					|| !provesUnspent(fresh, now)) {
				throw new IOException(ERR_CHECK_LATER);
			}
			try {
				pendingLog.put(fresh.abandon());
			} catch (Throwable notSaved) {
				throw new IOException(ERR_NOT_RECORDED, notSaved);
			}
		}
		invalidateCachedScan();
		return STOP_RELEASED;
	}

	private List<PendingTx> readPending() throws IOException {
		try {
			return pendingLog.allOrThrow();
		} catch (Exception unreadable) {
			throw new IOException(ERR_PENDING_UNREADABLE, unreadable);
		}
	}

	private boolean provesUnspent(PendingTx p, long now) {
		long provedAt = lastUnspentAt;
		return provedAt > 0 && now >= provedAt
				&& now - provedAt <= PROOF_MAX_AGE_MS
				&& !lastUnspentHost.isEmpty()
				&& lastUnspent.containsAll(p.outpoints);
	}

	static String keyOf(ElectrumEndpoint ep) {
		String h = bareHost(ep.host);
		return (h.indexOf(':') >= 0 ? "[" + h + "]" : h) + ":" + ep.port;
	}

	static String bareHost(String host) {
		String h = host.trim().toLowerCase(java.util.Locale.ROOT);
		if (h.length() >= 2 && h.startsWith("[") && h.endsWith("]")) {
			h = h.substring(1, h.length() - 1);
		}
		return h;
	}

	static String[] splitStoredHost(String stored) {
		String s = stored.trim().toLowerCase(java.util.Locale.ROOT);
		if (s.startsWith("[")) {
			int close = s.indexOf(']');
			if (close < 2) return new String[]{"", ""};
			String name = s.substring(1, close);
			String rest = s.substring(close + 1);
			if (rest.isEmpty()) return new String[]{name, ""};
			if (rest.startsWith(":") && isPort(rest.substring(1))) {
				return new String[]{name, rest.substring(1)};
			}
			return new String[]{"", ""};
		}
		int first = s.indexOf(':');
		int last = s.lastIndexOf(':');
		if (first > 0 && first == last && isPort(s.substring(last + 1))) {
			return new String[]{s.substring(0, last), s.substring(last + 1)};
		}
		return new String[]{s, ""};
	}

	private Set<String> configuredKeys() {
		Set<String> keys = new java.util.LinkedHashSet<>();
		for (ElectrumEndpoint ep : otherCandidates()) {
			if (ep != null) keys.add(keyOf(ep));
		}
		return keys;
	}

	private String acceptingKey(PendingTx p) {
		String[] stored = splitStoredHost(p.broadcastHost);
		String name = stored[0];
		if (name.isEmpty()) return "";
		if (!stored[1].isEmpty()) {
			return (name.indexOf(':') >= 0 ? "[" + name + "]" : name) + ":"
					+ Integer.parseInt(stored[1]);
		}
		Set<String> keys = new java.util.LinkedHashSet<>();
		for (ElectrumEndpoint ep : otherCandidates()) {
			if (ep != null && bareHost(ep.host).equals(name)) {
				keys.add(keyOf(ep));
			}
		}
		return keys.size() == 1 ? keys.iterator().next() : "";
	}

	private static boolean isPort(String s) {
		if (s.isEmpty() || s.length() > 5) return false;
		for (int i = 0; i < s.length(); i++) {
			if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
		}
		return true;
	}

	@Nullable
	private Boolean askKey(String key, String txid) {
		Set<String> tried = new java.util.HashSet<>();
		for (ElectrumEndpoint ep : otherCandidates()) {
			if (ep == null || !keyOf(ep).equals(key) || !tried.add(keyOf(ep)
					+ ep.direct)) {
				continue;
			}
			try (ElectrumRpc other = electrumFactory.open(ep, socksPort,
					TorIsolation.broadcast(isolationTag))) {
				other.getTransaction(txid);
				return Boolean.TRUE;
			} catch (ElectrumClient.TxNotFoundException e) {
				return Boolean.FALSE;
			} catch (IOException e) {
				continue;
			}
		}
		return null;
	}

	private final Object cacheLock = new Object();
	private long cacheGeneration = 0;

	private synchronized ScanResult doScan(int receiveBound, int changeBound,
			List<PendingTx> later, String[] scanHost) throws IOException {
		requireOpenForScan();
		long generation;
		synchronized (cacheLock) {
			generation = cacheGeneration;
		}
		ElectrumEndpoint[] scanUsed = new ElectrumEndpoint[1];
		try (ElectrumRpc c = openWithFallback(scanEndpoint, scanFallbacks,
				isolationTag, scanUsed)) {
			List<OwnedUtxo> utxos = new ArrayList<>();
			List<ElectrumClient.HistItem> history = new ArrayList<>();
			long[] balance = {0};

			Set<Integer> usedReceive = new java.util.HashSet<>();
			int[] r = probeChain(c, false, receiveBound, utxos, history,
					balance, usedReceive);
			int freshReceive = r[0];
			int receiveProbed = r[1];
			int[] ch = probeChain(c, true, changeBound, utxos, history,
					balance, null);
			Set<String> seenTx = new java.util.HashSet<>();
			List<ElectrumClient.HistItem> dedup = new ArrayList<>();
			for (ElectrumClient.HistItem h : history) {
				if (seenTx.add(h.txHash)) {
					dedup.add(h);
				}
			}
			history.clear();
			history.addAll(dedup);
			int freshChange = ch[0];
			int changeProbed = ch[1];

			if (receiveBound < 0) {
				lastReceiveUsed = r[2];
				lastChangeUsed = ch[2];
			}

			Set<String> owned = keys.ownedAddresses(receiveProbed, changeProbed);

			long total = balance[0];
			long[] silentHeld = {0};
			scanHost[0] = scanUsed[0] == null ? "" : scanUsed[0].host;
			Set<String> reserved = reconcilePending(c, utxos, history,
					scanHost[0], scanUsed[0] == null ? "" : keyOf(scanUsed[0]),
					silentHeld, later);
			long heldSat = silentHeld[0];
			if (!reserved.isEmpty()) {
				List<OwnedUtxo> spendable = new ArrayList<>();
				long available = 0;
				for (OwnedUtxo u : utxos) {
					if (reserved.contains(u.txHash + ":" + u.txPos)) {
						heldSat += u.value;
						continue;
					}
					spendable.add(u);
					available += u.value;
				}
				utxos = spendable;
				total = available;
			}

			int tipHeight = 0;
			try {
				tipHeight = c.blockHeight();
			} catch (IOException | RuntimeException unknown) {
				tipHeight = 0;
			}
			ScanResult result = new ScanResult(total,
					keys.address(freshReceive),
					freshReceive,
					keys.changeAddress(freshChange),
					freshChange, history, utxos, owned, usedReceive, heldSat,
					tipHeight);
			synchronized (cacheLock) {
				if (cacheGeneration == generation) lastScan = result;
			}
			return result;
		}
	}

	@Nullable
	public ScanResult cachedScan() {
		return lastScan;
	}

	public void invalidateCachedScan() {
		synchronized (cacheLock) {
			cacheGeneration++;
			lastScan = null;
		}
	}

	Set<String> heldOutpoints() throws IOException {
		List<PendingTx> all;
		try {
			all = pendingLog.allOrThrow();
		} catch (Exception unreadable) {
			throw new IOException(ERR_PENDING_UNREADABLE, unreadable);
		}
		Set<String> held = new java.util.HashSet<>();
		for (PendingTx p : all) {
			if (p.holdsCoins()) held.addAll(p.outpoints);
			if (p.isUnconfirmed() && isDeposit(p)) held.addAll(depositOutputs(p));
		}
		return held;
	}

	private ScanResult withoutHeld(ScanResult scan) throws IOException {
		Set<String> held = heldOutpoints();
		if (held.isEmpty()) return scan;
		List<OwnedUtxo> free = new ArrayList<>();
		long total = 0;
		long heldSat = scan.heldSat;
		for (OwnedUtxo u : scan.utxos) {
			if (held.contains(u.txHash + ":" + u.txPos)) {
				heldSat += u.value;
				continue;
			}
			free.add(u);
			total += u.value;
		}
		return new ScanResult(total, scan.receiveAddress, scan.receiveIndex,
				scan.changeAddress, scan.changeIndex, scan.history, free,
				scan.ownedAddresses, scan.usedReceiveIndexes, heldSat,
				scan.tipHeight);
	}

	private int[] probeChain(ElectrumRpc c, boolean change, int bound,
			List<OwnedUtxo> utxos, @Nullable List<ElectrumClient.HistItem> hist,
			long[] balance, @Nullable Set<Integer> usedOut) throws IOException {
		int fresh = -1;
		int probed = 0;
		int maxUsed = -1;
		int gap = 0;
		int floor = change ? minChangeProbe : minReceiveProbe;
		for (int i = 0; i < MAX_CHAIN_INDEX && (bound < 0
				? (gap < GAP_LIMIT || i <= floor)
				: i <= bound); i++) {
			probed = i + 1;
			String sh = change ? keys.changeScriptHash(i)
					: keys.scriptHash(i);
			List<ElectrumClient.HistItem> h = c.getHistory(sh);
			boolean used = !h.isEmpty()
					&& (i < floor || provenUsed(c, change, i, sh, h));
			if (!used) {
				if (fresh < 0 && (!change || i >= floor)) {
					fresh = i;
				}
				gap++;
			} else {
				gap = 0;
				maxUsed = i;
				if (usedOut != null) usedOut.add(i);
			}
			if (!h.isEmpty()) {
				if (hist != null) {
					if (hist.size() + h.size() > MAX_SCAN_ITEMS) {
						throw new IOException("Server returned too much history");
					}
					hist.addAll(h);
				}
				String addr = change
						? keys.changeAddress(i)
						: keys.address(i);
				DeterministicKey key = change ? keys.changeKey(i)
						: keys.receiveKey(i);
				com.professor.zerion.android.vault.wallet.btc.privacy.UtxoOrigin
						origin = change
						? com.professor.zerion.android.vault.wallet.btc.privacy
								.UtxoOrigin.CHANGE
						: com.professor.zerion.android.vault.wallet.btc.privacy
								.UtxoOrigin.RECEIVE;
				List<ElectrumClient.Utxo> unspent = c.listUnspent(sh);
				if (utxos.size() + unspent.size() > MAX_SCAN_ITEMS) {
					throw new IOException("Server returned too many outputs");
				}
				for (ElectrumClient.Utxo u : unspent) {
					utxos.add(new OwnedUtxo(u.txHash, u.txPos, u.value, key,
							addr, origin));
					balance[0] += u.value;
				}
			}
		}
		if (fresh < 0) {
			fresh = bound < 0 ? probed : bound + 1;
			if (change && fresh < floor) fresh = floor;
		}
		return new int[]{fresh, probed, maxUsed};
	}

	private final Set<Integer> provenReceive =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final Set<Integer> provenChange =
			java.util.concurrent.ConcurrentHashMap.newKeySet();

	private boolean provenUsed(ElectrumRpc c, boolean change, int index,
			String scriptHash, List<ElectrumClient.HistItem> history) {
		Set<Integer> proven = change ? provenChange : provenReceive;
		if (proven.contains(index)) return true;
		int tries = 0;
		for (ElectrumClient.HistItem h : history) {
			if (tries++ >= MAX_USE_PROOF_TRIES) break;
			String txid = h.txHash.toLowerCase(java.util.Locale.ROOT);
			try {
				Transaction t = fetchTx(c, txid);
				if (!t.getTxId().toString().equalsIgnoreCase(txid)) continue;
				for (TransactionOutput o : t.getOutputs()) {
					if (scriptHash.equals(BtcKeys.scriptHashOfBytes(
							o.getScriptBytes()))) {
						proven.add(index);
						return true;
					}
				}
			} catch (IOException | RuntimeException unproven) {
				continue;
			}
		}
		return false;
	}

	private Boolean confirmOnAnotherServer(String txid, String scanHost) {
		Set<String> asked = new java.util.HashSet<>();
		asked.add(scanHost.toLowerCase(java.util.Locale.ROOT));
		for (ElectrumEndpoint ep : otherCandidates()) {
			if (ep == null
					|| !asked.add(ep.host.toLowerCase(java.util.Locale.ROOT))) {
				continue;
			}
			try (ElectrumRpc other = electrumFactory.open(ep, socksPort,
					TorIsolation.broadcast(isolationTag))) {
				other.getTransaction(txid);
				return Boolean.TRUE;
			} catch (ElectrumClient.TxNotFoundException e) {
				return Boolean.FALSE;
			} catch (IOException e) {
				continue;
			}
		}
		return null;
	}

	@Nullable
	private static Boolean lookup(ElectrumRpc c, String txid) {
		try {
			c.getTransaction(txid);
			return Boolean.TRUE;
		} catch (ElectrumClient.TxNotFoundException e) {
			return Boolean.FALSE;
		} catch (IOException e) {
			return null;
		}
	}

	private PendingTx observed(PendingTx p, long now) {
		boolean back = now < p.firstSeenAt || (p.misses > 0
				&& (now < p.lastMissAt || p.firstMissAt <= 0
						|| p.firstMissAt > p.lastMissAt));
		if (p.firstSeenAt > 0 && !back) return p;
		PendingTx q = p.observedAt(now);
		safePut(q);
		return q;
	}

	private boolean onDefiniteMiss(PendingTx p, long now, String scanHost,
			List<PendingTx> later) {
		if (isDeposit(p)) return false;
		PendingTx cur = observed(p, now);
		if (cur.misses == 0 || now - cur.lastMissAt >= MISS_INTERVAL_MS) {
			cur = cur.withMiss(now);
			safePut(cur);
		}
		if (cur.misses < PENDING_FAIL_MISSES) return false;
		long span = cur.lastMissAt - cur.firstMissAt;
		long seen = now - cur.firstSeenAt;
		if (hasOtherHost(scanHost)) {
			if (span >= PENDING_GRACE_MS && seen >= PENDING_GRACE_MS) {
				Long last = lastElsewhere.get(cur.id);
				if (last == null || now < last
						|| now - last >= ELSEWHERE_INTERVAL_MS) {
					later.add(cur);
				}
			}
			return false;
		}
		if (span >= SINGLE_HOST_WAIT_MS && seen >= SINGLE_HOST_WAIT_MS) {
			safePut(cur.withState(PendingTx.FAILED));
			return true;
		}
		return false;
	}

	private void onSeen(PendingTx p) {
		if (!PendingTx.SENT.equals(p.state) || p.misses > 0) {
			safePut(p.withoutMisses().withState(PendingTx.SENT));
		}
	}

	private Set<String> reconcilePending(ElectrumRpc c, List<OwnedUtxo> live,
			List<ElectrumClient.HistItem> history, String scanHost,
			String scanKey, long[] silentHeld, List<PendingTx> later) {
		List<PendingTx> all = pendingLog.all();
		Set<String> reserved = new java.util.HashSet<>();
		if (all.isEmpty()) {
			return reserved;
		}
		Set<String> liveOutpoints = new java.util.HashSet<>();
		for (OwnedUtxo u : live) {
			liveOutpoints.add(u.txHash + ":" + u.txPos);
		}
		long now = clock.now();
		int[] tip = {-1};
		Set<String> unspentNow = new java.util.HashSet<>(liveOutpoints);
		for (PendingTx p : all) {
			if (p.holdsCoins()) p = observed(p, now);
			if (p.silent) {
				if (reconcileSilent(c, p, now, scanHost, later, tip,
						unspentNow)) {
					silentHeld[0] += Math.max(0, -p.netSat);
				}
				continue;
			}
			if (isDeposit(p)) {
				if (reconcileDeposit(c, p, liveOutpoints, history, tip)) {
					reserved.addAll(p.outpoints);
					reserved.addAll(depositOutputs(p));
				}
				continue;
			}
			if (PendingTx.FAILED.equals(p.state)) {
				continue;
			}
			boolean anyInputStillLive = false;
			for (String op : p.outpoints) {
				if (liveOutpoints.contains(op)) {
					anyInputStillLive = true;
					break;
				}
			}
			if (!anyInputStillLive) {
				if (!PendingTx.SETTLED.equals(p.state)) {
					safePut(p.withoutMisses().withState(PendingTx.SETTLED));
				}
				continue;
			}
			Boolean onChain = lookup(c, p.txid);
			if (Boolean.TRUE.equals(onChain)) {
				onSeen(p);
			} else if (Boolean.FALSE.equals(onChain)
					&& onDefiniteMiss(p, now, scanHost, later)) {
				continue;
			}
			reserved.addAll(p.outpoints);
		}
		lastUnspent = unspentNow;
		lastUnspentAt = now;
		lastUnspentHost = scanKey;
		return reserved;
	}

	private boolean reconcileDeposit(ElectrumRpc c, PendingTx p,
			Set<String> liveOutpoints, List<ElectrumClient.HistItem> history,
			int[] tip) {
		if (PendingTx.SETTLED.equals(p.state)) return false;
		Integer height = historyHeight(history, p.txid);
		if (height != null && height > 0) {
			if (deepEnough(c, tip, height)) {
				safePut(p.settledAt(height));
				return false;
			}
			if (PendingTx.FAILED.equals(p.state)) return false;
			onSeen(p);
			return true;
		}
		if (PendingTx.FAILED.equals(p.state)) return false;
		if (height != null) {
			onSeen(p);
			return true;
		}
		if (!liveOutpoints.containsAll(p.outpoints)
				&& conflictConfirmed(c, p, history, tip)) {
			safePut(p.withoutMisses().withState(PendingTx.FAILED));
			return false;
		}
		if (Boolean.TRUE.equals(lookup(c, p.txid))) onSeen(p);
		return true;
	}

	private boolean conflictConfirmed(ElectrumRpc c, PendingTx p,
			List<ElectrumClient.HistItem> history, int[] tip) {
		Set<String> inputs = new java.util.HashSet<>();
		Set<String> funding = new java.util.HashSet<>();
		for (String op : p.outpoints) {
			inputs.add(op.toLowerCase(java.util.Locale.ROOT));
			int colon = op.lastIndexOf(':');
			funding.add((colon < 0 ? op : op.substring(0, colon))
					.toLowerCase(java.util.Locale.ROOT));
		}
		String own = p.txid.toLowerCase(java.util.Locale.ROOT);
		for (ElectrumClient.HistItem h : history) {
			String tx = h.txHash.toLowerCase(java.util.Locale.ROOT);
			if (tx.equals(own) || funding.contains(tx)
					|| !deepEnough(c, tip, h.height)) {
				continue;
			}
			try {
				Transaction t = fetchTx(c, tx);
				if (!t.getTxId().toString().equalsIgnoreCase(tx)) continue;
				if (!spentInputs(c, tx, inputs).isEmpty()) return true;
			} catch (IOException | RuntimeException unknown) {
				continue;
			}
		}
		return false;
	}

	private static boolean deepEnough(ElectrumRpc c, int[] tip, int height) {
		if (height <= 0) return false;
		if (tip[0] < 0) {
			try {
				tip[0] = c.blockHeight();
			} catch (IOException unknown) {
				tip[0] = 0;
			}
		}
		return tip[0] > 0 && tip[0] - height + 1 >= DEPOSIT_SETTLE_DEPTH;
	}

	private static List<String> depositOutputs(PendingTx p) {
		List<String> out = new ArrayList<>();
		int n = BtcTx.outputCount(p.rawHex);
		for (int i = 0; i < n; i++) out.add(p.txid + ":" + i);
		return out;
	}

	private static boolean isDeposit(PendingTx p) {
		return isDepositRaw(p.rawHex);
	}

	private static boolean isDepositRaw(@Nullable String rawHex) {
		return rawHex != null && !rawHex.isEmpty()
				&& BtcTx.outputCount(rawHex) > 0
				&& BtcTx.carriesData(rawHex);
	}

	@Nullable
	private static Integer historyHeight(List<ElectrumClient.HistItem> history,
			String txid) {
		Integer found = null;
		for (ElectrumClient.HistItem h : history) {
			if (!h.txHash.equalsIgnoreCase(txid)) continue;
			found = found == null ? h.height : Math.min(found, h.height);
		}
		return found;
	}

	public boolean mayHaveBroadcast(String txid) {
		try {
			for (PendingTx p : pendingLog.allOrThrow()) {
				if (p.txid.equalsIgnoreCase(txid)
						&& !PendingTx.FAILED.equals(p.state)) {
					return true;
				}
			}
			return false;
		} catch (Exception unreadable) {
			return true;
		}
	}

	public boolean holdsPendingTx(String txid) throws IOException {
		requireOpen();
		for (PendingTx p : readPending()) {
			if (p.txid.equalsIgnoreCase(txid)) return true;
		}
		return false;
	}

	public Set<String> openDepositTxids() {
		Set<String> out = new java.util.HashSet<>();
		for (PendingTx p : pendingLog.all()) {
			if (p.isUnconfirmed() && isDeposit(p)) {
				out.add(p.txid.toLowerCase(java.util.Locale.ROOT));
			}
		}
		return out;
	}

	public Set<String> goneDepositTxids() {
		Set<String> out = new java.util.HashSet<>();
		for (PendingTx p : pendingLog.all()) {
			if (PendingTx.FAILED.equals(p.state) && !p.abandoned
					&& isDeposit(p)) {
				out.add(p.txid.toLowerCase(java.util.Locale.ROOT));
			}
		}
		return out;
	}

	public Set<String> releasedDepositTxids() {
		Set<String> out = new java.util.HashSet<>();
		for (PendingTx p : pendingLog.all()) {
			if (PendingTx.FAILED.equals(p.state) && p.abandoned
					&& isDeposit(p)) {
				out.add(p.txid.toLowerCase(java.util.Locale.ROOT));
			}
		}
		return out;
	}

	public Set<String> confirmedDepositTxids() {
		Set<String> out = new java.util.HashSet<>();
		for (PendingTx p : pendingLog.all()) {
			if (PendingTx.SETTLED.equals(p.state) && isDeposit(p)) {
				out.add(p.txid.toLowerCase(java.util.Locale.ROOT));
			}
		}
		return out;
	}

	public long swappableSat(ScanResult cached) throws IOException {
		long total = 0;
		for (OwnedUtxo u : confirmedOnly(withoutHeld(cached)).utxos) {
			total = addAmount(total, u.value);
		}
		return total;
	}

	private static ScanResult confirmedOnly(ScanResult scan) {
		Set<String> confirmed = new java.util.HashSet<>();
		Set<String> unconfirmed = new java.util.HashSet<>();
		for (ElectrumClient.HistItem h : scan.history) {
			String tx = h.txHash.toLowerCase(java.util.Locale.ROOT);
			if (h.height > 0) {
				confirmed.add(tx);
			} else {
				unconfirmed.add(tx);
			}
		}
		List<OwnedUtxo> keep = new ArrayList<>();
		long total = 0;
		long held = scan.heldSat;
		for (OwnedUtxo u : scan.utxos) {
			String tx = u.txHash.toLowerCase(java.util.Locale.ROOT);
			if (confirmed.contains(tx) && !unconfirmed.contains(tx)) {
				keep.add(u);
				total += u.value;
			} else {
				held += u.value;
			}
		}
		return new ScanResult(total, scan.receiveAddress, scan.receiveIndex,
				scan.changeAddress, scan.changeIndex, scan.history, keep,
				scan.ownedAddresses, scan.usedReceiveIndexes, held,
				scan.tipHeight);
	}

	private boolean reconcileSilent(ElectrumRpc c, PendingTx p, long now,
			String scanHost, List<PendingTx> later, int[] tip,
			Set<String> unspentNow) {
		if (PendingTx.FAILED.equals(p.state)) {
			return false;
		}
		if (p.inputScripts.isEmpty()) {
			return p.holdsCoins();
		}
		if (PendingTx.SETTLED.equals(p.state) && p.spendHeight > 0) {
			if (tip[0] < 0) {
				try {
					tip[0] = c.blockHeight();
				} catch (IOException unknown) {
					tip[0] = 0;
				}
			}
			if (tip[0] > 0 && tip[0] - p.spendHeight + 1 >= SETTLE_DEPTH) {
				return false;
			}
		}
		Set<String> inputs = new java.util.HashSet<>();
		Set<String> funding = new java.util.HashSet<>();
		for (String op : p.outpoints) {
			inputs.add(op.toLowerCase(java.util.Locale.ROOT));
			int colon = op.lastIndexOf(':');
			funding.add((colon < 0 ? op : op.substring(0, colon))
					.toLowerCase(java.util.Locale.ROOT));
		}
		boolean anyUnspent = false;
		boolean anySpendSeen = false;
		Map<String, Integer> confirmedSpend = new HashMap<>();
		try {
			Set<String> checked = new java.util.HashSet<>();
			for (String sh : p.inputScripts) {
				for (ElectrumClient.Utxo u : c.listUnspent(sh)) {
					if (inputs.contains((u.txHash + ":" + u.txPos)
							.toLowerCase(java.util.Locale.ROOT))) {
						anyUnspent = true;
						unspentNow.add(u.txHash + ":" + u.txPos);
					}
				}
				for (ElectrumClient.HistItem h : c.getHistory(sh)) {
					String tx = h.txHash.toLowerCase(java.util.Locale.ROOT);
					if (funding.contains(tx) || !checked.add(tx)) continue;
					for (String spent : spentInputs(c, tx, inputs)) {
						anySpendSeen = true;
						if (h.height > 0) {
							Integer prev = confirmedSpend.get(spent);
							confirmedSpend.put(spent, prev == null ? h.height
									: Math.max(prev, h.height));
						}
					}
				}
			}
		} catch (IOException unknown) {
			return p.holdsCoins();
		}
		PendingTx current = p;
		if (PendingTx.SETTLED.equals(p.state)) {
			if (!anyUnspent) return false;
			current = p.withState(PendingTx.POSSIBLY_SENT);
			safePut(current);
		}
		if (!anyUnspent) {
			if (confirmedSpend.keySet().containsAll(inputs)) {
				int height = 0;
				for (int h : confirmedSpend.values()) height = Math.max(height, h);
				safePut(current.settledAt(height));
				return false;
			}
			if (anySpendSeen) onSeen(current);
			return true;
		}
		Boolean onChain = lookup(c, current.txid);
		if (Boolean.TRUE.equals(onChain)) {
			onSeen(current);
			return true;
		}
		if (Boolean.FALSE.equals(onChain)) {
			return !onDefiniteMiss(current, now, scanHost, later);
		}
		return true;
	}

	private List<String> spentInputs(ElectrumRpc c, String txid,
			Set<String> inputs) throws IOException {
		Transaction t;
		try {
			t = fetchTx(c, txid);
		} catch (RuntimeException malformed) {
			throw new IOException("invalid tx");
		}
		List<String> out = new ArrayList<>();
		for (org.bitcoinj.core.TransactionInput in : t.getInputs()) {
			String op = (in.getOutpoint().getHash().toString() + ":"
					+ in.getOutpoint().getIndex())
					.toLowerCase(java.util.Locale.ROOT);
			if (inputs.contains(op)) out.add(op);
		}
		return out;
	}

	public double feeRateSatPerVb(int blocks) throws IOException {
		double rate = checkedRates(new int[]{blocks}, false)[0];
		feeGuard.offer(blocks, rate);
		return rate;
	}

	public double[] feeOptions() throws IOException {
		double[] r = checkedRates(new int[]{1, 3, 6}, true);
		double priority = r[0];
		double normal = r[1];
		double economy = r[2];
		if (normal > priority) {
			normal = priority;
		}
		if (economy > normal) {
			economy = normal;
		}
		feeGuard.offer(1, priority);
		feeGuard.offer(3, normal);
		feeGuard.offer(6, economy);
		return new double[]{economy, normal, priority};
	}

	public static final class FeeReview {

		public final boolean jump;
		public final boolean serversDisagree;

		FeeReview(boolean jump, boolean serversDisagree) {
			this.jump = jump;
			this.serversDisagree = serversDisagree;
		}
	}

	public FeeReview feeReview(double requestedRate) {
		FeeGuard.Verdict v = feeGuard.review(requestedRate);
		return new FeeReview(v.jump, v.disagree);
	}

	public void setFeeBaselineStore(FeeGuard.Store store) {
		feeGuard.setStore(store);
	}

	void setFeeClock(FeeGuard.Clock clock) {
		feeGuard.setClock(clock);
		this.feeClock = clock;
	}

	public void setFeeCheckEndpoint(@Nullable ElectrumEndpoint endpoint) {
		this.feeCheckEndpoint = endpoint == null || endpoint.direct
				|| sameServer(endpoint, scanEndpoint) ? null : endpoint;
		secondOpinionCache.clear();
	}

	@Nullable
	ElectrumEndpoint feeCheckEndpoint() {
		return feeCheckEndpoint;
	}

	private static boolean sameServer(ElectrumEndpoint a, ElectrumEndpoint b) {
		return a.port == b.port && a.host.equalsIgnoreCase(b.host);
	}

	private double[] checkedRates(int[] targets, boolean crossCheck)
			throws IOException {
		double[] primary = new double[targets.length];
		try (ElectrumRpc c = openScan()) {
			for (int i = 0; i < targets.length; i++) {
				primary[i] = opinion(c.estimateFeeBtcPerKb(targets[i]));
			}
		}
		double[] second = crossCheck ? secondOpinion(targets)
				: nanArray(targets.length);
		double[] out = new double[targets.length];
		for (int i = 0; i < targets.length; i++) {
			out[i] = feeGuard.accept(targets[i], primary[i], second[i]);
		}
		return out;
	}

	static double opinion(double btcPerKb) {
		if (!(btcPerKb > 0) || Double.isInfinite(btcPerKb)) return Double.NaN;
		return sanitizeRate(btcPerKb * 1e8 / 1000.0);
	}

	private static double[] nanArray(int n) {
		double[] out = new double[n];
		java.util.Arrays.fill(out, Double.NaN);
		return out;
	}

	private double[] secondOpinion(int[] targets) {
		double[] out = nanArray(targets.length);
		ElectrumEndpoint other = feeCheckEndpoint;
		if (other == null) return out;
		long now = feeClock.now();
		boolean allCached = true;
		for (int i = 0; i < targets.length; i++) {
			double[] c = secondOpinionCache.get(targets[i]);
			if (c != null && now - (long) c[1] >= 0
					&& now - (long) c[1] < SECOND_OPINION_CACHE_MS) {
				out[i] = c[0];
			} else {
				allCached = false;
			}
		}
		if (allCached) return out;
		java.util.concurrent.atomic.AtomicReference<ElectrumRpc> conn =
				new java.util.concurrent.atomic.AtomicReference<>();
		java.util.concurrent.FutureTask<double[]> task =
				new java.util.concurrent.FutureTask<>(() -> {
					double[] r = nanArray(targets.length);
					ElectrumRpc c = electrumFactory.open(other, socksPort,
							TorIsolation.feeCheck(isolationTag));
					conn.set(c);
					try {
						for (int i = 0; i < targets.length; i++) {
							r[i] = opinion(c.estimateFeeBtcPerKb(targets[i]));
						}
					} finally {
						c.close();
					}
					return r;
				});
		Thread worker = new Thread(task, "fee-check");
		worker.setDaemon(true);
		worker.start();
		try {
			double[] r = task.get(secondOpinionDeadlineMs,
					java.util.concurrent.TimeUnit.MILLISECONDS);
			for (int i = 0; i < targets.length; i++) {
				if (!Double.isNaN(r[i])) {
					secondOpinionCache.put(targets[i],
							new double[]{r[i], now});
				}
			}
			return r;
		} catch (java.util.concurrent.TimeoutException e) {
			task.cancel(true);
			ElectrumRpc c = conn.get();
			if (c != null) c.close();
			return out;
		} catch (InterruptedException e) {
			task.cancel(true);
			Thread.currentThread().interrupt();
			return out;
		} catch (java.util.concurrent.ExecutionException e) {
			return out;
		}
	}

	static double rateFor(ElectrumRpc c, int blocks) throws IOException {
		double btcPerKb = c.estimateFeeBtcPerKb(blocks);
		return sanitizeRate(btcPerKb * 1e8 / 1000.0);
	}

	static double sanitizeRate(double rate) {
		if (!(rate >= MIN_FEE_RATE)) return MIN_FEE_RATE;
		if (rate > MAX_FEE_RATE) return MAX_FEE_RATE;
		return rate;
	}

	static long minimumFeeSat(int vbytes) {
		return (long) Math.ceil(vbytes * MIN_FEE_RATE);
	}

	public List<TxSummary> history(ScanResult scan) throws IOException {
		try (ElectrumRpc c = openScan()) {
			int tip = c.blockHeight();
			LinkedHashMap<String, Integer> heights = new LinkedHashMap<>();
			for (ElectrumClient.HistItem h : scan.history) {
				int hh = h.height > 0 ? h.height : 0;
				Integer prev = heights.get(h.txHash);
				if (prev == null || (hh > 0 && (prev == 0 || hh < prev))) {
					heights.put(h.txHash, hh);
				}
			}

			heights = newestFirst(heights, MAX_HISTORY_TXS);
			Map<String, Transaction> parsed = new HashMap<>();
			Map<String, Long> ownedOutputs = new HashMap<>();
			long parsedBytes = 0;
			for (String txid : new ArrayList<>(heights.keySet())) {
				if (parsedBytes > MAX_HISTORY_BYTES) {
					heights.remove(txid);
					continue;
				}
				Transaction t = fetchTx(c, txid);
				parsedBytes += t.getMessageSize();
				parsed.put(txid, t);
				List<TransactionOutput> outs = t.getOutputs();
				for (int i = 0; i < outs.size(); i++) {
					String a = addressOf(outs.get(i).getScriptPubKey());
					if (a != null && scan.ownedAddresses.contains(a)) {
						ownedOutputs.put(txid + ':' + i, outs.get(i).getValue().value);
					}
				}
			}

			List<TxSummary> out = new ArrayList<>();
			for (Map.Entry<String, Integer> e : heights.entrySet()) {
				Transaction t = parsed.get(e.getKey());
				long received = 0;
				List<TransactionOutput> outs = t.getOutputs();
				for (int i = 0; i < outs.size(); i++) {
					Long v = ownedOutputs.get(e.getKey() + ':' + i);
					if (v != null) {
						received += v;
					}
				}
				long spent = 0;
				for (TransactionInput in : t.getInputs()) {
					if (in.isCoinBase()) {
						continue;
					}
					TransactionOutPoint op = in.getOutpoint();
					Long v = ownedOutputs.get(
							op.getHash().toString() + ':' + op.getIndex());
					if (v != null) {
						spent += v;
					}
				}
				int height = e.getValue();
				int conf = height > 0 ? Math.max(0, tip - height + 1) : 0;
				long net = received - spent;
				out.add(new TxSummary(e.getKey(), height, net,
						conf, true, height > 0 ? STATE_CONFIRMED : STATE_PENDING,
						0L, false, feeOf(t, ownedOutputs),
						shownAddresses(t, scan.ownedAddresses, net < 0), 0L));
			}
			knownOutputs = ownedOutputs;
			knownOwned = scan.ownedAddresses;
			out.sort((a, b) -> {
				boolean ap = a.height <= 0;
				boolean bp = b.height <= 0;
				if (ap != bp) {
					return ap ? -1 : 1;
				}
				return Integer.compare(b.height, a.height);
			});
			return out;
		}
	}

	private volatile Map<String, Long> knownOutputs = new HashMap<>();
	private volatile Set<String> knownOwned = new java.util.HashSet<>();

	static long feeOf(Transaction t, Map<String, Long> ownedOutputs) {
		long in = 0;
		for (TransactionInput input : t.getInputs()) {
			if (input.isCoinBase()) return FEE_UNKNOWN;
			TransactionOutPoint op = input.getOutpoint();
			Long v = ownedOutputs.get(
					op.getHash().toString() + ':' + op.getIndex());
			if (v == null) return FEE_UNKNOWN;
			in += v;
		}
		long outSum = 0;
		for (TransactionOutput o : t.getOutputs()) {
			outSum += o.getValue().value;
		}
		return in >= outSum ? in - outSum : FEE_UNKNOWN;
	}

	static List<String> shownAddresses(Transaction t, Set<String> owned,
			boolean outgoing) {
		List<String> own = new ArrayList<>();
		List<String> other = new ArrayList<>();
		for (TransactionOutput o : t.getOutputs()) {
			String a = addressOf(o.getScriptPubKey());
			if (a == null) continue;
			List<String> side = owned.contains(a) ? own : other;
			if (!side.contains(a) && side.size() < MAX_SHOWN_ADDRESSES) {
				side.add(a);
			}
		}
		if (!outgoing) return own;
		return other.isEmpty() ? own : other;
	}

	private TxSummary pendingSummary(PendingTx p, String state) {
		long fee = FEE_UNKNOWN;
		List<String> addresses = new ArrayList<>();
		try {
			Transaction t = new Transaction(BtcKeys.PARAMS,
					Utils.HEX.decode(p.rawHex));
			fee = feeOf(t, knownOutputs);
			Set<String> owned = knownOwned;
			if (!owned.isEmpty()) {
				addresses = shownAddresses(t, owned, p.netSat < 0);
			}
		} catch (RuntimeException ignored) {
		}
		long paid = -1L;
		if (p.paymentRecorded() && p.netSat < 0
				&& p.amountSat <= -p.netSat
				&& p.feeSat == -p.netSat - p.amountSat) {
			paid = p.amountSat;
			if (fee < 0) fee = p.feeSat;
		}
		return new TxSummary(p.txid, 0, p.netSat, 0, true, state,
				p.firstSeenAt, p.isUnconfirmed() && shownUnspent(p), fee,
				addresses, p.createdAt, paid, holdsListedCoins(p));
	}

	private boolean holdsListedCoins(PendingTx p) {
		if (!p.holdsCoins() || lastUnspentAt <= 0) return false;
		Set<String> unspent = lastUnspent;
		for (String op : p.outpoints) {
			if (unspent.contains(op)) return true;
		}
		return false;
	}

	public long blockTime(int height) throws IOException {
		try (ElectrumRpc c = openScan()) {
			return c.blockTime(height);
		}
	}

	public List<TxSummary> pendingSummaries() {
		List<TxSummary> out = new ArrayList<>();
		for (PendingTx p : pendingLog.all()) {
			String state;
			if (PendingTx.BROADCASTING.equals(p.state)) {
				state = STATE_BROADCASTING;
			} else if (PendingTx.POSSIBLY_SENT.equals(p.state)) {
				state = STATE_POSSIBLY_SENT;
			} else if (PendingTx.SENT.equals(p.state)
					|| PendingTx.SETTLED.equals(p.state)) {
				state = STATE_PENDING;
			} else if (PendingTx.FAILED.equals(p.state)) {
				state = STATE_FAILED;
			} else {
				continue;
			}
			out.add(pendingSummary(p, state));
		}
		return out;
	}

	private boolean shownUnspent(PendingTx p) {
		return lastUnspentAt > 0 && lastUnspent.containsAll(p.outpoints);
	}

	public static String pendingKey(List<TxSummary> pending) {
		StringBuilder sb = new StringBuilder();
		for (TxSummary t : pending) {
			sb.append(t.txid).append(':').append(t.state).append(':')
					.append(t.releasable).append(':').append(t.waitingSince)
					.append(';');
		}
		return sb.toString();
	}

	public static List<TxSummary> markReleased(List<TxSummary> list,
			String txid) {
		List<TxSummary> out = new ArrayList<>();
		for (TxSummary t : list) {
			if (t.txid.equalsIgnoreCase(txid) && t.canStopWaiting(Long.MAX_VALUE)) {
				out.add(new TxSummary(t.txid, t.height, t.netSat,
						t.confirmations, t.netKnown, STATE_FAILED,
						t.waitingSince, false, t.feeSat, t.addresses,
						t.createdAt, t.paidSat, false));
			} else {
				out.add(t);
			}
		}
		return out;
	}

	public static List<TxSummary> mergePending(List<TxSummary> electrum,
			List<TxSummary> pending) {
		Set<String> seen = new java.util.HashSet<>();
		for (TxSummary t : electrum) {
			seen.add(t.txid);
		}
		List<TxSummary> out = new ArrayList<>();
		Map<String, TxSummary> own = new HashMap<>();
		for (TxSummary p : pending) {
			if (!seen.contains(p.txid)) {
				out.add(p);
			} else {
				own.put(p.txid, p);
			}
		}
		for (TxSummary t : electrum) {
			TxSummary p = own.get(t.txid);
			out.add(p == null ? t : t.withRecorded(p));
		}
		return out;
	}

	static LinkedHashMap<String, Integer> newestFirst(
			LinkedHashMap<String, Integer> heights, int limit) {
		if (heights.size() <= limit) return heights;
		List<Map.Entry<String, Integer>> entries =
				new ArrayList<>(heights.entrySet());
		entries.sort((a, b) -> {
			long ha = a.getValue() <= 0 ? Long.MAX_VALUE : a.getValue();
			long hb = b.getValue() <= 0 ? Long.MAX_VALUE : b.getValue();
			return Long.compare(hb, ha);
		});
		Set<String> keep = new java.util.HashSet<>();
		for (int i = 0; i < limit; i++) keep.add(entries.get(i).getKey());
		LinkedHashMap<String, Integer> out = new LinkedHashMap<>();
		for (Map.Entry<String, Integer> e : heights.entrySet()) {
			if (keep.contains(e.getKey())) out.put(e.getKey(), e.getValue());
		}
		return out;
	}

	int cachedTxCount() {
		return txCache.size();
	}

	private Transaction fetchTx(ElectrumRpc c, String txid)
			throws IOException {
		Transaction t = txCache.get(txid);
		if (t == null) {
			t = new Transaction(BtcKeys.PARAMS,
					Utils.HEX.decode(c.getTransaction(txid)));
			if (t.getMessageSize() <= MAX_CACHED_TX_BYTES) {
				txCache.put(txid, t);
			}
		}
		return t;
	}

	public static boolean emptiedAfterHistory(@Nullable Set<String> previousTxids,
			Set<String> nowTxids) {
		return previousTxids != null && !previousTxids.isEmpty()
				&& nowTxids.isEmpty();
	}

	@Nullable
	private static String addressOf(Script script) {
		try {
			return script.getToAddress(BtcKeys.PARAMS, true).toString();
		} catch (Exception e) {
			return null;
		}
	}

	public List<PrivacyMeta> coinControl() throws IOException {
		ScanResult scan = scan();
		return PrivacyEngine.classify(toViews(scan.utxos), privacyStore);
	}

	private static List<PrivacyEngine.UtxoView> toViews(List<OwnedUtxo> utxos) {
		List<PrivacyEngine.UtxoView> views = new ArrayList<>();
		for (OwnedUtxo u : utxos) {
			views.add(new PrivacyEngine.UtxoView(u.txHash + ":" + u.txPos,
					u.value, u.address, u.origin));
		}
		return views;
	}

	private List<OwnedUtxo> orderedCandidates(List<OwnedUtxo> utxos,
			long amountSat, @Nullable Set<String> manualOutpoints)
			throws IOException {
		Map<String, OwnedUtxo> byOutpoint = new LinkedHashMap<>();
		for (OwnedUtxo u : utxos) {
			byOutpoint.put(u.txHash + ":" + u.txPos, u);
		}
		List<PrivacyMeta> metas =
				PrivacyEngine.classify(toViews(utxos), privacyStore);
		List<PrivacyMeta> ordered;
		if (manualOutpoints != null && !manualOutpoints.isEmpty()) {
			ordered = new ArrayList<>();
			for (PrivacyMeta m : metas) {
				if (manualOutpoints.contains(m.outpoint)) {
					if (m.frozen) {
						throw new IOException(ERR_FROZEN_COIN);
					}
					ordered.add(m);
				}
			}
			if (ordered.size() != manualOutpoints.size()) {
				throw new IOException(ERR_COIN_GONE);
			}
			ordered.sort(java.util.Comparator.comparingLong(
					(PrivacyMeta m) -> m.valueSat).reversed());
		} else {
			ordered = PrivacyEngine.orderForSelection(metas, privacyPolicy,
					amountSat);
		}
		List<OwnedUtxo> out = new ArrayList<>();
		for (PrivacyMeta m : ordered) {
			OwnedUtxo u = byOutpoint.get(m.outpoint);
			if (u != null) {
				out.add(u);
			}
		}
		return out;
	}

	public static final class SendPlan {
		public final String toAddress;
		public final long amountSat;
		public final long feeSat;
		public final long netSat;
		public final boolean sweep;
		public final List<String> outpoints;
		public final String fingerprint;
		public final int vbytes;
		public final int changeIndex;
		final List<BtcTx.Input> inputs;
		final List<BtcTx.Output> outputs;
		final List<PrivacyMeta> inputMetas;
		final boolean hasChange;
		@Nullable
		final String changeCluster;
		final Set<String> reusedOutpoints;
		final boolean manual;
		@Nullable
		final Object owner;

		SendPlan(String toAddress, long amountSat, long feeSat, long netSat,
				boolean sweep, List<String> outpoints, String fingerprint,
				List<BtcTx.Input> inputs, List<BtcTx.Output> outputs,
				List<PrivacyMeta> inputMetas, boolean hasChange,
				@Nullable String changeCluster, Set<String> reusedOutpoints,
				boolean manual, int vbytes, int changeIndex) {
			this(toAddress, amountSat, feeSat, netSat, sweep, outpoints,
					fingerprint, inputs, outputs, inputMetas, hasChange,
					changeCluster, reusedOutpoints, manual, vbytes, changeIndex,
					null);
		}

		SendPlan(String toAddress, long amountSat, long feeSat, long netSat,
				boolean sweep, List<String> outpoints, String fingerprint,
				List<BtcTx.Input> inputs, List<BtcTx.Output> outputs,
				List<PrivacyMeta> inputMetas, boolean hasChange,
				@Nullable String changeCluster, Set<String> reusedOutpoints,
				boolean manual, int vbytes, int changeIndex,
				@Nullable Object owner) {
			this.toAddress = toAddress;
			this.amountSat = amountSat;
			this.feeSat = feeSat;
			this.netSat = netSat;
			this.sweep = sweep;
			this.outpoints = frozen(outpoints);
			this.fingerprint = fingerprint;
			this.inputs = frozen(inputs);
			this.outputs = frozen(outputs);
			this.inputMetas = frozen(inputMetas);
			this.hasChange = hasChange;
			this.changeCluster = changeCluster;
			this.reusedOutpoints = java.util.Collections.unmodifiableSet(
					new java.util.LinkedHashSet<>(reusedOutpoints));
			this.manual = manual;
			this.vbytes = vbytes;
			this.changeIndex = changeIndex;
			this.owner = owner;
		}

		public double feeRateSatPerVb() {
			return vbytes <= 0 ? 0 : (double) feeSat / vbytes;
		}

		public int feePercentOfAmount() {
			if (sweep || amountSat <= 0) return 0;
			return (int) Math.min(Integer.MAX_VALUE,
					feeSat * 100L / amountSat);
		}
	}

	String send(String toAddress, long amountSat, double feeRate,
			boolean sweep) throws IOException {
		return send(toAddress, amountSat, feeRate, sweep, null, false);
	}

	String send(String toAddress, long amountSat, double feeRate,
			boolean sweep, @Nullable Set<String> manualOutpoints)
			throws IOException {
		return send(toAddress, amountSat, feeRate, sweep, manualOutpoints,
				false);
	}

	String send(String toAddress, long amountSat, double feeRate,
			boolean sweep, @Nullable Set<String> manualOutpoints,
			boolean allowClusterMerge) throws IOException {
		return signPlan(planSend(toAddress, amountSat, feeRate, sweep,
				manualOutpoints, allowClusterMerge));
	}

	public SendPlan planSend(String toAddress, long amountSat, double feeRate,
			boolean sweep, @Nullable Set<String> manualOutpoints,
			boolean allowClusterMerge) throws IOException {
		return planSend(scan(), toAddress, amountSat, feeRate, sweep,
				manualOutpoints, allowClusterMerge);
	}

	public SendPlan planSend(ScanResult cached, String toAddress, long amountSat,
			double feeRate, boolean sweep, @Nullable Set<String> manualOutpoints,
			boolean allowClusterMerge) throws IOException {
		if (!BtcKeys.isValidAddress(toAddress)) {
			throw new IOException(ERR_INVALID_ADDRESS);
		}
		ScanResult scan = withoutHeld(cached);
		if (!sweep && !BtcAmounts.sendable(amountSat)) {
			throw new IOException(ERR_AMOUNT_RANGE);
		}
		double rate = sanitizeRate(feeRate);
		int destVBytes = BtcTx.outputVBytes(toAddress);
		long destDust = BtcTx.dustThresholdSat(toAddress);
		List<OwnedUtxo> sorted =
				orderedCandidates(scan.utxos, amountSat, manualOutpoints);

		List<BtcTx.Input> inputs = new ArrayList<>();
		List<BtcTx.Output> outputs = new ArrayList<>();
		long inSat = 0;
		long feeSat;
		long externalSat;
		long changeSat = 0;
		int changeIndex = -1;

		if (sweep) {
			for (OwnedUtxo u : sorted) {
				inputs.add(toInput(u));
				inSat += u.value;
			}
			if (inputs.isEmpty()) {
				throw new IOException(ERR_NO_COINS);
			}
			feeSat = (long) Math.ceil(
					(11 + inputs.size() * 68 + destVBytes) * rate);
			externalSat = inSat - feeSat;
			if (externalSat <= destDust) {
				throw new IOException(ERR_BALANCE_AFTER_FEE);
			}
			outputs.add(new BtcTx.Output(toAddress, externalSat));
		} else {
			if (amountSat <= destDust) {
				throw new IOException(ERR_DUST);
			}
			externalSat = amountSat;
			boolean useAllInputs =
					manualOutpoints != null && !manualOutpoints.isEmpty();
			if (useAllInputs) {
				for (OwnedUtxo u : sorted) {
					inputs.add(toInput(u));
					inSat += u.value;
				}
				feeSat = (long) Math.ceil((11 + inputs.size() * 68
						+ destVBytes + BtcTx.CHANGE_OUTPUT_VBYTES) * rate);
				if (inSat < amountSat + feeSat) {
					throw new IOException(
							ERR_INSUFFICIENT);
				}
			} else {
				feeSat = 0;
				while (true) {
					int numInputs = Math.max(inputs.size(), 1);
					feeSat = (long) Math.ceil((11 + numInputs * 68
							+ destVBytes + BtcTx.CHANGE_OUTPUT_VBYTES) * rate);
					if (inSat >= amountSat + feeSat) {
						break;
					}
					if (inputs.size() >= sorted.size()) {
						throw new IOException(
								ERR_INSUFFICIENT);
					}
					OwnedUtxo next = sorted.get(inputs.size());
					inputs.add(toInput(next));
					inSat += next.value;
				}
			}
			outputs.add(new BtcTx.Output(toAddress, amountSat));
			changeSat = inSat - amountSat - feeSat;
			if (changeSat > DUST) {
				outputs.add(new BtcTx.Output(scan.changeAddress, changeSat));
				changeIndex = scan.changeIndex;
				recordChangeIsolation(scan, inputs);
			} else {
				feeSat += changeSat;
				changeSat = 0;
			}
		}

		if (privacyPolicy == PrivacyEngine.Policy.STRICT
				&& !allowClusterMerge) {
			Set<String> clusters = clustersOfInputs(scan, inputs);
			if (clusters.size() > 1) {
				throw new com.professor.zerion.android.vault.wallet.btc.privacy
						.PrivacyMergeException(clusters.size());
			}
		}

		int planVBytes = BtcTx.estimateVBytes(inputs.size(), outputs);
		if (feeSat < minimumFeeSat(planVBytes)) {
			throw new IOException(ERR_FEE_TOO_LOW);
		}
		List<String> outpoints = new ArrayList<>();
		for (BtcTx.Input in : inputs) {
			outpoints.add(in.txHash + ":" + in.txPos);
		}
		long netSat = changeSat - inSat;
		String fingerprint = BtcTx.fingerprint(inputs, outputs);

		List<PrivacyMeta> allMetas =
				PrivacyEngine.classify(toViews(scan.utxos), privacyStore);
		Map<String, PrivacyMeta> byOp = new HashMap<>();
		Map<String, Integer> addrCount = new HashMap<>();
		for (PrivacyMeta m : allMetas) {
			byOp.put(m.outpoint, m);
			Integer n = addrCount.get(m.address);
			addrCount.put(m.address, n == null ? 1 : n + 1);
		}
		List<PrivacyMeta> inputMetas = new ArrayList<>();
		Set<String> reused = new java.util.HashSet<>();
		for (String op : outpoints) {
			PrivacyMeta m = byOp.get(op);
			if (m != null) {
				inputMetas.add(m);
				Integer n = addrCount.get(m.address);
				if (m.origin != com.professor.zerion.android.vault.wallet.btc
						.privacy.UtxoOrigin.SILENT_PAYMENT && n != null
						&& n > 1) {
					reused.add(op);
				}
			}
		}
		Set<String> inClusters = clustersOfInputs(scan, inputs);
		boolean hasChange = changeSat > 0;
		String changeCluster = hasChange && inClusters.size() == 1
				? inClusters.iterator().next() : null;
		boolean manual =
				manualOutpoints != null && !manualOutpoints.isEmpty();

		return new SendPlan(toAddress, externalSat, feeSat, netSat, sweep,
				outpoints, fingerprint, inputs, outputs, inputMetas, hasChange,
				changeCluster, reused, manual, planVBytes, changeIndex,
				planOwner);
	}

	public com.professor.zerion.android.vault.wallet.btc.privacy
			.PrivacyAnalyzer.Analysis analyzePlan(SendPlan plan) {
		try {
			List<com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyAnalyzer.InputCoin> coins = new ArrayList<>();
			for (PrivacyMeta m : plan.inputMetas) {
				coins.add(new com.professor.zerion.android.vault.wallet.btc
						.privacy.PrivacyAnalyzer.InputCoin(m.outpoint, m.address,
						m.origin, m.clusterId, m.valueSat,
						plan.reusedOutpoints.contains(m.outpoint)));
			}
			com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyAnalyzer.AnalysisInput in =
					new com.professor.zerion.android.vault.wallet.btc.privacy
							.PrivacyAnalyzer.AnalysisInput(coins, plan.hasChange,
							plan.changeCluster, plan.manual,
							plan.amountSat + plan.feeSat);
			return com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyAnalyzer.analyze(in);
		} catch (Throwable t) {
			return com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyAnalyzer.Analysis.unavailable();
		}
	}

	public String signPlan(SendPlan plan) throws IOException {
		requireOwnPlan(plan.owner);
		List<String> signed = new ArrayList<>();
		long inSat = 0;
		for (BtcTx.Input in : plan.inputs) {
			signed.add(in.txHash + ":" + in.txPos);
			inSat = addAmount(inSat, in.valueSat);
		}
		if (!signed.equals(plan.outpoints)) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		requireReviewedOutputs(plan, inSat);
		requireOpen();
		String rawHex = BtcTx.buildAndSignApproved(plan.inputs, plan.outputs,
				plan.fingerprint);
		if (rawHex == null) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		if (plan.changeIndex >= 0) setMinChangeProbe(plan.changeIndex + 1);
		return broadcastTracked(rawHex, plan.outpoints, plan.netSat, false,
				new ArrayList<>(), plan.amountSat, plan.feeSat);
	}

	public static final class DepositPlan {
		public final String vault;
		public final long amountSat;
		public final long feeSat;
		public final long changeSat;
		public final int vbytes;
		public final List<String> outpoints;
		public final String fingerprint;
		public final String txid;
		final String txFingerprint;
		private final byte[] memo;
		private final byte[] swapFingerprint;
		final List<BtcTx.Input> inputs;
		final List<BtcTx.OrderedOutput> outputs;
		final int changeIndex;
		public final long netSat;
		@Nullable
		final Object owner;

		DepositPlan(String vault, long amountSat, long feeSat, long changeSat,
				int vbytes, List<String> outpoints, String fingerprint,
				String txid, String txFingerprint, byte[] memo,
				byte[] swapFingerprint, List<BtcTx.Input> inputs,
				List<BtcTx.OrderedOutput> outputs, int changeIndex,
				long netSat, @Nullable Object owner) {
			this.vault = vault;
			this.amountSat = amountSat;
			this.feeSat = feeSat;
			this.changeSat = changeSat;
			this.vbytes = vbytes;
			this.outpoints = frozen(outpoints);
			this.fingerprint = fingerprint;
			this.txid = txid;
			this.txFingerprint = txFingerprint;
			this.memo = memo.clone();
			this.swapFingerprint = swapFingerprint.clone();
			this.inputs = frozen(inputs);
			this.outputs = frozen(outputs);
			this.changeIndex = changeIndex;
			this.netSat = netSat;
			this.owner = owner;
		}

		public byte[] memo() {
			return memo.clone();
		}

		public byte[] swapFingerprint() {
			return swapFingerprint.clone();
		}

		public double feeRateSatPerVb() {
			return vbytes <= 0 ? 0 : (double) feeSat / vbytes;
		}

		public int outputCount() {
			return outputs.size();
		}
	}

	private static final byte[] DEPOSIT_REVIEW_DOMAIN = "ZERION:BTC:SWAPREVIEW:v1"
			.getBytes(java.nio.charset.StandardCharsets.US_ASCII);

	public static String depositReviewFingerprint(String txFingerprint,
			byte[] swapFingerprint) {
		java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
		BtcTx.writeField(b, DEPOSIT_REVIEW_DOMAIN);
		BtcTx.writeField(b, txFingerprint.getBytes(
				java.nio.charset.StandardCharsets.US_ASCII));
		BtcTx.writeField(b, swapFingerprint);
		return TlsTrust.sha256Hex(b.toByteArray());
	}

	public DepositPlan planSwapDeposit(ScanResult cached, String vault,
			long amountSat, byte[] memo, byte[] swapFingerprint, double feeRate,
			double minimumRate) throws IOException {
		if (!BtcKeys.isValidAddress(vault)) {
			throw new IOException(ERR_INVALID_ADDRESS);
		}
		if (memo.length < BtcTx.MIN_DATA_BYTES
				|| memo.length > BtcTx.MAX_DATA_BYTES
				|| swapFingerprint.length != 32) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		if (!BtcAmounts.sendable(amountSat)) {
			throw new IOException(ERR_AMOUNT_RANGE);
		}
		if (amountSat <= BtcTx.dustThresholdSat(vault)) {
			throw new IOException(ERR_DUST);
		}
		double rate = sanitizeRate(feeRate);
		if (!(minimumRate > 0) || minimumRate > MAX_FEE_RATE
				|| rate < minimumRate) {
			throw new IOException(ERR_SWAP_FEE_RATE);
		}
		ScanResult scan = confirmedOnly(withoutHeld(cached));
		List<OwnedUtxo> sorted = orderedCandidates(scan.utxos, amountSat, null);
		int fixed = BtcTx.outputVBytes(vault)
				+ BtcTx.dataOutputVBytes(memo.length);
		List<BtcTx.Input> picked = new ArrayList<>();
		long inSat = 0;
		long feeSat;
		while (true) {
			int numInputs = Math.max(picked.size(), 1);
			feeSat = (long) Math.ceil((11 + numInputs * 68 + fixed
					+ BtcTx.CHANGE_OUTPUT_VBYTES) * rate);
			if (inSat >= amountSat + feeSat) break;
			if (picked.size() >= sorted.size()) {
				throw new IOException(ERR_INSUFFICIENT);
			}
			OwnedUtxo next = sorted.get(picked.size());
			picked.add(toInput(next));
			inSat = addAmount(inSat, next.value);
		}
		if (privacyPolicy == PrivacyEngine.Policy.STRICT
				&& clustersOfInputs(scan, picked).size() > 1) {
			throw new com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyMergeException(clustersOfInputs(scan, picked).size());
		}
		long changeSat = inSat - amountSat - feeSat;
		int changeIndex = -1;
		List<BtcTx.OrderedOutput> outputs = new ArrayList<>();
		outputs.add(BtcTx.OrderedOutput.pay(vault, amountSat));
		if (changeSat > DUST) {
			outputs.add(BtcTx.OrderedOutput.pay(scan.changeAddress, changeSat));
			changeIndex = scan.changeIndex;
		} else {
			feeSat += changeSat;
			changeSat = 0;
		}
		outputs.add(BtcTx.OrderedOutput.data(memo));
		List<BtcTx.Input> inputs = BtcTx.sortedInputs(picked);
		int vbytes = BtcTx.estimateVBytesOrdered(inputs.size(), outputs);
		if (feeSat < minimumFeeSat(vbytes)) {
			throw new IOException(ERR_FEE_TOO_LOW);
		}
		if (feeSat < (long) Math.ceil(vbytes * minimumRate)) {
			throw new IOException(ERR_SWAP_FEE_RATE);
		}
		if (changeIndex >= 0) recordChangeIsolation(scan, inputs);
		List<String> outpoints = new ArrayList<>();
		for (BtcTx.Input in : inputs) outpoints.add(in.txHash + ":" + in.txPos);
		String txFingerprint = BtcTx.orderedFingerprint(inputs, outputs);
		return new DepositPlan(vault, amountSat, feeSat, changeSat, vbytes,
				outpoints, depositReviewFingerprint(txFingerprint,
				swapFingerprint), BtcTx.orderedTxid(inputs, outputs),
				txFingerprint, memo, swapFingerprint, inputs, outputs,
				changeIndex, changeSat - inSat, planOwner);
	}

	public String signDeposit(DepositPlan plan, String vault, long amountSat,
			byte[] memo, byte[] swapFingerprint) throws IOException {
		requireOwnPlan(plan.owner);
		if (!plan.vault.equals(vault) || plan.amountSat != amountSat
				|| !java.util.Arrays.equals(plan.memo, memo)
				|| !java.security.MessageDigest.isEqual(plan.swapFingerprint,
				swapFingerprint)) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		List<String> signed = new ArrayList<>();
		long inSat = 0;
		for (BtcTx.Input in : plan.inputs) {
			signed.add(in.txHash + ":" + in.txPos);
			inSat = addAmount(inSat, in.valueSat);
		}
		if (!signed.equals(plan.outpoints)) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		requireOpen();
		try {
			checkDepositOutputs(plan, inSat);
		} catch (IllegalStateException closed) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		String txFingerprint = BtcTx.orderedFingerprint(plan.inputs,
				plan.outputs);
		if (!txFingerprint.equals(plan.txFingerprint)
				|| !depositReviewFingerprint(txFingerprint, swapFingerprint)
				.equals(plan.fingerprint)) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		String rawHex = BtcTx.buildAndSignOrderedApproved(plan.inputs,
				plan.outputs, plan.txFingerprint);
		if (rawHex == null || !txidOf(rawHex).equals(plan.txid)) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		if (plan.changeIndex >= 0) setMinChangeProbe(plan.changeIndex + 1);
		return broadcastTracked(rawHex, plan.outpoints, plan.netSat, false,
				new ArrayList<>(), plan.amountSat, plan.feeSat);
	}

	private void checkDepositOutputs(DepositPlan plan, long inSat)
			throws IOException {
		List<BtcTx.OrderedOutput> outs = plan.outputs;
		boolean change = plan.changeIndex >= 0;
		long outSat = 0;
		for (BtcTx.OrderedOutput o : outs) outSat = addAmount(outSat, o.valueSat);
		boolean ok = outs.size() == (change ? 3 : 2) && plan.feeSat > 0
				&& outSat + plan.feeSat == inSat
				&& !outs.get(0).isData()
				&& plan.vault.equals(outs.get(0).address)
				&& outs.get(0).valueSat == plan.amountSat
				&& outs.get(outs.size() - 1).isData()
				&& java.util.Arrays.equals(outs.get(outs.size() - 1).data(),
				plan.memo)
				&& plan.netSat == plan.changeSat - inSat;
		if (ok && change) {
			BtcTx.OrderedOutput c = outs.get(1);
			ok = !c.isData() && c.valueSat == plan.changeSat
					&& keys.changeAddress(plan.changeIndex).equals(c.address);
		} else if (ok) {
			ok = plan.changeSat == 0;
		}
		if (!ok) throw new IOException(ERR_PLAN_CHANGED);
	}

	private void requireOwnPlan(@Nullable Object owner) throws IOException {
		if (owner != planOwner || isClosed()) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
	}

	private void requireReviewedOutputs(SendPlan plan, long inSat)
			throws IOException {
		requireOpen();
		try {
			checkReviewedOutputs(plan, inSat);
		} catch (IllegalStateException closed) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
	}

	private void checkReviewedOutputs(SendPlan plan, long inSat)
			throws IOException {
		long outSat = 0;
		for (BtcTx.Output o : plan.outputs) {
			if (o.valueSat <= 0) {
				throw new IOException(ERR_PLAN_CHANGED);
			}
			outSat = addAmount(outSat, o.valueSat);
		}
		long changeSat = inSat - plan.amountSat - plan.feeSat;
		boolean consistent = plan.feeSat >= 0 && plan.amountSat > 0
				&& outSat + plan.feeSat == inSat
				&& plan.netSat == (plan.hasChange ? changeSat : 0) - inSat;
		if (consistent && plan.hasChange) {
			BtcTx.Output pay = new BtcTx.Output(plan.toAddress, plan.amountSat);
			BtcTx.Output change = plan.changeIndex < 0 ? null
					: new BtcTx.Output(keys.changeAddress(plan.changeIndex),
							changeSat);
			consistent = change != null && plan.outputs.size() == 2
					&& ((same(plan.outputs.get(0), pay)
							&& same(plan.outputs.get(1), change))
					|| (same(plan.outputs.get(1), pay)
							&& same(plan.outputs.get(0), change)));
		} else if (consistent) {
			consistent = plan.changeIndex < 0 && plan.outputs.size() == 1
					&& same(plan.outputs.get(0),
					new BtcTx.Output(plan.toAddress, plan.amountSat));
		}
		if (!consistent) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
	}

	private static boolean same(BtcTx.Output a, BtcTx.Output b) {
		return a.valueSat == b.valueSat && a.address.equals(b.address);
	}

	private static long addAmount(long sum, long value) throws IOException {
		if (value < 0 || value > BtcAmounts.MAX_MONEY_SAT
				|| sum > BtcAmounts.MAX_MONEY_SAT) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		return sum + value;
	}

	private static <T> List<T> frozen(List<T> list) {
		return java.util.Collections.unmodifiableList(new ArrayList<>(list));
	}

	private Set<String> clustersOfInputs(ScanResult scan,
			List<BtcTx.Input> inputs) {
		Map<String, String> op2cluster = new HashMap<>();
		for (PrivacyMeta m : PrivacyEngine.classify(toViews(scan.utxos),
				privacyStore)) {
			op2cluster.put(m.outpoint, m.clusterId);
		}
		Set<String> clusters = new java.util.HashSet<>();
		for (BtcTx.Input in : inputs) {
			String c = op2cluster.get(in.txHash + ":" + in.txPos);
			if (c != null) {
				clusters.add(c);
			}
		}
		return clusters;
	}

	private void recordChangeIsolation(ScanResult scan,
			List<BtcTx.Input> inputs) {
		if (clustersOfInputs(scan, inputs).size() == 1) {
			privacyStore.putOriginHint(scan.changeAddress,
					clustersOfInputs(scan, inputs).iterator().next());
		}
	}

	private final Object recordLock = new Object();

	private String broadcastTracked(String rawHex, List<String> outpoints,
			long netSat, boolean silent, List<String> inputScripts,
			long amountSat, long feeSat) throws IOException {
		String localTxid = txidOf(rawHex);
		long createdAt = clock.now();
		PendingTx pending = new PendingTx(
				java.util.UUID.randomUUID().toString(), localTxid, rawHex,
				outpoints, PendingTx.BROADCASTING, createdAt,
				netSat, silent, inputScripts).observedAt(createdAt)
				.paying(amountSat, feeSat);
		synchronized (recordLock) {
			requireOpen();
			Set<String> held = heldOutpoints();
			for (String op : outpoints) {
				if (held.contains(op)) throw new IOException(ERR_PLAN_CHANGED);
			}
			try {
				pendingLog.put(pending);
			} catch (Throwable notSaved) {
				safePut(pending.withState(PendingTx.FAILED));
				throw new IOException(ERR_NOT_RECORDED, notSaved);
			}
		}
		invalidateCachedScan();
		if (isClosed()) {
			safePut(pending.withState(PendingTx.FAILED));
			throw new IOException(ERR_PLAN_CHANGED);
		}
		ElectrumRpc c;
		ElectrumEndpoint[] took = new ElectrumEndpoint[1];
		try {
			c = openWithFallback(broadcastEndpoint, broadcastFallbacks,
					TorIsolation.broadcast(isolationTag), took);
		} catch (IOException e) {
			safePut(pending.withState(PendingTx.FAILED));
			throw e;
		}
		if (took[0] != null) pending = pending.withHost(keyOf(took[0]));
		if (isClosed()) {
			closeQuietly(c);
			safePut(pending.withState(PendingTx.FAILED));
			throw new IOException(ERR_PLAN_CHANGED);
		}
		try (ElectrumRpc conn = c) {
			String accepted = conn.broadcast(rawHex);
			if (!localTxid.equalsIgnoreCase(accepted)) {
				safePut(pending.withState(PendingTx.POSSIBLY_SENT));
				throw new BroadcastUncertainException(localTxid,
						new IOException("broadcast txid mismatch"));
			}
			safePut(pending.withState(PendingTx.SENT));
			return localTxid;
		} catch (ElectrumClient.BroadcastRejectedException refused) {
			int verdict = broadcastVerdict(refused.rpcMessage);
			if (verdict == VERDICT_KNOWN) {
				safePut(pending.withState(PendingTx.SENT));
				return localTxid;
			}
			if ((verdict == VERDICT_FEE || verdict == VERDICT_REJECTED)
					&& !isDepositRaw(rawHex)) {
				safePut(pending.withState(PendingTx.FAILED));
				invalidateCachedScan();
				throw new PaymentRefusedException(verdict == VERDICT_FEE,
						refused);
			}
			safePut(pending.withState(PendingTx.POSSIBLY_SENT));
			throw new BroadcastUncertainException(localTxid, refused);
		} catch (IOException e) {
			safePut(pending.withState(PendingTx.POSSIBLY_SENT));
			throw new BroadcastUncertainException(localTxid, e);
		} catch (RuntimeException | StackOverflowError e) {
			safePut(pending.withState(PendingTx.POSSIBLY_SENT));
			throw new BroadcastUncertainException(localTxid,
					new IOException("broadcast answer unreadable"));
		}
	}

	static final int VERDICT_UNCERTAIN = 0;
	static final int VERDICT_KNOWN = 1;
	static final int VERDICT_FEE = 2;
	static final int VERDICT_REJECTED = 3;

	private static final String[] KNOWN_REASONS = {
			"txn-already-in-mempool", "txn-already-known",
			"txn-same-nonwitness-data-in-mempool", "already in block chain",
			"transaction outputs already in utxo set"};
	private static final String[] UNCERTAIN_REASONS = {
			"missingorspent", "missing-inputs", "missing inputs",
			"insufficient fee", "replacement", "replace", "rbf", "conflict",
			"too-long-mempool-chain", "too long mempool chain", "timeout",
			"timed out", "daemon error", "work queue"};
	private static final String[] FEE_REASONS = {
			"min relay fee not met", "mempool min fee not met"};
	private static final String[] REJECTED_REASONS = {
			"dust", "tx-size", "scriptsig-size", "scriptsig-not-pushonly",
			"scriptpubkey", "non-mandatory-script-verify-flag",
			"mandatory-script-verify-flag-failed", "bad-txns-",
			"absurdly-high-fee", "max-fee-exceeded", "fee exceeds maximum"};

	static int broadcastVerdict(String rpcMessage) {
		String r = rpcMessage.toLowerCase(java.util.Locale.ROOT);
		if (containsAny(r, KNOWN_REASONS)) return VERDICT_KNOWN;
		if (containsAny(r, UNCERTAIN_REASONS)) return VERDICT_UNCERTAIN;
		if (containsAny(r, FEE_REASONS)) return VERDICT_FEE;
		if (containsAny(r, REJECTED_REASONS)) return VERDICT_REJECTED;
		return VERDICT_UNCERTAIN;
	}

	private static boolean containsAny(String text, String[] needles) {
		for (String n : needles) {
			if (text.contains(n)) return true;
		}
		return false;
	}

	private static void closeQuietly(ElectrumRpc c) {
		try {
			c.close();
		} catch (Throwable ignored) {
		}
	}

	private void safePut(PendingTx tx) {
		try {
			pendingLog.put(tx);
		} catch (Throwable ignored) {
		}
	}

	private static String txidOf(String rawHex) {
		return new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(rawHex))
				.getTxId().toString();
	}

	private static BtcTx.Input toInput(OwnedUtxo u) {
		return new BtcTx.Input(u.txHash, u.txPos, u.value, u.key);
	}

	public static final class SpScanResult {
		public final int scannedTo;
		public final List<SilentPaymentScanner.Found> found;

		SpScanResult(int scannedTo, List<SilentPaymentScanner.Found> found) {
			this.scannedTo = scannedTo;
			this.found = found;
		}
	}

	public String silentPaymentAddress() {
		return keys.silentPaymentAddress();
	}

	public SpScanResult scanSilentPayments(String oracle, int fromHeight,
			int maxBlocks) throws IOException {
		if (!silentPaymentsEnabled) {
			return new SpScanResult(Math.max(fromHeight - 1, 0),
					new ArrayList<>());
		}
		Integer tip = SilentPaymentScanner.tipHeight(oracle,
				TorIsolation.silentPayment(isolationTag), spFetcher);
		if (tip == null) {
			throw new IOException(ERR_ORACLE_UNREACHABLE);
		}
		requireOpenForScan();
		byte[] scanPriv;
		byte[] spendPub;
		try {
			scanPriv = keys.silentScanPriv();
			spendPub = keys.silentSpendPub();
		} catch (IllegalStateException closed) {
			throw new IOException(ERR_WALLET_CLOSED);
		}
		try {
			int from = Math.max(fromHeight, 1);
			int cap = Math.min(tip, from + maxBlocks - 1);
			List<SilentPaymentScanner.Found> found = new ArrayList<>();
			int scannedTo = from - 1;
			for (int h = from; h <= cap; h++) {
				requireOpenForScan();
				found.addAll(SilentPaymentScanner.scanBlock(oracle, h, scanPriv,
						spendPub, TorIsolation.silentPayment(isolationTag),
						spFetcher, this::requireOpenForScan));
				scannedTo = h;
			}
			requireOpenForScan();
			return new SpScanResult(scannedTo, found);
		} finally {
			java.util.Arrays.fill(scanPriv, (byte) 0);
		}
	}

	public static final class SpSweepPlan {
		public final String toAddress;
		public final long amountSat;
		public final long feeSat;
		public final List<String> outpoints;
		public final String fingerprint;
		final List<BtcTx.TaprootInput> inputs;
		final List<BtcTx.Output> outputs;
		final long spNetSat;
		@Nullable
		final Object owner;

		SpSweepPlan(String toAddress, long amountSat, long feeSat,
				List<String> outpoints, String fingerprint,
				List<BtcTx.TaprootInput> inputs, List<BtcTx.Output> outputs,
				long spNetSat) {
			this(toAddress, amountSat, feeSat, outpoints, fingerprint, inputs,
					outputs, spNetSat, null);
		}

		SpSweepPlan(String toAddress, long amountSat, long feeSat,
				List<String> outpoints, String fingerprint,
				List<BtcTx.TaprootInput> inputs, List<BtcTx.Output> outputs,
				long spNetSat, @Nullable Object owner) {
			this.toAddress = toAddress;
			this.amountSat = amountSat;
			this.feeSat = feeSat;
			this.outpoints = frozen(outpoints);
			this.fingerprint = fingerprint;
			List<BtcTx.TaprootInput> copies = new ArrayList<>();
			for (BtcTx.TaprootInput in : inputs) {
				copies.add(new BtcTx.TaprootInput(in.txHash, in.txPos,
						in.valueSat, in.scriptPubKey.clone(), in.privKey));
			}
			this.inputs = java.util.Collections.unmodifiableList(copies);
			this.outputs = frozen(outputs);
			this.spNetSat = spNetSat;
			this.owner = owner;
		}
	}

	public String sweepSilentPayments(List<SilentPaymentScanner.Found> found,
			String toAddress, double feeRate) throws IOException {
		return signSpSweep(planSweepSilentPayments(found, toAddress, feeRate));
	}

	public String signSpSweep(SpSweepPlan plan) throws IOException {
		requireOwnPlan(plan.owner);
		List<String> signed = new ArrayList<>();
		long inSat = 0;
		for (BtcTx.TaprootInput in : plan.inputs) {
			signed.add(in.txHash + ":" + in.txPos);
			inSat = addAmount(inSat, in.valueSat);
		}
		if (!signed.equals(plan.outpoints) || plan.outputs.size() != 1
				|| !same(plan.outputs.get(0),
						new BtcTx.Output(plan.toAddress, plan.amountSat))
				|| plan.amountSat <= 0 || plan.feeSat < 0
				|| plan.amountSat + plan.feeSat != inSat
				|| plan.spNetSat != -inSat) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		requireOpen();
		String rawHex = BtcTx.buildAndSignTaprootApproved(plan.inputs,
				plan.outputs, plan.fingerprint);
		if (rawHex == null) {
			throw new IOException(ERR_PLAN_CHANGED);
		}
		List<String> inputScripts = new ArrayList<>();
		for (BtcTx.TaprootInput in : plan.inputs) {
			String sh = BtcKeys.scriptHashOfBytes(in.scriptPubKey);
			if (!inputScripts.contains(sh)) inputScripts.add(sh);
		}
		return broadcastTracked(rawHex, plan.outpoints, plan.spNetSat, true,
				inputScripts, plan.amountSat, plan.feeSat);
	}

	public SpSweepPlan planSweepSilentPayments(
			List<SilentPaymentScanner.Found> found, String toAddress,
			double feeRate) throws IOException {
		if (!BtcKeys.isValidAddress(toAddress)) {
			throw new IOException(ERR_INVALID_ADDRESS);
		}
		if (!SilentPayment.selfTest() || !TaprootSign.selfTest()) {
			throw new IOException(ERR_SP_SELF_CHECK);
		}
		java.math.BigInteger curveN = org.bitcoinj.core.ECKey.CURVE.getN();
		double rate = sanitizeRate(feeRate);
		List<String> outpoints = new ArrayList<>();
		requireOpen();
		Set<String> held = heldOutpoints();
		try (ElectrumRpc c = openScan()) {
			List<SilentPaymentScanner.Found> unspent = new ArrayList<>();
			List<byte[]> scripts = new ArrayList<>();
			for (SilentPaymentScanner.Found u : found) {
				if (held.contains(u.txid + ":" + u.vout)) continue;
				byte[] spk = new byte[2 + u.xonly.length];
				spk[0] = 0x51;
				spk[1] = 0x20;
				System.arraycopy(u.xonly, 0, spk, 2, u.xonly.length);
				String sh = BtcKeys.scriptHashOfBytes(spk);
				for (ElectrumClient.Utxo x : c.listUnspent(sh)) {
					if (x.txHash.equals(u.txid) && x.txPos == u.vout
							&& x.value == u.valueSat) {
						unspent.add(u);
						scripts.add(spk);
						break;
					}
				}
			}
			requireOpen();
			java.math.BigInteger spendPriv;
			try {
				spendPriv = keys.silentSpendPriv();
			} catch (IllegalStateException closed) {
				throw new IOException(ERR_PLAN_CHANGED);
			}
			List<BtcTx.TaprootInput> inputs = new ArrayList<>();
			long sumIn = 0;
			for (int i = 0; i < unspent.size(); i++) {
				SilentPaymentScanner.Found u = unspent.get(i);
				java.math.BigInteger priv = spendPriv.add(
						new java.math.BigInteger(1, u.tweak)).mod(curveN);
				inputs.add(new BtcTx.TaprootInput(u.txid, u.vout, u.valueSat,
						scripts.get(i), priv));
				outpoints.add(u.txid + ":" + u.vout);
				sumIn += u.valueSat;
			}
			if (inputs.isEmpty()) {
				throw new IOException(ERR_SP_NONE);
			}
			int vbytes = 11 + inputs.size() * 58
					+ BtcTx.outputVBytes(toAddress);
			long fee = (long) Math.ceil(vbytes * rate);
			long swept = sumIn - fee;
			if (swept <= BtcTx.dustThresholdSat(toAddress)) {
				throw new IOException(ERR_AMOUNT_AFTER_FEE);
			}
			List<BtcTx.Output> outputs = new ArrayList<>();
			outputs.add(new BtcTx.Output(toAddress, swept));
			return new SpSweepPlan(toAddress, swept, fee, outpoints,
					BtcTx.taprootFingerprint(inputs, outputs), inputs, outputs,
					-sumIn, planOwner);
		}
	}
}
