package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.lifecycle.LiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthOpenPasswordTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final EthAddress OTHER =
			EthAddress.parse("0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359");
	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	private VaultViewModelRig rig;
	private EthWalletManager manager;
	private EthViewModel vm;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		manager = new EthWalletManager(rig.vault.manager, rig.store, () -> 0);
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run);
		vm.setupSection(false, SECTION.toCharArray());
		idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private EthAddress shownFor(String walletId) {
		EthViewModel.Receive r = taken(vm.getReceive());
		if (r == null) return null;
		assertEquals(walletId, r.walletId);
		return r.address;
	}

	private String restored(String password) {
		vm.restore("Restored", WORDS.toCharArray(), password.toCharArray(),
				null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		assertNull(taken(vm.getError()));
		return c.walletId;
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
		idle();
	}

	@Test
	public void aWalletWithAPasswordDoesNotOpenWithoutIt() {
		String id = restored(WALLET);
		vm.open(id, null);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_password_needed),
				taken(vm.getError()));
		assertNull(taken(vm.getOpened()));
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
		vm.open(id, new char[0]);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_password_needed),
				taken(vm.getError()));
		assertNull(taken(vm.getOpened()));
		assertNull(manager.openWalletId());
	}

	@Test
	public void aWrongPasswordIsRefusedWithTheSameMessageAsABitcoinWallet() {
		String id = restored(WALLET);
		char[] wrong = "not-the-one".toCharArray();
		vm.open(id, wrong);
		idle();
		assertEquals(Integer.valueOf(R.string.wallet_wrong_password),
				taken(vm.getError()));
		assertArrayEquals(new char[11], wrong);
		assertNull(taken(vm.getOpened()));
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
		assertNull(vm.getBalances().getValue());
		assertTrue("a wrong wallet password does not lock the section",
				vm.sectionOpen());
		char[] right = WALLET.toCharArray();
		vm.open(id, right);
		idle();
		assertNull(taken(vm.getError()));
		assertEquals(id, taken(vm.getOpened()));
		assertArrayEquals(new char[11], right);
		assertEquals(id, vm.openWalletId());
	}

	@Test
	public void everyOpenAsksAgainAfterTheWalletWasClosed() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		assertEquals(id, taken(vm.getOpened()));
		vm.close();
		idle();
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
		vm.open(id, null);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_password_needed),
				taken(vm.getError()));
		assertNull(taken(vm.getOpened()));
		assertNull(manager.openWalletId());
		vm.open(id, WALLET.toCharArray());
		idle();
		assertEquals(id, taken(vm.getOpened()));
	}

	@Test
	public void receiveShowsTheAddressCheckedAtOpenAndAsksNothing() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		assertEquals(id, taken(vm.getOpened()));
		vm.showReceive(id);
		idle();
		assertNull(taken(vm.getError()));
		assertEquals(OWN, shownFor(id));
	}

	@Test
	public void afterCloseReceiveShowsNothingUntilTheWalletIsOpenedAgain() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		vm.close();
		idle();
		vm.showReceive(id);
		idle();
		assertEquals(Integer.valueOf(R.string.wpw_eth_open_again),
				taken(vm.getError()));
		assertNull(taken(vm.getReceive()));
		vm.open(id, WALLET.toCharArray());
		idle();
		vm.showReceive(id);
		idle();
		assertEquals(OWN, shownFor(id));
	}

	@Test
	public void afterTheSectionLocksNothingOfTheOpenIsHeld() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		vm.showReceive(id);
		idle();
		assertNotNull(vm.getReceive().getValue());
		vm.lockSection();
		idle();
		assertNull(vm.getReceive().getValue());
		assertNull(vm.getOpened().getValue());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.openWalletId());
		vm.unlockSection(SECTION.toCharArray());
		idle();
		assertTrue(vm.sectionOpen());
		assertNull(manager.openWalletId());
		vm.showReceive(id);
		idle();
		assertEquals(Integer.valueOf(R.string.wpw_eth_open_again),
				taken(vm.getError()));
		assertNull(vm.getReceive().getValue());
	}

	@Test
	public void afterTheVaultLocksNothingOfTheOpenIsHeld() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		vm.showReceive(id);
		idle();
		assertNotNull(vm.getReceive().getValue());
		lockVault();
		assertNull(vm.getReceive().getValue());
		assertNull(vm.getOpened().getValue());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.openWalletId());
		rig.vault.unlocked = true;
		vm.unlockSection(SECTION.toCharArray());
		idle();
		assertTrue(vm.sectionOpen());
		assertNull(manager.openWalletId());
		vm.showReceive(id);
		idle();
		assertEquals(Integer.valueOf(R.string.wpw_eth_open_again),
				taken(vm.getError()));
		assertNull(vm.getReceive().getValue());
	}

	@Test
	public void aWalletWithoutAPasswordOpensDirectlyAndShowsReceive()
			throws Exception {
		String id = manager.restore("Restored", WORDS.toCharArray(), null,
				null);
		vm.open(id, null);
		idle();
		assertNull(taken(vm.getError()));
		assertEquals(id, taken(vm.getOpened()));
		vm.showReceive(id);
		idle();
		assertNull(taken(vm.getError()));
		assertEquals(OWN, shownFor(id));
	}

	@Test
	public void aStoredAddressThatDoesNotMatchTheKeysIsRefused()
			throws Exception {
		String id = restored(WALLET);
		new EthSettings(rig.store).saveWallet(id, "Restored", OTHER, null);
		char[] right = WALLET.toCharArray();
		vm.open(id, right);
		idle();
		assertEquals(Integer.valueOf(R.string.eth_error_address_mismatch),
				taken(vm.getError()));
		assertArrayEquals(new char[11], right);
		assertNull(taken(vm.getOpened()));
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
		vm.showReceive(id);
		idle();
		assertNull(taken(vm.getReceive()));
	}

	@Test
	public void aPasswordThatCannotBeHandedToTheWorkerIsWipedAtOnce() {
		EthViewModel closed = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, task -> {
					throw new java.util.concurrent.RejectedExecutionException();
				});
		char[] typed = WALLET.toCharArray();
		closed.open("any", typed);
		assertArrayEquals(new char[11], typed);
	}

	private static String source(String name) throws Exception {
		return new String(java.nio.file.Files.readAllBytes(
				java.nio.file.Paths.get("src/main/java/com/professor/zerion/"
						+ "android/vault/ui/" + name)),
				java.nio.charset.StandardCharsets.UTF_8);
	}

	private static String body(String s, String signature) {
		int i = s.indexOf(signature);
		assertTrue(signature, i >= 0);
		int open = s.indexOf('{', s.indexOf(')', i));
		int depth = 0;
		for (int k = open; k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return s.substring(open, k + 1);
		}
		throw new AssertionError("unbalanced");
	}

	@Test
	public void theReceiveButtonOpensNoPrompt() throws Exception {
		String s = source("EthWalletDetailFragment.java");
		String receive = body(s, "private void askReceive(");
		assertTrue(receive.contains("viewModel.showReceive(walletId)"));
		assertTrue(!receive.contains("askSecret")
				&& !receive.contains("Prompt")
				&& !receive.contains("WalletPasswordScreen"));
		assertEquals(1, s.split("viewModel\\.showReceive\\(", -1).length - 1);
	}

	@Test
	public void aTapOnAWalletGoesThroughThePasswordPrompt() throws Exception {
		String s = source("EthWalletFragment.java");
		assertTrue(s.contains("row.setOnClickListener(x -> openWallet(w));"));
		String open = body(s, "void openWallet(EthViewModel.WalletItem w)");
		assertTrue(open.contains("WalletPasswordScreen.forWallet("));
		assertTrue(open.contains("viewModel.open(w.id, entry.password)"));
		int direct = open.indexOf("viewModel.open(w.id, null)");
		assertTrue(open.contains("if (!w.hasPassword) {"));
		assertTrue(direct > open.indexOf("if (!w.hasPassword) {"));
		assertTrue(direct < open.indexOf("WalletPasswordScreen.forWallet("));
		assertEquals(2, s.split("viewModel\\.open\\(", -1).length - 1);
	}

	@Test
	public void afterCloseTheViewModelHoldsNothingOfTheWallet() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		vm.showReceive(id);
		idle();
		assertNotNull(vm.getBalances().getValue());
		assertNotNull(vm.getHistory().getValue());
		assertNotNull(vm.getShownAssets().getValue());
		assertNotNull(vm.getReceive().getValue());
		assertNotNull(vm.getOpened().getValue());
		vm.close();
		idle();
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertNull(vm.getShownAssets().getValue());
		assertNull(vm.getReceive().getValue());
		assertNull(vm.getOpened().getValue());
		assertNull(vm.openWalletId());
		assertNull(manager.openWalletId());
	}

	@Test
	public void aSectionRefreshQueuedBeforeTheCloseDoesNotBringTheWalletBack() {
		String id = restored(WALLET);
		java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
		boolean[] held = {false};
		EthViewModel slow = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, task -> {
					if (held[0]) queue.add(task);
					else task.run();
				});
		slow.refreshSection();
		idle();
		slow.open(id, WALLET.toCharArray());
		idle();
		assertEquals(id, slow.openWalletId());
		held[0] = true;
		slow.refreshSection();
		slow.close();
		assertNull(slow.openWalletId());
		Runnable refresh = queue.poll();
		assertNotNull(refresh);
		refresh.run();
		idle();
		while (!queue.isEmpty()) queue.poll().run();
		idle();
		assertNull(slow.openWalletId());
		assertNull(manager.openWalletId());
		assertNull(slow.getBalances().getValue());
	}

	@Test
	public void aViewModelThatIsClearedClosesItsWallet() {
		String id = restored(WALLET);
		vm.open(id, WALLET.toCharArray());
		idle();
		assertEquals(id, manager.openWalletId());
		vm.onCleared();
		idle();
		assertNull(manager.openWalletId());
		EthViewModel next = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, Runnable::run);
		next.refreshSection();
		idle();
		assertTrue(next.sectionOpen());
		assertNull(next.openWalletId());
		next.showReceive(id);
		idle();
		assertNull(next.getReceive().getValue());
	}

	@Test
	public void aReceiveAnswerThatArrivesAfterTheCloseIsNotKept() {
		String id = restored(WALLET);
		java.util.ArrayDeque<Runnable> queue = new java.util.ArrayDeque<>();
		boolean[] held = {false};
		EthViewModel slow = new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, task -> {
					if (held[0]) queue.add(task);
					else task.run();
				});
		slow.refreshSection();
		idle();
		slow.open(id, WALLET.toCharArray());
		idle();
		held[0] = true;
		slow.showReceive(id);
		slow.close();
		while (!queue.isEmpty()) queue.poll().run();
		idle();
		assertNull(slow.getReceive().getValue());
		assertNull(manager.openWalletId());
	}

	@Test
	public void anOpenPublishesTheWalletOnlyWhileItHoldsTheStateLock()
			throws Exception {
		String open = body(source("EthViewModel.java"),
				"long open(String walletId, @Nullable char[] password)")
				.replaceAll("\\s+", "");
		int locked = open.indexOf("synchronized(state){");
		int released = open.indexOf("}publishFiat();", locked);
		assertTrue(locked >= 0 && released > locked);
		String inside = open.substring(locked, released);
		for (String post : new String[] {"shownAssets.postValue(shown);",
				"balances.postValue(b);", "history.postValue(h);",
				"Event<String>ev=newEvent<>(walletId);",
				"announced=newAnnounced(ev,ticket);",
				"opened.postValue(ev);"}) {
			assertTrue(post, inside.contains(post));
			assertEquals(post, 1, open.split(java.util.regex.Pattern.quote(
					post), -1).length - 1);
		}
	}
}
