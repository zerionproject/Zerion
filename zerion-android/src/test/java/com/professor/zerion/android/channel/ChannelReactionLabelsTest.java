package com.professor.zerion.android.channel;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChannelReactionLabelsTest {

	@Test
	public void anEmojiReactionIsShownAsItIs() {
		assertEquals("\uD83D\uDC4D", ChannelReactionLabels.shown("\uD83D\uDC4D"));
		String family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";
		assertEquals(family, ChannelReactionLabels.shown(family));
	}

	@Test
	public void aReactionLosesHiddenCharacters() {
		assertEquals("o k", ChannelReactionLabels.shown("\u202Eo\nk\u0007"));
		assertEquals("", ChannelReactionLabels.shown("\u200B\u2066"));
		assertEquals("", ChannelReactionLabels.shown(null));
	}

	@Test
	public void aLongTextIsNotShownAsAReaction() {
		assertEquals("", ChannelReactionLabels.shown(
				"Visit my page at example dot org now"));
		assertEquals("sixteen letters!",
				ChannelReactionLabels.shown("sixteen letters!"));
	}

	@Test
	public void aChannelNameIsCappedAndCleaned() {
		android.content.Context ctx = androidx.test.core.app.ApplicationProvider
				.getApplicationContext();
		StringBuilder longName = new StringBuilder();
		for (int i = 0; i < 300; i++) longName.append('n');
		String shown = ChannelNames.shown(ctx, "\u202E" + longName);
		assertEquals(65, shown.length());
		assertEquals("News", ChannelNames.shown(ctx, " \u2066News\u2069 "));
	}
}
