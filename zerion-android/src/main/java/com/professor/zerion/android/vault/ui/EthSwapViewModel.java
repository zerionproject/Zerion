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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.inject.Inject;

@NotNullByDefault
public class EthSwapViewModel extends AndroidViewModel {

	private final ThorSwapService service;
	private final VaultGate vault;
	private final Executor local;
	private final Executor network;
	private final Executor previewExecutor;
	private final List<ExecutorService> owned;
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
	private final MutableLiveData<Quote> quoting = new MutableLiveData<>();
	private final AtomicLong quoteRequests = new AtomicLong();
	private final MutableLiveData<Boolean> sending =
			new MutableLiveData<>(false);
	private final AtomicBoolean sendingNow = new AtomicBoolean();
	private final MutableLiveData<Event<Integer>> error = new MutableLiveData<>();

	static final class Quote {

		final long request;
		final boolean pending;
		@StringRes
		final int error;

		Quote(long request, boolean pending, @StringRes int error) {
			this.request = request;
			this.pending = pending;
			this.error = error;
		}
	}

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
				worker("EthSwapNet"), worker("EthSwapPreview"), true);
	}

	EthSwapViewModel(Application application, ThorSwapService service,
			VaultGate vault, Executor executor) {
		this(application, service, vault, executor, executor, executor,
				false);
	}

	EthSwapViewModel(Application application, ThorSwapService service,
			VaultGate vault, Executor local, Executor network) {
		this(application, service, vault, local, network, network, false);
	}

	private EthSwapViewModel(Application application, ThorSwapService service,
			VaultGate vault, Executor local, Executor network,
			Executor previewExecutor, boolean owned) {
		super(application);
		this.service = service;
		this.vault = vault;
		this.local = local;
		this.network = network;
		this.previewExecutor = previewExecutor;
		List<ExecutorService> mine = new ArrayList<>();
		if (owned) {
			for (Executor e : new Executor[] {local, network,
					previewExecutor}) {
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

	LiveData<Quote> getQuoting() {
		return quoting;
	}

	LiveData<Boolean> getSending() {
		return sending;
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
		run(local, epoch -> {
			ThorEndpoints s = service.settings();
			if (live(epoch)) settings.postValue(s);
		});
	}

	void saveSettings(ThorEndpoints next) {
		run(local, epoch -> {
			service.saveSettings(next);
			ThorEndpoints s = service.settings();
			if (live(epoch)) settings.postValue(s);
		});
	}

	long quote(ThorSwapService.Request request) {
		long ticket = quoteRequests.incrementAndGet();
		quoting.postValue(new Quote(ticket, true, 0));
		boolean accepted = run(network, epoch -> {
			if (!live(epoch) || ticket != quoteRequests.get()) return;
			ThorSwapService.Review r = null;
			int message = 0;
			try {
				r = service.quote(request);
			} catch (Throwable refused) {
				message = EthErrorText.messageFor(refused);
			}
			if (!live(epoch) || ticket != quoteRequests.get()) {
				if (r != null) service.discard();
				return;
			}
			if (r != null) {
				quoting.postValue(null);
				review.postValue(new Event<>(r));
			} else {
				quoting.postValue(new Quote(ticket, false, message));
			}
		});
		if (!accepted && ticket == quoteRequests.get()) quoting.postValue(null);
		return ticket;
	}

	void dropQuote() {
		quoteRequests.incrementAndGet();
		quoting.postValue(null);
	}

	void discard() {
		run(network, epoch -> service.discard());
	}

	void caseChecked(SwapChain chain, String entered) {
		if (!vault.isLockedNow()) service.confirmCaseChecked(chain, entered);
	}

	long loadDestinations(String walletId) {
		long epoch = lockEpoch.get();
		long request = listRequests.incrementAndGet();
		try {
			previewExecutor.execute(() -> {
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
		boolean accepted = run(local, epoch -> {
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
		});
		if (!accepted && password != null) release(password);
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

	boolean confirm(ThorSwapService.Review reviewed, char[] credential,
			@Nullable char[] walletPassword) {
		if (!sendingNow.compareAndSet(false, true)) {
			Arrays.fill(credential, '\0');
			if (walletPassword != null) Arrays.fill(walletPassword, '\0');
			return false;
		}
		hold(credential);
		if (walletPassword != null) hold(walletPassword);
		sending.postValue(true);
		boolean accepted = run(network, epoch -> {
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
				sendingNow.set(false);
				sending.postValue(false);
			}
		});
		if (!accepted) {
			release(credential);
			if (walletPassword != null) release(walletPassword);
			sendingNow.set(false);
			sending.postValue(false);
		}
		return accepted;
	}

	long loadRecords(String walletId) {
		return records(walletId, false, local,
				() -> service.records(walletId));
	}

	long refreshStatus(String walletId) {
		return records(walletId, false, network,
				() -> service.refreshStatus(walletId));
	}

	long loadBitcoinRecords(String bitcoinWalletId) {
		return records(bitcoinWalletId, true, local,
				() -> service.bitcoinRecords(bitcoinWalletId));
	}

	long refreshBitcoinStatus(String bitcoinWalletId) {
		return refreshBitcoinStatus(bitcoinWalletId, null);
	}

	long refreshBitcoinStatus(String bitcoinWalletId,
			@Nullable ThorSwapService.DepositJournal bitcoin) {
		return records(bitcoinWalletId, true, network,
				() -> service.refreshBitcoinStatus(bitcoinWalletId, bitcoin));
	}

	private interface Reader {
		List<SwapJournal.Record> read() throws Exception;
	}

	private long records(String walletId, boolean bitcoin, Executor lane,
			Reader reader) {
		long request = recordRequests.incrementAndGet();
		run(lane, epoch -> {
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
		});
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
		quoting.postValue(null);
		sending.postValue(false);
	}

	private void onVaultLocked() {
		lockEpoch.incrementAndGet();
		previewTickets.incrementAndGet();
		quoteRequests.incrementAndGet();
		wipeSecrets();
		clearData();
	}

	private interface Task {
		void run(long epoch) throws Exception;
	}

	private boolean run(Executor lane, Task task) {
		long epoch = lockEpoch.get();
		try {
			lane.execute(() -> {
				try {
					task.run(epoch);
				} catch (Throwable t) {
					if (live(epoch)) {
						error.postValue(new Event<>(EthErrorText.messageFor(t)));
					}
				}
			});
			return true;
		} catch (RejectedExecutionException e) {
			return false;
		}
	}

	@Override
	protected void onCleared() {
		vault.removeLockListener(lockHook);
		wipeSecrets();
		try {
			network.execute(service::discard);
		} catch (RejectedExecutionException ignored) {
		}
		for (ExecutorService e : owned) e.shutdown();
		super.onCleared();
	}
}
