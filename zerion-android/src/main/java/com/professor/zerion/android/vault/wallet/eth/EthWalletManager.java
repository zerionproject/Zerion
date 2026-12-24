package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletLockHooks;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.LongUnaryOperator;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthWalletManager {

	public static final long POLL_BASE_MS = 30_000L;
	public static final long POLL_JITTER_MS = 30_000L;
	public static final long REFRESH_FRESH_MS = 30_000L;
	public static final long RETRY_AFTER_YIELD_MS = 3_000L;
	public static final long PRICE_EVERY_MS = 10L * 60L * 1000L;
	public static final long RATES_FRESH_MS = 60L * 60L * 1000L;
	public static final long RATES_LAST_KNOWN_MS = 24L * 60L * 60L * 1000L;
	static final String FEE_KEY = "_fee";
	static final String MOVE_KEY = "_move";
	public static final int MIN_PIN = 4;
	public static final int MIN_PASSWORD = 6;
	private static final Object MOVES = new Object();

	public static final class TokenState {

		public final WalletBalanceCache.Asset asset;
		public final boolean shown;
		public final boolean holdsBalance;
		public final boolean unmined;

		public TokenState(WalletBalanceCache.Asset asset, boolean shown,
				boolean holdsBalance, boolean unmined) {
			this.asset = asset;
			this.shown = shown;
			this.holdsBalance = holdsBalance;
			this.unmined = unmined;
		}
	}

	public static final class DeleteFunds {

		public final Map<WalletBalanceCache.Asset, BigInteger> amounts;
		public final boolean hiddenUnknown;

		public DeleteFunds(Map<WalletBalanceCache.Asset, BigInteger> amounts,
				boolean hiddenUnknown) {
			this.amounts = Collections.unmodifiableMap(amounts);
			this.hiddenUnknown = hiddenUnknown;
		}
	}

	public enum Outcome {
		VERIFIED,
		FAILED,
		POSTPONED
	}

	public interface Listener {
		void onPolled(String walletId, EthBalances balances);

		default void onRefreshing(String walletId, boolean active) {
		}

		default void onCycleEnded(String walletId, Outcome outcome,
				long lastVerifiedAt) {
		}
	}

	public interface Cancellable {
		void cancel();
	}

	public interface Scheduler {
		Cancellable schedule(Runnable task, long delayMs);
	}

	private final VaultGate vault;
	private final XmrStore store;
	private final EthSettings settings;
	private final EthJournalStore journals;
	@Nullable
	private final WalletBalanceCache cache;
	private final WalletCredential credential;
	private final WalletCredential bitcoinCredential;
	private final EthRpc.Transport reads;
	private final EthRpc.SendTransport sends;
	private final EthNetworkSource.HttpGet gets;
	private final Scheduler scheduler;
	private final LongSupplier wallClock;
	private final LongUnaryOperator jitter;
	private final EthSendGate gate;
	private final Runnable lockListener = this::forgetAll;
	private final Object lock = new Object();
	private final AtomicLong epoch = new AtomicLong();
	private final Map<String, EthWallet> open = new HashMap<>();
	private final Map<String, EthNetworkSource> sources = new HashMap<>();
	@Nullable
	private volatile EthEndpointConfig config;
	private volatile EthEndpointConfig.Health health;
	@Nullable
	private volatile WalletLockHooks.LockBinding section;
	@Nullable
	private volatile String current;
	@Nullable
	private Checked checked;
	@Nullable
	private Cancellable pollTask;
	@Nullable
	private String polling;
	@Nullable
	private Listener listener;
	private long pollGeneration;
	private long runningGeneration = -1;
	private long readsAtStart = -1;
	private final EthTogether.Runner together;
	private final EthTogether.Later later;
	private final Map<String, Long> refreshedAt = new HashMap<>();
	private final Map<String, Outcome> outcomes = new HashMap<>();
	private boolean pastRead;
	private boolean again;
	private final Map<String, Long> nextPriceAt = new HashMap<>();
	private final java.util.concurrent.CopyOnWriteArrayList<Runnable>
			sectionClosedListeners =
			new java.util.concurrent.CopyOnWriteArrayList<>();

	public EthWalletManager(VaultGate vault, WalletStore store,
			IntSupplier socksPort) {
		this(vault, store, WalletCredential.forSection(
						new BtcWalletSettings(store),
						android.os.SystemClock::elapsedRealtime,
						EthSettings.SECTION),
				new WalletCredential(new BtcWalletSettings(store),
						android.os.SystemClock::elapsedRealtime),
				new WalletBalanceCache(store, vault::isUnlocked),
				EthRpc.tor(socksPort), EthRpc.torSend(socksPort),
				EthNetworkSource.torGet(socksPort), executorScheduler(),
				System::currentTimeMillis,
				android.os.SystemClock::elapsedRealtime, secureJitter(),
				EthTogether.threads(), EthTogether.later());
	}

	EthWalletManager(VaultGate vault, XmrStore store,
			WalletCredential credential, WalletCredential bitcoinCredential,
			@Nullable WalletBalanceCache cache,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthNetworkSource.HttpGet gets, Scheduler scheduler,
			LongSupplier wallClock, LongSupplier monotonic,
			LongUnaryOperator jitter) {
		this(vault, store, credential, bitcoinCredential, cache, reads, sends,
				gets, scheduler, wallClock, monotonic, jitter,
				EthTogether.INLINE);
	}

	EthWalletManager(VaultGate vault, XmrStore store,
			WalletCredential credential, WalletCredential bitcoinCredential,
			@Nullable WalletBalanceCache cache,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthNetworkSource.HttpGet gets, Scheduler scheduler,
			LongSupplier wallClock, LongSupplier monotonic,
			LongUnaryOperator jitter, EthTogether.Runner together) {
		this(vault, store, credential, bitcoinCredential, cache, reads, sends,
				gets, scheduler, wallClock, monotonic, jitter, together,
				EthTogether.NOT_LATER);
	}

	EthWalletManager(VaultGate vault, XmrStore store,
			WalletCredential credential, WalletCredential bitcoinCredential,
			@Nullable WalletBalanceCache cache,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthNetworkSource.HttpGet gets, Scheduler scheduler,
			LongSupplier wallClock, LongSupplier monotonic,
			LongUnaryOperator jitter, EthTogether.Runner together,
			EthTogether.Later later) {
		this.together = together;
		this.later = later;
		this.health = new EthEndpointConfig.Health(monotonic);
		this.vault = vault;
		this.store = store;
		this.settings = new EthSettings(store);
		this.journals = new EthJournalStore(store);
		this.cache = cache;
		this.credential = credential;
		this.bitcoinCredential = bitcoinCredential;
		this.reads = reads;
		this.sends = sends;
		this.gets = gets;
		this.scheduler = scheduler;
		this.wallClock = wallClock;
		this.jitter = jitter;
		this.gate = new EthSendGate(store::loadMnemonicChars, new Guard(),
				monotonic::getAsLong, vault, true);
		vault.addLockListener(lockListener);
	}

	private final class Guard implements EthSendGate.Guard {

		@Override
		public long sessionEpoch() {
			return epoch.get();
		}

		@Override
		public boolean sessionValid() {
			return sectionValid();
		}

		@Nullable
		@Override
		public String currentWalletId() {
			return sectionValid() ? current : null;
		}
	}

	private static Scheduler executorScheduler() {
		ScheduledThreadPoolExecutor e = new ScheduledThreadPoolExecutor(1,
				r -> {
					Thread t = new Thread(r, "EthPoll");
					t.setDaemon(true);
					return t;
				});
		e.setRemoveOnCancelPolicy(true);
		return (task, delayMs) -> {
			ScheduledFuture<?> f = e.schedule(task, Math.max(0, delayMs),
					TimeUnit.MILLISECONDS);
			return () -> f.cancel(false);
		};
	}

	private static LongUnaryOperator secureJitter() {
		SecureRandom random = new SecureRandom();
		return bound -> bound <= 0 ? 0
				: (random.nextLong() & Long.MAX_VALUE) % bound;
	}

	EthSendGate gate() {
		return gate;
	}

	public boolean credentialExists() throws Exception {
		return credential.exists();
	}

	public boolean credentialIsPin() throws Exception {
		return credential.isPin();
	}

	public boolean credentialThrottled() {
		credential.restoreFailures();
		return credential.isThrottled();
	}

	public void setupCredential(String type, char[] value) throws Exception {
		try {
			if (!vault.isUnlocked()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			requireValidCredential(type, value);
			if (!credential.setupIfAbsent(type, value)) {
				throw new EthWalletException(
						EthWalletException.Reason.CREDENTIAL_EXISTS);
			}
		} finally {
			Arrays.fill(value, '\0');
		}
	}

	private static void requireValidCredential(String type, char[] value)
			throws EthWalletException {
		int min;
		if ("PIN".equals(type)) {
			min = MIN_PIN;
		} else if ("PASSWORD".equals(type)) {
			min = MIN_PASSWORD;
		} else {
			min = -1;
		}
		if (min < 0 || value.length < min) {
			throw new EthWalletException(
					EthWalletException.Reason.INVALID_CREDENTIAL);
		}
		if ("PIN".equals(type)) {
			for (char c : value) {
				if (c < '0' || c > '9') {
					throw new EthWalletException(
							EthWalletException.Reason.INVALID_CREDENTIAL);
				}
			}
		}
	}

	public void changeCredential(char[] currentValue, String type,
			char[] newValue) throws Exception {
		try {
			requireSection();
			requireValidCredential(type, newValue);
			if (!verify(currentValue)) {
				throw new EthWalletException(
						EthWalletException.Reason.WRONG_PASSWORD);
			}
			credential.replace(type, newValue);
		} finally {
			Arrays.fill(currentValue, '\0');
			Arrays.fill(newValue, '\0');
		}
	}

	public boolean unlockSection(char[] value) {
		if (!vault.isUnlocked()) {
			Arrays.fill(value, '\0');
			return false;
		}
		WalletLockHooks.LockBinding binding = WalletLockHooks.LockBinding
				.atApproval(vault::getLockGeneration);
		if (!verify(value)) return false;
		if (!binding.stillValidAtConsume()) return false;
		section = binding;
		epoch.incrementAndGet();
		return true;
	}

	public boolean sectionUnlocked() {
		return sectionValid();
	}

	public boolean sectionOpenNow() {
		return sectionValidLockFree();
	}

	public void addSectionClosedListener(Runnable r) {
		sectionClosedListeners.addIfAbsent(r);
	}

	public void removeSectionClosedListener(Runnable r) {
		sectionClosedListeners.remove(r);
	}

	public void lockSection() {
		forgetAll();
	}

	public List<WalletRecord> wallets() throws Exception {
		requireSection();
		Set<String> hidden = new HashSet<>();
		synchronized (MOVES) {
			heal();
			hidden.addAll(pendingMoves().values());
		}
		List<WalletRecord> out = new ArrayList<>();
		for (WalletRecord w : store.listWallets()) {
			if (w.coin == WalletCoin.ETH && !hidden.contains(w.id)) out.add(w);
		}
		return out;
	}

	public String displayName(WalletRecord wallet) {
		return settings.displayName(wallet.id, wallet.name);
	}

	public void rename(String walletId, String name) throws Exception {
		requireSection();
		if (name.isEmpty() || name.indexOf('\n') >= 0) {
			throw new IllegalArgumentException("name");
		}
		record(walletId);
		settings.saveDisplayName(walletId, name);
	}

	public char[] newPhrase() throws Exception {
		requireSection();
		return EthWalletSetup.newPhrase();
	}

	public String create(String name, char[] mnemonic,
			@Nullable char[] password) throws Exception {
		try {
			requireSection();
			String id = EthWalletSetup.create(store, settings, name, mnemonic,
					password, null);
			journals.writeHistory(id, EthHistory.fresh(BigInteger.ZERO));
			return id;
		} finally {
			Arrays.fill(mnemonic, '\0');
			wipe(password);
		}
	}

	public String restore(String name, char[] mnemonic,
			@Nullable char[] password, @Nullable Long fromDateMs)
			throws Exception {
		try {
			requireSection();
			BigInteger start = startFor(fromDateMs);
			return EthWalletSetup.create(store, settings, name, mnemonic,
					password, start);
		} finally {
			Arrays.fill(mnemonic, '\0');
			wipe(password);
		}
	}

	public String reuseBitcoinPhrase(String bitcoinWalletId,
			char[] bitcoinSectionCredential, @Nullable char[] bitcoinPassword,
			String name, @Nullable char[] password, @Nullable Long fromDateMs)
			throws Exception {
		char[] mnemonic = null;
		try {
			requireSection();
			WalletRecord source = null;
			for (WalletRecord w : store.listWallets()) {
				if (w.id.equals(bitcoinWalletId)) source = w;
			}
			if (source == null || source.coin != WalletCoin.BTC) {
				throw new IllegalArgumentException("not a Bitcoin wallet");
			}
			if (!verifyBitcoin(bitcoinSectionCredential)) {
				throw new EthWalletException(sectionValid()
						? EthWalletException.Reason.WRONG_PASSWORD
						: EthWalletException.Reason.SESSION_INVALIDATED);
			}
			try {
				mnemonic = store.loadMnemonicChars(bitcoinWalletId,
						bitcoinPassword);
			} catch (Exception e) {
				throw new EthWalletException(
						bitcoinPassword == null || bitcoinPassword.length == 0
								? EthWalletException.Reason.EMPTY_PASSWORD
								: EthWalletException.Reason.WRONG_PASSWORD);
			}
			if (source.hasPassword && (password == null
					|| bitcoinPassword == null
					|| password.length < bitcoinPassword.length)) {
				throw new EthWalletException(
						EthWalletException.Reason.WEAK_PASSWORD);
			}
			BigInteger start = startFor(fromDateMs);
			requireSection();
			return EthWalletSetup.create(store, settings, name, mnemonic,
					password, start);
		} finally {
			if (mnemonic != null) Arrays.fill(mnemonic, '\0');
			Arrays.fill(bitcoinSectionCredential, '\0');
			wipe(bitcoinPassword);
			wipe(password);
		}
	}

	private boolean verifyBitcoin(char[] value) throws Exception {
		synchronized (bitcoinCredential) {
			bitcoinCredential.restoreFailures();
			if (!bitcoinCredential.exists() || bitcoinCredential.isThrottled()) {
				Arrays.fill(value, '\0');
				return false;
			}
			boolean ok = bitcoinCredential.matches(value);
			if (ok) {
				bitcoinCredential.recordSuccess();
			} else if (bitcoinCredential.recordFailure()) {
				forgetAll();
			} else {
				gate.invalidateActive();
			}
			return ok;
		}
	}

	@Nullable
	private BigInteger startFor(@Nullable Long fromDateMs)
			throws EthWalletException {
		if (fromDateMs == null) return null;
		byte[] r = new byte[16];
		new SecureRandom().nextBytes(r);
		StringBuilder id = new StringBuilder("setup-");
		for (byte b : r) id.append(String.format("%02x", b & 0xff));
		EthNetworkSource probe = newSource(id.toString());
		try {
			BigInteger head = probe.head();
			return EthWalletSetup.blockForDate(fromDateMs, head,
					wallClock.getAsLong());
		} catch (EthSourceException e) {
			throw EthWallet.sourceFailure(e);
		}
	}

	private static final class Checked {

		final String walletId;
		final EthAddress address;
		final WalletLockHooks.LockBinding binding;

		Checked(String walletId, EthAddress address,
				WalletLockHooks.LockBinding binding) {
			this.walletId = walletId;
			this.address = address;
			this.binding = binding;
		}
	}

	public EthBalances openChecked(String walletId, @Nullable char[] password)
			throws Exception {
		try {
			return open(walletId, password, true);
		} finally {
			wipe(password);
		}
	}

	private EthBalances open(String walletId, @Nullable char[] password,
			boolean check) throws Exception {
		requireSection();
		WalletLockHooks.LockBinding binding = section;
		long at = epoch.get();
		synchronized (MOVES) {
			heal();
			requireSettled(walletId);
		}
		WalletRecord record = record(walletId);
		EthAddress address = settings.address(walletId);
		if (address == null) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		}
		Checked proof = null;
		if (check && record.hasPassword) {
			if (password == null || password.length == 0) {
				throw new EthWalletException(
						EthWalletException.Reason.EMPTY_PASSWORD);
			}
			EthAddress verified = EthWalletSetup.verifiedAddress(store,
					settings, walletId, password);
			if (binding == null || !verified.equals(address)) {
				throw new EthWalletException(binding == null
						? EthWalletException.Reason.SESSION_INVALIDATED
						: EthWalletException.Reason.ADDRESS_MISMATCH);
			}
			proof = new Checked(walletId, verified, binding);
		}
		EthWallet existing;
		synchronized (lock) {
			existing = open.get(walletId);
		}
		Set<WalletBalanceCache.Asset> hiddenNow = settings.hiddenTokens(walletId);
		if (existing != null && existing.address().equals(address)) {
			existing.setHiddenTokens(hiddenNow);
			synchronized (lock) {
				requireSectionAt(at);
				requireBinding(proof);
				current = walletId;
				checked = proof;
				epoch.incrementAndGet();
			}
			return existing.balances();
		}
		EthNetworkSource source = newSource(walletId);
		EthWallet wallet = new EthWallet(walletId, address, source, journals,
				cache, settings.startBlock(walletId), wallClock,
				this::sectionValid, together);
		wallet.setHiddenTokens(hiddenNow);
		synchronized (lock) {
			requireSectionAt(at);
			requireBinding(proof);
			open.put(walletId, wallet);
			sources.put(walletId, source);
			current = walletId;
			checked = proof;
			epoch.incrementAndGet();
		}
		return wallet.balances();
	}

	private void requireBinding(@Nullable Checked proof)
			throws EthWalletException {
		if (proof != null && proof.binding != section) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	public void close() {
		synchronized (lock) {
			stopPollingLocked();
			current = null;
			checked = null;
			epoch.incrementAndGet();
		}
		gate.invalidateActive();
	}

	@Nullable
	public String openWalletId() {
		return sectionValid() ? current : null;
	}

	public Set<WalletBalanceCache.Asset> hiddenTokens(String walletId)
			throws Exception {
		requireSection();
		record(walletId);
		return settings.hiddenTokens(walletId);
	}

	public List<WalletBalanceCache.Asset> shownAssets(String walletId)
			throws Exception {
		Set<WalletBalanceCache.Asset> hidden = hiddenTokens(walletId);
		List<WalletBalanceCache.Asset> out = new ArrayList<>();
		out.add(WalletBalanceCache.Asset.ETH);
		for (EthTokens.Token t : EthTokens.shown(hidden)) out.add(t.asset);
		return Collections.unmodifiableList(out);
	}

	public List<TokenState> tokenStates(String walletId) throws Exception {
		Set<WalletBalanceCache.Asset> hidden = hiddenTokens(walletId);
		Map<WalletBalanceCache.Asset, BigInteger> known =
				lastKnownNonZeroBalances(walletId);
		EthJournalStore.Status status = journals.read(walletId);
		List<TokenState> out = new ArrayList<>();
		for (EthTokens.Token t : EthTokens.enabled()) {
			boolean unmined = !status.usable();
			if (status.usable()) {
				for (EthJournal.Record r : status.journal.records()) {
					if (r.asset == t.asset && r.state.unmined()) unmined = true;
				}
			}
			out.add(new TokenState(t.asset, !hidden.contains(t.asset),
					known.containsKey(t.asset), unmined));
		}
		return Collections.unmodifiableList(out);
	}

	public Set<WalletBalanceCache.Asset> setTokenShown(String walletId,
			WalletBalanceCache.Asset asset, boolean shown) throws Exception {
		requireSection();
		if (!EthTokens.hideable(asset)) {
			throw new IllegalArgumentException("asset");
		}
		Set<WalletBalanceCache.Asset> next =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		Map<WalletBalanceCache.Asset, BigInteger> remember =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		if (!shown) {
			BigInteger v = lastKnownNonZeroBalances(walletId).get(asset);
			if (v != null) remember.put(asset, v);
		}
		synchronized (MOVES) {
			heal();
			requireSettled(walletId);
			record(walletId);
			next.addAll(settings.hiddenTokens(walletId));
			if (shown) next.remove(asset);
			else next.add(asset);
			settings.saveHiddenTokens(walletId, next, remember);
		}
		EthWallet w;
		synchronized (lock) {
			w = open.get(walletId);
		}
		if (w != null) w.setHiddenTokens(next);
		requireSection();
		return Collections.unmodifiableSet(next);
	}

	public EthBalances balances(String walletId) throws EthWalletException {
		return wallet(walletId).balances();
	}

	public EthBalances refreshBalances(String walletId)
			throws EthWalletException {
		EthWallet w = wallet(walletId);
		EthBalances b = w.refreshBalances();
		if (w.refreshedNow()) markRefreshed(walletId);
		return b;
	}

	public EthJournal poll(String walletId) throws EthWalletException {
		EthWallet w = wallet(walletId);
		return w.poll(w.takeFreshHead());
	}

	private void markRefreshed(String walletId) {
		long now = wallClock.getAsLong();
		synchronized (lock) {
			if (open.containsKey(walletId)) refreshedAt.put(walletId, now);
		}
	}

	private long untilStale(String walletId) {
		Long last = refreshedAt.get(walletId);
		long now = wallClock.getAsLong();
		if (last == null || now < last || now - last >= REFRESH_FRESH_MS) {
			return 0;
		}
		return REFRESH_FRESH_MS - (now - last);
	}

	public boolean refreshIfStale(String walletId) {
		synchronized (lock) {
			if (!walletId.equals(polling) || listener == null) return false;
			if (runningGeneration == pollGeneration) return true;
			if (untilStale(walletId) > 0) return false;
			Cancellable t = pollTask;
			if (t != null) t.cancel();
			long gen = ++pollGeneration;
			pollTask = scheduler.schedule(() -> pollOnce(gen), 0);
			return true;
		}
	}

	public long lastVerifiedAt(String walletId) {
		synchronized (lock) {
			if (!open.containsKey(walletId)) return 0L;
			Long at = refreshedAt.get(walletId);
			return at == null ? 0L : at;
		}
	}

	@Nullable
	public Outcome lastOutcome(String walletId) {
		synchronized (lock) {
			return open.containsKey(walletId) ? outcomes.get(walletId) : null;
		}
	}

	public boolean refreshNow(String walletId) {
		synchronized (lock) {
			if (!walletId.equals(polling) || listener == null) return false;
			if (runningGeneration == pollGeneration) {
				if (pastRead) again = true;
				return true;
			}
			Cancellable t = pollTask;
			if (t != null) t.cancel();
			long gen = ++pollGeneration;
			pollTask = scheduler.schedule(() -> pollOnce(gen), 0);
			return true;
		}
	}

	public EthSendPlan prepare(String walletId, EthWallet.SendRequest request,
			String currency) throws EthWalletException {
		EthSendPlan plan = wallet(walletId).prepare(request, freshRates(),
				currency);
		requireDistinctSender(walletId);
		return plan;
	}

	public BigInteger maxEth(String walletId, @Nullable String destination,
			boolean fast, boolean swap) throws EthWalletException {
		return wallet(walletId).maxEth(destination, fast, swap);
	}

	public EthAddress storedAddress(String walletId) throws Exception {
		requireSection();
		record(walletId);
		EthAddress a = settings.address(walletId);
		if (a == null) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		}
		return a;
	}

	public byte[] code(String walletId, EthAddress address)
			throws EthWalletException {
		EthWallet w = wallet(walletId);
		return w.code(address);
	}

	public EthSendPlan prepareRouterDeposit(String walletId,
			EthWallet.RouterDeposit deposit) throws EthWalletException {
		EthSendPlan plan = wallet(walletId).prepareRouterDeposit(deposit);
		requireDistinctSender(walletId);
		return plan;
	}

	public void dropAuthorization() {
		gate.invalidateActive();
	}

	public EthSendPlan prepareSpeedUp(String walletId, byte[] txHash)
			throws EthWalletException {
		EthSendPlan plan = wallet(walletId).prepareSpeedUp(txHash);
		requireDistinctSender(walletId);
		return plan;
	}

	public EthSendPlan prepareCancel(String walletId, byte[] txHash)
			throws EthWalletException {
		EthSendPlan plan = wallet(walletId).prepareCancel(txHash);
		requireDistinctSender(walletId);
		return plan;
	}

	public boolean sendOperatorDistinct(String walletId)
			throws EthWalletException {
		wallet(walletId);
		EthNetworkSource s;
		synchronized (lock) {
			s = sources.get(walletId);
		}
		return s != null && s.sendOperatorDistinct();
	}

	@Nullable
	public EthEndpoint sendEndpoint(String walletId) throws EthWalletException {
		wallet(walletId);
		EthNetworkSource s;
		synchronized (lock) {
			s = sources.get(walletId);
		}
		return s == null ? null : s.sendEndpoint();
	}

	private void requireDistinctSender(String walletId)
			throws EthWalletException {
		if (!sendOperatorDistinct(walletId)) {
			throw new EthWalletException(
					EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT);
		}
	}

	public EthSendGate.Authorization authorize(EthSendPlan plan,
			char[] credentialValue, @Nullable char[] walletPassword)
			throws EthWalletException {
		try {
			wallet(plan.walletId());
		} catch (EthWalletException e) {
			Arrays.fill(credentialValue, '\0');
			wipe(walletPassword);
			throw e;
		}
		if (!verify(credentialValue)) {
			wipe(walletPassword);
			throw new EthWalletException(sectionValid()
					? EthWalletException.Reason.WRONG_PASSWORD
					: EthWalletException.Reason.SESSION_INVALIDATED);
		}
		return gate.authorize(plan, walletPassword);
	}

	public EthWallet.SendResult send(EthSendGate.Authorization auth,
			EthSendPlan plan) throws EthWalletException {
		EthWallet w;
		try {
			w = wallet(plan.walletId());
			requireDistinctSender(plan.walletId());
		} catch (EthWalletException e) {
			gate.invalidateActive();
			throw e;
		}
		return w.send(gate, auth, plan);
	}

	public List<EthWallet.HistoryRow> history(String walletId)
			throws EthWalletException {
		return wallet(walletId).history();
	}

	public long blockTime(String walletId, BigInteger block)
			throws EthWalletException, EthSourceException {
		return wallet(walletId).blockTime(block);
	}

	public List<EthAddress> knownAddresses(String walletId)
			throws EthWalletException {
		return wallet(walletId).knownAddresses();
	}

	public EthAddress receiveAddress(String walletId) throws Exception {
		requireSection();
		if (!record(walletId).hasPassword) {
			return EthWalletSetup.verifiedAddress(store, settings, walletId,
					null);
		}
		EthAddress stored = settings.address(walletId);
		synchronized (lock) {
			if (!sectionValidLockFree()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			Checked proof = checked;
			if (proof == null || !proof.walletId.equals(walletId)
					|| !walletId.equals(current)
					|| proof.binding != section) {
				throw new EthWalletException(
						EthWalletException.Reason.OPEN_AGAIN);
			}
			if (stored == null || !stored.equals(proof.address)) {
				throw new EthWalletException(
						EthWalletException.Reason.ADDRESS_MISMATCH);
			}
			return proof.address;
		}
	}

	public EthAddress checkedAddress(String walletId, @Nullable char[] password)
			throws Exception {
		try {
			requireSection();
			WalletLockHooks.LockBinding binding = section;
			synchronized (MOVES) {
				requireSettled(walletId);
			}
			boolean needsPassword = record(walletId).hasPassword;
			if (needsPassword && (password == null || password.length == 0)) {
				throw new EthWalletException(
						EthWalletException.Reason.EMPTY_PASSWORD);
			}
			EthAddress verified = EthWalletSetup.verifiedAddress(store, settings,
					walletId, needsPassword ? password : null);
			if (binding == null || binding != section || !sectionValid()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			return verified;
		} finally {
			wipe(password);
		}
	}

	@Nullable
	public EthSettings.Cached rates() {
		return settings.cachedRates();
	}

	@Nullable
	public EthPrice.Rates refreshRates(String walletId)
			throws EthWalletException {
		wallet(walletId);
		List<WalletBalanceCache.Asset> assets = new ArrayList<>();
		assets.add(WalletBalanceCache.Asset.ETH);
		for (EthTokens.Token t : EthTokens.enabled()) assets.add(t.asset);
		EthPrice.Rates r = EthPrice.fetch(
				EthNetworkSource.priceFetcher(walletId, gets), assets);
		long now = wallClock.getAsLong();
		long next = now + PRICE_EVERY_MS
				+ jitter.applyAsLong(PRICE_EVERY_MS / 2);
		synchronized (lock) {
			nextPriceAt.put(walletId, next);
		}
		if (r == null || !sectionValid()) return null;
		return settings.saveRates(r, now);
	}

	@Nullable
	public EthPrice.Rates freshRates() {
		return ratesWithin(RATES_FRESH_MS);
	}

	@Nullable
	public EthPrice.Rates lastKnownRates() {
		return ratesWithin(RATES_LAST_KNOWN_MS);
	}

	@Nullable
	private EthPrice.Rates ratesWithin(long limit) {
		EthSettings.Cached c = settings.cachedRates();
		if (c == null) return null;
		long age = wallClock.getAsLong() - c.at;
		return age >= 0 && age <= limit ? c.rates : null;
	}

	public EthEndpointConfig nodeConfig() throws EthWalletException {
		requireSection();
		return config();
	}

	public void saveNodeConfig(EthEndpointConfig next) throws Exception {
		requireSection();
		next.save(store);
		synchronized (lock) {
			config = null;
			health = renewedHealth(true);
			epoch.incrementAndGet();
		}
		gate.invalidateActive();
	}

	public EthEndpointConfig.Health.State nodeState(EthEndpoint endpoint) {
		return health.state(endpoint);
	}

	public EthEndpointConfig.Health.State checkNode(EthEndpoint endpoint)
			throws EthWalletException {
		requireSection();
		return health.check(reads, endpoint);
	}

	public EthNodeStatus nodeStatus() throws EthWalletException {
		requireSection();
		return EthSourcePool.status(config(), health, keptApart());
	}

	public EthNodeStatus checkedNodeStatus() throws EthWalletException {
		requireSection();
		EthEndpointConfig cfg = config();
		EthEndpointConfig.Health h = health;
		List<EthEndpoint> apart = keptApart();
		List<Runnable> checks = new ArrayList<>();
		for (EthEndpoint e : EthSourcePool.probesDue(cfg, h, apart)) {
			checks.add(() -> {
				if (!h.retired()) h.check(reads, e);
			});
		}
		for (int from = 0; from < checks.size();
				from += EthTogether.MAX_QUESTIONS) {
			together.run(checks.subList(from, Math.min(checks.size(),
					from + EthTogether.MAX_QUESTIONS)));
		}
		requireSection();
		return EthSourcePool.status(config(), health, keptApart());
	}

	public String changePassword(String walletId, char[] oldPassword,
			char[] newPassword) throws Exception {
		char[] mnemonic = null;
		try {
			requireSection();
			synchronized (MOVES) {
				heal();
				requireSettled(walletId);
				WalletRecord record = record(walletId);
				if (!record.hasPassword) {
					if (oldPassword.length == 0) {
						throw new EthWalletException(
								EthWalletException.Reason.EMPTY_PASSWORD);
					}
					if (!verify(oldPassword)) {
						throw new EthWalletException(sectionValid()
								? EthWalletException.Reason.WRONG_PASSWORD
								: EthWalletException.Reason
										.SESSION_INVALIDATED);
					}
					requireSection();
				}
				try {
					mnemonic = store.loadMnemonicChars(walletId,
							record.hasPassword ? oldPassword : null);
				} catch (Exception e) {
					throw new EthWalletException(oldPassword.length == 0
							? EthWalletException.Reason.EMPTY_PASSWORD
							: EthWalletException.Reason.WRONG_PASSWORD);
				}
				EthAddress stored = settings.address(walletId);
				EthAddress derived;
				try {
					derived = EthKeys.address(mnemonic);
				} catch (GeneralSecurityException | RuntimeException e) {
					derived = null;
				}
				if (stored == null || !stored.equals(derived)) {
					throw new EthWalletException(
							EthWalletException.Reason.ADDRESS_MISMATCH);
				}
				boolean wasCurrent;
				EthWallet dropped;
				synchronized (lock) {
					wasCurrent = walletId.equals(current);
					if (walletId.equals(polling)) stopPollingLocked();
					dropped = open.remove(walletId);
					sources.remove(walletId);
					if (wasCurrent) {
						current = null;
						checked = null;
					}
					epoch.incrementAndGet();
				}
				gate.invalidateActive();
				if (dropped != null) dropped.close();
				String newId = store.createWallet(WalletCoin.ETH, record.name,
						mnemonic, newPassword);
				try {
					writeMove(walletId, newId);
				} catch (Exception e) {
					try {
						store.deleteWallet(newId);
						clearMove(walletId);
					} catch (Exception ignored) {
					}
					reopen(dropped, walletId, wasCurrent);
					throw new EthWalletException(
							EthWalletException.Reason.STORAGE_FAILED);
				}
				try {
					journals.copy(walletId, newId);
					if (!settings.copy(walletId, newId)) {
						throw new IllegalStateException("settings");
					}
					copyFeeBaseline(walletId, newId);
					store.deleteWallet(walletId);
				} catch (Exception e) {
					try {
						healOne(walletId, newId);
					} catch (Exception ignored) {
					}
					if (exists(walletId) || !exists(newId)) {
						reopen(dropped, walletId, wasCurrent);
						throw new EthWalletException(
								EthWalletException.Reason.STORAGE_FAILED);
					}
				}
				try {
					dropOld(walletId);
				} catch (Exception ignored) {
				}
				reopen(dropped, newId, wasCurrent);
				return newId;
			}
		} finally {
			if (mnemonic != null) Arrays.fill(mnemonic, '\0');
			Arrays.fill(oldPassword, '\0');
			Arrays.fill(newPassword, '\0');
		}
	}

	private void reopen(@Nullable EthWallet dropped, String walletId,
			boolean wasCurrent) {
		if (dropped == null) return;
		try {
			String before;
			Checked proof;
			synchronized (lock) {
				before = current;
				proof = checked;
			}
			open(walletId, null, false);
			if (!wasCurrent) {
				synchronized (lock) {
					current = before;
					checked = proof;
					epoch.incrementAndGet();
				}
			}
		} catch (Exception ignored) {
		}
	}

	private void dropOld(String from) throws Exception {
		journals.remove(from);
		settings.removeWallet(from);
		removeFee(from);
		if (cache != null) cache.forget(from);
		clearMove(from);
	}

	private void heal() throws Exception {
		for (Map.Entry<String, String> m : pendingMoves().entrySet()) {
			try {
				healOne(m.getKey(), m.getValue());
			} catch (Exception ignored) {
			}
		}
	}

	private void healOne(String from, String to) throws Exception {
		if (!to.equals(pendingMoves().get(from))) return;
		dropOpen(from);
		dropOpen(to);
		boolean fromExists = exists(from);
		boolean toExists = exists(to);
		if (toExists && !fromExists) {
			dropOld(from);
			return;
		}
		if (!toExists) {
			if (fromExists) {
				journals.remove(to);
				settings.removeWallet(to);
				removeFee(to);
			}
			clearMove(from);
			return;
		}
		if (!holdsJournal(from) && holdsJournal(to)) {
			journals.copy(from, to);
			if (!settings.copy(from, to)) {
				throw new IllegalStateException("settings");
			}
			copyFeeBaseline(from, to);
			store.deleteWallet(from);
			dropOld(from);
			return;
		}
		journals.remove(to);
		if (holdsJournal(to)) throw new IllegalStateException("journal");
		settings.removeWallet(to);
		removeFee(to);
		store.deleteWallet(to);
		clearMove(from);
	}

	private void dropOpen(String walletId) {
		EthWallet w;
		synchronized (lock) {
			w = open.remove(walletId);
			if (w == null) return;
			if (walletId.equals(polling)) stopPollingLocked();
			sources.remove(walletId);
			nextPriceAt.remove(walletId);
			outcomes.remove(walletId);
			if (walletId.equals(current)) {
				current = null;
				checked = null;
			}
			epoch.incrementAndGet();
		}
		gate.invalidateActive();
		w.close();
	}

	private void requireSettled(String walletId) throws Exception {
		for (Map.Entry<String, String> m : pendingMoves().entrySet()) {
			if (m.getKey().equals(walletId) || m.getValue().equals(walletId)) {
				throw new EthWalletException(
						EthWalletException.Reason.MIGRATION_PENDING);
			}
		}
	}

	private boolean holdsJournal(String walletId) throws Exception {
		byte[] raw = EthQuiet.call(store, () -> store.readWalletSecret(walletId,
				EthJournalStore.JOURNAL_ITEM));
		if (raw == null) return false;
		Arrays.fill(raw, (byte) 0);
		return true;
	}

	private boolean exists(String walletId) throws Exception {
		for (WalletRecord w : store.listWallets()) {
			if (w.id.equals(walletId) && w.coin == WalletCoin.ETH) return true;
		}
		return false;
	}

	private Map<String, String> pendingMoves() throws Exception {
		Map<String, String> out = new HashMap<>();
		JSONObject moves = moveSection(readSettings());
		if (moves == null) throw new IllegalStateException("move");
		Iterator<String> keys = moves.keys();
		while (keys.hasNext()) {
			String from = keys.next();
			Object to = moves.get(from);
			if (!(to instanceof String) || ((String) to).isEmpty()) {
				throw new IllegalStateException("move");
			}
			out.put(from, (String) to);
		}
		return out;
	}

	@Nullable
	private static JSONObject moveSection(JSONObject root) throws Exception {
		if (!root.has(EthSettings.SECTION)) return new JSONObject();
		Object eth = root.get(EthSettings.SECTION);
		if (!(eth instanceof JSONObject)) return null;
		JSONObject e = (JSONObject) eth;
		if (!e.has(MOVE_KEY)) return new JSONObject();
		Object m = e.get(MOVE_KEY);
		return m instanceof JSONObject ? (JSONObject) m : null;
	}

	private void writeMove(String from, String to) throws Exception {
		synchronized (store.settingsMonitor()) {
			JSONObject root = readSettings();
			JSONObject moves = moveSection(root);
			if (moves == null) throw new IllegalStateException("move");
			moves.put(from, to);
			putMoves(root, moves);
			JSONObject back = moveSection(readSettings());
			if (back == null || !to.equals(back.optString(from, null))) {
				throw new IllegalStateException("move");
			}
		}
	}

	private void clearMove(String from) throws Exception {
		synchronized (store.settingsMonitor()) {
			JSONObject root = readSettings();
			JSONObject moves = moveSection(root);
			if (moves == null) throw new IllegalStateException("move");
			if (!moves.has(from)) return;
			moves.remove(from);
			putMoves(root, moves);
		}
	}

	private void putMoves(JSONObject root, JSONObject moves) throws Exception {
		JSONObject eth = root.optJSONObject(EthSettings.SECTION);
		if (eth == null) eth = new JSONObject();
		if (moves.length() == 0) {
			eth.remove(MOVE_KEY);
		} else {
			eth.put(MOVE_KEY, moves);
		}
		root.put(EthSettings.SECTION, eth);
		EthQuiet.write(store, root.toString());
	}

	public Map<WalletBalanceCache.Asset, BigInteger> lastKnownNonZeroBalances(
			String walletId) throws Exception {
		requireSection();
		record(walletId);
		List<Map<WalletBalanceCache.Asset, BigInteger>> known =
				new ArrayList<>();
		known.add(settings.hiddenAmounts(walletId));
		if (cache != null) {
			WalletBalanceCache.Seen seen = cache.read(walletId);
			if (seen != null && seen.hasAssets()) known.add(seen.assets());
		}
		EthWallet w;
		synchronized (lock) {
			w = open.get(walletId);
		}
		if (w != null) known.add(w.lastKnownBalances().amounts());
		Map<WalletBalanceCache.Asset, BigInteger> out =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Map<WalletBalanceCache.Asset, BigInteger> m : known) {
			for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
					: m.entrySet()) {
				if (e.getValue() != null && e.getValue().signum() != 0) {
					out.put(e.getKey(), e.getValue());
				}
			}
		}
		return out;
	}

	public DeleteFunds fundsBeforeDelete(String walletId) throws Exception {
		Map<WalletBalanceCache.Asset, BigInteger> known =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		known.putAll(lastKnownNonZeroBalances(walletId));
		Set<WalletBalanceCache.Asset> hidden = settings.hiddenTokens(walletId);
		if (hidden.isEmpty()) return new DeleteFunds(known, false);
		EthWallet w;
		synchronized (lock) {
			w = open.get(walletId);
		}
		if (w == null) return new DeleteFunds(known, true);
		Map<WalletBalanceCache.Asset, BigInteger> fresh;
		try {
			fresh = w.hiddenBalancesNow();
		} catch (EthWalletException | RuntimeException e) {
			requireSection();
			return new DeleteFunds(known, true);
		}
		requireSection();
		if (!fresh.keySet().containsAll(hidden)) {
			return new DeleteFunds(known, true);
		}
		for (WalletBalanceCache.Asset a : hidden) {
			BigInteger v = fresh.get(a);
			if (v != null && v.signum() > 0) known.put(a, v);
			else known.remove(a);
		}
		try {
			settings.rememberHiddenAmounts(walletId, fresh);
		} catch (Exception ignored) {
		}
		return new DeleteFunds(known, false);
	}

	public void delete(String walletId, char[] sectionCredential,
			@Nullable char[] walletPassword, boolean acknowledgePending)
			throws Exception {
		char[] mnemonic = null;
		try {
			requireSection();
			synchronized (MOVES) {
				heal();
				requireSettled(walletId);
				WalletRecord record = record(walletId);
				if (!acknowledgePending) requireNothingPending(walletId);
				if (!verify(sectionCredential)) {
					throw new EthWalletException(sectionValid()
							? EthWalletException.Reason.WRONG_PASSWORD
							: EthWalletException.Reason.SESSION_INVALIDATED);
				}
				if (record.hasPassword) {
					try {
						mnemonic = store.loadMnemonicChars(walletId,
								walletPassword);
					} catch (Exception e) {
						throw new EthWalletException(walletPassword == null
								|| walletPassword.length == 0
								? EthWalletException.Reason.EMPTY_PASSWORD
								: EthWalletException.Reason.WRONG_PASSWORD);
					}
					EthAddress stored = settings.address(walletId);
					if (stored != null) {
						EthAddress derived;
						try {
							derived = EthKeys.address(mnemonic);
						} catch (GeneralSecurityException | RuntimeException e) {
							derived = null;
						}
						if (!stored.equals(derived)) {
							throw new EthWalletException(
									EthWalletException.Reason.ADDRESS_MISMATCH);
						}
					}
				}
				requireSection();
				EthWallet dropped;
				synchronized (EthJournalStore.lockFor(walletId)) {
					if (!acknowledgePending) requireNothingPending(walletId);
					synchronized (lock) {
						if (walletId.equals(polling)) stopPollingLocked();
						dropped = open.remove(walletId);
						sources.remove(walletId);
						nextPriceAt.remove(walletId);
						refreshedAt.remove(walletId);
						outcomes.remove(walletId);
						if (walletId.equals(current)) {
							current = null;
							checked = null;
						}
						epoch.incrementAndGet();
					}
					if (dropped != null) dropped.close();
				}
				gate.invalidateActive();
				if (dropped != null) dropped.forgetMemory();
				EthWalletSetup.delete(store, settings, journals, cache, walletId);
				removeFeeBaseline(walletId);
			}
		} finally {
			if (mnemonic != null) Arrays.fill(mnemonic, '\0');
			Arrays.fill(sectionCredential, '\0');
			wipe(walletPassword);
		}
	}

	private void requireNothingPending(String walletId)
			throws EthWalletException {
		EthJournalStore.Status status = journals.read(walletId);
		if (!status.usable()) {
			throw new EthWalletException(
					EthWalletException.Reason.JOURNAL_UNREADABLE);
		}
		if (status.journal.hasUnmined() || !status.journal.active().isEmpty()) {
			throw new EthWalletException(
					EthWalletException.Reason.PENDING_TRANSACTIONS);
		}
	}

	public void startPolling(String walletId, Listener l)
			throws EthWalletException {
		EthWallet w = wallet(walletId);
		synchronized (lock) {
			stopPollingLocked();
			polling = walletId;
			listener = l;
			readsAtStart = w.readCount();
			long gen = ++pollGeneration;
			pollTask = scheduler.schedule(() -> pollOnce(gen),
					untilStale(walletId));
		}
	}

	public void stopPolling() {
		synchronized (lock) {
			stopPollingLocked();
		}
	}

	private void stopPollingLocked() {
		pollGeneration++;
		Cancellable t = pollTask;
		pollTask = null;
		polling = null;
		listener = null;
		readsAtStart = -1;
		if (t != null) t.cancel();
	}

	void pollOnce(long gen) {
		String id;
		Listener l;
		long since;
		synchronized (lock) {
			if (gen != pollGeneration || polling == null || listener == null) {
				return;
			}
			id = polling;
			l = listener;
			runningGeneration = gen;
			pastRead = false;
			again = false;
			since = readsAtStart;
			readsAtStart = -1;
		}
		try {
			cycle(gen, id, l, since);
		} finally {
			synchronized (lock) {
				if (runningGeneration == gen) runningGeneration = -1;
			}
		}
	}

	private boolean superseded(long gen) {
		synchronized (lock) {
			return gen != pollGeneration;
		}
	}

	private void cycle(long gen, String id, Listener l, long since) {
		boolean[] verified = new boolean[1];
		Outcome outcome;
		try {
			outcome = work(gen, id, l, since, verified);
			if (outcome == null) return;
		} catch (RuntimeException e) {
			if (superseded(gen)) return;
			outcome = verified[0] ? Outcome.VERIFIED : Outcome.FAILED;
		}
		long verifiedAt = ended(id, outcome);
		try {
			l.onRefreshing(id, false);
		} catch (RuntimeException ignored) {
		}
		try {
			l.onCycleEnded(id, outcome, verifiedAt);
		} catch (RuntimeException ignored) {
		}
		boolean postponed = outcome == Outcome.POSTPONED;
		if (!postponed) receipts(gen, id, l);
		synchronized (lock) {
			if (runningGeneration == gen) runningGeneration = -1;
			if (gen != pollGeneration || polling == null) return;
			long delay = again ? 0L : postponed ? RETRY_AFTER_YIELD_MS
					: POLL_BASE_MS + jitter.applyAsLong(POLL_JITTER_MS);
			again = false;
			pollTask = scheduler.schedule(() -> pollOnce(gen), delay);
		}
	}

	private long ended(String id, Outcome outcome) {
		synchronized (lock) {
			if (!open.containsKey(id)) return 0L;
			outcomes.put(id, outcome);
			Long at = refreshedAt.get(id);
			return at == null ? 0L : at;
		}
	}

	private void receipts(long gen, String id, Listener l) {
		try {
			EthWallet w = wallet(id);
			if (superseded(gen) || !sectionValid()) return;
			if (!w.resolveReceipts()) return;
			if (superseded(gen) || !sectionValid()) return;
			l.onPolled(id, w.balances());
		} catch (EthWalletException | RuntimeException ignored) {
		}
	}

	@Nullable
	private Outcome work(long gen, String id, Listener l, long since,
			boolean[] verified) {
		EthWallet w;
		try {
			w = wallet(id);
		} catch (EthWalletException e) {
			stopPolling();
			return null;
		}
		if (superseded(gen)) return null;
		l.onRefreshing(id, true);
		EthWallet.Pass<EthBalances> read = w.backgroundBalances(since);
		if (!read.gaveWay && w.refreshedNow()) {
			markRefreshed(id);
			verified[0] = true;
		}
		if (superseded(gen)) return null;
		if (!sectionValid()) {
			stopPolling();
			return null;
		}
		EthBalances b = read.value;
		if (read.gaveWay || b == null) return Outcome.POSTPONED;
		synchronized (lock) {
			if (runningGeneration == gen) pastRead = true;
		}
		l.onPolled(id, b);
		boolean gave = false;
		try {
			BigInteger head = w.takeFreshHead();
			gave = w.backgroundTrack().gaveWay
					|| w.backgroundScan(head).gaveWay;
		} catch (EthWalletException | RuntimeException ignored) {
		}
		boolean priceDue;
		synchronized (lock) {
			Long due = nextPriceAt.get(id);
			priceDue = due == null || wallClock.getAsLong() >= due;
		}
		if (priceDue && !gave) {
			try {
				refreshRates(id);
			} catch (EthWalletException | RuntimeException ignored) {
			}
		}
		if (superseded(gen)) return null;
		if (!sectionValid()) {
			stopPolling();
			return null;
		}
		l.onPolled(id, w.balances());
		if (gave) return Outcome.POSTPONED;
		return verified[0] ? Outcome.VERIFIED : Outcome.FAILED;
	}

	private void forgetAll() {
		List<EthWallet> dropped;
		synchronized (lock) {
			stopPollingLocked();
			section = null;
			current = null;
			checked = null;
			epoch.incrementAndGet();
			dropped = new ArrayList<>(open.values());
			open.clear();
			sources.clear();
			config = null;
			health = renewedHealth(false);
			nextPriceAt.clear();
			refreshedAt.clear();
			outcomes.clear();
		}
		gate.invalidateActive();
		if (cache != null) cache.forgetMemory();
		for (Runnable r : sectionClosedListeners) {
			try {
				r.run();
			} catch (RuntimeException ignored) {
			}
		}
		if (!dropped.isEmpty()) {
			scheduler.schedule(() -> {
				for (EthWallet w : dropped) w.forgetMemory();
			}, 0);
		}
	}

	private boolean sectionValid() {
		WalletLockHooks.LockBinding b = section;
		return b != null && vault.isUnlocked() && b.stillValidAtConsume();
	}

	private void requireSection() throws EthWalletException {
		if (!sectionValid()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	private boolean sectionValidLockFree() {
		WalletLockHooks.LockBinding b = section;
		return b != null && !vault.isLockedNow() && b.stillValidAtConsume();
	}

	private void requireSectionAt(long at) throws EthWalletException {
		if (!sectionValidLockFree() || epoch.get() != at) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	private EthWallet wallet(String walletId) throws EthWalletException {
		requireSection();
		synchronized (lock) {
			EthWallet w = open.get(walletId);
			if (w == null) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			return w;
		}
	}

	private WalletRecord record(String walletId) throws Exception {
		for (WalletRecord w : store.listWallets()) {
			if (w.id.equals(walletId) && w.coin == WalletCoin.ETH) return w;
		}
		throw new IllegalArgumentException("wallet");
	}

	private synchronized boolean verify(char[] value) {
		credential.restoreFailures();
		if (credential.isThrottled()) {
			Arrays.fill(value, '\0');
			return false;
		}
		boolean ok = credential.matches(value);
		if (ok) {
			credential.recordSuccess();
		} else if (credential.recordFailure()) {
			forgetAll();
		} else {
			gate.invalidateActive();
		}
		return ok;
	}

	private EthEndpointConfig config() {
		EthEndpointConfig c = config;
		if (c != null) return c;
		if (!vault.isUnlocked()) return EthEndpointConfig.blockedUntilConfirmed();
		c = EthEndpointConfig.load(store);
		if (!c.blocked) config = c;
		return c;
	}

	private EthNetworkSource newSource(String walletId) {
		WalletLockHooks.LockBinding opened = section;
		return new EthNetworkSource(walletId, this::config, () -> health,
				EthRpc.whileOpen(reads, () -> opened != null
						&& section == opened), sends,
				new EthFeeGuard(feeStore(walletId), wallClock::getAsLong),
				together, later, this::keptApart);
	}

	private EthEndpointConfig.Health renewedHealth(boolean sameSection) {
		EthEndpointConfig.Health old = health;
		old.retire();
		reads.closeAll();
		return sameSection ? old.successorInTheSameSession()
				: old.successor();
	}

	private List<EthEndpoint> keptApart() {
		List<EthEndpoint> out = new ArrayList<>();
		if (!vault.isUnlocked()) return out;
		com.professor.zerion.android.vault.wallet.swap.ThorEndpoints swaps =
				com.professor.zerion.android.vault.wallet.swap.ThorEndpoints
						.load(store);
		EthEndpoint a = swaps.endpointA();
		EthEndpoint b = swaps.endpointB();
		if (a != null) out.add(a);
		if (b != null) out.add(b);
		return out;
	}

	private EthFeeGuard.Store feeStore(String walletId) {
		return new EthFeeGuard.Store() {
			@Nullable
			@Override
			public String load() {
				try {
					JSONObject fee = feeSection(readSettings());
					return fee == null || !fee.has(walletId) ? null
							: fee.getString(walletId);
				} catch (Exception e) {
					return null;
				}
			}

			@Override
			public void save(String json) {
				try {
					synchronized (store.settingsMonitor()) {
						JSONObject root = readSettings();
						JSONObject fee = feeSection(root);
						if (fee == null) return;
						fee.put(walletId, json);
						writeFeeSection(root, fee);
					}
				} catch (Exception ignored) {
				}
			}
		};
	}

	private void copyFeeBaseline(String oldId, String newId) throws Exception {
		synchronized (store.settingsMonitor()) {
			JSONObject root = readSettings();
			JSONObject fee = feeSection(root);
			if (fee == null) throw new IllegalStateException("fee");
			if (!fee.has(oldId)) return;
			String value = fee.getString(oldId);
			if (fee.has(newId)) {
				if (!value.equals(fee.getString(newId))) {
					throw new IllegalStateException("fee");
				}
				return;
			}
			fee.put(newId, value);
			writeFeeSection(root, fee);
			JSONObject back = feeSection(readSettings());
			if (back == null || !value.equals(back.optString(newId, null))) {
				throw new IllegalStateException("fee");
			}
		}
	}

	private void removeFee(String walletId) throws Exception {
		synchronized (store.settingsMonitor()) {
			JSONObject root = readSettings();
			JSONObject fee = feeSection(root);
			if (fee == null) throw new IllegalStateException("fee");
			if (!fee.has(walletId)) return;
			fee.remove(walletId);
			writeFeeSection(root, fee);
		}
	}

	private void removeFeeBaseline(String walletId) {
		try {
			removeFee(walletId);
		} catch (Exception ignored) {
		}
	}

	private JSONObject readSettings() throws Exception {
		String json = EthQuiet.read(store);
		return json == null ? new JSONObject() : new JSONObject(json);
	}

	@Nullable
	private static JSONObject feeSection(JSONObject root) throws Exception {
		if (!root.has(EthSettings.SECTION)) return new JSONObject();
		Object eth = root.get(EthSettings.SECTION);
		if (!(eth instanceof JSONObject)) return null;
		JSONObject e = (JSONObject) eth;
		if (!e.has(FEE_KEY)) return new JSONObject();
		Object fee = e.get(FEE_KEY);
		return fee instanceof JSONObject ? (JSONObject) fee : null;
	}

	private void writeFeeSection(JSONObject root, JSONObject fee)
			throws Exception {
		JSONObject eth = root.optJSONObject(EthSettings.SECTION);
		if (eth == null) {
			if (root.has(EthSettings.SECTION)) return;
			eth = new JSONObject();
		}
		eth.put(FEE_KEY, fee);
		root.put(EthSettings.SECTION, eth);
		EthQuiet.write(store, root.toString());
	}

	private static void wipe(@Nullable char[] c) {
		if (c != null) Arrays.fill(c, '\0');
	}
}
