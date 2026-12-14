package com.professor.zerion.android.vault.util;

import com.professor.zerion.android.vault.crypto.ProtectedNoteCodec;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NotePreviewTest {

	private static byte[] bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}

	@Test
	public void aPlainNoteShowsItsFirstWordsOnOneLine() {
		assertEquals("Buy milk and bread",
				NotePreview.of("Shopping", bytes("  Buy milk\n\nand\tbread \n")));
	}

	@Test
	public void aLongNoteIsCut() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < 100; i++) text.append("word ");
		String shown = NotePreview.of("Long", bytes(text.toString()));
		assertTrue(shown.length() <= NotePreview.MAX_CHARS);
		assertTrue(shown.startsWith("word word"));
	}

	@Test
	public void aProtectedNoteNeverShowsAnyOfItsContent() {
		String name = ProtectedNoteCodec.TITLE_PREFIX + "Secret";
		assertTrue(NotePreview.isProtected(name));
		assertEquals("", NotePreview.of(name, bytes("readable text")));
	}

	@Test
	public void sealedLookingContentIsNeverShown() {
		byte[] sealed = new byte[200];
		for (int i = 0; i < sealed.length; i++) sealed[i] = (byte) (0x80 + i);
		assertTrue(ProtectedNoteCodec.couldBeSealed(sealed));
		assertEquals("", NotePreview.of("Plain name", sealed));
	}

	@Test
	public void anEmptyNoteHasNoPreview() {
		assertEquals("", NotePreview.of("Empty", new byte[0]));
		assertEquals("", NotePreview.of("Empty", null));
		assertEquals("", NotePreview.of("   \n "));
	}

	@Test
	public void theTitleIsShownWithoutTheProtectionMark() {
		assertEquals("Secret", NotePreview.title(
				ProtectedNoteCodec.TITLE_PREFIX + "Secret"));
		assertEquals("Plain", NotePreview.title("Plain"));
		assertFalse(NotePreview.isProtected("Plain"));
		assertFalse(NotePreview.isProtected(null));
	}

	@Test
	public void onlyTheStartOfALongNoteIsRead() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < NotePreview.MAX_READ_BYTES; i++) text.append(' ');
		text.append("hidden tail");
		assertEquals("", NotePreview.of("Spaces", bytes(text.toString())));
	}

	@Test
	public void aCharacterCutAtTheReadLimitIsDropped() {
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < NotePreview.MAX_READ_BYTES - 1; i++) {
			text.append(' ');
		}
		text.append("\u00e9x");
		assertEquals("", NotePreview.of("Cut", bytes(text.toString())));
		assertEquals("\u00e9", NotePreview.of("Whole",
				bytes("\u00e9")));
	}
}
