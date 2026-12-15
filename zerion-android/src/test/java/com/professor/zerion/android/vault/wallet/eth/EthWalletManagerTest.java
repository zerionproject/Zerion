package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletLockHooks;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.StrictJson;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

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
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b);
	private final List<String> sendTags = new ArrayList<>();
	private final List<String> priceTags = new ArrayList<>();
	private final Steps steps = new Steps();
	private final EthWalletManager manager;

	public EthWalletManagerTest() throws Exception {
		sectionSettings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
		WalletCredential credential = WalletCredential.forSection(
				sectionSettings, clock::get, EthSettings.SECTION);
		manager = new EthWalletManager(vault, store, credential,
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
		manager.open(id);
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
		WalletCredential bitcoin = new WalletCredential(sectionSettings,
				clock::get);
		assertFalse(bitcoin.exists());
		bitcoin.setup("PASSWORD", "btc-secret".toCharArray());
		assertTrue(bitcoin.exists());
		assertFalse(bitcoin.isPin());
		assertTrue(manager.credentialIsPin());
		assertFalse(bitcoin.matches(PIN.toCharArray()));
		assertFalse(manager.unlockSection("btc-secret".toCharArray()));
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		assertTrue(bitcoin.matches("btc-secret".toCharArray()));
		try {
			manager.setupCredential("PIN", "1111".toCharArray());
			fail();
		} catch (EthWalletException expected) {
		}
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
				() -> manager.delete(id, "0000".toCharArray()));
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, "0000".toCharArray()));
		reason(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> manager.delete(id, "0000".toCharArray()));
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
		assertEquals(EthFixture.OWN, manager.receiveAddress(id, null));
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
		assertEquals(Long.valueOf(EthWalletManager.FIRST_POLL_JITTER_MS / 2),
				steps.delays.get(0));
		steps.run(0);
		assertEquals(1, polled.size());
		assertEquals(Long.valueOf(EthWalletManager.POLL_BASE_MS
				+ EthWalletManager.POLL_JITTER_MS / 2), steps.delays.get(1));
		assertFalse(priceTags.isEmpty());
		for (String tag : priceTags) {
			assertEquals(EthTorIsolation.price(id), tag);
		}
		manager.stopPolling();
		assertTrue(steps.cancelled.get(1));
		steps.runAll();
		assertEquals(1, polled.size());
		manager.startPolling(id, (w, bal) -> polled.add(w));
		manager.close();
		steps.runAll();
		assertEquals(1, polled.size());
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
		assertEquals(EthFixture.OWN, manager.receiveAddress(newId,
				"new".toCharArray()));
	}

	@Test
	public void deleteNeedsTheCredentialAndRemovesTheWallet() throws Exception {
		String id = createOpen(null);
		store.writeWalletSecret(id, EthJournalStore.JOURNAL_ITEM,
				new byte[] {4});
		manager.refreshBalances(id);
		reason(EthWalletException.Reason.WRONG_PASSWORD,
				() -> manager.delete(id, "9999".toCharArray()));
		assertEquals(1, store.wallets.size());
		manager.delete(id, PIN.toCharArray());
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
}
