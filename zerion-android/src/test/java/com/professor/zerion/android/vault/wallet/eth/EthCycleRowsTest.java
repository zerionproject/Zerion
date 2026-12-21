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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthCycleRowsTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String PIN = "2468";
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;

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

		@Override
		public void onPolled(String walletId, EthBalances b) {
			balances.add(b);
		}
	}

	private final AtomicLong clock = new AtomicLong(50_000);
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final EthFixture.Vault vault = new EthFixture.Vault();
	private final EthFakeStore store = new EthFakeStore();
	private final BtcWalletSettings sectionSettings;
	private final EthEndpointConfig cfg = EthEndpointConfig.defaults()
			.withReadB("https://rpc.example.org");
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

	public EthCycleRowsTest() throws Exception {
		sectionSettings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
		cfg.save(store);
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

	private void dai(long block, long v) {
		for (EthBlockNode node : nodes()) {
			node.heldFrom(EthTokens.DAI, own, block, n(v));
		}
	}

	private EthBlockNode.Moved moved(EthAddress from, EthAddress to,
			long amount, int tag, long block) {
		EthBlockNode.Moved m = new EthBlockNode.Moved(EthTokens.DAI, from, to,
				n(amount), EthJournalTest.hash(tag), 0, block);
		for (EthBlockNode node : nodes()) node.moved.add(m);
		return m;
	}

	private void begin(@Nullable Long fromDateMs, long head) throws Exception {
		head(head);
		wei(0, eth(5));
		manager.setupCredential("PIN", PIN.toCharArray());
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		id = manager.restore("main", EthFakeStore.WORDS.toCharArray(), null,
				fromDateMs);
		own = manager.storedAddress(id);
		dai(0, 100);
		for (EthBlockNode node : nodes()) {
			node.heldFrom(EthTokens.USDT, own, 0, BigInteger.ZERO);
		}
		manager.openChecked(id, null);
		manager.startPolling(id, seen);
	}

	private void started() throws Exception {
		begin(null, 1000);
		cycle(1000);
		assertTrue(seen.balances.get(0).allConfirmed());
		assertEquals(n(100), seen.balances.get(0).get(DAI));
		assertTrue(manager.history(id).isEmpty());
		assertEquals(n(988), stored().refs().get(DAI).block);
		assertEquals(n(100), stored().refs().get(DAI).amount);
	}

	private void restart() throws Exception {
		manager.stopPolling();
		manager.lockSection();
		Runnable cleanup = chain.next;
		chain.next = null;
		if (cleanup != null) cleanup.run();
		manager = newManager();
		seen = new Seen();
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
		task.run();
		assertEquals(2, seen.balances.size());
	}

	private void readFailsAt(long head) {
		a.weiFrom(head, eth(6));
		a.weiFrom(head + 1, eth(5));
	}

	private EthHistory stored() {
		EthHistory h = journals.readHistory(id);
		assertNotNull(h);
		return h;
	}

	private List<EthWallet.HistoryRow> rows(
			EthWallet.HistoryRow.Direction direction,
			WalletBalanceCache.Asset asset) throws Exception {
		List<EthWallet.HistoryRow> out = new ArrayList<>();
		for (EthWallet.HistoryRow r : manager.history(id)) {
			if (r.direction == direction && r.asset == asset) out.add(r);
		}
		return out;
	}

	private List<EthWallet.HistoryRow> received(
			WalletBalanceCache.Asset asset) throws Exception {
		return rows(EthWallet.HistoryRow.Direction.IN, asset);
	}

	private void ownSend(int tag, EthJournal.Kind kind, EthAddress to,
			EthAddress counterparty, long amount, long block)
			throws Exception {
		EthTx tx = EthTx.mainnet(n(4), BigInteger.ONE, BigInteger.TEN,
				n(60_000), to, BigInteger.ZERO, new byte[0]);
		EthJournal.Record r = EthJournal.Record.signed(
				EthJournalTest.hash(tag), tx, kind, DAI, counterparty,
				n(amount), new byte[] {2, 3, 4}, null, "0011223344556677",
				null, 1000).unmined(EthJournal.State.SENT, 1001);
		journals.writeDurably(id, journals.read(id).journal.put(r));
		EthBlockNode.Moved m = moved(own, counterparty, amount, tag, block);
		for (EthBlockNode node : nodes()) {
			node.mined(own, EthJournalTest.hash(tag), block,
					Collections.singletonList(m));
			node.base.latest = 5;
			node.base.pending = 5;
		}
	}

	private EthJournal.Record record(int tag) {
		EthJournal.Record r = journals.read(id).journal.find(
				EthJournalTest.hash(tag));
		assertNotNull(r);
		return r;
	}

	private void nothingReceived() throws Exception {
		assertTrue(received(DAI).isEmpty());
		assertTrue(stored().pending().isEmpty());
		for (EthHistory.Entry e : stored().entries()) {
			assertFalse(e.kind == EthHistory.Kind.TOKEN_IN
					|| e.kind == EthHistory.Kind.PLAIN_IN);
		}
	}

	@Test
	public void anOwnTokenSendIsNotListedAsReceivedWhenTheBalanceReadFails()
			throws Exception {
		started();
		ownSend(7, EthJournal.Kind.TOKEN_TRANSFER, EthTokens.DAI.contract,
				DEST, 10, 1006);
		dai(1006, 90);
		readFailsAt(1030);
		cycle(1030);
		assertFalse(seen.balances.get(0).isConfirmed(ETHER));
		assertFalse(seen.balances.get(1).isConfirmed(DAI));
		assertEquals(n(100), seen.balances.get(1).get(DAI));
		assertEquals(n(1018), stored().scannedTo);
		assertEquals(n(10), stored().flow(DAI).out);
		assertEquals(n(1006), record(7).block);
		assertEquals(EthJournal.Outcome.SUCCEEDED, record(7).outcome);
		nothingReceived();
		restart();
		nothingReceived();
		cycle(1040);
		assertTrue(seen.balances.get(0).allConfirmed());
		assertEquals(n(90), seen.balances.get(1).get(DAI));
		nothingReceived();
		cycle(1060);
		nothingReceived();
		assertEquals(1, rows(EthWallet.HistoryRow.Direction.OUT, DAI).size());
	}

	private static EthBlockNode.Refusal once(EthAddress to, byte[] data) {
		String key = EthBlockNode.callKey(to, data);
		AtomicBoolean used = new AtomicBoolean();
		return (method, params) -> {
			if (!method.equals("eth_call")
					|| !(params.get(0) instanceof Map)) {
				return false;
			}
			Map<?, ?> o = (Map<?, ?>) params.get(0);
			return key.equals(o.get("to") + ":" + o.get("data"))
					&& used.compareAndSet(false, true);
		};
	}

	@Test
	public void aTokenCheckedOnlyAfterTheReadGetsNoRowFromItsOlderAmount()
			throws Exception {
		started();
		ownSend(7, EthJournal.Kind.TOKEN_TRANSFER, EthTokens.DAI.contract,
				DEST, 10, 1006);
		dai(1006, 90);
		restart();
		a.refusal = once(EthTokens.DAI.contract, Erc20Calls.symbol());
		b.refusal = once(EthTokens.DAI.contract, Erc20Calls.symbol());
		cycle(1030);
		assertTrue(seen.balances.get(0).isConfirmed(ETHER));
		assertFalse(seen.balances.get(0).isConfirmed(DAI));
		assertEquals(n(100), seen.balances.get(1).get(DAI));
		assertEquals(n(1000), stored().last().get(DAI).block);
		assertEquals(n(1018), stored().scannedTo);
		assertEquals(n(10), stored().flow(DAI).out);
		nothingReceived();
		cycle(1040);
		assertTrue(seen.balances.get(0).allConfirmed());
		assertEquals(n(90), seen.balances.get(0).get(DAI));
		nothingReceived();
		cycle(1060);
		nothingReceived();
	}

	@Test
	public void aSpendFromAnotherDeviceIsNotListedAsReceived()
			throws Exception {
		started();
		moved(own, DEST, 10, 8, 1006);
		dai(1006, 90);
		readFailsAt(1030);
		cycle(1030);
		assertFalse(seen.balances.get(0).isConfirmed(ETHER));
		assertEquals(n(1018), stored().scannedTo);
		assertEquals(n(10), stored().flow(DAI).out);
		nothingReceived();
		assertEquals(1, rows(EthWallet.HistoryRow.Direction.OUT_OTHER,
				DAI).size());
		restart();
		nothingReceived();
		cycle(1040);
		assertEquals(n(90), seen.balances.get(0).get(DAI));
		nothingReceived();
		cycle(1060);
		nothingReceived();
		assertEquals(1, rows(EthWallet.HistoryRow.Direction.OUT_OTHER,
				DAI).size());
	}

	@Test
	public void aSwapDepositDoesNotGrowARowThatIsAlreadyShown()
			throws Exception {
		started();
		dai(1004, 130);
		cycle(1005);
		List<EthWallet.HistoryRow> rows = received(DAI);
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertEquals(n(30), rows.get(0).amount);
		ownSend(9, EthJournal.Kind.ROUTER_DEPOSIT, OTHER, OTHER, 20, 1006);
		dai(1006, 110);
		restart();
		readFailsAt(1030);
		cycle(1030);
		assertFalse(seen.balances.get(0).isConfirmed(ETHER));
		assertEquals(n(1018), stored().scannedTo);
		assertEquals(n(20), stored().flow(DAI).out);
		assertEquals(n(1006), record(9).block);
		assertEquals(EthJournal.Outcome.UNCLEAR, record(9).outcome);
		rows = received(DAI);
		assertEquals(1, rows.size());
		assertTrue(rows.get(0).provisional);
		assertEquals(n(30), rows.get(0).amount);
		assertEquals(1, stored().pending(DAI).size());
		assertEquals(n(30), stored().pending(DAI).get(0).amount);
		cycle(1040);
		assertEquals(n(110), seen.balances.get(0).get(DAI));
		rows = received(DAI);
		assertEquals(1, rows.size());
		assertEquals(n(30), rows.get(0).amount);
		cycle(1052);
		cycle(1064);
		rows = received(DAI);
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).provisional);
		assertNull(rows.get(0).txHash());
		assertEquals(n(30), rows.get(0).amount);
		assertTrue(stored().pending().isEmpty());
	}

	@Test
	public void ethReceivedWhileALongPastIsScannedIsListedOnce()
			throws Exception {
		begin(wall.get() - 86_400_000L, 100_000);
		assertEquals(n(100_000 - 7200),
				new EthSettings(store).startBlock(id));
		cycle(100_000);
		EthHistory h = stored();
		assertNotNull(h.scannedTo);
		assertTrue(h.scannedTo.compareTo(n(99_000)) < 0);
		assertEquals(n(99_988), h.baselineBlock);
		assertEquals(eth(5), h.baselineWei);
		assertTrue(received(ETHER).isEmpty());
		wei(100_002, eth(7));
		long head = 100_003;
		boolean settled = false;
		for (int i = 0; i < 12; i++) {
			cycle(head);
			assertEquals(eth(7), seen.balances.get(0).get(ETHER));
			List<EthWallet.HistoryRow> rows = received(ETHER);
			assertEquals(1, rows.size());
			assertEquals(eth(2), rows.get(0).amount);
			if (head - 12 >= 100_002) {
				assertFalse(rows.get(0).provisional);
				settled = true;
			}
			if (i == 0) {
				assertTrue(rows.get(0).provisional);
				assertTrue(stored().scannedTo.compareTo(n(99_000)) < 0);
				restart();
				rows = received(ETHER);
				assertEquals(1, rows.size());
				assertEquals(eth(2), rows.get(0).amount);
			}
			head += 9;
		}
		assertTrue(settled);
		assertEquals(n(head - 9 - 12), stored().scannedTo);
		assertEquals(stored().scannedTo, stored().baselineBlock);
		restart();
		List<EthWallet.HistoryRow> rows = received(ETHER);
		assertEquals(1, rows.size());
		assertEquals(eth(2), rows.get(0).amount);
		assertFalse(rows.get(0).provisional);
		assertTrue(received(DAI).isEmpty());
	}

	@Test
	public void aTokenReceivedWhileALongPastIsScannedIsListedOnce()
			throws Exception {
		begin(wall.get() - 3 * 86_400_000L, 100_000);
		assertEquals(n(100_000 - 21_600),
				new EthSettings(store).startBlock(id));
		cycle(100_000);
		EthHistory h = stored();
		assertNotNull(h.scannedTo);
		assertTrue(h.scannedTo.compareTo(n(90_000)) < 0);
		assertEquals(n(99_988), h.refs().get(DAI).block);
		assertEquals(n(100), h.refs().get(DAI).amount);
		assertTrue(received(DAI).isEmpty());
		moved(OTHER, own, 30, 5, 100_003);
		dai(100_003, 130);
		long head = 100_003;
		int waited = 0;
		boolean replaced = false;
		for (int i = 0; i < 16; i++) {
			cycle(head);
			assertEquals(n(130), seen.balances.get(0).get(DAI));
			List<EthWallet.HistoryRow> rows = received(DAI);
			assertEquals(1, rows.size());
			assertEquals(n(30), rows.get(0).amount);
			boolean behind = stored().scannedTo.compareTo(n(100_003)) < 0;
			if (behind && head - 12 >= 100_003) {
				assertTrue(rows.get(0).provisional);
				waited++;
			}
			if (!behind) {
				assertFalse(rows.get(0).provisional);
				assertNotNull(rows.get(0).txHash());
				assertEquals(n(100_003), rows.get(0).block);
				assertTrue(stored().pending().isEmpty());
				replaced = true;
			}
			if (i == 0 || i == 3 || i == 15) {
				restart();
				rows = received(DAI);
				assertEquals(1, rows.size());
				assertEquals(n(30), rows.get(0).amount);
				assertEquals(i < 15, rows.get(0).provisional);
			}
			head += 9;
		}
		assertTrue(waited >= 3);
		assertTrue(replaced);
		assertTrue(received(ETHER).isEmpty());
	}
}
