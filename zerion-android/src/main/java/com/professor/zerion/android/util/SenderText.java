package com.professor.zerion.android.util;

import android.icu.text.BreakIterator;

import org.briarproject.nullsafety.NotNullByDefault;

import java.text.Normalizer;

import javax.annotation.Nullable;

import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;

@NotNullByDefault
public final class SenderText {

	public static final int MAX_NAME_CODE_POINTS = 64;
	public static final int MAX_LINE_CODE_POINTS = 512;
	public static final int MAX_REACTION_CODE_POINTS = 16;
	public static final int MAX_BODY_CHARS =
			MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;
	static final int MAX_NAME_MARKS = 8;
	static final int MAX_TEXT_MARKS = 12;
	private static final int BOUNDARY_CONTEXT = 256;

	private static final String ELLIPSIS = "\u2026";
	private static final int JOINER = 0x200D;
	private static final int NON_JOINER = 0x200C;
	private static final int ZERO_WIDTH_SPACE = 0x200B;
	private static final int MONGOLIAN_VOWEL_SEPARATOR = 0x180E;
	private static final int BLACK_FLAG = 0x1F3F4;

	private SenderText() {
	}

	public static String name(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		boolean cut = s.length() > precut(MAX_NAME_CODE_POINTS);
		String clean = DisplayNames.clean(
				cut ? cutChars(s, precut(MAX_NAME_CODE_POINTS)) : s);
		StringBuilder out = new StringBuilder(clean.length());
		boolean space = false;
		int i = 0;
		while (i < clean.length()) {
			int cp = clean.codePointAt(i);
			i += Character.charCount(cp);
			if (isFiller(cp)) continue;
			if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
				space = out.length() > 0;
				continue;
			}
			if (space) out.append(' ');
			space = false;
			out.appendCodePoint(cp);
		}
		String flat = limitMarks(nfc(out.toString()), MAX_NAME_MARKS);
		return cutGraphemes(flat, MAX_NAME_CODE_POINTS, cut);
	}

	public static String isolatedName(@Nullable String s) {
		return DisplayNames.isolate(name(s));
	}

	public static String line(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		boolean cut = s.length() > precut(MAX_LINE_CODE_POINTS);
		String body = body(cut ? cutChars(s, precut(MAX_LINE_CODE_POINTS))
				: s);
		StringBuilder out = new StringBuilder(body.length());
		boolean space = false;
		int i = 0;
		while (i < body.length()) {
			int cp = body.codePointAt(i);
			i += Character.charCount(cp);
			if (cp == '\n' || cp == '\t' || cp == ' ') {
				space = out.length() > 0;
				continue;
			}
			if (space) out.append(' ');
			space = false;
			out.appendCodePoint(cp);
		}
		return cutGraphemes(out.toString(), MAX_LINE_CODE_POINTS, cut);
	}

	public static String reaction(@Nullable String s) {
		if (s == null || s.length() > precut(MAX_REACTION_CODE_POINTS)) {
			return "";
		}
		String line = line(s);
		if (line.codePointCount(0, line.length()) > MAX_REACTION_CODE_POINTS) {
			return "";
		}
		return line;
	}

	public static String cutGraphemes(String s, int maxCodePoints) {
		return cutGraphemes(s, maxCodePoints, false);
	}

	public static String body(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		String capped = s.length() > MAX_BODY_CHARS
				? s.substring(0, boundaryAtOrBefore(s, MAX_BODY_CHARS))
						+ ELLIPSIS : s;
		if (!needsWork(capped)) return nfc(capped);
		StringBuilder out = new StringBuilder(capped.length());
		int i = 0;
		int prev = -1;
		while (i < capped.length()) {
			int cp = capped.codePointAt(i);
			i += Character.charCount(cp);
			int next = i < capped.length() ? capped.codePointAt(i) : -1;
			if (cp == '\r') {
				if (next != '\n') out.append('\n');
			} else if (cp == '\n' || cp == '\t') {
				out.appendCodePoint(cp);
			} else if (cp == 0x2028 || cp == 0x2029 || cp == 0x0085) {
				out.append('\n');
			} else if (keepInBody(cp, prev, next, out)) {
				out.appendCodePoint(cp);
			} else {
				continue;
			}
			prev = cp;
		}
		return limitMarks(nfc(out.toString()), MAX_TEXT_MARKS);
	}

	static boolean isDirectionControl(int cp) {
		return (cp >= 0x202A && cp <= 0x202E) || (cp >= 0x2066 && cp <= 0x2069);
	}

	private static boolean needsWork(String s) {
		int marks = 0;
		int i = 0;
		while (i < s.length()) {
			int cp = s.codePointAt(i);
			i += Character.charCount(cp);
			int type = Character.getType(cp);
			if (type == Character.NON_SPACING_MARK
					|| type == Character.ENCLOSING_MARK) {
				if (++marks > MAX_TEXT_MARKS) return true;
				continue;
			}
			marks = 0;
			if (cp == '\n' || cp == '\t') continue;
			if (type == Character.CONTROL || type == Character.FORMAT
					|| type == Character.SURROGATE
					|| type == Character.LINE_SEPARATOR
					|| type == Character.PARAGRAPH_SEPARATOR
					|| cp == 0x0085) {
				return true;
			}
			if (type == Character.PRIVATE_USE && cp > 0xFFFF) return true;
		}
		return false;
	}

	private static boolean keepInBody(int cp, int prev, int next,
			StringBuilder out) {
		int type = Character.getType(cp);
		switch (type) {
			case Character.CONTROL:
			case Character.SURROGATE:
			case Character.LINE_SEPARATOR:
			case Character.PARAGRAPH_SEPARATOR:
				return false;
			case Character.PRIVATE_USE:
				return cp <= 0xFFFF;
			case Character.FORMAT:
				return keepFormat(cp, prev, next, out);
			default:
				return true;
		}
	}

	private static boolean keepFormat(int cp, int prev, int next,
			StringBuilder out) {
		if (isDirectionControl(cp)) return false;
		if (cp == 0x200E || cp == 0x200F || cp == 0x061C) return true;
		if (cp == JOINER || cp == NON_JOINER) {
			return (visible(prev) && visible(next)) || joinsArabic(prev)
					|| joinsArabic(next);
		}
		if (cp == ZERO_WIDTH_SPACE) {
			return breaksWithoutSpaces(prev) && breaksWithoutSpaces(next);
		}
		if (cp == MONGOLIAN_VOWEL_SEPARATOR) {
			return isScript(prev, Character.UnicodeScript.MONGOLIAN)
					&& isScript(next, Character.UnicodeScript.MONGOLIAN);
		}
		if (cp >= 0xE0020 && cp <= 0xE007F) {
			if (out.length() == 0) return false;
			int last = Character.codePointBefore(out, out.length());
			return last == BLACK_FLAG || (last >= 0xE0020 && last <= 0xE007F);
		}
		return isPrependedMark(cp) || isScriptFormat(cp);
	}

	private static boolean isScriptFormat(int cp) {
		return (cp >= 0x13430 && cp <= 0x1345F)
				|| (cp >= 0x1BCA0 && cp <= 0x1BCA3);
	}

	private static boolean joinsArabic(int cp) {
		return isScript(cp, Character.UnicodeScript.ARABIC)
				|| isScript(cp, Character.UnicodeScript.SYRIAC)
				|| isScript(cp, Character.UnicodeScript.NKO)
				|| isScript(cp, Character.UnicodeScript.MANDAIC);
	}

	private static boolean isPrependedMark(int cp) {
		return (cp >= 0x0600 && cp <= 0x0605) || cp == 0x06DD || cp == 0x070F
				|| cp == 0x0890 || cp == 0x0891 || cp == 0x08E2
				|| cp == 0x110BD || cp == 0x110CD;
	}

	private static boolean visible(int cp) {
		if (cp < 0) return false;
		if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
			return false;
		}
		int type = Character.getType(cp);
		return type != Character.CONTROL && type != Character.FORMAT
				&& type != Character.SURROGATE
				&& type != Character.LINE_SEPARATOR
				&& type != Character.PARAGRAPH_SEPARATOR;
	}

	private static boolean breaksWithoutSpaces(int cp) {
		return isScript(cp, Character.UnicodeScript.THAI)
				|| isScript(cp, Character.UnicodeScript.LAO)
				|| isScript(cp, Character.UnicodeScript.KHMER)
				|| isScript(cp, Character.UnicodeScript.MYANMAR)
				|| isScript(cp, Character.UnicodeScript.TIBETAN);
	}

	private static boolean isScript(int cp, Character.UnicodeScript script) {
		if (cp < 0 || !Character.isValidCodePoint(cp)) return false;
		return Character.UnicodeScript.of(cp) == script;
	}

	private static boolean isFiller(int cp) {
		return cp == 0x115F || cp == 0x1160 || cp == 0x3164 || cp == 0xFFA0;
	}

	private static String nfc(String s) {
		if (Normalizer.isNormalized(s, Normalizer.Form.NFC)) return s;
		return Normalizer.normalize(s, Normalizer.Form.NFC);
	}

	static String limitMarks(String s, int max) {
		StringBuilder out = null;
		int run = 0;
		int i = 0;
		while (i < s.length()) {
			int cp = s.codePointAt(i);
			int start = i;
			i += Character.charCount(cp);
			int type = Character.getType(cp);
			boolean mark = type == Character.NON_SPACING_MARK
					|| type == Character.ENCLOSING_MARK;
			run = mark ? run + 1 : 0;
			if (mark && run > max) {
				if (out == null) {
					out = new StringBuilder(s.length());
					out.append(s, 0, start);
				}
				continue;
			}
			if (out != null) out.appendCodePoint(cp);
		}
		return out == null ? s : out.toString();
	}

	private static int precut(int maxCodePoints) {
		return maxCodePoints * 8 + 64;
	}

	private static String cutGraphemes(String s, int maxCodePoints,
			boolean alreadyCut) {
		if (s.codePointCount(0, s.length()) <= maxCodePoints) {
			return alreadyCut ? s + ELLIPSIS : s;
		}
		int end = boundaryAtOrBefore(s, s.offsetByCodePoints(0, maxCodePoints));
		return s.substring(0, end) + ELLIPSIS;
	}

	public static int boundaryAtOrBefore(String s, int index) {
		if (index >= s.length()) return s.length();
		if (index <= 0) return 0;
		int from = Math.max(0, index - BOUNDARY_CONTEXT);
		if (from > 0 && Character.isLowSurrogate(s.charAt(from))) from--;
		int to = Math.min(s.length(), index + BOUNDARY_CONTEXT);
		BreakIterator it = BreakIterator.getCharacterInstance();
		it.setText(s.substring(from, to));
		int local = index - from;
		int b = it.isBoundary(local) ? local : it.preceding(local);
		if (b == BreakIterator.DONE || b + from <= 0) {
			int end = index;
			if (Character.isLowSurrogate(s.charAt(end))) end--;
			return end;
		}
		return b + from;
	}

	private static String cutChars(String s, int max) {
		int end = max;
		if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
		return s.substring(0, end);
	}
}
