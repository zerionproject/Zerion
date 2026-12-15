package com.professor.zerion.android.util;

import org.briarproject.nullsafety.NotNullByDefault;

import java.text.Normalizer;

import javax.annotation.Nullable;

import static org.zerionproject.app.api.messaging.MessagingConstants.MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;

@NotNullByDefault
public final class SenderText {

	public static final int MAX_NAME_CODE_POINTS = 64;
	public static final int MAX_LINE_CODE_POINTS = 512;
	public static final int MAX_BODY_CHARS =
			MAX_DELIVERABLE_PRIVATE_MESSAGE_TEXT_LENGTH;
	static final int MAX_NAME_MARKS = 4;
	static final int MAX_TEXT_MARKS = 8;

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
		String clean = DisplayNames.clean(s);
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
		return capCodePoints(flat, MAX_NAME_CODE_POINTS);
	}

	public static String isolatedName(@Nullable String s) {
		return DisplayNames.isolate(name(s));
	}

	public static String line(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		String body = body(s);
		StringBuilder out = new StringBuilder(Math.min(body.length(),
				MAX_LINE_CODE_POINTS * 2 + 2));
		int count = 0;
		boolean space = false;
		int i = 0;
		while (i < body.length()) {
			int cp = body.codePointAt(i);
			i += Character.charCount(cp);
			if (cp == '\n' || cp == '\t' || cp == ' ') {
				space = out.length() > 0;
				continue;
			}
			if (space) {
				if (count >= MAX_LINE_CODE_POINTS) {
					return out + ELLIPSIS;
				}
				out.append(' ');
				count++;
				space = false;
			}
			if (count >= MAX_LINE_CODE_POINTS) return out + ELLIPSIS;
			out.appendCodePoint(cp);
			count++;
		}
		return out.toString();
	}

	public static String body(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		String capped = s.length() > MAX_BODY_CHARS
				? cutChars(s, MAX_BODY_CHARS) + ELLIPSIS : s;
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
			return visible(prev) && visible(next);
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
		return isPrependedMark(cp);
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

	private static String capCodePoints(String s, int max) {
		if (s.codePointCount(0, s.length()) <= max) return s;
		return s.substring(0, s.offsetByCodePoints(0, max)) + ELLIPSIS;
	}

	private static String cutChars(String s, int max) {
		int end = max;
		if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
		return s.substring(0, end);
	}
}
