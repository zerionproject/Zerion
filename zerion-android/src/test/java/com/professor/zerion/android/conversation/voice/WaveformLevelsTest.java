package com.professor.zerion.android.conversation.voice;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class WaveformLevelsTest {

	@Test
	public void nothingIsDrawnBeforeTheFirstLevel() {
		WaveformLevels levels = new WaveformLevels();
		assertEquals(0, levels.size());
		assertEquals(0, levels.heights(20).length);
		assertEquals(0, levels.heights(0).length);
	}

	@Test
	public void theLoudestBarFillsTheHeightAndTheRestFollow() {
		WaveformLevels levels = new WaveformLevels();
		levels.add(20);
		levels.add(40);
		levels.add(10);
		assertArrayEquals(new float[] {0.5f, 1f, 0.25f}, levels.heights(10),
				0.0001f);
	}

	@Test
	public void silenceStaysLowInsteadOfBeingStretched() {
		WaveformLevels levels = new WaveformLevels();
		levels.add(0);
		levels.add(2);
		float[] heights = levels.heights(10);
		assertEquals(WaveformLevels.FLOOR, heights[0], 0.0001f);
		assertEquals(2f / WaveformLevels.QUIET_PEAK, heights[1], 0.0001f);
	}

	@Test
	public void onlyTheNewestLevelsAreShownWhenSpaceRunsOut() {
		WaveformLevels levels = new WaveformLevels();
		for (int i = 1; i <= 10; i++) levels.add(i * 10);
		assertArrayEquals(new float[] {0.8f, 0.9f, 1f}, levels.heights(3),
				0.0001f);
	}

	@Test
	public void theBufferKeepsOnlyItsCapacityAndWrapsInOrder() {
		WaveformLevels levels = new WaveformLevels();
		int total = WaveformLevels.CAPACITY + 5;
		for (int i = 0; i < total; i++) levels.add(i % 2 == 0 ? 50 : 100);
		assertEquals(WaveformLevels.CAPACITY, levels.size());
		float[] heights = levels.heights(4);
		float last = (total - 1) % 2 == 0 ? 0.5f : 1f;
		assertEquals(last, heights[3], 0.0001f);
		assertEquals(1.5f - last, heights[2], 0.0001f);
		assertEquals(WaveformLevels.CAPACITY,
				levels.heights(WaveformLevels.CAPACITY * 2).length);
	}

	@Test
	public void levelsOutsideTheScaleAreClamped() {
		WaveformLevels levels = new WaveformLevels();
		levels.add(-30);
		levels.add(900);
		assertArrayEquals(new float[] {WaveformLevels.FLOOR, 1f},
				levels.heights(2), 0.0001f);
	}

	@Test
	public void clearingForgetsEveryLevel() {
		WaveformLevels levels = new WaveformLevels();
		levels.add(70);
		levels.add(30);
		levels.clear();
		assertEquals(0, levels.size());
		assertEquals(0, levels.heights(5).length);
		levels.add(10);
		assertArrayEquals(new float[] {1f}, levels.heights(5), 0.0001f);
	}

	@Test
	public void theBarCountFollowsTheWidth() {
		assertEquals(0, VoiceWaveformView.barsThatFit(2f, 3f, 2f));
		assertEquals(1, VoiceWaveformView.barsThatFit(3f, 3f, 2f));
		assertEquals(1, VoiceWaveformView.barsThatFit(7f, 3f, 2f));
		assertEquals(2, VoiceWaveformView.barsThatFit(8f, 3f, 2f));
		assertEquals(20, VoiceWaveformView.barsThatFit(100f, 3f, 2f));
		assertEquals(0, VoiceWaveformView.barsThatFit(100f, 0f, 2f));
	}

	@Test
	public void theDisplayLevelGrowsWithTheSoundAndStaysOnTheScale() {
		assertEquals(0, VoiceMessageRecorder.displayLevel(0));
		assertEquals(100, VoiceMessageRecorder.displayLevel(32767));
		assertEquals(100, VoiceMessageRecorder.displayLevel(90000));
		assertEquals(0, VoiceMessageRecorder.displayLevel(-5));
		int quiet = VoiceMessageRecorder.displayLevel(300);
		int speech = VoiceMessageRecorder.displayLevel(3000);
		assertTrue(quiet > 0 && quiet < speech && speech < 100);
	}
}
