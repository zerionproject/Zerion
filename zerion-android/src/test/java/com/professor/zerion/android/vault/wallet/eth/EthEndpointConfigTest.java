package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import javax.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthEndpointConfigTest {

	private static final String OWN =
			"http://2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:8545";

	static final class SettingsStore implements XmrStore {

		@Nullable
		String settings;
		final Object monitor = new Object();

		@Override
		public String createWallet(WalletCoin coin, String name,
				char[] mnemonic, @Nullable char[] password) {
			throw new UnsupportedOperationException();
		}

		@Override
		public char[] loadMnemonicChars(String walletId,
				@Nullable char[] password) {
			throw new UnsupportedOperationException();
		}

		@Override
		public List<WalletRecord> listWallets() {
			throw new UnsupportedOperationException();
		}

		@Override
		public void deleteWallet(String walletId) {
			throw new UnsupportedOperationException();
		}

		@Nullable
		@Override
		public String readSettings() {
			return settings;
		}

		@Override
		public void writeSettings(String json) {
			settings = json;
		}

		@Override
		public Object settingsMonitor() {
			return monitor;
		}

		@Nullable
		@Override
		public byte[] readWalletSecret(String walletId, String name) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void writeWalletSecret(String walletId, String name,
				byte[] value) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void removeWalletSecret(String walletId, String name) {
			throw new UnsupportedOperationException();
		}

		@Nullable
		@Override
		public String readSpendJournal(String walletId) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void writeSpendJournal(String walletId, String journal) {
			throw new UnsupportedOperationException();
		}

		@Override
		public void removeSpendJournal(String walletId) {
			throw new UnsupportedOperationException();
		}
	}

	private static EthEndpoint ep(String url) {
		EthEndpoint e = EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, 100);
		assertNotNull(e);
		return e;
	}

	@Test
	public void defaultPlanIsReadAAndReadB() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults();
		EthEndpointConfig.ReadPlan plan =
				cfg.readPlan(new EthEndpointConfig.Health());
		assertTrue(plan.complete());
		assertFalse(plan.trustedAlone);
		assertEquals(2, plan.sources.size());
		assertEquals(cfg.readAEndpoint(), plan.sources.get(0));
		assertEquals(cfg.readBEndpoint(), plan.sources.get(1));
		assertEquals(100, plan.logsChunk());
	}

	@Test
	public void wrongChainOrDownEndpointIsReplacedByTheFallback() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults();
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		h.markWrongChain(cfg.readAEndpoint());
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
		assertTrue(plan.complete());
		assertEquals(cfg.readBEndpoint(), plan.sources.get(0));
		assertEquals(cfg.fallbackReadEndpoint(), plan.sources.get(1));
		h.markUnreachable(cfg.readBEndpoint());
		EthEndpointConfig.ReadPlan none = cfg.readPlan(h);
		assertFalse("the fallback is never the only source", none.complete());
		assertTrue(none.sources.isEmpty());
	}

	@Test
	public void twoEntriesOfOneOperatorAreNeverAPair() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withReadA("https://a.publicnode.com");
		EthEndpointConfig.ReadPlan plan =
				cfg.readPlan(new EthEndpointConfig.Health());
		assertTrue(plan.complete());
		assertFalse(plan.sources.get(0).sameOperator(plan.sources.get(1)));
		assertEquals(cfg.fallbackReadEndpoint(), plan.sources.get(1));
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		h.markUnreachable(cfg.fallbackReadEndpoint());
		assertFalse(cfg.readPlan(h).complete());
	}

	@Test
	public void ownNodeIsTrustedAloneWithoutSilentPublicFallback() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withOwnNode(OWN, false);
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
		assertTrue(plan.complete());
		assertTrue(plan.trustedAlone);
		assertEquals(1, plan.sources.size());
		assertEquals(EthEndpoint.Source.OWN_NODE, plan.sources.get(0).source);
		h.markUnreachable(plan.sources.get(0));
		EthEndpointConfig.ReadPlan down = cfg.readPlan(h);
		assertFalse(down.complete());
		assertTrue(down.sources.isEmpty());
	}

	@Test
	public void ownNodeCrossCheckAddsAPublicSource() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withOwnNode(OWN, true);
		EthEndpointConfig.ReadPlan plan =
				cfg.readPlan(new EthEndpointConfig.Health());
		assertTrue(plan.complete());
		assertFalse(plan.trustedAlone);
		assertTrue(plan.ownNode);
		assertEquals(2, plan.sources.size());
		assertEquals(cfg.readAEndpoint(), plan.sources.get(1));
	}

	@Test
	public void invalidStoredEntriesFailClosed() {
		EthEndpointConfig bad = new EthEndpointConfig("", "", "",
				"https://not-an-onion.example.org", false);
		assertFalse(bad.isValid());
		assertFalse(bad.readPlan(new EthEndpointConfig.Health()).complete());
		EthEndpointConfig badA = new EthEndpointConfig(
				"http://clear.example.org", "", "", "", false);
		assertFalse(badA.isValid());
		assertFalse(badA.readPlan(new EthEndpointConfig.Health()).complete());
		EthEndpointConfig badSend = new EthEndpointConfig("", "",
				"https://u:p@send.example.org", "", false);
		assertEquals(null, badSend.sendEndpoint());
	}

	@Test
	public void saveAndLoadRoundTripKeepsOtherSettings() throws Exception {
		SettingsStore store = new SettingsStore();
		store.settings = "{\"xmr\":{\"_nodes\":{\"mode\":\"VETTED\"}},"
				+ "\"eth\":{\"w1\":{\"nm\":\"Main\"}}}";
		EthEndpointConfig cfg = new EthEndpointConfig(
				"https://rpc.example.org", "", "", OWN, true);
		cfg.save(store);
		EthEndpointConfig loaded = EthEndpointConfig.load(store);
		assertEquals("https://rpc.example.org", loaded.readA);
		assertEquals("", loaded.readB);
		assertEquals(OWN, loaded.ownNode);
		assertTrue(loaded.ownCrossCheck);
		JSONObject root = new JSONObject(store.settings);
		assertEquals("VETTED", root.getJSONObject("xmr")
				.getJSONObject("_nodes").getString("mode"));
		assertEquals("Main", root.getJSONObject("eth").getJSONObject("w1")
				.getString("nm"));
	}

	@Test
	public void invalidConfigIsNeverSaved() throws Exception {
		SettingsStore store = new SettingsStore();
		try {
			new EthEndpointConfig("http://clear.example.org", "", "", "",
					false).save(store);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertEquals(null, store.settings);
	}

	@Test
	public void missingSettingsGiveDefaults() {
		SettingsStore store = new SettingsStore();
		EthEndpointConfig d = EthEndpointConfig.load(store);
		assertFalse(d.blocked);
		assertFalse(d.hasOwnNode());
		assertEquals("", d.readA);
		store.settings = "{\"xmr\":{}}";
		assertFalse(EthEndpointConfig.load(store).blocked);
		store.settings = "{\"eth\":{\"w1\":{}}}";
		assertFalse(EthEndpointConfig.load(store).blocked);
	}

	@Test
	public void unreadableSettingsBlockReadsUntilConfirmed() throws Exception {
		SettingsStore store = new SettingsStore();
		String[] bad = {
				"{not json",
				"{\"eth\":5}",
				"{\"eth\":{\"_nodes\":5}}",
				"{\"eth\":{\"_nodes\":{\"readA\":5}}}",
				"{\"eth\":{\"_nodes\":{\"ownCrossCheck\":\"yes\"}}}",
				"{\"eth\":{\"_nodes\":{\"own\":\"https://x.example.org\"}}}"
		};
		for (String b : bad) {
			store.settings = b;
			EthEndpointConfig cfg = EthEndpointConfig.load(store);
			assertTrue(b, cfg.blocked);
			assertFalse(cfg.isValid());
			assertFalse(cfg.readPlan(new EthEndpointConfig.Health()).complete());
			assertTrue(cfg.readPlan(new EthEndpointConfig.Health())
					.sources.isEmpty());
			assertEquals(null, cfg.sendEndpoint());
			assertEquals(null, cfg.readAEndpoint());
			assertTrue(cfg.publicReadCandidates().isEmpty());
		}
		try {
			EthEndpointConfig.blockedUntilConfirmed().save(store);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		store.settings = "{\"eth\":5}";
		EthEndpointConfig.defaults().save(store);
		assertFalse(EthEndpointConfig.load(store).blocked);
	}

	@Test
	public void twoUserEntriesAreNeverPairedWithEachOther() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withReadA("https://rpc.example.org")
				.withReadB("https://rpc.example.net");
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
		assertTrue(plan.complete());
		assertEquals(cfg.readAEndpoint(), plan.sources.get(0));
		assertEquals(cfg.fallbackReadEndpoint(), plan.sources.get(1));
		h.markUnreachable(cfg.fallbackReadEndpoint());
		assertFalse(cfg.readPlan(h).complete());
		assertFalse(EthEndpointConfig.pairable(cfg.readAEndpoint(),
				cfg.readBEndpoint()));
	}

	@Test
	public void ownNodeIsCrossCheckedOnlyAgainstADefault() {
		EthEndpointConfig cfg = EthEndpointConfig.defaults()
				.withReadA("https://rpc.example.org").withOwnNode(OWN, true);
		EthEndpointConfig.ReadPlan plan =
				cfg.readPlan(new EthEndpointConfig.Health());
		assertTrue(plan.complete());
		assertEquals(cfg.readBEndpoint(), plan.sources.get(1));
		assertEquals(EthEndpoint.Source.DEFAULT, plan.sources.get(1).source);
	}

	@Test
	public void sendOperatorMustDifferFromTheReadOperators() {
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		assertTrue(EthEndpointConfig.defaults().readPlan(h)
				.sendOperatorDistinct);
		EthEndpointConfig sameAsB = EthEndpointConfig.defaults()
				.withSend("https://x.allnodes.com");
		assertTrue(sameAsB.isValid());
		assertFalse(sameAsB.readPlan(h).sendOperatorDistinct);
		EthEndpointConfig sameAsA = EthEndpointConfig.defaults()
				.withSend("https://eth.drpc.org");
		assertFalse(sameAsA.readPlan(h).sendOperatorDistinct);
		assertFalse(EthEndpointConfig.blockedUntilConfirmed().readPlan(h)
				.sendOperatorDistinct);
	}

	@Test
	public void healthCheckUsesAnEphemeralTagAndMarksWrongChain() {
		EthEndpoint e = ep("https://rpc.example.org");
		EthNetFake.Node node = new EthNetFake.Node();
		node.chainId = 5;
		EthNetFake net = new EthNetFake().on(e.url, node);
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		assertEquals(EthEndpointConfig.Health.State.WRONG_CHAIN,
				h.check(net, e));
		assertTrue(net.calls.get(0).tag.startsWith(
				EthTorIsolation.EPHEMERAL_PREFIX));
		assertFalse(h.usable(e));
		node.chainId = 1;
		assertEquals("wrong chain stays for the session",
				EthEndpointConfig.Health.State.WRONG_CHAIN, h.check(net, e));
		h.retryUnreachable();
		assertFalse(h.usable(e));
	}

	@Test
	public void unreachableIsRetriedOnRequest() {
		EthEndpoint e = ep("https://rpc.example.org");
		EthNetFake.Node node = new EthNetFake.Node();
		node.down = true;
		EthNetFake net = new EthNetFake().on(e.url, node);
		EthEndpointConfig.Health h = new EthEndpointConfig.Health();
		assertEquals(EthEndpointConfig.Health.State.UNREACHABLE,
				h.check(net, e));
		assertFalse(h.usable(e));
		h.retryUnreachable();
		assertTrue(h.usable(e));
		node.down = false;
		assertEquals(EthEndpointConfig.Health.State.OK, h.check(net, e));
		String t1 = net.calls.get(0).tag;
		String t2 = net.calls.get(1).tag;
		assertFalse("a fresh tag per check", t1.equals(t2));
	}
}
