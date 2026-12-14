package com.professor.zerion.android.login;

import com.professor.zerion.android.login.StartupViewModel.State;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class OpenDatabaseStagesTest {

	@Test
	public void theHighlightedStageFollowsWhatTheDatabaseReports() {
		assertEquals(OpenDatabaseFragment.STAGE_DECRYPT,
				OpenDatabaseFragment.stageOf(State.STARTING));
		assertEquals(OpenDatabaseFragment.STAGE_UPGRADE,
				OpenDatabaseFragment.stageOf(State.MIGRATING));
		assertEquals(OpenDatabaseFragment.STAGE_COMPACT,
				OpenDatabaseFragment.stageOf(State.COMPACTING));
	}

	@Test
	public void everyOtherStateStaysOnTheFirstStage() {
		assertEquals(OpenDatabaseFragment.STAGE_DECRYPT,
				OpenDatabaseFragment.stageOf(null));
		assertEquals(OpenDatabaseFragment.STAGE_DECRYPT,
				OpenDatabaseFragment.stageOf(State.SIGNED_OUT));
		assertEquals(OpenDatabaseFragment.STAGE_DECRYPT,
				OpenDatabaseFragment.stageOf(State.SIGNED_IN));
		assertEquals(OpenDatabaseFragment.STAGE_DECRYPT,
				OpenDatabaseFragment.stageOf(State.STARTED));
	}
}
