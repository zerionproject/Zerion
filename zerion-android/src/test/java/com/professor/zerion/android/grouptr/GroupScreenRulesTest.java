package com.professor.zerion.android.grouptr;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GroupScreenRulesTest {

	@Test
	public void theAvatarLetterComesFromTheNameYouKnowFirst() {
		assertEquals("K", GroupTrSenderLabel.initial("kestrel", "wren"));
		assertEquals("W", GroupTrSenderLabel.initial(null, "wren"));
		assertEquals("W", GroupTrSenderLabel.initial("  ", " wren"));
	}

	@Test
	public void aSenderWithoutANameGetsAQuestionMark() {
		assertEquals("?", GroupTrSenderLabel.initial(null, null));
		assertEquals("?", GroupTrSenderLabel.initial("", "   "));
	}

	@Test
	public void theAvatarLetterKeepsAWholeCharacter() {
		String astral = new String(Character.toChars(0x1F600)) + "name";
		assertEquals(new String(Character.toChars(0x1F600)),
				GroupTrSenderLabel.initial(astral, null));
	}

	@Test
	public void everyTimerChipMatchesItsOwnValueOnly() {
		for (int i = 0; i < GroupTimerChips.SECONDS.length; i++) {
			assertEquals(i, GroupTimerChips.presetFor(
					GroupTimerChips.SECONDS[i]));
		}
		assertEquals(0, GroupTimerChips.presetFor(0L));
		assertEquals(-1, GroupTimerChips.presetFor(300L));
		assertEquals(-1, GroupTimerChips.presetFor(3L * 86400L));
	}

	@Test
	public void theTimerChipsOfferTheChoicesOfTheOldPicker() {
		assertEquals(5, GroupTimerChips.SECONDS.length);
		assertEquals(3600L, GroupTimerChips.SECONDS[1]);
		assertEquals(86400L, GroupTimerChips.SECONDS[2]);
		assertEquals(7L * 86400L, GroupTimerChips.SECONDS[3]);
		assertEquals(30L * 86400L, GroupTimerChips.SECONDS[4]);
	}

	@Test
	public void searchFindsAContactByAnyPartOfTheNameInAnyCase() {
		assertTrue(GroupTrInviteMembersActivity.matches("Kestrel", ""));
		assertTrue(GroupTrInviteMembersActivity.matches("Kestrel", "  "));
		assertTrue(GroupTrInviteMembersActivity.matches("Kestrel", "kes"));
		assertTrue(GroupTrInviteMembersActivity.matches("Kestrel", "TREL "));
		assertFalse(GroupTrInviteMembersActivity.matches("Kestrel", "wren"));
	}

	@Test
	public void yourOwnSafetyCodeIsListedOnlyInGroupsWithMemberKeys() {
		assertTrue(GroupSafetyCodes.listed(true, true));
		assertTrue(GroupSafetyCodes.listed(true, false));
		assertTrue(GroupSafetyCodes.listed(false, false));
		assertFalse(GroupSafetyCodes.listed(false, true));
	}
}
