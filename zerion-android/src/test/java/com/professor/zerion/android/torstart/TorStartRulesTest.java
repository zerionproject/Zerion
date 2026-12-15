package com.professor.zerion.android.torstart;

import com.professor.zerion.android.navdrawer.ConnectionChip;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.api.plugin.Plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TorStartRulesTest {

	@Before
	public void setUp() {
		TorStartRules.takeNewAccount();
	}

	@Test
	public void aNewAccountIsTakenOnce() {
		assertFalse(TorStartRules.takeNewAccount());
		TorStartScreen.markNewAccount();
		assertTrue(TorStartRules.takeNewAccount());
		assertFalse(TorStartRules.takeNewAccount());
	}

	@Test
	public void anOrdinarySignInDoesNotShowTheScreen() {
		for (ConnectionChip.State s : ConnectionChip.State.values()) {
			assertFalse(s.name(), TorStartRules.showsAfterNewAccount(false, s));
		}
		assertFalse(TorStartRules.showsAfterNewAccount(false, null));
	}

	@Test
	public void aNewAccountShowsTheScreenWhileTorConnects() {
		assertTrue(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.CONNECTING));
		assertTrue(TorStartRules.showsAfterNewAccount(true, null));
		assertTrue(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.NO_INTERNET));
		assertTrue(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.CLOCK));
	}

	@Test
	public void aNewAccountSkipsTheScreenInOfflineModeWithTorOffOrPaused() {
		assertFalse(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.OFFLINE_MODE));
		assertFalse(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.OFFLINE));
		assertFalse(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.PAUSED));
		assertFalse(TorStartRules.showsAfterNewAccount(true,
				ConnectionChip.State.CONNECTED));
	}

	@Test
	public void theHomeCardOpensTheStepsOnlyWhileTorConnects() {
		assertTrue(TorStartRules.opensFromHome(
				ConnectionChip.State.CONNECTING));
		assertTrue(TorStartRules.opensFromHome(ConnectionChip.State.CLOCK));
		assertFalse(TorStartRules.opensFromHome(
				ConnectionChip.State.CONNECTED));
		assertFalse(TorStartRules.opensFromHome(
				ConnectionChip.State.NO_INTERNET));
		assertFalse(TorStartRules.opensFromHome(
				ConnectionChip.State.OFFLINE_MODE));
		assertFalse(TorStartRules.opensFromHome(ConnectionChip.State.OFFLINE));
		assertFalse(TorStartRules.opensFromHome(ConnectionChip.State.PAUSED));
		assertFalse(TorStartRules.opensFromHome(null));
	}

	@Test
	public void theScreenClosesBySelfOnlyOncePublishedAndNotOnTheBridgesPage() {
		TorStartSteps published = TorStartSteps.of(
				ConnectionChip.State.CONNECTED, Plugin.State.ACTIVE, 100,
				false);
		TorStartSteps publishing = TorStartSteps.of(
				ConnectionChip.State.CONNECTING, Plugin.State.ACTIVE, 100,
				false);
		assertTrue(TorStartRules.closesBySelf(published, false));
		assertFalse(TorStartRules.closesBySelf(published, true));
		assertFalse(TorStartRules.closesBySelf(publishing, false));
	}

	@Test
	public void elapsedTimeCountsFromWhenTheScreenOpened() {
		assertEquals(0, TorStartRules.elapsedSeconds(5_000, 5_999));
		assertEquals(38, TorStartRules.elapsedSeconds(5_000, 43_000));
		assertEquals(0, TorStartRules.elapsedSeconds(5_000, 1_000));
	}
}
