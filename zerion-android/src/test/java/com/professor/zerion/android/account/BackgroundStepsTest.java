package com.professor.zerion.android.account;

import com.professor.zerion.android.account.BackgroundSteps.Page;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BackgroundStepsTest {

	@Test
	public void onlyTheNeededPagesAreShownInOrder() {
		assertEquals(Collections.emptyList(),
				BackgroundSteps.pages(false, false, false, false, false));
		assertEquals(Collections.singletonList(Page.ANDROID),
				BackgroundSteps.pages(true, false, false, false, false));
		assertEquals(Arrays.asList(Page.ANDROID, Page.HUAWEI_PROTECTED,
				Page.HUAWEI_APP_LAUNCH, Page.XIAOMI_RECENT,
				Page.XIAOMI_LOCK),
				BackgroundSteps.pages(true, true, true, true, true));
		assertEquals(Arrays.asList(Page.HUAWEI_APP_LAUNCH, Page.XIAOMI_LOCK),
				BackgroundSteps.pages(false, false, true, false, true));
	}

	@Test
	public void theNoteAboutMoreStepsNeedsAPageAfterThisOne() {
		List<Page> both = BackgroundSteps.pages(true, false, false, false,
				true);
		assertTrue(BackgroundSteps.hasVendorPageAfter(both, 0));
		assertFalse(BackgroundSteps.hasVendorPageAfter(both, 1));
		List<Page> one = BackgroundSteps.pages(true, false, false, false,
				false);
		assertFalse(BackgroundSteps.hasVendorPageAfter(one, 0));
	}

	@Test
	public void numberedHelpTextBecomesOneStepPerLine() {
		assertEquals(Arrays.asList("Open the list", "Swipe down",
				"Tap the padlock"),
				BackgroundSteps.numbered(
						"1. Open the list\n\n2. Swipe down\n\n3. Tap the padlock"));
	}

	@Test
	public void plainHelpTextBecomesOneStepPerSentence() {
		assertEquals(Arrays.asList("Tap the button below.",
				"Tap \"Lock apps\", then set it to \"Locked\"."),
				BackgroundSteps.numbered("Tap the button below. "
						+ "Tap \"Lock apps\", then set it to \"Locked\"."));
	}

	@Test
	public void oneSentenceStaysOneStep() {
		assertEquals(Collections.singletonList("Tap the button below"),
				BackgroundSteps.numbered("Tap the button below"));
		assertEquals(Collections.singletonList(""),
				BackgroundSteps.numbered(""));
	}
}
