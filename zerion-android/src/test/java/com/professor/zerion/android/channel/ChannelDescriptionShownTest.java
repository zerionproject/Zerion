package com.professor.zerion.android.channel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.channel.ChannelConstants;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChannelDescriptionShownTest {

	@Test
	public void controlCharactersAndDirectionControlsAreRemoved() {
		String shown = ChannelNames.about(
				"\u202eNews\u0000 for\u0007 you\u2066");
		assertEquals("News for you", shown);
	}

	@Test
	public void runsOfWhitespaceAndLineBreaksCollapseToOneSpace() {
		assertEquals("Daily news from the town",
				ChannelNames.about("  Daily\n\n\nnews\t\tfrom \u2028the"
						+ "\u00a0\u00a0town \r\n "));
	}

	@Test
	public void anEmptyOrBlankDescriptionShowsNothing() {
		assertEquals("", ChannelNames.about(""));
		assertEquals("", ChannelNames.about(" \n\t\u202e "));
		assertEquals("", ChannelNames.about(null));
	}

	@Test
	public void anOverlongDescriptionIsCutToTheLimit() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < 5000; i++) sb.append('a');
		String shown = ChannelNames.about(sb.toString());
		assertEquals(ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS + 1,
				shown.length());
		assertTrue(shown.endsWith("\u2026"));
	}

	@Test
	public void aDescriptionAtTheLimitIsKeptWhole() {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS;
				i++) {
			sb.append('b');
		}
		assertEquals(sb.toString(), ChannelNames.about(sb.toString()));
	}

	@Test
	public void theSettingsScreenShowsTheCleanedDescription()
			throws Exception {
		String src = new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/channel/"
						+ "ChannelSettingsActivity.java")),
				StandardCharsets.UTF_8);
		assertTrue(src.contains(
				"ChannelNames.about(state.getDescription())"));
		assertFalse(src.contains("state.getDescription().trim()"));
	}
}
