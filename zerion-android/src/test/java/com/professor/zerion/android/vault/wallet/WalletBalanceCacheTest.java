package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.model.VaultItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicLong;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verify;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletBalanceCacheTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";

	private final AtomicLong now = new AtomicLong(1_700_000_000_000L);

	private WalletBalanceCache cache(InMemoryVault vault, WalletStore store) {
		return new WalletBalanceCache(store, () -> vault.unlocked, now::get);
	}

	private static String wallet(WalletStore store, String name)
			throws Exception {
		return store.createWallet(WalletCoin.BTC, name, WORDS.toCharArray(),
				null);
	}

	private static int seenItems(InMemoryVault vault) {
		int n = 0;
		for (VaultItem i : vault.list()) {
			if (i.name.endsWith("\n" + WalletBalanceCache.ITEM_NAME)) n++;
		}
		return n;
	}

	@Test
	public void theLastSeenBalanceAndItsTimeAreStoredInTheVault()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String id = store.createWallet(WalletCoin.BTC, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		assertNull(cache.read(id));
		assertTrue(cache.remember(id, 4_120_000L));
		WalletBalanceCache.Seen seen = cache(vault, store).read(id);
		assertNotNull(seen);
		assertEquals(4_120_000L, seen.amount);
		assertEquals(now.get(), seen.at);
		assertEquals(1, seenItems(vault));
		VaultItem item = vault.named("SEC\n" + id + "\n"
				+ WalletBalanceCache.ITEM_NAME);
		assertNotNull(item);
		assertEquals(VaultItem.ItemType.WALLET, item.type);
		assertArrayEquals(WalletBalanceCache.encode(4_120_000L, now.get()),
				vault.raw(item.id));
		verify(vault.manager, atLeastOnce()).withoutActivityRefresh(any());
	}

	@Test
	public void aNewSyncReplacesTheStoredValue() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		WalletBalanceCache cache = cache(vault, store);
		String w1 = wallet(store, "Main");
		cache.remember(w1, 100L);
		now.addAndGet(30_000L);
		assertTrue(cache.remember(w1, 250L));
		WalletBalanceCache.Seen seen = cache.read(w1);
		assertNotNull(seen);
		assertEquals(250L, seen.amount);
		assertEquals(now.get(), seen.at);
		assertEquals(1, seenItems(vault));
	}

	@Test
	public void anUnchangedBalanceIsRewrittenOnlyAfterAFewMinutes()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		WalletBalanceCache cache = cache(vault, store);
		String w1 = wallet(store, "Main");
		long first = now.get();
		assertTrue(cache.remember(w1, 100L));
		now.addAndGet(60_000L);
		assertFalse(cache.remember(w1, 100L));
		assertEquals(first, cache.read(w1).at);
		now.addAndGet(WalletBalanceCache.REWRITE_AFTER_MS);
		assertTrue(cache.remember(w1, 100L));
		assertEquals(now.get(), cache.read(w1).at);
	}

	@Test
	public void nothingIsReadOrWrittenWhileTheVaultIsLocked()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		WalletBalanceCache cache = cache(vault, store);
		String w1 = wallet(store, "Main");
		String w2 = wallet(store, "Other");
		cache.remember(w1, 100L);
		vault.unlocked = false;
		assertNull(cache.read(w1));
		assertFalse(cache.remember(w2, 300L));
		vault.unlocked = true;
		assertNull(cache.read(w2));
		assertEquals(100L, cache.read(w1).amount);
	}

	@Test
	public void theMemoryOfWrittenValuesCanBeForgotten() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		WalletBalanceCache cache = cache(vault, store);
		String w1 = wallet(store, "Main");
		cache.remember(w1, 100L);
		assertTrue(cache.holdsMemory());
		cache.forgetMemory();
		assertFalse(cache.holdsMemory());
		assertTrue(cache.remember(w1, 100L));
	}

	@Test
	public void deletingAWalletRemovesItsSeenBalance() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String kept = store.createWallet(WalletCoin.BTC, "Kept",
				WORDS.toCharArray(), null);
		String gone = store.createWallet(WalletCoin.XMR, "Gone",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		cache.remember(kept, 1L);
		cache.remember(gone, 2L);
		assertEquals(2, seenItems(vault));
		store.deleteWallet(gone);
		assertNull(cache.read(gone));
		assertEquals(1L, cache.read(kept).amount);
		assertEquals(1, seenItems(vault));
		assertEquals(java.util.Collections.singletonList(kept),
				store.walletIdsWithSecret(WalletBalanceCache.ITEM_NAME));
	}

	@Test
	public void forgetRemovesTheStoredValue() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		WalletBalanceCache cache = cache(vault, store);
		String w1 = wallet(store, "Main");
		cache.remember(w1, 7L);
		cache.forget(w1);
		assertNull(cache.read(w1));
		assertEquals(0, seenItems(vault));
		assertFalse(cache.holdsMemory());
	}

	@Test
	public void damagedOrNegativeRecordsAreIgnored() {
		assertNull(WalletBalanceCache.decode(new byte[3]));
		assertNull(WalletBalanceCache.decode(
				WalletBalanceCache.encode(-1L, 5L)));
		assertNull(WalletBalanceCache.decode(
				WalletBalanceCache.encode(1L, 0L)));
		byte[] other = WalletBalanceCache.encode(1L, 5L);
		other[0] = 9;
		assertNull(WalletBalanceCache.decode(other));
		WalletBalanceCache.Seen ok = WalletBalanceCache.decode(
				WalletBalanceCache.encode(12L, 34L));
		assertNotNull(ok);
		assertEquals(12L, ok.amount);
		assertEquals(34L, ok.at);
	}

	@Test
	public void negativeAmountsAreNotStored() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		assertFalse(cache(vault, store).remember(wallet(store, "Main"), -5L));
		assertEquals(0, seenItems(vault));
	}

	@Test
	public void aWalletWithItsOwnPasswordNeverGetsASeenBalance()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String locked = store.createWallet(WalletCoin.BTC, "Locked",
				WORDS.toCharArray(), "wallet own pass".toCharArray());
		store.writeWalletSecret(locked, WalletBalanceCache.ITEM_NAME,
				WalletBalanceCache.encode(55L, now.get()));
		assertEquals(1, seenItems(vault));
		WalletBalanceCache cache = cache(vault, store);
		assertFalse(cache.remember(locked, 99L));
		assertEquals(0, seenItems(vault));
		assertNull(cache.read(locked));
		assertFalse(cache.remember(locked, 99L));
		assertEquals(0, seenItems(vault));
		cache.forgetMemory();
		assertFalse(cache.holdsMemory());
	}

	@Test
	public void aMoneroWalletThatNeedsItsPasswordToOpenGetsNoSeenBalance()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String xmr = store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), "wallet own pass".toCharArray());
		store.writeWalletSecret(xmr, WalletBalanceCache.ITEM_NAME,
				WalletBalanceCache.encode(55L, now.get()));
		assertFalse(cache(vault, store).remember(xmr, 1_000L));
		assertFalse(new WalletBalanceCache(store, () -> vault.unlocked,
				now::get, id -> false).remember(xmr, 1_000L));
		assertEquals(0, seenItems(vault));
	}

	@Test
	public void aMoneroWalletThatOpensWithoutItsPasswordKeepsItsSeenBalance()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String xmr = store.createWallet(WalletCoin.XMR, "Savings",
				WORDS.toCharArray(), "wallet own pass".toCharArray());
		java.util.concurrent.atomic.AtomicBoolean viewable =
				new java.util.concurrent.atomic.AtomicBoolean(false);
		WalletBalanceCache cache = new WalletBalanceCache(store,
				() -> vault.unlocked, now::get, id -> viewable.get());
		assertFalse(cache.remember(xmr, 1_000L));
		viewable.set(true);
		assertTrue(cache.remember(xmr, 1_000L));
		assertEquals(1_000L, cache.read(xmr).amount);
		assertEquals(1, seenItems(vault));
	}

	@Test
	public void aBitcoinWalletWithItsOwnPasswordStaysExcludedWhateverMoneroAllows()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String btc = store.createWallet(WalletCoin.BTC, "Locked",
				WORDS.toCharArray(), "wallet own pass".toCharArray());
		assertFalse(new WalletBalanceCache(store, () -> vault.unlocked,
				now::get, id -> true).remember(btc, 1_000L));
		assertEquals(0, seenItems(vault));
		assertFalse(WalletBalanceCache.shownWithoutOwnPassword(
				new WalletRecord("b", WalletCoin.BTC, "B", 0, true),
				id -> true));
		assertTrue(WalletBalanceCache.shownWithoutOwnPassword(
				new WalletRecord("x", WalletCoin.XMR, "X", 0, true),
				id -> true));
		assertFalse(WalletBalanceCache.shownWithoutOwnPassword(
				new WalletRecord("x", WalletCoin.XMR, "X", 0, true),
				id -> {
					throw new IllegalStateException();
				}));
		assertTrue(WalletBalanceCache.shownWithoutOwnPassword(
				new WalletRecord("b", WalletCoin.BTC, "B", 0, false),
				id -> false));
	}

	@Test
	public void anUnknownWalletGetsNoSeenBalance() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		assertFalse(cache(vault, store).remember("not-a-wallet", 5L));
		assertEquals(0, seenItems(vault));
	}
}
