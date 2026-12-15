package com.professor.zerion.android.torstart;

import com.professor.zerion.android.navdrawer.ConnectionChip;
import com.professor.zerion.android.torstart.TorStartSteps.Notice;
import com.professor.zerion.android.torstart.TorStartSteps.Step;

import org.junit.Test;
import org.zerionproject.core.api.plugin.Plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TorStartStepsTest {

	private static void assertSteps(TorStartSteps s, Step start, Step circuit,
			Step publish, int progress) {
		assertEquals(start, s.start);
		assertEquals(circuit, s.circuit);
		assertEquals(publish, s.publish);
		assertEquals(progress, s.progress);
	}

	@Test
	public void beforeThePluginExistsTorIsStarting() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTING,
				null, 0, false);
		assertSteps(s, Step.ACTIVE, Step.WAITING, Step.WAITING, 0);
		assertEquals(TorStartSteps.NO_PERCENT, s.percent);
		assertEquals(Notice.NONE, s.notice);
		assertTrue(s.allowed);
		assertFalse(s.published());
	}

	@Test
	public void whileTheProcessStartsOnlyTheFirstStepRuns() {
		assertSteps(TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.STARTING_STOPPING, 0, false),
				Step.ACTIVE, Step.WAITING, Step.WAITING, 0);
	}

	@Test
	public void enablingMeansTheProcessRunsAndTheCircuitIsBuilt() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ENABLING, 0, false);
		assertSteps(s, Step.DONE, Step.ACTIVE, Step.WAITING, 33);
		assertEquals(TorStartSteps.NO_PERCENT, s.percent);
	}

	@Test
	public void theCircuitStepShowsTheBootstrapPercentage() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ENABLING, 45, false);
		assertSteps(s, Step.DONE, Step.ACTIVE, Step.WAITING, 48);
		assertEquals(45, s.percent);
	}

	@Test
	public void aBootstrapPercentageProvesTheProcessRuns() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.STARTING_STOPPING, 10, false);
		assertSteps(s, Step.DONE, Step.ACTIVE, Step.WAITING, 36);
		assertEquals(10, s.percent);
	}

	@Test
	public void inactiveMeansTheProcessRunsWithoutANetwork() {
		assertSteps(TorStartSteps.of(ConnectionChip.State.NO_INTERNET,
				Plugin.State.INACTIVE, 0, false),
				Step.DONE, Step.ACTIVE, Step.WAITING, 33);
	}

	@Test
	public void activeButNotPublishedRunsTheLastStep() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ACTIVE, 100, false);
		assertSteps(s, Step.DONE, Step.DONE, Step.ACTIVE, 66);
		assertEquals(TorStartSteps.NO_PERCENT, s.percent);
		assertFalse(s.published());
	}

	@Test
	public void connectedAndActiveMeansTheAddressIsPublished() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ACTIVE, 100, false);
		assertSteps(s, Step.DONE, Step.DONE, Step.DONE, 100);
		assertTrue(s.published());
		assertEquals(Notice.NONE, s.notice);
	}

	@Test
	public void aStaleConnectedStateDoesNotSkipTheCircuit() {
		assertSteps(TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ENABLING, 80, false),
				Step.DONE, Step.ACTIVE, Step.WAITING, 60);
	}

	@Test
	public void aFailingFirstHopIsNotTakenAsPublished() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CONNECTED,
				Plugin.State.ACTIVE, 100, true);
		assertSteps(s, Step.DONE, Step.DONE, Step.ACTIVE, 66);
		assertFalse(s.published());
		assertEquals(Notice.ENTRY_FAILING, s.notice);
	}

	@Test
	public void aFailingFlagBeforeTheCircuitShowsNoNotice() {
		assertEquals(Notice.NONE, TorStartSteps.of(
				ConnectionChip.State.CONNECTING, Plugin.State.ENABLING, 30,
				true).notice);
	}

	@Test
	public void clockSkewShowsTheClockNotice() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.CLOCK,
				Plugin.State.ACTIVE, 100, false);
		assertEquals(Notice.CLOCK, s.notice);
		assertFalse(s.published());
		assertTrue(s.allowed);
	}

	@Test
	public void noInternetShowsTheNetworkNotice() {
		TorStartSteps s = TorStartSteps.of(ConnectionChip.State.NO_INTERNET,
				Plugin.State.ENABLING, 20, false);
		assertEquals(Notice.NO_INTERNET, s.notice);
		assertTrue(s.allowed);
	}

	@Test
	public void offlineModeTorOffAndPausedAreNotAllowed() {
		assertFalse(TorStartSteps.of(ConnectionChip.State.OFFLINE_MODE,
				null, 0, false).allowed);
		assertFalse(TorStartSteps.of(ConnectionChip.State.OFFLINE,
				Plugin.State.DISABLED, 0, false).allowed);
		assertFalse(TorStartSteps.of(ConnectionChip.State.PAUSED,
				Plugin.State.ACTIVE, 100, false).allowed);
	}

	@Test
	public void percentagesOutsideTheRangeAreClamped() {
		assertEquals(100, TorStartSteps.of(ConnectionChip.State.CONNECTING,
				Plugin.State.ENABLING, 250, false).percent);
		assertEquals(TorStartSteps.NO_PERCENT, TorStartSteps.of(
				ConnectionChip.State.CONNECTING, Plugin.State.ENABLING, -5,
				false).percent);
	}

	@Test
	public void theBarNeverGoesBackAsTorMovesForward() {
		int[] bars = {
				TorStartSteps.of(ConnectionChip.State.CONNECTING, null, 0,
						false).progress,
				TorStartSteps.of(ConnectionChip.State.CONNECTING,
						Plugin.State.ENABLING, 0, false).progress,
				TorStartSteps.of(ConnectionChip.State.CONNECTING,
						Plugin.State.ENABLING, 50, false).progress,
				TorStartSteps.of(ConnectionChip.State.CONNECTING,
						Plugin.State.ENABLING, 100, false).progress,
				TorStartSteps.of(ConnectionChip.State.CONNECTING,
						Plugin.State.ACTIVE, 100, false).progress,
				TorStartSteps.of(ConnectionChip.State.CONNECTED,
						Plugin.State.ACTIVE, 100, false).progress};
		for (int i = 1; i < bars.length; i++) {
			assertTrue(bars[i - 1] + " then " + bars[i], bars[i] >= bars[i - 1]);
		}
		assertEquals(0, bars[0]);
		assertEquals(100, bars[bars.length - 1]);
	}
}
