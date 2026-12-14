package com.professor.zerion.android.vault.util;

import com.professor.zerion.android.vault.crypto.ProtectedNoteCodec;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.annotation.Nullable;

public final class NotePreview {

	public static final int MAX_CHARS = 120;
	static final int MAX_READ_BYTES = 2048;

	private NotePreview() {
	}

	public static boolean isProtected(@Nullable String name) {
		return name != null && name.startsWith(ProtectedNoteCodec.TITLE_PREFIX);
	}

	public static String title(@Nullable String name) {
		return name == null ? "" : ProtectedNoteCodec.plainTitle(name);
	}

	public static String of(@Nullable String name, @Nullable byte[] stored) {
		if (stored == null || stored.length == 0 || isProtected(name)) {
			return "";
		}
		if (ProtectedNoteCodec.couldBeSealed(stored)) return "";
		int length = Math.min(stored.length, MAX_READ_BYTES);
		CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.IGNORE)
				.onUnmappableCharacter(CodingErrorAction.IGNORE);
		char[] chars = new char[length];
		CharBuffer decoded = CharBuffer.wrap(chars);
		try {
			decoder.decode(ByteBuffer.wrap(stored, 0, length), decoded, true);
			return collapse(chars, decoded.position());
		} finally {
			Arrays.fill(chars, '\0');
		}
	}

	public static String of(@Nullable String text) {
		if (text == null) return "";
		return collapse(text.toCharArray(), text.length());
	}

	private static String collapse(char[] text, int length) {
		StringBuilder out = new StringBuilder();
		boolean gap = false;
		for (int i = 0; i < length && out.length() < MAX_CHARS; i++) {
			char c = text[i];
			if (Character.isWhitespace(c)) {
				gap = out.length() > 0;
				continue;
			}
			if (gap) {
				out.append(' ');
				gap = false;
				if (out.length() >= MAX_CHARS) break;
			}
			out.append(c);
		}
		return out.toString();
	}
}
