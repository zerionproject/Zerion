package com.professor.zerion.android.vault.ui;

import android.app.Application;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorEndpoints;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

import javax.inject.Inject;

@NotNullByDefault
public class EthSwapViewModel extends AndroidViewModel {

	private final ThorSwapService service;
	private final VaultGate vault;
	private final Executor executor;
	private final Executor previewExecutor;
	@Nullable
	private final ExecutorService ownExecutor;
	@Nullable
	private final ExecutorService ownPreviewExecutor;
	private final Runnable lockHook = this::onVaultLocked;
	private final AtomicLong lockEpoch = new AtomicLong();
	private final Set<char[]> secrets =
			Collections.newSetFromMap(new IdentityHashMap<>());

	private final MutableLiveData<ThorEndpoints> settings =
			new MutableLiveData<>();
	private final MutableLiveData<Event<ThorSwapService.Review>> review =
			new MutableLiveData<>();
	private final MutableLiveData<Event<ThorSwapService.Sent>> sent =
			new MutableLiveData<>();
	private final MutableLiveData<Records> records = new MutableLiveData<>();
	private final AtomicLong recordRequests = new AtomicLong();
	private final MutableLiveData<Destinations> destinations =
			new MutableLiveData<>();
	private final AtomicLong listRequests = new AtomicLong();
	private final MutableLiveData<Event<WalletCheck>> walletCheck =
			new MutableLiveData<>();
	private final AtomicLong checkRequests = new AtomicLong();
	private final MutableLiveData<Event<Previewed>> previewed =
			new MutableLiveData<>();
	private final AtomicLong previewTickets = new AtomicLong();
	private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
	private final MutableLiveData<Event<Integer>> error = new MutableLiveData<>();

	static final class Records {

		final long request;
		final String walletId;
		final boolean bitcoin;
		@Nullable
		final List<SwapJournal.Record> list;
		@StringRes
		final int error;

		Records(long request, String walletId, boolean bitcoin,
				@Nullable List<SwapJournal.Record> list, @StringRes int error) {
			this.request = request;
			this.walletId = walletId;
			this.bitcoin = bitcoin;
			this.list = list;
			this.error = error;
		}
	}

	static final class Destinations {

		final long request;
		final String walletId;
		@Nullable
		final List<SwapAsset> assets;

		Destinations(long request, String walletId,
				@Nullable List<SwapAsset> assets) {
			this.request = request;
			this.walletId = walletId;
			this.assets = assets;
		}
	}

	static final class WalletCheck {

		final long request;
		final String walletId;
		@Nullable
		final ThorSwapService.CheckedWallet wallet;
		@StringRes
		final int error;

		WalletCheck(long request, String walletId,
				@Nullable ThorSwapService.CheckedWallet wallet,
				@StringRes int error) {
			this.request = request;
			this.walletId = walletId;
			this.wallet = wallet;
			this.error = error;
		}
	}

	static final class Previewed {

		final long ticket;
		@Nullable
		final ThorSwapService.Preview preview;
		@StringRes
		final int error;

		Previewed(long ticket, @Nullable ThorSwapService.Preview preview,
				@StringRes int error) {
			this.ticket = ticket;
			this.preview = preview;
			this.error = error;
		}
	}

	@Inject
	public EthSwapViewModel(Application application, ThorSwapService service,
			VaultManager vault) {
		this(application, service, vault, worker("EthSwapUi"),
				worker("EthSwapPreview"), true);
	}

	EthSwapViewModel(Application application, ThorSwapService service,
			VaultGate vault, Executor executor) {
		this(application, service, vault, executor, executor, false);
	}

	private EthSwapViewModel(Application application, ThorSwapService service,
			VaultGate vault, Executor executor, Executor previewExecutor,
			boolean owned) {
		super(application);
		this.service = service;
		this.vault = vault;
		this.executor = executor;
		this.previewExecutor = previewExecutor;
		this.ownExecutor = owned && executor instanceof ExecutorService
				? (ExecutorService) executor : null;
		this.ownPreviewExecutor =
				owned && previewExecutor instanceof ExecutorService
						? (ExecutorService) previewExecutor : null;
		vault.addLockListener(lockHook);
	}

	private static ExecutorService worker(String name) {
		return Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r, name);
			t.setDaemon(true);
			return t;
		});
	}

	LiveData<ThorEndpoints> getSettings() {
		return settings;
	}

	LiveData<Event<ThorSwapService.Review>> getReview() {
		return review;
	}

	LiveData<Event<ThorSwapService.Sent>> getSent() {
		return sent;
	}

	LiveData<Records> getRecords() {
		return records;
	}

	LiveData<Destinations> getDestinations() {
		return destinations;
	}

	LiveData<Event<WalletCheck>> getWalletCheck() {
		return walletCheck;
	}

	LiveData<Event<Previewed>> getPreviewed() {
		return previewed;
	}

	LiveData<Boolean> getBusy() {
		return busy;
	}

	LiveData<Event<Integer>> getError() {
		return error;
	}

	private boolean live(long epoch) {
		return epoch == lockEpoch.get() && vault.isUnlocked();
	}

	boolean lockedNow() {
		return vault.isLockedNow();
	}

	long epoch() {
		return lockEpoch.get();
	}

	void loadSettings() {
		run(epoch -> {
			ThorEndpoints s = service.settings();
			if (live(epoch)) settings.postValue(s);
		}, false);
	}

	void saveSettings(ThorEndpoints next) {
		run(epoch -> {
			service.saveSettings(next);
			ThorEndpoints s = service.settings();
			if (live(epoch)) settings.postValue(s);
		}, true);
	}

	void quote(ThorSwapService.Request request) {
		run(epoch -> {
			ThorSwapService.Review r = service.quote(request);
			if (live(epoch)) review.postValue(new Event<>(r));
			else service.discard();
		}, true);
	}

	void discard() {
		run(epoch -> service.discard(), false);
	}

	void caseChecked(SwapChain chain, String entered) {
		if (!vault.isLockedNow()) service.confirmCaseChecked(chain, entered);
	}

	long loadDestinations(String walletId) {
		long epoch = lockEpoch.get();
		long request = listRequests.incrementAndGet();
		try {
			executor.execute(() -> {
				List<SwapAsset> list = null;
				try {
					if (live(epoch)) list = service.destinations(walletId);
				} catch (Throwable unread) {
					list = null;
				}
				if (live(epoch)) {
					destinations.postValue(
							new Destinations(request, walletId, list));
				}
			});
		} catch (RejectedExecutionException ignored) {
		}
		return request;
	}

	long checkWallet(String walletId, @Nullable char[] password) {
		long request = checkRequests.incrementAndGet();
		if (password != null) hold(password);
		run(epoch -> {
			try {
				if (!live(epoch)) return;
				ThorSwapService.CheckedWallet c;
				try {
					c = service.checkWallet(walletId, password);
				} catch (Exception refused) {
					if (live(epoch)) {
						walletCheck.postValue(new Event<>(new WalletCheck(request,
								walletId, null, EthErrorText.messageFor(refused))));
					}
					return;
				}
				if (live(epoch)) {
					walletCheck.postValue(new Event<>(new WalletCheck(request,
							walletId, c, 0)));
				} else {
					service.dropChecked(c);
				}
			} finally {
				if (password != null) release(password);
			}
		}, true);
		return request;
	}

	long preview(ThorSwapService.PreviewRequest request) {
		long epoch = lockEpoch.get();
		long ticket = previewTickets.incrementAndGet();
		try {
			previewExecutor.execute(() -> {
				if (ticket != previewTickets.get() || !live(epoch)) return;
				ThorSwapService.Preview answer = null;
				int message = 0;
				try {
					answer = service.preview(request);
				} catch (Throwable refused) {
					message = EthErrorText.messageFor(refused);
				}
				if (ticket != previewTickets.get() || !live(epoch)) return;
				previewed.postValue(
						new Event<>(new Previewed(ticket, answer, message)));
			});
		} catch (RejectedExecutionException ignored) {
		}
		return ticket;
	}

	void dropPreviews() {
		previewTickets.incrementAndGet();
	}

	void dropChecked(@Nullable ThorSwapService.CheckedWallet wallet) {
		service.dropChecked(wallet);
	}

	void confirm(ThorSwapService.Review reviewed, char[] credential,
			@Nullable char[] walletPassword) {
		hold(credential);
		if (walletPassword != null) hold(walletPassword);
		run(epoch -> {
			try {
				if (!live(epoch)) return;
				ThorSwapService.Sent s = service.confirm(reviewed, credential,
						walletPassword);
				if (live(epoch)) sent.postValue(new Event<>(s));
				String paid = reviewed.swap.fromWalletId;
				List<SwapJournal.Record> list = service.records(paid);
				if (live(epoch)) {
					records.postValue(new Records(
							recordRequests.incrementAndGet(), paid, false, list,
							0));
				}
			} finally {
				release(credential);
				if (walletPassword != null) release(walletPassword);
			}
		}, true);
	}

	long loadRecords(String walletId) {
		return records(walletId, false, false,
				() -> service.records(walletId));
	}

	long refreshStatus(String walletId) {
		return records(walletId, false, true,
				() -> service.refreshStatus(walletId));
	}

	long loadBitcoinRecords(String bitcoinWalletId) {
		return records(bitcoinWalletId, true, false,
				() -> service.bitcoinRecords(bitcoinWalletId));
	}

	long refreshBitcoinStatus(String bitcoinWalletId) {
		return records(bitcoinWalletId, true, true,
				() -> service.refreshBitcoinStatus(bitcoinWalletId));
	}

	private interface Reader {
		List<SwapJournal.Record> read() throws Exception;
	}

	private long records(String walletId, boolean bitcoin, boolean showBusy,
			Reader reader) {
		long request = recordRequests.incrementAndGet();
		run(epoch -> {
			List<SwapJournal.Record> list = null;
			int message = 0;
			try {
				list = reader.read();
			} catch (Throwable refused) {
				message = EthErrorText.messageFor(refused);
			}
			if (live(epoch)) {
				records.postValue(new Records(request, walletId, bitcoin, list,
						message));
			}
		}, showBusy);
		return request;
	}

	private void hold(char[] secret) {
		synchronized (secrets) {
			secrets.add(secret);
		}
	}

	private void release(char[] secret) {
		Arrays.fill(secret, '\0');
		synchronized (secrets) {
			secrets.remove(secret);
		}
	}

	private void wipeSecrets() {
		synchronized (secrets) {
			for (char[] s : secrets) Arrays.fill(s, '\0');
			secrets.clear();
		}
	}

	private void clearData() {
		settings.postValue(null);
		review.postValue(null);
		sent.postValue(null);
		records.postValue(null);
		destinations.postValue(null);
		walletCheck.postValue(null);
		previewed.postValue(null);
	}

	private void onVaultLocked() {
		lockEpoch.incrementAndGet();
		previewTickets.incrementAndGet();
		wipeSecrets();
		clearData();
	}

	private interface Task {
		void run(long epoch) throws Exception;
	}

	private void run(Task task, boolean showBusy) {
		long epoch = lockEpoch.get();
		if (showBusy) busy.postValue(true);
		try {
			executor.execute(() -> {
				try {
					task.run(epoch);
				} catch (Throwable t) {
					if (live(epoch)) {
						error.postValue(new Event<>(EthErrorText.messageFor(t)));
					}
				} finally {
					if (showBusy) busy.postValue(false);
				}
			});
		} catch (RejectedExecutionException e) {
			if (showBusy) busy.postValue(false);
		}
	}

	@Override
	protected void onCleared() {
		vault.removeLockListener(lockHook);
		wipeSecrets();
		try {
			executor.execute(service::discard);
		} catch (RejectedExecutionException ignored) {
		}
		if (ownExecutor != null) ownExecutor.shutdown();
		if (ownPreviewExecutor != null) ownPreviewExecutor.shutdown();
		super.onCleared();
	}
}
