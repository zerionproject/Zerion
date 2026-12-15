package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class XmrSeenBalanceTest {

	@Rule
	public final InstantTaskExecutorRule rule = new InstantTaskExecutorRule();

	private final List<Runnable> lockListeners = new CopyOnWriteArrayList<>();
	private volatile boolean unlocked = true;
	private File tmpBase;
	private XmrStore store;
	private XmrWalletManager mgr;

	@Before
	public void setUp() throws Exception {
		tmpBase = Files.createTempDirectory("xmrseen").toFile();
		VaultGate gate = mock(VaultGate.class);
		when(gate.isUnlocked()).thenAnswer(a -> unlocked);
		when(gate.getLockGeneration()).thenReturn(1L);
		doAnswer(a -> {
			lockListeners.add(a.getArgument(0));
			return null;
		}).when(gate).addLockListener(any());
		store = mock(XmrStore.class);
		when(store.settingsMonitor()).thenReturn(new Object());
		when(store.listWallets()).thenReturn(java.util.Arrays.asList(
				new WalletRecord("x1", WalletCoin.XMR, "Plain", 0, false),
				new WalletRecord("x2", WalletCoin.XMR, "Savings", 0, true)));
		mgr = new XmrWalletManager(tmpBase, gate, store,
				new FakeMoneroEngine(), Runnable::run);
	}

	@After
	public void tearDown() {
		File[] kids = tmpBase.listFiles();
		if (kids != null) for (File k : kids) k.delete();
		tmpBase.delete();
	}

	@Test
	public void theMoneroSeenBalanceGoesIntoTheWalletStore() throws Exception {
		WalletBalanceCache cache = mgr.seenBalanceCache();
		assertSame(cache, mgr.seenBalanceCache());
		assertTrue(cache.remember("x1", 1_000_000_000_000L));
		verify(store).writeWalletSecret(eq("x1"),
				eq(WalletBalanceCache.ITEM_NAME), any());
	}

	@Test
	public void aMoneroWalletThatNeedsItsPasswordToOpenIsNotStored()
			throws Exception {
		assertTrue(mgr.needsPasswordToOpen("x2"));
		assertFalse(mgr.seenBalanceCache().remember("x2", 1_000L));
		verify(store, never()).writeWalletSecret(eq("x2"), anyString(),
				any());
		verify(store).removeWalletSecret("x2", WalletBalanceCache.ITEM_NAME);
	}

	@Test
	public void theMemoryOfTheLastWriteIsDroppedWhenTheVaultLocks() {
		WalletBalanceCache cache = mgr.seenBalanceCache();
		cache.remember("x1", 5L);
		assertTrue(cache.holdsMemory());
		unlocked = false;
		for (Runnable r : lockListeners) r.run();
		assertFalse(cache.holdsMemory());
	}

	@Test
	public void nothingIsWrittenWhileTheVaultIsLocked() throws Exception {
		unlocked = false;
		assertFalse(mgr.seenBalanceCache().remember("x1", 5L));
		verify(store, never()).writeWalletSecret(anyString(), anyString(),
				any());
	}
}
