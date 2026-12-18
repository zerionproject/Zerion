package com.professor.zerion.android.vault.ui;

import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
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

	@Test
	public void theRecoveryPhraseScreenKeepsTheWalletOpenAndBackReturnsToIt()
			throws Exception {
		openWithPassword();
		manager.revealSeed(walletId, WALLET.toCharArray());
		await(() -> host.shown() instanceof XmrRecoveryPhraseFragment);
		quiet();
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
}
