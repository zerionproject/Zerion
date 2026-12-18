package com.professor.zerion.android.vault.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTx;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executor;

import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthWalletNavigationTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final String OWN =
			"0x9858EfFD232B4033E47d90003D41EC34EcaEda94";
	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	private VaultViewModelRig rig;
	private EthWalletManager manager;
	private EthViewModel vm;
	private final Deque<Runnable> queue = new ArrayDeque<>();
	private boolean held;
	private final Executor executor = task -> {
		if (held) queue.add(task);
		else task.run();
	};
	private ActivityController<WalletScreensRig.Host> controller;
	private WalletScreensRig.Host host;
	private String walletId;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		manager = new EthWalletManager(rig.vault.manager, rig.store, () -> 0);
		manager.setupCredential(EthViewModel.CREDENTIAL_PASSWORD,
				SECTION.toCharArray());
		assertTrue(manager.unlockSection(SECTION.toCharArray()));
		walletId = manager.restore("Savings", WORDS.toCharArray(),
				WALLET.toCharArray(), null);
		ThorSwapTestKit kit = new ThorSwapTestKit();
		WalletScreensRig.reset();
		WalletScreensRig.model(EthViewModel.class, () -> {
			vm = new EthViewModel(rig.app, manager, rig.store,
					rig.vault.manager, executor);
			return vm;
		});
		WalletScreensRig.model(EthSwapViewModel.class,
				() -> new EthSwapViewModel(rig.app, kit.service,
						kit.rig.vault(), Runnable::run));
		WalletScreensRig.model(VaultViewModel.class, rig::newModel);
		controller = WalletScreensRig.start();
		host = controller.get();
		host.showNextFragment(EthWalletFragment.newInstance());
		WalletScreensRig.settle();
	}

	@After
	public void tearDown() {
		WalletScreensRig.reset();
	}

	private void drain() {
		while (!queue.isEmpty()) queue.poll().run();
		WalletScreensRig.settle();
	}

	private EthWalletFragment list() {
		Fragment f = host.shown();
		assertTrue(String.valueOf(f), f instanceof EthWalletFragment);
		return (EthWalletFragment) f;
	}

	private EthWalletDetailFragment detail() {
		Fragment f = host.shown();
		assertTrue(String.valueOf(f), f instanceof EthWalletDetailFragment);
		return (EthWalletDetailFragment) f;
	}

	private void tapWallet() {
		ViewGroup rows = list().requireView().findViewById(
				R.id.eth_wallets_container);
		assertEquals(1, rows.getChildCount());
		rows.getChildAt(0).performClick();
		WalletScreensRig.settle();
	}

	private void openWithPassword() {
		tapWallet();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull(prompt);
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
	}

	private boolean walletScreenAnywhere() {
		return host.holds(EthWalletDetailFragment.class,
				EthWalletDetailFragment.TAG);
	}

	private void nothingOpen() {
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getShownAssets().getValue());
		assertNull(vm.getReceive().getValue());
	}

	private static int rowsOf(Fragment f, int id) {
		return ((ViewGroup) f.requireView().findViewById(id)).getChildCount();
	}

	@Test
	public void aTapAsksThePasswordAndAWrongOneOpensNothing() {
		tapWallet();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull("the tap shows the password prompt", prompt);
		assertTrue(prompt.isShowing());
		assertNull(manager.openWalletId());
		WalletScreensRig.type(prompt, "not-the-one");
		WalletScreensRig.settle();
		assertTrue(prompt.isShowing());
		assertEquals("Wrong password of wallet Savings.",
				WalletSecretTextTest.plain(WalletScreensRig.errorOf(prompt)));
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		assertEquals(walletId, vm.openWalletId());
		assertEquals("Savings", ((TextView) detail().requireView()
				.findViewById(R.id.eth_header_title)).getText().toString());
		assertTrue(rowsOf(detail(), R.id.eth_balance_rows) > 0);
		assertFalse(prompt.isShowing());
	}

	@Test
	public void theArrowReturnsToTheListAndNoWalletScreenComesBack() {
		openWithPassword();
		int entries = host.entries();
		detail().requireView().findViewById(R.id.eth_back).performClick();
		WalletScreensRig.settle();
		list();
		assertEquals("the arrow pops the wallet screen", entries - 1,
				host.entries());
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		WalletScreensRig.back(host);
		assertFalse(host.shown() instanceof EthWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void systemBackClosesTheWalletAndReturnsToTheList() {
		openWithPassword();
		assertEquals(walletId, manager.openWalletId());
		WalletScreensRig.back(host);
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		WalletScreensRig.back(host);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void openArrowOpenBackBackNeverRestoresAWalletScreen() {
		openWithPassword();
		detail().requireView().findViewById(R.id.eth_back).performClick();
		WalletScreensRig.settle();
		openWithPassword();
		detail();
		WalletScreensRig.back(host);
		list();
		nothingOpen();
		WalletScreensRig.back(host);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		vm.showReceive(walletId);
		WalletScreensRig.settle();
		assertNull(vm.getReceive().getValue());
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		WalletScreensRig.settle();
	}

	private static boolean showsText(View v, String text) {
		if (v instanceof TextView && ((TextView) v).getText().toString()
				.replace(" ", "").contains(text)) {
			return true;
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				if (showsText(g.getChildAt(i), text)) return true;
			}
		}
		return false;
	}

	@Test
	public void receiveShowsTheAddressWithoutAnotherPrompt() {
		openWithPassword();
		android.app.Dialog before =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		detail().requireView().findViewById(R.id.eth_btn_receive)
				.performClick();
		WalletScreensRig.settle();
		android.app.Dialog shown =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		assertTrue(shown != before);
		assertTrue(shown.isShowing());
		assertTrue(showsText(shown.getWindow().getDecorView(), OWN));
		assertNull(shown.findViewById(R.id.uw_pw_field));
	}

	@Test
	public void lockingTheSectionWhileTheWalletIsOpenLeavesTheWalletScreen() {
		openWithPassword();
		detail();
		vm.lockSection();
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		assertEquals(0, rowsOf(list(), R.id.eth_wallets_container));
	}

	@Test
	public void lockingTheVaultWhileTheWalletIsOpenLeavesTheWalletScreen() {
		openWithPassword();
		detail();
		lockVault();
		assertFalse(host.shown() instanceof EthWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aLockWhileTheAppIsInTheBackgroundLeavesTheWalletScreenOnReturn() {
		openWithPassword();
		detail();
		controller.pause().stop();
		lockVault();
		controller.restart().start().resume();
		WalletScreensRig.settle();
		assertFalse(host.shown() instanceof EthWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void lockingWhileThePromptIsOpenClosesThePromptAndOpensNothing() {
		tapWallet();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull(prompt);
		assertTrue(prompt.isShowing());
		vm.lockSection();
		WalletScreensRig.settle();
		assertFalse(prompt.isShowing());
		assertNull(list().openScreen());
		vm.unlockSection(SECTION.toCharArray());
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aPromptClosedWhileThePasswordIsCheckedOpensNothing() {
		tapWallet();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull(prompt);
		held = true;
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		assertEquals(1, queue.size());
		prompt.dialog.cancel();
		WalletScreensRig.settle();
		assertNull(list().openScreen());
		held = false;
		drain();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void anOpenTheListDidNotAskForIsClosedAgain() {
		list();
		vm.open(walletId, WALLET.toCharArray());
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aTurnedScreenKeepsTheWalletThatWasOpenedWithItsPassword() {
		openWithPassword();
		detail();
		controller.recreate();
		host = controller.get();
		WalletScreensRig.settle();
		assertEquals(1, WalletScreensRig.built(EthViewModel.class));
		assertEquals(walletId, vm.openWalletId());
		assertEquals(walletId, manager.openWalletId());
		assertTrue(rowsOf(detail(), R.id.eth_balance_rows) > 0);
		WalletScreensRig.back(host);
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aRebuiltActivityDoesNotBringTheWalletScreenBack() {
		openWithPassword();
		detail();
		android.os.Bundle state = new android.os.Bundle();
		controller.saveInstanceState(state).pause().stop().destroy();
		WalletScreensRig.settle();
		assertNull("the wallet closes with its screen",
				manager.openWalletId());
		controller = org.robolectric.Robolectric.buildActivity(
				WalletScreensRig.Host.class).setup(state);
		host = controller.get();
		WalletScreensRig.settle();
		assertEquals(2, WalletScreensRig.built(EthViewModel.class));
		assertFalse(host.shown() instanceof EthWalletDetailFragment);
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aWalletScreenRemovedByAnotherRouteClosesTheWallet() {
		openWithPassword();
		detail();
		host.getSupportFragmentManager().popBackStackImmediate(null,
				androidx.fragment.app.FragmentManager
						.POP_BACK_STACK_INCLUSIVE);
		WalletScreensRig.settle();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aWalletScreenWhoseWalletIsNotOpenDrawsNothing() {
		openWithPassword();
		EthWalletDetailFragment screen = detail();
		com.professor.zerion.android.vault.wallet.eth.EthBalances balances =
				vm.getBalances().getValue();
		assertNotNull(balances);
		assertTrue(rowsOf(screen, R.id.eth_balance_rows) > 0);
		vm.close();
		WalletScreensRig.settle();
		screen.renderBalances(balances);
		screen.renderHistory(java.util.Collections.emptyList());
		assertEquals(0, rowsOf(screen, R.id.eth_balance_rows));
		assertEquals(0, rowsOf(screen, R.id.eth_history_container));
		assertEquals("", ((TextView) screen.requireView().findViewById(
				R.id.eth_balance_status)).getText().toString());
		assertEquals(View.GONE, screen.requireView().findViewById(
				R.id.eth_history_empty).getVisibility());
	}

	@Test
	public void anOpenedWalletTheListDoesNotKnowIsClosedAgain()
			throws Exception {
		list();
		String unknown = manager.restore("Later", WORDS.toCharArray(), null,
				null);
		vm.open(unknown, null);
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void anOpenOfAnotherWalletThanTheOneAskedIsClosedAgain()
			throws Exception {
		String other = manager.restore("Other", WORDS.toCharArray(),
				"other-pass".toCharArray(), null);
		vm.loadWallets();
		WalletScreensRig.settle();
		ViewGroup rows = list().requireView().findViewById(
				R.id.eth_wallets_container);
		assertEquals(2, rows.getChildCount());
		rows.getChildAt(0).performClick();
		WalletScreensRig.settle();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull(prompt);
		String asked = ((TextView) rows.getChildAt(0).findViewById(
				R.id.wallet_row_name)).getText().toString();
		String notAsked = asked.equals("Other") ? walletId : other;
		String password = asked.equals("Other") ? WALLET : "other-pass";
		vm.open(notAsked, password.toCharArray());
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
		assertFalse(prompt.isShowing());
	}

	@Test
	public void closedPromptsAreForgotten() throws Exception {
		for (int i = 0; i < 4; i++) {
			tapWallet();
			WalletPasswordScreen prompt = list().openScreen();
			assertNotNull(prompt);
			prompt.dialog.cancel();
			WalletScreensRig.settle();
		}
		tapWallet();
		java.util.List<?> tracked = (java.util.List<?>)
				VaultViewModelRig.field(list(), "trackedDialogs");
		assertEquals(1, tracked.size());
	}

	private static android.app.Dialog latestPrompt() {
		android.app.Dialog d =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		assertNotNull(d);
		assertTrue(d.isShowing());
		assertNotNull(d.findViewById(R.id.uw_pw_field));
		return d;
	}

	private static void typeInto(android.app.Dialog d, String text) {
		((android.widget.EditText) d.findViewById(R.id.uw_pw_field))
				.setText(text);
		d.findViewById(R.id.uw_pw_primary).performClick();
		WalletScreensRig.settle();
	}

	private static String toast() {
		return WalletSecretTextTest.plain(String.valueOf(
				org.robolectric.shadows.ShadowToast.getTextOfLatestToast()));
	}

	@Test
	public void aWrongEntryAtTheUnlockPromptNamesTheEthereumWalletsSecret() {
		vm.lockSection();
		WalletScreensRig.settle();
		String tooMany = host.getString(R.string.wallet_auth_too_many);
		String last = null;
		int named = 0;
		for (int i = 0; i < 8 && vm.getSection().getValue()
				!= EthViewModel.Section.THROTTLED; i++) {
			typeInto(latestPrompt(), "not-the-one");
			last = toast();
			if (vm.getSection().getValue()
					!= EthViewModel.Section.THROTTLED) {
				assertEquals("Wrong Ethereum wallets password.", last);
				named++;
			}
		}
		assertTrue(named > 0);
		assertEquals(EthViewModel.Section.THROTTLED,
				vm.getSection().getValue());
		assertEquals("at the attempt limit the entry is not called wrong",
				tooMany, last);
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aWrongPasswordForTheRecoveryPhraseNamesTheWallet()
			throws Exception {
		openWithPassword();
		VaultViewModelRig.invoke(detail(), "askPhrase", new Class<?>[0]);
		WalletScreensRig.settle();
		typeInto(latestPrompt(), "not-the-one");
		assertEquals("Wrong password of wallet Savings.", toast());
		detail();
		assertEquals(walletId, vm.openWalletId());
	}

	@Test
	public void leavingTheListWhileThePasswordIsCheckedClosesTheWallet() {
		WalletScreensRig.stub("VaultDashboardFragment");
		tapWallet();
		WalletPasswordScreen prompt = list().openScreen();
		assertNotNull(prompt);
		held = true;
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		assertEquals(1, queue.size());
		list().requireView().findViewById(R.id.eth_list_back).performClick();
		WalletScreensRig.settle();
		assertFalse(host.shown() instanceof EthWalletFragment);
		held = false;
		drain();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void anEarlierCheckDoesNotAnswerALaterPrompt() {
		tapWallet();
		WalletPasswordScreen first = list().openScreen();
		assertNotNull(first);
		held = true;
		WalletScreensRig.type(first, WALLET);
		WalletScreensRig.settle();
		first.dialog.cancel();
		WalletScreensRig.settle();
		tapWallet();
		WalletPasswordScreen second = list().openScreen();
		assertNotNull(second);
		held = false;
		drain();
		assertFalse("the earlier check opens no wallet screen",
				walletScreenAnywhere());
		assertTrue("the later prompt still waits for its password",
				second.isShowing());
		nothingOpen();
		WalletScreensRig.type(second, WALLET);
		WalletScreensRig.settle();
		detail();
		assertEquals(walletId, vm.openWalletId());
	}

	@Test
	public void aSectionThatLocksAgainDropsTheDataOfTheOpenWallet() {
		openWithPassword();
		detail();
		assertNotNull(vm.getBalances().getValue());
		controller.pause().stop();
		manager.lockSection();
		vm.refreshSection();
		WalletScreensRig.settle();
		assertNull(vm.openWalletId());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getShownAssets().getValue());
		controller.restart().start().resume();
		WalletScreensRig.settle();
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aSectionThatLocksAgainOnTheWalletScreenLeavesNoWalletData() {
		openWithPassword();
		detail();
		manager.lockSection();
		vm.refreshSection();
		WalletScreensRig.settle();
		list();
		assertFalse(walletScreenAnywhere());
		nothingOpen();
	}

	@Test
	public void aTokenChangeAnsweredAfterTheWalletClosedPublishesNothing()
			throws Exception {
		openWithPassword();
		detail();
		held = true;
		vm.setTokenShown(walletId,
				com.professor.zerion.android.vault.wallet.WalletBalanceCache
						.Asset.DAI, false);
		vm.close();
		assertEquals(2, queue.size());
		Runnable change = queue.poll();
		Runnable closing = queue.poll();
		closing.run();
		change.run();
		WalletScreensRig.settle();
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getShownAssets().getValue());
		held = false;
		drain();
	}

	private EthSendPlan planOf(String id) throws Exception {
		EthAddress own = EthAddress.parse(OWN);
		EthAddress dest = EthAddress.parse(
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
		BigInteger half = new BigInteger("500000000000000000");
		BigInteger gwei = EthSendPlan.GWEI;
		return EthSendPlan.create(id, own, EthSendPlan.Purpose.ETH_TRANSFER,
				java.util.Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.ETH_TRANSFER, EthTx.mainnet(
						BigInteger.valueOf(3), gwei,
						gwei.multiply(BigInteger.valueOf(30)),
						EthSendPlan.GAS_PLAIN, dest, half, new byte[0]), null,
						dest, half, false)), null, null, null,
				java.util.EnumSet.noneOf(EthSendPlan.Warning.class), gwei);
	}

	@Test
	public void aSendAnsweredAfterTheWalletClosedPublishesNoHistory()
			throws Exception {
		openWithPassword();
		detail();
		held = true;
		vm.authorizeAndSend(planOf(walletId), "not-the-one".toCharArray(),
				"not-the-one".toCharArray());
		vm.close();
		assertEquals(2, queue.size());
		Runnable send = queue.poll();
		Runnable closing = queue.poll();
		closing.run();
		WalletScreensRig.settle();
		assertNull(vm.getHistory().getValue());
		send.run();
		WalletScreensRig.settle();
		assertNull(vm.getHistory().getValue());
		held = false;
		drain();
	}

	@SuppressWarnings("unchecked")
	private void put(String liveData, Object value) throws Exception {
		((androidx.lifecycle.MutableLiveData<Object>)
				VaultViewModelRig.field(vm, liveData)).setValue(value);
	}

	@Test
	public void closingTheWalletDropsItsUnshownResultsAndPhrase()
			throws Exception {
		openWithPassword();
		detail();
		controller.pause().stop();
		vm.revealPhrase(walletId, true, WALLET.toCharArray());
		WalletScreensRig.settle();
		Event<EthViewModel.Phrase> pending = vm.getPhrase().getValue();
		assertNotNull(pending);
		char[] words = ((EthViewModel.Phrase)
				VaultViewModelRig.field(pending, "content")).words;
		assertTrue(words.length > 0 && words[0] != '\0');
		String[] names = {"plan", "confirm", "sent", "tokens", "deleteCheck"};
		for (String n : names) put(n, new Event<>(n));
		vm.close();
		WalletScreensRig.settle();
		assertNull(vm.getPhrase().getValue());
		assertArrayEquals(new char[words.length], words);
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getConfirm().getValue());
		assertNull(vm.getSent().getValue());
		assertNull(vm.getTokens().getValue());
		assertNull(vm.getDeleteCheck().getValue());
		controller.restart().start().resume();
		WalletScreensRig.settle();
		assertFalse(walletScreenAnywhere());
	}

	@Test
	public void aSendResultOfAnotherWalletIsNotShown() throws Exception {
		openWithPassword();
		detail();
		android.app.Dialog before =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		put("sent", new Event<>(new EthViewModel.Sent(planOf("other"),
				EthUiProbe.result(EthJournal.State.SENT))));
		WalletScreensRig.settle();
		assertTrue(before == org.robolectric.shadows.ShadowDialog
				.getLatestDialog());
		put("sent", new Event<>(new EthViewModel.Sent(planOf(walletId),
				EthUiProbe.result(EthJournal.State.SENT))));
		WalletScreensRig.settle();
		assertTrue("the result of this wallet is shown",
				before != org.robolectric.shadows.ShadowDialog
						.getLatestDialog());
	}

	@Test
	public void aPhraseTheListDidNotAskForIsNotShown() throws Exception {
		list();
		android.app.Dialog before =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		vm.revealPhrase(walletId, true, WALLET.toCharArray());
		WalletScreensRig.settle();
		assertTrue(before == org.robolectric.shadows.ShadowDialog
				.getLatestDialog());
		Event<EthViewModel.Phrase> shown = vm.getPhrase().getValue();
		assertNotNull(shown);
		char[] words = ((EthViewModel.Phrase)
				VaultViewModelRig.field(shown, "content")).words;
		assertArrayEquals(new char[words.length], words);
	}

	private static void hints(View v, java.util.List<String> out) {
		if (v instanceof com.google.android.material.textfield
				.TextInputLayout) {
			CharSequence h = ((com.google.android.material.textfield
					.TextInputLayout) v).getHint();
			if (h != null) out.add(WalletSecretTextTest.plain(h));
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				hints(g.getChildAt(i), out);
			}
		}
	}

	@Test
	public void theReuseDialogSaysThatThePasswordIsTheOneOfTheBitcoinWallet()
			throws Exception {
		com.professor.zerion.android.vault.wallet.WalletRecord bitcoin =
				new com.professor.zerion.android.vault.wallet.WalletRecord(
						"btc-1", com.professor.zerion.android.vault.wallet
						.WalletCoin.BTC, "Coins", 0, true);
		VaultViewModelRig.invoke(list(), "showReuseDialog", new Class<?>[] {
				com.professor.zerion.android.vault.wallet.WalletRecord.class},
				bitcoin);
		WalletScreensRig.settle();
		android.app.Dialog d =
				org.robolectric.shadows.ShadowDialog.getLatestDialog();
		assertNotNull(d);
		assertTrue(d.isShowing());
		java.util.List<String> shown = new java.util.ArrayList<>();
		hints(d.getWindow().getDecorView(), shown);
		assertTrue(String.valueOf(shown),
				shown.contains("Password of Bitcoin wallet Coins"));
		assertFalse(String.valueOf(shown),
				shown.contains("Password of wallet Coins"));
	}
}
