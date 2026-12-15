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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
	public static final long FIRST_POLL_JITTER_MS = 3_000L;
	public static final long PRICE_EVERY_MS = 10L * 60L * 1000L;
	public static final long RATES_FRESH_MS = 60L * 60L * 1000L;
	static final String FEE_KEY = "_fee";

	public interface Listener {
		void onPolled(String walletId, EthBalances balances);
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
	private volatile EthEndpointConfig.Health health =
			new EthEndpointConfig.Health();
	@Nullable
	private volatile WalletLockHooks.LockBinding section;
	@Nullable
	private volatile String current;
	@Nullable
	private Cancellable pollTask;
	@Nullable
	private String polling;
	@Nullable
	private Listener listener;
	private long pollGeneration;
	private volatile long lastPriceAt;

	public EthWalletManager(VaultGate vault, WalletStore store,
			IntSupplier socksPort) {
		this(vault, store, WalletCredential.forSection(
						new BtcWalletSettings(store),
						android.os.SystemClock::elapsedRealtime,
						EthSettings.SECTION),
				new WalletBalanceCache(store, vault::isUnlocked),
				EthRpc.tor(socksPort), EthRpc.torSend(socksPort),
				EthNetworkSource.torGet(socksPort), executorScheduler(),
				System::currentTimeMillis,
				android.os.SystemClock::elapsedRealtime, secureJitter());
	}

	EthWalletManager(VaultGate vault, XmrStore store,
			WalletCredential credential, @Nullable WalletBalanceCache cache,
			EthRpc.Transport reads, EthRpc.SendTransport sends,
			EthNetworkSource.HttpGet gets, Scheduler scheduler,
			LongSupplier wallClock, LongSupplier monotonic,
			LongUnaryOperator jitter) {
		this.vault = vault;
		this.store = store;
		this.settings = new EthSettings(store);
		this.journals = new EthJournalStore(store);
		this.cache = cache;
		this.credential = credential;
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

	public boolean credentialExists() {
		return credential.exists();
	}

	public boolean credentialIsPin() {
		return credential.isPin();
	}

	public boolean credentialThrottled() {
		credential.restoreFailures();
		return credential.isThrottled();
	}

	public void setupCredential(String type, char[] value) throws Exception {
		try {
			if (!vault.isUnlocked() || credential.exists()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			credential.setup(type, value);
		} finally {
			Arrays.fill(value, '\0');
		}
	}

	public void changeCredential(char[] currentValue, String type,
			char[] newValue) throws Exception {
		try {
			requireSection();
			if (!verify(currentValue)) {
				throw new EthWalletException(
						EthWalletException.Reason.WRONG_PASSWORD);
			}
			credential.setup(type, newValue);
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

	public void lockSection() {
		forgetAll();
	}

	public List<WalletRecord> wallets() throws Exception {
		requireSection();
		List<WalletRecord> out = new ArrayList<>();
		for (WalletRecord w : store.listWallets()) {
			if (w.coin == WalletCoin.ETH) out.add(w);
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
			return EthWalletSetup.create(store, settings, name, mnemonic,
					password, null);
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
			@Nullable char[] bitcoinPassword, String name,
			@Nullable char[] password, @Nullable Long fromDateMs)
			throws Exception {
		try {
			requireSection();
			BigInteger start = startFor(fromDateMs);
			return EthWalletSetup.reuseBitcoin(store, settings,
					bitcoinWalletId, bitcoinPassword, name, password, start);
		} finally {
			wipe(bitcoinPassword);
			wipe(password);
		}
	}

	@Nullable
	private BigInteger startFor(@Nullable Long fromDateMs)
			throws EthWalletException {
		if (fromDateMs == null) return null;
		health.retryUnreachable();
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

	public EthBalances open(String walletId) throws Exception {
		requireSection();
		long at = epoch.get();
		record(walletId);
		EthAddress address = settings.address(walletId);
		if (address == null) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		}
		EthWallet existing;
		synchronized (lock) {
			existing = open.get(walletId);
		}
		if (existing != null && existing.address().equals(address)) {
			synchronized (lock) {
				requireSectionAt(at);
				current = walletId;
				epoch.incrementAndGet();
			}
			return existing.balances();
		}
		EthNetworkSource source = newSource(walletId);
		EthWallet wallet = new EthWallet(walletId, address, source, journals,
				cache, settings.startBlock(walletId), wallClock);
		synchronized (lock) {
			requireSectionAt(at);
			open.put(walletId, wallet);
			sources.put(walletId, source);
			current = walletId;
			epoch.incrementAndGet();
		}
		return wallet.balances();
	}

	public void close() {
		synchronized (lock) {
			stopPollingLocked();
			current = null;
			epoch.incrementAndGet();
		}
		gate.invalidateActive();
	}

	@Nullable
	public String openWalletId() {
		return sectionValid() ? current : null;
	}

	public EthBalances balances(String walletId) throws EthWalletException {
		return wallet(walletId).balances();
	}

	public EthBalances refreshBalances(String walletId)
			throws EthWalletException {
		EthWallet w = wallet(walletId);
		health.retryUnreachable();
		return w.refreshBalances();
	}

	public EthJournal poll(String walletId) throws EthWalletException {
		EthWallet w = wallet(walletId);
		health.retryUnreachable();
		return w.poll();
	}

	public EthSendPlan prepare(String walletId, EthWallet.SendRequest request,
			String currency) throws EthWalletException {
		return wallet(walletId).prepare(request, freshRates(), currency);
	}

	public EthSendPlan prepareSpeedUp(String walletId, byte[] txHash)
			throws EthWalletException {
		return wallet(walletId).prepareSpeedUp(txHash);
	}

	public EthSendPlan prepareCancel(String walletId, byte[] txHash)
			throws EthWalletException {
		return wallet(walletId).prepareCancel(txHash);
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

	public List<EthAddress> knownAddresses(String walletId)
			throws EthWalletException {
		return wallet(walletId).knownAddresses();
	}

	public EthAddress receiveAddress(String walletId,
			@Nullable char[] password) throws EthWalletException {
		try {
			requireSection();
			return EthWalletSetup.verifiedAddress(store, settings, walletId,
					password);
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
		lastPriceAt = now;
		if (r != null && sectionValid()) settings.saveRates(r, now);
		return r;
	}

	@Nullable
	private EthPrice.Rates freshRates() {
		EthSettings.Cached c = settings.cachedRates();
		if (c == null) return null;
		long age = wallClock.getAsLong() - c.at;
		return age >= 0 && age <= RATES_FRESH_MS ? c.rates : null;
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
			health = new EthEndpointConfig.Health();
		}
	}

	public EthEndpointConfig.Health.State nodeState(EthEndpoint endpoint) {
		return health.state(endpoint);
	}

	public EthEndpointConfig.Health.State checkNode(EthEndpoint endpoint)
			throws EthWalletException {
		requireSection();
		return health.check(reads, endpoint);
	}

	public String changePassword(String walletId, char[] oldPassword,
			char[] newPassword) throws Exception {
		char[] mnemonic = null;
		try {
			requireSection();
			WalletRecord record = record(walletId);
			try {
				mnemonic = store.loadMnemonicChars(walletId, oldPassword);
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
			boolean wasOpen;
			boolean wasCurrent;
			synchronized (lock) {
				wasOpen = open.containsKey(walletId);
				wasCurrent = walletId.equals(current);
				if (walletId.equals(polling)) stopPollingLocked();
				open.remove(walletId);
				sources.remove(walletId);
				if (wasCurrent) current = null;
				epoch.incrementAndGet();
			}
			gate.invalidateActive();
			String newId;
			synchronized (EthJournalStore.lockFor(walletId)) {
				newId = store.createWallet(WalletCoin.ETH, record.name,
						mnemonic, newPassword);
				moveRecords(walletId, newId);
				store.deleteWallet(walletId);
			}
			if (cache != null) {
				try {
					cache.forget(walletId);
				} catch (Exception ignored) {
				}
			}
			if (wasOpen) {
				String before = current;
				open(newId);
				if (!wasCurrent) {
					synchronized (lock) {
						current = before;
						epoch.incrementAndGet();
					}
				}
			}
			return newId;
		} finally {
			if (mnemonic != null) Arrays.fill(mnemonic, '\0');
			Arrays.fill(oldPassword, '\0');
			Arrays.fill(newPassword, '\0');
		}
	}

	private void moveRecords(String oldId, String newId) throws Exception {
		try {
			journals.move(oldId, newId);
		} catch (Exception e) {
			try {
				store.deleteWallet(newId);
			} catch (Exception ignored) {
			}
			throw e;
		}
		try {
			settings.move(oldId, newId);
		} catch (Exception e) {
			try {
				journals.move(newId, oldId);
				store.deleteWallet(newId);
				if (settings.address(oldId) != null) {
					settings.removeWallet(newId);
				}
			} catch (Exception ignored) {
			}
			throw e;
		}
		moveFeeBaseline(oldId, newId);
	}

	public void delete(String walletId, char[] credentialValue)
			throws Exception {
		requireSection();
		if (!verify(credentialValue)) {
			throw new EthWalletException(sectionValid()
					? EthWalletException.Reason.WRONG_PASSWORD
					: EthWalletException.Reason.SESSION_INVALIDATED);
		}
		record(walletId);
		EthWallet dropped;
		synchronized (lock) {
			if (walletId.equals(polling)) stopPollingLocked();
			dropped = open.remove(walletId);
			sources.remove(walletId);
			if (walletId.equals(current)) current = null;
			epoch.incrementAndGet();
		}
		gate.invalidateActive();
		if (dropped != null) dropped.forgetMemory();
		EthWalletSetup.delete(store, settings, journals, cache, walletId);
		removeFeeBaseline(walletId);
	}

	public void startPolling(String walletId, Listener l)
			throws EthWalletException {
		wallet(walletId);
		synchronized (lock) {
			stopPollingLocked();
			polling = walletId;
			listener = l;
			long gen = ++pollGeneration;
			pollTask = scheduler.schedule(() -> pollOnce(gen),
					jitter.applyAsLong(FIRST_POLL_JITTER_MS));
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
		if (t != null) t.cancel();
	}

	void pollOnce(long gen) {
		String id;
		Listener l;
		synchronized (lock) {
			if (gen != pollGeneration || polling == null || listener == null) {
				return;
			}
			id = polling;
			l = listener;
		}
		EthWallet w;
		try {
			w = wallet(id);
		} catch (EthWalletException e) {
			stopPolling();
			return;
		}
		health.retryUnreachable();
		try {
			w.poll();
		} catch (EthWalletException | RuntimeException ignored) {
		}
		EthBalances b = w.refreshBalances();
		if (wallClock.getAsLong() - lastPriceAt >= PRICE_EVERY_MS) {
			try {
				refreshRates(id);
			} catch (EthWalletException | RuntimeException ignored) {
			}
		}
		synchronized (lock) {
			if (gen != pollGeneration) return;
		}
		if (!sectionValid()) {
			stopPolling();
			return;
		}
		l.onPolled(id, b);
		synchronized (lock) {
			if (gen != pollGeneration || polling == null) return;
			pollTask = scheduler.schedule(() -> pollOnce(gen),
					POLL_BASE_MS + jitter.applyAsLong(POLL_JITTER_MS));
		}
	}

	private void forgetAll() {
		List<EthWallet> dropped;
		synchronized (lock) {
			stopPollingLocked();
			section = null;
			current = null;
			epoch.incrementAndGet();
			dropped = new ArrayList<>(open.values());
			open.clear();
			sources.clear();
			config = null;
			health = new EthEndpointConfig.Health();
			lastPriceAt = 0;
		}
		gate.invalidateActive();
		if (cache != null) cache.forgetMemory();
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

	private void requireSectionAt(long at) throws EthWalletException {
		if (!sectionValid() || epoch.get() != at) {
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
		return new EthNetworkSource(walletId, this::config, () -> health,
				reads, sends, new EthFeeGuard(feeStore(walletId),
				wallClock::getAsLong));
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

	private void moveFeeBaseline(String oldId, String newId) {
		try {
			synchronized (store.settingsMonitor()) {
				JSONObject root = readSettings();
				JSONObject fee = feeSection(root);
				if (fee == null || !fee.has(oldId)) return;
				fee.put(newId, fee.getString(oldId));
				fee.remove(oldId);
				writeFeeSection(root, fee);
			}
		} catch (Exception ignored) {
		}
	}

	private void removeFeeBaseline(String walletId) {
		try {
			synchronized (store.settingsMonitor()) {
				JSONObject root = readSettings();
				JSONObject fee = feeSection(root);
				if (fee == null || !fee.has(walletId)) return;
				fee.remove(walletId);
				writeFeeSection(root, fee);
			}
		} catch (Exception ignored) {
		}
	}

	private JSONObject readSettings() throws Exception {
		String json = store.readSettings();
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
		store.writeSettings(root.toString());
	}

	private static void wipe(@Nullable char[] c) {
		if (c != null) Arrays.fill(c, '\0');
	}
}
