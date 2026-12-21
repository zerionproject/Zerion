package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class EthEndpointTest {

	private static final String ONION =
			"7ikxpzt676bjj3vvgdfafryn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion";

	private static final String OTHER_ONION =
			"2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion";

	private static EthEndpoint user(String url) {
		return EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, 100);
	}

	private static EthEndpoint own(String url) {
		return EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.OWN_NODE, 2000);
	}

	@Test
	public void defaultsParse() {
		EthEndpointConfig d = EthEndpointConfig.defaults();
		EthEndpoint a = d.readAEndpoint();
		EthEndpoint b = d.readBEndpoint();
		EthEndpoint s = d.sendEndpoint();
		assertNotNull(a);
		assertNotNull(b);
		assertNotNull(s);
		assertFalse(a.onion);
		assertFalse(b.onion);
		assertFalse(s.onion);
		assertEquals(2000, a.logsBlockRange);
		assertEquals(2000, b.logsBlockRange);
		assertFalse(s.allowsLogs());
		assertEquals(EthEndpoint.Role.SEND, s.role);
		assertFalse(EthEndpointConfig.defaultReads().get(2).onion);
	}

	@Test
	public void theBuiltInListsKeepTheirOrderAndLogRanges() {
		String[] reads = {"https://ethereum-rpc.publicnode.com/",
				"https://public-eth.nownodes.io/",
				"https://ethereum-rpc.polkachu.com/",
				"https://ethereum-json-rpc.stakely.io/",
				"https://eth.blockrazor.xyz/",
				EthEndpointConfig.DEFAULT_ONION_READ + "/"};
		int[] ranges = {2000, 2000, 2000, 1000, 25, 100};
		List<EthEndpoint> r = EthEndpointConfig.defaultReads();
		assertEquals(reads.length, r.size());
		for (int i = 0; i < reads.length; i++) {
			assertEquals(reads[i], r.get(i).url);
			assertEquals(ranges[i], r.get(i).logsBlockRange);
			assertEquals(EthEndpoint.Role.READ, r.get(i).role);
			assertEquals(EthEndpoint.Source.DEFAULT, r.get(i).source);
		}
		assertTrue(r.get(5).onion);
		for (EthEndpoint e : r) assertTrue(e.allowsLogs());
		assertFalse(EthEndpoint.parse("https://eth.rpc.blxrbdn.com",
				EthEndpoint.Role.READ, EthEndpoint.Source.DEFAULT, 0)
				.allowsLogs());
		String[] sends = {"https://rpc.flashbots.net/fast",
				"https://rpc.mevblocker.io/", "https://eth.rpc.blxrbdn.com/"};
		List<EthEndpoint> s = EthEndpointConfig.defaultSends();
		assertEquals(sends.length, s.size());
		for (int i = 0; i < sends.length; i++) {
			assertEquals(sends[i], s.get(i).url);
			assertEquals(EthEndpoint.Role.SEND, s.get(i).role);
			assertFalse(s.get(i).onion);
		}
		for (int i = 0; i < r.size(); i++) {
			for (int j = i + 1; j < r.size(); j++) {
				assertFalse(r.get(i).sameOperator(r.get(j)));
			}
		}
	}

	@Test
	public void plainHttpOnlyForOnion() {
		assertNotNull(user("http://" + ONION));
		assertNotNull(user("http://" + ONION + ":8545/rpc"));
		assertNull(user("https://" + ONION));
		assertNull(user("http://ethereum-rpc.publicnode.com"));
		assertNotNull(user("https://ethereum-rpc.publicnode.com"));
		assertNull(user("ftp://ethereum-rpc.publicnode.com"));
		assertNull(user("ws://" + ONION));
		assertNull(user("ethereum-rpc.publicnode.com"));
	}

	@Test
	public void credentialsQueriesAndFragmentsAreRefused() {
		assertNull(user("https://user:pass@node.example.org"));
		assertNull(user("https://user@node.example.org"));
		assertNull(user("http://key@" + ONION));
		assertNull(user("https://node.example.org/?apikey=abc"));
		assertNull(user("https://node.example.org/rpc#frag"));
		assertNull(user("https://node.example.org/rpc?"));
	}

	@Test
	public void keyedProvidersAreRefused() {
		assertNull(user("https://mainnet.infura.io/v3/abc"));
		assertNull(user("https://eth-mainnet.g.alchemy.com/v2/abc"));
		assertNull(user("https://rpc.ankr.com/eth"));
		assertNull(user("https://x.quiknode.pro/abc"));
	}

	@Test
	public void ipLiteralsLocalNamesAndBadOnionsAreRefused() {
		assertNull(user("https://203.0.113.5"));
		assertNull(user("https://203.0.113.5:8545"));
		assertNull(user("https://[2001:db8::1]"));
		assertNull(user("https://localhost"));
		assertNull(user("https://node.local"));
		assertNull(user("https://singlelabel"));
		assertNull(user("http://abc.onion"));
		assertNull(user("http://" + ONION.replace('7', '1')));
		assertNull(user("https://n\u00f6de.example.org"));
		assertNull(user("https://node.example.org/a b"));
		assertNull(user("https://node.example.org:0"));
		assertNull(user("https://node.example.org:70000"));
	}

	@Test
	public void pathTraversalIsRefused() {
		assertNull(user("https://node.example.org/a/../b"));
		assertNull(user("https://node.example.org/a/./b"));
		assertNull(user("https://node.example.org/%2e%2e"));
		assertNotNull(user("https://node.example.org/v1/eth-main_net.rpc"));
	}

	@Test
	public void ownNodeMustBeAnOnion() {
		assertNotNull(own("http://" + ONION + ":8545"));
		assertNull(own("https://node.example.org"));
	}

	@Test
	public void urlIsCanonical() {
		EthEndpoint e = user("HTTPS://Node.Example.ORG:443/Rpc");
		assertNotNull(e);
		assertEquals("https://node.example.org/Rpc", e.url);
		EthEndpoint p = user("https://node.example.org:8443");
		assertNotNull(p);
		assertEquals("https://node.example.org:8443/", p.url);
		assertEquals(8443, p.port);
	}

	@Test
	public void operatorIsTheRegistrableDomainOrTheOnion() {
		EthEndpoint a = user("https://rpc.example.org");
		EthEndpoint b = user("https://eth.example.org/x");
		EthEndpoint c = user("https://rpc.example.net");
		EthEndpoint o = user("http://" + OTHER_ONION);
		assertNotNull(a);
		assertNotNull(b);
		assertNotNull(c);
		assertNotNull(o);
		assertTrue(a.sameOperator(b));
		assertFalse(a.sameOperator(c));
		assertEquals(OTHER_ONION, o.operator());
		assertFalse(o.sameOperator(a));
	}

	@Test
	public void defaultsCarryTheirPinnedOperators() {
		EthEndpointConfig d = EthEndpointConfig.defaults();
		assertEquals(EthEndpoint.OPERATOR_PUBLICNODE,
				d.readAEndpoint().operator());
		assertEquals(EthEndpoint.OPERATOR_DRPC,
				EthEndpointConfig.defaultReads().get(5).operator());
		assertEquals(EthEndpoint.OPERATOR_BLOXROUTE,
				EthEndpointConfig.defaultSends().get(2).operator());
		assertEquals(EthEndpoint.OPERATOR_FLASHBOTS,
				d.sendEndpoint().operator());
		assertEquals(EthEndpoint.OPERATOR_MEVBLOCKER,
				EthEndpointConfig.defaultSends().get(1).operator());
		for (EthEndpoint send : EthEndpointConfig.defaultSends()) {
			for (EthEndpoint read : EthEndpointConfig.defaultReads()) {
				assertFalse(send.sameOperator(read));
			}
		}
		EthEndpoint other = user("https://rpc.bloxroute.com");
		assertNotNull(other);
		assertTrue(other.sameOperator(
				EthEndpointConfig.defaultSends().get(2)));
	}

	@Test
	public void userEntriesOfAPinnedOperatorGetThatOperator() {
		EthEndpointConfig d = EthEndpointConfig.defaults();
		EthEndpoint drpc = user("https://eth.drpc.org");
		EthEndpoint allnodes = user("https://ethereum.allnodes.com/rpc");
		EthEndpoint fb = user("https://rpc.flashbots.net");
		assertNotNull(drpc);
		assertNotNull(allnodes);
		assertNotNull(fb);
		assertTrue(drpc.sameOperator(
				EthEndpointConfig.defaultReads().get(5)));
		assertTrue(allnodes.sameOperator(d.readAEndpoint()));
		assertTrue(fb.sameOperator(d.sendEndpoint()));
		assertEquals("allnodes.com", allnodes.registrableDomain());
		assertTrue(drpc.userEntered());
		assertFalse(d.readAEndpoint().userEntered());
	}
}
