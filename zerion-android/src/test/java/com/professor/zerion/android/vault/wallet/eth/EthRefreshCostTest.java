package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health();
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
	}

	@Test
	public void theFirstVerifiedBalanceTakesElevenRequestsPerSourceInFiveSteps() {
		allConfirmed(wallet.refreshBalances());
		assertEquals(11, a());
		assertEquals(11, b());
		assertEquals(5, waves.steps);
		assertTrue(waves.widest <= EthTogether.MAX_QUESTIONS);
		assertTrue(a() < FIRST_REFRESH_PER_SOURCE_BEFORE);
	}

	@Test
	public void aLaterVerifiedBalanceTakesFourRequestsPerSourceInTwoSteps() {
		wallet.refreshBalances();
		int firstA = a();
		int firstB = b();
		int firstSteps = waves.steps;
		a.head = 1003;
		b.head = 1003;
		allConfirmed(wallet.refreshBalances());
		assertEquals(4, a() - firstA);
		assertEquals(4, b() - firstB);
		assertEquals(2, waves.steps - firstSteps);
		assertEquals(LATER_REFRESH_PER_SOURCE_BEFORE, a() - firstA);
	}

	@Test
	public void aWholeCycleAsksLessAndShowsTheBalanceBeforeTheHistoryWork()
			throws Exception {
		allConfirmed(wallet.refreshBalances());
		int balanceAfter = a();
		wallet.poll(wallet.takeFreshHead());
		int firstCycle = a();
		assertEquals(11, balanceAfter);
		assertEquals(15, firstCycle);
		assertEquals(firstCycle, b());
		assertTrue(firstCycle < FIRST_CYCLE_PER_SOURCE_BEFORE);
		a.head = 1003;
		b.head = 1003;
		allConfirmed(wallet.refreshBalances());
		assertEquals(4, a() - firstCycle);
		wallet.poll(wallet.takeFreshHead());
		assertEquals(8, a() - firstCycle);
		assertEquals(8, b() - firstCycle);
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

	@Test
	public void everyRequestKeepsTheCircuitOfItsWalletAndSource() {
		wallet.refreshBalances();
		String tagA = EthTorIsolation.read(WALLET, cfg.readAEndpoint());
		String tagB = EthTorIsolation.read(WALLET, cfg.readBEndpoint());
		assertFalse(tagA.equals(tagB));
		for (EthNetFake.Call c : net.calls) {
			assertEquals(c.url.equals(cfg.readAEndpoint().url) ? tagA : tagB,
					c.tag);
		}
		assertFalse(tagA.equals(EthTorIsolation.read("wallet-cost-0002",
				cfg.readAEndpoint())));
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
		assertEquals(11, a());
		assertEquals(11, b());
	}

	@Test
	public void oneSourceDownStillFailsTheWholeRead() {
		b.down = true;
		EthBalances seen = wallet.refreshBalances();
		assertTrue(seen.isEmpty());
		b.down = false;
		health.retryUnreachable();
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
