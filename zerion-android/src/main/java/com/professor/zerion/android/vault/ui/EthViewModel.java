package com.professor.zerion.android.vault.ui;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthKeyExport;
import com.professor.zerion.android.vault.wallet.eth.EthPrice;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

import javax.inject.Inject;

@NotNullByDefault
public class EthViewModel extends AndroidViewModel {

	public enum Section { NEEDS_SETUP, LOCKED, THROTTLED, OPEN }

	static final String CREDENTIAL_PIN = "PIN";
	static final String CREDENTIAL_PASSWORD = "PASSWORD";

	static final class WalletItem {

		final String id;
		final String name;
		final boolean hasPassword;
		final List<WalletBalanceCache.Asset> shown;

		WalletItem(String id, String name, boolean hasPassword) {
			this(id, name, hasPassword, allAssets());
		}

		WalletItem(String id, String name, boolean hasPassword,
				List<WalletBalanceCache.Asset> shown) {
			this.id = id;
			this.name = name;
			this.hasPassword = hasPassword;
			this.shown = Collections.unmodifiableList(new ArrayList<>(shown));
		}
	}

	static final class TokenRow {

		final WalletBalanceCache.Asset asset;
		final boolean shown;
		final boolean askBeforeHiding;

		TokenRow(WalletBalanceCache.Asset asset, boolean shown,
				boolean askBeforeHiding) {
			this.asset = asset;
			this.shown = shown;
			this.askBeforeHiding = askBeforeHiding;
		}
	}

	static final class TokenList {

		final String walletId;
		final List<TokenRow> rows;

		TokenList(String walletId, List<TokenRow> rows) {
			this.walletId = walletId;
			this.rows = Collections.unmodifiableList(new ArrayList<>(rows));
		}
	}

	static final class TokenRestore {

		final String walletId;
		final WalletBalanceCache.Asset asset;
		final boolean shown;

		TokenRestore(String walletId, WalletBalanceCache.Asset asset,
				boolean shown) {
			this.walletId = walletId;
			this.asset = asset;
			this.shown = shown;
		}
	}

	static final class Created {

		final String walletId;
		final String name;
		@Nullable
		final char[] phrase;

		Created(String walletId, String name, @Nullable char[] phrase) {
			this.walletId = walletId;
			this.name = name;
			this.phrase = phrase;
		}
	}

	static final class Receive {

		final String walletId;
		final EthAddress address;

		Receive(String walletId, EthAddress address) {
			this.walletId = walletId;
			this.address = address;
		}
	}

	static final class Confirm {

		final EthWalletException.Reason reason;
		final EthWallet.SendRequest request;

		Confirm(EthWalletException.Reason reason, EthWallet.SendRequest request) {
			this.reason = reason;
			this.request = request;
		}
	}

	static final class Sent {

		final EthSendPlan plan;
		final EthWallet.SendResult result;

		Sent(EthSendPlan plan, EthWallet.SendResult result) {
			this.plan = plan;
			this.result = result;
		}
	}

	static final class Phrase {

		final String walletId;
		final char[] words;

		Phrase(String walletId, char[] words) {
			this.walletId = walletId;
			this.words = words;
		}
	}

	static final class PrivateKey {

		final String walletId;
		@Nullable
		final WalletKeys keys;

		PrivateKey(String walletId, @Nullable WalletKeys keys) {
			this.walletId = walletId;
			this.keys = keys;
		}
	}

	static final class Backup {

		final String walletId;
		final String name;

		Backup(String walletId, String name) {
			this.walletId = walletId;
			this.name = name;
		}
	}

	static final class Fiat {

		final boolean shown;
		final String currency;
		@Nullable
		final EthPrice.Rates rates;
		@Nullable
		final EthPrice.Rates lastKnown;

		Fiat(boolean shown, String currency, @Nullable EthPrice.Rates rates) {
			this(shown, currency, rates, rates);
		}

		Fiat(boolean shown, String currency, @Nullable EthPrice.Rates rates,
				@Nullable EthPrice.Rates lastKnown) {
			this.shown = shown;
			this.currency = currency;
			this.rates = rates;
			this.lastKnown = lastKnown;
		}

		@Nullable
		EthPrice.Rates ratesFor(boolean confirmed) {
			return confirmed ? rates : lastKnown;
		}
	}

	static final class Max {

		final String walletId;
		final long request;
		@Nullable
		final BigInteger amount;
		final int message;

		Max(String walletId, long request, @Nullable BigInteger amount,
				int message) {
			this.walletId = walletId;
			this.request = request;
			this.amount = amount;
			this.message = message;
		}
	}

	static final class Work {

		final long request;
		final String walletId;
		final boolean pending;
		@StringRes
		final int error;

		Work(long request, String walletId, boolean pending,
				@StringRes int error) {
			this.request = request;
			this.walletId = walletId;
			this.pending = pending;
			this.error = error;
		}
	}

	static final class Review {

		enum Kind { SEND, SPEED_UP, CANCEL }

		final long request;
		final String walletId;
		final Kind kind;
		final boolean pending;
		@StringRes
		final int error;

		Review(long request, String walletId, Kind kind, boolean pending,
				@StringRes int error) {
			this.request = request;
			this.walletId = walletId;
			this.kind = kind;
			this.pending = pending;
			this.error = error;
		}
	}

	static final class SectionChange {

		static final int DONE = 0;
		static final int RELOCKED = 1;
		static final int REFUSED = 2;

		final int outcome;
		final int message;

		SectionChange(int outcome, int message) {
			this.outcome = outcome;
			this.message = message;
		}
	}

	static final class DeleteCheck {

		final String walletId;
		final boolean holdsFunds;
		final boolean hiddenUnknown;
		final boolean pending;

		DeleteCheck(String walletId, boolean holdsFunds, boolean hiddenUnknown,
				boolean pending) {
			this.walletId = walletId;
			this.holdsFunds = holdsFunds;
			this.hiddenUnknown = hiddenUnknown;
			this.pending = pending;
		}
	}

	private final EthWalletManager manager;
	private final WalletStore store;
	private final VaultManager vault;
	private final Executor executor;
	private final Executor local;
	private final Executor network;
	private final Executor lookups;
	private final List<ExecutorService> owned;
	private final EthRefresh.Poller poller;
	private final EthRefresh refresh;
	private final Handler main = new Handler(Looper.getMainLooper());
	private final AtomicInteger blocked = new AtomicInteger();
	private final AtomicLong reviewRequests = new AtomicLong();
	private final AtomicLong senderRequests = new AtomicLong();
	private final AtomicLong deleteRequests = new AtomicLong();
	private final AtomicBoolean sendingNow = new AtomicBoolean();
	private final Runnable lockHook = this::onVaultLocked;
	private final Object state = new Object();
	private final AtomicLong lockEpoch = new AtomicLong();
	private final AtomicLong pollToken = new AtomicLong();
	@Nullable
	private volatile Section known;
	private volatile boolean pin;
	@Nullable
	private volatile String openId;
	private final Set<char[]> secrets =
			Collections.newSetFromMap(new IdentityHashMap<>());
	private final Set<char[]> unclaimed =
			Collections.newSetFromMap(new IdentityHashMap<>());
	private final AtomicLong openTickets = new AtomicLong();
	@Nullable
	private volatile Announced announced;

	private static final class Announced {

		final Event<String> event;
		final long ticket;

		Announced(Event<String> event, long ticket) {
			this.event = event;
			this.ticket = ticket;
		}
	}
	private final Map<String, String> backups = new LinkedHashMap<>();

	private final MutableLiveData<Section> section = new MutableLiveData<>();
	private final MutableLiveData<List<WalletItem>> wallets =
			new MutableLiveData<>();
	private final MutableLiveData<List<WalletRecord>> bitcoinWallets =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
	private final MutableLiveData<Event<Integer>> error = new MutableLiveData<>();
	private final MutableLiveData<Event<Created>> created =
			new MutableLiveData<>();
	private final MutableLiveData<Event<String>> opened = new MutableLiveData<>();
	private final MutableLiveData<EthBalances> balances = new MutableLiveData<>();
	private final MutableLiveData<List<EthWallet.HistoryRow>> history =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Receive>> receive =
			new MutableLiveData<>();
	private final MutableLiveData<Event<EthSendPlan>> plan =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Confirm>> confirm =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Max>> max = new MutableLiveData<>();
	private final AtomicLong maxRequests = new AtomicLong();
	private final MutableLiveData<Event<Sent>> sent = new MutableLiveData<>();
	private final MutableLiveData<Event<Phrase>> phrase = new MutableLiveData<>();
	private final MutableLiveData<Event<PrivateKey>> privateKey =
			new MutableLiveData<>();
	private final Set<WalletKeys> heldKeys =
			Collections.newSetFromMap(new IdentityHashMap<>());
	private final MutableLiveData<Event<String>> deleted = new MutableLiveData<>();
	private final MutableLiveData<Event<String>> passwordChanged =
			new MutableLiveData<>();
	private final MutableLiveData<Event<String>> renamed =
			new MutableLiveData<>();
	private final MutableLiveData<EthEndpointConfig> nodeConfig =
			new MutableLiveData<>();
	private final MutableLiveData<Event<DeleteCheck>> deleteCheck =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Boolean>> senderChecked =
			new MutableLiveData<>();
	private final MutableLiveData<Work> sender = new MutableLiveData<>();
	private final MutableLiveData<Work> deleteChecking =
			new MutableLiveData<>();
	private final MutableLiveData<Review> review = new MutableLiveData<>();
	private final MutableLiveData<Boolean> sending =
			new MutableLiveData<>(false);
	private final MutableLiveData<Boolean> opening =
			new MutableLiveData<>(false);
	private final MutableLiveData<EthRefresh.Status> refreshStatus =
			new MutableLiveData<>(EthRefresh.Status.IDLE);
	private final MutableLiveData<Event<SectionChange>> sectionChanged =
			new MutableLiveData<>();
	private final MutableLiveData<Fiat> fiat = new MutableLiveData<>();
	private final MutableLiveData<Boolean> updating =
			new MutableLiveData<>(false);
	private final MutableLiveData<List<WalletBalanceCache.Asset>> shownAssets =
			new MutableLiveData<>();
	private final MutableLiveData<Event<TokenList>> tokens =
			new MutableLiveData<>();
	private final MutableLiveData<Event<TokenRestore>> tokenRestore =
			new MutableLiveData<>();
	private final Set<String> pendingRefused =
			Collections.newSetFromMap(new ConcurrentHashMap<>());

	@Inject
	public EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault) {
		this(application, manager, store, vault, worker("EthUi"),
				worker("EthNet"), worker("EthLookup"), worker("EthNodes"),
				EthRefresh.of(manager), SystemClock::elapsedRealtime, true);
	}

	EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor executor) {
		this(application, manager, store, vault, executor, executor);
	}

	EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor local,
			Executor network) {
		this(application, manager, store, vault, local, network,
				EthRefresh.of(manager), SystemClock::elapsedRealtime);
	}

	EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor local,
			Executor network, EthRefresh.Poller poller, LongSupplier elapsed) {
		this(application, manager, store, vault, local, network, network,
				local, poller, elapsed, false);
	}

	private EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor local,
			Executor network, Executor lookups, Executor nodes,
			EthRefresh.Poller poller, LongSupplier elapsed, boolean owned) {
		super(application);
		this.manager = manager;
		this.store = store;
		this.vault = vault;
		this.local = local;
		this.network = network;
		this.lookups = lookups;
		this.executor = nodes;
		this.poller = poller;
		this.refresh = new EthRefresh(elapsed);
		List<ExecutorService> mine = new ArrayList<>();
		if (owned) {
			for (Executor e : new Executor[] {local, network, lookups, nodes}) {
				if (e instanceof ExecutorService) mine.add((ExecutorService) e);
			}
		}
		this.owned = Collections.unmodifiableList(mine);
		vault.addLockListener(lockHook);
	}

	private static ExecutorService worker(String name) {
		return Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, name);
			t.setDaemon(true);
			return t;
		});
	}

	private boolean local(Task task, char[]... secrets) {
		return submit(local, false, task, secrets);
	}

	private boolean blocking(Task task, char[]... secrets) {
		return submit(local, true, task, secrets);
	}

	private boolean network(Task task, char[]... secrets) {
		return submit(network, false, task, secrets);
	}

	private boolean submit(Executor lane, boolean blocks, Task task,
			char[]... secrets) {
		if (blocks) busy.postValue(blocked.incrementAndGet() > 0);
		try {
			lane.execute(() -> {
				try {
					task.run();
				} catch (Throwable t) {
					fail(t);
				} finally {
					wipe(secrets);
					if (blocks) busy.postValue(blocked.decrementAndGet() > 0);
				}
			});
			return true;
		} catch (RejectedExecutionException e) {
			wipe(secrets);
			if (blocks) busy.postValue(blocked.decrementAndGet() > 0);
			return false;
		}
	}

	private static void wipe(char[]... secrets) {
		for (char[] s : secrets) {
			if (s != null) Arrays.fill(s, '\0');
		}
	}

	LiveData<Section> getSection() {
		return section;
	}

	LiveData<List<WalletItem>> getWallets() {
		return wallets;
	}

	LiveData<List<WalletRecord>> getBitcoinWallets() {
		return bitcoinWallets;
	}

	LiveData<Boolean> getBusy() {
		return busy;
	}

	LiveData<Event<Integer>> getError() {
		return error;
	}

	LiveData<Event<Created>> getCreated() {
		return created;
	}

	LiveData<Event<String>> getOpened() {
		return opened;
	}

	LiveData<EthBalances> getBalances() {
		return balances;
	}

	LiveData<List<EthWallet.HistoryRow>> getHistory() {
		return history;
	}

	private final WalletTxDates.Tracker dates = new WalletTxDates.Tracker();
	private final MutableLiveData<WalletTxDates> txDates =
			new MutableLiveData<>(WalletTxDates.NONE);

	LiveData<WalletTxDates> getTxDates() {
		return txDates;
	}

	WalletTxDates txDatesNow() {
		return dates.snapshot();
	}

	void requestBlockTime(String walletId, BigInteger block) {
		if (!walletId.equals(openWalletId()) || block.signum() < 0
				|| block.bitLength() > 62) {
			return;
		}
		long number = block.longValue();
		if (!dates.begin(number)) return;
		long at = dates.generation();
		long epoch = lockEpoch.get();
		txDates.postValue(dates.snapshot());
		submit(lookups, false, () -> {
			long seconds = 0L;
			try {
				seconds = manager.blockTime(walletId, block);
			} catch (Exception ignored) {
			}
			synchronized (state) {
				if (!showing(epoch, walletId)) return;
				if (dates.done(at, number, seconds)) {
					txDates.postValue(dates.snapshot());
				}
			}
		});
	}

	private void forgetDates() {
		dates.reset();
		txDates.postValue(WalletTxDates.NONE);
	}

	LiveData<Event<Receive>> getReceive() {
		return receive;
	}

	LiveData<Event<EthSendPlan>> getPlan() {
		return plan;
	}

	LiveData<Event<Max>> getMax() {
		return max;
	}

	LiveData<Event<Confirm>> getConfirm() {
		return confirm;
	}

	LiveData<Event<Sent>> getSent() {
		return sent;
	}

	LiveData<Event<Phrase>> getPhrase() {
		return phrase;
	}

	LiveData<Event<PrivateKey>> getPrivateKey() {
		return privateKey;
	}

	boolean claimKeys(@Nullable WalletKeys keys) {
		if (keys == null) return false;
		synchronized (secrets) {
			if (known == Section.OPEN && heldKeys.contains(keys)
					&& !keys.wiped()) {
				return true;
			}
			heldKeys.remove(keys);
		}
		keys.wipe();
		return false;
	}

	void releaseKeys(@Nullable WalletKeys keys) {
		if (keys == null) return;
		keys.wipe();
		synchronized (secrets) {
			heldKeys.remove(keys);
		}
	}

	private void wipeKeys() {
		synchronized (secrets) {
			for (WalletKeys k : heldKeys) k.wipe();
			heldKeys.clear();
		}
	}

	LiveData<Event<String>> getDeleted() {
		return deleted;
	}

	LiveData<Event<String>> getPasswordChanged() {
		return passwordChanged;
	}

	LiveData<Event<String>> getRenamed() {
		return renamed;
	}

	LiveData<EthEndpointConfig> getNodeConfig() {
		return nodeConfig;
	}

	LiveData<Event<DeleteCheck>> getDeleteCheck() {
		return deleteCheck;
	}

	LiveData<Event<Boolean>> getSenderChecked() {
		return senderChecked;
	}

	LiveData<Work> getSender() {
		return sender;
	}

	LiveData<Work> getDeleteChecking() {
		return deleteChecking;
	}

	LiveData<Review> getReview() {
		return review;
	}

	LiveData<Boolean> getSending() {
		return sending;
	}

	LiveData<Boolean> getOpening() {
		return opening;
	}

	LiveData<EthRefresh.Status> getRefreshStatus() {
		return refreshStatus;
	}

	LiveData<Event<SectionChange>> getSectionChanged() {
		return sectionChanged;
	}

	LiveData<Fiat> getFiat() {
		return fiat;
	}

	LiveData<Boolean> getUpdating() {
		return updating;
	}

	LiveData<List<WalletBalanceCache.Asset>> getShownAssets() {
		return shownAssets;
	}

	LiveData<Event<TokenList>> getTokens() {
		return tokens;
	}

	LiveData<Event<TokenRestore>> getTokenRestore() {
		return tokenRestore;
	}

	static List<WalletBalanceCache.Asset> allAssets() {
		return onScreen(Collections.emptySet());
	}

	static List<WalletBalanceCache.Asset> onScreen(
			Set<WalletBalanceCache.Asset> hidden) {
		List<WalletBalanceCache.Asset> out = new ArrayList<>();
		out.add(WalletBalanceCache.Asset.ETH);
		for (EthTokens.Token t : EthTokens.shown(hidden)) out.add(t.asset);
		return Collections.unmodifiableList(out);
	}

	static List<WalletBalanceCache.Asset> inOrder(
			List<WalletBalanceCache.Asset> shown) {
		List<WalletBalanceCache.Asset> out = new ArrayList<>();
		for (WalletBalanceCache.Asset a : allAssets()) {
			if (shown.contains(a)) out.add(a);
		}
		return Collections.unmodifiableList(out);
	}

	static boolean askBeforeHiding(EthWalletManager.TokenState s,
			Set<WalletBalanceCache.Asset> openSwaps) {
		return s.shown && (s.holdsBalance || s.unmined
				|| openSwaps.contains(s.asset));
	}

	static String fiatCurrency(@Nullable JSONObject settings) {
		return "EUR".equals(BtcWalletSettings.currencyIn(settings)) ? "EUR"
				: BtcWalletSettings.DEFAULT_CURRENCY;
	}

	private void publishFiat() {
		try {
			long epoch = lockEpoch.get();
			if (known != Section.OPEN) return;
			BtcWalletSettings s = new BtcWalletSettings(store);
			JSONObject o = s.readIfPresent();
			boolean shown = o == null
					|| o.optBoolean(BtcWalletSettings.SHOW_FIAT, true);
			Fiat f = new Fiat(shown, fiatCurrency(o),
					shown ? manager.freshRates() : null,
					shown ? manager.lastKnownRates() : null);
			synchronized (state) {
				if (epoch != lockEpoch.get() || known != Section.OPEN) return;
				fiat.postValue(f);
			}
		} catch (Throwable ignored) {
		}
	}

	boolean sectionOpen() {
		return known == Section.OPEN;
	}

	boolean walletPasswordThrottled(@Nullable String walletId) {
		return store.passwordThrottled(walletId);
	}

	boolean credentialIsPin() {
		return pin;
	}

	@Nullable
	String openWalletId() {
		return known == Section.OPEN ? openId : null;
	}

	boolean claim(char[] secret) {
		synchronized (secrets) {
			unclaimed.remove(secret);
			if (known == Section.OPEN && secrets.contains(secret)) return true;
			secrets.remove(secret);
		}
		Arrays.fill(secret, '\0');
		return false;
	}

	void release(char[] secret) {
		Arrays.fill(secret, '\0');
		synchronized (secrets) {
			unclaimed.remove(secret);
			secrets.remove(secret);
		}
	}

	private void dropUnclaimed() {
		synchronized (secrets) {
			for (char[] s : unclaimed) {
				Arrays.fill(s, '\0');
				secrets.remove(s);
			}
			unclaimed.clear();
		}
	}

	@Nullable
	Backup pendingBackup() {
		synchronized (backups) {
			Iterator<Map.Entry<String, String>> it =
					backups.entrySet().iterator();
			if (!it.hasNext()) return null;
			Map.Entry<String, String> e = it.next();
			return new Backup(e.getKey(), e.getValue());
		}
	}

	void backupShown(String walletId) {
		synchronized (backups) {
			backups.remove(walletId);
		}
	}

	private void hold(char[] secret) {
		synchronized (secrets) {
			secrets.add(secret);
		}
	}

	private void wipeSecrets() {
		synchronized (secrets) {
			for (char[] s : secrets) Arrays.fill(s, '\0');
			secrets.clear();
			unclaimed.clear();
		}
		wipeKeys();
	}

	void refreshSection() {
		local(this::publishSection);
	}

	private Section sectionNow() throws Exception {
		if (manager.sectionUnlocked()) return Section.OPEN;
		if (!manager.credentialExists()) return Section.NEEDS_SETUP;
		if (manager.credentialThrottled()) return Section.THROTTLED;
		return Section.LOCKED;
	}

	private void publishSection() throws Exception {
		long epoch = lockEpoch.get();
		Section s = sectionNow();
		boolean isPin = s != Section.NEEDS_SETUP && manager.credentialIsPin();
		String id = s == Section.OPEN ? manager.openWalletId() : null;
		synchronized (state) {
			if (epoch != lockEpoch.get()) return;
			pin = isPin;
			openId = id;
			known = s;
			section.postValue(s);
		}
		if (s != Section.OPEN) forgetOpen();
	}

	private void publishQuietly() {
		try {
			publishSection();
		} catch (Throwable ignored) {
		}
	}

	private void forget() {
		synchronized (state) {
			lockEpoch.incrementAndGet();
			openId = null;
			if (known == Section.OPEN) {
				known = Section.LOCKED;
				section.postValue(Section.LOCKED);
			}
		}
		wipeSecrets();
		clearData();
	}

	private void clearData() {
		forgetDates();
		wallets.postValue(null);
		bitcoinWallets.postValue(null);
		created.postValue(null);
		opened.postValue(null);
		balances.postValue(null);
		history.postValue(null);
		receive.postValue(null);
		plan.postValue(null);
		confirm.postValue(null);
		max.postValue(null);
		sent.postValue(null);
		phrase.postValue(null);
		privateKey.postValue(null);
		deleted.postValue(null);
		passwordChanged.postValue(null);
		renamed.postValue(null);
		nodeConfig.postValue(null);
		deleteCheck.postValue(null);
		senderChecked.postValue(null);
		sectionChanged.postValue(null);
		fiat.postValue(null);
		shownAssets.postValue(null);
		tokens.postValue(null);
		forgetWork();
	}

	private void forgetWork() {
		reviewRequests.incrementAndGet();
		senderRequests.incrementAndGet();
		deleteRequests.incrementAndGet();
		maxRequests.incrementAndGet();
		refresh.forget();
		review.postValue(null);
		sender.postValue(null);
		deleteChecking.postValue(null);
		sending.postValue(false);
		opening.postValue(false);
		updating.postValue(false);
		refreshStatus.postValue(EthRefresh.Status.IDLE);
	}

	private void onVaultLocked() {
		forget();
		try {
			local.execute(() -> {
				wipeSecrets();
				clearData();
				publishQuietly();
			});
		} catch (RejectedExecutionException ignored) {
		}
		try {
			executor.execute(() -> {
				synchronized (state) {
					if (known != Section.OPEN) nodeConfig.postValue(null);
				}
			});
		} catch (RejectedExecutionException ignored) {
		}
	}

	void setupSection(boolean pin, char[] value) {
		char[] again = value.clone();
		blocking(() -> {
			try {
				manager.setupCredential(pin ? CREDENTIAL_PIN
						: CREDENTIAL_PASSWORD, value);
				if (!manager.unlockSection(again)) {
					throw new EthWalletException(
							EthWalletException.Reason.SESSION_INVALIDATED);
				}
			} finally {
				Arrays.fill(value, '\0');
				Arrays.fill(again, '\0');
				publishQuietly();
			}
		}, value, again);
	}

	void unlockSection(char[] value) {
		blocking(() -> {
			try {
				if (!manager.unlockSection(value)) {
					throw new EthWalletException(
							EthWalletException.Reason.WRONG_PASSWORD);
				}
			} finally {
				Arrays.fill(value, '\0');
				publishQuietly();
			}
		}, value);
	}

	void lockSection() {
		forget();
		local(() -> {
			manager.lockSection();
			wipeSecrets();
			clearData();
			publishSection();
		});
	}

	void changeSection(char[] current, boolean newPin, char[] next) {
		hold(current);
		hold(next);
		boolean accepted = local(() -> {
			SectionChange result;
			try {
				result = changeHeld(current, newPin, next);
			} catch (Throwable t) {
				result = new SectionChange(SectionChange.REFUSED,
						R.string.uw2_section_storage_failed);
			} finally {
				release(current);
				release(next);
			}
			publishQuietly();
			sectionChanged.postValue(new Event<>(result));
		});
		if (!accepted) {
			release(current);
			release(next);
		}
	}

	private SectionChange changeHeld(char[] current, boolean newPin,
			char[] next) throws Exception {
		boolean held;
		synchronized (secrets) {
			held = secrets.remove(current) & secrets.remove(next);
		}
		if (!held || !manager.sectionUnlocked()) {
			return new SectionChange(SectionChange.RELOCKED,
					R.string.uw_section_relocked);
		}
		String problem = EthWalletFragment.checkNewCredential(newPin, next,
				next);
		if (problem != null) {
			return new SectionChange(SectionChange.REFUSED,
					EthWalletFragment.credentialProblem(problem, newPin));
		}
		try {
			manager.changeCredential(current, newPin ? CREDENTIAL_PIN
					: CREDENTIAL_PASSWORD, next);
			return new SectionChange(SectionChange.DONE,
					R.string.uw_section_changed);
		} catch (EthWalletException e) {
			switch (e.reason()) {
				case WRONG_PASSWORD:
					if (!manager.sectionUnlocked()) {
						return new SectionChange(SectionChange.RELOCKED,
								R.string.uw_section_relocked);
					}
					return new SectionChange(SectionChange.REFUSED,
							manager.credentialThrottled()
									? R.string.wallet_auth_too_many
									: R.string.uw_section_wrong);
				case SESSION_INVALIDATED:
					return new SectionChange(SectionChange.RELOCKED,
							R.string.uw_section_relocked);
				case INVALID_CREDENTIAL:
					return new SectionChange(SectionChange.REFUSED,
							EthWalletFragment.credentialProblem("short",
									newPin));
				default:
					return new SectionChange(SectionChange.REFUSED,
							R.string.uw2_section_storage_failed);
			}
		}
	}

	void loadWallets() {
		local(() -> wallets.postValue(items(manager.wallets())));
	}

	private List<WalletItem> items(List<WalletRecord> records)
			throws Exception {
		List<WalletItem> out = new ArrayList<>();
		for (WalletRecord r : records) {
			out.add(new WalletItem(r.id, manager.displayName(r), r.hasPassword,
					inOrder(manager.shownAssets(r.id))));
		}
		return Collections.unmodifiableList(out);
	}

	void loadBitcoinWallets() {
		local(() -> {
			if (!manager.sectionUnlocked()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			List<WalletRecord> out = new ArrayList<>();
			for (WalletRecord r : store.listWallets()) {
				if (r.coin == WalletCoin.BTC) out.add(r);
			}
			bitcoinWallets.postValue(Collections.unmodifiableList(out));
		});
	}

	void createNew(String name, char[] password) {
		blocking(() -> {
			char[] words = null;
			try {
				words = manager.newPhrase();
				String id = manager.create(name, words.clone(), password);
				synchronized (backups) {
					backups.put(id, name);
				}
				hold(words);
				created.postValue(new Event<>(new Created(id, name, words)));
				words = null;
				wallets.postValue(items(manager.wallets()));
			} finally {
				if (words != null) Arrays.fill(words, '\0');
				Arrays.fill(password, '\0');
			}
		}, password);
	}

	void restore(String name, char[] words, char[] password,
			@Nullable Long fromDateMs) {
		blocking(() -> {
			try {
				String id = manager.restore(name, words, password, fromDateMs);
				created.postValue(new Event<>(new Created(id, name, null)));
				wallets.postValue(items(manager.wallets()));
			} finally {
				Arrays.fill(words, '\0');
				Arrays.fill(password, '\0');
			}
		}, words, password);
	}

	void reuseBitcoin(String bitcoinWalletId, char[] bitcoinSectionCredential,
			@Nullable char[] bitcoinPassword, String name, char[] password,
			@Nullable Long fromDateMs) {
		blocking(() -> {
			try {
				if (bitcoinSectionCredential.length == 0) {
					throw new EthWalletException(
							EthWalletException.Reason.EMPTY_PASSWORD);
				}
				String id = manager.reuseBitcoinPhrase(bitcoinWalletId,
						bitcoinSectionCredential, bitcoinPassword, name,
						password, fromDateMs);
				created.postValue(new Event<>(new Created(id, name, null)));
				wallets.postValue(items(manager.wallets()));
			} finally {
				Arrays.fill(bitcoinSectionCredential, '\0');
				if (bitcoinPassword != null) Arrays.fill(bitcoinPassword, '\0');
				Arrays.fill(password, '\0');
			}
		}, bitcoinSectionCredential, bitcoinPassword, password);
	}

	long open(String walletId, @Nullable char[] password) {
		long ticket = openTickets.incrementAndGet();
		boolean shows = password == null;
		if (shows) opening.postValue(true);
		boolean accepted = local(() -> {
			long epoch = lockEpoch.get();
			try {
				EthBalances b;
				try {
					b = manager.openChecked(walletId, password);
				} catch (EthWalletException e) {
					if (e.reason()
							!= EthWalletException.Reason.WRONG_PASSWORD) {
						throw e;
					}
					error.postValue(new Event<>(
							store.passwordThrottled(walletId)
									? R.string.wallet_auth_too_many
									: R.string.wallet_wrong_password));
					return;
				}
				List<EthWallet.HistoryRow> h = manager.history(walletId);
				List<WalletBalanceCache.Asset> shown =
						inOrder(manager.shownAssets(walletId));
				synchronized (state) {
					if (epoch != lockEpoch.get() || known != Section.OPEN) {
						throw new EthWalletException(
								EthWalletException.Reason.SESSION_INVALIDATED);
					}
					openId = walletId;
					refresh.forget();
					refreshStatus.postValue(EthRefresh.Status.IDLE);
					shownAssets.postValue(shown);
					balances.postValue(b);
					history.postValue(h);
					Event<String> ev = new Event<>(walletId);
					announced = new Announced(ev, ticket);
					opened.postValue(ev);
				}
				publishFiat();
			} finally {
				if (shows && ticket == openTickets.get()) {
					opening.postValue(false);
				}
			}
		}, password);
		if (!accepted && shows) opening.postValue(false);
		return ticket;
	}

	long ticketOf(@Nullable Event<String> ev) {
		Announced a = announced;
		return ev != null && a != null && a.event == ev ? a.ticket : 0;
	}

	void close() {
		forgetOpen();
		local(() -> {
			try {
				manager.close();
			} finally {
				forgetOpen();
			}
		});
	}

	private void forgetOpen() {
		synchronized (state) {
			openId = null;
			opened.postValue(null);
			shownAssets.postValue(null);
			balances.postValue(null);
			history.postValue(null);
			receive.postValue(null);
			plan.postValue(null);
			confirm.postValue(null);
			max.postValue(null);
			sent.postValue(null);
			phrase.postValue(null);
			privateKey.postValue(null);
			tokens.postValue(null);
			deleteCheck.postValue(null);
			forgetWork();
		}
		dropUnclaimed();
		wipeKeys();
		forgetDates();
	}

	void screenStarted(String walletId) {
		if (!walletId.equals(openWalletId())) return;
		showCached(walletId);
		startPolling(walletId);
	}

	void screenFocused(String walletId, boolean focused) {
		if (!focused || !walletId.equals(openWalletId())) return;
		refreshIfStale(walletId);
	}

	void showCached(String walletId) {
		local(() -> {
			long epoch = lockEpoch.get();
			List<WalletBalanceCache.Asset> shown =
					inOrder(manager.shownAssets(walletId));
			EthBalances b = manager.balances(walletId);
			List<EthWallet.HistoryRow> rows = manager.history(walletId);
			synchronized (state) {
				if (!showing(epoch, walletId)) return;
				shownAssets.postValue(shown);
				balances.postValue(b);
				history.postValue(rows);
			}
			publishFiat();
		});
	}

	void refresh(String walletId) {
		if (!walletId.equals(openWalletId())) return;
		long epoch = lockEpoch.get();
		if (!refresh.begin()) return;
		publishRefresh(epoch, walletId);
		boolean accepted = local(() -> {
			boolean asked = false;
			try {
				asked = poller.refreshNow(walletId);
				if (!asked && showing(epoch, walletId)) {
					poller.start(walletId, newPollListener(walletId));
					asked = poller.refreshNow(walletId);
				}
			} finally {
				if (!asked) {
					refresh.refused();
					publishRefresh(epoch, walletId);
				}
			}
		});
		if (!accepted) {
			refresh.refused();
			publishRefresh(epoch, walletId);
			return;
		}
		main.postDelayed(() -> {
			if (refresh.expire()) publishRefresh(epoch, walletId);
		}, EthRefresh.ASK_AGAIN_MS);
	}

	private void readShown(long epoch, String walletId) {
		refresh.reading();
		publishRefresh(epoch, walletId);
		boolean accepted = network(() -> {
			EthBalances fresh = null;
			try {
				fresh = manager.refreshBalances(walletId);
				synchronized (state) {
					if (showing(epoch, walletId)) balances.postValue(fresh);
				}
				try {
					manager.poll(walletId);
				} finally {
					postHistory(epoch, walletId);
				}
			} catch (EthWalletException e) {
				if (e.reason()
						== EthWalletException.Reason.SESSION_INVALIDATED) {
					throw e;
				}
			} finally {
				refresh.read(fresh);
				publishRefresh(epoch, walletId);
			}
		});
		if (!accepted) {
			refresh.read(null);
			publishRefresh(epoch, walletId);
		}
	}

	private void publishRefresh(long epoch, String walletId) {
		synchronized (state) {
			if (!showing(epoch, walletId)) return;
			EthRefresh.Status now = refresh.status();
			updating.postValue(now.updating);
			refreshStatus.postValue(now);
		}
	}

	private boolean showing(long epoch, String walletId) {
		return epoch == lockEpoch.get() && known == Section.OPEN
				&& walletId.equals(openId);
	}

	EthWalletManager.Listener newPollListener(String walletId) {
		long token = pollToken.incrementAndGet();
		long epoch = lockEpoch.get();
		return new EthWalletManager.Listener() {
			@Override
			public void onPolled(String id, EthBalances b) {
				if (!id.equals(walletId) || token != pollToken.get()) return;
				List<EthWallet.HistoryRow> rows = null;
				try {
					rows = manager.history(id);
				} catch (EthWalletException | RuntimeException ignored) {
				}
				publishFiat();
				synchronized (state) {
					if (token != pollToken.get() || !showing(epoch, walletId)) {
						return;
					}
					refresh.polled(b);
					balances.postValue(b);
					if (rows != null) history.postValue(rows);
					EthRefresh.Status now = refresh.status();
					updating.postValue(now.updating);
					refreshStatus.postValue(now);
				}
			}

			@Override
			public void onRefreshing(String id, boolean active) {
				if (!id.equals(walletId)) return;
				synchronized (state) {
					if (token != pollToken.get() || !showing(epoch, walletId)) {
						return;
					}
					if (active) refresh.started();
					else refresh.finished();
					EthRefresh.Status now = refresh.status();
					updating.postValue(now.updating);
					refreshStatus.postValue(now);
				}
			}

			@Override
			public void onCycleEnded(String id,
					EthWalletManager.Outcome outcome, long lastVerifiedAt) {
				if (!id.equals(walletId)) return;
				synchronized (state) {
					if (token != pollToken.get() || !showing(epoch, walletId)) {
						return;
					}
					refresh.ended(outcome);
					EthRefresh.Status now = refresh.status();
					updating.postValue(now.updating);
					refreshStatus.postValue(now);
				}
				if (outcome != EthWalletManager.Outcome.POSTPONED) return;
				main.postDelayed(() -> {
					if (refresh.expire()) publishRefresh(epoch, walletId);
				}, EthRefresh.ASK_AGAIN_MS);
			}
		};
	}

	void startPolling(String walletId) {
		EthWalletManager.Listener l = newPollListener(walletId);
		local(() -> poller.start(walletId, l));
	}

	void stopPolling() {
		synchronized (state) {
			pollToken.incrementAndGet();
			refresh.paused();
			updating.postValue(false);
			refreshStatus.postValue(refresh.status());
		}
		local(poller::stop);
	}

	void refreshIfStale(String walletId) {
		local(() -> poller.refreshIfStale(walletId));
	}

	void loadTokens(String walletId) {
		local(() -> {
			long epoch = lockEpoch.get();
			List<EthWalletManager.TokenState> states =
					manager.tokenStates(walletId);
			Set<WalletBalanceCache.Asset> swaps =
					ThorSwapService.openSwapAssets(store, walletId);
			List<TokenRow> rows = new ArrayList<>();
			for (EthWalletManager.TokenState s : states) {
				if (!allAssets().contains(s.asset)) continue;
				rows.add(new TokenRow(s.asset, s.shown, askBeforeHiding(s, swaps)));
			}
			if (!manager.sectionUnlocked()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			synchronized (state) {
				if (epoch != lockEpoch.get() || known != Section.OPEN) return;
				tokens.postValue(new Event<>(new TokenList(walletId, rows)));
			}
		});
	}

	void setTokenShown(String walletId, WalletBalanceCache.Asset asset,
			boolean show) {
		local(() -> {
			long epoch = lockEpoch.get();
			Set<WalletBalanceCache.Asset> hidden;
			try {
				hidden = manager.setTokenShown(walletId, asset, show);
			} catch (Exception e) {
				boolean stored = !show;
				try {
					stored = !manager.hiddenTokens(walletId).contains(asset);
				} catch (Exception ignored) {
				}
				tokenRestore.postValue(new Event<>(new TokenRestore(walletId,
						asset, stored)));
				throw e;
			}
			EthBalances b = manager.balances(walletId);
			List<EthWallet.HistoryRow> rows = manager.history(walletId);
			synchronized (state) {
				if (showing(epoch, walletId)) {
					shownAssets.postValue(onScreen(hidden));
					balances.postValue(b);
					history.postValue(rows);
				}
			}
			wallets.postValue(items(manager.wallets()));
			if (show) readShown(epoch, walletId);
		});
	}

	private void postHistory(long epoch, String walletId)
			throws EthWalletException {
		List<EthWallet.HistoryRow> rows = manager.history(walletId);
		synchronized (state) {
			if (showing(epoch, walletId)) history.postValue(rows);
		}
	}

	long prepare(String walletId, EthWallet.SendRequest request,
			String currency) {
		return review(walletId, Review.Kind.SEND, request,
				() -> manager.prepare(walletId, request, currency));
	}

	long prepareSpeedUp(String walletId, byte[] txHash) {
		return review(walletId, Review.Kind.SPEED_UP, null,
				() -> manager.prepareSpeedUp(walletId, txHash));
	}

	long prepareCancel(String walletId, byte[] txHash) {
		return review(walletId, Review.Kind.CANCEL, null,
				() -> manager.prepareCancel(walletId, txHash));
	}

	void dropReview() {
		synchronized (state) {
			reviewRequests.incrementAndGet();
			review.postValue(null);
		}
	}

	private interface Planner {
		EthSendPlan plan() throws EthWalletException;
	}

	private long review(String walletId, Review.Kind kind,
			@Nullable EthWallet.SendRequest request, Planner planner) {
		long epoch = lockEpoch.get();
		long ticket;
		synchronized (state) {
			ticket = reviewRequests.incrementAndGet();
			review.postValue(new Review(ticket, walletId, kind, true, 0));
		}
		boolean accepted = network(() -> {
			if (ticket != reviewRequests.get()) return;
			EthSendPlan made = null;
			EthWalletException.Reason asks = null;
			int message = 0;
			try {
				made = planner.plan();
			} catch (EthWalletException e) {
				if (e.reason()
						== EthWalletException.Reason.SESSION_INVALIDATED) {
					endReview(ticket);
					throw e;
				}
				if (request != null
						&& EthErrorText.asksForConfirmation(e.reason())) {
					asks = e.reason();
				} else {
					message = EthErrorText.messageFor(e);
				}
			} catch (RuntimeException e) {
				message = EthErrorText.messageFor(e);
			}
			synchronized (state) {
				if (ticket != reviewRequests.get()
						|| !showing(epoch, walletId)) {
					return;
				}
				if (made != null) {
					review.postValue(null);
					plan.postValue(new Event<>(made));
				} else if (asks != null && request != null) {
					review.postValue(null);
					confirm.postValue(new Event<>(new Confirm(asks, request)));
				} else {
					review.postValue(new Review(ticket, walletId, kind, false,
							message));
				}
			}
		});
		if (!accepted) endReview(ticket);
		return ticket;
	}

	private void endReview(long ticket) {
		synchronized (state) {
			if (ticket == reviewRequests.get()) review.postValue(null);
		}
	}

	long max(String walletId, @Nullable String destination, boolean fast,
			boolean swap) {
		long request = maxRequests.incrementAndGet();
		network(() -> {
			if (request != maxRequests.get()) return;
			long epoch = lockEpoch.get();
			BigInteger amount = null;
			int message = 0;
			try {
				amount = manager.maxEth(walletId, destination, fast, swap);
			} catch (EthWalletException e) {
				message = EthErrorText.messageFor(e);
			}
			synchronized (state) {
				if (!showing(epoch, walletId)) return;
				max.postValue(new Event<>(new Max(walletId, request, amount,
						message)));
			}
		});
		return request;
	}

	boolean authorizeAndSend(EthSendPlan reviewed, char[] credential,
			@Nullable char[] walletPassword) {
		long epoch = lockEpoch.get();
		String walletId = reviewed.walletId();
		if (!sendingNow.compareAndSet(false, true)) {
			wipe(credential, walletPassword);
			return false;
		}
		hold(credential);
		if (walletPassword != null) hold(walletPassword);
		sending.postValue(true);
		boolean accepted = network(() -> {
			try {
				if (epoch != lockEpoch.get()) {
					throw new EthWalletException(
							EthWalletException.Reason.SESSION_INVALIDATED);
				}
				EthSendGate.Authorization auth = manager.authorize(reviewed,
						credential, walletPassword);
				EthWallet.SendResult result = manager.send(auth, reviewed);
				synchronized (state) {
					if (showing(epoch, walletId)) {
						sent.postValue(new Event<>(new Sent(reviewed, result)));
					}
				}
			} finally {
				release(credential);
				if (walletPassword != null) release(walletPassword);
				sendingNow.set(false);
				sending.postValue(false);
				try {
					postHistory(epoch, walletId);
				} catch (EthWalletException | RuntimeException ignored) {
				}
			}
		}, credential, walletPassword);
		if (!accepted) {
			release(credential);
			if (walletPassword != null) release(walletPassword);
			sendingNow.set(false);
			sending.postValue(false);
		}
		return accepted;
	}

	void showReceive(String walletId) {
		local(() -> {
			long epoch = lockEpoch.get();
			EthAddress address = manager.receiveAddress(walletId);
			synchronized (state) {
				if (!showing(epoch, walletId)) return;
				receive.postValue(new Event<>(new Receive(walletId,
						address)));
			}
		});
	}

	void rename(String walletId, String name) {
		local(() -> {
			manager.rename(walletId, name);
			renamed.postValue(new Event<>(name));
			wallets.postValue(items(manager.wallets()));
		});
	}

	void changePassword(String walletId, char[] oldPassword,
			char[] newPassword) {
		blocking(() -> {
			try {
				String id = manager.changePassword(walletId, oldPassword,
						newPassword);
				passwordChanged.postValue(new Event<>(id));
				wallets.postValue(items(manager.wallets()));
			} catch (EthWalletException e) {
				if (e.reason() != EthWalletException.Reason.STORAGE_FAILED) {
					throw e;
				}
				error.postValue(new Event<>(R.string.eth_error_password_unchanged));
			} finally {
				Arrays.fill(oldPassword, '\0');
				Arrays.fill(newPassword, '\0');
			}
		}, oldPassword, newPassword);
	}

	void delete(String walletId, char[] credential,
			@Nullable char[] walletPassword, boolean acknowledgePending) {
		blocking(() -> {
			try {
				manager.delete(walletId, credential, walletPassword,
						acknowledgePending);
				pendingRefused.remove(walletId);
				backupShown(walletId);
				deleted.postValue(new Event<>(walletId));
				wallets.postValue(items(manager.wallets()));
			} catch (EthWalletException e) {
				if (e.reason()
						== EthWalletException.Reason.PENDING_TRANSACTIONS) {
					pendingRefused.add(walletId);
				}
				throw e;
			} finally {
				Arrays.fill(credential, '\0');
				if (walletPassword != null) Arrays.fill(walletPassword, '\0');
			}
		}, credential, walletPassword);
	}

	void prepareDelete(String walletId) {
		long epoch = lockEpoch.get();
		long ticket;
		synchronized (state) {
			ticket = deleteRequests.incrementAndGet();
			deleteChecking.postValue(new Work(ticket, walletId, true, 0));
		}
		boolean accepted = network(() -> {
			try {
				if (ticket != deleteRequests.get()
						|| epoch != lockEpoch.get()) {
					return;
				}
				boolean funds;
				boolean hiddenUnknown;
				try {
					EthWalletManager.DeleteFunds f =
							manager.fundsBeforeDelete(walletId);
					funds = !f.amounts.isEmpty();
					hiddenUnknown = f.hiddenUnknown;
				} catch (EthWalletException e) {
					if (e.reason()
							== EthWalletException.Reason.SESSION_INVALIDATED) {
						throw e;
					}
					funds = true;
					hiddenUnknown = false;
				} catch (RuntimeException e) {
					funds = true;
					hiddenUnknown = false;
				}
				boolean pending = pendingRefused.contains(walletId);
				try {
					pending |= EthText.hasUnminedSends(
							manager.history(walletId));
				} catch (EthWalletException | RuntimeException ignored) {
				}
				synchronized (state) {
					if (ticket != deleteRequests.get()
							|| epoch != lockEpoch.get()
							|| known != Section.OPEN) {
						return;
					}
					deleteCheck.postValue(new Event<>(new DeleteCheck(walletId,
							funds, hiddenUnknown, pending)));
				}
			} finally {
				endDeleteCheck(ticket);
			}
		});
		if (!accepted) endDeleteCheck(ticket);
	}

	private void endDeleteCheck(long ticket) {
		synchronized (state) {
			if (ticket == deleteRequests.get()) deleteChecking.postValue(null);
		}
	}

	long checkSender(String walletId) {
		long epoch = lockEpoch.get();
		long ticket;
		synchronized (state) {
			ticket = senderRequests.incrementAndGet();
			sender.postValue(new Work(ticket, walletId, true, 0));
		}
		boolean accepted = network(() -> {
			if (ticket != senderRequests.get()) return;
			boolean distinct;
			int message = 0;
			try {
				distinct = manager.sendOperatorDistinct(walletId);
				if (!distinct) message = R.string.eth_error_send_node;
			} catch (EthWalletException e) {
				if (e.reason()
						== EthWalletException.Reason.SESSION_INVALIDATED) {
					endSender(ticket);
					throw e;
				}
				distinct = false;
				message = EthErrorText.messageFor(e);
			} catch (RuntimeException e) {
				distinct = false;
				message = EthErrorText.messageFor(e);
			}
			synchronized (state) {
				if (ticket != senderRequests.get()
						|| !showing(epoch, walletId)) {
					return;
				}
				if (distinct) {
					sender.postValue(null);
					senderChecked.postValue(new Event<>(true));
				} else {
					sender.postValue(new Work(ticket, walletId, false,
							message));
				}
			}
		});
		if (!accepted) endSender(ticket);
		return ticket;
	}

	void dropSender() {
		synchronized (state) {
			senderRequests.incrementAndGet();
			sender.postValue(null);
		}
	}

	private void endSender(long ticket) {
		synchronized (state) {
			if (ticket == senderRequests.get()) sender.postValue(null);
		}
	}

	void revealPhrase(String walletId, boolean walletHasPassword,
			char[] secret) {
		blocking(() -> {
			char[] words = null;
			try {
				requireSecretKind(walletId, walletHasPassword);
				if (walletHasPassword) {
					if (!manager.sectionUnlocked()) {
						throw new EthWalletException(
								EthWalletException.Reason.SESSION_INVALIDATED);
					}
					words = loadPhrase(walletId, secret);
				} else {
					if (!manager.unlockSection(secret)) {
						throw new EthWalletException(
								EthWalletException.Reason.WRONG_PASSWORD);
					}
					words = loadPhrase(walletId, null);
				}
				hold(words);
				synchronized (secrets) {
					unclaimed.add(words);
				}
				phrase.postValue(new Event<>(new Phrase(walletId, words)));
				words = null;
			} finally {
				if (words != null) Arrays.fill(words, '\0');
				Arrays.fill(secret, '\0');
				publishQuietly();
			}
		}, secret);
	}

	void revealPrivateKey(String walletId, boolean walletHasPassword,
			char[] secret) {
		long epoch = lockEpoch.get();
		blocking(() -> {
			char[] words = null;
			WalletKeys keys = null;
			try {
				requireSecretKind(walletId, walletHasPassword);
				if (walletHasPassword) {
					if (!manager.sectionUnlocked()) {
						throw new EthWalletException(
								EthWalletException.Reason.SESSION_INVALIDATED);
					}
					try {
						words = loadPhrase(walletId, secret);
					} catch (EthWalletException e) {
						if (e.reason()
								!= EthWalletException.Reason.WRONG_PASSWORD) {
							throw e;
						}
						error.postValue(new Event<>(
								store.passwordThrottled(walletId)
										? R.string.wallet_auth_too_many
										: R.string.eth_error_wrong_password));
						return;
					}
				} else {
					if (!manager.unlockSection(secret)) {
						error.postValue(new Event<>(
								manager.credentialThrottled()
										? R.string.wallet_auth_too_many
										: R.string.eth_error_wrong_password));
						return;
					}
					words = loadPhrase(walletId, null);
				}
				try {
					keys = EthKeyExport.reveal(words,
							manager.storedAddress(walletId));
				} catch (WalletKeys.UnavailableException e) {
					keys = null;
				}
				synchronized (state) {
					if (epoch != lockEpoch.get() || known != Section.OPEN) {
						throw new EthWalletException(
								EthWalletException.Reason.SESSION_INVALIDATED);
					}
					if (keys != null) {
						synchronized (secrets) {
							heldKeys.add(keys);
						}
					}
					privateKey.postValue(new Event<>(
							new PrivateKey(walletId, keys)));
					keys = null;
				}
			} finally {
				if (keys != null) keys.wipe();
				if (words != null) Arrays.fill(words, '\0');
				Arrays.fill(secret, '\0');
				publishQuietly();
			}
		}, secret);
	}

	private void requireSecretKind(String walletId, boolean walletHasPassword)
			throws Exception {
		boolean guarded = false;
		boolean found = false;
		for (WalletRecord r : manager.wallets()) {
			if (r.id.equals(walletId)) {
				found = true;
				guarded = r.hasPassword;
			}
		}
		if (!found) throw new IllegalArgumentException("wallet");
		if (guarded != walletHasPassword) {
			throw new EthWalletException(
					EthWalletException.Reason.WRONG_PASSWORD);
		}
	}

	private char[] loadPhrase(String walletId, @Nullable char[] password)
			throws Exception {
		boolean known = false;
		for (WalletRecord r : manager.wallets()) {
			if (r.id.equals(walletId)) known = true;
		}
		if (!known) throw new IllegalArgumentException("wallet");
		try {
			return store.loadMnemonicChars(walletId, password);
		} catch (SecurityException e) {
			throw new EthWalletException(password == null || password.length == 0
					? EthWalletException.Reason.EMPTY_PASSWORD
					: EthWalletException.Reason.WRONG_PASSWORD);
		}
	}

	void loadNodeConfig() {
		local(() -> nodeConfig.postValue(manager.nodeConfig()));
	}

	void saveNodeConfig(EthEndpointConfig next) {
		local(() -> {
			manager.saveNodeConfig(next);
			nodeConfig.postValue(manager.nodeConfig());
		});
	}

	EthEndpointConfig.Health.State nodeState(EthEndpoint endpoint) {
		return manager.nodeState(endpoint);
	}

	void checkNode(EthEndpoint endpoint,
			Consumer<EthEndpointConfig.Health.State> done) {
		run(() -> done.accept(manager.checkNode(endpoint)), false);
	}

	static final long NODE_WATCH_MS = 5_000;

	Runnable watchNodes(Consumer<
			com.professor.zerion.android.vault.wallet.eth.EthNodeStatus> shown) {
		return watchNodes(shown, NODE_WATCH_MS);
	}

	Runnable watchNodes(Consumer<
			com.professor.zerion.android.vault.wallet.eth.EthNodeStatus> shown,
			long everyMs) {
		Object gate = new Object();
		boolean[] stopped = {false};
		Thread watcher = new Thread(() -> {
			try {
				shown.accept(manager.nodeStatus());
				while (true) {
					synchronized (gate) {
						if (stopped[0]) return;
					}
					shown.accept(manager.checkedNodeStatus());
					synchronized (gate) {
						if (stopped[0]) return;
						gate.wait(everyMs);
						if (stopped[0]) return;
					}
				}
			} catch (Exception ignored) {
			}
		}, "EthNodeWatch");
		watcher.setDaemon(true);
		watcher.start();
		return () -> {
			synchronized (gate) {
				stopped[0] = true;
				gate.notifyAll();
			}
		};
	}

	private interface Task {
		void run() throws Exception;
	}

	private void run(Task task, boolean showBusy) {
		run(task, showBusy, null);
	}

	private void run(Task task, boolean showBusy, @Nullable char[] secret) {
		if (showBusy) busy.postValue(true);
		try {
			executor.execute(() -> {
				try {
					task.run();
				} catch (Throwable t) {
					fail(t);
				} finally {
					if (secret != null) Arrays.fill(secret, '\0');
					if (showBusy) busy.postValue(false);
				}
			});
		} catch (RejectedExecutionException e) {
			if (secret != null) Arrays.fill(secret, '\0');
			if (showBusy) busy.postValue(false);
		}
	}

	private void fail(Throwable t) {
		error.postValue(new Event<>(EthErrorText.messageFor(t)));
		if (t instanceof EthWalletException && ((EthWalletException) t).reason()
				== EthWalletException.Reason.SESSION_INVALIDATED) {
			publishQuietly();
		}
	}

	@Override
	protected void onCleared() {
		vault.removeLockListener(lockHook);
		main.removeCallbacksAndMessages(null);
		wipeSecrets();
		try {
			local.execute(() -> {
				poller.stop();
				manager.close();
			});
		} catch (RejectedExecutionException ignored) {
		}
		for (ExecutorService e : owned) e.shutdown();
		super.onCleared();
	}
}
