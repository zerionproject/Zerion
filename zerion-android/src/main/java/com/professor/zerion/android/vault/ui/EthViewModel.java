package com.professor.zerion.android.vault.ui;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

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
	@Nullable
	private final ExecutorService ownExecutor;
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
		this(application, manager, store, vault,
				Executors.newSingleThreadExecutor(r -> {
					Thread t = new Thread(r, "EthUi");
					t.setDaemon(true);
					return t;
				}), true);
	}

	EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor executor) {
		this(application, manager, store, vault, executor, false);
	}

	private EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, VaultManager vault, Executor executor,
			boolean owned) {
		super(application);
		this.manager = manager;
		this.store = store;
		this.vault = vault;
		this.executor = executor;
		this.ownExecutor = owned && executor instanceof ExecutorService
				? (ExecutorService) executor : null;
		vault.addLockListener(lockHook);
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
		run(() -> {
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
		}, false);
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
	}

	void refreshSection() {
		run(this::publishSection, false);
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
		updating.postValue(false);
	}

	private void onVaultLocked() {
		forget();
		try {
			executor.execute(() -> {
				wipeSecrets();
				clearData();
				publishQuietly();
			});
		} catch (RejectedExecutionException ignored) {
		}
	}

	void setupSection(boolean pin, char[] value) {
		char[] again = value.clone();
		run(() -> {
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
		}, true);
	}

	void unlockSection(char[] value) {
		run(() -> {
			try {
				if (!manager.unlockSection(value)) {
					throw new EthWalletException(
							EthWalletException.Reason.WRONG_PASSWORD);
				}
			} finally {
				Arrays.fill(value, '\0');
				publishQuietly();
			}
		}, true);
	}

	void lockSection() {
		forget();
		run(() -> {
			manager.lockSection();
			wipeSecrets();
			clearData();
			publishSection();
		}, false);
	}

	void changeSection(char[] current, boolean newPin, char[] next) {
		hold(current);
		hold(next);
		run(() -> {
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
		}, false);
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
		run(() -> wallets.postValue(items(manager.wallets())), false);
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
		run(() -> {
			if (!manager.sectionUnlocked()) {
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			List<WalletRecord> out = new ArrayList<>();
			for (WalletRecord r : store.listWallets()) {
				if (r.coin == WalletCoin.BTC) out.add(r);
			}
			bitcoinWallets.postValue(Collections.unmodifiableList(out));
		}, false);
	}

	void createNew(String name, char[] password) {
		run(() -> {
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
		}, true);
	}

	void restore(String name, char[] words, char[] password,
			@Nullable Long fromDateMs) {
		run(() -> {
			try {
				String id = manager.restore(name, words, password, fromDateMs);
				created.postValue(new Event<>(new Created(id, name, null)));
				wallets.postValue(items(manager.wallets()));
			} finally {
				Arrays.fill(words, '\0');
				Arrays.fill(password, '\0');
			}
		}, true);
	}

	void reuseBitcoin(String bitcoinWalletId, char[] bitcoinSectionCredential,
			@Nullable char[] bitcoinPassword, String name, char[] password,
			@Nullable Long fromDateMs) {
		run(() -> {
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
		}, true);
	}

	long open(String walletId, @Nullable char[] password) {
		long ticket = openTickets.incrementAndGet();
		run(() -> {
			long epoch = lockEpoch.get();
			EthBalances b;
			try {
				b = manager.openChecked(walletId, password);
			} catch (EthWalletException e) {
				if (e.reason() != EthWalletException.Reason.WRONG_PASSWORD) {
					throw e;
				}
				error.postValue(new Event<>(R.string.wallet_wrong_password));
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
				shownAssets.postValue(shown);
				balances.postValue(b);
				history.postValue(h);
				Event<String> ev = new Event<>(walletId);
				announced = new Announced(ev, ticket);
				opened.postValue(ev);
			}
			publishFiat();
		}, password == null, password);
		return ticket;
	}

	long ticketOf(@Nullable Event<String> ev) {
		Announced a = announced;
		return ev != null && a != null && a.event == ev ? a.ticket : 0;
	}

	void close() {
		forgetOpen();
		run(() -> {
			try {
				manager.close();
			} finally {
				forgetOpen();
			}
		}, false);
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
			tokens.postValue(null);
			deleteCheck.postValue(null);
			updating.postValue(false);
		}
		dropUnclaimed();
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
		run(() -> {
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
		}, false);
	}

	void refresh(String walletId) {
		run(() -> {
			long epoch = lockEpoch.get();
			EthBalances b = manager.refreshBalances(walletId);
			publish(epoch, walletId, b, manager.history(walletId));
			try {
				manager.poll(walletId);
			} finally {
				publish(epoch, walletId, manager.balances(walletId),
						manager.history(walletId));
			}
			try {
				manager.refreshRates(walletId);
			} catch (EthWalletException | RuntimeException ignored) {
			}
			publishFiat();
		}, true);
	}

	private boolean showing(long epoch, String walletId) {
		return epoch == lockEpoch.get() && known == Section.OPEN
				&& walletId.equals(openId);
	}

	private void publish(long epoch, String walletId, EthBalances b,
			@Nullable List<EthWallet.HistoryRow> rows) {
		synchronized (state) {
			if (!showing(epoch, walletId)) return;
			balances.postValue(b);
			if (rows != null) history.postValue(rows);
		}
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
					balances.postValue(b);
					if (rows != null) history.postValue(rows);
				}
			}

			@Override
			public void onRefreshing(String id, boolean active) {
				if (!id.equals(walletId)) return;
				synchronized (state) {
					if (token != pollToken.get() || !showing(epoch, walletId)) {
						return;
					}
					updating.postValue(active);
				}
			}
		};
	}

	void startPolling(String walletId) {
		EthWalletManager.Listener l = newPollListener(walletId);
		run(() -> manager.startPolling(walletId, l), false);
	}

	void stopPolling() {
		synchronized (state) {
			pollToken.incrementAndGet();
			updating.postValue(false);
		}
		run(manager::stopPolling, false);
	}

	void refreshIfStale(String walletId) {
		run(() -> manager.refreshIfStale(walletId), false);
	}

	void loadTokens(String walletId) {
		run(() -> {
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
		}, false);
	}

	void setTokenShown(String walletId, WalletBalanceCache.Asset asset,
			boolean show) {
		run(() -> {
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
			if (!show) return;
			EthBalances fresh = manager.refreshBalances(walletId);
			synchronized (state) {
				if (showing(epoch, walletId)) balances.postValue(fresh);
			}
			try {
				manager.poll(walletId);
			} finally {
				postHistory(epoch, walletId);
			}
		}, true);
	}

	private void postHistory(long epoch, String walletId)
			throws EthWalletException {
		List<EthWallet.HistoryRow> rows = manager.history(walletId);
		synchronized (state) {
			if (showing(epoch, walletId)) history.postValue(rows);
		}
	}

	void prepare(String walletId, EthWallet.SendRequest request,
			String currency) {
		run(() -> {
			try {
				plan.postValue(new Event<>(manager.prepare(walletId, request,
						currency)));
			} catch (EthWalletException e) {
				if (EthErrorText.asksForConfirmation(e.reason())) {
					confirm.postValue(new Event<>(new Confirm(e.reason(),
							request)));
					return;
				}
				throw e;
			}
		}, true);
	}

	long max(String walletId, @Nullable String destination, boolean fast,
			boolean swap) {
		long request = maxRequests.incrementAndGet();
		run(() -> {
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
		}, false);
		return request;
	}

	void prepareSpeedUp(String walletId, byte[] txHash) {
		run(() -> plan.postValue(new Event<>(manager.prepareSpeedUp(walletId,
				txHash))), true);
	}

	void prepareCancel(String walletId, byte[] txHash) {
		run(() -> plan.postValue(new Event<>(manager.prepareCancel(walletId,
				txHash))), true);
	}

	void authorizeAndSend(EthSendPlan reviewed, char[] credential,
			@Nullable char[] walletPassword) {
		run(() -> {
			long epoch = lockEpoch.get();
			try {
				EthSendGate.Authorization auth = manager.authorize(reviewed,
						credential, walletPassword);
				EthWallet.SendResult result = manager.send(auth, reviewed);
				sent.postValue(new Event<>(new Sent(reviewed, result)));
			} finally {
				Arrays.fill(credential, '\0');
				if (walletPassword != null) Arrays.fill(walletPassword, '\0');
				try {
					postHistory(epoch, reviewed.walletId());
				} catch (EthWalletException | RuntimeException ignored) {
				}
			}
		}, true);
	}

	void showReceive(String walletId) {
		run(() -> {
			long epoch = lockEpoch.get();
			EthAddress address = manager.receiveAddress(walletId);
			synchronized (state) {
				if (!showing(epoch, walletId)) return;
				receive.postValue(new Event<>(new Receive(walletId,
						address)));
			}
		}, true);
	}

	void rename(String walletId, String name) {
		run(() -> {
			manager.rename(walletId, name);
			renamed.postValue(new Event<>(name));
			wallets.postValue(items(manager.wallets()));
		}, true);
	}

	void changePassword(String walletId, char[] oldPassword,
			char[] newPassword) {
		run(() -> {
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
		}, true);
	}

	void delete(String walletId, char[] credential,
			@Nullable char[] walletPassword, boolean acknowledgePending) {
		run(() -> {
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
		}, true);
	}

	void prepareDelete(String walletId) {
		run(() -> {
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
				pending |= EthText.hasUnminedSends(manager.history(walletId));
			} catch (EthWalletException | RuntimeException ignored) {
			}
			deleteCheck.postValue(new Event<>(new DeleteCheck(walletId, funds,
					hiddenUnknown, pending)));
		}, true);
	}

	void checkSender(String walletId) {
		run(() -> senderChecked.postValue(new Event<>(
				manager.sendOperatorDistinct(walletId))), true);
	}

	void revealPhrase(String walletId, boolean walletHasPassword,
			char[] secret) {
		run(() -> {
			char[] words = null;
			try {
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
		}, true);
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
		run(() -> nodeConfig.postValue(manager.nodeConfig()), false);
	}

	void saveNodeConfig(EthEndpointConfig next) {
		run(() -> {
			manager.saveNodeConfig(next);
			nodeConfig.postValue(manager.nodeConfig());
		}, true);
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
		wipeSecrets();
		try {
			executor.execute(() -> {
				manager.stopPolling();
				manager.close();
			});
		} catch (RejectedExecutionException ignored) {
		}
		if (ownExecutor != null) ownExecutor.shutdown();
		super.onCleared();
	}
}
