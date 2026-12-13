package com.professor.zerion.android.settings;

import org.junit.Test;
import org.zerionproject.core.api.plugin.TorConstants;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BridgesPageRulesTest {

	@Test
	public void bridgeLinesAreTrimmedAndEmptyLinesDropped() {
		assertEquals("", BridgesPageRules.clean(null));
		assertEquals("", BridgesPageRules.clean(""));
		assertEquals("", BridgesPageRules.clean("  \n\r\n  "));
		assertEquals("obfs4 192.0.2.6:443 GGGG\nobfs4 192.0.2.7:443 HHHH",
				BridgesPageRules.clean("  obfs4 192.0.2.6:443 GGGG  \r\n\n"
						+ "obfs4 192.0.2.7:443 HHHH\n"));
		assertEquals("192.0.2.8:9001", BridgesPageRules.clean("192.0.2.8:9001"));
	}

	@Test
	public void oneLineThatIsNotABridgeLineRejectsEverything() {
		assertNull(BridgesPageRules.clean("SocksPort 9999"));
		assertNull(BridgesPageRules.clean("obfs4 192.0.2.6:443 GGGG\n"
				+ "DisableNetwork 1"));
		assertNull(BridgesPageRules.clean("obfs4 192.0.2.6:443 \"GGGG\""));
	}

	@Test
	public void helperServicesFallBackToAskMeFirst() {
		assertEquals(TorConstants.HELPER_TRANSPORTS_ASK,
				BridgesPageRules.helperChoice(null, 3));
		assertEquals(TorConstants.HELPER_TRANSPORTS_ASK,
				BridgesPageRules.helperChoice(7, 3));
		assertEquals(TorConstants.HELPER_TRANSPORTS_ASK,
				BridgesPageRules.helperChoice(-1, 3));
		assertEquals(TorConstants.HELPER_TRANSPORTS_ASK,
				BridgesPageRules.helperChoice(
						TorConstants.HELPER_TRANSPORTS_ASK, 3));
		assertEquals(TorConstants.HELPER_TRANSPORTS_USE,
				BridgesPageRules.helperChoice(
						TorConstants.HELPER_TRANSPORTS_USE, 3));
		assertEquals(TorConstants.HELPER_TRANSPORTS_OFF,
				BridgesPageRules.helperChoice(
						TorConstants.HELPER_TRANSPORTS_OFF, 3));
	}

	@Test
	public void theConnectionMethodSaysWhetherBridgesAreUsed() {
		assertTrue(BridgesPageRules.usesBridges("2"));
		assertFalse(BridgesPageRules.usesBridges("1"));
		assertFalse(BridgesPageRules.usesBridges("0"));
		assertFalse(BridgesPageRules.usesBridges(null));
		assertTrue(BridgesPageRules.avoidsBridges("1"));
		assertFalse(BridgesPageRules.avoidsBridges("2"));
		assertFalse(BridgesPageRules.avoidsBridges("0"));
		assertFalse(BridgesPageRules.avoidsBridges(null));
	}
}
