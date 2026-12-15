package com.professor.zerion.android.util;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SenderTextTest {

	private static final String RLO = "\u202E";
	private static final String LRI = "\u2066";
	private static final String PDI = "\u2069";
	private static final String ZWSP = "\u200B";
	private static final String ACUTE = "\u0301";

	private static String repeat(String s, int n) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < n; i++) sb.append(s);
		return sb.toString();
	}

	@Test
	public void aNameLosesControlsAndHiddenCharacters() {
		assertEquals("Bobexe.txt", SenderText.name("Bob" + RLO + "exe.txt"));
		assertEquals("Alice", SenderText.name(LRI + "Alice" + PDI));
		assertEquals("Ann", SenderText.name("A\u0000n\u200Bn\uFEFF"));
		assertEquals("", SenderText.name(null));
		assertEquals("", SenderText.name("\u3164\u115F\u200B"));
	}

	@Test
	public void aNameKeepsOneSpaceBetweenWords() {
		assertEquals("Ann Lee", SenderText.name("  Ann \t\u00A0  Lee \u3000"));
		assertEquals("AnnLee", SenderText.name("Ann\u2028Lee"));
	}

	@Test
	public void aNameIsCutAtTheLimit() {
		String shown = SenderText.name(repeat("a", 500));
		assertEquals(SenderText.MAX_NAME_CODE_POINTS + 1,
				shown.codePointCount(0, shown.length()));
		assertTrue(shown.endsWith("\u2026"));
		String emoji = repeat("\uD83D\uDE00", 70);
		String cut = SenderText.name(emoji);
		String kept = cut.substring(0, cut.length() - 1);
		assertFalse(Character.isHighSurrogate(kept.charAt(kept.length() - 1)));
		assertEquals(SenderText.MAX_NAME_CODE_POINTS + 1,
				cut.codePointCount(0, cut.length()));
	}

	@Test
	public void stackedMarksAreLimited() {
		String zalgo = "q" + repeat(ACUTE, 40) + "b";
		assertEquals("q" + repeat(ACUTE, SenderText.MAX_NAME_MARKS) + "b",
				SenderText.name(zalgo));
		assertEquals("q" + repeat(ACUTE, SenderText.MAX_TEXT_MARKS) + "b",
				SenderText.body(zalgo));
	}

	@Test
	public void textIsPutIntoComposedForm() {
		assertEquals("\u00E9", SenderText.name("e" + ACUTE));
		assertEquals("caf\u00E9", SenderText.body("cafe" + ACUTE));
	}

	@Test
	public void ordinaryWritingIsUnchanged() {
		String family = "\uD83D\uDC68\u200D\uD83D\uDC69\u200D\uD83D\uDC67";
		String persian = "\u0645\u06CC\u200C\u062E\u0648\u0627\u0647\u0645";
		String hebrew = "\u05E9\u05DC\u05D5\u05DD";
		String scotland = "\uD83C\uDFF4\uDB40\uDC67\uDB40\uDC62"
				+ "\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F";
		String keycap = "1\uFE0F\u20E3";
		String text = "Hi " + family + "\n" + persian + "\t" + hebrew + " "
				+ scotland + keycap;
		assertEquals(text, SenderText.body(text));
		assertEquals(family, SenderText.name(family));
		assertEquals(persian, SenderText.name(persian));
	}

	@Test
	public void bodyTextLosesDirectionOverridesButKeepsMarks() {
		assertEquals("see gpj.exe", SenderText.body("see " + RLO + "gpj.exe"));
		assertEquals("a b", SenderText.body(LRI + "a" + PDI + " b"));
		String marks = "abc\u200F\u05D0\u200E\u061C";
		assertEquals(marks, SenderText.body(marks));
	}

	@Test
	public void bodyTextKeepsLineBreaksAndDropsOtherControls() {
		assertEquals("one\ntwo\nthree\nfour\nfive",
				SenderText.body("one\r\ntwo\rthree\u2028four\u0085five"));
		assertEquals("ab", SenderText.body("a\u0007\u001B\u007Fb"));
		assertEquals("ab", SenderText.body("a\u2060\uFEFF\u00ADb"));
	}

	@Test
	public void zeroWidthCharactersStayOnlyWhereTheScriptNeedsThem() {
		String thai = "\u0E2A\u0E27\u0E31\u0E2A" + ZWSP + "\u0E14\u0E35";
		assertEquals(thai, SenderText.body(thai));
		assertEquals("paypal", SenderText.body("pay" + ZWSP + "pal"));
		assertEquals("ab", SenderText.body("\u200Dab\u200D"));
		String mongolian = "\u1828\u180E\u1820";
		assertEquals(mongolian, SenderText.body(mongolian));
		assertEquals("ab", SenderText.body("a\uDB40\uDC67b"));
	}

	@Test
	public void numberSignsWrittenBeforeDigitsStay() {
		String sign = "\u0600\u0661\u0662";
		assertEquals(sign, SenderText.body(sign));
	}

	@Test
	public void brokenSurrogatesAndFarPrivateCharactersGo() {
		assertEquals("ab", SenderText.body("a\uD800b\uDB80\uDC00"));
		assertEquals("a\uE000b", SenderText.body("a\uE000b"));
	}

	@Test
	public void aLineIsFlatAndShort() {
		assertEquals("one two three",
				SenderText.line("  one\n\n two\t" + RLO + "three  "));
		String shown = SenderText.line(repeat("x", 2000));
		assertEquals(SenderText.MAX_LINE_CODE_POINTS + 1, shown.length());
		assertTrue(shown.endsWith("\u2026"));
		assertEquals("", SenderText.line(null));
		assertEquals("", SenderText.line("\n\u202E\n"));
	}

	@Test
	public void veryLongBodyTextIsCut() {
		String huge = repeat("a", SenderText.MAX_BODY_CHARS + 10);
		String shown = SenderText.body(huge);
		assertEquals(SenderText.MAX_BODY_CHARS + 1, shown.length());
		assertTrue(shown.endsWith("\u2026"));
		String fits = repeat("b", 1000);
		assertEquals(fits, SenderText.body(fits));
	}

	private static String cps(int... cps) {
		return new String(cps, 0, cps.length);
	}

	@Test
	public void aCutNeverSplitsWhatIsShownAsOneCharacter() {
		String ellipsis = cps(0x2026);
		String before = repeat("a", SenderText.MAX_NAME_CODE_POINTS - 1);
		String family = cps(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467);
		String flag = cps(0x1F1F3, 0x1F1F1);
		String accented = "q" + cps(0x0301);
		for (String tail : new String[] {family, flag, accented}) {
			assertEquals(before + ellipsis, SenderText.name(before + tail));
		}
		String lineBefore = repeat("b", SenderText.MAX_LINE_CODE_POINTS - 1);
		assertEquals(lineBefore + ellipsis,
				SenderText.line(lineBefore + family + " more"));
		String bodyBefore = repeat("c", SenderText.MAX_BODY_CHARS - 1);
		assertEquals(bodyBefore + ellipsis,
				SenderText.body(bodyBefore + family));
	}

	@Test
	public void veryLongInputIsCutBeforeItIsCleaned() {
		String name = SenderText.name(repeat("n", 200_000));
		assertEquals(SenderText.MAX_NAME_CODE_POINTS + 1, name.length());
		String line = SenderText.line(repeat("l ", 200_000));
		assertTrue(line.codePointCount(0, line.length())
				<= SenderText.MAX_LINE_CODE_POINTS + 1);
		assertTrue(line.endsWith(cps(0x2026)));
		String flood = SenderText.line(repeat(cps(0x200B), 200_000) + "x");
		assertTrue(flood.length() <= 2);
	}

	@Test
	public void joinersNextToArabicLettersStay() {
		String wordEnd = cps(0x0644, 0x200D) + " " + cps(0x0645);
		assertEquals(wordEnd, SenderText.body(wordEnd));
		String nonJoiner = cps(0x0645, 0x06CC, 0x200C);
		assertEquals(nonJoiner, SenderText.body(nonJoiner));
		String syriac = cps(0x0710, 0x200D);
		assertEquals(syriac, SenderText.body(syriac));
		assertEquals("ab", SenderText.body("ab" + cps(0x200D)));
	}

	@Test
	public void hieroglyphFormatControlsStay() {
		String joined = cps(0x13000, 0x13430, 0x13001);
		assertEquals(joined, SenderText.body(joined));
		String shorthand = cps(0x1BC00, 0x1BCA0, 0x1BC01);
		assertEquals(shorthand, SenderText.body(shorthand));
	}

	@Test
	public void namesKeepTallStacksUpToTheLimit() {
		String stack = "q" + repeat(cps(0x0301), SenderText.MAX_NAME_MARKS);
		assertEquals(stack, SenderText.name(stack));
		assertTrue(SenderText.MAX_NAME_MARKS >= 8);
	}

	@Test
	public void reactionsAreShortCleanLines() {
		String thumb = cps(0x1F44D);
		assertEquals(thumb, SenderText.reaction(thumb));
		assertEquals(thumb, SenderText.reaction(RLO + thumb));
		assertEquals("", SenderText.reaction(repeat("x", 40)));
		assertEquals("", SenderText.reaction(repeat(thumb, 10_000)));
		assertEquals("", SenderText.reaction(null));
	}

	@Test
	public void anIsolatedNameHasNoHiddenCharactersInside() {
		String isolated = SenderText.isolatedName(RLO + "Eve");
		assertEquals("Eve", DisplayNames.clean(isolated));
		assertTrue(SenderText.isDirectionControl(0x202E));
		assertFalse(SenderText.isDirectionControl(0x200F));
	}
}
