package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.model.VaultItem;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletBalanceCacheAssetsTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final BigInteger TEN_ETH =
			new BigInteger("10000000000000000000");
	private static final BigInteger MAX_256 =
			BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE);

	private final AtomicLong now = new AtomicLong(1_700_000_000_000L);

	private WalletBalanceCache cache(InMemoryVault vault, WalletStore store) {
		return new WalletBalanceCache(store, () -> vault.unlocked, now::get);
	}

	private static Map<WalletBalanceCache.Asset, BigInteger> balances(
			Object... pairs) {
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (int i = 0; i < pairs.length; i += 2) {
			m.put((WalletBalanceCache.Asset) pairs[i], (BigInteger) pairs[i + 1]);
		}
		return m;
	}

	private static byte[] bytes(int... values) {
		byte[] b = new byte[values.length];
		for (int i = 0; i < values.length; i++) b[i] = (byte) values[i];
		return b;
	}

	private static int seenItems(InMemoryVault vault) {
		int n = 0;
		for (VaultItem i : vault.list()) {
			if (i.name.endsWith("\n" + WalletBalanceCache.ITEM_NAME)) n++;
		}
		return n;
	}

	@Test
	public void assetIdsAreFixed() {
		assertEquals(0, WalletBalanceCache.Asset.ETH.id);
		assertEquals(1, WalletBalanceCache.Asset.DAI.id);
		assertEquals(2, WalletBalanceCache.Asset.USDT.id);
		assertEquals(3, WalletBalanceCache.Asset.USDC.id);
		assertEquals(18, WalletBalanceCache.Asset.ETH.decimals);
		assertEquals(18, WalletBalanceCache.Asset.DAI.decimals);
		assertEquals(6, WalletBalanceCache.Asset.USDT.decimals);
		assertEquals(6, WalletBalanceCache.Asset.USDC.decimals);
		assertNull(WalletBalanceCache.Asset.fromId(4));
		assertNull(WalletBalanceCache.Asset.fromId(-1));
		for (WalletBalanceCache.Asset a : WalletBalanceCache.Asset.values()) {
			assertEquals(a, WalletBalanceCache.Asset.fromId(a.id));
		}
	}

	@Test
	public void formatTwoHasTheDocumentedLayout() {
		byte[] blob = WalletBalanceCache.encode(balances(
				WalletBalanceCache.Asset.USDT, BigInteger.ZERO,
				WalletBalanceCache.Asset.ETH, BigInteger.valueOf(0x0102)), 5L);
		assertArrayEquals(bytes(2, 2, 0, 2, 1, 2, 2, 0,
				0, 0, 0, 0, 0, 0, 0, 5), blob);
	}

	@Test
	public void amountsAboveALongRoundTrip() {
		Map<WalletBalanceCache.Asset, BigInteger> in = balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH,
				WalletBalanceCache.Asset.DAI, MAX_256,
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(1_000_000_000L),
				WalletBalanceCache.Asset.USDC, BigInteger.ZERO);
		assertTrue(TEN_ETH.compareTo(BigInteger.valueOf(Long.MAX_VALUE)) > 0);
		WalletBalanceCache.Seen seen = WalletBalanceCache.decode(
				WalletBalanceCache.encode(in, 77L));
		assertNotNull(seen);
		assertTrue(seen.hasAssets());
		assertEquals(in, seen.assets());
		assertEquals(77L, seen.at);
		assertEquals(0L, seen.amount);
		for (int bits = 0; bits <= 256; bits += 7) {
			BigInteger v = BigInteger.ONE.shiftLeft(bits).subtract(BigInteger.ONE);
			assertEquals(v, WalletBalanceCache.decode(WalletBalanceCache.encode(
					balances(WalletBalanceCache.Asset.ETH, v), 1L)).assets()
					.get(WalletBalanceCache.Asset.ETH));
		}
	}

	@Test
	public void formatOneIsStillReadAndStillWrittenForASingleAmount() {
		byte[] one = WalletBalanceCache.encode(4_120_000L, 9L);
		assertEquals(17, one.length);
		assertEquals(1, one[0]);
		WalletBalanceCache.Seen seen = WalletBalanceCache.decode(one);
		assertNotNull(seen);
		assertFalse(seen.hasAssets());
		assertTrue(seen.assets().isEmpty());
		assertEquals(4_120_000L, seen.amount);
		assertEquals(9L, seen.at);
	}

	@Test
	public void malformedFormatTwoBlobsAreRefused() {
		int[][] bad = {
				{},
				{2},
				{2, 1},
				{2, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 5, 0, 0, 1, 0, 2, 0, 3, 0, 4, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 1, 4, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 2, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 1, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 1, 0, 2, 0, 7, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
				{2, 1, 0, 0, 0x80, 0, 0, 0, 0, 0, 0, 0},
				{2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5, 9},
				{2, 1, 0, 9, 1, 0, 0, 0, 0, 0, 0, 0, 5},
				{2, 2, 0, 1, 1, 0, 0, 0, 0, 0, 0, 0, 5},
				{3, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5},
				{0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5},
		};
		for (int[] b : bad) {
			assertNull(Arrays.toString(b),
					WalletBalanceCache.decode(bytes(b)));
		}
		byte[] wide = new byte[2 + 2 + 33 + 8];
		wide[0] = 2;
		wide[1] = 1;
		wide[3] = 33;
		wide[4] = 1;
		wide[wide.length - 1] = 5;
		assertNull(WalletBalanceCache.decode(wide));
		assertNotNull(WalletBalanceCache.decode(bytes(
				2, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 5)));
	}

	@Test
	public void everyTruncationOrExtensionOfAValidBlobIsRefused() {
		byte[] blob = WalletBalanceCache.encode(balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH,
				WalletBalanceCache.Asset.USDT, BigInteger.valueOf(250_000_000L)),
				123_456L);
		assertNotNull(WalletBalanceCache.decode(blob));
		for (int n = 0; n < blob.length; n++) {
			assertNull("prefix " + n, WalletBalanceCache.decode(
					Arrays.copyOf(blob, n)));
		}
		for (int extra = 0; extra < 256; extra += 51) {
			byte[] longer = Arrays.copyOf(blob, blob.length + 1);
			longer[blob.length] = (byte) extra;
			assertNull(WalletBalanceCache.decode(longer));
		}
	}

	@Test
	public void invalidBalancesAreNeitherEncodedNorBuilt() {
		Map<WalletBalanceCache.Asset, BigInteger> negative = balances(
				WalletBalanceCache.Asset.ETH, BigInteger.valueOf(-1));
		Map<WalletBalanceCache.Asset, BigInteger> wide = balances(
				WalletBalanceCache.Asset.ETH, MAX_256.add(BigInteger.ONE));
		Map<WalletBalanceCache.Asset, BigInteger> empty = balances();
		for (Map<WalletBalanceCache.Asset, BigInteger> m : Arrays.asList(
				negative, wide, empty)) {
			assertThrows(IllegalArgumentException.class,
					() -> WalletBalanceCache.encode(m, 1L));
			assertThrows(IllegalArgumentException.class,
					() -> new WalletBalanceCache.Seen(m, 1L));
		}
		Map<WalletBalanceCache.Asset, BigInteger> nullValue = new HashMap<>();
		nullValue.put(WalletBalanceCache.Asset.ETH, null);
		assertThrows(IllegalArgumentException.class,
				() -> new WalletBalanceCache.Seen(nullValue, 1L));
	}

	@Test
	public void anEthereumWalletStoresItsBalancesInFormatTwo()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		assertEquals(WalletCoin.ETH, store.listWallets().get(0).coin);
		WalletBalanceCache cache = cache(vault, store);
		Map<WalletBalanceCache.Asset, BigInteger> in = balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH,
				WalletBalanceCache.Asset.DAI, new BigInteger(
						"250000000000000000000"));
		assertTrue(cache.remember(eth, in));
		VaultItem item = vault.named("SEC\n" + eth + "\n"
				+ WalletBalanceCache.ITEM_NAME);
		assertNotNull(item);
		assertArrayEquals(WalletBalanceCache.encode(in, now.get()),
				vault.raw(item.id));
		WalletBalanceCache.Seen seen = cache(vault, store).read(eth);
		assertNotNull(seen);
		assertEquals(in, seen.assets());
		assertEquals(now.get(), seen.at);
	}

	@Test
	public void eachCoinKeepsItsOwnFormat() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		String btc = store.createWallet(WalletCoin.BTC, "Daily",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		assertFalse(cache.remember(eth, 5L));
		assertFalse(cache.remember(btc, balances(
				WalletBalanceCache.Asset.ETH, BigInteger.ONE)));
		assertEquals(0, seenItems(vault));
		assertTrue(cache.remember(btc, 5L));
		assertEquals(1, vault.raw(vault.named("SEC\n" + btc + "\n"
				+ WalletBalanceCache.ITEM_NAME).id)[0]);
		assertTrue(WalletBalanceCache.holdsAssets(WalletCoin.ETH));
		assertFalse(WalletBalanceCache.holdsAssets(WalletCoin.BTC));
		assertFalse(WalletBalanceCache.holdsAssets(WalletCoin.XMR));
	}

	@Test
	public void invalidBalancesAreNotStored() throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		assertFalse(cache.remember(eth, balances()));
		assertFalse(cache.remember(eth, new HashMap<>()));
		assertFalse(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, BigInteger.valueOf(-1))));
		assertFalse(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, MAX_256.add(BigInteger.ONE))));
		Map<WalletBalanceCache.Asset, BigInteger> nullValue = new HashMap<>();
		nullValue.put(WalletBalanceCache.Asset.ETH, null);
		assertFalse(cache.remember(eth, nullValue));
		assertEquals(0, seenItems(vault));
	}

	@Test
	public void unchangedBalancesAreRewrittenOnlyAfterAFewMinutes()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		long first = now.get();
		assertTrue(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH)));
		now.addAndGet(60_000L);
		assertFalse(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH)));
		assertEquals(first, cache.read(eth).at);
		assertTrue(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH,
				WalletBalanceCache.Asset.USDT, BigInteger.ONE)));
		assertEquals(now.get(), cache.read(eth).at);
		now.addAndGet(WalletBalanceCache.REWRITE_AFTER_MS);
		assertTrue(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH,
				WalletBalanceCache.Asset.USDT, BigInteger.ONE)));
	}

	@Test
	public void anEthereumWalletWithItsOwnPasswordNeverGetsASeenBalance()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Locked",
				WORDS.toCharArray(), "wallet own pass".toCharArray());
		store.writeWalletSecret(eth, WalletBalanceCache.ITEM_NAME,
				WalletBalanceCache.encode(balances(
						WalletBalanceCache.Asset.ETH, TEN_ETH), now.get()));
		WalletBalanceCache cache = new WalletBalanceCache(store,
				() -> vault.unlocked, now::get, id -> true);
		assertFalse(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH)));
		assertEquals(0, seenItems(vault));
		assertFalse(WalletBalanceCache.shownWithoutOwnPassword(
				new WalletRecord(eth, WalletCoin.ETH, "Locked", 0, true),
				id -> true));
	}

	@Test
	public void nothingIsReadOrWrittenWhileTheVaultIsLocked()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		WalletStore store = new WalletStore(vault.manager);
		String eth = store.createWallet(WalletCoin.ETH, "Main",
				WORDS.toCharArray(), null);
		WalletBalanceCache cache = cache(vault, store);
		assertTrue(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, TEN_ETH)));
		vault.unlocked = false;
		assertNull(cache.read(eth));
		assertFalse(cache.remember(eth, balances(
				WalletBalanceCache.Asset.ETH, BigInteger.ONE)));
		vault.unlocked = true;
		assertEquals(TEN_ETH, cache.read(eth).assets()
				.get(WalletBalanceCache.Asset.ETH));
	}
}
