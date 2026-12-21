package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;
import com.professor.zerion.android.vault.wallet.swap.ThorEndpoints;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthManagerNetTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String PIN = "2468";
	private static final List<EthEndpoint> R =
			EthEndpointConfig.defaultReads();
	private static final List<EthEndpoint> S =
			EthEndpointConfig.defaultSends();

	private final class Reads implements EthRpc.Transport {

		int closed;

		@Nullable
		@Override
		public String post(String url, String body, String isolationTag,
				int maxResponseBody) {
			return net.post(url, body, isolationTag, maxResponseBody);
		}

		@Override
		public void closeAll() {
			closed++;
		}
	}

	private final AtomicLong clock = new AtomicLong(50_000);
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final EthFixture.Vault vault = new EthFixture.Vault();
	private final EthFakeStore store = new EthFakeStore();
	private final EthNetFake net = new EthNetFake();
	private final EthNetFake.Node[] n = new EthNetFake.Node[R.size()];
	private final EthNetFake.Node sendNode = new EthNetFake.Node();
	private final Reads reads = new Reads();
	private final EthWalletManager manager;

	public EthManagerNetTest() throws Exception {
		for (int i = 0; i < n.length; i++) {
			n[i] = new EthNetFake.Node();
			net.on(R.get(i).url, n[i]);
		}
		net.on(S.get(0).url, sendNode);
		net.on(S.get(1).url, sendNode);
		BtcWalletSettings sectionSettings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
		manager = new EthWalletManager(vault, store,
				WalletCredential.forSection(sectionSettings, clock::get,
						EthSettings.SECTION),
				new WalletCredential(sectionSettings, clock::get),
				new WalletBalanceCache(store, () -> vault.unlocked), reads,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				(url, tag) -> null, (task, delayMs) -> () -> {
				}, wall::get, clock::get, bound -> bound / 2);
		manager.setupCredential("PIN", PIN.toCharArray());
		assertTrue(manager.unlockSection(PIN.toCharArray()));
	}

	@Test
	public void connectionsAreClosedOnSaveOnSectionLockAndOnVaultLock()
			throws Exception {
		int before = reads.closed;
		manager.saveNodeConfig(EthEndpointConfig.defaults());
		assertEquals(before + 1, reads.closed);
		manager.lockSection();
		assertEquals(before + 2, reads.closed);
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		vault.lock();
		assertEquals(before + 3, reads.closed);
	}

	@Test
	public void savingAndLockingStartOverWithWhatIsKnownAboutTheSources()
			throws Exception {
		n[1].chainId = 5;
		assertEquals(EthEndpointConfig.Health.State.OK,
				manager.checkNode(R.get(0)));
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				manager.checkNode(R.get(1)));
		assertEquals(EthEndpointConfig.Health.State.OK,
				manager.nodeState(R.get(0)));
		manager.saveNodeConfig(EthEndpointConfig.defaults());
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				manager.nodeState(R.get(0)));
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				manager.nodeState(R.get(1)));
		n[1].chainId = 1;
		assertEquals(EthEndpointConfig.Health.State.OK,
				manager.checkNode(R.get(1)));
		manager.lockSection();
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				manager.nodeState(R.get(1)));
	}

	@Test
	public void theStatusIsFilledByChecksThatAreNotRepeatedTooSoon()
			throws Exception {
		EthNodeStatus s = manager.nodeStatus();
		assertEquals(2, s.reads.size());
		assertEquals(R.get(0).url, s.reads.get(0).endpoint.url);
		assertEquals(R.get(1).url, s.reads.get(1).endpoint.url);
		assertEquals(EthEndpointConfig.Health.State.UNCHECKED,
				s.reads.get(0).state);
		assertNotNull(s.send);
		assertEquals(S.get(0).url, s.send.endpoint.url);
		assertEquals(0, s.answering);
		assertEquals(6, s.builtIn);
		assertFalse(s.allChecked);
		assertTrue(net.calls.isEmpty());
		n[4].down = true;
		s = manager.checkedNodeStatus();
		assertEquals(7, net.calls.size());
		Set<String> tags = new HashSet<>();
		Set<String> asked = new HashSet<>();
		for (EthNetFake.Call c : net.calls) {
			assertEquals("eth_chainId", c.method);
			assertTrue(c.tag.startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
			tags.add(c.tag);
			asked.add(c.url);
		}
		assertEquals(7, tags.size());
		assertEquals(7, asked.size());
		assertTrue(asked.contains(S.get(0).url));
		assertEquals(5, s.answering);
		assertTrue(s.allChecked);
		assertEquals(EthEndpointConfig.Health.State.OK, s.reads.get(0).state);
		assertEquals(EthEndpointConfig.Health.State.OK, s.reads.get(1).state);
		assertEquals(EthEndpointConfig.Health.State.OK, s.send.state);
		manager.checkedNodeStatus();
		clock.addAndGet(EthEndpointConfig.Health.STANDBY_EVERY_MS - 1);
		manager.checkedNodeStatus();
		assertEquals(7, net.calls.size());
		clock.addAndGet(1);
		n[4].down = false;
		s = manager.checkedNodeStatus();
		assertEquals(14, net.calls.size());
		assertEquals(6, s.answering);
	}

	@Test
	public void theStatusNeedsAnOpenSection() throws Exception {
		manager.lockSection();
		try {
			manager.nodeStatus();
			fail();
		} catch (EthWalletException expected) {
		}
		try {
			manager.checkedNodeStatus();
			fail();
		} catch (EthWalletException expected) {
		}
		assertTrue(net.calls.isEmpty());
	}

	@Test
	public void aSendNodeWhoseOperatorServedAReadStaysOutUntilTheSectionIsOpenedAgain()
			throws Exception {
		String typed = "https://thor.flashbots.net/";
		net.on(typed, new EthNetFake.Node());
		String id = manager.restore("main", EthFakeStore.WORDS.toCharArray(),
				null, null);
		manager.saveNodeConfig(EthEndpointConfig.defaults().withReadA(typed));
		manager.openChecked(id, null);
		manager.refreshBalances(id);
		int reads = 0;
		for (EthNetFake.Call c : net.callsTo(typed)) {
			if (c.method.equals("eth_getBalance")) reads++;
		}
		assertTrue(reads > 0);
		assertEquals(S.get(1).url, manager.nodeStatus().send.endpoint.url);
		manager.saveNodeConfig(EthEndpointConfig.defaults());
		assertEquals(S.get(1).url, manager.nodeStatus().send.endpoint.url);
		manager.lockSection();
		assertTrue(manager.unlockSection(PIN.toCharArray()));
		assertEquals(S.get(0).url, manager.nodeStatus().send.endpoint.url);
	}

	@Test
	public void builtInSendNodesStayApartFromTheSwapSources() throws Exception {
		assertEquals(S.get(0).url, manager.nodeStatus().send.endpoint.url);
		new ThorEndpoints(true, "https://thor.flashbots.net/api",
				ThorEndpoints.DEFAULT_B).save(store);
		assertEquals(S.get(1).url, manager.nodeStatus().send.endpoint.url);
		manager.saveNodeConfig(EthEndpointConfig.defaults()
				.withSend(S.get(0).url));
		EthNodeStatus s = manager.nodeStatus();
		assertEquals(S.get(0).url, s.send.endpoint.url);
		assertTrue(s.send.endpoint.userEntered());
	}
}
