package com.professor.zerion.android.vault.ui;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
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

		WalletItem(String id, String name, boolean hasPassword) {
			this.id = id;
			this.name = name;
			this.hasPassword = hasPassword;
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

	static final class DeleteCheck {

		final String walletId;
		final boolean holdsFunds;
		final boolean pending;

		DeleteCheck(String walletId, boolean holdsFunds, boolean pending) {
			this.walletId = walletId;
			this.holdsFunds = holdsFunds;
			this.pending = pending;
		}
	}

	private final EthWalletManager manager;
	private final WalletStore store;
	private final Executor executor;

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
	private final MutableLiveData<Event<EthAddress>> receive =
			new MutableLiveData<>();
	private final MutableLiveData<Event<EthSendPlan>> plan =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Confirm>> confirm =
			new MutableLiveData<>();
	private final MutableLiveData<Event<Sent>> sent = new MutableLiveData<>();
	private final MutableLiveData<Event<char[]>> phrase = new MutableLiveData<>();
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
	private final java.util.Set<String> pendingRefused =
			java.util.Collections.newSetFromMap(
					new java.util.concurrent.ConcurrentHashMap<>());

	@Inject
	public EthViewModel(Application application, EthWalletManager manager,
			WalletStore store) {
		this(application, manager, store, Executors.newSingleThreadExecutor(
				r -> {
					Thread t = new Thread(r, "EthUi");
					t.setDaemon(true);
					return t;
				}));
	}

	EthViewModel(Application application, EthWalletManager manager,
			WalletStore store, Executor executor) {
		super(application);
		this.manager = manager;
		this.store = store;
		this.executor = executor;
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

	LiveData<Event<EthAddress>> getReceive() {
		return receive;
	}

	LiveData<Event<EthSendPlan>> getPlan() {
		return plan;
	}

	LiveData<Event<Confirm>> getConfirm() {
		return confirm;
	}

	LiveData<Event<Sent>> getSent() {
		return sent;
	}

	LiveData<Event<char[]>> getPhrase() {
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

	boolean sectionOpen() {
		return manager.sectionUnlocked();
	}

	boolean credentialIsPin() {
		return manager.credentialIsPin();
	}

	@Nullable
	String openWalletId() {
		return manager.openWalletId();
	}

	void refreshSection() {
		run(() -> section.postValue(sectionNow()), false);
	}

	private Section sectionNow() {
		if (manager.sectionUnlocked()) return Section.OPEN;
		if (!manager.credentialExists()) return Section.NEEDS_SETUP;
		if (manager.credentialThrottled()) return Section.THROTTLED;
		return Section.LOCKED;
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
				section.postValue(sectionNow());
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
				section.postValue(sectionNow());
			}
		}, true);
	}

	void lockSection() {
		manager.lockSection();
		section.postValue(sectionNow());
	}

	void loadWallets() {
		run(() -> wallets.postValue(items(manager.wallets())), false);
	}

	private List<WalletItem> items(List<WalletRecord> records) {
		List<WalletItem> out = new ArrayList<>();
		for (WalletRecord r : records) {
			out.add(new WalletItem(r.id, manager.displayName(r), r.hasPassword));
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

	void open(String walletId) {
		run(() -> {
			balances.postValue(manager.open(walletId));
			history.postValue(manager.history(walletId));
			opened.postValue(new Event<>(walletId));
		}, true);
	}

	void close() {
		manager.close();
	}

	void showCached(String walletId) {
		run(() -> {
			balances.postValue(manager.balances(walletId));
			history.postValue(manager.history(walletId));
		}, false);
	}

	void refresh(String walletId) {
		run(() -> {
			balances.postValue(manager.refreshBalances(walletId));
			try {
				manager.poll(walletId);
			} finally {
				history.postValue(manager.history(walletId));
			}
			try {
				manager.refreshRates(walletId);
			} catch (EthWalletException | RuntimeException ignored) {
			}
		}, true);
	}

	void startPolling(String walletId) {
		run(() -> manager.startPolling(walletId, (id, b) -> {
			if (!id.equals(walletId)) return;
			balances.postValue(b);
			try {
				history.postValue(manager.history(id));
			} catch (EthWalletException | RuntimeException ignored) {
			}
		}), false);
	}

	void stopPolling() {
		manager.stopPolling();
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
			try {
				EthSendGate.Authorization auth = manager.authorize(reviewed,
						credential, walletPassword);
				EthWallet.SendResult result = manager.send(auth, reviewed);
				sent.postValue(new Event<>(new Sent(reviewed, result)));
			} finally {
				Arrays.fill(credential, '\0');
				if (walletPassword != null) Arrays.fill(walletPassword, '\0');
				try {
					history.postValue(manager.history(reviewed.walletId()));
				} catch (EthWalletException | RuntimeException ignored) {
				}
			}
		}, true);
	}

	void showReceive(String walletId, @Nullable char[] password) {
		run(() -> {
			try {
				receive.postValue(new Event<>(manager.receiveAddress(walletId,
						password)));
			} finally {
				if (password != null) Arrays.fill(password, '\0');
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
			try {
				funds = !manager.lastKnownNonZeroBalances(walletId).isEmpty();
			} catch (EthWalletException e) {
				if (e.reason()
						== EthWalletException.Reason.SESSION_INVALIDATED) {
					throw e;
				}
				funds = true;
			} catch (RuntimeException e) {
				funds = true;
			}
			boolean pending = pendingRefused.contains(walletId);
			try {
				pending |= EthText.hasUnminedSends(manager.history(walletId));
			} catch (EthWalletException | RuntimeException ignored) {
			}
			deleteCheck.postValue(new Event<>(new DeleteCheck(walletId, funds,
					pending)));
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
				phrase.postValue(new Event<>(words));
				words = null;
			} finally {
				if (words != null) Arrays.fill(words, '\0');
				Arrays.fill(secret, '\0');
				section.postValue(sectionNow());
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

	private interface Task {
		void run() throws Exception;
	}

	private void run(Task task, boolean showBusy) {
		if (showBusy) busy.postValue(true);
		executor.execute(() -> {
			try {
				task.run();
			} catch (Throwable t) {
				fail(t);
			} finally {
				if (showBusy) busy.postValue(false);
			}
		});
	}

	private void fail(Throwable t) {
		error.postValue(new Event<>(EthErrorText.messageFor(t)));
		if (t instanceof EthWalletException && ((EthWalletException) t).reason()
				== EthWalletException.Reason.SESSION_INVALIDATED) {
			section.postValue(sectionNow());
		}
	}

	@Override
	protected void onCleared() {
		manager.stopPolling();
		Event<Created> c = created.getValue();
		Created left = c == null ? null : c.getIfNotHandled();
		if (left != null && left.phrase != null) Arrays.fill(left.phrase, '\0');
		Event<char[]> p = phrase.getValue();
		char[] words = p == null ? null : p.getIfNotHandled();
		if (words != null) Arrays.fill(words, '\0');
		super.onCleared();
	}
}
