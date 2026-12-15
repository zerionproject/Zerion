package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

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
		assertTrue(a.onion);
		assertFalse(b.onion);
		assertTrue(s.onion);
		assertEquals(100, a.logsBlockRange);
		assertEquals(2000, b.logsBlockRange);
		assertFalse(s.allowsLogs());
		assertEquals(EthEndpoint.Role.SEND, s.role);
		assertFalse(d.fallbackReadEndpoint().onion);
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
		assertEquals(EthEndpoint.OPERATOR_DRPC, d.readAEndpoint().operator());
		assertEquals(EthEndpoint.OPERATOR_PUBLICNODE,
				d.readBEndpoint().operator());
		assertEquals(EthEndpoint.OPERATOR_MEVBLOCKER,
				d.fallbackReadEndpoint().operator());
		assertEquals(EthEndpoint.OPERATOR_FLASHBOTS,
				d.sendEndpoint().operator());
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
		assertTrue(drpc.sameOperator(d.readAEndpoint()));
		assertTrue(allnodes.sameOperator(d.readBEndpoint()));
		assertTrue(fb.sameOperator(d.sendEndpoint()));
		assertEquals("allnodes.com", allnodes.registrableDomain());
		assertTrue(drpc.userEntered());
		assertFalse(d.readAEndpoint().userEntered());
	}
}
