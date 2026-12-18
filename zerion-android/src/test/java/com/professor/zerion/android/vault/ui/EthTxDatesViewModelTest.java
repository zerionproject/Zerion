package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.vault.wallet.eth.EthJournalStore;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.concurrent.atomic.AtomicLong;

import androidx.lifecycle.LiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthTxDatesViewModelTest {

	private static final long TIME = 1_700_000_000L;

	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private VaultViewModelRig rig;
	private EthUiProbe.Polls polls;
	private EthUiProbe.Net net;
	private EthWalletManager manager;
	private EthViewModel vm;
	private String id;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		polls = new EthUiProbe.Polls();
		net = new EthUiProbe.Net();
		manager = EthUiProbe.manager(rig.vault.manager, rig.store, net, polls,
				wall::get);
		vm = model();
		vm.setupSection(false, "section-pass".toCharArray());
		idle();
		vm.createNew("Main", null);
		idle();
		EthViewModel.Created c = taken(vm.getCreated());
		assertNotNull(c);
		id = c.walletId;
		vm.open(id, null);
		idle();
		vm.screenStarted(id);
		idle();
		polls.run(0);
		idle();
	}

	private EthViewModel model() {
		return new EthViewModel(rig.app, manager, rig.store,
				rig.vault.manager, Runnable::run);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	@Test
	public void aBlockDateIsReadOnceAndOnlyWhenItIsAskedFor() {
		int before = net.requests();
		assertEquals(0L, vm.txDatesNow().blockSeconds(900));
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		int after = net.requests();
		assertTrue(after > before);
		assertEquals(TIME, vm.txDatesNow().blockSeconds(900));
		assertEquals(TIME, vm.getTxDates().getValue().blockSeconds(900));
		assertFalse(vm.txDatesNow().reading(900));
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		assertEquals(after, net.requests());
		vm.requestBlockTime("another-wallet", BigInteger.valueOf(901));
		vm.requestBlockTime(id, BigInteger.valueOf(-1));
		idle();
		assertEquals(after, net.requests());
	}

	@Test
	public void aDateTheTwoSourcesDoNotAgreeOnStaysUnknown() {
		net.blockTimes(TIME, TIME + 30);
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		assertEquals(0L, vm.txDatesNow().blockSeconds(900));
		assertTrue(vm.txDatesNow().failed(900));
		assertFalse(vm.txDatesNow().reading(900));
		assertTrue(new EthJournalStore(rig.store).readBlockTimes(id)
				.isEmpty());
		net.blockTimes(TIME, TIME);
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		assertEquals(TIME, vm.txDatesNow().blockSeconds(900));
	}

	@Test
	public void aSettledBlockDateIsKeptInTheVaultAndNotAskedForAgain() {
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		assertEquals(Long.valueOf(TIME), new EthJournalStore(rig.store)
				.readBlockTimes(id).get(900L));
		vm.lockSection();
		idle();
		assertEquals(0L, vm.txDatesNow().blockSeconds(900));
		assertEquals(0L, vm.getTxDates().getValue().blockSeconds(900));
		vm.unlockSection("section-pass".toCharArray());
		idle();
		vm.open(id, null);
		idle();
		net.blockTimes(TIME + 99, TIME + 99);
		int before = net.requests();
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		idle();
		assertEquals(TIME, vm.txDatesNow().blockSeconds(900));
		assertEquals(before, net.requests());
	}

	@Test
	public void aLockedSectionShowsNoDateFromAnAnswerThatComesLate() {
		vm.requestBlockTime(id, BigInteger.valueOf(900));
		vm.lockSection();
		idle();
		assertEquals(0L, vm.txDatesNow().blockSeconds(900));
		assertFalse(vm.txDatesNow().reading(900));
		vm.requestBlockTime(id, BigInteger.valueOf(901));
		idle();
		assertEquals(0L, vm.txDatesNow().blockSeconds(901));
		assertFalse(vm.txDatesNow().reading(901));
	}
}
