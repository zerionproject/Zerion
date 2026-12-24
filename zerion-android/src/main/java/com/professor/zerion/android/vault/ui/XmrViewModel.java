package com.professor.zerion.android.vault.ui;

import android.app.Application;

import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;

import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.xmr.XmrError;
import com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;

import javax.inject.Inject;

@NotNullByDefault
public class XmrViewModel extends AndroidViewModel {

	private final XmrWalletManager manager;

	@Inject
	public XmrViewModel(Application application, XmrWalletManager manager) {
		super(application);
		this.manager = manager;
	}

	XmrWalletManager manager() {
		return manager;
	}

	private boolean sectionOpen(char[]... secrets) {
		if (manager.sectionOpen()) return true;
		manager.refuseClosedSection(secrets);
		return false;
	}

	public void refreshNow() {
		if (!manager.sectionOpen()) return;
		manager.refreshNow();
	}

	public LiveData<
			com.professor.zerion.android.vault.wallet.xmr.XmrPrice.Rates>
			getXmrRates() {
		return manager.getXmrRates();
	}

	public long priceAt(@androidx.annotation.Nullable
			com.professor.zerion.android.vault.wallet.xmr.XmrPrice.Rates shown) {
		return manager.priceAt(shown);
	}

	public void loadPrice() {
		manager.loadPrice();
	}

	public void loadCachedPrice() {
		manager.loadCachedPrice();
	}

	public LiveData<Boolean> getShowFiat() {
		return manager.getShowFiat();
	}

	public LiveData<String> getFiatCurrency() {
		return manager.getFiatCurrency();
	}

	public void loadShowFiat() {
		manager.loadShowFiat();
	}

	public void saveShowFiat(boolean show) {
		if (!manager.sectionOpen()) return;
		manager.saveShowFiat(show);
	}

	@androidx.annotation.Nullable
	public char[] takeRecoverySeed(String walletId, boolean fromCreate) {
		char[] seed = fromCreate ? manager.takeCreatedSeed(walletId)
				: manager.takeRevealedSeed(walletId);
		if (seed != null && !manager.sectionOpen()) {
			java.util.Arrays.fill(seed, '\0');
			return null;
		}
		return seed;
	}

	public void discardRecoverySeed(String walletId) {
		manager.discardPendingSeed(walletId);
	}

	public boolean createdSeedPending(String walletId) {
		return manager.createdSeedPending(walletId);
	}

	public long ticketOf(@androidx.annotation.Nullable Event<String> opened) {
		return manager.ticketOf(opened);
	}

	public LiveData<Boolean> getBackupVerified() {
		return manager.getBackupVerified();
	}

	public void loadBackupState(String walletId) {
		if (!manager.sectionOpen()) return;
		manager.loadBackupState(walletId);
	}

	public void setBackupVerified(String walletId, boolean verified) {
		if (!manager.sectionOpen()) return;
		manager.setBackupVerified(walletId, verified);
	}

	@androidx.annotation.Nullable
	public com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig
			getNodeConfig() {
		if (!manager.sectionOpen()) return null;
		return manager.cachedNodeConfig();
	}

	public void saveNodeConfig(
			com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig config) {
		if (!manager.sectionOpen()) return;
		manager.saveNodeConfig(config);
	}

	public androidx.lifecycle.LiveData<
			com.professor.zerion.android.vault.wallet.xmr.XmrSyncStatus>
			getSyncStatus() {
		return manager.getSyncStatus();
	}

	public LiveData<List<WalletRecord>> getWallets() {
		return manager.getWallets();
	}

	public LiveData<Event<String>> getSessionOpened() {
		return manager.getSessionOpened();
	}

	public LiveData<Event<XmrError>> getError() {
		return manager.getError();
	}

	public LiveData<Event<String>> getSeedReveal() {
		return manager.getSeedReveal();
	}

	public LiveData<Event<String>> getWalletDeleted() {
		return manager.getWalletDeleted();
	}

	public LiveData<Boolean> getBusy() {
		return manager.getBusy();
	}

	public LiveData<Event<
			com.professor.zerion.android.vault.wallet.xmr.XmrReceiveAddress>>
			getReceiveAddress() {
		return manager.getReceiveAddress();
	}

	public LiveData<java.util.List<
			com.professor.zerion.android.vault.wallet.xmr.XmrReceiveAddress>>
			getReceiveList() {
		return manager.getReceiveList();
	}

	public void newReceiveAddress(String walletId) {
		if (!sectionOpen()) return;
		manager.newReceiveAddress(walletId);
	}

	public void showReceiveAddress(String walletId) {
		if (!sectionOpen()) return;
		manager.showReceiveAddress(walletId);
	}

	public com.professor.zerion.android.vault.wallet.xmr.MoneroEngine
			.AddressKind addressKind(String address) {
		return manager.addressKindOf(address);
	}

	public void prepareSendAll(String walletId, String walletLabel,
			String destination, long capAtomic, int priority,
			char[] walletPassword) {
		if (!manager.sectionOpen()) {
			manager.refuseClosedSectionSend(walletPassword);
			return;
		}
		manager.prepareSendAll(walletId, walletLabel, destination, capAtomic,
				priority, walletPassword);
	}

	public void loadReceiveList(String walletId) {
		if (!manager.sectionOpen()) return;
		manager.loadReceiveList(walletId);
	}

	public LiveData<java.util.List<
			com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo>>
			getHistory() {
		return manager.getHistory();
	}

	public void loadHistory(String walletId) {
		if (!manager.sectionOpen()) return;
		manager.loadHistory(walletId);
	}

	public void retrySync() {
		if (!manager.sectionOpen()) return;
		manager.retrySync();
	}

	public LiveData<com.professor.zerion.android.vault.wallet.xmr
			.XmrSendUiState> getSendState() {
		return manager.getSendState();
	}

	public void withNodeConfig(java.util.function.Consumer<
			com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig> then) {
		if (!manager.sectionOpen()) return;
		java.util.concurrent.Executor main = androidx.core.content.ContextCompat
				.getMainExecutor(getApplication());
		manager.withNodeConfig(cfg -> main.execute(() -> then.accept(cfg)));
	}

	public void whenSpendQuarantined(String walletId,
			java.util.function.Consumer<Boolean> then) {
		if (!manager.sectionOpen()) return;
		java.util.concurrent.Executor main = androidx.core.content.ContextCompat
				.getMainExecutor(getApplication());
		manager.whenSpendQuarantined(walletId,
				q -> main.execute(() -> then.accept(q)));
	}

	public boolean isValidXmrAddress(String address) {
		return manager.isValidXmrAddress(address);
	}

	public void prepareSend(String walletId, String walletLabel,
			String destination, long amountAtomic, int priority,
			char[] walletPassword) {
		if (!manager.sectionOpen()) {
			manager.refuseClosedSectionSend(walletPassword);
			return;
		}
		manager.prepareSend(walletId, walletLabel, destination, amountAtomic,
				priority, walletPassword);
	}

	public void confirmSend(char[] walletPassword) {
		if (!manager.sectionOpen()) {
			manager.refuseClosedSectionSend(walletPassword);
			return;
		}
		manager.confirmSend(walletPassword);
	}

	public long openWalletForView(String walletId) {
		if (!sectionOpen()) return 0;
		return manager.openWalletForView(walletId);
	}

	public boolean needsPasswordToOpen(String walletId) {
		if (!manager.sectionOpen()) return true;
		return manager.needsPasswordToOpen(walletId);
	}

	public void whenNeedsPassword(String walletId,
			java.util.function.Consumer<Boolean> then) {
		if (!manager.sectionOpen()) return;
		java.util.concurrent.Executor main = androidx.core.content.ContextCompat
				.getMainExecutor(getApplication());
		manager.whenNeedsPassword(walletId,
				n -> main.execute(() -> then.accept(n)));
	}

	public void cancelSend() {
		manager.cancelSend();
	}

	static final class KeptSend {
		final String walletId;
		@androidx.annotation.Nullable
		final XmrWalletDetailFragment.PendingSend pending;
		@androidx.annotation.Nullable
		final XmrWalletDetailFragment.PendingSend asked;
		final boolean askedWrong;
		final boolean flowActive;
		final boolean awaitingPrepare;
		@androidx.annotation.Nullable
		final com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState
				.Review review;
		@androidx.annotation.Nullable
		final com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState
				before;

		KeptSend(String walletId,
				@androidx.annotation.Nullable
				XmrWalletDetailFragment.PendingSend pending,
				@androidx.annotation.Nullable
				XmrWalletDetailFragment.PendingSend asked, boolean askedWrong,
				boolean flowActive, boolean awaitingPrepare,
				@androidx.annotation.Nullable
				com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState
						.Review review,
				@androidx.annotation.Nullable
				com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState
						before) {
			this.walletId = walletId;
			this.pending = pending;
			this.asked = asked;
			this.askedWrong = askedWrong;
			this.flowActive = flowActive;
			this.awaitingPrepare = awaitingPrepare;
			this.review = review;
			this.before = before;
		}
	}

	@androidx.annotation.Nullable
	private KeptSend keptSend;

	void keepSend(@androidx.annotation.Nullable KeptSend kept) {
		keptSend = kept;
	}

	@androidx.annotation.Nullable
	KeptSend takeKeptSend(String walletId) {
		KeptSend kept = keptSend;
		keptSend = null;
		if (kept == null) return null;
		if (kept.walletId.equals(walletId) && walletOpen(walletId)) return kept;
		if (kept.flowActive) manager.cancelSend();
		return null;
	}

	public void setReceiveLabel(String walletId, int index,
			@androidx.annotation.Nullable String label,
			java.util.function.Consumer<Boolean> done) {
		if (!manager.sectionOpen()) {
			done.accept(false);
			return;
		}
		manager.saveReceiveLabel(walletId, index,
				com.professor.zerion.android.vault.wallet.xmr
						.XmrSubaddressLedger.cleanLabel(label), done);
	}

	public void loadWallets() {
		if (!manager.sectionOpen()) return;
		manager.reloadNodeConfig();
		manager.loadWallets();
	}

	public boolean walletPasswordThrottled(
			@androidx.annotation.Nullable String walletId) {
		return manager.walletPasswordThrottled(walletId);
	}

	public void createWallet(String name, char[] password) {
		if (!sectionOpen(password)) return;
		manager.createWallet(name, password);
	}

	public void importWallet(String name, char[] seed, long restoreHeight,
			char[] password) {
		if (!sectionOpen(seed, password)) return;
		manager.importWallet(name, seed, restoreHeight, password);
	}

	public long openWallet(String walletId, char[] password) {
		if (!sectionOpen(password)) return 0;
		return manager.openWallet(walletId, password);
	}

	public void revealSeed(String walletId, char[] password) {
		if (!sectionOpen(password)) return;
		manager.revealSeed(walletId, password);
	}

	public LiveData<Event<com.professor.zerion.android.vault.wallet.xmr
			.XmrWalletManager.KeyReveal>> getKeyReveal() {
		return manager.getKeyReveal();
	}

	public void revealKeys(String walletId, char[] password) {
		if (!sectionOpen(password)) return;
		manager.revealKeys(walletId, password);
	}

	public boolean claimKeys(String walletId, @androidx.annotation.Nullable
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		return manager.claimKeys(walletId, keys);
	}

	public void releaseKeys(@androidx.annotation.Nullable
			com.professor.zerion.android.vault.wallet.WalletKeys keys) {
		manager.releaseKeys(keys);
	}

	public void renameWallet(String walletId, String newName, char[] password) {
		if (!sectionOpen(password)) return;
		manager.renameWallet(walletId, newName, password);
	}

	public void deleteWallet(String walletId, char[] password) {
		if (!sectionOpen(password)) return;
		manager.deleteWallet(walletId, password);
	}

	public void deleteWalletAcknowledgingUnresolvedSend(String walletId,
			char[] password) {
		if (!sectionOpen(password)) return;
		manager.deleteWallet(walletId, password, true);
	}

	public void releaseUnresolvedSend(String walletId, char[] password) {
		if (!sectionOpen(password)) return;
		manager.releaseUnresolvedSend(walletId, password);
	}

	public LiveData<Event<String>> getSpendReleased() {
		return manager.getSpendReleased();
	}

	public void rescan(String walletId, char[] password, long restoreHeight) {
		if (!sectionOpen(password)) return;
		manager.rescan(walletId, password, restoreHeight);
	}

	public void closeSession() {
		keptSend = null;
		manager.closeSession();
	}

	public boolean isSessionValid() {
		return manager.isSessionValid();
	}

	@androidx.annotation.Nullable
	public String openWalletId() {
		return manager.openWalletId();
	}

	public boolean walletOpen(String walletId) {
		return manager.sectionOpen() && manager.walletOpen(walletId);
	}

	@Override
	protected void onCleared() {
		manager.closeSession();
		super.onCleared();
	}
}
