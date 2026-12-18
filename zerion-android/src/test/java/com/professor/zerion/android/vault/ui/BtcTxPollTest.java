package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.vault.wallet.btc.BtcUiProbe;
import com.professor.zerion.android.vault.wallet.btc.BtcWallet;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class BtcTxPollTest {

	private static final String WALLET = "walletA";
	private static final long NOW = 1_765_800_000_000L;

	private static void set(Object target, String name, Object value)
			throws Exception {
		Class<?> c = target.getClass();
		while (c != null) {
			try {
				Field f = c.getDeclaredField(name);
				f.setAccessible(true);
				f.set(target, value);
				return;
			} catch (NoSuchFieldException e) {
				c = c.getSuperclass();
			}
		}
		throw new NoSuchFieldException(name);
	}

	private static void settle() throws Exception {
		VaultViewModelRig.settle();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static void open(VaultViewModel vm, BtcUiProbe.Net net)
			throws Exception {
		set(vm, "openBtc", net.open());
		set(vm, "currentWalletId", WALLET);
		vm.refreshBtcWallet();
		settle();
	}

	private static BtcWallet.TxSummary row(VaultViewModel vm, String txid) {
		List<BtcWallet.TxSummary> rows = vm.getBtcHistory().getValue();
		assertNotNull(rows);
		for (BtcWallet.TxSummary t : rows) {
			if (t.txid.equals(txid)) return t;
		}
		throw new AssertionError(txid);
	}

	private WalletTxView view(VaultViewModel vm, String txid) {
		return BtcTxViews.of(ApplicationProvider.getApplicationContext(),
				row(vm, txid), vm.btcTxDatesNow(), NOW);
	}

	@Test
	public void aPaymentThatConfirmsMovesToHistoryOnTheNormalPoll()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		BtcUiProbe.Net net = new BtcUiProbe.Net();
		String id = net.receive(100_000L, 0);
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		List<List<BtcWallet.TxSummary>> published = new ArrayList<>();
		vm.getBtcHistory().observeForever(published::add);
		open(vm, net);
		assertEquals(WalletTxView.Group.PENDING, view(vm, id).group);
		assertTrue(vm.btcTxDatesNow().firstSeenMs(id) > 0);
		int shown = published.size();
		vm.pollBtcWallet();
		settle();
		assertEquals(shown, published.size());
		net.tip(net.tip() + 1);
		vm.pollBtcWallet();
		settle();
		assertEquals(shown, published.size());
		net.confirm(id, net.tip());
		vm.pollBtcWallet();
		settle();
		assertEquals(shown + 1, published.size());
		assertEquals(WalletTxView.Group.HISTORY, view(vm, id).group);
		assertEquals(net.tip(), row(vm, id).height);
		assertEquals("1", view(vm, id).confirmations);
		vm.pollBtcWallet();
		settle();
		assertEquals(shown + 1, published.size());
		net.tip(net.tip() + 2);
		vm.pollBtcWallet();
		settle();
		assertEquals(shown + 2, published.size());
		assertEquals("3", view(vm, id).confirmations);
		vm.pollBtcWallet();
		settle();
		assertEquals(shown + 2, published.size());
	}

	@Test
	public void aBlockTimeIsKeptOnlyOnceItsBlockHasSixConfirmations()
			throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		BtcUiProbe.Net net = new BtcUiProbe.Net();
		int tip = net.tip();
		net.receive(50_000L, tip);
		net.receive(60_000L, tip - 5);
		net.blockTime(tip, 1_700_000_600L);
		net.blockTime(tip - 5, 1_700_000_000L);
		VaultViewModel vm = rig.newModel();
		rig.unlockWalletSection(vm, "section-pass");
		open(vm, net);
		vm.requestBtcBlockTime(tip);
		vm.requestBtcBlockTime(tip - 5);
		settle();
		assertEquals(1_700_000_600L, vm.btcTxDatesNow().blockSeconds(tip));
		assertEquals(1_700_000_000L,
				vm.btcTxDatesNow().blockSeconds(tip - 5));
		BtcWalletSettings.TxTimes kept = new BtcWalletSettings(rig.store)
				.txTimes(WALLET);
		assertEquals(0L, kept.blockTime(tip));
		assertEquals(1_700_000_000L, kept.blockTime(tip - 5));
		assertEquals(2, net.blockTimeReads());
		vm.refreshBtcWallet();
		settle();
		vm.requestBtcBlockTime(tip);
		settle();
		assertEquals(2, net.blockTimeReads());
		assertEquals(1_700_000_600L, vm.btcTxDatesNow().blockSeconds(tip));
		vm.closeBtcWallet();
		settle();
		assertEquals(0L, vm.btcTxDatesNow().blockSeconds(tip - 5));
		assertEquals(0L, vm.btcTxDatesNow().blockSeconds(tip));
		open(vm, net);
		assertEquals(1_700_000_000L,
				vm.btcTxDatesNow().blockSeconds(tip - 5));
		assertEquals(0L, vm.btcTxDatesNow().blockSeconds(tip));
		vm.requestBtcBlockTime(tip - 5);
		vm.requestBtcBlockTime(tip);
		settle();
		assertEquals(3, net.blockTimeReads());
		assertEquals(1_700_000_600L, vm.btcTxDatesNow().blockSeconds(tip));
	}

	@Test
	public void theRulesForRepublishingAndKeepingAreExact() {
		assertFalse(VaultViewModel.keepsBlockTime(5));
		assertTrue(VaultViewModel.keepsBlockTime(6));
		List<BtcWallet.TxSummary> rows = Arrays.asList(
				BtcUiProbe.row("a", 800_000, 5_000, 4,
						BtcWallet.STATE_CONFIRMED),
				BtcUiProbe.row("b", 0, 5_000, 0, BtcWallet.STATE_PENDING));
		assertEquals(4, VaultViewModel.confirmationsAt(rows, 800_000));
		assertEquals(0, VaultViewModel.confirmationsAt(rows, 800_001));
		assertEquals(0, VaultViewModel.confirmationsAt(null, 800_000));
		assertEquals(0, VaultViewModel.confirmationsAt(rows, 0));
		assertTrue(VaultViewModel.historyMoved("a:1;", "a:0;", 9, 9, rows));
		assertFalse(VaultViewModel.historyMoved("a:1;", "a:1;", 9, 9, rows));
		assertTrue(VaultViewModel.historyMoved("a:1;", "a:1;", 10, 9, rows));
		assertFalse(VaultViewModel.historyMoved("b:0;", "b:0;", 10, 9,
				Collections.singletonList(rows.get(1))));
		assertFalse(VaultViewModel.historyMoved("a:1;", "a:1;", 10, 9, null));
	}
}
