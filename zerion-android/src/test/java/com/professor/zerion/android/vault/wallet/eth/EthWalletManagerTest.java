package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletLockHooks;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.StrictJson;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nullable;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthWalletManagerTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String PIN = "2468";

	private final AtomicLong clock = new AtomicLong(50_000);
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final EthFixture.Vault vault = new EthFixture.Vault();
	private final EthFakeStore store = new EthFakeStore();
	private final BtcWalletSettings sectionSettings;
	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthNetFake.Node a = node();
	private final EthNetFake.Node b = node();
	private final EthNetFake.Node s = node();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b)
			.on(cfg.sendEndpoint().url, s);
	private final List<String> sendTags = new ArrayList<>();
	private final List<String> priceTags = new ArrayList<>();
	private final Steps steps = new Steps();
	private final WalletCredential bitcoin;
	private final EthWalletManager manager;

	public EthWalletManagerTest() throws Exception {
		sectionSettings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
		WalletCredential credential = WalletCredential.forSection(
				sectionSettings, clock::get, EthSettings.SECTION);
		bitcoin = new WalletCredential(sectionSettings, clock::get);
		manager = new EthWalletManager(vault, store, credential, bitcoin,
				new WalletBalanceCache(store, () -> vault.unlocked), net,
				this::echo, (url, tag) -> {
					priceTags.add(tag);
					return null;
				}, steps, wall::get, clock::get, bound -> bound / 2);
	}

	private static EthNetFake.Node node() {
		EthNetFake.Node n = new EthNetFake.Node();
		n.balance = EthFixture.ETH;
		n.estimate = BigInteger.valueOf(21_000);
		return n;
	}

	private EthRpc.Posted echo(String url, String body, String tag, int max) {
		sendTags.add(tag);
		try {
			Map<String, Object> req = StrictJson.object(StrictJson.parse(body));
			long id = ((BigDecimal) req.get("id")).longValueExact();
			String raw = StrictJson.string(StrictJson.array(req.get("params"))
					.get(0));
			byte[] hash = Keccak.hash(EthNetFake.bytes(raw));
			return new EthRpc.Posted(true, EthNetFake.result(id,
					EthNetFake.hex(hash)));
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private static final class Steps implements EthWalletManager.Scheduler {

		final List<Runnable> tasks = new ArrayList<>();
		final List<Long> delays = new ArrayList<>();
		final List<Boolean> cancelled = new ArrayList<>();
		final List<Boolean> ran = new ArrayList<>();

		@Override
		public EthWalletManager.Cancellable schedule(Runnable task,
				long delayMs) {
			int i = tasks.size();
			tasks.add(task);
			delays.add(delayMs);
			cancelled.add(false);
			ran.add(false);
			return () -> cancelled.set(i, true);
		}

		void run(int i) {
			ran.set(i, true);
			if (!cancelled.get(i)) tasks.get(i).run();
		}

		void runStarted(int i) {
			ran.set(i, true);
			tasks.get(i).run();
		}

		void runAll() {
			for (int i = 0; i < tasks.size(); i++) {
				if (!ran.get(i)) run(i);
			}
		}
	}

	private interface Call {
		void run() throws Exception;
	}

	private static void reason(EthWalletException.Reason r, Call c)
			throws Exception {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private void unlock() throws Exception {
		if (!manager.credentialExists()) {
			manager.setupCredential("PIN", PIN.toCharArray());
		}
		assertTrue(manager.unlockSection(PIN.toCharArray()));
	}

	private String createOpen(@Nullable String password) throws Exception {
		unlock();
		String id = manager.create("main", EthFakeStore.WORDS.toCharArray(),
				password == null ? null : password.toCharArray());
		manager.openChecked(id,
				password == null ? null : password.toCharArray());
		return id;
	}

	@Test
	public void theSectionHasItsOwnCredentialBesideBitcoins() throws Exception {
		assertFalse(manager.credentialExists());
		reason(EthWalletException.Reason.SESSION_INVALIDATED, manager::wallets);
		char[] pin = PIN.toCharArray();
		manager.setupCredential("PIN", pin);
		assertArrayEquals(new char[4], pin);
		assertTrue(manager.credentialExists());
		assertTrue(manager.credentialIsPin());
		JSONObject root = sectionSettings.read();
		assertFalse(root.has("authHash"));
		assertTrue(root.getJSONObject(EthSettings.SECTION)
				.getJSONObject("_auth").has("authHash"));
		assertFalse(bitcoin.exists());
		bitcoin.setup("PASSWORD", "btc-secret".toCharArray());
		assertTrue(bitcoin.exists());
		assertFalse(bitcoin.isPin());
		assertTrue(manager.credentialIsPin());
		assertFalse(bitcoin.matches(PIN.toCharArray()));
		assertFalse(manager.unlockSection("btc-secret".toCharArray()));
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		assertTrue(bitcoin.matches("btc-secret".toCharArray()));
		reason(EthWalletException.Reason.CREDENTIAL_EXISTS,
				() -> manager.setupCredential("PIN", "1111".toCharArray()));
		manager.changeCredential(PIN.toCharArray(), "PASSWORD",
				"longer".toCharArray());
		assertFalse(manager.credentialIsPin());
		assertTrue(manager.unlockSection("longer".toCharArray()));
		assertTrue(bitcoin.matches("btc-secret".toCharArray()));
	}

	@Test
	public void repeatedFailuresLockTheSection() throws Exception {
		String id = createOpen(null);
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, "0000".toCharArray(), null, false));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, "0000".toCharArray(), null, false));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.delete(id, "0000".toCharArray(), null, false));
		assertFalse(manager.sectionUnlocked());
		assertNull(manager.openWalletId());
		assertEquals(1, store.wallets.size());
	}

	@Test
	public void theSectionIsBoundToTheLockGeneration() throws Exception {
		createOpen(null);
		assertTrue(manager.sectionUnlocked());
		vault.generation++;
		assertFalse(manager.sectionUnlocked());
		assertNull(manager.openWalletId());
		reason(EthWalletException.Reason.SESSION_INVALIDATED, manager::wallets);
		assertTrue(WalletLockHooks.isRegistered(manager.gate()));
	}

	@Test
	public void aWalletIsCreatedListedOpenedAndShowsItsVerifiedAddress()
			throws Exception {
		String id = createOpen(null);
		List<WalletRecord> wallets = manager.wallets();
		assertEquals(1, wallets.size());
		assertEquals("main", manager.displayName(wallets.get(0)));
		assertEquals(id, manager.openWalletId());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		EthBalances shown = manager.refreshBalances(id);
		assertEquals(EthFixture.ETH,
				shown.amounts().get(WalletBalanceCache.Asset.ETH));
		manager.rename(id, "daily");
		assertEquals("daily", manager.displayName(manager.wallets().get(0)));
	}

	@Test
	public void aSendRunsThroughTheSectionCredentialAndTheSendEndpoint()
			throws Exception {
		String id = createOpen("pw");
		EthWallet.SendRequest request = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH,
				EthFixture.DEST.toChecksumString(),
				EthFixture.ETH.divide(BigInteger.TEN), false, false, null,
				false);
		EthSendPlan plan = manager.prepare(id, request, "USD");
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.authorize(plan, "1111".toCharArray(),
						"pw".toCharArray()));
		char[] password = "pw".toCharArray();
		EthSendGate.Authorization auth = manager.authorize(plan,
				PIN.toCharArray(), password);
		assertArrayEquals(new char[2], password);
		EthWallet.SendResult sent = manager.send(auth, plan);
		assertTrue(sent.anySent());
		assertEquals(EthJournal.State.SENT, sent.states.get(0));
		assertEquals(EthTorIsolation.send(id, cfg.sendEndpoint()),
				sendTags.get(0));
		assertEquals(1, manager.history(id).size());
	}

	@Test
	public void lockingTheVaultForgetsEverything() throws Exception {
		String id = createOpen(null);
		EthWallet.SendRequest request = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH,
				EthFixture.DEST.toChecksumString(),
				EthFixture.ETH.divide(BigInteger.TEN), false, false, null,
				false);
		EthSendPlan plan = manager.prepare(id, request, "USD");
		EthSendGate.Authorization auth = manager.authorize(plan,
				PIN.toCharArray(), null);
		List<String> polled = new ArrayList<>();
		manager.startPolling(id, (w, bal) -> polled.add(w));
		vault.lock();
		assertTrue(auth.isInvalidated());
		assertFalse(manager.sectionUnlocked());
		assertNull(manager.openWalletId());
		assertTrue(steps.cancelled.get(0));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.balances(id));
		steps.runAll();
		assertTrue(polled.isEmpty());
		vault.unlocked = true;
		assertFalse("a new unlock is needed", manager.sectionUnlocked());
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.send(auth, plan));
		assertTrue(sendTags.isEmpty());
	}

	@Test
	public void pollingRunsWithJitterWhileTheScreenIsOpen() throws Exception {
		String id = createOpen(null);
		List<String> polled = new ArrayList<>();
		manager.startPolling(id, (w, bal) -> polled.add(w));
		assertEquals(Long.valueOf(0), steps.delays.get(0));
		steps.run(0);
		assertEquals(2, polled.size());
		assertEquals(Long.valueOf(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2), steps.delays.get(1));
		assertFalse(priceTags.isEmpty());
		for (String tag : priceTags) {
			assertEquals(EthTorIsolation.price(id), tag);
		}
		manager.stopPolling();
		assertTrue(steps.cancelled.get(1));
		steps.runAll();
		assertEquals(2, polled.size());
		manager.startPolling(id, (w, bal) -> polled.add(w));
		manager.close();
		steps.runAll();
		assertEquals(2, polled.size());
	}

	private static class Seen implements EthWalletManager.Listener {

		final List<String> events = new ArrayList<>();
		final List<EthBalances> balances = new ArrayList<>();
		final List<Integer> rowsAtPublish = new ArrayList<>();
		@Nullable
		EthWalletManager from;

		@Override
		public void onPolled(String walletId, EthBalances b) {
			events.add("polled");
			balances.add(b);
			EthWalletManager m = from;
			if (m == null) return;
			try {
				rowsAtPublish.add(m.history(walletId).size());
			} catch (EthWalletException e) {
				throw new AssertionError(e);
			}
		}

		@Override
		public void onRefreshing(String walletId, boolean active) {
			events.add(active ? "start" : "done");
		}
	}

	private void pinnedTokensAnswer() {
		for (EthNetFake.Node n : Arrays.asList(a, b)) {
			n.code = "0x6060";
			n.answer(EthTokens.DAI.contract, Erc20Calls.decimals(),
					FakeChainSource.word(18));
			n.answer(EthTokens.DAI.contract, Erc20Calls.symbol(),
					FakeChainSource.string("DAI"));
			n.answer(EthTokens.USDT.contract, Erc20Calls.decimals(),
					FakeChainSource.word(6));
			n.answer(EthTokens.USDT.contract, Erc20Calls.symbol(),
					FakeChainSource.string("USDT"));
		}
	}

	@Test
	public void openingRefreshesAtOnceAndPublishesBalancesBeforeHistory()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		assertTrue(manager.balances(id).isEmpty());
		Seen seen = new Seen();
		manager.startPolling(id, seen);
		assertEquals(1, steps.delays.size());
		assertEquals(Long.valueOf(0), steps.delays.get(0));
		int before = net.calls.size();
		List<Integer> callsAtPublish = new ArrayList<>();
		manager.stopPolling();
		Seen counting = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances b) {
				super.onPolled(walletId, b);
				callsAtPublish.add(net.calls.size() - before);
			}
		};
		manager.startPolling(id, counting);
		steps.run(1);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				counting.events);
		assertTrue(counting.balances.get(0).isConfirmed(
				WalletBalanceCache.Asset.ETH));
		assertEquals(EthFixture.ETH, counting.balances.get(0).get(
				WalletBalanceCache.Asset.ETH));
		assertTrue(callsAtPublish.get(0) < callsAtPublish.get(1));
		for (EthNetFake.Call c : net.calls.subList(before,
				before + callsAtPublish.get(0))) {
			assertNotEquals("eth_getLogs", c.method);
			assertNotEquals("eth_getTransactionCount", c.method);
		}
	}

	@Test
	public void returningRefreshesAtOnceOnlyWhenTheLastReadIsOlderThanTheLimit()
			throws Exception {
		String id = createOpen(null);
		Seen seen = new Seen();
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Long.valueOf(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2), steps.delays.get(1));
		manager.stopPolling();
		wall.addAndGet(10_000);
		manager.startPolling(id, seen);
		assertEquals(Long.valueOf(EthWalletManager.REFRESH_FRESH_MS - 10_000),
				steps.delays.get(2));
		assertFalse(manager.refreshIfStale(id));
		assertEquals(3, steps.delays.size());
		wall.addAndGet(EthWalletManager.REFRESH_FRESH_MS);
		assertTrue(manager.refreshIfStale(id));
		assertTrue(steps.cancelled.get(2));
		assertEquals(Long.valueOf(0), steps.delays.get(3));
		steps.run(3);
		assertEquals(4, seen.balances.size());
		assertFalse(manager.refreshIfStale(id));
		manager.stopPolling();
		wall.addAndGet(EthWalletManager.REFRESH_FRESH_MS + 1);
		manager.startPolling(id, seen);
		assertEquals(Long.valueOf(0),
				steps.delays.get(steps.delays.size() - 1));
		manager.stopPolling();
		assertFalse(manager.refreshIfStale(id));
	}

	@Test
	public void aFailedReadDoesNotCountAsARefresh() throws Exception {
		String id = createOpen(null);
		pinnedTokensAnswer();
		a.down = true;
		b.down = true;
		Seen seen = new Seen();
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				seen.events);
		assertTrue(seen.balances.get(0).isEmpty());
		manager.stopPolling();
		a.down = false;
		b.down = false;
		manager.startPolling(id, seen);
		assertEquals(Long.valueOf(0),
				steps.delays.get(steps.delays.size() - 1));
		steps.run(steps.delays.size() - 1);
		assertTrue(seen.balances.get(2).isConfirmed(
				WalletBalanceCache.Asset.ETH));
		assertTrue(seen.balances.get(2).isConfirmed(
				WalletBalanceCache.Asset.DAI));
	}

	@Test
	public void theSecondPublishOfACycleCarriesARefreshMadeMeanwhile()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		BigInteger later = EthFixture.ETH.multiply(BigInteger.valueOf(3));
		Seen seen = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				if (balances.size() != 1) return;
				a.balance = later;
				b.balance = later;
				try {
					manager.refreshBalances(walletId);
				} catch (EthWalletException e) {
					throw new AssertionError(e);
				}
			}
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				seen.events);
		assertEquals(EthFixture.ETH, seen.balances.get(0).get(
				WalletBalanceCache.Asset.ETH));
		assertEquals(later, seen.balances.get(1).get(
				WalletBalanceCache.Asset.ETH));
		assertTrue(seen.balances.get(1).isConfirmed(
				WalletBalanceCache.Asset.ETH));
		assertEquals(later, manager.balances(id).get(
				WalletBalanceCache.Asset.ETH));
	}

	@Test
	public void theSecondPublishOfACycleLeavesOutATokenHiddenMeanwhile()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		Seen seen = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				if (balances.size() != 1) return;
				try {
					manager.setTokenShown(walletId,
							WalletBalanceCache.Asset.DAI, false);
				} catch (Exception e) {
					throw new AssertionError(e);
				}
			}
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(2, seen.balances.size());
		assertNotNull(seen.balances.get(0).get(WalletBalanceCache.Asset.DAI));
		assertNull(seen.balances.get(1).get(WalletBalanceCache.Asset.DAI));
		assertNotNull(seen.balances.get(1).get(
				WalletBalanceCache.Asset.USDT));
		assertNotNull(seen.balances.get(1).get(WalletBalanceCache.Asset.ETH));
	}

	@Test
	public void aStopAndStartWhileACycleRunsLeavesOnePollChainAndUsesItsRead()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		List<Integer> askedAtPublish = new ArrayList<>();
		Seen next = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				askedAtPublish.add(net.calls.size());
			}
		};
		Seen first = new Seen() {
			@Override
			public void onRefreshing(String walletId, boolean active) {
				super.onRefreshing(walletId, active);
				if (!active || events.size() != 1) return;
				manager.stopPolling();
				try {
					manager.startPolling(walletId, next);
				} catch (EthWalletException e) {
					throw new AssertionError(e);
				}
			}
		};
		manager.startPolling(id, first);
		int before = net.calls.size();
		steps.run(0);
		assertEquals(java.util.Collections.singletonList("start"),
				first.events);
		assertTrue(first.balances.isEmpty());
		assertEquals(2, steps.tasks.size());
		assertEquals(Long.valueOf(0), steps.delays.get(1));
		int afterFirst = net.calls.size();
		assertTrue(afterFirst > before);
		steps.run(1);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				next.events);
		assertEquals(Integer.valueOf(afterFirst), askedAtPublish.get(0));
		assertTrue(next.balances.get(0).isConfirmed(
				WalletBalanceCache.Asset.ETH));
		assertEquals(EthFixture.ETH, next.balances.get(0).get(
				WalletBalanceCache.Asset.ETH));
		assertEquals(java.util.Collections.singletonList("start"),
				first.events);
		assertEquals(3, steps.tasks.size());
		assertEquals(Long.valueOf(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2), steps.delays.get(2));
		int afterSecond = net.calls.size();
		steps.run(2);
		assertTrue(net.calls.size() > afterSecond);
		assertTrue(askedAtPublish.get(2) > afterSecond);
		assertEquals(4, steps.tasks.size());
	}

	@Test
	public void comingBackDuringARunningCycleStartsNoSecondChain()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		List<Boolean> answers = new ArrayList<>();
		Seen seen = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				answers.add(manager.refreshIfStale(walletId));
			}
		};
		manager.startPolling(id, seen);
		wall.addAndGet(EthWalletManager.REFRESH_FRESH_MS * 2);
		steps.run(0);
		assertEquals(Arrays.asList(true, true), answers);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				seen.events);
		assertEquals(2, steps.tasks.size());
		assertFalse(steps.cancelled.get(1));
	}

	@Test
	public void aTaskThatHadStartedWhenItWasCancelledAddsNoSecondChain()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		Seen seen = new Seen();
		manager.startPolling(id, seen);
		assertTrue(manager.refreshIfStale(id));
		assertTrue(steps.cancelled.get(0));
		assertEquals(2, steps.tasks.size());
		steps.runStarted(0);
		assertTrue(seen.events.isEmpty());
		assertEquals(2, steps.tasks.size());
		steps.run(1);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				seen.events);
		assertEquals(3, steps.tasks.size());
		manager.stopPolling();
		Seen next = new Seen();
		manager.startPolling(id, next);
		assertTrue(steps.cancelled.get(2));
		assertEquals(4, steps.tasks.size());
		steps.runStarted(2);
		assertTrue(next.events.isEmpty());
		assertEquals(4, seen.events.size());
		assertEquals(4, steps.tasks.size());
		steps.run(3);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				next.events);
		assertEquals(5, steps.tasks.size());
	}

	@Test
	public void anUnexpectedFailureInsideACycleEndsItAndThePollGoesOn()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		Seen seen = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				if (balances.size() == 1) {
					throw new IllegalStateException("broken");
				}
			}
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Arrays.asList("start", "polled", "done"), seen.events);
		assertEquals(2, steps.tasks.size());
		assertEquals(Long.valueOf(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2), steps.delays.get(1));
		assertFalse(steps.cancelled.get(1));
		steps.run(1);
		assertEquals(Arrays.asList("start", "polled", "done", "start",
				"polled", "polled", "done"), seen.events);
		assertEquals(3, steps.tasks.size());
		assertFalse(manager.refreshIfStale(id));
	}

	@Test
	public void aFailureInACycleThatWasReplacedReportsNothingToItsListener()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen("pw");
		Seen later = new Seen();
		Seen seen = new Seen() {
			@Override
			public void onPolled(String walletId, EthBalances shown) {
				super.onPolled(walletId, shown);
				manager.stopPolling();
				try {
					manager.startPolling(walletId, later);
				} catch (EthWalletException e) {
					throw new AssertionError(e);
				}
				throw new IllegalStateException("broken");
			}
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Arrays.asList("start", "polled"), seen.events);
		assertTrue(later.events.isEmpty());
		assertEquals(2, steps.tasks.size());
		assertFalse(steps.cancelled.get(1));
		steps.run(1);
		assertEquals(Arrays.asList("start", "polled"), seen.events);
		assertEquals(Arrays.asList("start", "polled", "polled", "done"),
				later.events);
		assertEquals(3, steps.tasks.size());
	}

	@Test
	public void aNewWalletListsWhatArrivedBeforeItsFirstRead()
			throws Exception {
		String id = createOpen("pw");
		Seen seen = new Seen();
		seen.from = manager;
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Integer.valueOf(1), seen.rowsAtPublish.get(0));
		List<EthWallet.HistoryRow> rows = manager.history(id);
		int eth = 0;
		for (EthWallet.HistoryRow r : rows) {
			if (r.asset != WalletBalanceCache.Asset.ETH) continue;
			eth++;
			assertEquals(EthWallet.HistoryRow.Direction.IN, r.direction);
			assertEquals(EthFixture.ETH, r.amount);
		}
		assertEquals(1, eth);
	}

	@Test
	public void aPasswordChangeMovesTheRecordsAndRebuildsTheWallet()
			throws Exception {
		String id = createOpen("old");
		byte[] journal = {1, 2, 3};
		store.writeWalletSecret(id, EthJournalStore.JOURNAL_ITEM, journal);
		EthSettings settings = new EthSettings(store);
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.changePassword(id, "bad".toCharArray(),
						"new".toCharArray()));
		assertEquals(id, manager.openWalletId());
		char[] oldPw = "old".toCharArray();
		char[] newPw = "new".toCharArray();
		String newId = manager.changePassword(id, oldPw, newPw);
		assertArrayEquals(new char[3], oldPw);
		assertArrayEquals(new char[3], newPw);
		assertNotEquals(id, newId);
		assertEquals(1, store.wallets.size());
		assertEquals(newId, store.wallets.get(0).id);
		assertArrayEquals(journal, store.readWalletSecret(newId,
				EthJournalStore.JOURNAL_ITEM));
		assertNull(store.readWalletSecret(id, EthJournalStore.JOURNAL_ITEM));
		assertEquals(EthFixture.OWN, settings.address(newId));
		assertNull(settings.address(id));
		assertEquals(newId, manager.openWalletId());
		assertNotNull(manager.balances(newId));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.balances(id));
		assertNotNull(store.loadMnemonicChars(newId, "new".toCharArray()));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(newId));
		manager.close();
		manager.openChecked(newId, "new".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(newId));
	}

	@Test
	public void deleteNeedsTheCredentialAndRemovesTheWallet() throws Exception {
		String id = createOpen(null);
		store.writeWalletSecret(id, EthJournalStore.JOURNAL_ITEM,
				new byte[] {4});
		manager.refreshBalances(id);
		reason(EthWalletException.Reason.JOURNAL_UNREADABLE,
				() -> manager.delete(id, PIN.toCharArray(), null, false));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, "9999".toCharArray(), null, true));
		assertEquals(1, store.wallets.size());
		char[] pin = PIN.toCharArray();
		manager.delete(id, pin, null, true);
		assertArrayEquals(new char[4], pin);
		assertTrue(store.wallets.isEmpty());
		assertNull(store.readWalletSecret(id, EthJournalStore.JOURNAL_ITEM));
		assertNull(new EthSettings(store).address(id));
		assertNull(manager.openWalletId());
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.balances(id));
		assertTrue(manager.wallets().isEmpty());
	}

	@Test
	public void nodeSettingsAreSavedAndUsedFromTheNextRead() throws Exception {
		String id = createOpen(null);
		assertEquals(EthEndpointConfig.defaults().readA,
				manager.nodeConfig().readA);
		manager.refreshBalances(id);
		assertEquals(EthEndpointConfig.Health.State.OK,
				manager.nodeState(cfg.readAEndpoint()));
		EthEndpointConfig own = EthEndpointConfig.defaults().withOwnNode(
				"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545",
				false);
		manager.saveNodeConfig(own);
		assertTrue(manager.nodeConfig().hasOwnNode());
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				manager.nodeState(cfg.readAEndpoint()));
		int before = net.calls.size();
		manager.refreshBalances(id);
		for (int i = before; i < net.calls.size(); i++) {
			assertEquals(own.ownNodeEndpoint().url, net.calls.get(i).url);
		}
	}

	@Test
	public void restoreFromADateNeedsTheNetworkFirst() throws Exception {
		unlock();
		a.down = true;
		b.down = true;
		reason(EthWalletException.Reason.SOURCES_UNAVAILABLE,
				() -> manager.restore("r", EthFakeStore.WORDS.toCharArray(),
						null, wall.get() - 86_400_000L));
		assertTrue(store.wallets.isEmpty());
		a.down = false;
		b.down = false;
		a.head = 100_000;
		b.head = 100_000;
		String id = manager.restore("r", EthFakeStore.WORDS.toCharArray(),
				null, wall.get() - 86_400_000L);
		assertEquals(BigInteger.valueOf(100_000 - 7200),
				new EthSettings(store).startBlock(id));
		String plain = manager.restore("p", EthFakeStore.WORDS.toCharArray(),
				null, null);
		assertNull(new EthSettings(store).startBlock(plain));
		assertTrue(Arrays.asList(id, plain).containsAll(
				Arrays.asList(store.wallets.get(0).id,
						store.wallets.get(1).id)));
	}

	private static final byte[] JOURNAL = {7, 7, 7};
	private static final byte[] HISTORY = {8, 8};
	private static final String FEE = "{\"base\":1}";

	private EthWallet.SendRequest tenth() {
		return new EthWallet.SendRequest(WalletBalanceCache.Asset.ETH,
				EthFixture.DEST.toChecksumString(),
				EthFixture.ETH.divide(BigInteger.TEN), false, false, null,
				false);
	}

	private JSONObject ethSection() throws Exception {
		return new JSONObject(store.settings)
				.getJSONObject(EthSettings.SECTION);
	}

	private void putInEth(String key, JSONObject value) throws Exception {
		JSONObject root = new JSONObject(store.settings);
		root.getJSONObject(EthSettings.SECTION).put(key, value);
		store.settings = root.toString();
	}

	private String seeded() throws Exception {
		String id = createOpen("oldpass");
		store.writeWalletSecret(id, EthJournalStore.JOURNAL_ITEM, JOURNAL);
		store.writeWalletSecret(id, EthJournalStore.HISTORY_ITEM, HISTORY);
		putInEth(EthWalletManager.FEE_KEY, new JSONObject().put(id, FEE));
		return id;
	}

	private void resetHooks() {
		store.failSettingsAt = -1;
		store.settingsWrites = 0;
		store.failAfter = -1;
		store.writes = 0;
		store.failDelete.clear();
		store.failRemove.clear();
	}

	private void assertOnly(String id, String password) throws Exception {
		List<WalletRecord> listed = manager.wallets();
		assertEquals(1, listed.size());
		assertEquals(id, listed.get(0).id);
		assertEquals(1, store.wallets.size());
		assertEquals(id, store.wallets.get(0).id);
		JSONObject eth = ethSection();
		assertFalse(eth.has(EthWalletManager.MOVE_KEY));
		assertArrayEquals(JOURNAL, store.readWalletSecret(id,
				EthJournalStore.JOURNAL_ITEM));
		assertArrayEquals(HISTORY, store.readWalletSecret(id,
				EthJournalStore.HISTORY_ITEM));
		for (String key : store.secrets.keySet()) {
			assertTrue(key, key.startsWith(id + "/"));
		}
		assertEquals(EthFixture.OWN, new EthSettings(store).address(id));
		JSONObject fee = eth.getJSONObject(EthWalletManager.FEE_KEY);
		assertEquals(1, fee.length());
		assertEquals(FEE, fee.getString(id));
		for (java.util.Iterator<String> k = eth.keys(); k.hasNext(); ) {
			String key = k.next();
			assertTrue(key, key.startsWith("_") || key.equals(id));
		}
		assertNotNull(store.loadMnemonicChars(id, password.toCharArray()));
		assertNotNull(manager.openChecked(id, password.toCharArray()));
	}

	@Test
	public void pollingDoesNotCountAsVaultActivity() throws Exception {
		InMemoryVault memory = new InMemoryVault();
		WalletStore backing = new WalletStore(memory.manager);
		BtcWalletSettings both = new BtcWalletSettings(backing);
		Steps own = new Steps();
		EthWalletManager m = new EthWalletManager(memory.manager, backing,
				WalletCredential.forSection(both, clock::get,
						EthSettings.SECTION),
				new WalletCredential(both, clock::get),
				new WalletBalanceCache(backing, () -> memory.unlocked), net,
				this::echo, (url, tag) -> "{\"error\":[],\"result\":{\"X\":"
						+ "{\"c\":[\"1.00\",\"0.1\"]}}}",
				own, wall::get, clock::get, bound -> bound / 2);
		m.setupCredential("PIN", PIN.toCharArray());
		assertTrue(m.unlockSection(PIN.toCharArray()));
		String id = m.create("main", EthFakeStore.WORDS.toCharArray(), null);
		m.openChecked(id, null);
		List<String> polled = new ArrayList<>();
		m.startPolling(id, (w, bal) -> polled.add(w));
		long before = memory.lastActivityTime;
		own.run(0);
		assertEquals(2, polled.size());
		assertEquals(before, memory.lastActivityTime);
		wall.addAndGet(EthWalletManager.PRICE_EVERY_MS * 2);
		own.run(1);
		assertEquals(4, polled.size());
		assertEquals(before, memory.lastActivityTime);
		assertNotNull(m.rates());
		assertEquals(before, memory.lastActivityTime);
		m.wallets();
		assertNotEquals(before, memory.lastActivityTime);
	}

	@Test
	public void deleteWaitsForPendingTransactionsUnlessAcknowledged()
			throws Exception {
		String id = createOpen(null);
		manager.refreshBalances(id);
		EthSendPlan plan = manager.prepare(id, tenth(), "USD");
		manager.send(manager.authorize(plan, PIN.toCharArray(), null), plan);
		char[] pin = PIN.toCharArray();
		reason(EthWalletException.Reason.PENDING_TRANSACTIONS,
				() -> manager.delete(id, pin, null, false));
		assertArrayEquals(new char[4], pin);
		assertEquals(1, store.wallets.size());
		assertEquals(id, manager.openWalletId());
		Map<WalletBalanceCache.Asset, BigInteger> known =
				manager.lastKnownNonZeroBalances(id);
		assertEquals(EthFixture.ETH, known.get(WalletBalanceCache.Asset.ETH));
		for (BigInteger v : known.values()) assertEquals(1, v.signum());
		manager.delete(id, PIN.toCharArray(), null, true);
		assertTrue(store.wallets.isEmpty());
		assertNull(store.readWalletSecret(id, EthJournalStore.JOURNAL_ITEM));
	}

	@Test
	public void deleteNeedsTheWalletsOwnPasswordWhenItHasOne()
			throws Exception {
		String id = createOpen("walletpw");
		reason(EthWalletException.Reason.EMPTY_PASSWORD,
				() -> manager.delete(id, PIN.toCharArray(), null, false));
		char[] wrong = "nottheone".toCharArray();
		char[] pin = PIN.toCharArray();
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, pin, wrong, false));
		assertArrayEquals(new char[9], wrong);
		assertArrayEquals(new char[4], pin);
		assertEquals(1, store.wallets.size());
		assertTrue(manager.sectionUnlocked());
		char[] right = "walletpw".toCharArray();
		manager.delete(id, PIN.toCharArray(), right, false);
		assertArrayEquals(new char[8], right);
		assertTrue(store.wallets.isEmpty());
	}

	@Test
	public void aClosedWalletWritesNothingAfterDelete() throws Exception {
		String id = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, null);
		EthJournalStore journals = new EthJournalStore(store);
		EthEndpointConfig.Health health = new EthEndpointConfig.Health();
		EthWallet w = new EthWallet(id, EthFixture.OWN,
				new EthNetworkSource(id, () -> cfg, () -> health, net,
						this::echo, EthFeeGuard.inMemory()),
				journals, null, null, wall::get);
		w.close();
		assertTrue(w.isClosed());
		reason(EthWalletException.Reason.SESSION_INVALIDATED, w::poll);
		assertTrue(store.secrets.isEmpty());
		assertTrue(journals.writeHistory(id, EthHistory.empty()));
		store.deleteWallet(id);
		store.secrets.clear();
		assertFalse(journals.writeHistory(id, EthHistory.empty()));
		assertTrue(store.secrets.isEmpty());
	}

	@Test
	public void pollingStopsWritingOnceTheWalletIsDeleted() throws Exception {
		String id = createOpen(null);
		List<String> polled = new ArrayList<>();
		manager.startPolling(id, (w, bal) -> polled.add(w));
		manager.delete(id, PIN.toCharArray(), null, false);
		store.secrets.clear();
		steps.runAll();
		assertTrue(polled.isEmpty());
		assertTrue(store.secrets.isEmpty());
	}

	@Test
	public void aFailedPasswordChangeLeavesTheOldWalletWhole()
			throws Exception {
		String id = seeded();
		String[] modes = {"marker", "journal", "settings", "fee", "delete"};
		for (String mode : modes) {
			resetHooks();
			switch (mode) {
				case "marker":
					store.failSettingsAt = 0;
					break;
				case "journal":
					store.failAfter = 1;
					break;
				case "settings":
					store.failSettingsAt = 1;
					break;
				case "fee":
					store.failSettingsAt = 2;
					break;
				default:
					store.failDelete.add(id);
					break;
			}
			char[] oldPw = "oldpass".toCharArray();
			char[] newPw = "newpass".toCharArray();
			try {
				manager.changePassword(id, oldPw, newPw);
				fail(mode);
			} catch (EthWalletException e) {
				assertEquals(mode, EthWalletException.Reason.STORAGE_FAILED,
						e.reason());
			}
			assertArrayEquals(new char[7], oldPw);
			assertArrayEquals(new char[7], newPw);
			resetHooks();
			assertOnly(id, "oldpass");
			assertEquals(id, manager.openWalletId());
		}
	}

	@Test
	public void aPasswordChangeFinishesItsCleanupOnTheNextOpen()
			throws Exception {
		String id = seeded();
		store.failRemove.add(id);
		String newId = manager.changePassword(id, "oldpass".toCharArray(),
				"newpass".toCharArray());
		assertTrue(ethSection().has(EthWalletManager.MOVE_KEY));
		assertNull(manager.openWalletId());
		assertEquals(1, store.wallets.size());
		assertEquals(newId, store.wallets.get(0).id);
		reason(EthWalletException.Reason.MIGRATION_PENDING,
				() -> manager.openChecked(newId, "newpass".toCharArray()));
		store.failRemove.clear();
		assertOnly(newId, "newpass");
		resetHooks();
		String third = manager.changePassword(newId, "newpass".toCharArray(),
				"thirdpass".toCharArray());
		store.failSettingsAt = -1;
		assertOnly(third, "thirdpass");
		assertEquals(third, manager.openWalletId());
		for (int at = 3; at <= 5; at++) {
			String from = manager.openWalletId();
			resetHooks();
			store.failSettingsAt = at;
			String to = manager.changePassword(from, "thirdpass".toCharArray(),
					"thirdpass".toCharArray());
			assertNotEquals(from, to);
			resetHooks();
			assertOnly(to, "thirdpass");
		}
	}

	@Test
	public void aPasswordChangeCutShortIsHealedFromTheMarker()
			throws Exception {
		String id = seeded();
		EthSettings settings = new EthSettings(store);
		String to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "x");
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(id, to));
		assertEquals(1, manager.wallets().size());
		assertOnly(id, "oldpass");
		to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "x");
		store.writeWalletSecret(to, EthJournalStore.JOURNAL_ITEM, JOURNAL);
		store.writeWalletSecret(to, EthJournalStore.HISTORY_ITEM, HISTORY);
		settings.copy(id, to);
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(id, to));
		assertOnly(id, "oldpass");
		to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "x");
		settings.copy(id, to);
		store.deleteWallet(to);
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(id, to));
		assertOnly(id, "oldpass");
		to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "x");
		store.failDelete.add(to);
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(id, to));
		List<WalletRecord> listed = manager.wallets();
		assertEquals(1, listed.size());
		assertEquals(id, listed.get(0).id);
		String pendingTo = to;
		reason(EthWalletException.Reason.MIGRATION_PENDING,
				() -> manager.openChecked(id, "oldpass".toCharArray()));
		reason(EthWalletException.Reason.MIGRATION_PENDING,
				() -> manager.openChecked(pendingTo, "x".toCharArray()));
		reason(EthWalletException.Reason.MIGRATION_PENDING,
				() -> manager.delete(id, PIN.toCharArray(), null, true));
		store.failDelete.clear();
		assertOnly(id, "oldpass");
	}

	@Test
	public void aCutShortChangeRollsForwardOnceTheOldWalletIsGone()
			throws Exception {
		String id = seeded();
		String to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "x");
		store.writeWalletSecret(to, EthJournalStore.JOURNAL_ITEM, JOURNAL);
		store.writeWalletSecret(to, EthJournalStore.HISTORY_ITEM, HISTORY);
		new EthSettings(store).copy(id, to);
		putInEth(EthWalletManager.FEE_KEY,
				new JSONObject().put(id, FEE).put(to, FEE));
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(id, to));
		store.deleteWallet(id);
		assertOnly(to, "x");
		String second = seededAgain(to);
		assertNotNull(second);
	}

	private String seededAgain(String keep) throws Exception {
		String to = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS, "y");
		store.removeWalletSecret(keep, EthJournalStore.JOURNAL_ITEM);
		store.writeWalletSecret(to, EthJournalStore.JOURNAL_ITEM, JOURNAL);
		putInEth(EthWalletManager.MOVE_KEY, new JSONObject().put(keep, to));
		manager.wallets();
		assertEquals(1, store.wallets.size());
		assertEquals(to, store.wallets.get(0).id);
		assertArrayEquals(JOURNAL, store.readWalletSecret(to,
				EthJournalStore.JOURNAL_ITEM));
		assertEquals(EthFixture.OWN, new EthSettings(store).address(to));
		assertFalse(ethSection().has(EthWalletManager.MOVE_KEY));
		return to;
	}

	@Test
	public void aSendNeedsASendEndpointRunByAnotherOperator()
			throws Exception {
		String id = createOpen(null);
		assertTrue(manager.sendOperatorDistinct(id));
		manager.saveNodeConfig(cfg.withSend("https://rpc2.publicnode.com"));
		manager.refreshBalances(id);
		assertFalse(manager.sendOperatorDistinct(id));
		reason(EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT,
				() -> manager.prepare(id, tenth(), "USD"));
		assertTrue(sendTags.isEmpty());
	}

	@Test
	public void aSendEndpointOnAnotherChainIsNeverWrittenTo() throws Exception {
		String id = createOpen(null);
		s.chainId = 5;
		EthSendPlan plan = manager.prepare(id, tenth(), "USD");
		EthWallet.SendResult sent = manager.send(
				manager.authorize(plan, PIN.toCharArray(), null), plan);
		assertFalse(sent.anySent());
		assertTrue(sendTags.isEmpty());
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				manager.nodeState(cfg.sendEndpoint()));
	}

	@Test
	public void savingNodeSettingsVoidsAnApprovedSend() throws Exception {
		String id = createOpen(null);
		EthSendPlan plan = manager.prepare(id, tenth(), "USD");
		EthSendGate.Authorization auth = manager.authorize(plan,
				PIN.toCharArray(), null);
		manager.saveNodeConfig(cfg);
		assertTrue(auth.isInvalidated());
		try {
			manager.send(auth, plan);
			fail();
		} catch (EthWalletException expected) {
		}
		assertTrue(sendTags.isEmpty());
	}

	@Test
	public void reusingABitcoinPhraseNeedsTheBitcoinCredentialAndAsStrongAPassword()
			throws Exception {
		unlock();
		String btc = store.addWallet(WalletCoin.BTC, EthFakeStore.WORDS,
				"btcpass1");
		char[] none = "anything".toCharArray();
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.reuseBitcoinPhrase(btc, none,
						"btcpass1".toCharArray(), "e",
						"longerpass".toCharArray(), null));
		assertArrayEquals(new char[8], none);
		bitcoin.setup("PASSWORD", "btc-secret".toCharArray());
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.reuseBitcoinPhrase(btc, "btc-wrong".toCharArray(),
						"btcpass1".toCharArray(), "e",
						"longerpass".toCharArray(), null));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.reuseBitcoinPhrase(btc,
						"btc-secret".toCharArray(), "btcwrong".toCharArray(),
						"e", "longerpass".toCharArray(), null));
		reason(EthWalletException.Reason.WEAK_PASSWORD,
				() -> manager.reuseBitcoinPhrase(btc,
						"btc-secret".toCharArray(), "btcpass1".toCharArray(),
						"e", null, null));
		char[] shorter = "short".toCharArray();
		reason(EthWalletException.Reason.WEAK_PASSWORD,
				() -> manager.reuseBitcoinPhrase(btc,
						"btc-secret".toCharArray(), "btcpass1".toCharArray(),
						"e", shorter, null));
		assertArrayEquals(new char[5], shorter);
		assertEquals(1, store.wallets.size());
		char[] cred = "btc-secret".toCharArray();
		char[] btcPw = "btcpass1".toCharArray();
		char[] ethPw = "longerpass".toCharArray();
		String id = manager.reuseBitcoinPhrase(btc, cred, btcPw, "e", ethPw,
				null);
		assertArrayEquals(new char[10], cred);
		assertArrayEquals(new char[8], btcPw);
		assertArrayEquals(new char[10], ethPw);
		assertEquals(EthFixture.OWN, new EthSettings(store).address(id));
		String open = store.addWallet(WalletCoin.BTC, EthFakeStore.WORDS, null);
		String plain = manager.reuseBitcoinPhrase(open,
				"btc-secret".toCharArray(), null, "p", null, null);
		assertEquals(EthFixture.OWN, new EthSettings(store).address(plain));
		assertTrue(manager.sectionUnlocked());
	}

	@Test
	public void theSectionCredentialHasATypeAndAMinimumLength()
			throws Exception {
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.setupCredential("PIN", "123".toCharArray()));
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.setupCredential("PASSWORD", "12345".toCharArray()));
		char[] other = "123456".toCharArray();
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.setupCredential("PATTERN", other));
		assertArrayEquals(new char[6], other);
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.setupCredential("PIN", "12a4".toCharArray()));
		assertFalse(manager.credentialExists());
		manager.setupCredential("PIN", PIN.toCharArray());
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.changeCredential(PIN.toCharArray(), "PASSWORD",
						"short".toCharArray()));
		reason(EthWalletException.Reason.INVALID_CREDENTIAL,
				() -> manager.changeCredential(PIN.toCharArray(), "PIN",
						"98x6".toCharArray()));
		assertTrue(manager.credentialIsPin());
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		assertEquals(4, EthWalletManager.MIN_PIN);
		assertEquals(6, EthWalletManager.MIN_PASSWORD);
	}

	@Test
	public void eachWalletKeepsItsOwnPriceCadence() throws Exception {
		String first = createOpen(null);
		String second = manager.create("two", EthFakeStore.WORDS.toCharArray(),
				null);
		manager.startPolling(first, (w, bal) -> { });
		steps.run(0);
		int afterFirst = priceTags.size();
		assertTrue(afterFirst > 0);
		wall.addAndGet(EthWalletManager.PRICE_EVERY_MS);
		steps.run(1);
		assertEquals(afterFirst, priceTags.size());
		manager.openChecked(second, null);
		manager.startPolling(second, (w, bal) -> { });
		steps.run(steps.tasks.size() - 1);
		assertTrue(priceTags.size() > afterFirst);
		for (int i = afterFirst; i < priceTags.size(); i++) {
			assertEquals(EthTorIsolation.price(second), priceTags.get(i));
		}
		int afterSecond = priceTags.size();
		manager.openChecked(first, null);
		manager.startPolling(first, (w, bal) -> { });
		wall.addAndGet(EthWalletManager.PRICE_EVERY_MS / 2);
		steps.run(steps.tasks.size() - 1);
		assertTrue(priceTags.size() > afterSecond);
	}

	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset USDT =
			WalletBalanceCache.Asset.USDT;

	private JSONObject walletSettings(String id) throws Exception {
		JSONObject eth = new JSONObject(EthQuiet.read(store))
				.optJSONObject(EthSettings.SECTION);
		return eth == null ? null : eth.optJSONObject(id);
	}

	private EthWalletManager.TokenState state(String id,
			WalletBalanceCache.Asset asset) throws Exception {
		for (EthWalletManager.TokenState t : manager.tokenStates(id)) {
			if (t.asset == asset) return t;
		}
		throw new AssertionError(asset);
	}

	@Test
	public void hiddenTokensStayWithTheWalletAcrossLockAndPasswordChange()
			throws Exception {
		String id = createOpen("old");
		assertTrue(manager.hiddenTokens(id).isEmpty());
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, DAI, USDT,
				WalletBalanceCache.Asset.USDC), manager.shownAssets(id));
		assertFalse(walletSettings(id).has(EthSettings.HIDDEN_TOKENS));
		assertEquals(EnumSet.of(USDT), manager.setTokenShown(id, USDT, false));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, DAI,
				WalletBalanceCache.Asset.USDC), manager.shownAssets(id));
		JSONArray stored = walletSettings(id).getJSONArray(
				EthSettings.HIDDEN_TOKENS);
		assertEquals(1, stored.length());
		assertEquals("USDT", stored.getString(0));

		vault.lock();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.hiddenTokens(id));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.setTokenShown(id, DAI, false));
		vault.unlocked = true;
		unlock();
		assertEquals(EnumSet.of(USDT), manager.hiddenTokens(id));
		manager.openChecked(id, "old".toCharArray());
		assertNull(manager.balances(id).get(USDT));

		String newId = manager.changePassword(id, "old".toCharArray(),
				"new".toCharArray());
		assertEquals(EnumSet.of(USDT), manager.hiddenTokens(newId));
		assertTrue(manager.setTokenShown(newId, USDT, true).isEmpty());
		assertFalse(walletSettings(newId).has(EthSettings.HIDDEN_TOKENS));
		manager.setTokenShown(newId, DAI, false);
		manager.delete(newId, PIN.toCharArray(), "new".toCharArray(), true);
		assertNull(walletSettings(newId));
		assertTrue(new EthSettings(store).hiddenTokens(newId).isEmpty());
	}

	@Test
	public void usdcIsShownUntilItIsHiddenAndAnOlderHiddenListStillReads()
			throws Exception {
		WalletBalanceCache.Asset usdc = WalletBalanceCache.Asset.USDC;
		String id = createOpen(null);
		JSONObject root = new JSONObject(EthQuiet.read(store));
		root.getJSONObject(EthSettings.SECTION).getJSONObject(id).put(
				EthSettings.HIDDEN_TOKENS, new JSONArray().put("DAI"));
		EthQuiet.write(store, root.toString());
		assertEquals(EnumSet.of(DAI), manager.hiddenTokens(id));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, USDT, usdc),
				manager.shownAssets(id));
		assertTrue(state(id, usdc).shown);
		assertFalse(state(id, DAI).shown);

		assertEquals(EnumSet.of(DAI, usdc),
				manager.setTokenShown(id, usdc, false));
		JSONArray stored = walletSettings(id).getJSONArray(
				EthSettings.HIDDEN_TOKENS);
		assertEquals(2, stored.length());
		assertEquals("DAI", stored.getString(0));
		assertEquals("USDC", stored.getString(1));
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, USDT),
				manager.shownAssets(id));
		assertFalse(state(id, usdc).shown);
		assertEquals(EnumSet.of(DAI, usdc),
				new EthSettings(store).hiddenTokens(id));
		reason(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> manager.prepare(id, new EthWallet.SendRequest(usdc,
						EthFixture.DEST.toChecksumString(), BigInteger.ONE,
						false, false, null, false), "USD"));

		assertEquals(EnumSet.of(DAI), manager.setTokenShown(id, usdc, true));
		stored = walletSettings(id).getJSONArray(EthSettings.HIDDEN_TOKENS);
		assertEquals(1, stored.length());
		assertEquals("DAI", stored.getString(0));
		assertTrue(state(id, usdc).shown);
	}

	@Test
	public void ethCannotBeHiddenAndOlderWalletsShowEveryToken()
			throws Exception {
		String id = createOpen(null);
		try {
			manager.setTokenShown(id, WalletBalanceCache.Asset.ETH, false);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		EthSettings settings = new EthSettings(store);
		try {
			settings.saveHiddenTokens(id,
					EnumSet.of(WalletBalanceCache.Asset.ETH));
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertTrue(manager.hiddenTokens(id).isEmpty());
		JSONObject root = new JSONObject(EthQuiet.read(store));
		root.getJSONObject(EthSettings.SECTION).getJSONObject(id).put(
				EthSettings.HIDDEN_TOKENS, new JSONArray().put("ETH").put("DAI")
						.put("NOPE"));
		EthQuiet.write(store, root.toString());
		assertEquals(EnumSet.of(DAI), manager.hiddenTokens(id));
		assertEquals(EnumSet.of(DAI), EthSettings.hiddenIn(root, id));
		assertTrue(EthSettings.hiddenIn(root, "other").isEmpty());
		assertTrue(EthSettings.hiddenIn(null, id).isEmpty());
		assertEquals(Arrays.asList(WalletBalanceCache.Asset.ETH, USDT,
				WalletBalanceCache.Asset.USDC), manager.shownAssets(id));
		manager.openChecked(id, null);
		reason(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> manager.prepare(id, new EthWallet.SendRequest(DAI,
						EthFixture.DEST.toChecksumString(), BigInteger.ONE,
						false, false, null, false), "USD"));
	}

	@Test
	public void hidingAsksFirstForABalanceOrAnUnminedPayment()
			throws Exception {
		String id = createOpen(null);
		assertFalse(state(id, DAI).holdsBalance);
		assertFalse(state(id, DAI).unmined);
		assertTrue(state(id, DAI).shown);
		Map<WalletBalanceCache.Asset, BigInteger> seen =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		seen.put(WalletBalanceCache.Asset.ETH, EthFixture.ETH);
		seen.put(DAI, BigInteger.valueOf(5));
		seen.put(USDT, BigInteger.ZERO);
		assertTrue(new WalletBalanceCache(store, () -> vault.unlocked)
				.remember(id, seen));
		assertTrue(state(id, DAI).holdsBalance);
		assertFalse(state(id, USDT).holdsBalance);
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, BigInteger.ONE,
				BigInteger.TEN, BigInteger.valueOf(60_000),
				EthTokens.USDT.contract, BigInteger.ZERO,
				Erc20Calls.transfer(EthFixture.DEST, BigInteger.valueOf(5)));
		EthJournal.Record r = EthJournal.Record.signed(EthJournalTest.hash(71),
				tx, EthJournal.Kind.TOKEN_TRANSFER, USDT, EthFixture.DEST,
				BigInteger.valueOf(5), new byte[] {2, 3, 4}, null,
				"0011223344556677", null, 1000).unmined(
				EthJournal.State.SENT, 1001);
		new EthJournalStore(store).writeDurably(id, EthJournal.empty().put(r));
		assertTrue(state(id, USDT).unmined);
		assertFalse(state(id, DAI).unmined);
		manager.setTokenShown(id, USDT, false);
		assertFalse(state(id, USDT).shown);
		boolean pending = false;
		for (EthWallet.HistoryRow row : manager.history(id)) {
			if (row.asset == USDT && row.state != null && row.state.unmined()) {
				pending = true;
			}
		}
		assertTrue(pending);
		store.writeWalletSecret(id, EthJournalStore.JOURNAL_ITEM,
				new byte[] {9});
		assertTrue(state(id, DAI).unmined);
	}

	private EthWalletManager restarted() {
		return new EthWalletManager(vault, store, WalletCredential.forSection(
				sectionSettings, clock::get, EthSettings.SECTION), bitcoin,
				new WalletBalanceCache(store, () -> vault.unlocked), net,
				this::echo, (url, tag) -> null, steps, wall::get, clock::get,
				bound -> bound / 2);
	}

	private static void tokensVerify(EthNetFake.Node... nodes) {
		for (EthNetFake.Node n : nodes) {
			n.code = "0x6060";
			n.answer(EthTokens.DAI.contract, Erc20Calls.decimals(),
					FakeChainSource.word(18));
			n.answer(EthTokens.DAI.contract, Erc20Calls.symbol(),
					FakeChainSource.string("DAI"));
			n.answer(EthTokens.USDT.contract, Erc20Calls.decimals(),
					FakeChainSource.word(6));
			n.answer(EthTokens.USDT.contract, Erc20Calls.symbol(),
					FakeChainSource.string("USDT"));
		}
	}

	@Test
	public void theDeleteWarningKnowsAHiddenTokenAfterARestart()
			throws Exception {
		tokensVerify(a, b);
		a.tokenBalance = BigInteger.valueOf(5000);
		b.tokenBalance = BigInteger.valueOf(5000);
		String id = createOpen("pw");
		assertEquals(BigInteger.valueOf(5000),
				manager.refreshBalances(id).get(DAI));
		manager.setTokenShown(id, DAI, false);
		assertEquals("5000", walletSettings(id).getJSONObject(
				EthSettings.HIDDEN_AMOUNTS).getString("DAI"));
		assertEquals(1, walletSettings(id).getJSONObject(
				EthSettings.HIDDEN_AMOUNTS).length());

		EthWalletManager m = restarted();
		assertTrue(m.unlockSection(PIN.toCharArray()));
		assertEquals(BigInteger.valueOf(5000),
				m.lastKnownNonZeroBalances(id).get(DAI));
		assertEquals(DAI, m.tokenStates(id).get(0).asset);
		assertTrue(m.tokenStates(id).get(0).holdsBalance);
		EthWalletManager.DeleteFunds notOpen = m.fundsBeforeDelete(id);
		assertTrue(notOpen.hiddenUnknown);
		assertEquals(BigInteger.valueOf(5000), notOpen.amounts.get(DAI));

		m.openChecked(id, "pw".toCharArray());
		a.tokenBalance = BigInteger.valueOf(6000);
		b.tokenBalance = BigInteger.valueOf(6000);
		EthWalletManager.DeleteFunds fresh = m.fundsBeforeDelete(id);
		assertFalse(fresh.hiddenUnknown);
		assertEquals(BigInteger.valueOf(6000), fresh.amounts.get(DAI));
		assertEquals("6000", walletSettings(id).getJSONObject(
				EthSettings.HIDDEN_AMOUNTS).getString("DAI"));

		a.tokenBalance = BigInteger.ZERO;
		b.tokenBalance = BigInteger.ZERO;
		EthWalletManager.DeleteFunds empty = m.fundsBeforeDelete(id);
		assertFalse(empty.hiddenUnknown);
		assertNull(empty.amounts.get(DAI));
		assertFalse(walletSettings(id).has(EthSettings.HIDDEN_AMOUNTS));

		a.tokenBalance = BigInteger.ONE;
		b.tokenBalance = BigInteger.TEN;
		assertTrue(m.fundsBeforeDelete(id).hiddenUnknown);
		a.down = true;
		b.down = true;
		EthWalletManager.DeleteFunds failed = m.fundsBeforeDelete(id);
		assertTrue(failed.hiddenUnknown);
		a.down = false;
		b.down = false;

		m.setTokenShown(id, DAI, false);
		m.setTokenShown(id, DAI, true);
		assertFalse(walletSettings(id).has(EthSettings.HIDDEN_AMOUNTS));
		assertFalse(m.fundsBeforeDelete(id).hiddenUnknown);
	}

	@Test
	public void storedHiddenAmountsAreCheckedAndFollowTheHiddenList()
			throws Exception {
		String id = createOpen(null);
		EthSettings settings = new EthSettings(store);
		java.util.Map<WalletBalanceCache.Asset, BigInteger> amounts =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		amounts.put(DAI, BigInteger.valueOf(42));
		amounts.put(USDT, BigInteger.valueOf(9));
		settings.saveHiddenTokens(id, EnumSet.of(DAI), amounts);
		assertEquals(java.util.Collections.singletonMap(DAI,
				BigInteger.valueOf(42)), settings.hiddenAmounts(id));
		settings.rememberHiddenAmounts(id, amounts);
		assertEquals(java.util.Collections.singletonMap(DAI,
				BigInteger.valueOf(42)), settings.hiddenAmounts(id));
		JSONObject root = new JSONObject(EthQuiet.read(store));
		root.getJSONObject(EthSettings.SECTION).getJSONObject(id).put(
				EthSettings.HIDDEN_AMOUNTS, new JSONObject().put("DAI", "-1")
						.put("USDT", "5"));
		EthQuiet.write(store, root.toString());
		assertTrue(settings.hiddenAmounts(id).isEmpty());
		try {
			settings.rememberHiddenAmounts(id, java.util.Collections.singletonMap(
					DAI, BigInteger.valueOf(-1)));
			fail();
		} catch (IllegalArgumentException expected) {
		}
		settings.saveHiddenTokens(id, EnumSet.noneOf(
				WalletBalanceCache.Asset.class));
		assertFalse(walletSettings(id).has(EthSettings.HIDDEN_AMOUNTS));
	}

	private String createLocked(String password) throws Exception {
		unlock();
		return manager.create("main", EthFakeStore.WORDS.toCharArray(),
				password.toCharArray());
	}

	private void phraseCopiesAreWiped() {
		assertFalse(store.handedOut.isEmpty());
		for (char[] m : store.handedOut) {
			assertArrayEquals(new char[m.length], m);
		}
	}

	@Test
	public void openingAWalletWithAPasswordChecksThatPassword()
			throws Exception {
		String id = createLocked("wallet-pw");
		reason(EthWalletException.Reason.EMPTY_PASSWORD,
				() -> manager.openChecked(id, null));
		reason(EthWalletException.Reason.EMPTY_PASSWORD,
				() -> manager.openChecked(id, new char[0]));
		assertNull(manager.openWalletId());
		assertTrue(store.handedOut.isEmpty());
		char[] bad = "not-the-pw".toCharArray();
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.openChecked(id, bad));
		assertArrayEquals(new char[10], bad);
		assertNull(manager.openWalletId());
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.balances(id));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		assertTrue(manager.sectionUnlocked());
		char[] good = "wallet-pw".toCharArray();
		assertNotNull(manager.openChecked(id, good));
		assertArrayEquals(new char[9], good);
		assertEquals(id, manager.openWalletId());
		phraseCopiesAreWiped();
		assertEquals(1, store.handedOut.size());
	}

	@Test
	public void receiveShowsTheAddressCheckedAtOpenWithoutAnotherPassword()
			throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		int loads = store.handedOut.size();
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		assertEquals("receive loads no phrase", loads, store.handedOut.size());
	}

	@Test
	public void aWalletReopenedAfterAFailedPasswordChangeCannotShowReceive()
			throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		resetHooks();
		store.failSettingsAt = 0;
		reason(EthWalletException.Reason.STORAGE_FAILED,
				() -> manager.changePassword(id, "wallet-pw".toCharArray(),
						"next-pw".toCharArray()));
		resetHooks();
		assertEquals(id, manager.openWalletId());
		assertNotNull(manager.balances(id));
		assertTrue(manager.sectionUnlocked());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		manager.openChecked(id, "wallet-pw".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
	}

	@Test
	public void thePlainOpenIsNotPartOfTheManagerInterface() {
		for (java.lang.reflect.Method m
				: EthWalletManager.class.getDeclaredMethods()) {
			if (!m.getName().equals("open")) continue;
			assertTrue(m.toString(),
					java.lang.reflect.Modifier.isPrivate(m.getModifiers()));
		}
	}

	@Test
	public void closingTheWalletDropsTheCheckedAddress() throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		manager.close();
		assertNull(manager.openWalletId());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.openChecked(id, "other".toCharArray()));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		manager.openChecked(id, "wallet-pw".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
	}

	@Test
	public void lockingTheSectionDropsTheCheckedAddress() throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		manager.lockSection();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.receiveAddress(id));
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		assertNull(manager.openWalletId());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		manager.openChecked(id, "wallet-pw".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
	}

	@Test
	public void lockingTheVaultDropsTheCheckedAddress() throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		vault.lock();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.receiveAddress(id));
		vault.unlocked = true;
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.receiveAddress(id));
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.balances(id));
	}

	@Test
	public void aNewSectionUnlockDoesNotReviveAnEarlierCheckedOpen()
			throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		vault.generation++;
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.receiveAddress(id));
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
	}

	@Test
	public void openingAnotherWalletDropsTheCheckedAddressOfTheFirst()
			throws Exception {
		String first = createLocked("wallet-pw");
		String second = manager.create("second",
				EthFakeStore.WORDS.toCharArray(), null);
		manager.openChecked(first, "wallet-pw".toCharArray());
		manager.openChecked(second, null);
		assertEquals(second, manager.openWalletId());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(first));
		assertEquals(EthFixture.OWN, manager.receiveAddress(second));
	}

	@Test
	public void aStoredAddressThatDoesNotMatchTheKeysIsRefusedAtOpen()
			throws Exception {
		String id = createLocked("wallet-pw");
		EthSettings settings = new EthSettings(store);
		settings.saveWallet(id, "main", EthFixture.OTHER, null);
		char[] pw = "wallet-pw".toCharArray();
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> manager.openChecked(id, pw));
		assertArrayEquals(new char[9], pw);
		assertNull(manager.openWalletId());
		phraseCopiesAreWiped();
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(id));
	}

	@Test
	public void aStoredAddressChangedAfterOpenIsNotShownOnReceive()
			throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		new EthSettings(store).saveWallet(id, "main", EthFixture.OTHER, null);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> manager.receiveAddress(id));
	}

	@Test
	public void aWalletWithoutAPasswordOpensDirectlyAndStillChecksReceive()
			throws Exception {
		unlock();
		String id = manager.create("main", EthFakeStore.WORDS.toCharArray(),
				null);
		assertNotNull(manager.openChecked(id, null));
		assertEquals(id, manager.openWalletId());
		assertTrue("opening loads no phrase", store.handedOut.isEmpty());
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		phraseCopiesAreWiped();
		new EthSettings(store).saveWallet(id, "main", EthFixture.OTHER, null);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> manager.receiveAddress(id));
	}

	@Test
	public void aPasswordChangeNeedsANewOpenBeforeReceive()
			throws Exception {
		String id = createLocked("wallet-pw");
		manager.openChecked(id, "wallet-pw".toCharArray());
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.changePassword(id, "bad".toCharArray(),
						"next-pw".toCharArray()));
		assertEquals(EthFixture.OWN, manager.receiveAddress(id));
		String newId = manager.changePassword(id, "wallet-pw".toCharArray(),
				"next-pw".toCharArray());
		assertEquals(newId, manager.openWalletId());
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(newId));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.openChecked(newId, "wallet-pw".toCharArray()));
		manager.openChecked(newId, "next-pw".toCharArray());
		assertEquals(EthFixture.OWN, manager.receiveAddress(newId));
	}

	@Test
	public void aSwapCheckOfAnotherWalletLeavesTheOpenWalletAlone()
			throws Exception {
		String open = createOpen("open-pw");
		String other = manager.create("other",
				EthFakeStore.WORDS.toCharArray(), "other-pw".toCharArray());
		char[] right = "other-pw".toCharArray();
		assertEquals(EthFixture.OWN, manager.checkedAddress(other, right));
		assertArrayEquals(new char[right.length], right);
		phraseCopiesAreWiped();
		assertEquals(open, manager.openWalletId());
		assertEquals(EthFixture.OWN, manager.receiveAddress(open));
		reason(EthWalletException.Reason.OPEN_AGAIN,
				() -> manager.receiveAddress(other));

		char[] wrong = "nottheone".toCharArray();
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.checkedAddress(other, wrong));
		assertArrayEquals(new char[wrong.length], wrong);
		reason(EthWalletException.Reason.EMPTY_PASSWORD,
				() -> manager.checkedAddress(other, null));
		char[] empty = new char[0];
		reason(EthWalletException.Reason.EMPTY_PASSWORD,
				() -> manager.checkedAddress(other, empty));
		assertTrue(manager.sectionUnlocked());
		assertEquals(open, manager.openWalletId());
		assertEquals(EthFixture.OWN, manager.receiveAddress(open));

		new EthSettings(store).saveWallet(other, "other", EthFixture.OTHER,
				null);
		char[] again = "other-pw".toCharArray();
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> manager.checkedAddress(other, again));
		assertArrayEquals(new char[again.length], again);
		phraseCopiesAreWiped();
		assertEquals(open, manager.openWalletId());
		assertEquals(EthFixture.OWN, manager.receiveAddress(open));
		assertTrue(manager.sectionUnlocked());
	}

	@Test
	public void aSwapCheckNeedsTheSectionAndNoPromptForAWalletWithoutOne()
			throws Exception {
		unlock();
		String plain = manager.create("plain",
				EthFakeStore.WORDS.toCharArray(), null);
		assertEquals(EthFixture.OWN, manager.checkedAddress(plain, null));
		assertNull(manager.openWalletId());
		new EthSettings(store).saveWallet(plain, "plain", EthFixture.OTHER,
				null);
		reason(EthWalletException.Reason.ADDRESS_MISMATCH,
				() -> manager.checkedAddress(plain, null));
		manager.lockSection();
		char[] pw = "anything".toCharArray();
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.checkedAddress(plain, pw));
		assertArrayEquals(new char[pw.length], pw);
	}

	private static final class Ended extends Seen {

		final List<EthWalletManager.Outcome> outcomes = new ArrayList<>();
		final List<Long> verifiedAt = new ArrayList<>();
		@Nullable
		Runnable atStart;
		@Nullable
		Runnable atFirstPublish;

		@Override
		public void onPolled(String walletId, EthBalances b) {
			super.onPolled(walletId, b);
			Runnable r = atFirstPublish;
			atFirstPublish = null;
			if (r != null) r.run();
		}

		@Override
		public void onRefreshing(String walletId, boolean active) {
			super.onRefreshing(walletId, active);
			Runnable r = active ? atStart : null;
			if (r != null) {
				atStart = null;
				r.run();
			}
		}

		@Override
		public void onCycleEnded(String walletId,
				EthWalletManager.Outcome outcome, long lastVerifiedAt) {
			events.add("ended");
			outcomes.add(outcome);
			verifiedAt.add(lastVerifiedAt);
		}
	}

	private static final Long USUAL_WAIT = EthWalletManager.POLL_BASE_MS
			+ EthWalletManager.POLL_JITTER_MS / 2;
	private static final List<String> ONE_CYCLE = Arrays.asList("start",
			"polled", "polled", "done", "ended");

	@Test
	public void twoRefreshRequestsInARowCauseOneCycle() throws Exception {
		String id = createOpen(null);
		Ended seen = new Ended();
		manager.startPolling(id, seen);
		assertTrue(manager.refreshNow(id));
		assertTrue(manager.refreshNow(id));
		assertEquals(Arrays.asList(true, true, false), steps.cancelled);
		steps.run(0);
		steps.run(1);
		steps.run(2);
		assertEquals(ONE_CYCLE, seen.events);
		assertEquals(Arrays.asList(EthWalletManager.Outcome.VERIFIED),
				seen.outcomes);
		assertEquals(4, steps.delays.size());
		assertEquals(USUAL_WAIT, steps.delays.get(3));
		assertFalse(manager.refreshNow("other"));
	}

	@Test
	public void aRequestWhileTheBalancesAreReadIsCoveredByTheRunningCycle()
			throws Exception {
		String id = createOpen(null);
		Ended seen = new Ended();
		seen.atStart = () -> {
			assertTrue(manager.refreshNow(id));
			assertTrue(manager.refreshNow(id));
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(ONE_CYCLE, seen.events);
		assertEquals(2, steps.delays.size());
		assertEquals(USUAL_WAIT, steps.delays.get(1));
	}

	@Test
	public void aRequestAfterTheBalancesWereReadCausesExactlyOneMoreCycle()
			throws Exception {
		String id = createOpen(null);
		Ended seen = new Ended();
		seen.atFirstPublish = () -> {
			assertTrue(manager.refreshNow(id));
			assertTrue(manager.refreshNow(id));
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(ONE_CYCLE, seen.events);
		assertEquals(2, steps.delays.size());
		assertEquals(Long.valueOf(0), steps.delays.get(1));
		int calls = net.calls.size();
		steps.run(1);
		assertTrue(net.calls.size() > calls);
		List<String> twice = new ArrayList<>(ONE_CYCLE);
		twice.addAll(ONE_CYCLE);
		assertEquals(twice, seen.events);
		assertEquals(3, steps.delays.size());
		assertEquals(USUAL_WAIT, steps.delays.get(2));
	}

	@Test
	public void aCycleThatGivesWayToAUserActionIsRetriedSoonAndStaysConfirmed()
			throws Exception {
		pinnedTokensAnswer();
		String id = createOpen(null);
		Ended seen = new Ended();
		AtomicReference<Thread> user = new AtomicReference<>();
		AtomicReference<Object> got = new AtomicReference<>();
		net.on(cfg.readAEndpoint().url, (method, params, rid) -> {
			if (method.equals("eth_getLogs") && user.get() == null) {
				Thread t = new Thread(() -> {
					try {
						got.set(manager.maxEth(id, null, false, false));
					} catch (EthWalletException | RuntimeException e) {
						got.set(e);
					}
				});
				user.set(t);
				t.setDaemon(true);
				t.start();
				long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
				while (t.getState() != Thread.State.WAITING) {
					if (System.nanoTime() > end || !t.isAlive()) {
						throw new AssertionError("the user never waited");
					}
					Thread.yield();
				}
			}
			return a.reply(method, params, rid);
		});
		manager.startPolling(id, seen);
		steps.run(0);
		Thread t = user.get();
		assertNotNull(t);
		t.join(TimeUnit.SECONDS.toMillis(10));
		assertFalse(t.isAlive());
		assertTrue(String.valueOf(got.get()),
				got.get() instanceof BigInteger);
		assertEquals(ONE_CYCLE, seen.events);
		assertEquals(Arrays.asList(EthWalletManager.Outcome.POSTPONED),
				seen.outcomes);
		assertEquals(EthWalletManager.Outcome.POSTPONED,
				manager.lastOutcome(id));
		assertEquals(Long.valueOf(wall.get()), seen.verifiedAt.get(0));
		assertEquals(2, steps.delays.size());
		assertEquals(Long.valueOf(EthWalletManager.RETRY_AFTER_YIELD_MS),
				steps.delays.get(1));
		for (EthBalances b : seen.balances) {
			assertTrue(b.isConfirmed(WalletBalanceCache.Asset.ETH));
		}
		assertTrue(manager.balances(id).isConfirmed(
				WalletBalanceCache.Asset.ETH));
		BigInteger scanned = journalsOf(id).scannedTo;
		steps.run(1);
		assertEquals(Arrays.asList(EthWalletManager.Outcome.POSTPONED,
				EthWalletManager.Outcome.VERIFIED), seen.outcomes);
		assertEquals(3, steps.delays.size());
		assertEquals(USUAL_WAIT, steps.delays.get(2));
		assertNotEquals(scanned, journalsOf(id).scannedTo);
		assertNotNull(journalsOf(id).scannedTo);
	}

	private EthHistory journalsOf(String id) {
		EthHistory h = new EthJournalStore(store).readHistory(id);
		assertNotNull(h);
		return h;
	}

	@Test
	public void aFailedCycleSaysSoAndKeepsTheTimeOfTheLastVerifiedOne()
			throws Exception {
		String id = createOpen(null);
		Ended seen = new Ended();
		assertEquals(0L, manager.lastVerifiedAt(id));
		assertNull(manager.lastOutcome(id));
		manager.startPolling(id, seen);
		steps.run(0);
		long first = wall.get();
		assertEquals(first, manager.lastVerifiedAt(id));
		assertEquals(EthWalletManager.Outcome.VERIFIED,
				manager.lastOutcome(id));
		a.down = true;
		b.down = true;
		wall.addAndGet(60_000);
		steps.run(1);
		assertEquals(Arrays.asList(EthWalletManager.Outcome.VERIFIED,
				EthWalletManager.Outcome.FAILED), seen.outcomes);
		assertEquals(Arrays.asList(first, first), seen.verifiedAt);
		assertEquals(first, manager.lastVerifiedAt(id));
		assertEquals(EthWalletManager.Outcome.FAILED, manager.lastOutcome(id));
		assertEquals("done", seen.events.get(seen.events.size() - 2));
		assertEquals(3, steps.delays.size());
		assertEquals(USUAL_WAIT, steps.delays.get(2));
		manager.lockSection();
		assertEquals(0L, manager.lastVerifiedAt(id));
		assertNull(manager.lastOutcome(id));
	}

	@Test
	public void aCycleThatThrowsStillSaysThatItEnded() throws Exception {
		String id = createOpen(null);
		Ended seen = new Ended();
		seen.atFirstPublish = () -> {
			throw new IllegalStateException("listener");
		};
		manager.startPolling(id, seen);
		steps.run(0);
		assertEquals(Arrays.asList("start", "polled", "done", "ended"),
				seen.events);
		assertEquals(Arrays.asList(EthWalletManager.Outcome.VERIFIED),
				seen.outcomes);
		assertEquals(2, steps.delays.size());
	}
}
