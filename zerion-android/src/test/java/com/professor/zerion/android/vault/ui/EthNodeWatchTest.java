package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthNodeStatus;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthNodeWatchTest {

	private VaultViewModelRig rig;
	private EthViewModel vm;
	private final List<EthNodeStatus> seen = new CopyOnWriteArrayList<>();
	private final List<String> threads = new CopyOnWriteArrayList<>();

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		EthWalletManager manager = new EthWalletManager(rig.vault.manager,
				rig.store, () -> 0);
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run);
		vm.setupSection(false, "section-pass".toCharArray());
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
	}

	private void note(EthNodeStatus s) {
		threads.add(Thread.currentThread().getName());
		seen.add(s);
	}

	private void awaitSeen(int n) throws Exception {
		long end = System.nanoTime() + 20_000_000_000L;
		while (seen.size() < n && System.nanoTime() < end) Thread.sleep(5);
		assertTrue(seen.size() >= n);
	}

	private static boolean watcherAlive() {
		for (Thread t : Thread.getAllStackTraces().keySet()) {
			if (t.getName().equals("EthNodeWatch") && t.isAlive()) return true;
		}
		return false;
	}

	private static void awaitNoWatcher() throws Exception {
		long end = System.nanoTime() + 20_000_000_000L;
		while (watcherAlive() && System.nanoTime() < end) Thread.sleep(5);
		assertFalse(watcherAlive());
	}

	@Test
	public void theStatusComesOffTheMainThreadAndKeepsComing()
			throws Exception {
		Runnable stop = vm.watchNodes(this::note, 10);
		awaitSeen(4);
		stop.run();
		awaitNoWatcher();
		int after = seen.size();
		Thread.sleep(60);
		assertEquals(after, seen.size());
		for (String name : threads) assertEquals("EthNodeWatch", name);
		EthNodeStatus first = seen.get(0);
		assertEquals(2, first.reads.size());
		assertEquals(EthEndpointConfig.defaultReads().get(0).url,
				first.reads.get(0).endpoint.url);
		assertNotNull(first.send);
		assertEquals(6, first.builtIn);
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(vm.getError().getValue());
	}

	@Test
	public void theWatchEndsByItselfWhenTheSectionLocks() throws Exception {
		vm.watchNodes(this::note, 10);
		awaitSeen(2);
		vm.lockSection();
		shadowOf(Looper.getMainLooper()).idle();
		awaitNoWatcher();
		int after = seen.size();
		Thread.sleep(60);
		assertEquals(after, seen.size());
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(vm.getError().getValue());
	}

	@Test
	public void aLockedSectionShowsNoStatusAndNoError() throws Exception {
		vm.lockSection();
		shadowOf(Looper.getMainLooper()).idle();
		Runnable stop = vm.watchNodes(this::note, 10);
		awaitNoWatcher();
		assertTrue(seen.isEmpty());
		stop.run();
		shadowOf(Looper.getMainLooper()).idle();
		assertNull(vm.getError().getValue());
	}
}
