package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthReceiptCycleTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String PIN = "2468";
	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;
	private static final byte[] PAID = EthJournalTest.hash(31);

	private static final class Chain implements EthWalletManager.Scheduler {

		@Nullable
		Runnable next;

		@Override
		public EthWalletManager.Cancellable schedule(Runnable task,
				long delayMs) {
			next = task;
			return () -> {
				if (next == task) next = null;
			};
		}
	}

	private static final class Seen implements EthWalletManager.Listener {

		final List<EthBalances> balances = new ArrayList<>();
		final List<Boolean> refreshing = new ArrayList<>();
		final List<Integer> exactWhenTold = new ArrayList<>();
		@Nullable
		EthWalletManager manager;

		@Override
		public void onPolled(String walletId, EthBalances b) {
			balances.add(b);
			EthWalletManager m = manager;
			if (m == null) return;
			int exact = 0;
			try {
				for (EthWallet.HistoryRow r : m.history(walletId)) {
					if (r.direction == EthWallet.HistoryRow.Direction.IN
							&& r.txHash() != null) {
						exact++;
					}
				}
			} catch (EthWalletException e) {
				exact = -1;
			}
			exactWhenTold.add(exact);
		}

		@Override
		public void onRefreshing(String walletId, boolean active) {
			refreshing.add(active);
		}
	}

	private final AtomicLong clock = new AtomicLong(50_000);
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final EthFixture.Vault vault = new EthFixture.Vault();
	private final EthFakeStore store = new EthFakeStore();
	private final BtcWalletSettings sectionSettings;
	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthBlockNode a = new EthBlockNode();
	private final EthBlockNode b = new EthBlockNode();
	private final EthBlockNode s = new EthBlockNode();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b)
			.on(cfg.sendEndpoint().url, s);
	private final Chain chain = new Chain();
	private final EthJournalStore journals = new EthJournalStore(store);
	private EthWalletManager manager;
	private Seen seen = new Seen();
	private String id = "";
	private EthAddress own = EthFixture.OWN;

	public EthReceiptCycleTest() throws Exception {
		sectionSettings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
		manager = newManager();
	}

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static BigInteger eth(long v) {
		return ETH.multiply(BigInteger.valueOf(v));
	}

	private EthWalletManager newManager() {
		return new EthWalletManager(vault, store, WalletCredential.forSection(
				sectionSettings, clock::get, EthSettings.SECTION),
				new WalletCredential(sectionSettings, clock::get),
				new WalletBalanceCache(store, () -> vault.unlocked), net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				(url, tag) -> null, chain, wall::get, clock::get,
				bound -> bound / 2);
	}

	private List<EthBlockNode> nodes() {
		return Arrays.asList(a, b, s);
	}

	private void head(long head) {
		for (EthBlockNode node : nodes()) node.base.head = head;
	}

	private void wei(long block, BigInteger v) {
		for (EthBlockNode node : nodes()) node.weiFrom(block, v);
	}

	private void started() throws Exception {
		head(1000);
		wei(0, eth(5));
		manager.setupCredential("PIN", PIN.toCharArray());
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		id = manager.restore("main", EthFakeStore.WORDS.toCharArray(), null,
				null);
		own = manager.storedAddress(id);
		for (EthBlockNode node : nodes()) {
			node.heldFrom(EthTokens.DAI, own, 0, n(100));
			node.heldFrom(EthTokens.USDT, own, 0, BigInteger.ZERO);
		}
		manager.openChecked(id, null);
		seen.manager = manager;
		manager.startPolling(id, seen);
		cycle(1000);
		assertTrue(manager.history(id).isEmpty());
	}

	private void restart() throws Exception {
		manager.stopPolling();
		manager.lockSection();
		Runnable cleanup = chain.next;
		chain.next = null;
		if (cleanup != null) cleanup.run();
		manager = newManager();
		seen = new Seen();
		seen.manager = manager;
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		manager.openChecked(id, null);
		manager.startPolling(id, seen);
	}

	private void cycle(long head) {
		head(head);
		Runnable task = chain.next;
		chain.next = null;
		assertNotNull(task);
		seen.balances.clear();
		seen.refreshing.clear();
		seen.exactWhenTold.clear();
		net.calls.clear();
		task.run();
	}

	private EthHistory stored() {
		EthHistory h = journals.readHistory(id);
		assertNotNull(h);
		return h;
	}

	private List<EthWallet.HistoryRow> received() throws Exception {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : manager.history(id)) {
			if (r.direction == EthWallet.HistoryRow.Direction.IN
					&& r.asset == ETHER) {
				out.add(r);
			}
		}
		return out;
	}

	private int asked(String method) {
		int count = 0;
		for (EthNetFake.Call c : net.calls) {
			if (c.method.equals(method)) count++;
		}
		return count;
	}

	private int fullBlocksAsked() {
		int count = 0;
		for (EthNetFake.Call c : net.calls) {
			if (c.method.equals("eth_getBlockByNumber") && c.params.size() == 2
					&& Boolean.TRUE.equals(c.params.get(1))) {
				count++;
			}
		}
		return count;
	}

	private void paid(long block, BigInteger value) {
		for (EthBlockNode node : nodes()) {
			node.paid(OTHER, own, value, PAID, block);
		}
	}

	@Test
	public void theCycleThatSeesTheIncreaseNamesTheSenderAndTheId()
			throws Exception {
		started();
		wei(1002, eth(7));
		paid(1002, eth(2));
		cycle(1003);
		assertEquals(3, seen.balances.size());
		assertEquals(Arrays.asList(0, 0, 1), seen.exactWhenTold);
		assertEquals(Arrays.asList(true, false), seen.refreshing);
		for (EthBalances told : seen.balances) {
			assertEquals(eth(7), told.get(ETHER));
		}
		assertEquals(3, fullBlocksAsked());
		String address = own.toLowerHex().substring(2);
		for (EthNetFake.Call c : net.calls) {
			if (!c.method.equals("eth_getBlockByNumber")
					|| c.params.size() != 2
					|| !Boolean.TRUE.equals(c.params.get(1))) {
				continue;
			}
			assertEquals(cfg.readAEndpoint().url, c.url);
			assertEquals(EthTorIsolation.read(id, cfg.readAEndpoint()), c.tag);
			assertFalse(c.body.toLowerCase(Locale.ROOT).contains(address));
		}
		List<EthWallet.HistoryRow> in = received();
		assertEquals(1, in.size());
		assertArrayEquals(PAID, in.get(0).txHash());
		assertEquals(OTHER, in.get(0).counterparty);
		assertEquals(eth(2), in.get(0).amount);
		assertEquals(n(1002), in.get(0).block);
		assertTrue(in.get(0).confirming);

		cycle(1008);
		assertEquals(2, seen.balances.size());
		assertEquals(0, fullBlocksAsked());
		assertEquals(0, asked("eth_getTransactionByHash"));
		assertEquals(1, received().size());

		cycle(1014);
		assertEquals(3, seen.balances.size());
		assertEquals(0, fullBlocksAsked());
		in = received();
		assertEquals(1, in.size());
		assertFalse(in.get(0).confirming);
		assertTrue(stored().windows().isEmpty());

		restart();
		in = received();
		assertEquals(1, in.size());
		assertArrayEquals(PAID, in.get(0).txHash());
		assertEquals(OTHER, in.get(0).counterparty);
		assertEquals(eth(2), in.get(0).amount);
		cycle(1030);
		assertEquals(2, seen.balances.size());
		assertEquals(0, fullBlocksAsked());
		assertEquals(1, received().size());
		assertEquals(eth(7), seen.balances.get(1).get(ETHER));
	}

	@Test
	public void aSourceThatCannotGiveBlocksLeavesTheBalanceChangeRow()
			throws Exception {
		started();
		wei(1002, eth(7));
		paid(1002, eth(2));
		EthBlockNode.Refusal refusal = (method, params) ->
				method.equals("eth_getBlockByNumber") && params.size() == 2
						&& Boolean.TRUE.equals(params.get(1));
		a.refusal = refusal;
		b.refusal = refusal;
		cycle(1003);
		assertEquals(2, seen.balances.size());
		assertEquals(2, fullBlocksAsked());
		List<EthWallet.HistoryRow> in = received();
		assertEquals(1, in.size());
		assertNull(in.get(0).txHash());
		assertNull(in.get(0).counterparty);
		assertEquals(eth(2), in.get(0).amount);
		assertEquals(1, stored().windows().get(0).tries);
		for (EthBalances told : seen.balances) {
			assertTrue(told.allConfirmed());
			assertEquals(eth(7), told.get(ETHER));
		}

		a.refusal = null;
		b.refusal = null;
		cycle(1005);
		assertEquals(3, seen.balances.size());
		in = received();
		assertEquals(1, in.size());
		assertArrayEquals(PAID, in.get(0).txHash());
	}

	@Test
	public void aLockInTheMiddleOfTheReadKeepsNothing() throws Exception {
		started();
		wei(1002, eth(7));
		paid(1002, eth(2));
		a.refusal = (method, params) -> {
			if (method.equals("eth_getBlockByNumber") && params.size() == 2
					&& Boolean.TRUE.equals(params.get(1))) {
				manager.lockSection();
			}
			return false;
		};
		cycle(1003);
		assertEquals(1, fullBlocksAsked());
		assertEquals(0, asked("eth_getTransactionByHash"));
		assertEquals(2, seen.balances.size());
		EthHistory h = stored();
		assertEquals(1, h.windows().size());
		assertEquals(0, h.windows().get(0).tries);
		for (EthHistory.Entry e : h.entries()) {
			assertFalse(e.kind == EthHistory.Kind.NATIVE_IN);
		}
	}
}
