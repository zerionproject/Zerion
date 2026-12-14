package com.professor.zerion.android.conversation;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class IntroductionInitialTest {

	@Test
	public void theAvatarLetterIsTheFirstLetterOfTheName() {
		assertEquals("J", ConversationRequestItem.initialOf("juno"));
		assertEquals("M", ConversationRequestItem.initialOf("  Mira K"));
	}

	@Test
	public void aNameWithNoLettersGetsAQuestionMark() {
		assertEquals("?", ConversationRequestItem.initialOf(null));
		assertEquals("?", ConversationRequestItem.initialOf(""));
		assertEquals("?", ConversationRequestItem.initialOf("   "));
	}

	@Test
	public void aLetterOutsideTheBasicPlaneStaysWhole() {
		String name = new String(Character.toChars(0x1D4D0)) + "da";
		assertEquals(new String(Character.toChars(0x1D4D0)),
				ConversationRequestItem.initialOf(name));
	}
}
