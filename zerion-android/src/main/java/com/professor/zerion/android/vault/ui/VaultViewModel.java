package com.professor.zerion.android.vault.ui;

import android.app.Application;
import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.crypto.NewPassword;
import com.professor.zerion.android.vault.crypto.ProtectedNoteCodec;
import com.professor.zerion.android.vault.keepass.KdbxException;
import com.professor.zerion.android.vault.keepass.KdbxReader;
import com.professor.zerion.android.vault.keepass.KeePassImport;
import com.professor.zerion.android.vault.model.PasswordEntry;
import com.professor.zerion.android.vault.model.PasswordEntryCodec;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.util.BookmarkRules;
import com.professor.zerion.android.vault.utils.SecureMemory;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.WalletFileWiper;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcNodeRouting;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.ElectrumClient;
import com.professor.zerion.android.vault.wallet.btc.SilentPaymentCoins;
import com.professor.zerion.android.vault.wallet.btc.SwapDepositGate;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapException;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.bitcoinj.crypto.MnemonicCode;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import javax.inject.Inject;
import javax.inject.Provider;

import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import org.zerionproject.core.api.db.DatabaseExecutor;
import org.zerionproject.core.api.plugin.TorSocksPort;

@NotNullByDefault
public class VaultViewModel extends AndroidViewModel {

	private static final Map<String, Integer> WALLET_ERRORS = new HashMap<>();

	static {
		WALLET_ERRORS.put(BtcWallet.ERR_FROZEN_COIN, R.string.wallet_err_frozen_coin);
		WALLET_ERRORS.put(BtcWallet.ERR_COIN_GONE, R.string.wallet_err_coin_gone);
		WALLET_ERRORS.put(BtcWallet.ERR_INVALID_ADDRESS, R.string.wallet_err_invalid_address);
		WALLET_ERRORS.put(BtcWallet.ERR_AMOUNT_RANGE, R.string.wallet_err_amount_range);
		WALLET_ERRORS.put(BtcWallet.ERR_NO_COINS, R.string.wallet_err_no_coins);
		WALLET_ERRORS.put(BtcWallet.ERR_BALANCE_AFTER_FEE, R.string.wallet_err_balance_after_fee);
		WALLET_ERRORS.put(BtcWallet.ERR_DUST, R.string.wallet_err_dust);
		WALLET_ERRORS.put(BtcWallet.ERR_INSUFFICIENT, R.string.wallet_err_insufficient);
		WALLET_ERRORS.put(BtcWallet.ERR_FEE_TOO_LOW, R.string.wallet_err_fee_too_low);
		WALLET_ERRORS.put(BtcWallet.ERR_ORACLE_UNREACHABLE, R.string.wallet_err_oracle_unreachable);
		WALLET_ERRORS.put(BtcWallet.ERR_SP_SELF_CHECK, R.string.wallet_err_sp_self_check);
		WALLET_ERRORS.put(BtcWallet.ERR_SP_NONE, R.string.wallet_err_sp_none);
		WALLET_ERRORS.put(BtcWallet.ERR_AMOUNT_AFTER_FEE, R.string.wallet_err_amount_after_fee);
		WALLET_ERRORS.put(BtcWallet.ERR_NOT_RECORDED, R.string.uw5_send_not_recorded);
		WALLET_ERRORS.put(BtcWallet.ERR_PLAN_CHANGED, R.string.uw6_plan_changed);
		WALLET_ERRORS.put(BtcWallet.ERR_WALLET_CLOSED, R.string.uw7_wallet_closed);
		WALLET_ERRORS.put(BtcWallet.ERR_CANNOT_STOP_WAITING,
				R.string.uw8_cannot_stop_waiting);
		WALLET_ERRORS.put(BtcWallet.ERR_CHECK_LATER, R.string.uw10_check_later);
		WALLET_ERRORS.put(BtcWallet.ERR_PENDING_UNREADABLE,
				R.string.uw6_pending_unreadable);
		WALLET_ERRORS.put(BtcWallet.ERR_SWAP_FEE_RATE,
				R.string.wallet_err_swap_fee_rate);
	}

	public enum VaultState {
		NOT_CREATED,
		LOCKED,
		UNLOCKED
	}

	private final VaultManager vaultManager;
	private final Executor dbExecutor;
	private static final Executor THUMB_DECODE_EXECUTOR =
			java.util.concurrent.Executors.newSingleThreadExecutor();

	private final MutableLiveData<VaultState> vaultState = new MutableLiveData<>();
	private final MutableLiveData<List<VaultItem>> vaultItems = new MutableLiveData<>();
	private final MutableLiveData<Map<String, String>> bookmarks =
			new MutableLiveData<>(new HashMap<>());
	private final Object bookmarkLock = new Object();
	private final Map<String, String> bookmarkUrls = new HashMap<>();
	private final Set<String> plainPasswordIds = new HashSet<>();
	private final MutableLiveData<String> errorMessage = new MutableLiveData<>();
	private final MutableLiveData<String> successMessage = new MutableLiveData<>();
	private final MutableLiveData<Boolean> isLoading = new MutableLiveData<>(false);
	private final MutableLiveData<Integer> progressPercent = new MutableLiveData<>(0);
	private final MutableLiveData<String> progressMessage = new MutableLiveData<>();
	private static final int EARLIER_VERSION_REMOVAL_ATTEMPTS = 2;
	private static final long NOT_FROM_THE_EDITOR = 0L;
	private final MutableLiveData<Event<DocumentSaveResult>> documentSaveResult =
			new MutableLiveData<>();
	private final Map<String, String> replacedDocuments =
			new java.util.concurrent.ConcurrentHashMap<>();
	private final SaveLedger<DocumentSaveResult> documentSaves =
			new SaveLedger<>();
	private final MutableLiveData<Event<NoteSaveResult>> noteSaveResult =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> unlockConfirmation =
			new MutableLiveData<>(false);
	private final Object unlockConfirmationLock = new Object();
	@Nullable
	private char[] firstUnlockEntry;
	private final MutableLiveData<Boolean> unlockNewPassword =
			new MutableLiveData<>(false);
	@Nullable
	private char[] newPasswordOpener;
	private long unlockConfirmationEpoch;
	private final SaveLedger<NoteSaveResult> noteSaves = new SaveLedger<>();
	private final Map<Long, UnsavedNote> unsavedNotes = new HashMap<>();

	private static final Executor WALLET_EXECUTOR =
			Executors.newSingleThreadExecutor();
	private static final Executor DERIVE_EXECUTOR =
			Executors.newSingleThreadExecutor();
	private static final Executor CRYPTO_EXECUTOR =
			Executors.newSingleThreadExecutor();
	private static final Executor AUTH_EXECUTOR =
			Executors.newSingleThreadExecutor();

	private final WalletStore walletStore;
	private final int torSocksPort;
	private final BtcWalletSettings walletSettings;
	private final BtcNodeRouting nodeRouting;
	private final WalletCredential walletCredential;
	private final WalletCredential moneroCredential;

	private final MutableLiveData<List<WalletRecord>> wallets =
			new MutableLiveData<>(new ArrayList<>());
	private final MutableLiveData<Long> btcBalanceSat = new MutableLiveData<>();
	private final MutableLiveData<Long> btcHeldSat = new MutableLiveData<>();
	private final MutableLiveData<String> btcReceiveAddress = new MutableLiveData<>();
	private final MutableLiveData<List<BtcWallet.TxSummary>> btcHistory =
			new MutableLiveData<>();
	private final MutableLiveData<Boolean> walletBusy = new MutableLiveData<>(false);
	private final MutableLiveData<Event<String>> walletError = new MutableLiveData<>();
	private final MutableLiveData<Event<String>> btcTxid = new MutableLiveData<>();
	private final MutableLiveData<Double> btcFeeRate = new MutableLiveData<>();
	private final MutableLiveData<double[]> btcFeeOptions = new MutableLiveData<>();
	private final MutableLiveData<com.professor.zerion.android.vault.wallet.btc
			.BtcPrice.Rates> btcRates = new MutableLiveData<>();
	private final MutableLiveData<Event<SeedReveal>> walletSeedReveal =
			new MutableLiveData<>();
	private final Object seedLock = new Object();
	private final Set<char[]> heldSeeds = java.util.Collections.newSetFromMap(
			new java.util.IdentityHashMap<>());
	private final java.util.concurrent.atomic.AtomicLong seedRequests =
			new java.util.concurrent.atomic.AtomicLong();
	private long seedEpoch;
	private final MutableLiveData<Boolean> walletGateGranted = new MutableLiveData<>();
	private final MutableLiveData<Boolean> walletGateBusy = new MutableLiveData<>(false);
	private final MutableLiveData<String> walletAuthState = new MutableLiveData<>();
	private final com.professor.zerion.android.vault.wallet.WalletSection
			btcSection = new com.professor.zerion.android.vault.wallet
			.WalletSection();
	private final MutableLiveData<Boolean> moneroGateGranted =
			new MutableLiveData<>();
	private final MutableLiveData<String> moneroAuthState =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Integer>> sectionAuthChanged =
			new MutableLiveData<>();
	private final MutableLiveData<Event<String>> sectionAuthError =
			new MutableLiveData<>();
	private final MutableLiveData<Event<SetupRefusal>> sectionRefused =
			new MutableLiveData<>();
	private final java.util.concurrent.atomic.AtomicLong vaultLocks =
			new java.util.concurrent.atomic.AtomicLong();
	private volatile boolean btcAuthPin = false;
	private volatile boolean xmrAuthPin = false;
	static final String AUTH_SETUP = "setup";
	static final String AUTH_VERIFY = "verify";
	static final String AUTH_ADOPT = "adopt";
	static final String AUTH_ERROR = "error";
	static final int CHANGE_DENIED = 0;
	static final int CHANGE_DONE = 1;
	static final int CHANGE_FAILED = 2;
	static final int CHANGE_RELOCKED = 3;
	static final int REFUSED_EXISTS = 1;
	static final int REFUSED_LOCKED = 2;
	static final int REFUSED_SAVED = 3;
	static final int REFUSED_NOT_OPENED = 4;

	public static final class SetupRefusal {
		public final WalletCoin coin;
		public final int reason;

		SetupRefusal(WalletCoin coin, int reason) {
			this.coin = coin;
			this.reason = reason;
		}
	}

	@Nullable
	private final Provider<WalletFileWiper> walletFiles;

	@Nullable
	private volatile BtcWallet openBtc;
	@Nullable
	private volatile java.util.Set<String> lastTxids;
	@Nullable
	private volatile EthWalletManager ethWallets;
	@Nullable
	private volatile Long lastBalance;
	@Nullable
	private volatile List<BtcWallet.TxSummary> lastSummaries;
	private volatile String lastPendingKey = "";
	private volatile String lastHistoryKey = "";
	private volatile int lastTip = 0;

	public VaultViewModel(Application application, VaultManager vaultManager,
			Executor dbExecutor, WalletStore walletStore,
			com.professor.zerion.android.vault.net.TorSocksGate torGate) {
		this(application, vaultManager, dbExecutor, walletStore, torGate,
				null);
	}

	@Inject
	public VaultViewModel(Application application, VaultManager vaultManager,
			@DatabaseExecutor Executor dbExecutor, WalletStore walletStore,
			com.professor.zerion.android.vault.net.TorSocksGate torGate,
			@Nullable Provider<WalletFileWiper> walletFiles) {
		super(application);
		this.walletFiles = walletFiles;
		this.vaultManager = vaultManager;
		this.dbExecutor = dbExecutor;
		this.walletStore = walletStore;
		this.seenBalances = new com.professor.zerion.android.vault.wallet
				.WalletBalanceCache(walletStore, vaultManager::isUnlocked);
		this.torSocksPort = torGate.port();
		this.walletSettings = new BtcWalletSettings(walletStore);
		this.nodeRouting = new BtcNodeRouting(walletSettings);
		this.walletCredential = new WalletCredential(walletSettings,
				android.os.SystemClock::elapsedRealtime);
		this.moneroCredential = WalletCredential.monero(walletSettings,
				android.os.SystemClock::elapsedRealtime);
		vaultManager.addLockListener(lockHook);
		refreshVaultState();
	}

	@Inject
	void useEthWallets(EthWalletManager manager) {
		EthWalletManager old = ethWallets;
		if (old != null && old != manager) {
			old.removeSectionClosedListener(ethSectionClosed);
		}
		ethWallets = manager;
		manager.addSectionClosedListener(ethSectionClosed);
	}

	private final Runnable ethSectionClosed =
			() -> forgetHomeBalances(WalletCoin.ETH);

	private boolean ethSectionOpenNow() {
		EthWalletManager m = ethWallets;
		return m != null && m.sectionOpenNow();
	}

	private boolean ethSectionOpen() {
		EthWalletManager m = ethWallets;
		return m != null && m.sectionUnlocked();
	}

	public LiveData<List<WalletRecord>> getWallets() {
		return wallets;
	}

	public LiveData<Long> getBtcBalanceSat() {
		return btcBalanceSat;
	}

	public LiveData<Long> getBtcHeldSat() {
		return btcHeldSat;
	}

	public LiveData<String> getBtcReceiveAddress() {
		return btcReceiveAddress;
	}

	public LiveData<List<BtcWallet.TxSummary>> getBtcHistory() {
		return btcHistory;
	}

	public LiveData<Boolean> getWalletBusy() {
		return walletBusy;
	}

	public LiveData<Event<String>> getWalletError() {
		return walletError;
	}

	public LiveData<Event<String>> getBtcTxid() {
		return btcTxid;
	}

	public LiveData<Double> getBtcFeeRate() {
		return btcFeeRate;
	}

	public void loadWallets() {
		WALLET_EXECUTOR.execute(() -> {
			try {
				postBtcWallets();
			} catch (Exception e) {
				walletError.postValue(new Event<>(
						getApplication().getString(R.string.wallet_load_failed)));
			}
		});
	}

	private void postBtcWallets() throws Exception {
		List<WalletRecord> btc = new java.util.ArrayList<>();
		for (WalletRecord w : walletStore.listWallets()) {
			if (w.coin == com.professor.zerion.android.vault.wallet
					.WalletCoin.BTC) {
				String display = walletSettings.displayName(w.id, w.name);
				btc.add(display.equals(w.name) ? w
						: new WalletRecord(w.id, w.coin, display,
								w.createdTimestamp, w.hasPassword));
			}
		}
		wallets.postValue(btc);
	}

	public long createBtcWallet(String name, @Nullable char[] password) {
		long request = seedRequests.incrementAndGet();
		long epoch = seedEpochNow();
		walletBusy.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			char[] mnemonic = null;
			try {
				mnemonic = generateMnemonic();
				walletStore.createWallet(WalletCoin.BTC, name, mnemonic, password);
				postBtcWallets();
				publishSeed(request, epoch, mnemonic.clone());
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						getApplication().getString(
								e instanceof WalletStore.ShortPasswordException
										? R.string.uw_too_short_password
										: R.string.wallet_create_failed)));
			} finally {
				if (mnemonic != null) {
					SecureMemory.shred(mnemonic);
				}
				if (password != null) {
					SecureMemory.shred(password);
				}
				walletBusy.postValue(false);
			}
		});
		return request;
	}

	public void importBtcWallet(String name, char[] mnemonic,
			@Nullable char[] password) {
		walletBusy.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			try {
				com.professor.zerion.android.vault.wallet.btc.Bip39Seed
						.check(mnemonic);
				walletStore.createWallet(WalletCoin.BTC, name, mnemonic, password);
				postBtcWallets();
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						getApplication().getString(
								e instanceof WalletStore.ShortPasswordException
										? R.string.uw_too_short_password
										: R.string.wallet_import_invalid)));
			} finally {
				SecureMemory.shred(mnemonic);
				if (password != null) {
					SecureMemory.shred(password);
				}
				walletBusy.postValue(false);
			}
		});
	}

	public LiveData<double[]> getBtcFeeOptions() {
		return btcFeeOptions;
	}

	public LiveData<com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates>
			getBtcRates() {
		return btcRates;
	}

	private static final long PRICE_TTL_MS = 15L * 60L * 1000L;
	private final MutableLiveData<Boolean> priceStale =
			new MutableLiveData<>(false);
	private final Object priceLock = new Object();
	private volatile com.professor.zerion.android.vault.wallet.PriceAge
			priceAge = com.professor.zerion.android.vault.wallet.PriceAge
			.none();

	public long priceAt(@Nullable com.professor.zerion.android.vault.wallet
			.btc.BtcPrice.Rates shown) {
		return priceAge.at(shown);
	}

	public LiveData<Boolean> getPriceStale() {
		return priceStale;
	}

	interface PriceSource {
		com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates fetch(
				int socksPort, String isolationTag) throws IOException;
	}

	private volatile PriceSource priceSource =
			com.professor.zerion.android.vault.wallet.btc.BtcPrice::fetch;

	void usePriceSource(PriceSource source) {
		priceSource = source;
	}

	private final MutableLiveData<Boolean> showFiat = new MutableLiveData<>();

	public LiveData<Boolean> getShowFiat() {
		return showFiat;
	}

	public void loadShowFiat() {
		CRYPTO_EXECUTOR.execute(() ->
				showFiat.postValue(walletSettings.showFiat()));
	}

	public void saveShowFiat(boolean show) {
		CRYPTO_EXECUTOR.execute(() -> {
			boolean saved = walletSettings.saveShowFiat(show);
			boolean now = saved ? show : walletSettings.showFiat();
			if (!now) {
				btcRates.postValue(null);
			}
			showFiat.postValue(now);
			if (now) {
				loadCachedPrice();
				loadPrice();
			}
		});
	}

	public void loadPrice() {
		WALLET_EXECUTOR.execute(() -> {
			try {
				if (!walletSettings.showFiat()) {
					return;
				}
				String id = currentWalletId;
				String priceTag = com.professor.zerion.android.vault.wallet.btc
						.TorIsolation.price(id != null ? id : "session");
				com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates r =
						walletSettings.accepted(
								priceSource.fetch(torSocksPort, priceTag));
				boolean usable = r != null && !r.isEmpty()
						&& walletSettings.showFiat();
				if (usable) {
					walletSettings.saveRates(r);
					synchronized (priceLock) {
						priceAge = com.professor.zerion.android.vault.wallet
								.PriceAge.of(r, System.currentTimeMillis());
						priceStale.postValue(false);
						btcRates.postValue(r);
					}
				}
			} catch (Throwable e) {
			}
		});
	}

	public void loadCachedPrice() {
		CRYPTO_EXECUTOR.execute(() -> {
			try {
				if (!walletSettings.showFiat()) {
					return;
				}
				BtcWalletSettings.CachedPrice price =
						walletSettings.cachedPrice();
				String cached = price.ratesJson;
				long at = price.at;
				boolean found = !cached.isEmpty();
				if (found) {
					com.professor.zerion.android.vault.wallet.btc.BtcPrice.Rates r =
							com.professor.zerion.android.vault.wallet.btc.BtcPrice
									.Rates.fromJson(cached);
					if (!r.isEmpty()) {
						boolean stale = com.professor.zerion.android.vault
								.wallet.btc.FiatDisplay.isStale(at,
										System.currentTimeMillis(), PRICE_TTL_MS);
						synchronized (priceLock) {
							priceAge = com.professor.zerion.android.vault
									.wallet.PriceAge.of(r, at);
							priceStale.postValue(stale);
							btcRates.postValue(r);
						}
						return;
					}
				}
			} catch (Throwable ignored) {
			}
		});
	}

	private final java.util.concurrent.atomic.AtomicInteger receiveIndex =
			new java.util.concurrent.atomic.AtomicInteger(0);

	public void newReceiveAddress() {
		BtcWallet w = openBtc;
		String id = currentWalletId;
		if (w == null) {
			return;
		}
		DERIVE_EXECUTOR.execute(() -> {
			try {
				int lastUsed = w.lastReceiveUsedIndex();
				int idx = receiveIndex.updateAndGet(cur -> {
					int next = cur + 1;
					if (lastUsed >= 0) {
						int cap = lastUsed + BtcWallet.GAP_LIMIT;
						if (next > cap) {
							next = cap;
						}
					}
					return Math.max(next, cur);
				});
				w.setMinReceiveProbe(idx);
				btcReceiveAddress.postValue(w.receiveAddressAt(idx));
				if (id != null && id.equals(currentWalletId) && openBtc == w) {
					walletSettings.raiseReceiveIndex(id, idx);
				}
			} catch (Throwable ignored) {
			}
		});
	}

	public void ensureReceiveAddress() {
		BtcWallet w = openBtc;
		if (w == null) {
			return;
		}
		DERIVE_EXECUTOR.execute(() -> {
			try {
				btcReceiveAddress.postValue(
						w.receiveAddressAt(receiveIndex.get()));
			} catch (Throwable ignored) {
			}
		});
	}

	private final MutableLiveData<Boolean> walletOnline =
			new MutableLiveData<>(true);

	public LiveData<Boolean> getWalletOnline() {
		return walletOnline;
	}

	private final MutableLiveData<String> walletCurrency =
			new MutableLiveData<>();

	public LiveData<String> getWalletCurrency() {
		return walletCurrency;
	}

	public void loadWalletCurrency() {
		WALLET_EXECUTOR.execute(() ->
				walletCurrency.postValue(walletSettings.currency()));
	}

	public void saveWalletCurrency(String cur) {
		WALLET_EXECUTOR.execute(() -> walletSettings.saveCurrency(cur));
	}

	public static final String DEFAULT_NODE = BtcNodeRouting.DEFAULT_NODE;

	public static final String DEFAULT_ONION_NODE =
			BtcNodeRouting.DEFAULT_ONION_NODE;

	public static final String DEFAULT_ONION_NODE_2 =
			BtcNodeRouting.DEFAULT_ONION_NODE_2;

	public static String preferredDefaultNode() {
		return BtcNodeRouting.preferredDefaultNode();
	}

	private final MutableLiveData<String> walletPinPrompt =
			new MutableLiveData<>();

	public LiveData<String> getWalletPinPrompt() {
		return walletPinPrompt;
	}

	public void captureNodePin(String node) {
		WALLET_EXECUTOR.execute(() -> {
			try {
				com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
						ep = nodeRouting.endpointFor(node);
				if (!ep.tls()) {
					walletPinPrompt.postValue(node + "|none");
					return;
				}
				ElectrumClient.CapturedCert cert =
						ElectrumClient.captureCert(ep, torSocksPort);
				walletPinPrompt.postValue(node + "|"
						+ (cert.caValid ? "ca" : "self") + "|" + cert.sha256);
			} catch (ElectrumClient.PossibleInterception e) {
				walletPinPrompt.postValue(node + "|intercept");
			} catch (ElectrumClient.CertificatesDiffer e) {
				walletPinPrompt.postValue(node + "|differ");
			} catch (Throwable e) {
				walletPinPrompt.postValue(node + "|error");
			}
		});
	}

	public void confirmNodePin(String node, String pin) {
		WALLET_EXECUTOR.execute(() -> nodeRouting.savePin(node, pin));
	}

	private final MutableLiveData<java.util.List<String>> walletNodeList =
			new MutableLiveData<>();
	private final MutableLiveData<String> walletSelectedNode =
			new MutableLiveData<>();
	private final MutableLiveData<String> walletNodeHealth =
			new MutableLiveData<>();

	public LiveData<java.util.List<String>> getWalletNodeList() {
		return walletNodeList;
	}

	public LiveData<String> getWalletSelectedNode() {
		return walletSelectedNode;
	}

	public LiveData<String> getWalletNodeHealth() {
		return walletNodeHealth;
	}

	public void loadNodes() {
		CRYPTO_EXECUTOR.execute(() -> {
			BtcNodeRouting.NodeList nodes = nodeRouting.nodeList();
			walletNodeList.postValue(nodes.nodes);
			walletSelectedNode.postValue(nodes.selected);
		});
	}

	public void addNode(String node) {
		WALLET_EXECUTOR.execute(() -> {
			nodeRouting.addNode(node);
			loadNodes();
		});
	}

	public void selectNode(String node) {
		WALLET_EXECUTOR.execute(() -> {
			nodeRouting.selectNode(node);
			reopenActiveWalletEndpoints();
			postBtcNetwork();
			loadNodes();
		});
	}

	private void reopenActiveWalletEndpoints() {
		BtcWallet w = openBtc;
		String id = currentWalletId;
		if (w == null || id == null) {
			return;
		}
		try {
			com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
					scanEp = nodeRouting.scanEndpoint(id);
			com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
					bcastEp = nodeRouting.broadcastEndpoint(id, scanEp);
			java.util.List<com.professor.zerion.android.vault.wallet.btc
					.ElectrumEndpoint> fbs = nodeRouting.fallbacks(id, scanEp);
			w.updateEndpoints(scanEp, bcastEp, fbs, fbs);
			w.setFeeCheckEndpoint(
					nodeRouting.feeCheckEndpoint(id, scanEp, bcastEp));
			scanOpenBtc(true);
		} catch (Throwable ignored) {
		}
	}

	public static final String ROUTING_TOR = BtcNodeRouting.ROUTING_TOR;
	public static final String ROUTING_DIRECT = BtcNodeRouting.ROUTING_DIRECT;
	public static final String ROUTING_LOCAL = BtcNodeRouting.ROUTING_LOCAL;

	public String readWalletRouting(String walletId) {
		return nodeRouting.routing(walletId);
	}

	private final MutableLiveData<String> btcNetwork = new MutableLiveData<>();

	public LiveData<String> getBtcNetwork() {
		return btcNetwork;
	}

	public String readWalletNetwork(String walletId) {
		BtcWallet w = openBtc;
		if (w != null && walletId.equals(w.walletId())) return w.network();
		try {
			return nodeRouting.network(walletId);
		} catch (RuntimeException unreadable) {
			return nodeRouting.routing(walletId);
		}
	}

	private void postBtcNetwork() {
		BtcWallet w = openBtc;
		if (w != null) btcNetwork.postValue(w.network());
	}

	public void setWalletRouting(String walletId, String mode) {
		WALLET_EXECUTOR.execute(() -> {
			nodeRouting.setRouting(walletId, mode);
			reopenActiveWalletEndpoints();
			postBtcNetwork();
		});
	}

	public void deleteNode(String node) {
		if (node.equals(preferredDefaultNode())) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			nodeRouting.deleteNode(node);
			loadNodes();
		});
	}

	public void checkNode(String node) {
		WALLET_EXECUTOR.execute(() -> {
			boolean ok = false;
			try {
				try (ElectrumClient c = new ElectrumClient(
						nodeRouting.endpointFor(node), torSocksPort,
						com.professor.zerion.android.vault.wallet.btc
								.TorIsolation.ephemeral("nodecheck"))) {
					ok = c.blockHeight() > 0;
				}
			} catch (Throwable ignored) {
			}
			walletNodeHealth.postValue(node + "|" + (ok ? "ok" : "fail"));
		});
	}

	public void renameBtcWallet(String id, String newName, char[] password) {
		walletBusy.postValue(true);
		WALLET_EXECUTOR.execute(
				() -> renameChecked(id, newName, password, true));
	}

	public void renameBtcWalletBySection(String id, String newName,
			char[] credential) {
		walletBusy.postValue(true);
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			if (unreadable) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.uw3_section_read_failed)));
				walletBusy.postValue(false);
				return;
			}
			if (!authed) {
				walletError.postValue(new Event<>(bitcoinSecretRefused()));
				walletBusy.postValue(false);
				return;
			}
			renameChecked(id, newName, null, false);
		});
	}

	private void renameChecked(String id, String newName,
			@Nullable char[] password, boolean ownPassword) {
		char[] mnemonic = null;
		try {
			requireSecretKind(id, ownPassword);
			mnemonic = walletStore.loadMnemonicChars(id, password);
			walletSettings.saveDisplayName(id, newName);
			postBtcWallets();
		} catch (Throwable e) {
			walletError.postValue(new Event<>(getApplication().getString(
					walletFailureText(e, R.string.wallet_create_failed))));
		} finally {
			if (mnemonic != null) {
				SecureMemory.shred(mnemonic);
			}
			if (password != null) {
				SecureMemory.shred(password);
			}
			walletBusy.postValue(false);
		}
	}

	private void requireSecretKind(String walletId, boolean ownPassword)
			throws Exception {
		Boolean guarded = null;
		for (WalletRecord r : walletStore.listWallets()) {
			if (r.id.equals(walletId) && r.coin == WalletCoin.BTC) {
				guarded = r.hasPassword;
			}
		}
		if (guarded == null) throw new IllegalStateException("wallet");
		if (guarded != ownPassword) {
			throw new SecurityException("Wallet password required");
		}
	}

	public void changeBtcWalletPassword(String id, String name, char[] oldPw,
			char[] newPw) {
		walletBusy.postValue(true);
		WALLET_EXECUTOR.execute(() -> {
			Boolean guarded = null;
			try {
				for (WalletRecord r : walletStore.listWallets()) {
					if (r.id.equals(id) && r.coin == WalletCoin.BTC) {
						guarded = r.hasPassword;
					}
				}
			} catch (Throwable e) {
				guarded = null;
			}
			if (guarded == null) {
				SecureMemory.shred(oldPw);
				SecureMemory.shred(newPw);
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.wallet_create_failed)));
				walletBusy.postValue(false);
				return;
			}
			if (guarded) {
				changePasswordChecked(id, name, oldPw, newPw, true);
				return;
			}
			checkWalletCredentialThen(oldPw, (authed, unreadable) -> {
				if (unreadable || !authed) {
					SecureMemory.shred(newPw);
					walletError.postValue(new Event<>(unreadable
							? getApplication().getString(
									R.string.uw3_section_read_failed)
							: bitcoinSecretRefused()));
					walletBusy.postValue(false);
					return;
				}
				changePasswordChecked(id, name, null, newPw, false);
			});
		});
	}

	private void changePasswordChecked(String id, String name,
			@Nullable char[] oldPw, char[] newPw, boolean ownPassword) {
		char[] mnemonic = null;
		try {
			requireSecretKind(id, ownPassword);
			mnemonic = walletStore.loadMnemonicChars(id, oldPw);
			String newId = walletStore.createWallet(WalletCoin.BTC, name,
					mnemonic, newPw);
			replaceWalletItem(id, newId);
			postBtcWallets();
		} catch (Throwable e) {
			walletError.postValue(new Event<>(getApplication().getString(
					walletFailureText(e, R.string.wallet_create_failed))));
		} finally {
			if (mnemonic != null) {
				SecureMemory.shred(mnemonic);
			}
			SecureMemory.shred(newPw);
			if (oldPw != null) {
				SecureMemory.shred(oldPw);
			}
			walletBusy.postValue(false);
		}
	}

	private static final int MAX_SP_BLOCKS_PER_SCAN = 1000;
	public static final String DEFAULT_SP_ORACLE =
			"https://silentpayments.dev/blindbit/mainnet";
	private final MutableLiveData<String> spAddress = new MutableLiveData<>();
	private final MutableLiveData<long[]> spInfo = new MutableLiveData<>();
	private final MutableLiveData<Boolean> spBusy = new MutableLiveData<>(false);
	private final MutableLiveData<Event<String>> spTxid = new MutableLiveData<>();
	private final SilentPaymentCoins spCoins = new SilentPaymentCoins();

	public LiveData<String> getSpAddress() {
		return spAddress;
	}

	public LiveData<long[]> getSpInfo() {
		return spInfo;
	}

	public LiveData<Boolean> getSpBusy() {
		return spBusy;
	}

	public LiveData<Event<String>> getSpTxid() {
		return spTxid;
	}

	public void loadSp() {
		WALLET_EXECUTOR.execute(() -> {
			try {
				BtcWallet w = openBtc;
				String id = currentWalletId;
				if (w != null) {
					spAddress.postValue(w.silentPaymentAddress());
				}
				if (id == null) {
					return;
				}
				org.json.JSONObject o = walletSettings.privacy(id);
				spCoins.load(id, o.optJSONArray("spUtxos"));
				postSpInfo(o);
			} catch (Throwable ignored) {
			}
		});
	}

	private void postSpInfo(org.json.JSONObject o) {
		long[] totals = spCoins.totals();
		int scanned = o.optInt("spScanned", 0);
		int birthday = o.optInt("spBirthday", 0);
		int oracleSet = o.optString("spOracle", "").isEmpty() ? 0 : 1;
		spInfo.postValue(new long[]{totals[0], totals[1], scanned, oracleSet,
				birthday});
	}

	public void saveSpConfig(String oracle, int birthday) {
		String id = currentWalletId;
		if (id == null) {
			return;
		}
		if (oracle.trim().regionMatches(true, 0, "http://", 0, 7)) {
			walletError.postValue(new Event<>(getApplication()
					.getString(R.string.wallet_sp_oracle_https)));
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			try {
				walletSettings.mutatePrivacy(id, w -> {
					w.put("spOracle", oracle.trim());
					w.put("spBirthday", Math.max(birthday, 0));
					if (w.optInt("spScanned", 0) < birthday - 1) {
						w.put("spScanned", Math.max(birthday - 1, 0));
					}
				});
				postSpInfo(walletSettings.privacy(id));
			} catch (Throwable ignored) {
			}
		});
	}

	public void scanSp() {
		BtcWallet w = openBtc;
		if (w == null) {
			return;
		}
		String id = currentWalletId;
		if (id == null || !isSpEnabled(id)) {
			return;
		}
		spBusy.postValue(true);
		long coinsEpoch = spCoins.epoch();
		WALLET_EXECUTOR.execute(() -> {
			try {
				org.json.JSONObject o = walletSettings.privacy(id);
				String oracle = o.optString("spOracle", "");
				if (oracle.isEmpty()) {
					oracle = DEFAULT_SP_ORACLE;
				}
				int birthday = o.optInt("spBirthday", 0);
				int scanned = o.optInt("spScanned", 0);
				int from = Math.max(Math.max(scanned + 1, birthday), 1);
				BtcWallet.SpScanResult r = w.scanSilentPayments(oracle, from,
						MAX_SP_BLOCKS_PER_SCAN);
				if (openBtc != w || !id.equals(currentWalletId)) {
					return;
				}
				org.json.JSONArray coins = spCoins.addFound(id, r.found,
						coinsEpoch);
				if (coins == null) {
					return;
				}
				walletSettings.mutatePrivacy(id, wp -> {
					wp.put("spScanned", r.scannedTo);
					wp.put("spUtxos", coins);
				});
				postSpInfo(walletSettings.privacy(id));
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						walletErrorText(e, R.string.wallet_network_failed)));
			} finally {
				spBusy.postValue(false);
			}
		});
	}

	public static final class SpSweepReview {
		public final String toAddress;
		public final long amountSat;
		public final long feeSat;
		public final int inputCount;
		public final String fingerprint;

		SpSweepReview(BtcWallet.SpSweepPlan p) {
			this.toAddress = p.toAddress;
			this.amountSat = p.amountSat;
			this.feeSat = p.feeSat;
			this.inputCount = p.outpoints.size();
			this.fingerprint = p.fingerprint;
		}
	}

	private final com.professor.zerion.android.vault.wallet.btc.SpSweepGate
			spSweepGate =
			new com.professor.zerion.android.vault.wallet.btc.SpSweepGate();
	private final MutableLiveData<Event<SpSweepReview>> spSweepReview =
			new MutableLiveData<>();

	public LiveData<Event<SpSweepReview>> getSpSweepReview() {
		return spSweepReview;
	}

	public void prepareSpSweep(String toAddress, double feeRate) {
		BtcWallet w = openBtc;
		if (w == null) return;
		if (sending.get()) {
			postSendBusy();
			return;
		}
		long epoch;
		synchronized (sendGate) {
			epoch = spSweepEpoch;
		}
		spBusy.postValue(true);
		WALLET_EXECUTOR.execute(() -> {
			try {
				BtcWallet.SpSweepPlan plan = w.planSweepSilentPayments(
						spCoins.snapshot(w.walletId()), toAddress, feeRate);
				SpSweepReview review = new SpSweepReview(plan);
				synchronized (sendGate) {
					if (spSweepEpoch != epoch || openBtc != w || w.isClosed()) {
						return;
					}
					if (sending.get()) {
						postSendBusy();
						return;
					}
					spSweepGate.prepare(plan, w.walletId());
					lastSpSweepReview = review;
				}
				spSweepReview.postValue(new Event<>(review));
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						walletErrorText(e, R.string.wallet_send_failed)));
			} finally {
				spBusy.postValue(false);
			}
		});
	}

	public void cancelSpSweep() {
		synchronized (sendGate) {
			spSweepEpoch++;
			lastSpSweepReview = null;
		}
		WALLET_EXECUTOR.execute(spSweepGate::clear);
	}

	@Nullable
	private volatile SpSweepReview lastSpSweepReview;

	public void authorizeSpSweep(char[] credential, String reviewedFingerprint) {
		boolean started;
		synchronized (sendGate) {
			started = sending.compareAndSet(false, true);
		}
		if (!started) {
			SecureMemory.shred(credential);
			walletError.postValue(new Event<>(getApplication()
					.getString(R.string.uw4_send_busy)));
			SpSweepReview review = lastSpSweepReview;
			if (review != null) {
				spSweepReview.postValue(new Event<>(review));
			}
			return;
		}
		BtcWallet w = openBtc;
		if (w == null) {
			SecureMemory.shred(credential);
			sending.set(false);
			return;
		}
		spBusy.postValue(true);
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			try {
				if (unreadable) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.uw3_section_read_failed)));
					return;
				}
				BtcWallet.SpSweepPlan plan;
				try {
					plan = spSweepGate.authorize(reviewedFingerprint, authed,
							w.walletId());
				} catch (com.professor.zerion.android.vault.wallet.btc.SendGate
						.AuthorizationException e) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.wallet_auth_send_failed)));
					return;
				}
				if (!walletSessionValidChecked()) {
					spSweepGate.clear();
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.wallet_send_failed)));
					return;
				}
				String id = currentWalletId;
				String txid = w.signSpSweep(plan);
				spCoins.spent();
				if (id != null) {
					walletSettings.mutatePrivacy(id, wp ->
							wp.put("spUtxos", new org.json.JSONArray()));
					postSpInfo(walletSettings.privacy(id));
				}
				lastSpSweepReview = null;
				spTxid.postValue(new Event<>(txid));
				scanOpenBtc(true);
			} catch (com.professor.zerion.android.vault.wallet.btc
					.BroadcastUncertainException e) {
				walletError.postValue(new Event<>(getApplication()
						.getString(R.string.wallet_send_uncertain)));
				scanOpenBtc(true);
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						walletErrorText(e, R.string.wallet_send_failed)));
			} finally {
				spBusy.postValue(false);
				sending.set(false);
			}
		});
	}

	public void loadFeeOptions() {
		BtcWallet w = openBtc;
		if (w == null) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			try {
				btcFeeOptions.postValue(w.feeOptions());
			} catch (Throwable ignored) {
			}
		});
	}

	public LiveData<Boolean> getWalletGateGranted() {
		return walletGateGranted;
	}

	public LiveData<Boolean> getWalletGateBusy() {
		return walletGateBusy;
	}

	public void clearWalletGate() {
		walletGateGranted.postValue(null);
	}

	public LiveData<String> getWalletAuthState() {
		return walletAuthState;
	}

	public void clearWalletAuthState() {
		walletAuthState.postValue(null);
	}

	boolean walletSessionValid() {
		return btcSection.valid(!vaultManager.isLockedNow(),
				vaultManager.getLockGeneration());
	}

	private boolean walletSessionValidChecked() {
		boolean unlocked = vaultManager.isUnlocked();
		return btcSection.valid(unlocked, vaultManager.getLockGeneration());
	}

	public void resetWalletSession() {
		com.professor.zerion.android.vault.wallet.WalletLockHooks
				.invalidateAll();
		btcSection.close();
		forgetSeedReveals();
		forgetHomeBalances(WalletCoin.BTC);
		closeBtcWallet();
	}

	boolean moneroSessionValid() {
		boolean unlocked = !vaultManager.isLockedNow();
		return com.professor.zerion.android.vault.wallet.xmr.MoneroSectionGuard
				.valid(unlocked, vaultManager.getLockGeneration());
	}

	boolean sectionOpen(WalletCoin coin) {
		return coin == WalletCoin.XMR ? moneroSessionValid()
				: walletSessionValid();
	}

	private boolean moneroSessionValidChecked() {
		boolean unlocked = vaultManager.isUnlocked();
		return com.professor.zerion.android.vault.wallet.xmr.MoneroSectionGuard
				.valid(unlocked, vaultManager.getLockGeneration());
	}

	private boolean sectionOpenChecked(WalletCoin coin) {
		return coin == WalletCoin.XMR ? moneroSessionValidChecked()
				: walletSessionValidChecked();
	}

	private Set<WalletCoin> openSectionsChecked() {
		Set<WalletCoin> open = java.util.EnumSet.noneOf(WalletCoin.class);
		if (walletSessionValidChecked()) open.add(WalletCoin.BTC);
		if (moneroSessionValidChecked()) open.add(WalletCoin.XMR);
		if (ethSectionOpen()) open.add(WalletCoin.ETH);
		return open;
	}

	public void resetMoneroSession() {
		com.professor.zerion.android.vault.wallet.xmr.MoneroSectionGuard.close();
		forgetHomeBalances(WalletCoin.XMR);
	}

	void resetWalletSections() {
		resetWalletSession();
		resetMoneroSession();
		seenBalances.forgetMemory();
	}

	private long[] sectionTicket(WalletCoin coin) {
		long resets = coin == WalletCoin.XMR
				? com.professor.zerion.android.vault.wallet.xmr
				.MoneroSectionGuard.resets()
				: btcSection.resets();
		return new long[] {vaultManager.getLockGeneration(), resets};
	}

	private boolean openSection(WalletCoin coin, long[] ticket) {
		boolean unlocked = vaultManager.isUnlocked();
		long generation = vaultManager.getLockGeneration();
		if (coin == WalletCoin.XMR) {
			return com.professor.zerion.android.vault.wallet.xmr
					.MoneroSectionGuard.open(ticket[0], ticket[1], unlocked,
							generation);
		}
		return btcSection.open(ticket[0], ticket[1], unlocked, generation);
	}

	private WalletCredential credentialFor(WalletCoin coin) {
		return coin == WalletCoin.XMR ? moneroCredential : walletCredential;
	}

	private static WalletCoin otherCoin(WalletCoin coin) {
		return coin == WalletCoin.XMR ? WalletCoin.BTC : WalletCoin.XMR;
	}

	private MutableLiveData<Boolean> grantedFor(WalletCoin coin) {
		return coin == WalletCoin.XMR ? moneroGateGranted : walletGateGranted;
	}

	private MutableLiveData<String> authStateFor(WalletCoin coin) {
		return coin == WalletCoin.XMR ? moneroAuthState : walletAuthState;
	}

	private void notePin(WalletCoin coin, boolean pin) {
		if (coin == WalletCoin.XMR) {
			xmrAuthPin = pin;
		} else {
			btcAuthPin = pin;
		}
	}

	private void refuse(WalletCoin coin, int reason) {
		sectionRefused.postValue(new Event<>(new SetupRefusal(coin, reason)));
	}

	private void grantOrRefuse(WalletCoin coin, long[] ticket, int notOpened) {
		if (openSection(coin, ticket)) {
			grantedFor(coin).postValue(true);
		} else {
			refuse(coin, vaultManager.isUnlocked() ? notOpened
					: REFUSED_LOCKED);
		}
	}

	public LiveData<Event<SetupRefusal>> getSectionRefused() {
		return sectionRefused;
	}

	public LiveData<Boolean> getMoneroGateGranted() {
		return moneroGateGranted;
	}

	public void clearMoneroGate() {
		moneroGateGranted.postValue(null);
	}

	public LiveData<String> getMoneroAuthState() {
		return moneroAuthState;
	}

	public void clearMoneroAuthState() {
		moneroAuthState.postValue(null);
	}

	public LiveData<Event<Integer>> getSectionAuthChanged() {
		return sectionAuthChanged;
	}

	public LiveData<Event<String>> getSectionAuthError() {
		return sectionAuthError;
	}

	private void postStorageError() {
		sectionAuthError.postValue(new Event<>(getApplication().getString(
				R.string.uw2_section_storage_failed)));
	}

	private void storageFailed(WalletCoin coin, Throwable e) {
		if (e instanceof SecurityException || vaultManager.isLockedNow()) {
			refuse(coin, REFUSED_LOCKED);
		} else {
			postStorageError();
		}
	}

	private void postReadError() {
		sectionAuthError.postValue(new Event<>(getApplication().getString(
				R.string.uw3_section_read_failed)));
	}

	private void postThrottledIf(WalletCoin coin) {
		if (credentialFor(coin).isThrottled()) {
			walletError.postValue(new Event<>(getApplication().getString(
					R.string.wallet_auth_too_many)));
		}
	}

	public void beginMoneroAccess() {
		beginAccess(WalletCoin.XMR);
	}

	public void beginWalletAccess() {
		beginAccess(WalletCoin.BTC);
	}

	private void beginAccess(WalletCoin coin) {
		if (sectionOpen(coin)) {
			grantedFor(coin).postValue(true);
			return;
		}
		if (coin == WalletCoin.XMR) {
			resetMoneroSession();
		} else {
			resetWalletSession();
		}
		AUTH_EXECUTOR.execute(() -> postAccessState(coin));
	}

	private void postAccessState(WalletCoin coin) {
		String state;
		try {
			WalletCredential own = credentialFor(coin);
			WalletCredential other = credentialFor(otherCoin(coin));
			if (own.exists()) {
				notePin(coin, own.isPin());
				state = AUTH_VERIFY;
			} else if (other.exists()) {
				notePin(coin, other.isPin());
				state = AUTH_ADOPT;
			} else {
				state = AUTH_SETUP;
			}
		} catch (Throwable e) {
			state = AUTH_ERROR;
		}
		authStateFor(coin).postValue(state);
	}

	public void setupMoneroAuth(String type, char[] credential) {
		setupSection(WalletCoin.XMR, type, credential);
	}

	public void setupWalletAuth(String type, char[] credential) {
		setupSection(WalletCoin.BTC, type, credential);
	}

	private void setupSection(WalletCoin coin, String type, char[] credential) {
		long[] ticket = sectionTicket(coin);
		walletGateBusy.postValue(true);
		AUTH_EXECUTOR.execute(() -> {
			try {
				if (!vaultManager.isUnlocked()) {
					refuse(coin, REFUSED_LOCKED);
					return;
				}
				if (moneroCredential.exists() || walletCredential.exists()) {
					refuse(coin, REFUSED_EXISTS);
					return;
				}
				try {
					credentialFor(coin).setup(type, credential);
				} catch (IllegalStateException e) {
					refuse(coin, REFUSED_EXISTS);
					return;
				}
				notePin(coin, "PIN".equals(type));
				grantOrRefuse(coin, ticket, REFUSED_SAVED);
			} catch (Throwable e) {
				storageFailed(coin, e);
			} finally {
				SecureMemory.shred(credential);
				walletGateBusy.postValue(false);
			}
		});
	}

	public void adoptMoneroAuth(char[] credential) {
		adoptSection(WalletCoin.XMR, credential);
	}

	public void adoptWalletAuth(char[] credential) {
		adoptSection(WalletCoin.BTC, credential);
	}

	private void adoptSection(WalletCoin coin, char[] credential) {
		WalletCoin from = otherCoin(coin);
		long[] ticket = sectionTicket(coin);
		walletGateBusy.postValue(true);
		AUTH_EXECUTOR.execute(() -> {
			try {
				if (!vaultManager.isUnlocked()) {
					refuse(coin, REFUSED_LOCKED);
					return;
				}
				if (!checkCredential(from, credential, true)) {
					postThrottledIf(from);
					grantedFor(coin).postValue(false);
					return;
				}
				WalletCredential target = credentialFor(coin);
				try {
					target.adoptFrom(credentialFor(from));
				} catch (IllegalStateException e) {
					if (target.exists()) {
						refuse(coin, REFUSED_EXISTS);
					} else {
						postAccessState(coin);
					}
					return;
				}
				notePin(coin, target.isPin());
				grantOrRefuse(coin, ticket, REFUSED_SAVED);
			} catch (WalletCredential.UnreadableException e) {
				postReadError();
			} catch (Throwable e) {
				storageFailed(coin, e);
			} finally {
				SecureMemory.shred(credential);
				walletGateBusy.postValue(false);
			}
		});
	}

	public boolean isMoneroAuthPin() {
		return xmrAuthPin;
	}

	public boolean isWalletAuthPin() {
		return btcAuthPin;
	}

	public void verifyMoneroAuth(char[] credential) {
		verifySection(WalletCoin.XMR, credential);
	}

	public void verifyWalletAuth(char[] credential) {
		verifySection(WalletCoin.BTC, credential);
	}

	private void verifySection(WalletCoin coin, char[] credential) {
		long[] ticket = sectionTicket(coin);
		walletGateBusy.postValue(true);
		AUTH_EXECUTOR.execute(() -> {
			try {
				if (!vaultManager.isUnlocked()) {
					refuse(coin, REFUSED_LOCKED);
					return;
				}
				if (!checkCredential(coin, credential, false)) {
					postThrottledIf(coin);
					grantedFor(coin).postValue(false);
					return;
				}
				grantOrRefuse(coin, ticket, REFUSED_NOT_OPENED);
			} catch (WalletCredential.UnreadableException e) {
				postReadError();
			} catch (Throwable e) {
				postStorageError();
			} finally {
				SecureMemory.shred(credential);
				walletGateBusy.postValue(false);
			}
		});
	}

	boolean sectionThrottled(WalletCoin coin) {
		return credentialFor(coin).isThrottled();
	}

	private String bitcoinSecretRefused() {
		if (sectionThrottled(WalletCoin.BTC)) {
			return getApplication().getString(R.string.wallet_auth_too_many);
		}
		return WalletSecretText.sectionWrong(getApplication(), WalletCoin.BTC,
				sectionUsesPin(WalletCoin.BTC));
	}

	boolean sectionUsesPin(WalletCoin coin) {
		return coin == WalletCoin.XMR ? xmrAuthPin : btcAuthPin;
	}

	public void changeSectionAuth(WalletCoin coin, char[] current, String type,
			char[] next) {
		walletGateBusy.postValue(true);
		AUTH_EXECUTOR.execute(() -> {
			int result = CHANGE_DENIED;
			try {
				boolean ok = sectionOpenChecked(coin)
						&& checkCredential(coin, current, false);
				if (ok && sectionOpenChecked(coin)) {
					try {
						credentialFor(coin).replace(type, next);
						notePin(coin, "PIN".equals(type));
						result = CHANGE_DONE;
					} catch (Throwable e) {
						result = CHANGE_FAILED;
					}
				} else if (!sectionOpenChecked(coin)) {
					result = CHANGE_RELOCKED;
				} else {
					postThrottledIf(coin);
				}
			} catch (Throwable e) {
				result = CHANGE_FAILED;
			} finally {
				SecureMemory.shred(current);
				SecureMemory.shred(next);
				sectionAuthChanged.postValue(new Event<>(result));
				walletGateBusy.postValue(false);
			}
		});
	}

	private boolean checkCredential(WalletCoin coin, char[] credential,
			boolean adopting) {
		WalletCredential c = credentialFor(coin);
		try {
			c.restoreFailures();
		} catch (RuntimeException e) {
			SecureMemory.shred(credential);
			throw e;
		}
		if (c.isThrottled()) {
			SecureMemory.shred(credential);
			return false;
		}
		boolean ok = c.matches(credential);
		if (ok) {
			c.recordSuccess();
			return true;
		}
		boolean relock = c.recordFailure();
		if (adopting && !relock) return false;
		if (coin == WalletCoin.BTC) dropReviewedPlans();
		if (relock) {
			if (coin == WalletCoin.XMR) {
				resetMoneroSession();
			} else {
				resetWalletSession();
			}
		}
		return false;
	}

	private interface CredentialResult {
		void accept(boolean authed, boolean unreadable);
	}

	private void checkWalletCredentialThen(char[] credential,
			CredentialResult next) {
		AUTH_EXECUTOR.execute(() -> {
			boolean authed = false;
			boolean unreadable = false;
			try {
				authed = checkCredential(WalletCoin.BTC, credential, false);
			} catch (Throwable e) {
				unreadable = true;
			} finally {
				SecureMemory.shred(credential);
			}
			boolean a = authed;
			boolean u = unreadable;
			WALLET_EXECUTOR.execute(() -> next.accept(a, u));
		});
	}

	public static final String COIN_BTC = "BTC";
	public static final String COIN_XMR = "XMR";

	private final Map<String, String> homeBalanceByCoin = new HashMap<>();
	private final MutableLiveData<Map<String, String>> homeBalances =
			new MutableLiveData<>(new HashMap<>());

	public LiveData<Map<String, String>> getHomeBalances() {
		return homeBalances;
	}

	private final java.util.concurrent.atomic.AtomicLong btcHomeEpoch =
			new java.util.concurrent.atomic.AtomicLong();
	private final java.util.concurrent.atomic.AtomicLong xmrHomeEpoch =
			new java.util.concurrent.atomic.AtomicLong();
	private final java.util.concurrent.atomic.AtomicLong ethHomeEpoch =
			new java.util.concurrent.atomic.AtomicLong();

	private java.util.concurrent.atomic.AtomicLong homeEpoch(WalletCoin coin) {
		switch (coin) {
			case XMR:
				return xmrHomeEpoch;
			case ETH:
				return ethHomeEpoch;
			default:
				return btcHomeEpoch;
		}
	}

	private long[] homeEpochs() {
		WalletCoin[] coins = WalletCoin.values();
		long[] out = new long[coins.length];
		for (int i = 0; i < coins.length; i++) {
			out[i] = homeEpoch(coins[i]).get();
		}
		return out;
	}

	@Nullable
	private static String homeKey(WalletCoin coin) {
		switch (coin) {
			case BTC:
				return COIN_BTC;
			case XMR:
				return COIN_XMR;
			default:
				return null;
		}
	}

	@Nullable
	private static WalletCoin homeCoin(String coin) {
		if (COIN_XMR.equals(coin)) return WalletCoin.XMR;
		if (COIN_BTC.equals(coin)) return WalletCoin.BTC;
		return null;
	}

	public void noteHomeBalance(String coin, @Nullable String shown) {
		if (shown == null || shown.trim().isEmpty()) return;
		WalletCoin c = homeCoin(coin);
		if (c == null) return;
		long epoch = homeEpoch(c).get();
		if (!sectionOpen(c)) return;
		synchronized (homeBalanceByCoin) {
			if (homeEpoch(c).get() != epoch) return;
			homeBalanceByCoin.put(coin, shown);
			homeBalances.postValue(new HashMap<>(homeBalanceByCoin));
		}
	}

	@Nullable
	public String homeBalanceNow(String coin) {
		WalletCoin c = homeCoin(coin);
		if (c == null || !sectionOpen(c)) return null;
		synchronized (homeBalanceByCoin) {
			return homeBalanceByCoin.get(coin);
		}
	}

	private final Map<String, String> notePreviewById = new HashMap<>();
	private final Map<String, Long> notePreviewStamp = new HashMap<>();
	private final MutableLiveData<Map<String, String>> notePreviews =
			new MutableLiveData<>(new HashMap<>());

	public LiveData<Map<String, String>> getNotePreviews() {
		return notePreviews;
	}

	public void loadNotePreviews(List<VaultItem> notes) {
		List<VaultItem> wanted = new ArrayList<>(notes);
		dbExecutor.execute(() -> {
			if (!vaultManager.isUnlocked()) return;
			java.util.Set<String> seen = new java.util.HashSet<>();
			for (VaultItem note : wanted) {
				if (note.type != VaultItem.ItemType.NOTE) continue;
				seen.add(note.id);
				if (com.professor.zerion.android.vault.util.NotePreview
						.isProtected(note.name)) {
					continue;
				}
				if (tooLargeToReadInLists(note)) continue;
				synchronized (notePreviewById) {
					Long stamp = notePreviewStamp.get(note.id);
					if (stamp != null && stamp == note.modifiedTimestamp) {
						continue;
					}
				}
				byte[] stored = null;
				try {
					stored = vaultManager.getItemContent(note.id);
					String shown = com.professor.zerion.android.vault.util
							.NotePreview.of(note.name, stored);
					synchronized (notePreviewById) {
						if (vaultManager.isLockedNow()) break;
						notePreviewById.put(note.id, shown);
						notePreviewStamp.put(note.id, note.modifiedTimestamp);
					}
				} catch (Exception e) {
					if (vaultManager.isLockedNow()) break;
				} finally {
					if (stored != null) Arrays.fill(stored, (byte) 0);
				}
			}
			synchronized (notePreviewById) {
				if (vaultManager.isLockedNow()) {
					forgetNotePreviews();
					return;
				}
				notePreviewById.keySet().retainAll(seen);
				notePreviewStamp.keySet().retainAll(seen);
				notePreviews.postValue(new HashMap<>(notePreviewById));
			}
		});
	}

	public void clearNotePreviews() {
		forgetNotePreviews();
	}

	private void forgetNotePreviews() {
		synchronized (notePreviewById) {
			notePreviewById.clear();
			notePreviewStamp.clear();
			notePreviews.postValue(new HashMap<>());
		}
	}

	private List<VaultHomeWallets.Row> shownHomeRows = VaultHomeWallets.closed();
	private long shownHomeGeneration = -1;

	private void forgetHomeBalances(WalletCoin coin) {
		homeEpoch(coin).incrementAndGet();
		synchronized (homeBalanceByCoin) {
			String key = homeKey(coin);
			if (key != null) homeBalanceByCoin.remove(key);
			homeBalances.postValue(new HashMap<>(homeBalanceByCoin));
			shownHomeRows = VaultHomeWallets.closeCoin(shownHomeRows, coin);
			homeWallets.postValue(shownHomeRows);
		}
	}

	private final com.professor.zerion.android.vault.wallet.WalletBalanceCache
			seenBalances;
	private final MutableLiveData<List<VaultHomeWallets.Row>> homeWallets =
			new MutableLiveData<>(VaultHomeWallets.closed());

	public LiveData<List<VaultHomeWallets.Row>> getHomeWallets() {
		return homeWallets;
	}

	public void loadHomeWallets() {
		loadHomeWallets(id -> false);
	}

	Set<WalletCoin> openSections() {
		Set<WalletCoin> open = java.util.EnumSet.noneOf(WalletCoin.class);
		if (walletSessionValid()) open.add(WalletCoin.BTC);
		if (moneroSessionValid()) open.add(WalletCoin.XMR);
		return open;
	}

	Set<WalletCoin> openSectionsNow() {
		Set<WalletCoin> open = openSections();
		if (ethSectionOpenNow()) open.add(WalletCoin.ETH);
		return open;
	}

	List<VaultHomeWallets.Row> visibleHomeRows(
			@Nullable List<VaultHomeWallets.Row> rows) {
		if (rows == null || vaultManager.isLockedNow()) {
			return VaultHomeWallets.closed();
		}
		return VaultHomeWallets.onlyOpen(rows, openSectionsNow());
	}

	public void loadHomeWallets(
			java.util.function.Predicate<String> moneroViewable) {
		loadHomeWallets(moneroViewable, HOME_RELOADS);
	}

	private static final int HOME_RELOADS = 3;

	private void loadHomeWallets(
			java.util.function.Predicate<String> moneroViewable, int reloads) {
		long[] epochs = homeEpochs();
		long generation = vaultManager.getLockGeneration();
		if (vaultManager.isLockedNow()) {
			publishHomeRows(VaultHomeWallets.closed(), epochs, generation);
			return;
		}
		dbExecutor.execute(() -> readHome(moneroViewable, reloads, epochs,
				generation));
	}

	private void readHome(java.util.function.Predicate<String> moneroViewable,
			int reloads, long[] firstEpochs, long firstGeneration) {
		long[] epochs = firstEpochs;
		long generation = firstGeneration;
		for (int left = reloads; ; left--) {
			Set<WalletCoin> open = openSectionsChecked();
			List<VaultHomeWallets.Row> rows =
					readHomeWallets(moneroViewable, open);
			Set<WalletCoin> still = openSectionsChecked();
			boolean sameSession =
					generation == vaultManager.getLockGeneration();
			List<VaultHomeWallets.Row> next;
			if (rows == null || !sameSession) {
				next = sameSession && vaultManager.isUnlocked()
						? shownHomeClosed(generation)
						: VaultHomeWallets.closed();
			} else {
				next = rows;
				for (WalletCoin coin : open) {
					if (!still.contains(coin)) {
						next = VaultHomeWallets.closeCoin(next, coin);
					}
				}
			}
			Set<WalletCoin> moved = publishHomeRows(next, epochs, generation);
			if (left <= 0 || moved.isEmpty()) return;
			Set<WalletCoin> openNow = openSectionsChecked();
			boolean again = false;
			for (WalletCoin coin : moved) {
				if (openNow.contains(coin)) again = true;
			}
			if (!again) return;
			epochs = homeEpochs();
			generation = vaultManager.getLockGeneration();
			if (!vaultManager.isUnlocked()) {
				publishHomeRows(VaultHomeWallets.closed(), epochs, generation);
				return;
			}
		}
	}

	private List<VaultHomeWallets.Row> shownHomeClosed(long generation) {
		synchronized (homeBalanceByCoin) {
			if (shownHomeGeneration != generation) {
				return VaultHomeWallets.closed();
			}
			List<VaultHomeWallets.Row> out = shownHomeRows;
			for (WalletCoin coin : WalletCoin.values()) {
				out = VaultHomeWallets.closeCoin(out, coin);
			}
			return out;
		}
	}

	private Set<WalletCoin> publishHomeRows(List<VaultHomeWallets.Row> rows,
			long[] epochs, long generation) {
		Set<WalletCoin> moved = java.util.EnumSet.noneOf(WalletCoin.class);
		synchronized (homeBalanceByCoin) {
			List<VaultHomeWallets.Row> next = rows;
			WalletCoin[] coins = WalletCoin.values();
			for (int i = 0; i < coins.length; i++) {
				if (homeEpoch(coins[i]).get() != epochs[i]) {
					next = VaultHomeWallets.closeCoin(next, coins[i]);
					moved.add(coins[i]);
				}
			}
			shownHomeRows = next;
			shownHomeGeneration = generation;
			homeWallets.postValue(next);
		}
		return moved;
	}

	@Nullable
	List<VaultHomeWallets.Row> readHomeWallets(
			java.util.function.Predicate<String> moneroViewable) {
		return readHomeWallets(moneroViewable, openSectionsChecked());
	}

	@Nullable
	private List<VaultHomeWallets.Row> readHomeWallets(
			java.util.function.Predicate<String> moneroViewable,
			Set<WalletCoin> open) {
		if (!vaultManager.isUnlocked()
				|| !openSectionsChecked().containsAll(open)) {
			return null;
		}
		try {
			List<WalletRecord> all = walletStore.listWallets();
			if (open.isEmpty()) {
				return VaultHomeWallets.rows(all, new HashMap<>(), null,
						VaultHomeWallets.Fiat.NONE, id -> false, open);
			}
			Set<String> plain = new HashSet<>();
			for (WalletRecord w : all) {
				if (com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.shownWithoutOwnPassword(w, moneroViewable)) {
					plain.add(w.id);
				}
			}
			pruneSeenBalances(plain);
			Map<String, com.professor.zerion.android.vault.wallet
					.WalletBalanceCache.Seen> seen = new HashMap<>();
			for (WalletRecord w : all) {
				if (!plain.contains(w.id) || !open.contains(w.coin)) continue;
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Seen s = seenBalances.read(w.id);
				if (s != null) seen.put(w.id, s);
			}
			org.json.JSONObject settings = walletSettings.readIfPresent();
			return VaultHomeWallets.rows(all, seen, settings,
					VaultHomeWallets.fiatFrom(settings,
							System.currentTimeMillis()), plain::contains,
					open);
		} catch (Throwable e) {
			return null;
		}
	}

	private void pruneSeenBalances(Set<String> walletIds) {
		try {
			for (String id : walletStore.walletIdsWithSecret(
					com.professor.zerion.android.vault.wallet
							.WalletBalanceCache.ITEM_NAME)) {
				if (!walletIds.contains(id)) seenBalances.forget(id);
			}
		} catch (Throwable ignored) {
		}
	}

	private void rememberSeenBtc(String readFrom, long sat) {
		String id = currentWalletId;
		if (id == null || !id.equals(readFrom)
				|| !walletSessionValidChecked()) {
			return;
		}
		seenBalances.remember(readFrom, sat);
	}

	private void forgetHomeWallets() {
		seenBalances.forgetMemory();
		btcHomeEpoch.incrementAndGet();
		xmrHomeEpoch.incrementAndGet();
		ethHomeEpoch.incrementAndGet();
		synchronized (homeBalanceByCoin) {
			homeBalanceByCoin.clear();
			homeBalances.postValue(new HashMap<>());
			shownHomeRows = VaultHomeWallets.closed();
			shownHomeGeneration = -1;
			homeWallets.postValue(shownHomeRows);
		}
	}

	@Nullable
	private volatile String currentWalletId;

	private final MutableLiveData<Boolean> walletExtremeMode =
			new MutableLiveData<>();

	public LiveData<Boolean> getWalletExtremeMode() {
		return walletExtremeMode;
	}

	public boolean isExtremeMode(String walletId) {
		return walletSettings.privacy(walletId).optBoolean("extremeMode", false);
	}

	public void setExtremeMode(boolean on) {
		String id = currentWalletId;
		if (id == null) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			walletSettings.mutatePrivacy(id, w -> w.put("extremeMode", on));
			BtcWallet bw = openBtc;
			if (bw != null) {
				bw.setPrivacyPolicy(on
						? com.professor.zerion.android.vault.wallet.btc.privacy
								.PrivacyEngine.Policy.STRICT
						: com.professor.zerion.android.vault.wallet.btc.privacy
								.PrivacyEngine.Policy.STANDARD);
			}
			walletExtremeMode.postValue(on);
		});
	}

	private final MutableLiveData<Boolean> walletSpEnabled =
			new MutableLiveData<>();

	public LiveData<Boolean> getWalletSpEnabled() {
		return walletSpEnabled;
	}

	public boolean isSpEnabled(String walletId) {
		return walletSettings.privacy(walletId).optBoolean("spEnabled", false);
	}

	public void setSpEnabled(boolean on) {
		String id = currentWalletId;
		if (id == null) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			walletSettings.mutatePrivacy(id, w -> w.put("spEnabled", on));
			BtcWallet bw = openBtc;
			if (bw != null) {
				bw.setSilentPaymentsEnabled(on);
			}
			walletSpEnabled.postValue(on);
		});
	}

	private final MutableLiveData<java.util.List<
			com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMeta>>
			walletCoins = new MutableLiveData<>();

	public LiveData<java.util.List<
			com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMeta>>
			getWalletCoins() {
		return walletCoins;
	}

	public void loadCoins() {
		WALLET_EXECUTOR.execute(() -> {
			BtcWallet w = openBtc;
			if (w == null) {
				return;
			}
			try {
				walletCoins.postValue(w.coinControl());
			} catch (Throwable e) {
				walletError.postValue(new Event<>(getApplication()
						.getString(R.string.wallet_network_failed)));
			}
		});
	}

	public void setUtxoFrozen(String outpoint, boolean frozen) {
		String id = currentWalletId;
		if (id == null) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			walletSettings.privacyStore(id).setFrozen(outpoint, frozen);
			loadCoins();
		});
	}

	public void setUtxoLabel(String outpoint, @Nullable String label) {
		String id = currentWalletId;
		if (id == null) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> {
			walletSettings.privacyStore(id).setLabel(outpoint, label);
			loadCoins();
		});
	}

	public static final class SeedReveal {

		public final long request;
		public final char[] words;

		SeedReveal(long request, char[] words) {
			this.request = request;
			this.words = words;
		}
	}

	public LiveData<Event<SeedReveal>> getWalletSeedReveal() {
		return walletSeedReveal;
	}

	private long seedEpochNow() {
		synchronized (seedLock) {
			return seedEpoch;
		}
	}

	private void publishSeed(long request, long epoch, char[] words) {
		synchronized (seedLock) {
			if (epoch != seedEpoch) {
				Arrays.fill(words, '\0');
				return;
			}
			heldSeeds.add(words);
			walletSeedReveal.postValue(
					new Event<>(new SeedReveal(request, words)));
		}
	}

	public boolean claimSeed(SeedReveal reveal) {
		boolean open = walletSessionValid();
		synchronized (seedLock) {
			if (!heldSeeds.contains(reveal.words)) return false;
			if (open) return true;
			heldSeeds.remove(reveal.words);
			Arrays.fill(reveal.words, '\0');
			return false;
		}
	}

	public void releaseSeed(char[] words) {
		synchronized (seedLock) {
			heldSeeds.remove(words);
			Arrays.fill(words, '\0');
		}
	}

	public void forgetSeedReveals() {
		synchronized (seedLock) {
			seedEpoch++;
			for (char[] words : heldSeeds) Arrays.fill(words, '\0');
			heldSeeds.clear();
			walletSeedReveal.postValue(null);
			forgetKeyRevealsLocked();
		}
	}

	public long revealSeed(String walletId, char[] password) {
		long request = seedRequests.incrementAndGet();
		long epoch = seedEpochNow();
		CRYPTO_EXECUTOR.execute(() -> loadSeed(request, epoch, walletId,
				password, true));
		return request;
	}

	public long revealSeedBySection(String walletId, char[] credential) {
		long request = seedRequests.incrementAndGet();
		long epoch = seedEpochNow();
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			if (unreadable) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.uw3_section_read_failed)));
				return;
			}
			if (!authed) {
				walletError.postValue(new Event<>(bitcoinSecretRefused()));
				return;
			}
			loadSeed(request, epoch, walletId, null, false);
		});
		return request;
	}

	private void loadSeed(long request, long epoch, String walletId,
			@Nullable char[] password, boolean ownPassword) {
		char[] mnemonic = null;
		try {
			requireSecretKind(walletId, ownPassword);
			mnemonic = walletStore.loadMnemonicChars(walletId, password);
			publishSeed(request, epoch, mnemonic.clone());
		} catch (Exception e) {
			walletError.postValue(new Event<>(getApplication().getString(
					walletFailureText(e, R.string.wallet_open_failed))));
		} finally {
			if (mnemonic != null) {
				SecureMemory.shred(mnemonic);
			}
			if (password != null) {
				SecureMemory.shred(password);
			}
		}
	}

	public static final class KeyReveal {

		public final long request;
		@Nullable
		public final com.professor.zerion.android.vault.wallet.WalletKeys keys;

		KeyReveal(long request, @Nullable
				com.professor.zerion.android.vault.wallet.WalletKeys keys) {
			this.request = request;
			this.keys = keys;
		}
	}

	private final MutableLiveData<Event<KeyReveal>> walletKeyReveal =
			new MutableLiveData<>();
	private final Set<com.professor.zerion.android.vault.wallet.WalletKeys>
			heldKeys = java.util.Collections.newSetFromMap(
					new java.util.IdentityHashMap<>());
	private long keyEpoch;

	public LiveData<Event<KeyReveal>> getWalletKeyReveal() {
		return walletKeyReveal;
	}

	private void forgetKeyRevealsLocked() {
		keyEpoch++;
		for (com.professor.zerion.android.vault.wallet.WalletKeys k
				: heldKeys) {
			k.wipe();
		}
		heldKeys.clear();
		walletKeyReveal.postValue(null);
	}

	public void forgetKeyReveals() {
		synchronized (seedLock) {
			forgetKeyRevealsLocked();
		}
	}

	private long keyEpochNow() {
		synchronized (seedLock) {
			return keyEpoch;
		}
	}

	private void publishKeys(long request, long epoch, long keysEpoch,
			@Nullable
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		synchronized (seedLock) {
			if (epoch != seedEpoch || keysEpoch != keyEpoch) {
				if (keys != null) keys.wipe();
				return;
			}
			if (keys != null) heldKeys.add(keys);
			walletKeyReveal.postValue(
					new Event<>(new KeyReveal(request, keys)));
		}
	}

	public boolean claimKeys(KeyReveal reveal) {
		com.professor.zerion.android.vault.wallet.WalletKeys keys =
				reveal.keys;
		if (keys == null) return false;
		boolean open = walletSessionValid();
		synchronized (seedLock) {
			if (!heldKeys.contains(keys) || keys.wiped()) return false;
			if (open) return true;
			heldKeys.remove(keys);
			keys.wipe();
			return false;
		}
	}

	public void releaseKeys(@Nullable
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		if (keys == null) return;
		synchronized (seedLock) {
			heldKeys.remove(keys);
			keys.wipe();
		}
	}

	public long revealAccountKey(String walletId, boolean walletPassword,
			char[] secret) {
		long request = seedRequests.incrementAndGet();
		long epoch = seedEpochNow();
		long keysEpoch = keyEpochNow();
		if (walletPassword) {
			CRYPTO_EXECUTOR.execute(() -> deriveAccountKey(request, epoch,
					keysEpoch, walletId, secret, true));
			return request;
		}
		checkWalletCredentialThen(secret, (authed, unreadable) -> {
			if (unreadable) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.uw3_section_read_failed)));
				return;
			}
			if (!authed) {
				walletError.postValue(new Event<>(bitcoinSecretRefused()));
				return;
			}
			deriveAccountKey(request, epoch, keysEpoch, walletId, null,
					false);
		});
		return request;
	}

	private void deriveAccountKey(long request, long epoch, long keysEpoch,
			String walletId, @Nullable char[] password,
			boolean ownPassword) {
		char[] mnemonic = null;
		try {
			if (!walletSessionValidChecked()) {
				throw new IllegalStateException("section");
			}
			requireSecretKind(walletId, ownPassword);
			mnemonic = walletStore.loadMnemonicChars(walletId, password);
			BtcWallet w = openBtc;
			com.professor.zerion.android.vault.wallet.WalletKeys keys = null;
			if (w != null && walletId.equals(w.walletId()) && !w.isClosed()) {
				try {
					keys = com.professor.zerion.android.vault.wallet.btc
							.BtcKeyExport.reveal(mnemonic, w.account(),
									w.firstReceiveAddress());
				} catch (com.professor.zerion.android.vault.wallet.WalletKeys
						.UnavailableException | RuntimeException e) {
					keys = null;
				}
			}
			publishKeys(request, epoch, keysEpoch, keys);
		} catch (Exception e) {
			walletError.postValue(new Event<>(getApplication().getString(
					walletFailureText(e, R.string.wallet_open_failed))));
		} finally {
			if (mnemonic != null) {
				SecureMemory.shred(mnemonic);
			}
			if (password != null) {
				SecureMemory.shred(password);
			}
		}
	}

	private static boolean isWrongPassword(Throwable e) {
		return e instanceof SecurityException
				|| (e.getMessage() != null
						&& e.getMessage().toLowerCase().contains("password"));
	}

	@androidx.annotation.StringRes
	static int walletFailureText(Throwable e,
			@androidx.annotation.StringRes int otherwise) {
		if (WalletStore.passwordThrottled(e)) {
			return R.string.wallet_auth_too_many;
		}
		if (e instanceof WalletStore.ShortPasswordException) {
			return R.string.uw_too_short_password;
		}
		return isWrongPassword(e) ? R.string.wallet_wrong_password : otherwise;
	}

	private final MutableLiveData<Event<String>> walletDeleted =
			new MutableLiveData<>();

	public LiveData<Event<String>> getWalletDeleted() {
		return walletDeleted;
	}

	private final MutableLiveData<Event<String>> paymentReleased =
			new MutableLiveData<>();

	public LiveData<Event<String>> getPaymentReleased() {
		return paymentReleased;
	}

	public void stopWaitingForPayment(String txid, char[] credential) {
		BtcWallet w = openBtc;
		if (w == null) {
			SecureMemory.shred(credential);
			return;
		}
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			if (unreadable) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.uw3_section_read_failed)));
				return;
			}
			if (!authed) {
				walletError.postValue(new Event<>(bitcoinSecretRefused()));
				return;
			}
			if (openBtc != w || !walletSessionValidChecked()) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.wallet_open_failed)));
				return;
			}
			try {
				w.scan();
			} catch (Throwable e) {
				String m = e.getMessage();
				walletError.postValue(new Event<>(m != null
						&& hasWalletErrorText(m)
						? walletErrorText(e, R.string.uw10_check_later)
						: getApplication().getString(R.string.uw10_check_later)));
				return;
			}
			try {
				if (w.stopWaiting(txid) == BtcWallet.STOP_RESOLVED) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.uw10_payment_resolved)));
					scanOpenBtc(true);
					return;
				}
				paymentReleased.postValue(new Event<>(txid));
				List<BtcWallet.TxSummary> known = lastSummaries;
				if (known != null) {
					List<BtcWallet.TxSummary> marked =
							BtcWallet.markReleased(known, txid);
					lastSummaries = marked;
					btcHistory.postValue(marked);
				}
				scanOpenBtc(true);
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						walletErrorText(e, R.string.wallet_send_failed)));
			}
		});
	}

	public void deleteWalletWithAuth(String walletId, char[] credential) {
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			if (unreadable) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.uw3_section_read_failed)));
				return;
			}
			if (!authed) {
				walletError.postValue(new Event<>(bitcoinSecretRefused()));
				return;
			}
			try {
				if (walletId.equals(currentWalletId)) {
					closeBtcWallet();
				}
				walletStore.deleteWallet(walletId);
				walletSettings.removeWalletRecords(walletId);
				postBtcWallets();
				walletDeleted.postValue(new Event<>(walletId));
			} catch (Throwable e) {
				walletError.postValue(new Event<>(getApplication().getString(
						R.string.wallet_delete_failed)));
			}
		});
	}

	private void replaceWalletItem(String oldId, String newId) throws Exception {
		try {
			walletSettings.moveWalletRecords(oldId, newId);
		} catch (Throwable me) {
			walletStore.deleteWallet(newId);
			throw me;
		}
		walletStore.deleteWallet(oldId);
	}

	private final MutableLiveData<Event<String>> walletOpened =
			new MutableLiveData<>();

	public LiveData<Event<String>> getWalletOpened() {
		return walletOpened;
	}

	private final Object openWalletLock = new Object();
	private final java.util.concurrent.atomic.AtomicLong openWalletEpoch =
			new java.util.concurrent.atomic.AtomicLong();

	public void openBtcWallet(String walletId, @Nullable char[] password) {
		walletBusy.postValue(true);
		long openEpoch = openWalletEpoch.get();
		CRYPTO_EXECUTOR.execute(() -> {
			char[] mnemonic = null;
			try {
				if (!walletSessionValidChecked()) {
					walletBusy.postValue(false);
					return;
				}
				mnemonic = walletStore.loadMnemonicChars(walletId, password);
				com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
						scanEp = nodeRouting.scanEndpoint(walletId);
				com.professor.zerion.android.vault.wallet.btc.ElectrumEndpoint
						bcastEp = nodeRouting.broadcastEndpoint(walletId, scanEp);
				BtcWallet w = new BtcWallet(mnemonic, 0, torSocksPort,
						scanEp, bcastEp, walletId);
				SecureMemory.shred(mnemonic);
				mnemonic = null;
				w.setPendingLog(walletSettings.pendingLog(walletId));
				w.setPrivacyStore(walletSettings.privacyStore(walletId));
				boolean epm = isExtremeMode(walletId);
				w.setPrivacyPolicy(epm
						? com.professor.zerion.android.vault.wallet.btc.privacy
								.PrivacyEngine.Policy.STRICT
						: com.professor.zerion.android.vault.wallet.btc.privacy
								.PrivacyEngine.Policy.STANDARD);
				boolean spOn = isSpEnabled(walletId);
				w.setSilentPaymentsEnabled(spOn);
				java.util.List<com.professor.zerion.android.vault.wallet.btc
						.ElectrumEndpoint> fbs = nodeRouting.fallbacks(walletId, scanEp);
				w.setFallbacks(fbs, fbs);
				w.setFeeCheckEndpoint(
						nodeRouting.feeCheckEndpoint(walletId, scanEp, bcastEp));
				w.setFeeBaselineStore(walletSettings.feeBaselineStore(walletId));
				int persistedIndex = walletSettings.receiveIndex(walletId);
				w.setMinReceiveProbe(persistedIndex);
				w.setMinChangeProbe(walletSettings.changeIndex(walletId));
				String firstAddr = w.receiveAddressAt(persistedIndex);

				if (!walletSessionValidChecked()) {
					w.close();
					walletBusy.postValue(false);
					return;
				}
				dropReviewedPlans();
				BtcWallet previous = null;
				boolean published = false;
				synchronized (openWalletLock) {
					if (openWalletEpoch.get() == openEpoch) {
						previous = openBtc;
						openBtc = w;
						published = true;
						currentWalletId = walletId;
						lastTxids = null;
						lastSummaries = null;
						lastHistoryKey = "";
						lastTip = 0;
						btcDates.reset();
						btcTxDates.postValue(WalletTxDates.NONE);
						swappable = null;
						receiveIndex.set(persistedIndex);
						walletExtremeMode.postValue(epm);
						walletSpEnabled.postValue(spOn);
						btcReceiveAddress.postValue(firstAddr);
						walletOpened.postValue(new Event<>(walletId));
					}
				}
				if (!published) {
					w.close();
					walletBusy.postValue(false);
					return;
				}
				if (previous != null && previous != w) previous.close();
				WALLET_EXECUTOR.execute(() -> scanOpenBtc(true));
			} catch (Throwable e) {
				walletError.postValue(new Event<>(getApplication().getString(
						walletFailureText(e,
								R.string.wallet_open_failed))));
				walletBusy.postValue(false);
			} finally {
				if (mnemonic != null) {
					SecureMemory.shred(mnemonic);
				}
				if (password != null) {
					SecureMemory.shred(password);
				}
			}
		});
	}

	public void refreshBtcWallet() {
		if (openBtc == null) {
			return;
		}
		walletBusy.postValue(true);
		WALLET_EXECUTOR.execute(() -> scanOpenBtc(true));
	}

	public void pollBtcWallet() {
		if (openBtc == null || scanInFlight.get()) {
			return;
		}
		WALLET_EXECUTOR.execute(() -> scanOpenBtc(false));
	}

	static final long BLOCK_TIME_AHEAD_SECONDS = 2L * 3600L;
	static final int BLOCK_TIME_KEEP_CONFIRMATIONS = 6;
	private final WalletTxDates.Tracker btcDates = new WalletTxDates.Tracker();
	private final MutableLiveData<WalletTxDates> btcTxDates =
			new MutableLiveData<>(WalletTxDates.NONE);

	LiveData<WalletTxDates> getBtcTxDates() {
		return btcTxDates;
	}

	WalletTxDates btcTxDatesNow() {
		return btcDates.snapshot();
	}

	void requestBtcBlockTime(int height) {
		BtcWallet w = openBtc;
		String id = currentWalletId;
		if (w == null || id == null || !btcDates.begin(height)) {
			return;
		}
		long at = btcDates.generation();
		publishBtcDates(at);
		WALLET_EXECUTOR.execute(() -> {
			long seconds = 0L;
			try {
				if (openBtc == w && walletSessionValidChecked()) {
					seconds = acceptedBlockTime(w.blockTime(height),
							System.currentTimeMillis());
				}
			} catch (Throwable ignored) {
			}
			if (openBtc != w || !walletSessionValidChecked()) {
				return;
			}
			if (seconds > 0 && keepsBlockTime(
					confirmationsAt(lastSummaries, height))) {
				walletSettings.rememberBlockTime(id, height, seconds);
			}
			if (btcDates.done(at, height, seconds) && openBtc == w) {
				publishBtcDates(at);
			}
		});
	}

	private void publishBtcDates(long at) {
		btcTxDates.postValue(btcDates.snapshot());
		if (btcDates.generation() != at) {
			btcTxDates.postValue(WalletTxDates.NONE);
		}
	}

	static boolean keepsBlockTime(int confirmations) {
		return confirmations >= BLOCK_TIME_KEEP_CONFIRMATIONS;
	}

	static int confirmationsAt(@Nullable List<BtcWallet.TxSummary> summaries,
			int height) {
		int most = 0;
		if (summaries == null || height <= 0) return most;
		for (BtcWallet.TxSummary t : summaries) {
			if (t.height == height) most = Math.max(most, t.confirmations);
		}
		return most;
	}

	static long acceptedBlockTime(long seconds, long nowMs) {
		return seconds > 0
				&& seconds <= nowMs / 1000L + BLOCK_TIME_AHEAD_SECONDS
				? seconds : 0L;
	}

	private void noteTxTimes(BtcWallet w,
			List<BtcWallet.TxSummary> summaries) {
		long at = btcDates.generation();
		String id = currentWalletId;
		if (id == null || openBtc != w) {
			return;
		}
		java.util.Set<String> unconfirmed = new java.util.HashSet<>();
		java.util.Set<Integer> heights = new java.util.HashSet<>();
		java.util.Set<Long> listed = new java.util.HashSet<>();
		for (BtcWallet.TxSummary t : summaries) {
			if (t.height > 0) {
				heights.add(t.height);
				listed.add((long) t.height);
			} else if (t.createdAt <= 0) {
				unconfirmed.add(t.txid);
			}
		}
		BtcWalletSettings.TxTimes times = walletSettings.noteUnconfirmed(id,
				unconfirmed, heights, System.currentTimeMillis());
		java.util.Map<Long, Long> blocks = new java.util.HashMap<>();
		for (java.util.Map.Entry<Integer, Long> e
				: times.blocks().entrySet()) {
			blocks.put(e.getKey().longValue(), e.getValue());
		}
		if (btcDates.load(at, blocks, times.seen(), listed)) {
			publishBtcDates(at);
		}
	}

	void dropReviewedPlans() {
		synchronized (sendGate) {
			sendEpoch++;
			spSweepEpoch++;
			sendGate.clear();
		}
		depositGate.clear();
		goneSynced.clear();
		lastSpSweepReview = null;
		spSweepGate.clear();
	}

	private void dropSendPlan() {
		synchronized (sendGate) {
			sendEpoch++;
			BtcWallet.SendPlan pending = sendGate.pending();
			if (pending == null || pending != takenPlan) sendGate.clear();
		}
	}

	public void closeBtcWallet() {
		forgetKeyReveals();
		scanEpoch++;
		dropReviewedPlans();
		spCoins.clear();
		BtcWallet previous;
		synchronized (openWalletLock) {
			openWalletEpoch.incrementAndGet();
			previous = openBtc;
			openBtc = null;
			currentWalletId = null;
			lastTxids = null;
			lastSummaries = null;
			lastHistoryKey = "";
			lastTip = 0;
		}
		swappable = null;
		if (previous != null) previous.close();
		walletBusy.postValue(false);
		btcBalanceSat.postValue(null);
		btcHeldSat.postValue(null);
		btcReceiveAddress.postValue(null);
		btcNetwork.postValue(null);
		btcHistory.postValue(new ArrayList<>());
		btcDates.reset();
		btcTxDates.postValue(WalletTxDates.NONE);
	}

	private final java.util.concurrent.atomic.AtomicBoolean sending =
			new java.util.concurrent.atomic.AtomicBoolean(false);

	public static final class MergePrompt {
		public final String toAddress;
		public final long amountSat;
		public final double feeRate;
		public final boolean sweep;
		public final int clusterCount;

		MergePrompt(String toAddress, long amountSat, double feeRate,
				boolean sweep, int clusterCount) {
			this.toAddress = toAddress;
			this.amountSat = amountSat;
			this.feeRate = feeRate;
			this.sweep = sweep;
			this.clusterCount = clusterCount;
		}
	}

	private final MutableLiveData<Event<MergePrompt>> walletMergePrompt =
			new MutableLiveData<>();

	public LiveData<Event<MergePrompt>> getWalletMergePrompt() {
		return walletMergePrompt;
	}

	public static final class SendReview {
		public final String toAddress;
		public final long amountSat;
		public final long feeSat;
		public final boolean sweep;
		public final String fingerprint;
		public final double feeRateSatPerVb;
		public final int feePercentOfAmount;
		public final boolean feeJump;
		public final boolean feeServersDisagree;
		public final com.professor.zerion.android.vault.wallet.btc.privacy
				.PrivacyAnalyzer.Analysis analysis;

		SendReview(com.professor.zerion.android.vault.wallet.btc.BtcWallet
				.SendPlan p, com.professor.zerion.android.vault.wallet.btc
				.privacy.PrivacyAnalyzer.Analysis analysis,
				BtcWallet.FeeReview fee) {
			this.toAddress = p.toAddress;
			this.amountSat = p.amountSat;
			this.feeSat = p.feeSat;
			this.sweep = p.sweep;
			this.fingerprint = p.fingerprint;
			this.feeRateSatPerVb = p.feeRateSatPerVb();
			this.feePercentOfAmount = p.feePercentOfAmount();
			this.feeJump = fee.jump;
			this.feeServersDisagree = fee.serversDisagree;
			this.analysis = analysis;
		}
	}

	private final com.professor.zerion.android.vault.wallet.btc.SendGate
			sendGate = new com.professor.zerion.android.vault.wallet.btc
			.SendGate();
	private long sendEpoch = 0;
	private long spSweepEpoch = 0;
	@Nullable
	private BtcWallet.SendPlan takenPlan;
	private final MutableLiveData<Event<SendReview>> walletSendReview =
			new MutableLiveData<>();

	public LiveData<Event<SendReview>> getWalletSendReview() {
		return walletSendReview;
	}

	private final MutableLiveData<Boolean> walletPreparing =
			new MutableLiveData<>(false);

	public LiveData<Boolean> getWalletPreparing() {
		return walletPreparing;
	}

	public void sendBtc(String toAddress, long amountSat, double feeRate,
			boolean sweep) {
		prepareSend(toAddress, amountSat, feeRate, sweep, null, false);
	}

	public void confirmSendMerge(MergePrompt p) {
		prepareSend(p.toAddress, p.amountSat, p.feeRate, p.sweep, null, true);
	}

	public void prepareSend(String toAddress, long amountSat, double feeRate,
			boolean sweep, @Nullable java.util.Set<String> manualOutpoints,
			boolean allowClusterMerge) {
		if (sending.get()) {
			postSendBusy();
			return;
		}
		long epoch;
		synchronized (sendGate) {
			epoch = sendEpoch;
		}
		walletBusy.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			try {
				BtcWallet w = openBtc;
				if (w == null) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.wallet_open_failed)));
					return;
				}
				BtcWallet.ScanResult cached = w.cachedScan();
				BtcWallet.SendPlan plan;
				if (cached != null) {
					plan = w.planSend(cached, toAddress, amountSat,
							feeRate, sweep, manualOutpoints, allowClusterMerge);
				} else {
					walletPreparing.postValue(true);
					try {
						plan = w.planSend(toAddress, amountSat,
								feeRate, sweep, manualOutpoints, allowClusterMerge);
					} finally {
						walletPreparing.postValue(false);
					}
				}
				SendReview review = new SendReview(plan, w.analyzePlan(plan),
						w.feeReview(feeRate));
				synchronized (sendGate) {
					if (sendEpoch != epoch) return;
					if (sending.get()) {
						postSendBusy();
						return;
					}
					sendGate.prepare(plan, w.walletId());
					walletSendReview.postValue(new Event<>(review));
				}
			} catch (com.professor.zerion.android.vault.wallet.btc.privacy
					.PrivacyMergeException e) {
				synchronized (sendGate) {
					if (sendEpoch != epoch) return;
					walletMergePrompt.postValue(new Event<>(new MergePrompt(
							toAddress, amountSat, feeRate, sweep,
							e.clusterCount)));
				}
			} catch (Throwable e) {
				walletError.postValue(new Event<>(
						walletErrorText(e, R.string.wallet_send_failed)));
			} finally {
				walletBusy.postValue(false);
			}
		});
	}

	public void cancelSend() {
		dropSendPlan();
	}

	private void postSendBusy() {
		walletError.postValue(new Event<>(getApplication()
				.getString(R.string.uw4_send_busy)));
	}

	public static final class BtcSendOutcome {
		public static final int SENT = 1;
		public static final int UNCERTAIN = 2;
		public static final int FAILED = 3;
		public static final int DENIED = 4;
		public static final int BUSY = 5;

		public final int kind;
		@Nullable
		public final String txid;
		@Nullable
		public final String message;

		BtcSendOutcome(int kind, @Nullable String txid,
				@Nullable String message) {
			this.kind = kind;
			this.txid = txid;
			this.message = message;
		}
	}

	private final MutableLiveData<Event<BtcSendOutcome>> btcSendOutcome =
			new MutableLiveData<>();

	public LiveData<Event<BtcSendOutcome>> getBtcSendOutcome() {
		return btcSendOutcome;
	}

	private void postSendOutcome(int kind, @Nullable String txid,
			@Nullable String message) {
		btcSendOutcome.postValue(new Event<>(
				new BtcSendOutcome(kind, txid, message)));
	}

	public void authorizeAndSend(char[] credential, String reviewedFingerprint) {
		BtcWallet.SendPlan taken;
		synchronized (sendGate) {
			if (!sending.compareAndSet(false, true)) {
				SecureMemory.shred(credential);
				postSendOutcome(BtcSendOutcome.BUSY, null, getApplication()
						.getString(R.string.uw4_send_busy));
				return;
			}
			taken = sendGate.pending();
			takenPlan = taken;
		}
		walletBusy.postValue(true);
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			BtcWallet.SendPlan plan = null;
			if (unreadable || !authed) {
				synchronized (sendGate) {
					if (taken != null && sendGate.pending() == taken) {
						sendGate.clear();
					}
					if (takenPlan == taken) takenPlan = null;
				}
			}
			try {
				if (unreadable) {
					String msg = getApplication()
							.getString(R.string.uw3_section_read_failed);
					walletError.postValue(new Event<>(msg));
					postSendOutcome(BtcSendOutcome.FAILED, null, msg);
					walletBusy.postValue(false);
					return;
				}
				BtcWallet w = openBtc;
				synchronized (sendGate) {
					try {
						plan = sendGate.authorize(reviewedFingerprint, authed,
								w == null ? null : w.walletId());
					} finally {
						if (takenPlan == taken) takenPlan = null;
					}
				}
				if (w == null) {
					String msg = getApplication()
							.getString(R.string.wallet_open_failed);
					walletError.postValue(new Event<>(msg));
					postSendOutcome(BtcSendOutcome.FAILED, null, msg);
					return;
				}
				if (!walletSessionValidChecked()) {
					String msg = getApplication()
							.getString(R.string.wallet_send_failed);
					walletError.postValue(new Event<>(msg));
					postSendOutcome(BtcSendOutcome.FAILED, null, msg);
					walletBusy.postValue(false);
					return;
				}
				String txid = w.signPlan(plan);
				walletSettings.raiseChangeIndex(w.walletId(), w.minChangeProbe());
				w.invalidateCachedScan();
				btcTxid.postValue(new Event<>(txid));
				postSendOutcome(BtcSendOutcome.SENT, txid, null);
				postLocalTxState(w, plan.netSat);
				scanOpenBtc(true);
			} catch (com.professor.zerion.android.vault.wallet.btc.SendGate
					.AuthorizationException e) {
				String msg = getApplication()
						.getString(R.string.wallet_auth_send_failed);
				walletError.postValue(new Event<>(msg));
				postSendOutcome(authed ? BtcSendOutcome.FAILED
						: BtcSendOutcome.DENIED, null, msg);
				walletBusy.postValue(false);
			} catch (com.professor.zerion.android.vault.wallet.btc
					.BroadcastUncertainException e) {
				BtcWallet w = openBtc;
				if (w != null && plan != null) {
					walletSettings.raiseChangeIndex(w.walletId(),
							w.minChangeProbe());
					w.invalidateCachedScan();
					postLocalTxState(w, plan.netSat);
				}
				String msg = getApplication()
						.getString(R.string.wallet_send_uncertain);
				walletError.postValue(new Event<>(msg));
				postSendOutcome(BtcSendOutcome.UNCERTAIN, null, msg);
				scanOpenBtc(true);
			} catch (Throwable e) {
				String msg = walletErrorText(e, R.string.wallet_send_failed);
				walletError.postValue(new Event<>(msg));
				postSendOutcome(BtcSendOutcome.FAILED, null, msg);
				walletBusy.postValue(false);
			} finally {
				synchronized (sendGate) {
					if (takenPlan == taken) takenPlan = null;
				}
				sending.set(false);
			}
		});
	}


	private volatile ThorSwapService swaps;
	private final SwapDepositGate<ThorSwapService.BitcoinReview> depositGate =
			new SwapDepositGate<>();
	private final java.util.Set<String> goneSynced =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private volatile java.util.Set<String> swapDepositTxids =
			java.util.Collections.emptySet();

	public boolean isSwapDeposit(String txid) {
		return swapDepositTxids.contains(txid.toLowerCase(java.util.Locale.ROOT));
	}

	private interface DepositMove {
		int apply(ThorSwapService s, String walletId,
				java.util.Collection<String> txids) throws Exception;
	}

	private void noteSwapDeposits(BtcWallet w) {
		java.util.Set<String> gone;
		java.util.Set<String> released;
		java.util.Set<String> confirmed;
		try {
			swapDepositTxids = java.util.Collections.unmodifiableSet(
					w.openDepositTxids());
			gone = w.goneDepositTxids();
			released = w.releasedDepositTxids();
			confirmed = w.confirmedDepositTxids();
		} catch (Throwable unreadable) {
			return;
		}
		syncDeposits("g:", gone, ThorSwapService::markBitcoinDepositsGone);
		syncDeposits("r:", released,
				ThorSwapService::markBitcoinDepositsReleased);
		syncDeposits("c:", confirmed,
				ThorSwapService::markBitcoinDepositsConfirmed);
	}

	private void syncDeposits(String kind, java.util.Set<String> txids,
			DepositMove move) {
		java.util.Set<String> fresh = new java.util.HashSet<>();
		for (String t : txids) {
			if (!goneSynced.contains(kind + t)) fresh.add(t);
		}
		if (fresh.isEmpty()) return;
		ThorSwapService s = swaps;
		EthWalletManager m = ethWallets;
		List<WalletRecord> all;
		try {
			if (s == null || m == null || !m.sectionUnlocked()) return;
			all = walletStore.listWallets();
		} catch (Throwable unreadable) {
			return;
		}
		boolean everyWallet = true;
		for (WalletRecord r : all) {
			if (r.coin != WalletCoin.ETH) continue;
			try {
				move.apply(s, r.id, fresh);
			} catch (Throwable notThisWallet) {
				everyWallet = false;
			}
		}
		if (!everyWallet) return;
		for (String t : fresh) goneSynced.add(kind + t);
	}

	@Inject
	void useSwaps(ThorSwapService service) {
		swaps = service;
	}

	@Nullable
	ThorSwapService.DepositJournal btcDepositJournal(String walletId) {
		BtcWallet w = openBtc;
		if (w == null || !walletId.equals(w.walletId())) return null;
		return w::holdsPendingTx;
	}

	public static final class BtcSwapReview {
		public final ThorSwapService.BitcoinReview swap;
		public final String fingerprint;
		private final byte[] swapFingerprint;
		public final String vault;
		public final String memo;
		public final long amountSat;
		public final long feeSat;
		public final double feeRateSatPerVb;
		public final long requiredFeeRate;
		public final String txid;

		BtcSwapReview(ThorSwapService.BitcoinReview swap,
				BtcWallet.DepositPlan plan) {
			this.swap = swap;
			this.fingerprint = plan.fingerprint;
			this.swapFingerprint = plan.swapFingerprint();
			this.vault = plan.vault;
			this.memo = new String(plan.memo(), StandardCharsets.US_ASCII);
			this.amountSat = plan.amountSat;
			this.feeSat = plan.feeSat;
			this.feeRateSatPerVb = plan.feeRateSatPerVb();
			this.requiredFeeRate = swap.requiredFeeRate();
			this.txid = plan.txid;
		}

		public byte[] swapFingerprint() {
			return swapFingerprint.clone();
		}
	}

	public static final class BtcSwapDestination {
		public final String walletId;
		@Nullable
		public final String address;
		public final int index;
		@Nullable
		public final String error;

		BtcSwapDestination(String walletId, @Nullable String address, int index,
				@Nullable String error) {
			this.walletId = walletId;
			this.address = address;
			this.index = index;
			this.error = error;
		}
	}

	public static final class SwapTarget {
		public final String id;
		public final String name;
		public final boolean hasPassword;
		public final List<com.professor.zerion.android.vault.wallet
				.WalletBalanceCache.Asset> shown;

		SwapTarget(String id, String name, boolean hasPassword) {
			this(id, name, hasPassword, java.util.Collections.singletonList(
					com.professor.zerion.android.vault.wallet.WalletBalanceCache
							.Asset.ETH));
		}

		SwapTarget(String id, String name, boolean hasPassword,
				List<com.professor.zerion.android.vault.wallet
						.WalletBalanceCache.Asset> shown) {
			this.id = id;
			this.name = name;
			this.hasPassword = hasPassword;
			this.shown = java.util.Collections.unmodifiableList(
					new ArrayList<>(shown));
		}
	}

	private final MutableLiveData<Event<BtcSwapReview>> btcSwapReview =
			new MutableLiveData<>();
	private final MutableLiveData<Event<BtcSendOutcome>> btcSwapOutcome =
			new MutableLiveData<>();
	private final MutableLiveData<Event<BtcSwapDestination>> btcSwapDestination =
			new MutableLiveData<>();
	private final MutableLiveData<Event<List<SwapTarget>>> swapEthTargets =
			new MutableLiveData<>();
	private final MutableLiveData<Event<List<SwapTarget>>> swapBtcTargets =
			new MutableLiveData<>();

	public LiveData<Event<BtcSwapReview>> getBtcSwapReview() {
		return btcSwapReview;
	}

	public LiveData<Event<BtcSendOutcome>> getBtcSwapOutcome() {
		return btcSwapOutcome;
	}

	public LiveData<Event<BtcSwapDestination>> getBtcSwapDestination() {
		return btcSwapDestination;
	}

	public LiveData<Event<List<SwapTarget>>> getSwapEthTargets() {
		return swapEthTargets;
	}

	public LiveData<Event<List<SwapTarget>>> getSwapBtcTargets() {
		return swapBtcTargets;
	}

	@Nullable
	BtcWallet.DepositPlan pendingSwapDeposit() {
		return depositGate.pending();
	}

	void forgetSwapEvents() {
		swapBtcTargets.postValue(null);
		swapEthTargets.postValue(null);
		btcSwapDestination.postValue(null);
	}

	@Nullable
	private volatile Long swappable;

	@Nullable
	public Long swapAvailableSat() {
		return openBtc == null ? null : swappable;
	}

	private void noteSwappable(BtcWallet w, BtcWallet.ScanResult r) {
		try {
			swappable = w.swappableSat(r);
		} catch (Throwable unreadable) {
			swappable = null;
		}
	}

	private String swapErrorText(Throwable e) {
		if (e instanceof SwapException
				|| e instanceof com.professor.zerion.android.vault.wallet.eth
				.EthWalletException) {
			return getApplication().getString(EthErrorText.messageFor(e));
		}
		if (e instanceof com.professor.zerion.android.vault.wallet.btc.privacy
				.PrivacyMergeException) {
			return getApplication().getString(R.string.wallet_swap_merge_refused);
		}
		return walletErrorText(e, R.string.wallet_send_failed);
	}

	public void loadSwapEthWallets() {
		CRYPTO_EXECUTOR.execute(() -> {
			List<SwapTarget> out = new ArrayList<>();
			try {
				EthWalletManager m = ethWallets;
				if (m != null && m.sectionUnlocked()) {
					for (WalletRecord r : walletStore.listWallets()) {
						if (r.coin == WalletCoin.ETH) {
							out.add(new SwapTarget(r.id, m.displayName(r),
									r.hasPassword, EthViewModel.inOrder(
											m.shownAssets(r.id))));
						}
					}
				}
			} catch (Throwable e) {
				out.clear();
			}
			swapEthTargets.postValue(new Event<>(out));
		});
	}

	public void loadSwapBtcWallets() {
		CRYPTO_EXECUTOR.execute(() -> {
			List<SwapTarget> out = new ArrayList<>();
			try {
				if (walletSessionValidChecked()) {
					for (WalletRecord r : walletStore.listWallets()) {
						if (r.coin == WalletCoin.BTC) {
							out.add(new SwapTarget(r.id,
									walletSettings.displayName(r.id, r.name),
									r.hasPassword));
						}
					}
				}
				if (!walletSessionValidChecked()) out.clear();
			} catch (Throwable e) {
				out.clear();
			}
			swapBtcTargets.postValue(new Event<>(out));
		});
	}

	public void prepareSwapDeposit(String ethWalletId, SwapAsset to,
			@Nullable String outsideAddress,
			@Nullable ThorSwapService.CheckedWallet checked, long amountSat,
			int toleranceBps) {
		if (sending.get()) {
			postSendBusy();
			return;
		}
		long epoch;
		synchronized (sendGate) {
			epoch = sendEpoch;
		}
		walletBusy.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			ThorSwapService s = swaps;
			try {
				BtcWallet w = openBtc;
				if (w == null || s == null || !walletSessionValidChecked()) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.wallet_open_failed)));
					return;
				}
				BtcWallet.ScanResult cached = w.cachedScan();
				if (cached == null) {
					walletError.postValue(new Event<>(getApplication()
							.getString(R.string.wallet_xmr_send_wait_sync)));
					WALLET_EXECUTOR.execute(() -> scanOpenBtc(true));
					return;
				}
				ThorSwapService.BitcoinReview r = s.quoteBitcoin(
						new ThorSwapService.BitcoinRequest(w.walletId(),
								amountSat, ethWalletId, to, toleranceBps,
								outsideAddress, checked));
				double rate = r.requiredFeeRate();
				try {
					double[] options = w.feeOptions();
					if (options.length > 1 && options[1] > rate) {
						rate = options[1];
					}
				} catch (IOException ignored) {
				}
				BtcWallet.DepositPlan plan = w.planSwapDeposit(cached,
						r.swap.vault,
						r.swap.amountNative.longValueExact(), r.memoBytes(),
						r.swap.fingerprint(), rate, r.requiredFeeRate());
				BtcSwapReview review = new BtcSwapReview(r, plan);
				boolean shown = false;
				synchronized (sendGate) {
					if (sendEpoch == epoch && !sending.get()) {
						depositGate.prepare(plan, r, w.walletId());
						btcSwapReview.postValue(new Event<>(review));
						shown = true;
					}
				}
				if (!shown) s.discardBitcoin();
			} catch (Throwable e) {
				walletError.postValue(new Event<>(swapErrorText(e)));
			} finally {
				walletBusy.postValue(false);
			}
		});
	}

	public void cancelSwapDeposit() {
		depositGate.clear();
		ThorSwapService s = swaps;
		if (s != null) s.discardBitcoin();
	}

	private void postSwapOutcome(int kind, @Nullable String txid,
			@Nullable String message) {
		btcSwapOutcome.postValue(new Event<>(
				new BtcSendOutcome(kind, txid, message)));
	}

	public void authorizeSwapDeposit(char[] credential,
			String reviewedFingerprint, byte[] reviewedSwapFingerprint) {
		synchronized (sendGate) {
			if (!sending.compareAndSet(false, true)) {
				SecureMemory.shred(credential);
				postSwapOutcome(BtcSendOutcome.BUSY, null, getApplication()
						.getString(R.string.uw4_send_busy));
				return;
			}
		}
		walletBusy.postValue(true);
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			boolean[] posted = {false};
			ThorSwapService s = swaps;
			SwapJournal.Record record = null;
			try {
				if (unreadable || !authed) depositGate.clear();
				if (unreadable) {
					posted[0] = true;
					postSwapOutcome(BtcSendOutcome.FAILED, null, getApplication()
							.getString(R.string.uw3_section_read_failed));
					return;
				}
				BtcWallet w = openBtc;
				SwapDepositGate.Authorized<ThorSwapService.BitcoinReview> a;
				try {
					a = depositGate.authorize(reviewedFingerprint,
							reviewedSwapFingerprint, authed,
							w == null ? null : w.walletId());
				} catch (com.professor.zerion.android.vault.wallet.btc.SendGate
						.AuthorizationException e) {
					posted[0] = true;
					postSwapOutcome(authed ? BtcSendOutcome.FAILED
							: BtcSendOutcome.DENIED, null, getApplication()
							.getString(R.string.wallet_auth_send_failed));
					return;
				}
				if (w == null || s == null || !walletSessionValidChecked()) {
					posted[0] = true;
					postSwapOutcome(BtcSendOutcome.FAILED, null, getApplication()
							.getString(R.string.wallet_send_failed));
					return;
				}
				BtcWallet.DepositPlan plan = a.plan;
				ThorSwapService.BitcoinReview review = a.swap;
				s.recheckBitcoin(review, plan.feeRateSatPerVb());
				record = s.recordBitcoinDeposit(review, plan.txid);
				String txid;
				try {
					txid = w.signDeposit(plan, review.swap.vault,
							review.swap.amountNative.longValueExact(),
							review.memoBytes(), review.swap.fingerprint());
				} catch (Throwable e) {
					boolean uncertain = e instanceof com.professor.zerion.android
							.vault.wallet.btc.BroadcastUncertainException
							|| w.mayHaveBroadcast(plan.txid);
					s.settleBitcoinDeposit(record, uncertain
							? SwapJournal.Stage.UNCLEAR
							: SwapJournal.Stage.NOT_SENT);
					record = null;
					posted[0] = true;
					if (uncertain) {
						boolean refused = e.getCause() instanceof ElectrumClient
								.BroadcastRejectedException;
						postSwapOutcome(BtcSendOutcome.UNCERTAIN, null,
								getApplication().getString(refused
										? R.string.wallet_swap9_deposit_refused_open
										: R.string.wallet_send_uncertain));
						afterSwapBroadcast(w, plan);
					} else {
						postSwapOutcome(BtcSendOutcome.FAILED, null,
								swapErrorText(e));
					}
					return;
				}
				boolean stored = s.settleBitcoinDeposit(record,
						SwapJournal.Stage.SENT);
				record = null;
				posted[0] = true;
				postSwapOutcome(BtcSendOutcome.SENT, txid, stored ? null
						: getApplication().getString(
								R.string.wallet_swap9_status_later));
				afterSwapBroadcast(w, plan);
			} catch (Throwable e) {
				if (s != null && record != null) {
					s.settleBitcoinDeposit(record, SwapJournal.Stage.NOT_SENT);
				}
				if (!posted[0]) {
					posted[0] = true;
					postSwapOutcome(BtcSendOutcome.FAILED, null, swapErrorText(e));
				}
			} finally {
				if (!posted[0]) {
					postSwapOutcome(BtcSendOutcome.FAILED, null, getApplication()
							.getString(R.string.wallet_send_failed));
				}
				walletBusy.postValue(false);
				sending.set(false);
			}
		});
	}

	private void afterSwapBroadcast(BtcWallet w, BtcWallet.DepositPlan plan) {
		try {
			walletSettings.raiseChangeIndex(w.walletId(), w.minChangeProbe());
		} catch (Throwable ignored) {
		}
		try {
			w.invalidateCachedScan();
			swappable = null;
			postLocalTxState(w, plan.netSat - plan.changeSat);
			scanOpenBtc(true);
		} catch (Throwable ignored) {
		}
	}

	public boolean walletPasswordThrottled(@Nullable String walletId) {
		return walletStore.passwordThrottled(walletId);
	}

	public void bitcoinSwapDestination(String walletId,
			@Nullable char[] password) {
		CRYPTO_EXECUTOR.execute(() -> {
			char[] mnemonic = null;
			try {
				if (!walletSessionValidChecked()) {
					throw new IllegalStateException("section");
				}
				boolean known = false;
				for (WalletRecord r : walletStore.listWallets()) {
					if (r.id.equals(walletId) && r.coin == WalletCoin.BTC) {
						known = true;
					}
				}
				if (!known) throw new IllegalStateException("wallet");
				BtcWallet w = openBtc;
				int index;
				String address;
				if (w != null && walletId.equals(w.walletId())) {
					index = Math.max(receiveIndex.get(),
							walletSettings.receiveIndex(walletId)) + 1;
					address = w.receiveAddressAt(index);
				} else {
					index = walletSettings.receiveIndex(walletId) + 1;
					mnemonic = walletStore.loadMnemonicChars(walletId, password);
					com.professor.zerion.android.vault.wallet.btc.BtcKeys.Account
							account = com.professor.zerion.android.vault.wallet
							.btc.BtcKeys.Account.fromMnemonic(mnemonic, 0);
					try {
						address = account.address(index);
					} finally {
						account.close();
					}
				}
				if (!walletSessionValidChecked()) {
					throw new IllegalStateException("section");
				}
				btcSwapDestination.postValue(new Event<>(new BtcSwapDestination(
						walletId, address, index, null)));
			} catch (Throwable e) {
				btcSwapDestination.postValue(new Event<>(new BtcSwapDestination(
						walletId, null, -1, getApplication().getString(
						walletFailureText(e,
								R.string.wallet_open_failed)))));
			} finally {
				if (mnemonic != null) SecureMemory.shred(mnemonic);
				if (password != null) SecureMemory.shred(password);
			}
		});
	}

	public void noteSwapDestinationUsed(String walletId, int index) {
		if (index < 0) return;
		DERIVE_EXECUTOR.execute(() -> {
			try {
				if (!walletSessionValidChecked()) return;
				walletSettings.raiseReceiveIndex(walletId, index + 1);
				BtcWallet w = openBtc;
				if (w != null && walletId.equals(currentWalletId)
						&& walletId.equals(w.walletId())) {
					int idx = receiveIndex.accumulateAndGet(index + 1, Math::max);
					w.setMinReceiveProbe(idx);
					btcReceiveAddress.postValue(w.receiveAddressAt(idx));
				}
			} catch (Throwable ignored) {
			}
		});
	}

	private final com.professor.zerion.android.vault.wallet.btc
			.PayjoinFlowController payjoinFlow =
			new com.professor.zerion.android.vault.wallet.btc
					.PayjoinFlowController();
	private final MutableLiveData<com.professor.zerion.android.vault.wallet.btc
			.PayjoinFlowController.State> payjoinState = new MutableLiveData<>();
	private final MutableLiveData<com.professor.zerion.android.vault.wallet.btc
			.PayjoinReviewData> payjoinReview = new MutableLiveData<>();
	private final MutableLiveData<PayjoinFailure> payjoinFailure =
			new MutableLiveData<>();
	@Nullable
	private volatile com.professor.zerion.android.vault.wallet.btc.payjoin
			.PayjoinTransport payjoinTransport;

	public static final class PayjoinFailure {
		public final String message;
		public final boolean offerNormalFallback;

		PayjoinFailure(String message, boolean offerNormalFallback) {
			this.message = message;
			this.offerNormalFallback = offerNormalFallback;
		}
	}

	public LiveData<com.professor.zerion.android.vault.wallet.btc
			.PayjoinFlowController.State> getPayjoinState() {
		return payjoinState;
	}

	public LiveData<com.professor.zerion.android.vault.wallet.btc
			.PayjoinReviewData> getPayjoinReview() {
		return payjoinReview;
	}

	public LiveData<PayjoinFailure> getPayjoinFailure() {
		return payjoinFailure;
	}

	public void startPayjoin(String uri, double feeRate, boolean sweep) {
		if (!com.professor.zerion.android.vault.wallet.btc.payjoin
				.PayjoinFeature.isEnabled()) {
			return;
		}
		com.professor.zerion.android.vault.wallet.btc.payjoin.PayjoinUri parsed =
				com.professor.zerion.android.vault.wallet.btc.payjoin.PayjoinUri
						.detect(uri);
		if (!parsed.isPayjoin()) {
			return;
		}
		walletBusy.postValue(true);
		WALLET_EXECUTOR.execute(() -> {
			try {
				payjoinFlow.reset();
				payjoinFlow.beginPreparing();
				payjoinState.postValue(payjoinFlow.state());
				BtcWallet w = openBtc;
				if (w == null) {
					failPayjoin(com.professor.zerion.android.vault.wallet.btc
							.payjoin.PayjoinSession.Status.FAILED,
							getApplication().getString(
									R.string.wallet_open_failed));
					return;
				}
				w.planSend(parsed.address, parsed.amountSat, feeRate, sweep, null,
						false);
				com.professor.zerion.android.vault.wallet.btc.payjoin
						.PayjoinTransport t = payjoinTransport;
				if (t == null) {
					failPayjoin(com.professor.zerion.android.vault.wallet.btc
							.payjoin.PayjoinSession.Status.FAILED, null);
					return;
				}
				failPayjoin(com.professor.zerion.android.vault.wallet.btc.payjoin
						.PayjoinSession.Status.FAILED, null);
			} catch (Throwable e) {
				failPayjoin(com.professor.zerion.android.vault.wallet.btc.payjoin
						.PayjoinSession.Status.FAILED,
						walletErrorText(e, R.string.payjoin_unavailable_message));
			} finally {
				walletBusy.postValue(false);
			}
		});
	}

	private void failPayjoin(com.professor.zerion.android.vault.wallet.btc
			.payjoin.PayjoinSession.Status status, @Nullable String reason) {
		com.professor.zerion.android.vault.wallet.btc.PayjoinOutcomeRouter.Action
				action = payjoinFlow.fail(status);
		payjoinState.postValue(payjoinFlow.state());
		payjoinFailure.postValue(new PayjoinFailure(
				reason != null ? reason : getApplication().getString(
						R.string.payjoin_unavailable_message),
				action == com.professor.zerion.android.vault.wallet.btc
						.PayjoinOutcomeRouter.Action.OFFER_NORMAL_FALLBACK));
	}

	public void authorizePayjoin(char[] credential, String reviewedFingerprint) {
		checkWalletCredentialThen(credential, (authed, unreadable) -> {
			try {
				if (unreadable) {
					throw new IllegalStateException("unreadable");
				}
				com.professor.zerion.android.vault.wallet.btc.PayjoinFinalTx tx =
						payjoinFlow.authorize(reviewedFingerprint, authed);
				if (tx.buildSignedHexApproved(reviewedFingerprint) == null) {
					throw new com.professor.zerion.android.vault.wallet.btc
							.PayjoinGate.AuthorizationException(
							"the transaction changed; review again");
				}
				payjoinState.postValue(payjoinFlow.state());
			} catch (Throwable e) {
				payjoinFailure.postValue(new PayjoinFailure(getApplication()
						.getString(R.string.wallet_auth_send_failed), true));
			}
		});
	}

	public void cancelPayjoin() {
		WALLET_EXECUTOR.execute(() -> {
			payjoinFlow.cancel();
			payjoinState.postValue(payjoinFlow.state());
		});
	}

	public void onPayjoinInterrupted() {
		payjoinFlow.onInterrupted();
		payjoinState.postValue(payjoinFlow.state());
	}

	public void payjoinFallbackToNormal(String toAddress, long amountSat,
			double feeRate, boolean sweep) {
		WALLET_EXECUTOR.execute(() -> {
			payjoinFlow.reset();
			payjoinState.postValue(payjoinFlow.state());
		});
		prepareSend(toAddress, amountSat, feeRate, sweep, null, false);
	}

	private void postLocalTxState(BtcWallet w, long netSat) {
		try {
			List<BtcWallet.TxSummary> known = lastSummaries;
			List<BtcWallet.TxSummary> merged = BtcWallet.mergePending(
					known == null ? new java.util.ArrayList<>() : known,
					w.pendingSummaries());
			lastSummaries = merged;
			btcHistory.postValue(merged);
			Long balance = lastBalance;
			if (balance != null) {
				long next = balance + netSat;
				lastBalance = next;
				btcBalanceSat.postValue(next);
			}
		} catch (Throwable ignored) {
		}
	}

	private final java.util.concurrent.atomic.AtomicBoolean scanInFlight =
			new java.util.concurrent.atomic.AtomicBoolean(false);
	private volatile long scanEpoch = 0;

	private void scanOpenBtc(boolean force) {
		BtcWallet w = openBtc;
		if (w == null) {
			walletBusy.postValue(false);
			return;
		}
		if (!scanInFlight.compareAndSet(false, true)) {
			return;
		}
		long epoch = scanEpoch;
		try {
			BtcWallet.ScanResult r = force ? w.scan() : w.scanLight();
			if (scanEpoch != epoch || openBtc != w) {
				return;
			}
			java.util.Set<String> txids = new java.util.HashSet<>();
			for (ElectrumClient.HistItem h : r.history) {
				txids.add(h.txHash);
			}
			if (BtcWallet.emptiedAfterHistory(lastTxids, txids)) {
				walletOnline.postValue(false);
				walletError.postValue(new Event<>(getApplication()
						.getString(R.string.wallet_server_inconsistent)));
				return;
			}
			lastBalance = r.balanceSat;
			noteSwappable(w, r);
			btcBalanceSat.postValue(r.balanceSat);
			btcHeldSat.postValue(r.heldSat);
			rememberSeenBtc(w.walletId(), r.balanceSat);

			int shown = receiveIndex.get();
			int next = r.usedReceiveIndexes.contains(shown)
					? BtcWallet.nextUnusedAtOrAbove(r.usedReceiveIndexes,
							shown + 1)
					: Math.max(shown, r.receiveIndex);
			if (next != shown) {
				receiveIndex.set(next);
				w.setMinReceiveProbe(next);
				btcReceiveAddress.postValue(w.receiveAddressAt(next));
				String scanId = currentWalletId;
				if (scanId != null && scanEpoch == epoch && openBtc == w) {
					walletSettings.raiseReceiveIndex(scanId, next);
				}
			}

			List<BtcWallet.TxSummary> pending = w.pendingSummaries();
			String pendingKey = BtcWallet.pendingKey(pending);
			String historyKey = r.historyKey();
			int tip = r.tipHeight > 0 ? r.tipHeight : lastTip;
			if (force || lastSummaries == null || !txids.equals(lastTxids)
					|| !pendingKey.equals(lastPendingKey)
					|| historyMoved(historyKey, lastHistoryKey, tip, lastTip,
							lastSummaries)) {
				List<BtcWallet.TxSummary> summaries = BtcWallet.mergePending(
						w.history(r), pending);
				if (scanEpoch != epoch || openBtc != w) {
					return;
				}
				lastSummaries = summaries;
				lastTxids = txids;
				lastPendingKey = pendingKey;
				lastHistoryKey = historyKey;
				lastTip = tip;
				noteTxTimes(w, summaries);
				btcHistory.postValue(summaries);
			}

			try {
				btcFeeRate.postValue(w.feeRateSatPerVb(4));
			} catch (Exception ignored) {
			}
			walletOnline.postValue(true);
			noteSwapDeposits(w);
		} catch (Throwable e) {
			if (scanEpoch == epoch && openBtc == w) {
				walletOnline.postValue(false);
				walletError.postValue(new Event<>(getApplication()
						.getString(R.string.wallet_network_failed)));
			}
		} finally {
			scanInFlight.set(false);
			walletBusy.postValue(false);
		}
	}

	static boolean historyMoved(String key, String shownKey, int tip,
			int shownTip, @Nullable List<BtcWallet.TxSummary> shown) {
		if (!key.equals(shownKey)) return true;
		if (tip == shownTip || shown == null) return false;
		for (BtcWallet.TxSummary t : shown) {
			if (t.height > 0) return true;
		}
		return false;
	}

	private static char[] generateMnemonic() throws Exception {
		byte[] entropy = new byte[32];
		new SecureRandom().nextBytes(entropy);
		List<String> words = new MnemonicCode().toMnemonic(entropy);
		Arrays.fill(entropy, (byte) 0);
		int length = words.size() - 1;
		for (String w : words) length += w.length();
		char[] out = new char[length];
		int pos = 0;
		for (int i = 0; i < words.size(); i++) {
			if (i > 0) out[pos++] = ' ';
			String w = words.get(i);
			w.getChars(0, w.length(), out, pos);
			pos += w.length();
		}
		return out;
	}

	public LiveData<VaultState> getVaultState() {
		return vaultState;
	}

	public LiveData<List<VaultItem>> getVaultItems() {
		return vaultItems;
	}

	public LiveData<Map<String, String>> getBookmarks() {
		return bookmarks;
	}

	public LiveData<String> getErrorMessage() {
		return errorMessage;
	}

	public LiveData<String> getSuccessMessage() {
		return successMessage;
	}

	public LiveData<Boolean> getIsLoading() {
		return isLoading;
	}

	public LiveData<Integer> getProgressPercent() {
		return progressPercent;
	}

	public LiveData<String> getProgressMessage() {
		return progressMessage;
	}

	public void refreshVaultState() {
		VaultState newState;
		if (!vaultManager.vaultExists()) {
			newState = VaultState.NOT_CREATED;
		} else if (!vaultManager.isUnlocked()) {
			newState = VaultState.LOCKED;
		} else {
			newState = VaultState.UNLOCKED;
		}

		try {
			vaultState.setValue(newState);
		} catch (Exception e) {
			vaultState.postValue(newState);
		}
	}

	public void clearMessages() {
		if (android.os.Looper.myLooper()
				== android.os.Looper.getMainLooper()) {
			successMessage.setValue(null);
			errorMessage.setValue(null);
		} else {
			successMessage.postValue(null);
			errorMessage.postValue(null);
		}
	}

	public void clearSensitiveMemory() {
		synchronized (bookmarkLock) {
			bookmarkUrls.clear();
			plainPasswordIds.clear();
		}
		cancelKeePassImport();
		forgetPendingImport();
		wipeUnsavedNotes();
		forgetNotePreviews();
		forgetHomeWallets();
		forgetSeedReveals();
		dropReviewedPlans();
		forgetSwapEvents();
		bookmarks.postValue(new HashMap<>());
		vaultItems.postValue(new ArrayList<>());
		errorMessage.postValue(null);
		successMessage.postValue(null);
		progressMessage.postValue(null);
		progressPercent.postValue(0);
	}

	public void createVault(char[] password, char[] confirmPassword) {
		if (!Arrays.equals(password, confirmPassword)) {
			Arrays.fill(password, '\0');
			Arrays.fill(confirmPassword, '\0');
			errorMessage.postValue(
					getApplication().getString(
							R.string.vault_password_mismatch));
			return;
		}

		if (!VaultManager.acceptsNewPassword(password)) {
			Arrays.fill(password, '\0');
			Arrays.fill(confirmPassword, '\0');
			errorMessage.postValue(text(R.string.vault_password_rule));
			return;
		}

		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			try {
				vaultManager.createVault(password);
				vaultState.postValue(VaultState.UNLOCKED);
				successMessage.postValue(text(R.string.vault_msg_created));
				loadVaultItems();
			} catch (IllegalStateException e) {
				errorMessage.postValue(text(R.string.vault_msg_already_exists));
			} catch (IllegalArgumentException e) {
				errorMessage.postValue(text(NewPassword.refuses(e)
						? R.string.vault_password_rule
						: R.string.vault_msg_create_failed));
			} catch (SecurityException e) {
				errorMessage.postValue(text(R.string.vault_msg_security_error));
			} catch (IOException e) {
				errorMessage.postValue(text(R.string.vault_msg_storage_error));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_create_failed));
			} finally {
				Arrays.fill(password, '\0');
				Arrays.fill(confirmPassword, '\0');
				isLoading.postValue(false);
			}
		});
	}

	private String text(@StringRes int id) {
		return getApplication().getString(id);
	}

	private String walletErrorText(Throwable e, @StringRes int fallback) {
		return walletErrorText(getApplication(), e, fallback);
	}

	static String walletErrorText(Context ctx, Throwable e,
			@StringRes int fallback) {
		if (e instanceof BtcWallet.PaymentRefusedException) {
			return ctx.getString(((BtcWallet.PaymentRefusedException) e)
					.feeTooLow ? R.string.uw9_send_fee_refused
					: R.string.uw9_send_refused);
		}
		String m = e.getMessage();
		if (m == null || m.isEmpty()) return ctx.getString(fallback);
		Integer known = WALLET_ERRORS.get(m);
		if (known != null) return ctx.getString(known);
		return ctx.getString(fallback) + ": " + m;
	}

	static boolean hasWalletErrorText(String message) {
		return WALLET_ERRORS.containsKey(message);
	}

	public boolean isMessage(@Nullable String message, @StringRes int id) {
		return message != null && message.equals(text(id));
	}

	public LiveData<Boolean> getUnlockConfirmation() {
		return unlockConfirmation;
	}

	public LiveData<Boolean> getUnlockNewPassword() {
		return unlockNewPassword;
	}

	public void discardUnlockConfirmation() {
		synchronized (unlockConfirmationLock) {
			unlockConfirmationEpoch++;
			if (firstUnlockEntry != null) {
				Arrays.fill(firstUnlockEntry, '\0');
				firstUnlockEntry = null;
			}
			forgetNewPasswordOpener();
			unlockConfirmation.postValue(false);
			unlockNewPassword.postValue(false);
		}
	}

	private void forgetNewPasswordOpener() {
		if (newPasswordOpener != null) {
			Arrays.fill(newPasswordOpener, '\0');
			newPasswordOpener = null;
		}
	}

	private void keepNewPasswordOpener(char[] opener, long epoch) {
		synchronized (unlockConfirmationLock) {
			if (unlockConfirmationEpoch != epoch) return;
			forgetNewPasswordOpener();
			newPasswordOpener = opener.clone();
		}
	}

	private void dropNewPasswordOpener(long epoch) {
		synchronized (unlockConfirmationLock) {
			if (unlockConfirmationEpoch == epoch) forgetNewPasswordOpener();
		}
	}

	private void showUnlockConfirmation(boolean asked, long epoch) {
		synchronized (unlockConfirmationLock) {
			boolean current = unlockConfirmationEpoch == epoch;
			unlockConfirmation.postValue(asked && current
					&& firstUnlockEntry != null);
			unlockNewPassword.postValue(current
					&& newPasswordOpener != null);
		}
	}

	private boolean keepFirstUnlockEntry(char[] entry, long epoch) {
		synchronized (unlockConfirmationLock) {
			if (unlockConfirmationEpoch != epoch) return false;
			if (firstUnlockEntry != null) {
				Arrays.fill(firstUnlockEntry, '\0');
			}
			firstUnlockEntry = entry.clone();
			return true;
		}
	}

	public void unlockVault(char[] password) {
		isLoading.postValue(true);
		long pendingMark = vaultManager.markUnlockPending();
		char[] firstEntry;
		char[] opener;
		long epoch;
		synchronized (unlockConfirmationLock) {
			firstEntry = firstUnlockEntry;
			firstUnlockEntry = null;
			opener = newPasswordOpener != null
					? newPasswordOpener.clone() : null;
			epoch = unlockConfirmationEpoch;
		}

		try {
			dbExecutor.execute(() -> unlockNow(password, firstEntry, opener,
					pendingMark, epoch));
		} catch (java.util.concurrent.RejectedExecutionException e) {
			Arrays.fill(password, '\0');
			if (firstEntry != null) Arrays.fill(firstEntry, '\0');
			if (opener != null) Arrays.fill(opener, '\0');
			vaultManager.cancelUnlockPending();
			errorMessage.postValue(text(R.string.vault_msg_unlock_failed));
			showUnlockConfirmation(false, epoch);
			isLoading.postValue(false);
		}
	}

	private final MutableLiveData<Boolean> biometricUnlock =
			new MutableLiveData<>();

	public LiveData<Boolean> getBiometricUnlock() {
		return biometricUnlock;
	}

	public boolean isBiometricUnlockEnabled() {
		return vaultManager.isBiometricUnlockEnabled();
	}

	public boolean canUnlockWithBiometrics() {
		return vaultManager.canUnlockWithBiometrics();
	}

	@Nullable
	public javax.crypto.Cipher biometricOpener() {
		return vaultManager.biometricOpener();
	}

	public void unlockWithBiometrics(javax.crypto.Cipher authenticated) {
		isLoading.postValue(true);
		long pendingMark = vaultManager.markUnlockPending();
		try {
			dbExecutor.execute(() -> {
				try {
					VaultManager.UnlockResult result = vaultManager
							.unlockWithBiometrics(authenticated, pendingMark);
					if (result == VaultManager.UnlockResult.OPENED
							&& vaultManager.isUnlocked()) {
						errorMessage.postValue(null);
						vaultState.postValue(VaultState.UNLOCKED);
						loadVaultItems();
					} else if (result == VaultManager.UnlockResult.OPENED) {
						vaultState.postValue(VaultState.LOCKED);
					} else {
						errorMessage.postValue(
								text(R.string.vault_biometric_use_password_now));
					}
				} finally {
					isLoading.postValue(false);
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException e) {
			vaultManager.cancelUnlockPending();
			errorMessage.postValue(text(R.string.vault_msg_unlock_failed));
			isLoading.postValue(false);
		}
	}

	public void setBiometricUnlock(boolean enabled,
			@Nullable char[] password) {
		if (!enabled) {
			if (password != null) Arrays.fill(password, '\0');
			vaultManager.disableBiometricUnlock();
			biometricUnlock.postValue(false);
			return;
		}
		if (password == null) {
			biometricUnlock.postValue(false);
			return;
		}
		isLoading.postValue(true);
		dbExecutor.execute(() -> {
			try {
				if (!vaultManager.verifyMasterPassword(password)) {
					errorMessage.postValue(
							text(R.string.vault_incorrect_password));
					biometricUnlock.postValue(false);
					return;
				}
				vaultManager.enableBiometricUnlock();
				biometricUnlock.postValue(true);
			} catch (Exception e) {
				errorMessage.postValue(
						text(R.string.vault_biometric_unavailable));
				biometricUnlock.postValue(false);
			} finally {
				Arrays.fill(password, '\0');
				isLoading.postValue(false);
			}
		});
	}

	private static boolean keepsChoosing(VaultManager.UnlockResult result) {
		return result == VaultManager.UnlockResult.CONFIRM_NEEDED
				|| result == VaultManager.UnlockResult.NEW_PASSWORD_REFUSED
				|| result == VaultManager.UnlockResult.ENTRIES_DIFFER;
	}

	private void unlockNow(char[] password, @Nullable char[] firstEntry,
			@Nullable char[] opener, long pendingMark, long epoch) {
		boolean confirmNeeded = false;
		try {
			VaultManager.UnlockResult result = opener != null
					? vaultManager.chooseNewPassword(opener, firstEntry,
							password, pendingMark)
					: firstEntry == null
					? vaultManager.unlock(password, pendingMark)
					: vaultManager.confirmAndUnlock(firstEntry, password,
							pendingMark);
			if (!keepsChoosing(result)) {
				dropNewPasswordOpener(epoch);
			}
			if (result == VaultManager.UnlockResult.NEW_PASSWORD_REQUIRED) {
				keepNewPasswordOpener(password, epoch);
				errorMessage.postValue(null);
			} else if (result == VaultManager.UnlockResult.OPENED) {
				if (vaultManager.isUnlocked()) {
					errorMessage.postValue(null);
					vaultState.postValue(VaultState.UNLOCKED);
					loadVaultItems();
				} else {
					vaultState.postValue(VaultState.LOCKED);
				}
			} else if (result
					== VaultManager.UnlockResult.CONFIRM_NEEDED) {
				confirmNeeded = keepFirstUnlockEntry(password, epoch);
				errorMessage.postValue(null);
			} else if (result
					== VaultManager.UnlockResult.ENTRIES_DIFFER) {
				errorMessage.postValue(
						text(R.string.vault_unlock_entries_differ));
			} else if (result == VaultManager.UnlockResult
					.NOT_CONFIRMED_ON_STORAGE) {
				errorMessage.postValue(
						text(R.string.vault_unlock_not_confirmed));
			} else if (result == VaultManager.UnlockResult
					.NEW_PASSWORD_REFUSED) {
				errorMessage.postValue(
						text(R.string.vault_password_rule));
			} else {
				errorMessage.postValue(text(R.string.vault_unlock_failed));
			}
		} catch (SecurityException e) {
			String m = e.getMessage();
			errorMessage.postValue(m != null
					&& m.startsWith(VaultManager.TOO_MANY_ATTEMPTS)
					? text(R.string.vault_msg_too_many_attempts)
					: text(R.string.vault_unlock_failed));
		} catch (com.professor.zerion.android.vault.crypto.Argon2
				.NativeRequiredException e) {
			errorMessage.postValue(
					text(R.string.vault_msg_unlock_needs_native));
		} catch (Exception e) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_failed));
		} finally{
			Arrays.fill(password, '\0');
			if (firstEntry != null) Arrays.fill(firstEntry, '\0');
			if (opener != null) Arrays.fill(opener, '\0');
			showUnlockConfirmation(confirmNeeded, epoch);
			isLoading.postValue(false);
		}
	}

	@Nullable
	public com.professor.zerion.android.vault.crypto.Argon2.Argon2Params
			vaultKdfParameters() {
		return vaultManager.kdfParameters();
	}

	public void lockVault() {
		discardUnlockConfirmation();
		resetWalletSections();
		vaultManager.requestLock();
		vaultState.postValue(VaultState.LOCKED);
		clearSensitiveMemory();
		com.professor.zerion.android.vault.ui.adapters.VaultGalleryAdapter
				.clearThumbnailCache();
	}

	public void loadVaultItems() {
		if (!vaultManager.vaultExists()) {
			vaultItems.postValue(new ArrayList<>());
			return;
		}
		if (!vaultManager.isUnlocked()) {
			vaultItems.postValue(new ArrayList<>());
			return;
		}

		dbExecutor.execute(this::readVaultItems);
	}

	private void readVaultItems() {
		try {
			List<VaultItem> items = vaultManager.listItems();
			bookmarks.postValue(classifyBookmarks(items));
			vaultItems.postValue(items);
			if (!vaultManager.isUnlocked()) {
				bookmarks.postValue(new HashMap<>());
				vaultItems.postValue(new ArrayList<>());
			}
		} catch (SecurityException e) {
			bookmarks.postValue(new HashMap<>());
			vaultItems.postValue(new ArrayList<>());
		} catch (Exception e) {
			errorMessage.postValue(text(R.string.vault_msg_load_failed));
		}
	}

	private Map<String, String> classifyBookmarks(List<VaultItem> items) {
		Map<String, String> found = new HashMap<>();
		Set<String> present = new HashSet<>();
		for (VaultItem item : items) {
			if (item.type != VaultItem.ItemType.PASSWORD) continue;
			present.add(item.id);
			String known;
			synchronized (bookmarkLock) {
				if (plainPasswordIds.contains(item.id)) continue;
				known = bookmarkUrls.get(item.id);
			}
			if (known != null) {
				found.put(item.id, known);
				continue;
			}
			String url = item.hasExtraPassword || tooLargeToReadInLists(item)
					? null : bookmarkUrl(item.id);
			synchronized (bookmarkLock) {
				if (url == null) plainPasswordIds.add(item.id);
				else bookmarkUrls.put(item.id, url);
			}
			if (url != null) found.put(item.id, url);
		}
		synchronized (bookmarkLock) {
			bookmarkUrls.keySet().retainAll(present);
			plainPasswordIds.retainAll(present);
		}
		return found;
	}

	static boolean tooLargeToReadInLists(VaultItem item) {
		return item.size < 0 || item.size > VaultManager.MAX_TEXT_ITEM_BYTES;
	}

	@Nullable
	private String bookmarkUrl(String itemId) {
		byte[] content = null;
		try {
			content = vaultManager.getItemContent(itemId);
			if (!PasswordEntryCodec.isBookmark(content)) return null;
			String json = new String(content, StandardCharsets.UTF_8);
			return PasswordEntryCodec.decode(json).url;
		} catch (Exception e) {
			return null;
		} finally {
			if (content != null) Arrays.fill(content, (byte) 0);
		}
	}

	public void saveBookmark(String title, String url, String notes,
			@Nullable String existingId) {
		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		if (!BookmarkRules.validTitle(BookmarkRules.cleanTitle(title))) {
			errorMessage.postValue(text(R.string.vault_bookmark_title_required));
			return;
		}
		if (BookmarkRules.host(url) == null) {
			errorMessage.postValue(text(R.string.vault_bookmark_url_invalid));
			return;
		}

		isLoading.postValue(true);
		dbExecutor.execute(() -> {
			try {
				byte[] content = PasswordEntryCodec.encodeBookmark(title, url,
						notes);
				VaultItem item;
				try {
					item = vaultManager.addItem(
							VaultItem.ItemType.PASSWORD, title, content);
				} finally {
					Arrays.fill(content, (byte) 0);
				}
				synchronized (bookmarkLock) {
					bookmarkUrls.put(item.id, url);
				}
				if (existingId != null) {
					vaultManager.deleteItem(existingId);
					synchronized (bookmarkLock) {
						bookmarkUrls.remove(existingId);
						plainPasswordIds.remove(existingId);
					}
				}
				successMessage.postValue(text(R.string.vault_bookmark_saved));
				loadVaultItems();
			} catch (SecurityException e) {
				errorMessage.postValue(text(R.string.vault_locked));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_bookmark_save_failed));
			} finally {
				isLoading.postValue(false);
			}
		});
	}

	public LiveData<Event<DocumentSaveResult>> getDocumentSaveResult() {
		return documentSaveResult;
	}

	public boolean isEditorSaveRunning() {
		return documentSaves.isAnyRunning();
	}

	public long newDocumentSaveRequest() {
		return documentSaves.newRequest();
	}

	public boolean isDocumentSavePending(long request) {
		return documentSaves.isPending(request);
	}

	@Nullable
	public DocumentSaveResult takeDocumentSaveResult(long request) {
		return documentSaves.take(request);
	}

	public String latestDocumentId(String itemId) {
		String latest = itemId;
		for (int hops = replacedDocuments.size(); hops > 0; hops--) {
			String next = replacedDocuments.get(latest);
			if (next == null) break;
			latest = next;
		}
		return latest;
	}

	public void addDocumentWithPassword(long request, String fileName,
			byte[] content, @Nullable char[] extraPassword) {
		documentSaves.started(request);
		storeDocument(request, fileName, content, "text/plain",
				extraPassword);
	}

	public void addDocumentWithPassword(String fileName, byte[] content,
			@Nullable String mimeType, @Nullable char[] extraPassword) {
		storeDocument(NOT_FROM_THE_EDITOR, fileName, content, mimeType,
				extraPassword);
	}

	private void storeDocument(long fromEditor, String fileName,
			byte[] content, @Nullable String mimeType,
			@Nullable char[] extraPassword) {
		int refusal = documentRefusal(fileName, content);
		if (refusal != 0) {
			wipe(content, extraPassword);
			reportDocumentSave(fromEditor, documentSave(
					DocumentSaveResult.Outcome.FAILED, refusal, null));
			return;
		}

		isLoading.postValue(true);
		dbExecutor.execute(() -> {
			DocumentSaveResult result = null;
			try {
				result = storeDocumentNow(fileName, content, mimeType,
						extraPassword);
			} finally {
				wipe(content, extraPassword);
				reportDocumentSave(fromEditor, result != null ? result
						: documentSave(DocumentSaveResult.Outcome.FAILED,
								R.string.vault_msg_add_document_failed,
								null));
				isLoading.postValue(false);
			}
		});
	}

	private DocumentSaveResult storeDocumentNow(String fileName,
			byte[] content, @Nullable String mimeType,
			@Nullable char[] extraPassword) {
		try {
			VaultItem stored = vaultManager.addMediaItemWithPassword(
					VaultItem.ItemType.DOCUMENT, fileName, content,
					mimeType, extraPassword != null
							&& extraPassword.length > 0 ? extraPassword
							: null);
			readVaultItems();
			return documentSave(DocumentSaveResult.Outcome.SAVED,
					R.string.vault_msg_document_saved, stored.id);
		} catch (SecurityException e) {
			return documentSave(DocumentSaveResult.Outcome.FAILED,
					R.string.vault_locked, null);
		} catch (com.professor.zerion.android.attachment
				.MediaRefusedException e) {
			return documentSave(DocumentSaveResult.Outcome.FAILED,
					e.isTooLarge() ? R.string.vault_msg_too_large_to_clean
							: R.string.vault_msg_cannot_clean, null);
		} catch (Exception e) {
			return documentSave(DocumentSaveResult.Outcome.FAILED,
					R.string.vault_msg_add_document_failed, null);
		}
	}

	public void updateDocument(long request, String itemId, String fileName,
			byte[] content) {
		replaceDocument(request, itemId, fileName, content, null, null);
	}

	public void updateProtectedDocument(long request, String itemId,
			String fileName, byte[] content, char[] currentPassword) {
		replaceDocument(request, itemId, fileName, content, currentPassword,
				currentPassword);
	}

	public void replaceDocumentWithPassword(long request, String itemId,
			String fileName, byte[] content, char[] newPassword,
			@Nullable char[] currentPassword) {
		replaceDocument(request, itemId, fileName, content, newPassword,
				currentPassword);
	}

	private void replaceDocument(long request, String itemId,
			String fileName, byte[] content, @Nullable char[] password,
			@Nullable char[] currentPassword) {
		documentSaves.started(request);
		int refusal = documentRefusal(fileName, content);
		if (refusal == 0 && (itemId == null || itemId.trim().isEmpty())) {
			refusal = R.string.vault_msg_invalid_document;
		}
		if (refusal != 0) {
			wipe(content, password);
			wipe(null, currentPassword);
			reportDocumentSave(request, documentSave(
					DocumentSaveResult.Outcome.FAILED, refusal, null));
			return;
		}

		char[] usablePassword = password != null && password.length > 0
				? password : null;
		char[] usableCurrent = currentPassword != null
				&& currentPassword.length > 0 ? currentPassword : null;
		isLoading.postValue(true);
		dbExecutor.execute(() -> {
			DocumentSaveResult result = null;
			try {
				result = replaceDocumentNow(itemId, fileName, content,
						usablePassword, usableCurrent);
			} finally {
				wipe(content, password);
				wipe(null, currentPassword);
				reportDocumentSave(request, result != null ? result
						: documentSave(DocumentSaveResult.Outcome.FAILED,
								R.string.vault_msg_update_document_failed,
								null));
				isLoading.postValue(false);
			}
		});
	}

	private DocumentSaveResult replaceDocumentNow(String itemId,
			String fileName, byte[] content, @Nullable char[] password,
			@Nullable char[] currentPassword) {
		VaultItem stored;
		try {
			boolean isProtected = vaultManager.itemHasExtraPassword(itemId);
			if (isProtected && currentPassword == null) {
				return documentSave(
						DocumentSaveResult.Outcome.PASSWORD_REQUIRED,
						R.string.vault_doc_password_needed_to_save, null);
			}
			if (isProtected && !opensDocument(itemId, currentPassword)) {
				return documentSave(
						DocumentSaveResult.Outcome.WRONG_PASSWORD,
						R.string.vault_incorrect_password, null);
			}
			stored = vaultManager.addMediaItemWithPassword(
					VaultItem.ItemType.DOCUMENT, fileName, content,
					"text/plain", password);
		} catch (SecurityException e) {
			return documentSave(DocumentSaveResult.Outcome.FAILED,
					R.string.vault_locked, null);
		} catch (Exception e) {
			return documentSave(DocumentSaveResult.Outcome.FAILED,
					R.string.vault_msg_update_document_failed, null);
		}
		replacedDocuments.put(itemId, stored.id);
		boolean removed = removeEarlierVersion(itemId);
		readVaultItems();
		return removed
				? documentSave(DocumentSaveResult.Outcome.SAVED,
						R.string.vault_msg_document_updated, stored.id)
				: documentSave(
						DocumentSaveResult.Outcome.SAVED_EARLIER_VERSION_KEPT,
						R.string.vault_msg_saved_earlier_version_kept,
						stored.id);
	}

	private boolean opensDocument(String itemId, char[] password)
			throws Exception {
		char[] attempt = password.clone();
		byte[] opened = null;
		try {
			opened = vaultManager.getItemContentWithPassword(itemId, attempt);
			return true;
		} catch (SecurityException e) {
			if (!vaultManager.isUnlocked()) throw e;
			return false;
		} finally {
			wipe(opened, attempt);
		}
	}

	private boolean removeEarlierVersion(String itemId) {
		for (int attempt = 0; attempt < EARLIER_VERSION_REMOVAL_ATTEMPTS;
				attempt++) {
			try {
				vaultManager.deleteItem(itemId);
				return true;
			} catch (Exception ignored) {
			}
		}
		return false;
	}

	@StringRes
	private int documentRefusal(@Nullable String fileName,
			@Nullable byte[] content) {
		if (!vaultManager.isUnlocked()) {
			return R.string.vault_msg_unlock_first;
		}
		if (fileName == null || fileName.trim().isEmpty()) {
			return R.string.vault_msg_file_name_empty;
		}
		if (content == null || content.length == 0) {
			return R.string.vault_msg_file_empty;
		}
		return 0;
	}

	private DocumentSaveResult documentSave(
			DocumentSaveResult.Outcome outcome, @StringRes int message,
			@Nullable String itemId) {
		return new DocumentSaveResult(outcome, text(message), itemId);
	}

	private void reportDocumentSave(long fromEditor,
			DocumentSaveResult result) {
		if (result.outcome == DocumentSaveResult.Outcome.SAVED) {
			successMessage.postValue(result.message);
		} else {
			errorMessage.postValue(result.message);
		}
		if (fromEditor != NOT_FROM_THE_EDITOR) {
			documentSaves.finished(fromEditor, result);
			documentSaveResult.postValue(new Event<>(result));
		}
	}

	private static void wipe(@Nullable byte[] content,
			@Nullable char[] password) {
		if (content != null) Arrays.fill(content, (byte) 0);
		if (password != null) Arrays.fill(password, '\0');
	}

	public void savePassword(String title, String username, String password,
			String url, String notes) {
		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		if (title.trim().isEmpty()) {
			errorMessage.postValue(text(R.string.vault_error_title_empty));
			return;
		}

		isLoading.postValue(true);
		dbExecutor.execute(() -> {
			try {
				byte[] content = PasswordEntryCodec.encode(title, username,
						password, url, notes);

				VaultItem item = vaultManager.addItem(VaultItem.ItemType.PASSWORD, title, content);

				loadVaultItems();
				isLoading.postValue(false);
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_save_password_failed));
				isLoading.postValue(false);
			}
		});
	}

	private final Object keePassLock = new Object();
	@Nullable
	private byte[] keePassDatabase;
	@Nullable
	private byte[] keePassKeyFile;
	private final MutableLiveData<String> keePassDatabaseName =
			new MutableLiveData<>(null);
	private final MutableLiveData<String> keePassKeyFileName =
			new MutableLiveData<>(null);

	public LiveData<String> getKeePassDatabaseName() {
		return keePassDatabaseName;
	}

	public LiveData<String> getKeePassKeyFileName() {
		return keePassKeyFileName;
	}

	public void readKeePassFile(android.net.Uri uri, boolean keyFile) {
		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			long locks = vaultLocks.get();
			try {
				int cap = keyFile ? KdbxReader.MAX_KEY_FILE_BYTES
						: KdbxReader.MAX_FILE_BYTES;
				android.content.ContentResolver resolver =
						getApplication().getContentResolver();
				long declared = -1;
				String name = "";
				try (android.database.Cursor c = resolver.query(uri,
						new String[] {android.provider.OpenableColumns.SIZE,
								android.provider.OpenableColumns.DISPLAY_NAME},
						null, null, null)) {
					if (c != null && c.moveToFirst()) {
						if (!c.isNull(0)) declared = c.getLong(0);
						if (!c.isNull(1)) name = c.getString(1);
					}
				} catch (RuntimeException ignored) {
				}
				if (name.isEmpty()) {
					String segment = uri.getLastPathSegment();
					name = segment == null ? "" : segment;
				}
				name = name.replace('\n', ' ').trim();
				byte[] content;
				java.io.InputStream in = resolver.openInputStream(uri);
				if (in == null) throw new java.io.IOException("not readable");
				try (java.io.InputStream source = in) {
					content = KdbxReader.readLimited(source, declared, cap);
				}
				boolean unlocked = vaultManager.isUnlocked();
				synchronized (keePassLock) {
					if (!unlocked || vaultLocks.get() != locks) {
						Arrays.fill(content, (byte) 0);
						wipeKeePassPending();
						return;
					}
					if (keyFile) {
						if (keePassDatabase == null) {
							Arrays.fill(content, (byte) 0);
							return;
						}
						if (keePassKeyFile != null) {
							Arrays.fill(keePassKeyFile, (byte) 0);
						}
						keePassKeyFile = content;
						keePassKeyFileName.postValue(name);
					} else {
						wipeKeePassPending();
						keePassDatabase = content;
						keePassDatabaseName.postValue(name);
					}
				}
			} catch (KdbxException e) {
				errorMessage.postValue(text(keePassErrorText(e.reason)));
			} catch (Exception | OutOfMemoryError e) {
				errorMessage.postValue(text(R.string.vault_keepass_read_failed));
			} finally {
				isLoading.postValue(false);
			}
		});
	}

	public void cancelKeePassImport() {
		synchronized (keePassLock) {
			wipeKeePassPending();
		}
		keePassDatabaseName.postValue(null);
		keePassKeyFileName.postValue(null);
	}

	private void wipeKeePassPending() {
		if (keePassDatabase != null) Arrays.fill(keePassDatabase, (byte) 0);
		if (keePassKeyFile != null) Arrays.fill(keePassKeyFile, (byte) 0);
		keePassDatabase = null;
		keePassKeyFile = null;
	}

	public boolean hasKeePassKeyFile() {
		synchronized (keePassLock) {
			return keePassKeyFile != null;
		}
	}

	public void importKeePass(char[] password) {
		byte[] file;
		byte[] keyFile;
		synchronized (keePassLock) {
			file = keePassDatabase;
			keyFile = keePassKeyFile;
			keePassDatabase = null;
			keePassKeyFile = null;
		}
		keePassDatabaseName.postValue(null);
		keePassKeyFileName.postValue(null);
		if (file == null) {
			Arrays.fill(password, '\0');
			if (keyFile != null) Arrays.fill(keyFile, (byte) 0);
			return;
		}
		importKeePass(file, password, keyFile);
	}

	void importKeePass(byte[] file, @Nullable char[] password,
			@Nullable byte[] keyFile) {
		if (!vaultManager.isUnlocked()) {
			wipeKeePassInput(file, password, keyFile);
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);
		CRYPTO_EXECUTOR.execute(() -> {
			KeePassImport.Result result;
			try {
				KdbxReader.Document document =
						KdbxReader.read(file, password, keyFile);
				result = KeePassImport.map(document, new KeePassImport.Labels(
						text(R.string.vault_keepass_untitled),
						text(R.string.vault_keepass_folder)));
			} catch (KdbxException e) {
				errorMessage.postValue(text(keePassErrorText(e.reason)));
				isLoading.postValue(false);
				return;
			} catch (RuntimeException e) {
				errorMessage.postValue(text(R.string.vault_keepass_open_failed));
				isLoading.postValue(false);
				return;
			} finally {
				wipeKeePassInput(file, password, keyFile);
			}
			dbExecutor.execute(() -> storeKeePassImport(result));
		});
	}

	private void storeKeePassImport(KeePassImport.Result result) {
		int imported = 0;
		int total = result.passwords.size();
		try {
			for (KeePassImport.Password entry : result.passwords) {
				byte[] content = PasswordEntryCodec.encode(entry.title,
						entry.username, entry.password, entry.url, entry.notes);
				try {
					vaultManager.addItem(VaultItem.ItemType.PASSWORD,
							entry.title, content);
				} finally {
					Arrays.fill(content, (byte) 0);
				}
				imported++;
				progressPercent.postValue((int) (100L * imported / total));
			}
			successMessage.postValue(result.skipped > 0
					? getApplication().getString(
							R.string.vault_keepass_imported_skipped, imported,
							result.skipped)
					: getApplication().getString(
							R.string.vault_keepass_imported, imported));
		} catch (Exception e) {
			errorMessage.postValue(getApplication().getString(
					R.string.vault_keepass_imported_partial, imported, total));
		} finally {
			if (imported > 0) loadVaultItems();
			progressPercent.postValue(0);
			isLoading.postValue(false);
		}
	}

	@StringRes
	static int keePassErrorText(KdbxException.Reason reason) {
		switch (reason) {
			case UNSUPPORTED:
				return R.string.vault_keepass_unsupported;
			case TOO_LARGE:
				return R.string.vault_keepass_too_large;
			default:
				return R.string.vault_keepass_open_failed;
		}
	}

	private static void wipeKeePassInput(byte[] file, @Nullable char[] password,
			@Nullable byte[] keyFile) {
		Arrays.fill(file, (byte) 0);
		if (password != null) Arrays.fill(password, '\0');
		if (keyFile != null) Arrays.fill(keyFile, (byte) 0);
	}

	public void getPassword(String itemId, PasswordCallback callback) {
		if (!vaultManager.isUnlocked()) {
			new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
				callback.onError(text(R.string.vault_msg_unlock_first));
			});
			return;
		}
		dbExecutor.execute(() -> {
			try {
				byte[] content = vaultManager.getItemContent(itemId);
				String json = new String(content, StandardCharsets.UTF_8);

				PasswordEntry entry = PasswordEntryCodec.decode(json);

				Arrays.fill(content, (byte) 0);

				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onPasswordRetrieved(entry);
				});
			} catch (Exception e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_msg_retrieve_password_failed));
				});
			}
		});
	}

	public interface PasswordCallback {
		void onPasswordRetrieved(PasswordEntry entry);
		void onError(String error);
	}

	public LiveData<Event<NoteSaveResult>> getNoteSaveResult() {
		return noteSaveResult;
	}

	public interface UnsavedNoteReceiver {
		void putBack(char[] title, char[] content, boolean passwordProtected);
	}

	private static final class UnsavedNote {

		final char[] title;
		final char[] content;
		final boolean passwordProtected;

		UnsavedNote(String title, String content,
				boolean passwordProtected) {
			this.title = title.toCharArray();
			this.content = content.toCharArray();
			this.passwordProtected = passwordProtected;
		}

		void wipe() {
			Arrays.fill(title, '\0');
			Arrays.fill(content, '\0');
		}
	}

	public boolean isNoteSaveRunning(long request) {
		return noteSaves.isRunning(request);
	}

	public boolean isNoteSavePending(long request) {
		return noteSaves.isPending(request);
	}

	public long newNoteSaveRequest() {
		return noteSaves.newRequest();
	}

	@Nullable
	public NoteSaveResult takeNoteSaveResult(long request,
			UnsavedNoteReceiver unsaved) {
		NoteSaveResult result = noteSaves.take(request);
		if (result == null) {
			return null;
		}
		UnsavedNote kept;
		synchronized (unsavedNotes) {
			kept = unsavedNotes.remove(request);
		}
		if (kept != null) {
			try {
				if (!result.isStored()) {
					unsaved.putBack(kept.title, kept.content,
							kept.passwordProtected);
				}
			} finally {
				kept.wipe();
			}
		}
		return result;
	}

	private void startNoteSave(long request, String title, String content,
			boolean passwordProtected) {
		noteSaves.started(request);
		UnsavedNote kept = new UnsavedNote(title, content, passwordProtected);
		UnsavedNote earlier;
		synchronized (unsavedNotes) {
			earlier = unsavedNotes.put(request, kept);
		}
		if (earlier != null) {
			earlier.wipe();
		}
	}

	private void wipeUnsavedNote(long request) {
		UnsavedNote kept;
		synchronized (unsavedNotes) {
			kept = unsavedNotes.remove(request);
		}
		if (kept != null) {
			kept.wipe();
		}
	}

	private void wipeUnsavedNotesWithoutASave() {
		synchronized (unsavedNotes) {
			java.util.Iterator<Map.Entry<Long, UnsavedNote>> kept =
					unsavedNotes.entrySet().iterator();
			while (kept.hasNext()) {
				Map.Entry<Long, UnsavedNote> next = kept.next();
				if (!noteSaves.isPending(next.getKey())) {
					next.getValue().wipe();
					kept.remove();
				}
			}
		}
	}

	private void wipeUnsavedNotes() {
		synchronized (unsavedNotes) {
			for (UnsavedNote kept : unsavedNotes.values()) {
				kept.wipe();
			}
			unsavedNotes.clear();
		}
	}

	public void saveNote(long request, String title, String content,
			@Nullable String existingId) {
		startNoteSave(request, title, content, false);
		String plainTitle = ProtectedNoteCodec.plainTitle(title);
		int refusal = !vaultManager.isUnlocked()
				? R.string.vault_msg_unlock_first
				: plainTitle.trim().isEmpty()
				? R.string.vault_msg_note_title_empty : 0;
		if (refusal != 0) {
			reportNoteSave(noteSave(request,
					NoteSaveResult.Outcome.FAILED, refusal));
			return;
		}

		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			byte[] contentBytes = null;
			NoteSaveResult result = null;
			try {
				contentBytes = content.getBytes(
						java.nio.charset.StandardCharsets.UTF_8);
				result = storeNoteNow(request, plainTitle, contentBytes,
						existingId);
			} catch (OutOfMemoryError e) {
				result = null;
			} finally {
				if (contentBytes != null) Arrays.fill(contentBytes, (byte) 0);
				reportNoteSave(result != null ? result
						: noteSave(request, NoteSaveResult.Outcome.FAILED,
								R.string.vault_msg_save_note_failed));
				isLoading.postValue(false);
			}
		});
	}

	private NoteSaveResult storeNoteNow(long request, String title,
			byte[] content, @Nullable String earlierVersionId) {
		try {
			vaultManager.addItem(VaultItem.ItemType.NOTE, title, content);
		} catch (SecurityException e) {
			return noteSave(request, NoteSaveResult.Outcome.FAILED,
					R.string.vault_msg_security_error);
		} catch (IOException e) {
			return noteSave(request, NoteSaveResult.Outcome.FAILED,
					R.string.vault_msg_storage_error);
		} catch (Exception e) {
			return noteSave(request, NoteSaveResult.Outcome.FAILED,
					R.string.vault_msg_save_note_failed);
		}
		return noteStored(request, earlierVersionId);
	}

	public void saveNoteWithPassword(long request, String title,
			String content, char[] password,
			@Nullable String existingNoteId) {
		char[] ownPassword = takeOver(password);
		startNoteSave(request, title, content, true);
		if (!vaultManager.isUnlocked()) {
			Arrays.fill(ownPassword, '\0');
			reportNoteSave(noteSave(request, NoteSaveResult.Outcome.FAILED,
					R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			NoteSaveResult result = null;
			try {
				result = storeProtectedNoteNow(request, title, content,
						ownPassword, existingNoteId);
			} catch (OutOfMemoryError e) {
				result = null;
			} finally {
				Arrays.fill(ownPassword, '\0');
				reportNoteSave(result != null ? result
						: noteSave(request, NoteSaveResult.Outcome.FAILED,
								R.string.vault_msg_save_note_failed));
				isLoading.postValue(false);
			}
		});
	}

	private NoteSaveResult storeProtectedNoteNow(long request, String title,
			String content, char[] password,
			@Nullable String earlierVersionId) {
		try {
			if (earlierVersionId != null
					&& !opensEarlierNote(earlierVersionId, password)) {
				return noteSave(request,
						NoteSaveResult.Outcome.WRONG_PASSWORD,
						R.string.vault_incorrect_password);
			}
			byte[] combined = ProtectedNoteCodec.seal(content, password);

			String protectedTitle = ProtectedNoteCodec.TITLE_PREFIX
					+ ProtectedNoteCodec.plainTitle(title);
			vaultManager.addItem(VaultItem.ItemType.NOTE, protectedTitle, combined);
		} catch (Exception e) {
			return noteSave(request, NoteSaveResult.Outcome.FAILED,
					R.string.vault_msg_save_note_failed);
		}
		return noteStored(request, earlierVersionId);
	}

	private boolean opensEarlierNote(String noteId, char[] password)
			throws Exception {
		VaultItem earlier = null;
		for (VaultItem item : vaultManager.listItems()) {
			if (item.id.equals(noteId)) {
				earlier = item;
				break;
			}
		}
		if (earlier == null || !earlier.name.startsWith(
				ProtectedNoteCodec.TITLE_PREFIX)) {
			return true;
		}
		byte[] stored = vaultManager.getItemContent(noteId);
		char[] attempt = password.clone();
		byte[] opened = null;
		try {
			if (!ProtectedNoteCodec.couldBeSealed(stored)) return true;
			opened = ProtectedNoteCodec.open(stored, attempt);
			return opened != null;
		} finally {
			wipe(stored, attempt);
			wipe(opened, null);
		}
	}

	private NoteSaveResult noteStored(long request,
			@Nullable String earlierVersionId) {
		boolean replaced = earlierVersionId == null
				|| removeEarlierVersion(earlierVersionId);
		readVaultItems();
		return replaced
				? noteSave(request, NoteSaveResult.Outcome.SAVED,
						R.string.vault_msg_saved)
				: noteSave(request,
						NoteSaveResult.Outcome.SAVED_EARLIER_VERSION_KEPT,
						R.string.vault_msg_saved_earlier_version_kept);
	}

	private NoteSaveResult noteSave(long request,
			NoteSaveResult.Outcome outcome, @StringRes int message) {
		return new NoteSaveResult(request, outcome, text(message));
	}

	private void reportNoteSave(NoteSaveResult result) {
		if (result.outcome == NoteSaveResult.Outcome.SAVED) {
			successMessage.postValue(result.message);
		} else {
			errorMessage.postValue(result.message);
		}
		if (result.isStored()) {
			wipeUnsavedNote(result.request);
		}
		noteSaves.finished(result.request, result);
		wipeUnsavedNotesWithoutASave();
		noteSaveResult.postValue(new Event<>(result));
	}

	private static char[] takeOver(char[] handedOver) {
		char[] own = handedOver.clone();
		Arrays.fill(handedOver, '\0');
		return own;
	}

	public LiveData<String> loadNoteContent(String noteId) {
		MutableLiveData<String> content = new MutableLiveData<>();

		if (!vaultManager.isUnlocked()) {
			content.postValue("__RETRY__");
			return content;
		}

		dbExecutor.execute(() -> {
			try {
				if (!vaultManager.isUnlocked()) {
					content.postValue("__RETRY__");
					return;
				}

				List<VaultItem> items = vaultManager.listItems();

				VaultItem targetItem = null;
				for (VaultItem item : items) {
					if (item.id.equals(noteId)) {
						targetItem = item;
						break;
					}
				}

				if (targetItem == null) {
					content.postValue(null);
					errorMessage.postValue(text(R.string.vault_msg_note_not_found));
					return;
				}

				byte[] contentBytes = vaultManager.getItemContent(noteId);
				try {
					if (targetItem.name.startsWith(
							ProtectedNoteCodec.TITLE_PREFIX)
							&& ProtectedNoteCodec.couldBeSealed(
									contentBytes)) {
						content.postValue("__PASSWORD_REQUIRED__");
					} else {
						String noteContent = new String(contentBytes, java.nio.charset.StandardCharsets.UTF_8);
						content.postValue(noteContent);
					}
				} finally {
					Arrays.fill(contentBytes, (byte) 0);
				}

			} catch (SecurityException e) {
				content.postValue("__RETRY__");
			} catch (IOException e) {
				content.postValue(null);
				errorMessage.postValue(text(R.string.vault_msg_storage_error));
			} catch (Exception e) {
				content.postValue(null);
				errorMessage.postValue(text(R.string.vault_msg_load_note_failed));
			}
		});

		return content;
	}

	public LiveData<String> loadPasswordProtectedNote(String noteId, char[] password) {
		MutableLiveData<String> content = new MutableLiveData<>();

		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			java.util.Arrays.fill(password, '\0');
			return content;
		}

		dbExecutor.execute(() -> {
			char[] passwordChars = password;
			try {
				byte[] encryptedData = vaultManager.getItemContent(noteId);

				byte[] decryptedContent =
						ProtectedNoteCodec.open(encryptedData, passwordChars);
				if (decryptedContent == null) {
					Arrays.fill(encryptedData, (byte) 0);
					content.postValue(null);
					return;
				}
				String noteContent = new String(decryptedContent, java.nio.charset.StandardCharsets.UTF_8);
				content.postValue(noteContent);

				Arrays.fill(encryptedData, (byte) 0);
				Arrays.fill(decryptedContent, (byte) 0);
			} catch (SecurityException e) {
				content.postValue(null);
				errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			} catch (Exception e) {
				content.postValue(null);
				errorMessage.postValue(text(R.string.vault_msg_decrypt_note_failed));
			} finally {
				Arrays.fill(passwordChars, '\0');
			}
		});

		return content;
	}

	public void addMediaToVault(VaultItem.ItemType type, String name, byte[] content, String mimeType) {
		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			try {
				vaultManager.addMediaItem(type, name, content, mimeType);
				successMessage.postValue(text(R.string.vault_msg_added));
				loadVaultItems();
			} catch (SecurityException e) {
				errorMessage.postValue(text(R.string.vault_msg_security_error));
			} catch (com.professor.zerion.android.attachment
					.MediaRefusedException e) {
				errorMessage.postValue(text(e.isTooLarge()
						? R.string.vault_msg_too_large_to_clean
						: R.string.vault_msg_cannot_clean));
			} catch (IOException e) {
				errorMessage.postValue(text(R.string.vault_msg_storage_error));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_add_failed));
			} finally {
				isLoading.postValue(false);
			}
		});
	}

	public void deleteItem(String itemId) {
		if (!vaultManager.isUnlocked()) {
			errorMessage.postValue(text(R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			try {
				vaultManager.deleteItem(itemId);
				loadVaultItems();
				successMessage.postValue(text(R.string.vault_msg_item_deleted));
			} catch (SecurityException e) {
				errorMessage.postValue(text(R.string.vault_locked));
			} catch (IOException e) {
				errorMessage.postValue(text(R.string.vault_msg_storage_error));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_delete_failed));
			} finally {
				isLoading.postValue(false);
			}
		});
	}

	public void getMediaContent(String itemId, MediaContentCallback callback) {
		if (!vaultManager.isUnlocked()) {
			new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
				callback.onError(text(R.string.vault_msg_unlock_first));
			});
			return;
		}
		dbExecutor.execute(() -> {
			try {
				byte[] content = vaultManager.getItemContent(itemId);

				if (content == null || content.length == 0) {
					new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
						callback.onError(text(R.string.vault_msg_file_empty));
					});
					return;
				}

				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onContentRetrieved(content);
				});
			} catch (SecurityException e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_locked));
				});
			} catch (Exception e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_msg_load_content_failed));
				});
			}
		});
	}

	public interface MediaContentCallback {
		void onContentRetrieved(byte[] content);
		void onError(String error);
	}

	public void getThumbnail(String itemId, ThumbnailCallback callback) {
		if (!vaultManager.isUnlocked()) {
			new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
				callback.onError(text(R.string.vault_msg_unlock_first));
			});
			return;
		}
		long generation = vaultManager.getLockGeneration();
		dbExecutor.execute(() -> {
			try {
				byte[] thumbnail = vaultManager.getThumbnail(itemId);

				if (thumbnail == null && smallEnoughForAThumbnail(itemId)) {
					thumbnail = vaultManager.getItemContent(itemId);
				}

				if (thumbnail != null && !stillUnlocked(generation)) {
					java.util.Arrays.fill(thumbnail, (byte) 0);
					throw new SecurityException(VaultManager.UNLOCK_FIRST);
				}

				if (thumbnail == null || thumbnail.length == 0) {
					new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
						callback.onError(text(R.string.vault_msg_load_thumbnail_failed));
					});
					return;
				}

				byte[] finalThumbnail = thumbnail;
				THUMB_DECODE_EXECUTOR.execute(() -> {
					if (!stillUnlocked(generation)) {
						java.util.Arrays.fill(finalThumbnail, (byte) 0);
						return;
					}
					callback.onThumbnailRetrieved(finalThumbnail);
				});
			} catch (SecurityException e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_locked));
				});
			} catch (Exception | OutOfMemoryError e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_msg_load_thumbnail_failed));
				});
			}
		});
	}

	static final long MAX_THUMBNAIL_SOURCE_BYTES = 64L * 1024 * 1024;
	private volatile long thumbnailSourceLimit = MAX_THUMBNAIL_SOURCE_BYTES;

	private boolean smallEnoughForAThumbnail(String itemId) throws Exception {
		for (VaultItem item : vaultManager.listItems()) {
			if (item.id.equals(itemId)) {
				return item.size >= 0 && item.size <= thumbnailSourceLimit;
			}
		}
		return false;
	}

	boolean stillUnlocked(long generation) {
		return vaultManager.isUnlocked()
				&& vaultManager.getLockGeneration() == generation;
	}

	public boolean isVaultUnlocked() {
		return vaultManager.isUnlocked();
	}

	public interface ThumbnailCallback {
		void onThumbnailRetrieved(byte[] thumbnail);
		void onError(String error);
	}

	public interface DocumentCallback {
		void onLoaded(byte[] content, String mimeType);

		void onError(String error);
	}

	public void loadDocumentSecure(String itemId, DocumentCallback callback) {
		if (!vaultManager.isUnlocked()) {
			new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
				callback.onError(text(R.string.vault_msg_unlock_first));
			});
			return;
		}

		dbExecutor.execute(() -> {
			try {
				byte[] content = vaultManager.loadDocumentContentSecure(itemId);

				if (content == null || content.length == 0) {
					new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
						callback.onError(text(R.string.vault_msg_document_empty));
					});
					return;
				}

				VaultItem item = null;
				for (VaultItem vaultItem : vaultManager.listItems()) {
					if (vaultItem.id.equals(itemId)) {
						item = vaultItem;
						break;
					}
				}

				String filename = item != null ? item.name : "";
				com.professor.zerion.android.vault.utils.MimeUtils.MimeType mimeType =
						com.professor.zerion.android.vault.utils.MimeUtils.detectMimeType(content, filename);

				byte[] finalContent = content;
				String finalMimeType = mimeType.mimeType;
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onLoaded(finalContent, finalMimeType);
				});

			} catch (SecurityException e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_locked));
				});
			} catch (Exception e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_msg_load_document_failed));
				});
			}
		});
	}

	public void loadDocumentWithPassword(String itemId, @Nullable char[] extraPassword,
			DocumentCallback callback) {
		if (!vaultManager.isUnlocked()) {
			new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
				callback.onError(text(R.string.vault_msg_unlock_first));
			});
			return;
		}

		dbExecutor.execute(() -> {
			try {
				byte[] content = vaultManager.getItemContentWithPassword(itemId, extraPassword);

				if (content == null || content.length == 0) {
					new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
						callback.onError(text(R.string.vault_msg_document_empty));
					});
					return;
				}

				VaultItem item = null;
				for (VaultItem vaultItem : vaultManager.listItems()) {
					if (vaultItem.id.equals(itemId)) {
						item = vaultItem;
						break;
					}
				}

				String filename = item != null ? item.name : "";
				com.professor.zerion.android.vault.utils.MimeUtils.MimeType mimeType =
						com.professor.zerion.android.vault.utils.MimeUtils.detectMimeType(content, filename);

				byte[] finalContent = content;
				String finalMimeType = mimeType.mimeType;
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onLoaded(finalContent, finalMimeType);
				});

			} catch (SecurityException e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_incorrect_password));
				});
			} catch (Exception e) {
				new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
					callback.onError(text(R.string.vault_msg_decrypt_failed));
				});
			} finally {
				if (extraPassword != null) {
					Arrays.fill(extraPassword, '\0');
				}
			}
		});
	}

	public void checkAutoLock() {
		vaultManager.checkAutoLock();
	}

	public void lockIfUnlocked() {
		discardUnlockConfirmation();
		if (vaultManager.isUnlocked() || vaultManager.isUnlockInProgress()) {
			lockVault();
		} else {
			resetWalletSections();
		}
	}

	private String masterPasswordRefusal(Throwable e,
			@androidx.annotation.StringRes int otherwise) {
		if (e instanceof com.professor.zerion.android.vault.crypto.Argon2
				.NativeRequiredException) {
			return text(R.string.vault_msg_unlock_needs_native);
		}
		if (!(e instanceof SecurityException)) return text(otherwise);
		String m = e.getMessage();
		if (m != null && m.startsWith(VaultManager.TOO_MANY_ATTEMPTS)) {
			return text(R.string.vault_msg_too_many_attempts);
		}
		if (VaultManager.UNLOCK_FIRST.equals(m)) {
			return text(R.string.vault_msg_unlock_first);
		}
		return text(R.string.vault_incorrect_password);
	}

	public interface MasterPasswordCallback {
		void onConfirmed(VaultManager.MasterConfirmation confirmation);
		void onRefused(String message);
	}

	public void confirmMasterPassword(char[] masterPassword,
			MasterPasswordCallback callback) {
		if (!vaultManager.isUnlocked()) {
			Arrays.fill(masterPassword, '\0');
			callback.onRefused(text(R.string.vault_msg_unlock_first));
			return;
		}
		isLoading.postValue(true);
		try {
			dbExecutor.execute(() -> {
				try {
					VaultManager.MasterConfirmation confirmed =
							vaultManager.confirmMasterPassword(masterPassword);
					if (confirmed == null) {
						callback.onRefused(
								text(R.string.vault_incorrect_password));
					} else {
						callback.onConfirmed(confirmed);
					}
				} catch (Exception e) {
					callback.onRefused(masterPasswordRefusal(e,
							R.string.vault_settings_export_failed));
				} finally {
					Arrays.fill(masterPassword, '\0');
					isLoading.postValue(false);
				}
			});
		} catch (java.util.concurrent.RejectedExecutionException e) {
			Arrays.fill(masterPassword, '\0');
			isLoading.postValue(false);
			callback.onRefused(text(R.string.vault_settings_export_failed));
		}
	}

	public void discardMasterConfirmation(
			@Nullable VaultManager.MasterConfirmation confirmation) {
		vaultManager.discard(confirmation);
	}

	public void wipeVault(char[] masterPassword) {
		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			try {
				try {
					vaultManager.requireMasterPassword(masterPassword);
				} catch (Exception e) {
					errorMessage.postValue(masterPasswordRefusal(e,
							R.string.vault_msg_wipe_failed));
					return;
				} finally {
					Arrays.fill(masterPassword, '\0');
				}
				WalletFileWiper wiper =
						walletFiles == null ? null : walletFiles.get();
				if (wiper != null && !wiper.wipeAllWalletFiles()) {
					errorMessage.postValue(
							text(R.string.vault_msg_wipe_failed));
					return;
				}
				vaultManager.wipeVault();
				vaultState.postValue(VaultState.NOT_CREATED);
				clearSensitiveMemory();
				successMessage.postValue(text(R.string.vault_msg_wiped));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_wipe_failed));
			} finally {
				isLoading.postValue(false);
			}
		});
	}

	public void changePassword(char[] currentPassword, char[] newPassword) {
		char[] ownCurrent = currentPassword.clone();
		char[] ownNew = newPassword.clone();
		Arrays.fill(currentPassword, '\0');
		Arrays.fill(newPassword, '\0');
		int refusal = !vaultManager.vaultExists()
				? R.string.vault_msg_no_vault
				: !vaultManager.isUnlocked()
				? R.string.vault_msg_unlock_first
				: !VaultManager.acceptsNewPassword(ownNew)
				? R.string.vault_password_rule : 0;
		if (refusal != 0) {
			Arrays.fill(ownCurrent, '\0');
			Arrays.fill(ownNew, '\0');
			errorMessage.postValue(text(refusal));
			return;
		}
		isLoading.postValue(true);

		dbExecutor.execute(() -> {
			try {
				vaultManager.changePassword(ownCurrent, ownNew);
				successMessage.postValue(text(R.string.vault_settings_password_changed));
			} catch (SecurityException e) {
				String m = e.getMessage();
				errorMessage.postValue(m != null
						&& m.startsWith(VaultManager.TOO_MANY_ATTEMPTS)
						? text(R.string.vault_msg_too_many_attempts)
						: VaultManager.UNLOCK_FIRST.equals(m)
						? text(R.string.vault_msg_unlock_first)
						: text(R.string.vault_msg_invalid_current_password));
			} catch (IllegalArgumentException e) {
				errorMessage.postValue(text(NewPassword.refuses(e)
						? R.string.vault_password_rule
						: R.string.vault_msg_change_password_failed));
			} catch (Exception e) {
				errorMessage.postValue(text(R.string.vault_msg_change_password_failed));
			} finally {
				Arrays.fill(ownCurrent, '\0');
				Arrays.fill(ownNew, '\0');
				isLoading.postValue(false);
			}
		});
	}

	public void exportVault(
			@Nullable VaultManager.MasterConfirmation confirmation,
			char[] exportPassword, ExportCallback callback) {
		if (!vaultManager.isUnlocked()) {
			Arrays.fill(exportPassword, '\0');
			vaultManager.discard(confirmation);
			callback.onExportError(text(R.string.vault_msg_unlock_first));
			return;
		}
		if (!VaultManager.acceptsNewPassword(exportPassword)) {
			Arrays.fill(exportPassword, '\0');
			vaultManager.discard(confirmation);
			callback.onExportError(text(R.string.vault_password_rule));
			return;
		}
		dbExecutor.execute(() -> {
			try {
				byte[] exportData = vaultManager.exportVault(confirmation,
						exportPassword);
				callback.onExportSuccess(exportData);
			} catch (IllegalArgumentException e) {
				callback.onExportError(text(NewPassword.refuses(e)
						? R.string.vault_password_rule
						: R.string.vault_document_export_generic_failed));
			} catch (VaultManager.ExportTooLargeException e) {
				String entry = exportEntryLabel(e.entryName);
				if (entry == null) {
					callback.onExportError(
							text(R.string.imp13_export_too_large));
				} else {
					callback.onExportEntryTooLarge(getApplication().getString(
							R.string.imp13_export_entry_too_large, entry));
				}
			} catch (OutOfMemoryError e) {
				callback.onExportError(text(R.string.imp13_export_too_large));
			} catch (Exception e) {
				callback.onExportError(text(R.string.vault_document_export_generic_failed));
			} finally {
				Arrays.fill(exportPassword, '\0');
			}
		});
	}

	static final int MAX_EXPORT_ENTRY_LABEL = 40;

	@Nullable
	static String exportEntryLabel(@Nullable String name) {
		if (name == null) return null;
		String clean = com.professor.zerion.android.util.DisplayNames.clean(
				com.professor.zerion.android.vault.util.NotePreview
						.title(name)).trim();
		if (clean.isEmpty()) return null;
		if (clean.codePointCount(0, clean.length())
				<= MAX_EXPORT_ENTRY_LABEL) {
			return clean;
		}
		return clean.substring(0, clean.offsetByCodePoints(0,
				MAX_EXPORT_ENTRY_LABEL)).trim() + '\u2026';
	}

	public interface ExportCallback {
		void onExportSuccess(byte[] data);
		void onExportError(String error);

		default void onExportEntryTooLarge(String message) {
			onExportError(message);
		}
	}

	public static final class ImportState {

		public enum Phase {
			IDLE, READING, FILE_READY, IMPORTING, DONE, FAILED
		}

		public final Phase phase;
		public final int added;
		public final int alreadyPresent;
		public final int walletItemsSkipped;
		@StringRes
		public final int failure;

		private ImportState(Phase phase, int added, int alreadyPresent,
				int walletItemsSkipped, @StringRes int failure) {
			this.phase = phase;
			this.added = added;
			this.alreadyPresent = alreadyPresent;
			this.walletItemsSkipped = walletItemsSkipped;
			this.failure = failure;
		}

		static ImportState in(Phase phase) {
			return new ImportState(phase, 0, 0, 0, 0);
		}

		static ImportState done(int added, int alreadyPresent,
				int walletItemsSkipped) {
			return new ImportState(Phase.DONE, added, alreadyPresent,
					walletItemsSkipped, 0);
		}

		static ImportState failed(@StringRes int failure) {
			return new ImportState(Phase.FAILED, 0, 0, 0, failure);
		}
	}

	private final Object importLock = new Object();
	private ImportState.Phase importPhase = ImportState.Phase.IDLE;
	@Nullable
	private byte[] importFile;
	private int importReads;
	@Nullable
	private java.util.concurrent.atomic.AtomicBoolean importCancel;
	private static final Executor IMPORT_EXECUTOR =
			Executors.newSingleThreadExecutor();
	private volatile Executor importExecutor = IMPORT_EXECUTOR;

	public void runImportsOn(Executor executor) {
		importExecutor = executor;
	}

	private final MutableLiveData<ImportState> importState =
			new MutableLiveData<>(ImportState.in(ImportState.Phase.IDLE));

	public LiveData<ImportState> getImportState() {
		return importState;
	}

	private void moveImportTo(ImportState next) {
		importPhase = next.phase;
		importState.postValue(next);
	}

	public boolean readImportFile(android.net.Uri uri) {
		boolean unlocked = !vaultManager.isLockedNow();
		long locks = vaultLocks.get();
		int read;
		synchronized (importLock) {
			if (importPhase == ImportState.Phase.READING
					|| importPhase == ImportState.Phase.IMPORTING) {
				return false;
			}
			importFile = null;
			if (!unlocked) {
				moveImportTo(ImportState.failed(R.string.imp13_fail_locked));
				return true;
			}
			read = ++importReads;
			moveImportTo(ImportState.in(ImportState.Phase.READING));
		}
		try {
			importExecutor.execute(() -> readImportFileNow(uri, locks, read));
		} catch (java.util.concurrent.RejectedExecutionException e) {
			synchronized (importLock) {
				moveImportTo(ImportState.failed(R.string.imp13_fail_read));
			}
		}
		return true;
	}

	private void readImportFileNow(android.net.Uri uri, long locks,
			int read) {
		byte[] content = null;
		int failure = 0;
		try {
			android.content.ContentResolver resolver =
					getApplication().getContentResolver();
			long declared = -1;
			try (android.database.Cursor c = resolver.query(uri,
					new String[] {android.provider.OpenableColumns.SIZE},
					null, null, null)) {
				if (c != null && c.moveToFirst() && !c.isNull(0)) {
					declared = c.getLong(0);
				}
			} catch (RuntimeException ignored) {
			}
			if (declared > VaultManager.MAX_EXPORT_FILE_BYTES) {
				throw new VaultManager.ImportRefusedException(VaultManager
						.ImportRefusedException.Reason.TOO_LARGE);
			}
			java.io.InputStream in = resolver.openInputStream(uri);
			if (in == null) throw new IOException("not readable");
			try (java.io.InputStream source = in) {
				content = readBackupFile(source, declared,
						VaultManager.MAX_EXPORT_FILE_BYTES);
			}
			VaultManager.requireExportShape(content);
		} catch (VaultManager.ImportRefusedException e) {
			failure = importRefusalText(e.reason);
		} catch (OutOfMemoryError e) {
			failure = R.string.imp13_fail_memory;
		} catch (Exception e) {
			failure = R.string.imp13_fail_read;
		}
		boolean unlocked = vaultManager.isUnlocked();
		synchronized (importLock) {
			if (importPhase != ImportState.Phase.READING
					|| importReads != read) {
				return;
			}
			if (failure == 0 && (!unlocked || vaultLocks.get() != locks)) {
				failure = R.string.imp13_fail_locked;
			}
			if (failure != 0 || content == null) {
				moveImportTo(ImportState.failed(failure != 0 ? failure
						: R.string.imp13_fail_read));
				return;
			}
			importFile = content;
			moveImportTo(ImportState.in(ImportState.Phase.FILE_READY));
		}
	}

	static byte[] readBackupFile(java.io.InputStream in, long declared,
			long cap) throws IOException {
		if (declared > cap) {
			throw new VaultManager.ImportRefusedException(VaultManager
					.ImportRefusedException.Reason.TOO_LARGE);
		}
		int step = 64 * 1024;
		byte[] buffer = new byte[declared > 0 ? (int) declared : step];
		int filled = 0;
		while (true) {
			if (filled == buffer.length) {
				int next = in.read();
				if (next < 0) break;
				if (filled >= cap) {
					throw new VaultManager.ImportRefusedException(VaultManager
							.ImportRefusedException.Reason.TOO_LARGE);
				}
				long grown = Math.min(cap,
						Math.max(2L * buffer.length, (long) step));
				buffer = Arrays.copyOf(buffer, (int) grown);
				buffer[filled++] = (byte) next;
				continue;
			}
			int read = in.read(buffer, filled, buffer.length - filled);
			if (read < 0) break;
			filled += read;
		}
		return filled == buffer.length ? buffer
				: Arrays.copyOf(buffer, filled);
	}

	@StringRes
	static int importRefusalText(
			VaultManager.ImportRefusedException.Reason reason) {
		switch (reason) {
			case NOT_A_BACKUP:
				return R.string.imp13_fail_not_backup;
			case DAMAGED:
				return R.string.imp13_fail_damaged;
			case WRONG_PASSWORD:
				return R.string.imp13_fail_wrong_password;
			case TOO_LARGE:
				return R.string.imp13_fail_too_large;
			case NO_MEMORY:
				return R.string.imp13_fail_memory;
			case LOCKED:
				return R.string.imp13_fail_locked;
			case BUSY:
				return R.string.imp13_fail_busy;
			case STORAGE:
				return R.string.imp13_fail_storage;
			case PARTLY_ADDED:
				return R.string.imp13_fail_partly;
			case CANCELLED:
			default:
				return R.string.imp13_fail_other;
		}
	}

	public boolean importVault(
			@Nullable VaultManager.MasterConfirmation confirmation,
			char[] exportPassword) {
		byte[] file;
		boolean running;
		java.util.concurrent.atomic.AtomicBoolean cancel =
				new java.util.concurrent.atomic.AtomicBoolean();
		synchronized (importLock) {
			running = importPhase == ImportState.Phase.IMPORTING;
			file = importPhase == ImportState.Phase.FILE_READY
					? importFile : null;
			if (file != null) {
				importFile = null;
				importCancel = cancel;
				moveImportTo(ImportState.in(ImportState.Phase.IMPORTING));
			}
		}
		if (file == null) {
			Arrays.fill(exportPassword, '\0');
			if (!running) vaultManager.discard(confirmation);
			return false;
		}
		try {
			importExecutor.execute(() -> importVaultNow(confirmation, file,
					exportPassword, cancel));
		} catch (java.util.concurrent.RejectedExecutionException e) {
			Arrays.fill(exportPassword, '\0');
			vaultManager.discard(confirmation);
			synchronized (importLock) {
				moveImportTo(ImportState.failed(R.string.imp13_fail_other));
			}
		}
		return true;
	}

	private void importVaultNow(
			@Nullable VaultManager.MasterConfirmation confirmation,
			byte[] file, char[] exportPassword,
			java.util.concurrent.atomic.AtomicBoolean cancel) {
		ImportState end;
		try {
			VaultManager.ImportResult result = vaultManager.importVault(
					confirmation, file, exportPassword, cancel::get);
			end = ImportState.done(result.added, result.alreadyPresent,
					result.walletItemsSkipped);
		} catch (VaultManager.ImportRefusedException e) {
			end = e.reason == VaultManager.ImportRefusedException.Reason
					.CANCELLED ? ImportState.in(ImportState.Phase.IDLE)
					: ImportState.failed(importRefusalText(e.reason));
		} catch (SecurityException e) {
			end = ImportState.failed(
					VaultManager.NOT_CONFIRMED.equals(e.getMessage())
							? R.string.imp13_fail_not_confirmed
							: R.string.imp13_fail_locked);
		} catch (OutOfMemoryError e) {
			end = ImportState.failed(R.string.imp13_fail_memory);
		} catch (Exception e) {
			end = ImportState.failed(R.string.imp13_fail_other);
		} finally {
			Arrays.fill(exportPassword, '\0');
		}
		synchronized (importLock) {
			importCancel = null;
			moveImportTo(end);
		}
		if ((end.phase == ImportState.Phase.DONE && end.added > 0)
				|| end.failure == R.string.imp13_fail_partly) {
			loadVaultItems();
		}
	}

	public void cancelImport() {
		synchronized (importLock) {
			if (importPhase == ImportState.Phase.IMPORTING) {
				if (importCancel != null) importCancel.set(true);
				return;
			}
			if (importPhase == ImportState.Phase.IDLE) return;
			importFile = null;
			moveImportTo(ImportState.in(ImportState.Phase.IDLE));
		}
	}

	private void forgetPendingImport() {
		synchronized (importLock) {
			if (importPhase != ImportState.Phase.READING
					&& importPhase != ImportState.Phase.FILE_READY) {
				return;
			}
			importFile = null;
			moveImportTo(ImportState.in(ImportState.Phase.IDLE));
		}
	}

	private final Runnable lockHook = this::onVaultLocked;

	private void onVaultLocked() {
		vaultLocks.incrementAndGet();
		com.professor.zerion.android.vault.wallet.WalletLockHooks
				.invalidateAll();
		discardUnlockConfirmation();
		resetWalletSections();
		if (vaultManager.isLockedNow()) {
			clearSensitiveMemory();
			com.professor.zerion.android.vault.ui.adapters.VaultGalleryAdapter
					.clearThumbnailCache();
			vaultState.postValue(VaultState.LOCKED);
		}
	}

	@Override
	protected void onCleared() {
		com.professor.zerion.android.vault.wallet.WalletLockHooks
				.invalidateAll();
		vaultManager.removeLockListener(lockHook);
		EthWalletManager eth = ethWallets;
		if (eth != null) eth.removeSectionClosedListener(ethSectionClosed);
		discardUnlockConfirmation();
		super.onCleared();
		clearSensitiveMemory();
		vaultManager.requestLock();
	}
}