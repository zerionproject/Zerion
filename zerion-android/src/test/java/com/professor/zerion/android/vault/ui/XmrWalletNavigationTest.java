package com.professor.zerion.android.vault.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.xmr.FakeMoneroEngine;
import com.professor.zerion.android.vault.wallet.xmr.XmrError;
import com.professor.zerion.android.vault.wallet.xmr.XmrScreenKit;
import com.professor.zerion.android.vault.wallet.xmr.XmrSendUiState;
import com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class XmrWalletNavigationTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";
	private static final String DASHBOARD = "VaultDashboardFragment";

	private VaultViewModelRig rig;
	private XmrScreenKit kit;
	private XmrWalletManager manager;
	private VaultViewModel vault;
	private ActivityController<WalletScreensRig.Host> controller;
	private WalletScreensRig.Host host;
	private String walletId;
	private boolean handed;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		kit = new XmrScreenKit(rig.vault.manager, rig.store);
		manager = kit.manager;
		vault = rig.newModel();
		rig.unlockMoneroSection(vault, SECTION);
		manager.createWallet("Savings", WALLET.toCharArray());
		WalletScreensRig.settle();
		walletId = kit.created();
		assertNotNull(walletId);
		WalletScreensRig.reset();
		WalletScreensRig.stub(DASHBOARD);
		WalletScreensRig.model(XmrViewModel.class,
				() -> new XmrViewModel(rig.app, manager));
		WalletScreensRig.model(VaultViewModel.class, () -> {
			VaultViewModel m = handed ? rig.newModel() : vault;
			handed = true;
			return m;
		});
		controller = WalletScreensRig.start();
		host = controller.get();
		host.showNextFragment(XmrWalletFragment.newInstance());
		WalletScreensRig.settle();
	}

	@After
	public void tearDown() {
		kit.close();
		WalletScreensRig.reset();
	}

	private static void await(java.util.function.BooleanSupplier reached)
			throws Exception {
		long deadline = System.currentTimeMillis() + 20_000;
		while (!reached.getAsBoolean()) {
			assertTrue("condition not reached in time",
					System.currentTimeMillis() < deadline);
			WalletScreensRig.settle();
			Thread.sleep(10);
		}
	}

	private XmrWalletFragment list() {
		Fragment f = host.shown();
		assertTrue(String.valueOf(f), f instanceof XmrWalletFragment);
		return (XmrWalletFragment) f;
	}

	private XmrWalletDetailFragment detail() {
		Fragment f = host.shown();
		assertTrue(String.valueOf(f), f instanceof XmrWalletDetailFragment);
		return (XmrWalletDetailFragment) f;
	}

	private boolean walletScreenAnywhere() {
		return host.holds(XmrWalletDetailFragment.class,
				XmrWalletDetailFragment.TAG);
	}

	private void tapWallet() {
		ViewGroup rows = list().requireView().findViewById(
				R.id.xmr_wallets_container);
		assertEquals(1, rows.getChildCount());
		rows.getChildAt(0).performClick();
		WalletScreensRig.settle();
	}

	private WalletPasswordScreen prompt() {
		WalletPasswordScreen prompt = list().unlockScreen();
		assertNotNull("the tap shows the password prompt", prompt);
		assertTrue(prompt.isShowing());
		return prompt;
	}

	private void openWithPassword() throws Exception {
		tapWallet();
		WalletScreensRig.type(prompt(), WALLET);
		await(() -> host.shown() instanceof XmrWalletDetailFragment);
		WalletScreensRig.settle();
		assertTrue(manager.walletOpen(walletId));
	}

	private void closed() throws Exception {
		await(() -> !manager.isSessionValid()
				&& manager.openWalletId() == null
				&& !manager.walletOpen(walletId));
		WalletScreensRig.settle();
		Event<String> left = manager.getSessionOpened().getValue();
		assertTrue("no open is left to be shown",
				left == null || left.getIfNotHandled() == null);
	}

	private void quiet() throws Exception {
		for (int i = 0; i < 20; i++) {
			WalletScreensRig.settle();
			Thread.sleep(10);
		}
	}

	@Nullable
	private static String shownAddress() {
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		if (d == null || !d.isShowing()) return null;
		TextView t = d.findViewById(R.id.vt_receive_address);
		return t == null ? null : t.getText().toString();
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		WalletScreensRig.settle();
	}

	private void unlockAgain() throws Exception {
		rig.vault.unlocked = true;
		rig.unlockMoneroSection(vault, SECTION);
		WalletScreensRig.settle();
	}

	@Test
	public void aTapAsksThePasswordAndAWrongOneOpensNothing()
			throws Exception {
		tapWallet();
		WalletPasswordScreen prompt = prompt();
		assertFalse(manager.walletOpen(walletId));
		WalletScreensRig.type(prompt, "not-the-one");
		await(() -> WalletScreensRig.errorOf(prompt) != null);
		assertEquals("Wrong password of wallet Savings.",
				WalletSecretTextTest.plain(WalletScreensRig.errorOf(prompt)));
		assertTrue(prompt.isShowing());
		assertFalse(walletScreenAnywhere());
		assertFalse(manager.walletOpen(walletId));
		WalletScreensRig.type(prompt, WALLET);
		await(() -> host.shown() instanceof XmrWalletDetailFragment);
		WalletScreensRig.settle();
		assertTrue(manager.walletOpen(walletId));
		assertFalse(prompt.isShowing());
		detail();
	}

	@Test
	public void theArrowClosesTheSessionAndReturnsToTheList()
			throws Exception {
		openWithPassword();
		int entries = host.entries();
		detail().requireView().findViewById(R.id.xmr_back).performClick();
		WalletScreensRig.settle();
		list();
		assertEquals("the arrow pops the wallet screen", entries - 1,
				host.entries());
		assertFalse(walletScreenAnywhere());
		closed();
		quiet();
		list();
		WalletScreensRig.back(host);
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void systemBackClosesTheSessionAndReturnsToTheList()
			throws Exception {
		openWithPassword();
		WalletScreensRig.back(host);
		list();
		assertFalse(walletScreenAnywhere());
		closed();
		quiet();
		list();
		WalletScreensRig.back(host);
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void openBackOpenBackBackNeverRestoresAWalletScreen()
			throws Exception {
		openWithPassword();
		detail().requireView().findViewById(R.id.xmr_back).performClick();
		WalletScreensRig.settle();
		closed();
		openWithPassword();
		WalletScreensRig.back(host);
		list();
		closed();
		WalletScreensRig.back(host);
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void aSendFollowedByBackDoesNotOpenTheWalletAgain()
			throws Exception {
		openWithPassword();
		Object firstView = kit.view();
		kit.stageSend();
		manager.prepareSend(walletId, "Savings", XmrScreenKit.DESTINATION,
				1_000_000_000_000L, 0, WALLET.toCharArray());
		await(() -> kit.sendKind() == XmrSendUiState.Kind.REVIEW);
		manager.confirmSend(WALLET.toCharArray());
		await(() -> kit.sendKind() == XmrSendUiState.Kind.SUCCESS);
		assertTrue("the view was opened again after the relay",
				kit.viewOpenedAfter(firstView));
		WalletScreensRig.settle();
		detail();
		assertTrue(manager.walletOpen(walletId));
		WalletScreensRig.back(host);
		list();
		closed();
		quiet();
		list();
		assertFalse(walletScreenAnywhere());
		assertNull(list().unlockScreen());
	}

	@Test
	public void aCancelledSendFollowedByBackDoesNotOpenTheWalletAgain()
			throws Exception {
		openWithPassword();
		Object firstView = kit.view();
		kit.stageSend();
		manager.prepareSend(walletId, "Savings", XmrScreenKit.DESTINATION,
				1_000_000_000_000L, 0, WALLET.toCharArray());
		await(() -> kit.sendKind() == XmrSendUiState.Kind.REVIEW);
		manager.cancelSend();
		await(() -> kit.sendKind() == XmrSendUiState.Kind.CANCELLED
						&& kit.viewOpenedAfter(firstView)
						&& manager.isSessionValid());
		quiet();
		detail();
		assertTrue(manager.walletOpen(walletId));
		WalletScreensRig.back(host);
		list();
		closed();
		quiet();
		list();
		assertFalse(walletScreenAnywhere());
		assertNull(list().unlockScreen());
	}

	@Test
	public void anOpenTheListDidNotAskForIsClosedAgain() throws Exception {
		list();
		Object before = kit.view();
		manager.openWallet(walletId, WALLET.toCharArray());
		await(() -> kit.viewOpenedAfter(before));
		closed();
		quiet();
		list();
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aPromptClosedWhileThePasswordIsCheckedOpensNothing()
			throws Exception {
		tapWallet();
		WalletPasswordScreen prompt = prompt();
		Object before = kit.view();
		kit.hold();
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		prompt.dialog.cancel();
		WalletScreensRig.settle();
		assertNull(list().unlockScreen());
		kit.release();
		await(() -> kit.viewOpenedAfter(before));
		closed();
		quiet();
		list();
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void lockingWhileThePromptIsOpenClosesThePromptAndOpensNothing()
			throws Exception {
		tapWallet();
		WalletPasswordScreen prompt = prompt();
		Object before = kit.view();
		kit.hold();
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		lockVault();
		kit.release();
		quiet();
		assertFalse(walletScreenAnywhere());
		assertFalse("the password typed before the lock opens nothing",
				kit.viewOpenedAfter(before));
		controller.pause().stop();
		controller.restart().start().resume();
		quiet();
		assertFalse(prompt.isShowing());
		assertFalse(walletScreenAnywhere());
		assertFalse(kit.viewOpenedAfter(before));
		closed();
	}

	@Test
	public void aLockWhileTheWalletIsOpenLeavesTheWalletScreen()
			throws Exception {
		openWithPassword();
		controller.pause().stop();
		lockVault();
		controller.restart().start().resume();
		quiet();
		closed();
		unlockAgain();
		Fragment left = host.shown();
		if (left instanceof XmrWalletDetailFragment) {
			left.requireView().findViewById(R.id.xmr_btn_receive)
					.performClick();
			quiet();
		}
		assertNull("no address without the wallet password after a lock",
				shownAddress());
		assertFalse(host.shown() instanceof XmrWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void aWalletScreenCoveredByAnotherScreenClosesAndDoesNotComeBack()
			throws Exception {
		openWithPassword();
		host.showNextFragment(WalletScreensRig.Stub.of("over"));
		quiet();
		closed();
		WalletScreensRig.back(host);
		quiet();
		assertFalse(host.shown() instanceof XmrWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		assertNull(shownAddress());
		list();
	}

	@Test
	public void aNewListAfterALockOpensNothingByItself() throws Exception {
		openWithPassword();
		kit.stageSend();
		manager.prepareSend(walletId, "Savings", XmrScreenKit.DESTINATION,
				1_000_000_000_000L, 0, WALLET.toCharArray());
		await(() -> kit.sendKind() == XmrSendUiState.Kind.REVIEW);
		manager.confirmSend(WALLET.toCharArray());
		await(() -> kit.sendKind() == XmrSendUiState.Kind.SUCCESS);
		controller.pause().stop();
		lockVault();
		controller.restart().start().resume();
		quiet();
		unlockAgain();
		host.showNextFragment(XmrWalletFragment.newInstance());
		quiet();
		list();
		assertNull(list().unlockScreen());
		closed();
		manager.showReceiveAddress(walletId);
		manager.loadReceiveList(walletId);
		quiet();
		assertNull(manager.getReceiveAddress().getValue());
		assertTrue(manager.getReceiveList().getValue() == null
				|| manager.getReceiveList().getValue().isEmpty());
		WalletScreensRig.back(host);
		quiet();
		assertFalse("the earlier wallet screen does not come back",
				host.shown() instanceof XmrWalletDetailFragment);
		assertNull(shownAddress());
	}

	@Test
	public void receiveShowsTheAddressOfTheOpenWallet() throws Exception {
		openWithPassword();
		detail().requireView().findViewById(R.id.xmr_btn_receive)
				.performClick();
		await(() -> shownAddress() != null);
		assertFalse(shownAddress().isEmpty());
	}

	@Test
	public void receiveOnAWalletThatIsNoLongerOpenLeavesTheWalletScreen()
			throws Exception {
		openWithPassword();
		XmrWalletDetailFragment screen = detail();
		manager.closeSession();
		closed();
		screen.requireView().findViewById(R.id.xmr_btn_receive)
				.performClick();
		quiet();
		assertNull(shownAddress());
		list();
		assertFalse(walletScreenAnywhere());
		Event<XmrError> error = manager.getError().getValue();
		assertTrue(error == null || error.getIfNotHandled() == null);
	}

	private WalletPasswordScreen askPhrase() {
		detail().requireView().findViewById(R.id.xmr_backup_notice)
				.performClick();
		WalletScreensRig.settle();
		WalletPasswordScreen prompt = detail().revealScreen();
		assertNotNull("the wallet screen asks the wallet password", prompt);
		assertTrue(prompt.isShowing());
		return prompt;
	}

	private WalletPasswordScreen submitPhraseWhileHeld() throws Exception {
		WalletPasswordScreen prompt = askPhrase();
		kit.holdCrypto();
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		assertTrue("the prompt stays up while the password is checked",
				prompt.isShowing());
		assertEquals(android.view.View.VISIBLE,
				prompt.dialog.findViewById(R.id.uw_pw_progress)
						.getVisibility());
		assertFalse(prompt.dialog.findViewById(R.id.uw_pw_primary)
				.isEnabled());
		return prompt;
	}

	private boolean phraseAnywhere() {
		return host.holds(XmrRecoveryPhraseFragment.class,
				XmrRecoveryPhraseFragment.TAG);
	}

	private void nothingRevealed() throws Exception {
		quiet();
		assertFalse("no recovery phrase screen", phraseAnywhere());
		assertFalse("no phrase is kept", kit.seedHeld());
		Event<String> left = manager.getSeedReveal().getValue();
		assertTrue("no reveal is left to be shown",
				left == null || left.getIfNotHandled() == null);
	}

	private static int wordsShown(Fragment f) {
		ViewGroup grid = f.requireView().findViewById(R.id.recovery_word_grid);
		int words = 0;
		for (int i = 0; i < grid.getChildCount(); i++) {
			View row = grid.getChildAt(i);
			if (row instanceof ViewGroup) words += ((ViewGroup) row).getChildCount();
		}
		return words;
	}

	@Test
	public void theRecoveryPhraseScreenKeepsTheWalletOpenAndBackReturnsToIt()
			throws Exception {
		openWithPassword();
		WalletScreensRig.type(askPhrase(), WALLET);
		await(() -> host.shown() instanceof XmrRecoveryPhraseFragment);
		quiet();
		assertTrue("the words are shown", wordsShown(host.shown()) >= 25);
		assertFalse(kit.seedHeld());
		assertTrue("showing the phrase does not close the wallet",
				manager.walletOpen(walletId));
		WalletScreensRig.back(host);
		quiet();
		detail();
		assertTrue(manager.walletOpen(walletId));
		WalletScreensRig.back(host);
		list();
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void backDuringThePhraseCheckClosesThePromptAndShowsNoPhrase()
			throws Exception {
		openWithPassword();
		WalletPasswordScreen prompt = submitPhraseWhileHeld();
		prompt.dialog.cancel();
		WalletScreensRig.settle();
		assertNull(detail().revealScreen());
		kit.releaseCrypto();
		nothingRevealed();
		detail();
		assertTrue(manager.walletOpen(walletId));
	}

	@Test
	public void leavingTheWalletScreenDuringThePhraseCheckShowsNoPhrase()
			throws Exception {
		openWithPassword();
		submitPhraseWhileHeld();
		WalletScreensRig.back(host);
		list();
		closed();
		kit.releaseCrypto();
		nothingRevealed();
		list();
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aPhraseCheckLeftBehindIsNotShownByANewList() throws Exception {
		openWithPassword();
		WalletPasswordScreen prompt = submitPhraseWhileHeld();
		prompt.dialog.cancel();
		WalletScreensRig.settle();
		WalletScreensRig.back(host);
		list();
		WalletScreensRig.back(host);
		assertFalse(host.shown() instanceof XmrWalletFragment);
		closed();
		kit.releaseCrypto();
		quiet();
		host.showNextFragment(XmrWalletFragment.newInstance());
		nothingRevealed();
		list();
		assertNull(list().unlockScreen());
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aLockDuringThePhraseCheckShowsNoPhrase() throws Exception {
		openWithPassword();
		submitPhraseWhileHeld();
		controller.pause().stop();
		lockVault();
		kit.releaseCrypto();
		controller.restart().start().resume();
		nothingRevealed();
		unlockAgain();
		nothingRevealed();
		assertFalse(manager.walletOpen(walletId));
	}

	private WalletPasswordScreen askKeys() throws Exception {
		VaultViewModelRig.invoke(detail(), "showPrivateKeys",
				new Class<?>[0]);
		WalletScreensRig.settle();
		WalletPasswordScreen prompt = detail().revealScreen();
		assertNotNull("the wallet screen asks the wallet password", prompt);
		assertTrue(prompt.isShowing());
		return prompt;
	}

	@Test
	public void aLatePhraseAnswerLeavesAShowingKeyPromptAlone()
			throws Exception {
		openWithPassword();
		WalletPasswordScreen phrase = submitPhraseWhileHeld();
		phrase.dialog.cancel();
		WalletScreensRig.settle();
		assertNull(detail().revealScreen());
		WalletPasswordScreen keys = askKeys();
		kit.releaseCrypto();
		nothingRevealed();
		assertTrue("the key prompt still waits for its password",
				keys.isShowing());
		assertTrue(detail().revealScreen() == keys);
		assertTrue(manager.walletOpen(walletId));
		WalletScreensRig.type(keys, WALLET);
		await(() -> detail().revealScreen() == null);
		quiet();
		assertFalse("the key prompt was answered by its own request",
				keys.isShowing());
		assertFalse(phraseAnywhere());
	}

	@Test
	public void aLateKeyAnswerLeavesAShowingPhrasePromptAlone()
			throws Exception {
		openWithPassword();
		WalletPasswordScreen keys = askKeys();
		kit.holdCrypto();
		WalletScreensRig.type(keys, WALLET);
		WalletScreensRig.settle();
		assertTrue(keys.isShowing());
		keys.dialog.cancel();
		WalletScreensRig.settle();
		assertNull(detail().revealScreen());
		WalletPasswordScreen phrase = askPhrase();
		kit.releaseCrypto();
		quiet();
		assertTrue("the phrase prompt still waits for its password",
				phrase.isShowing());
		assertTrue(detail().revealScreen() == phrase);
		assertFalse(phraseAnywhere());
		Event<XmrWalletManager.KeyReveal> left =
				manager.getKeyReveal().getValue();
		assertTrue("no key answer is left to be shown",
				left == null || left.getIfNotHandled() == null);
		WalletScreensRig.type(phrase, WALLET);
		await(() -> host.shown() instanceof XmrRecoveryPhraseFragment);
		quiet();
		assertTrue("the words are shown", wordsShown(host.shown()) >= 25);
	}

	@Test
	public void aNewWalletStillShowsItsRecoveryPhrase() throws Exception {
		VaultViewModelRig.invoke(list(), "showCreateDialog", new Class<?>[0]);
		WalletScreensRig.settle();
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull(d);
		((android.widget.EditText) d.findViewById(R.id.vt_create_name))
				.setText("Spare");
		((android.widget.EditText) d.findViewById(R.id.vt_create_password))
				.setText(WALLET);
		((android.widget.EditText) d.findViewById(R.id.vt_create_confirm))
				.setText(WALLET);
		d.findViewById(R.id.vt_create_confirm_button).performClick();
		await(() -> host.shown() instanceof XmrRecoveryPhraseFragment);
		quiet();
		assertTrue("the words are shown", wordsShown(host.shown()) >= 25);
		assertFalse(kit.seedHeld());
	}

	@Test
	public void aNewWalletTheListDidNotAskForShowsNoPhrase() throws Exception {
		list();
		manager.createWallet("Spare", WALLET.toCharArray());
		nothingRevealed();
		list();
	}

	@Test
	public void leavingTheListWhileThePasswordIsCheckedClosesTheWallet()
			throws Exception {
		tapWallet();
		WalletPasswordScreen prompt = prompt();
		Object before = kit.view();
		kit.hold();
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		list().requireView().findViewById(R.id.xmr_list_back).performClick();
		WalletScreensRig.settle();
		assertFalse(host.shown() instanceof XmrWalletFragment);
		kit.release();
		await(() -> kit.viewOpenedAfter(before));
		closed();
		quiet();
		assertFalse(manager.isSessionValid());
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void anEarlierCheckDoesNotAnswerALaterPrompt() throws Exception {
		tapWallet();
		WalletPasswordScreen first = prompt();
		Object before = kit.view();
		kit.hold();
		WalletScreensRig.type(first, WALLET);
		WalletScreensRig.settle();
		first.dialog.cancel();
		WalletScreensRig.settle();
		tapWallet();
		WalletPasswordScreen second = prompt();
		kit.release();
		await(() -> kit.viewOpenedAfter(before));
		closed();
		quiet();
		assertFalse("the earlier check opens no wallet screen",
				walletScreenAnywhere());
		assertTrue("the later prompt still waits for its password",
				second.isShowing());
		WalletScreensRig.type(second, WALLET);
		await(() -> host.shown() instanceof XmrWalletDetailFragment);
		assertTrue(manager.walletOpen(walletId));
	}

	@Test
	public void aClosedWalletScreenDrawsNoBalanceHistoryOrAddress()
			throws Exception {
		openWithPassword();
		XmrWalletDetailFragment screen = detail();
		kit.hold();
		manager.closeSession();
		assertFalse(manager.walletOpen(walletId));
		TextView balance = screen.requireView().findViewById(
				R.id.xmr_balance_value);
		balance.setText("");
		VaultViewModelRig.invoke(screen, "renderStatus",
				new Class<?>[] {com.professor.zerion.android.vault.wallet.xmr
						.XmrSyncStatus.class},
				com.professor.zerion.android.vault.wallet.xmr.XmrSyncStatus.of(
						com.professor.zerion.android.vault.wallet.xmr
								.XmrSyncState.SYNCED));
		assertEquals("", balance.getText().toString());
		VaultViewModelRig.invoke(screen, "renderHistory",
				new Class<?>[] {java.util.List.class},
				java.util.Collections.singletonList(
						com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo
								.pendingOutgoing("aa", 1L, 2L, 3L)));
		ViewGroup rows = screen.requireView().findViewById(
				R.id.xmr_history_container);
		assertEquals(0, rows.getChildCount());
		@SuppressWarnings("unchecked")
		androidx.lifecycle.MutableLiveData<Event<com.professor.zerion.android
				.vault.wallet.xmr.XmrReceiveAddress>> receive =
				(androidx.lifecycle.MutableLiveData<Event<com.professor.zerion
						.android.vault.wallet.xmr.XmrReceiveAddress>>)
						VaultViewModelRig.field(manager, "receiveAddress");
		receive.setValue(new Event<>(
				new com.professor.zerion.android.vault.wallet.xmr
						.XmrReceiveAddress(walletId, 0, XmrScreenKit.DESTINATION,
						null, 0L, null)));
		WalletScreensRig.settle();
		assertNull(shownAddress());
		kit.release();
		closed();
	}

	@Test
	public void aTurnedScreenKeepsTheWalletThatWasOpenedWithItsPassword()
			throws Exception {
		openWithPassword();
		controller.recreate();
		host = controller.get();
		quiet();
		assertEquals(1, WalletScreensRig.built(XmrViewModel.class));
		detail();
		assertTrue(manager.walletOpen(walletId));
		WalletScreensRig.back(host);
		list();
		assertFalse(walletScreenAnywhere());
		closed();
	}

	private static void setField(Object target, String name, Object value)
			throws Exception {
		java.lang.reflect.Field f = target.getClass().getDeclaredField(name);
		f.setAccessible(true);
		f.set(target, value);
	}

	private FakeMoneroEngine.FakePrepared askToSend() throws Exception {
		kit.stopSendClock();
		FakeMoneroEngine.FakePrepared staged = kit.stageSend();
		XmrWalletDetailFragment screen = detail();
		setField(screen, "synced", true);
		setField(screen, "unlockedAtomic", 5_000_000_000_000L);
		VaultViewModelRig.invoke(screen, "onSendContinue",
				new Class<?>[] {String.class, String.class, long.class},
				XmrScreenKit.DESTINATION, "1", 1_000_000_000_000L);
		WalletScreensRig.settle();
		return staged;
	}

	private static android.app.Dialog sendScreen() {
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull("a send screen is shown", d);
		assertTrue("the send screen is showing", d.isShowing());
		return d;
	}

	@Nullable
	private static String pill() {
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		if (d == null || !d.isShowing()) return null;
		TextView t = d.findViewById(R.id.xr_frame_pill);
		return t == null ? null : t.getText().toString();
	}

	private String text(int res) {
		return host.getString(res);
	}

	private void authorizeShown() {
		android.app.Dialog d = sendScreen();
		assertEquals(text(R.string.xr_review_pill_before), pill());
		android.widget.EditText pw = d.findViewById(R.id.review_password);
		assertEquals("no typed password is kept", "",
				pw.getText().toString());
	}

	private void authorize() throws Exception {
		authorizeShown();
		android.app.Dialog d = sendScreen();
		((android.widget.EditText) d.findViewById(R.id.review_password))
				.setText(WALLET);
		d.findViewById(R.id.vt_frame_primary).performClick();
		await(() -> kit.sendKind() == XmrSendUiState.Kind.REVIEW);
		WalletScreensRig.settle();
		assertEquals(text(R.string.xr_review_pill_open), pill());
	}

	private void confirm() {
		sendScreen().findViewById(R.id.vt_frame_primary).performClick();
	}

	private boolean sentShown() {
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		if (d == null || !d.isShowing()) return false;
		TextView headline = d.findViewById(R.id.wtx_sent_headline);
		TextView amount = d.findViewById(R.id.wtx_sent_amount);
		return headline != null && amount != null
				&& text(R.string.wallet_xmr_send_sent).equals(
						headline.getText().toString())
				&& amount.getText().toString().contains("1");
	}

	private boolean progressShown() {
		android.app.Dialog d = ShadowDialog.getLatestDialog();
		return d != null && d.isShowing()
				&& d.findViewById(R.id.vt_progress_label) != null;
	}

	private void turn() throws Exception {
		controller.recreate();
		host = controller.get();
		WalletScreensRig.settle();
		assertEquals(1, WalletScreensRig.built(XmrViewModel.class));
		detail();
		assertTrue(manager.walletOpen(walletId));
	}

	private static java.util.concurrent.CountDownLatch holdRelay(
			FakeMoneroEngine.FakePrepared staged,
			java.util.concurrent.CountDownLatch go) {
		java.util.concurrent.CountDownLatch entered =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicBoolean once =
				new java.util.concurrent.atomic.AtomicBoolean();
		staged.onInspect = () -> {
			if (!once.compareAndSet(false, true)) return;
			entered.countDown();
			try {
				go.await(60, java.util.concurrent.TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		};
		return entered;
	}

	@Test
	public void aTurnedScreenWhileSendingShowsTheSentScreenAndSendsOnce()
			throws Exception {
		openWithPassword();
		FakeMoneroEngine.FakePrepared staged = askToSend();
		authorize();
		java.util.concurrent.CountDownLatch go =
				new java.util.concurrent.CountDownLatch(1);
		try {
			java.util.concurrent.CountDownLatch entered =
					holdRelay(staged, go);
			confirm();
			assertTrue(entered.await(20, java.util.concurrent.TimeUnit.SECONDS));
			await(() -> kit.sendKind() == XmrSendUiState.Kind.RELAYING);
			assertTrue("the sending screen is shown", progressShown());
			turn();
			assertTrue("the turned screen still shows the sending step",
					progressShown());
		} finally {
			go.countDown();
		}
		await(this::sentShown);
		quiet();
		assertTrue(sentShown());
		assertEquals(XmrSendUiState.Kind.SUCCESS, kit.sendKind());
		assertEquals("the payment was handed to the network once", 1,
				staged.commits);
		assertTrue(manager.walletOpen(walletId));
	}

	@Test
	public void aTurnedScreenAfterTheSendStillShowsTheSentScreen()
			throws Exception {
		openWithPassword();
		FakeMoneroEngine.FakePrepared staged = askToSend();
		authorize();
		confirm();
		await(this::sentShown);
		turn();
		quiet();
		assertTrue("the sent screen is shown again", sentShown());
		assertEquals(XmrSendUiState.Kind.SUCCESS, kit.sendKind());
		assertEquals(1, staged.commits);
		sendScreen().findViewById(R.id.vt_frame_primary).performClick();
		quiet();
		assertFalse(sentShown());
		turn();
		quiet();
		assertFalse("a finished send is not shown again", sentShown());
		assertEquals(1, staged.commits);
		WalletScreensRig.back(host);
		list();
		closed();
	}

	@Test
	public void aTurnedScreenKeepsThePasswordAndReviewStepsButNoTypedPassword()
			throws Exception {
		openWithPassword();
		FakeMoneroEngine.FakePrepared staged = askToSend();
		authorizeShown();
		((android.widget.EditText) sendScreen().findViewById(
				R.id.review_password)).setText(WALLET);
		turn();
		authorize();
		turn();
		quiet();
		assertEquals(XmrSendUiState.Kind.REVIEW, kit.sendKind());
		android.app.Dialog review = sendScreen();
		assertEquals(text(R.string.xr_review_pill_open), pill());
		assertEquals(View.VISIBLE,
				review.findViewById(R.id.review_til_password).getVisibility());
		android.widget.EditText pw = review.findViewById(R.id.review_password);
		assertEquals("no typed password is kept", "", pw.getText().toString());
		pw.setText(WALLET);
		confirm();
		await(this::sentShown);
		quiet();
		assertTrue(sentShown());
		assertEquals(1, staged.commits);
	}

	@Test
	public void backWhileSendingStillCancelsTheSendAndClosesTheWallet()
			throws Exception {
		openWithPassword();
		FakeMoneroEngine.FakePrepared staged = askToSend();
		authorize();
		java.util.concurrent.CountDownLatch go =
				new java.util.concurrent.CountDownLatch(1);
		try {
			java.util.concurrent.CountDownLatch entered =
					holdRelay(staged, go);
			confirm();
			assertTrue(entered.await(20, java.util.concurrent.TimeUnit.SECONDS));
			await(() -> kit.sendKind() == XmrSendUiState.Kind.RELAYING);
			WalletScreensRig.back(host);
			list();
			assertFalse(walletScreenAnywhere());
		} finally {
			go.countDown();
		}
		await(() -> kit.sendKind() == XmrSendUiState.Kind.CANCELLED);
		closed();
		quiet();
		assertEquals(XmrSendUiState.Kind.CANCELLED, kit.sendKind());
		assertFalse(sentShown());
		list();
		assertFalse(walletScreenAnywhere());
		assertEquals("the payment left behind is not handed to the network", 0,
				staged.commits);
	}

	@Test
	public void aReviewCancelledByTheManagerClosesAndWipesTheKeptPassword()
			throws Exception {
		openWithPassword();
		FakeMoneroEngine.FakePrepared staged = askToSend();
		authorize();
		XmrWalletDetailFragment screen = detail();
		java.lang.reflect.Field held = XmrWalletDetailFragment.class
				.getDeclaredField("heldSendPassword");
		held.setAccessible(true);
		char[] kept = (char[]) held.get(screen);
		assertNotNull("the password typed before the review is kept", kept);
		assertEquals(WALLET, new String(kept));
		android.app.Dialog review = sendScreen();
		manager.cancelSend();
		await(() -> kit.sendKind() == XmrSendUiState.Kind.CANCELLED);
		quiet();
		assertFalse("the review is closed", review.isShowing());
		assertNull(pill());
		assertNull("the kept password is dropped", held.get(screen));
		assertEquals("the kept password is wiped",
				new String(new char[WALLET.length()]), new String(kept));
		assertEquals(0, staged.commits);
		detail();
		await(() -> manager.walletOpen(walletId));
	}

	@Test
	public void aRebuiltActivityDoesNotBringTheWalletScreenBack()
			throws Exception {
		openWithPassword();
		android.os.Bundle state = new android.os.Bundle();
		controller.saveInstanceState(state).pause().stop().destroy();
		closed();
		controller = org.robolectric.Robolectric.buildActivity(
				WalletScreensRig.Host.class).setup(state);
		host = controller.get();
		quiet();
		assertFalse(host.shown() instanceof XmrWalletDetailFragment);
		closed();
		assertNull(shownAddress());
	}

	@Test
	public void aWalletScreenRemovedByAnotherRouteClosesTheSession()
			throws Exception {
		openWithPassword();
		host.getSupportFragmentManager().popBackStackImmediate(null,
				androidx.fragment.app.FragmentManager
						.POP_BACK_STACK_INCLUSIVE);
		WalletScreensRig.settle();
		assertFalse(walletScreenAnywhere());
		closed();
	}

	@Test
	public void theReviewAndTheSentScreenShowTheAmountAtThePriceOfTheReview()
			throws Exception {
		openWithPassword();
		XmrWalletDetailFragment screen = detail();
		price(screen, new com.professor.zerion.android.vault.wallet.xmr
				.XmrPrice.Rates(150.0, 140.0), System.currentTimeMillis());
		XmrSendUiState.Review review = new XmrSendUiState.Review(
				2_500_000_000_000L, XmrScreenKit.DESTINATION,
				com.professor.zerion.android.vault.wallet.xmr.MoneroEngine
						.AddressKind.STANDARD, 1_000_000L,
				2_500_001_000_000L, 1, "");
		setField(screen, "lastReview", review);
		VaultViewModelRig.invoke(screen, "showReviewDialog",
				new Class<?>[] {XmrSendUiState.Review.class}, review);
		WalletScreensRig.settle();
		TextView about = sendScreen().findViewById(
				R.id.xr_review_amount_about);
		assertEquals(View.VISIBLE, about.getVisibility());
		assertEquals("≈ 375.00 USD", about.getText().toString());
		setField(screen, "sendRates",
				new com.professor.zerion.android.vault.wallet.xmr.XmrPrice
						.Rates(900.0, 800.0));
		VaultViewModelRig.invoke(screen, "showSendResult",
				new Class<?>[] {WalletTxSentScreen.Kind.class, String.class,
						String.class, String.class, java.util.List.class,
						Runnable.class, String.class, Runnable.class},
				WalletTxSentScreen.Kind.SENT, "Sent", "2.5 XMR", "",
				null, (Runnable) () -> {
				}, null, null);
		WalletScreensRig.settle();
		ViewGroup rows = sendScreen().findViewById(R.id.wtx_sent_rows);
		View line = rows.findViewWithTag(WalletTxRows.ROW_ABOUT);
		assertNotNull("the sent screen keeps the line of the review", line);
		assertEquals("≈ 375.00 USD",
				((TextView) line).getText().toString());
		assertEquals(rows.indexOfChild(rows.findViewWithTag(
				WalletTxRows.ROW_AMOUNT)) + 1, rows.indexOfChild(line));
	}

	private void price(XmrWalletDetailFragment screen,
			com.professor.zerion.android.vault.wallet.xmr.XmrPrice.Rates r,
			long at) throws Exception {
		setField(screen, "sendRates", r);
		setField(manager, "priceAge", com.professor.zerion.android.vault
				.wallet.PriceAge.of(r, at));
	}

	@Test
	public void aSendWithAnOldPriceShowsNoCurrencyLine() throws Exception {
		openWithPassword();
		XmrWalletDetailFragment screen = detail();
		com.professor.zerion.android.vault.wallet.xmr.XmrPrice.Rates old =
				new com.professor.zerion.android.vault.wallet.xmr.XmrPrice
						.Rates(150.0, 140.0);
		price(screen, old, System.currentTimeMillis() - 21L * 60L * 1000L);
		XmrSendUiState.Review review = new XmrSendUiState.Review(
				2_500_000_000_000L, XmrScreenKit.DESTINATION,
				com.professor.zerion.android.vault.wallet.xmr.MoneroEngine
						.AddressKind.STANDARD, 1_000_000L,
				2_500_001_000_000L, 1, "");
		setField(screen, "lastReview", review);
		VaultViewModelRig.invoke(screen, "showReviewDialog",
				new Class<?>[] {XmrSendUiState.Review.class}, review);
		WalletScreensRig.settle();
		assertEquals(View.GONE, sendScreen().findViewById(
				R.id.xr_review_amount_about).getVisibility());
		VaultViewModelRig.invoke(screen, "showSendResult",
				new Class<?>[] {WalletTxSentScreen.Kind.class, String.class,
						String.class, String.class, java.util.List.class,
						Runnable.class, String.class, Runnable.class},
				WalletTxSentScreen.Kind.SENT, "Sent", "2.5 XMR", "",
				null, (Runnable) () -> {
				}, null, null);
		WalletScreensRig.settle();
		ViewGroup rows = sendScreen().findViewById(R.id.wtx_sent_rows);
		assertNotNull(rows.findViewWithTag(WalletTxRows.ROW_AMOUNT));
		assertNull(rows.findViewWithTag(WalletTxRows.ROW_ABOUT));
	}

	@Test
	public void aSendWithoutAKnownPriceShowsNoCurrencyLine() throws Exception {
		openWithPassword();
		XmrWalletDetailFragment screen = detail();
		setField(screen, "sendRates", null);
		XmrSendUiState.Review review = new XmrSendUiState.Review(
				2_500_000_000_000L, XmrScreenKit.DESTINATION,
				com.professor.zerion.android.vault.wallet.xmr.MoneroEngine
						.AddressKind.STANDARD, 1_000_000L,
				2_500_001_000_000L, 1, "");
		setField(screen, "lastReview", review);
		VaultViewModelRig.invoke(screen, "showReviewDialog",
				new Class<?>[] {XmrSendUiState.Review.class}, review);
		WalletScreensRig.settle();
		assertEquals(View.GONE, sendScreen().findViewById(
				R.id.xr_review_amount_about).getVisibility());
		setField(screen, "sendRates",
				new com.professor.zerion.android.vault.wallet.xmr.XmrPrice
						.Rates(150.0, 140.0));
		VaultViewModelRig.invoke(screen, "showSendResult",
				new Class<?>[] {WalletTxSentScreen.Kind.class, String.class,
						String.class, String.class, java.util.List.class,
						Runnable.class, String.class, Runnable.class},
				WalletTxSentScreen.Kind.SENT, "Sent", "2.5 XMR", "",
				null, (Runnable) () -> {
				}, null, null);
		WalletScreensRig.settle();
		ViewGroup rows = sendScreen().findViewById(R.id.wtx_sent_rows);
		assertNotNull(rows.findViewWithTag(WalletTxRows.ROW_AMOUNT));
		assertNull(rows.findViewWithTag(WalletTxRows.ROW_ABOUT));
	}
}
