package com.professor.zerion.android.vault.ui;

import android.app.Application;
import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Executor;

import androidx.lifecycle.LiveData;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapViewModelTest {

	private final Deque<Runnable> queue = new ArrayDeque<>();
	private final Executor executor = queue::add;
	private ThorSwapTestKit kit;
	private EthSwapViewModel vm;

	@Before
	public void setUp() throws Exception {
		kit = new ThorSwapTestKit();
		Application app = ApplicationProvider.getApplicationContext();
		vm = new EthSwapViewModel(app, kit.service, kit.rig.vault(), executor);
	}

	private void drain() {
		while (!queue.isEmpty()) queue.poll().run();
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private ThorSwapService.Review quote() {
		vm.quote(kit.ethToUsdt());
		drain();
		ThorSwapService.Review r = taken(vm.getReview());
		assertNotNull(r);
		return r;
	}

	@Test
	public void confirmedSwapIsJournalled() {
		ThorSwapService.Review r = quote();
		kit.moveOn();
		char[] cred = ThorSwapTestKit.CREDENTIAL.clone();
		vm.confirm(r, cred, null);
		drain();
		ThorSwapService.Sent sent = taken(vm.getSent());
		assertNotNull(sent);
		assertEquals(1, kit.rig.broadcasts());
		assertArrayEquals(new char[cred.length], cred);
		List<SwapJournal.Record> records = vm.getRecords().getValue();
		assertNotNull(records);
		assertEquals(1, records.size());
	}

	@Test
	public void lockWipesHeldCredentialsAndTheReview() {
		ThorSwapService.Review r = quote();
		kit.moveOn();
		char[] cred = ThorSwapTestKit.CREDENTIAL.clone();
		char[] pw = {'w', 'a', 'l', 'l'};
		vm.confirm(r, cred, pw);
		assertEquals(1, queue.size());
		kit.rig.lock();
		assertArrayEquals(new char[cred.length], cred);
		assertArrayEquals(new char[pw.length], pw);
		drain();
		assertEquals(0, kit.rig.broadcasts());
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSent().getValue());
		assertNull(vm.getRecords().getValue());
		assertNull(vm.getError().getValue());
		assertTrue(vm.lockedNow());
	}

	@Test
	public void lockDuringQuoteDropsTheReview() {
		vm.quote(kit.ethToUsdt());
		kit.rig.lock();
		drain();
		assertNull(taken(vm.getReview()));
		assertEquals(0, kit.requests());
	}

	@Test
	public void theListOfAssetsIsReadOnRequestAndDroppedOnLock() {
		long first = vm.loadDestinations(kit.rig.walletId());
		assertEquals(0, kit.requests());
		drain();
		EthSwapViewModel.Destinations d = vm.getDestinations().getValue();
		assertNotNull(d);
		assertEquals(kit.rig.walletId(), d.walletId);
		List<SwapAsset> assets = d.assets;
		assertNotNull(assets);
		assertEquals(5, assets.size());
		assertEquals(ThorAsset.BTC, assets.get(0).own);
		assertEquals(ThorAsset.USDT, assets.get(3).own);
		assertTrue(assets.get(4).isRune());
		assertTrue(kit.requests() > 0);

		assertEquals(first, d.request);

		kit.unreachable();
		long second = vm.loadDestinations(kit.rig.walletId());
		drain();
		EthSwapViewModel.Destinations failed = vm.getDestinations().getValue();
		assertNotNull(failed);
		assertNull(failed.assets);
		assertEquals(second, failed.request);
		assertTrue(second != first);

		vm.loadDestinations(kit.rig.walletId());
		kit.rig.lock();
		drain();
		assertNull(vm.getDestinations().getValue());
	}

	@Test
	public void refusalsAreShownAsText() {
		ThorSwapService.Review r = quote();
		vm.confirm(r, ThorSwapTestKit.CREDENTIAL.clone(), null);
		drain();
		assertEquals(Integer.valueOf(R.string.eth_swap_error_not_moving),
				taken(vm.getError()));
		assertEquals(0, kit.rig.broadcasts());
	}
}
