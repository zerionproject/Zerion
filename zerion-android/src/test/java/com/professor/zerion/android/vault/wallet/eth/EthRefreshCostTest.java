package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthRefreshCostTest {

	private static final String WALLET = "wallet-cost-0001";
	private static final int FIRST_REFRESH_PER_SOURCE_BEFORE = 17;
	private static final int LATER_REFRESH_PER_SOURCE_BEFORE = 4;
	private static final int FIRST_CYCLE_PER_SOURCE_BEFORE = 28;
	private static final int LATER_CYCLE_PER_SOURCE_BEFORE = 15;

	private static final class Waves implements EthTogether.Runner {

		int depth;
		int steps;
		int widest;

		@Override
		public void run(List<Runnable> tasks) {
			if (depth == 0) {
				steps++;
				widest = Math.max(widest, tasks.size());
			}
			depth++;
			try {
				for (Runnable r : tasks) r.run();
			} finally {
				depth--;
			}
		}
	}

	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final java.util.concurrent.atomic.AtomicLong later =
			new java.util.concurrent.atomic.AtomicLong(1_000_000);
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health(later::get);
	private final EthNetFake.Node a = node();
	private final EthNetFake.Node b = node();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b);
	private final EthFakeStore store = new EthFakeStore();
	private final String walletId = store.addWallet(WalletCoin.ETH,
			EthFakeStore.WORDS, "pw");
	private final Waves waves = new Waves();
	private final EthNetworkSource source = new EthNetworkSource(WALLET,
			() -> cfg, () -> health, net,
			(url, body, tag, max) -> new EthRpc.Posted(false, null),
			EthFeeGuard.inMemory(), waves);
	private final EthWallet wallet = new EthWallet(walletId, EthFixture.OWN,
			source, new EthJournalStore(store), null, null, () -> 1_000L);

	private static EthNetFake.Node node() {
		EthNetFake.Node n = new EthNetFake.Node();
		n.code = "0x6060";
		n.answer(EthTokens.DAI.contract, Erc20Calls.decimals(),
				FakeChainSource.word(18));
		n.answer(EthTokens.DAI.contract, Erc20Calls.symbol(),
				FakeChainSource.string("DAI"));
		n.answer(EthTokens.USDT.contract, Erc20Calls.decimals(),
				FakeChainSource.word(6));
		n.answer(EthTokens.USDT.contract, Erc20Calls.symbol(),
				FakeChainSource.string("USDT"));
		n.answer(EthTokens.USDC.contract, Erc20Calls.decimals(),
				FakeChainSource.word(6));
		n.answer(EthTokens.USDC.contract, Erc20Calls.symbol(),
				FakeChainSource.string("USDC"));
		return n;
	}

	private int a() {
		return net.callsTo(cfg.readAEndpoint().url).size();
	}

	private int b() {
		return net.callsTo(cfg.readBEndpoint().url).size();
	}

	private void allConfirmed(EthBalances seen) {
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.DAI));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.USDT));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.USDC));
	}

	@Test
	public void theFirstVerifiedBalanceTakesFifteenRequestsPerSourceInSixSteps() {
		allConfirmed(wallet.refreshBalances());
		assertEquals(15, a());
		assertEquals(15, b());
		assertEquals(6, waves.steps);
		assertEquals(4, waves.widest);
		assertTrue(waves.widest <= EthTogether.MAX_QUESTIONS);
		assertTrue(a() < FIRST_REFRESH_PER_SOURCE_BEFORE);
	}

	@Test
	public void aLaterVerifiedBalanceTakesFiveRequestsPerSourceInTwoSteps() {
		wallet.refreshBalances();
		int firstA = a();
		int firstB = b();
		int firstSteps = waves.steps;
		a.head = 1003;
		b.head = 1003;
		allConfirmed(wallet.refreshBalances());
		assertEquals(5, a() - firstA);
		assertEquals(5, b() - firstB);
		assertEquals(2, waves.steps - firstSteps);
		assertEquals(LATER_REFRESH_PER_SOURCE_BEFORE + 1, a() - firstA);
	}

	@Test
	public void aWholeCycleAsksLessAndShowsTheBalanceBeforeTheHistoryWork()
			throws Exception {
		allConfirmed(wallet.refreshBalances());
		int balanceAfter = a();
		wallet.poll(wallet.takeFreshHead());
		int firstCycle = a();
		assertEquals(15, balanceAfter);
		assertEquals(22, firstCycle);
		assertEquals(firstCycle, b());
		assertTrue(firstCycle < FIRST_CYCLE_PER_SOURCE_BEFORE);
		a.head = 1003;
		b.head = 1003;
		allConfirmed(wallet.refreshBalances());
		assertEquals(5, a() - firstCycle);
		wallet.poll(wallet.takeFreshHead());
		assertEquals(9, a() - firstCycle);
		assertEquals(9, b() - firstCycle);
		assertTrue(a() - firstCycle < LATER_CYCLE_PER_SOURCE_BEFORE);
	}

	@Test
	public void theHistoryWorkReadsTheHeadOnlyOncePerCycle() throws Exception {
		wallet.refreshBalances();
		wallet.poll(wallet.takeFreshHead());
		int heads = 0;
		for (EthNetFake.Call c : net.callsTo(cfg.readAEndpoint().url)) {
			if (c.method.equals("eth_blockNumber")) heads++;
		}
		assertEquals(1, heads);
	}

	private EthNetworkSource together(String tagName) {
		return new EthNetworkSource(tagName, () -> cfg, () -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), EthTogether.threads());
	}

	@Test
	public void everyRequestKeepsTheCircuitOfItsWalletAndSource()
			throws Exception {
		String second = "wallet-cost-0002";
		String secondId = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS,
				"pw2");
		EthWallet one = new EthWallet(walletId, EthFixture.OWN,
				together(WALLET), new EthJournalStore(store), null, null,
				() -> 1_000L);
		EthWallet two = new EthWallet(secondId, EthFixture.OTHER,
				together(second), new EthJournalStore(store), null, null,
				() -> 1_000L);
		AtomicBoolean secondRead = new AtomicBoolean();
		Thread other = new Thread(() -> {
			EthBalances seen = two.refreshBalances();
			try {
				two.poll(two.takeFreshHead());
			} catch (EthWalletException e) {
				return;
			}
			secondRead.set(seen.allConfirmed());
		});
		other.start();
		allConfirmed(one.refreshBalances());
		one.poll(one.takeFreshHead());
		other.join(60_000);
		assertTrue(secondRead.get());

		Map<String, String> urlOf = new HashMap<>();
		Map<String, String> ownerOf = new HashMap<>();
		Map<String, Integer> count = new HashMap<>();
		for (String name : new String[] {WALLET, second}) {
			String tagA = EthTorIsolation.read(name, cfg.readAEndpoint());
			String tagB = EthTorIsolation.read(name, cfg.readBEndpoint());
			urlOf.put(tagA, cfg.readAEndpoint().url);
			urlOf.put(tagB, cfg.readBEndpoint().url);
			ownerOf.put(tagA, name);
			ownerOf.put(tagB, name);
		}
		assertEquals(4, urlOf.size());
		String ownHex = EthFixture.OWN.toLowerHex().substring(2);
		String otherHex = EthFixture.OTHER.toLowerHex().substring(2);
		int attributed = 0;
		assertFalse(net.calls.isEmpty());
		for (EthNetFake.Call c : net.calls) {
			assertEquals(c.url, urlOf.get(c.tag));
			Integer n = count.get(c.tag);
			count.put(c.tag, n == null ? 1 : n + 1);
			String body = c.body.toLowerCase(java.util.Locale.ROOT);
			boolean first = body.contains(ownHex);
			boolean last = body.contains(otherHex);
			if (first == last) continue;
			attributed++;
			assertEquals(first ? WALLET : second, ownerOf.get(c.tag));
		}
		assertTrue(attributed >= 12);
		assertEquals(4, count.size());
		for (Integer n : count.values()) assertTrue(n == 21 || n == 22);
	}

	@Test
	public void sourcesAskedTogetherStillFailTheReadWhenOneIsDownOrDisagrees() {
		EthWallet w = new EthWallet(walletId, EthFixture.OWN,
				together(WALLET), new EthJournalStore(store), null, null,
				() -> 1_000L);
		b.balance = BigInteger.valueOf(6);
		EthBalances seen = w.refreshBalances();
		assertFalse(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(seen.isEmpty());
		b.balance = a.balance;
		b.down = true;
		assertTrue(w.refreshBalances().isEmpty());
		b.down = false;
		later.addAndGet(11 * 60_000);
		allConfirmed(w.refreshBalances());
	}

	@Test
	public void aCheckBothSourcesRejectSwitchesTheTokenOffAndOneSourceAloneDoesNot() {
		a.fail(EthTokens.DAI.contract, Erc20Calls.decimals(),
				EthCrossCheck.REVERT_CODE);
		EthBalances seen = wallet.refreshBalances();
		assertNull(seen.get(WalletBalanceCache.Asset.DAI));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.USDT));
		assertTrue(wallet.unavailableTokens().isEmpty());
		b.fail(EthTokens.DAI.contract, Erc20Calls.decimals(),
				EthCrossCheck.REVERT_CODE);
		seen = wallet.refreshBalances();
		assertNull(seen.get(WalletBalanceCache.Asset.DAI));
		assertTrue(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(wallet.unavailableTokens().contains(EthTokens.DAI));
		a.callFailures.clear();
		b.callFailures.clear();
		assertNull(wallet.refreshBalances().get(
				WalletBalanceCache.Asset.DAI));
		assertTrue(wallet.unavailableTokens().contains(EthTokens.DAI));
	}

	@Test
	public void anAnswerThatIsNotAnExecutionResultLeavesTheTokenToBeAskedAgain() {
		for (EthNetFake.Node n : new EthNetFake.Node[] {a, b}) {
			n.fail(EthTokens.DAI.contract, Erc20Calls.decimals(), -32005);
		}
		EthBalances seen = wallet.refreshBalances();
		assertNull(seen.get(WalletBalanceCache.Asset.DAI));
		assertTrue(wallet.unavailableTokens().isEmpty());
		a.callFailures.clear();
		b.callFailures.clear();
		later.addAndGet(11 * 60_000);
		seen = wallet.refreshBalances();
		allConfirmed(seen);
		assertTrue(wallet.unavailableTokens().isEmpty());
	}

	@Test
	public void bothSourcesAreAskedAtTheSameTime() {
		CountDownLatch both = new CountDownLatch(2);
		AtomicBoolean waited = new AtomicBoolean(true);
		List<String> seen = new ArrayList<>();
		EthRpc.Transport gated = (url, body, tag, max) -> {
			if (body.contains("eth_blockNumber")) {
				synchronized (seen) {
					seen.add(url);
				}
				both.countDown();
				try {
					if (!both.await(20, TimeUnit.SECONDS)) waited.set(false);
				} catch (InterruptedException e) {
					waited.set(false);
				}
			}
			return net.post(url, body, tag, max);
		};
		EthNetworkSource together = new EthNetworkSource(WALLET, () -> cfg,
				() -> health, gated,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory(), EthTogether.threads());
		EthWallet w = new EthWallet(walletId, EthFixture.OWN, together,
				new EthJournalStore(store), null, null, () -> 1_000L);
		allConfirmed(w.refreshBalances());
		assertTrue(waited.get());
		assertEquals(2, seen.size());
		assertEquals(15, a());
		assertEquals(15, b());
	}

	@Test
	public void oneSourceDownStillFailsTheWholeRead() {
		b.down = true;
		EthBalances seen = wallet.refreshBalances();
		assertTrue(seen.isEmpty());
		b.down = false;
		later.addAndGet(11 * 60_000);
		allConfirmed(wallet.refreshBalances());
	}

	@Test
	public void sourcesThatDisagreeAreNeverShownAsConfirmed() {
		b.balance = BigInteger.valueOf(6);
		EthBalances seen = wallet.refreshBalances();
		assertFalse(seen.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertTrue(seen.isEmpty());
	}
}
