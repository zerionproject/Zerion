package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthTorIsolationTest {

	private static final String W1 = "wallet-one-0123456789";
	private static final String W2 = "wallet-two-0123456789";

	@Test
	public void everyPurposeOfAWalletHasItsOwnTag() {
		Set<String> tags = new HashSet<>();
		for (String p : EthTorIsolation.PURPOSES) {
			tags.add(EthTorIsolation.tag(W1, p));
		}
		assertEquals(EthTorIsolation.PURPOSES.size(), tags.size());
		assertNotEquals(EthTorIsolation.readA(W1), EthTorIsolation.send(W1));
		assertNotEquals(EthTorIsolation.thorA(W1), EthTorIsolation.thorB(W1));
		assertNotEquals(EthTorIsolation.price(W1),
				EthTorIsolation.thorStatus(W1));
	}

	@Test
	public void walletsDoNotShareTags() {
		for (String p : EthTorIsolation.PURPOSES) {
			assertNotEquals(EthTorIsolation.tag(W1, p),
					EthTorIsolation.tag(W2, p));
		}
	}

	@Test
	public void tagsAreStableWithinTheProcessAndHideTheWalletId() {
		String t = EthTorIsolation.readA(W1);
		assertEquals(t, EthTorIsolation.readA(W1));
		assertFalse(t.contains(W1));
		assertFalse(t.contains("eth-read"));
		assertTrue(t.startsWith(EthTorIsolation.TAG_PREFIX));
		assertEquals(EthTorIsolation.TAG_PREFIX.length()
				+ EthTorIsolation.TAG_HEX_CHARS, t.length());
		assertTrue(("zw-" + t).length() <= 255);
		assertTrue(t.substring(3).matches("[0-9a-f]+"));
	}

	@Test
	public void tagDependsOnTheProcessSecret() {
		byte[] s1 = new byte[32];
		byte[] s2 = new byte[32];
		s2[0] = 1;
		assertNotEquals(
				EthTorIsolation.tagWithSecret(W1, EthTorIsolation.SEND, "", s1),
				EthTorIsolation.tagWithSecret(W1, EthTorIsolation.SEND, "", s2));
	}

	@Test
	public void ephemeralTagsAreFreshAndDistinctFromWalletTags() {
		String e1 = EthTorIsolation.ephemeral();
		String e2 = EthTorIsolation.ephemeral();
		assertNotEquals(e1, e2);
		assertTrue(e1.startsWith(EthTorIsolation.EPHEMERAL_PREFIX));
		assertFalse(e1.startsWith(EthTorIsolation.TAG_PREFIX));
	}

	@Test
	public void unknownPurposeOrEmptyWalletIsRefused() {
		try {
			EthTorIsolation.tag(W1, "eth-other");
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			EthTorIsolation.tag("", EthTorIsolation.SEND);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			EthTorIsolation.tag(W1, EthTorIsolation.READ, "");
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	@Test
	public void readTagsFollowTheEndpointNotTheSlot() {
		EthEndpointConfig d = EthEndpointConfig.defaults();
		EthEndpoint a = d.readAEndpoint();
		EthEndpoint b = d.readBEndpoint();
		EthEndpoint f = EthEndpointConfig.defaultReads().get(2);
		String ta = EthTorIsolation.read(W1, a);
		assertEquals(ta, EthTorIsolation.read(W1, a));
		assertNotEquals(ta, EthTorIsolation.read(W1, b));
		assertNotEquals(EthTorIsolation.read(W1, b), EthTorIsolation.read(W1, f));
		assertNotEquals(ta, EthTorIsolation.read(W2, a));
		assertNotEquals(ta, EthTorIsolation.readA(W1));
		assertNotEquals(EthTorIsolation.send(W1, d.sendEndpoint()),
				EthTorIsolation.send(W1));
		assertTrue(ta.startsWith(EthTorIsolation.TAG_PREFIX));
		assertEquals(EthTorIsolation.TAG_PREFIX.length()
				+ EthTorIsolation.TAG_HEX_CHARS, ta.length());
	}

	@Test
	public void aGenerationGivesANewTagAndGenerationZeroIsTheFirstOne() {
		EthEndpoint a = EthEndpointConfig.defaultReads().get(0);
		EthEndpoint b = EthEndpointConfig.defaultReads().get(1);
		assertEquals(EthTorIsolation.read(W1, a),
				EthTorIsolation.read(W1, a, 0));
		assertEquals(EthTorIsolation.send(W1, a),
				EthTorIsolation.send(W1, a, 0));
		Set<String> tags = new HashSet<>();
		for (long g = 0; g < 50; g++) {
			for (String w : new String[] {W1, W2}) {
				for (EthEndpoint e : new EthEndpoint[] {a, b}) {
					assertTrue(tags.add(EthTorIsolation.read(w, e, g)));
					assertTrue(tags.add(EthTorIsolation.send(w, e, g)));
				}
			}
		}
		assertEquals(400, tags.size());
		for (String t : tags) {
			assertTrue(t.startsWith(EthTorIsolation.TAG_PREFIX));
			assertEquals(EthTorIsolation.TAG_PREFIX.length()
					+ EthTorIsolation.TAG_HEX_CHARS, t.length());
			assertFalse(t.contains(W1));
		}
		long first = EthTorIsolation.nextGeneration();
		long second = EthTorIsolation.nextGeneration();
		assertTrue(first > 0);
		assertTrue(second > first);
		try {
			EthTorIsolation.tag(W1, EthTorIsolation.READ, a.id(), -1);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}
}
