package com.professor.zerion.android.vault.ui;

import android.app.Application;
import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;
import com.professor.zerion.android.vault.wallet.swap.ThorTestWallets;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;

import androidx.lifecycle.LiveData;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapFlowLanesTest {

	private final Deque<Runnable> local = new ArrayDeque<>();
	private final Deque<Runnable> network = new ArrayDeque<>();
	private final Runnable[] hook = new Runnable[1];
	private int asks;
	private int hookAt;
	private ThorSwapTestKit kit;
	private Application app;
	private EthSwapViewModel vm;

	@Before
	public void setUp() throws Exception {
		kit = new ThorSwapTestKit();
		app = ApplicationProvider.getApplicationContext();
		VaultGate real = kit.rig.vault();
		VaultGate watched = new VaultGate() {
			@Override
			public boolean isUnlocked() {
				Runnable h = hook[0];
				if (h != null && ++asks >= hookAt) {
					hook[0] = null;
					h.run();
				}
				return real.isUnlocked();
			}

			@Override
			public boolean isLockedNow() {
				return real.isLockedNow();
			}

			@Override
			public long getLockGeneration() {
				return real.getLockGeneration();
			}

			@Override
			public void addLockListener(Runnable listener) {
				real.addLockListener(listener);
			}

			@Override
			public void removeLockListener(Runnable listener) {
				real.removeLockListener(listener);
			}
		};
		vm = new EthSwapViewModel(app, kit.service, watched, local::add,
				network::add);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private void run(Deque<Runnable> lane) {
		while (!lane.isEmpty()) lane.poll().run();
		idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private ThorSwapService.PreviewRequest preview() {
		return new ThorSwapService.PreviewRequest(kit.rig.walletId(),
				ThorAsset.ETH, new BigInteger("100000000000000000"),
				SwapAsset.of(ThorAsset.USDT));
	}

	private Object pendingInService() throws Exception {
		return ((AtomicReference<?>) VaultViewModelRig.field(kit.service,
				"pending")).get();
	}

	@Test
	public void storedSwapStateIsReadWhileNetworkWorkWaits() throws Exception {
		long ticket = vm.quote(kit.ethToUsdt());
		long status = vm.refreshStatus(kit.rig.walletId());
		vm.preview(preview());
		vm.loadDestinations(kit.rig.walletId());
		idle();
		assertEquals(4, network.size());
		assertEquals(0, local.size());
		EthSwapViewModel.Quote q = vm.getQuoting().getValue();
		assertNotNull(q);
		assertTrue(q.pending);
		assertEquals(ticket, q.request);

		vm.loadSettings();
		long listed = vm.loadRecords(kit.rig.walletId());
		char[] password = ThorTestWallets.password();
		long check = vm.checkWallet(ThorSwapTestKit.TARGET, password);
		assertEquals(3, local.size());
		assertEquals(4, network.size());
		run(local);
		assertNotNull(vm.getSettings().getValue());
		EthSwapViewModel.Records records = vm.getRecords().getValue();
		assertNotNull(records);
		assertEquals(listed, records.request);
		assertTrue(listed != status);
		EthSwapViewModel.WalletCheck checked = taken(vm.getWalletCheck());
		assertNotNull(checked);
		assertEquals(check, checked.request);
		assertNotNull(checked.wallet);
		assertArrayEquals(new char[password.length], password);
		assertEquals(0, kit.requests());
		assertEquals(4, network.size());
		assertTrue(vm.getQuoting().getValue().pending);
		assertNull(vm.getError().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
	}

	@Test
	public void aQuoteThatFailsIsShownInTheFormAndRaisesNoError()
			throws Exception {
		kit.unreachable();
		long ticket = vm.quote(kit.ethToUsdt());
		run(network);
		EthSwapViewModel.Quote q = vm.getQuoting().getValue();
		assertNotNull(q);
		assertFalse(q.pending);
		assertEquals(ticket, q.request);
		assertEquals(R.string.eth_swap_error_network_unreachable, q.error);
		assertTrue(EthErrorText.offersRetry(q.error));
		assertNull(vm.getError().getValue());
		assertNull(taken(vm.getReview()));
		assertNull(pendingInService());
	}

	@Test
	public void aQuoteAnsweredAfterTheFormChangedIsDroppedAndDiscarded()
			throws Exception {
		vm.quote(kit.ethToUsdt());
		vm.dropQuote();
		run(network);
		assertNull(vm.getQuoting().getValue());
		assertNull(taken(vm.getReview()));
		assertEquals(0, kit.requests());

		vm.quote(kit.ethToUsdt());
		boolean[] fired = new boolean[1];
		asks = 0;
		hookAt = 2;
		hook[0] = () -> {
			fired[0] = true;
			vm.dropQuote();
		};
		run(network);
		assertTrue(fired[0]);
		assertTrue(kit.requests() > 0);
		assertNull(vm.getQuoting().getValue());
		assertNull(taken(vm.getReview()));
		assertNull(vm.getError().getValue());
		assertNull(pendingInService());

		long first = vm.quote(kit.ethToUsdt());
		long second = vm.quote(kit.ethToUsdt());
		assertTrue(first != second);
		int before = kit.requests();
		network.poll().run();
		idle();
		assertEquals(before, kit.requests());
		assertNull(taken(vm.getReview()));
		run(network);
		ThorSwapService.Review r = taken(vm.getReview());
		assertNotNull(r);
		assertNull(vm.getQuoting().getValue());
		assertNotNull(pendingInService());
	}

	@Test
	public void aSwapCannotBeConfirmedTwiceAndBothSetsOfSecretsAreWiped()
			throws Exception {
		vm.quote(kit.ethToUsdt());
		run(network);
		ThorSwapService.Review r = taken(vm.getReview());
		assertNotNull(r);
		kit.moveOn();
		char[] first = ThorSwapTestKit.CREDENTIAL.clone();
		char[] second = ThorSwapTestKit.CREDENTIAL.clone();
		char[] secondPassword = "wallet-password".toCharArray();
		assertTrue(vm.confirm(r, first, null));
		assertFalse(vm.confirm(r, second, secondPassword));
		assertArrayEquals(new char[second.length], second);
		assertArrayEquals(new char[secondPassword.length], secondPassword);
		assertEquals(ThorSwapTestKit.CREDENTIAL[0], first[0]);
		assertEquals(1, network.size());
		idle();
		assertEquals(Boolean.TRUE, vm.getSending().getValue());
		run(network);
		assertArrayEquals(new char[first.length], first);
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertNotNull(taken(vm.getSent()));
		assertEquals(1, kit.rig.broadcasts());
	}

	@Test
	public void secretsAreWipedWhenALaneRefusesTheWork() throws Exception {
		vm.quote(kit.ethToUsdt());
		run(network);
		ThorSwapService.Review r = taken(vm.getReview());
		assertNotNull(r);
		Executor refusing = task -> {
			throw new RejectedExecutionException();
		};
		EthSwapViewModel closed = new EthSwapViewModel(app, kit.service,
				kit.rig.vault(), refusing, refusing);
		char[] password = ThorTestWallets.password();
		closed.checkWallet(ThorSwapTestKit.TARGET, password);
		assertArrayEquals(new char[password.length], password);
		char[] credential = ThorSwapTestKit.CREDENTIAL.clone();
		char[] wallet = "wallet-password".toCharArray();
		assertFalse(closed.confirm(r, credential, wallet));
		assertArrayEquals(new char[credential.length], credential);
		assertArrayEquals(new char[wallet.length], wallet);
		closed.quote(kit.ethToUsdt());
		idle();
		assertNull(closed.getQuoting().getValue());
		assertEquals(Boolean.FALSE, closed.getSending().getValue());
		assertEquals(0, kit.rig.broadcasts());

		char[] again = ThorSwapTestKit.CREDENTIAL.clone();
		assertFalse(closed.confirm(r, again, null));
		assertArrayEquals(new char[again.length], again);
	}

	@Test
	public void nothingOfEitherLaneIsPublishedAfterALock() throws Exception {
		vm.quote(kit.ethToUsdt());
		run(network);
		ThorSwapService.Review r = taken(vm.getReview());
		assertNotNull(r);
		kit.moveOn();
		char[] credential = ThorSwapTestKit.CREDENTIAL.clone();
		char[] password = ThorTestWallets.password();
		assertTrue(vm.confirm(r, credential, null));
		vm.refreshStatus(kit.rig.walletId());
		vm.quote(kit.ethToUsdt());
		vm.preview(preview());
		vm.loadSettings();
		vm.loadRecords(kit.rig.walletId());
		vm.checkWallet(ThorSwapTestKit.TARGET, password);
		idle();
		assertEquals(Boolean.TRUE, vm.getSending().getValue());
		int before = kit.requests();

		kit.rig.lock();
		assertArrayEquals(new char[credential.length], credential);
		assertArrayEquals(new char[password.length], password);
		run(local);
		run(network);
		assertEquals(before, kit.requests());
		assertEquals(0, kit.rig.broadcasts());
		assertNull(vm.getSettings().getValue());
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSent().getValue());
		assertNull(vm.getRecords().getValue());
		assertNull(vm.getWalletCheck().getValue());
		assertNull(vm.getPreviewed().getValue());
		assertNull(vm.getQuoting().getValue());
		assertNull(vm.getError().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertTrue(vm.lockedNow());
	}

	@Test
	public void savingTheSwapSettingsWaitsForNoNetworkWork() throws Exception {
		vm.loadSettings();
		run(local);
		assertNotNull(vm.getSettings().getValue());
		vm.quote(kit.ethToUsdt());
		vm.saveSettings(vm.getSettings().getValue());
		assertEquals(1, local.size());
		assertEquals(1, network.size());
		run(local);
		assertNotNull(vm.getSettings().getValue());
		assertNull(vm.getError().getValue());
		assertEquals(0, kit.requests());
	}
}
