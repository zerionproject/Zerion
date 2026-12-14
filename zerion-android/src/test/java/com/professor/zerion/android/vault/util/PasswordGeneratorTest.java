package com.professor.zerion.android.vault.util;

import org.junit.Test;

import java.security.SecureRandom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class PasswordGeneratorTest {

	private static final int ROUNDS = 400;
	private final SecureRandom random = new SecureRandom();

	private static boolean hasAny(char[] password, String set) {
		for (char c : password) {
			if (set.indexOf(c) >= 0) return true;
		}
		return false;
	}

	private static boolean hasLetter(char[] password) {
		return hasAny(password, PasswordGenerator.UPPERCASE)
				|| hasAny(password, PasswordGenerator.LOWERCASE);
	}

	@Test
	public void theDefaultLengthIsTwentyCharacters() {
		assertEquals(20, PasswordGenerator.DEFAULT_LENGTH);
		assertEquals(20, PasswordGenerator.generate(random,
				PasswordGenerator.DEFAULT_LENGTH, true, true, true).length);
	}

	@Test
	public void thePasswordHasTheLengthThatWasAsked() {
		for (int length = PasswordGenerator.MIN_LENGTH;
				length <= PasswordGenerator.MAX_LENGTH; length++) {
			assertEquals(length, PasswordGenerator.generate(random, length,
					true, true, true).length);
			assertEquals(length, PasswordGenerator.generate(random, length,
					false, true, false).length);
		}
	}

	@Test
	public void aLengthOutsideTheRangeIsBroughtInside() {
		assertEquals(PasswordGenerator.MIN_LENGTH, PasswordGenerator.generate(
				random, 1, true, true, true).length);
		assertEquals(PasswordGenerator.MIN_LENGTH, PasswordGenerator.generate(
				random, -5, true, false, false).length);
		assertEquals(PasswordGenerator.MAX_LENGTH, PasswordGenerator.generate(
				random, 4000, true, true, true).length);
	}

	@Test
	public void everyChosenClassIsAlwaysPresent() {
		for (int i = 0; i < ROUNDS; i++) {
			char[] p = PasswordGenerator.generate(random,
					PasswordGenerator.MIN_LENGTH, true, true, true);
			assertTrue(hasAny(p, PasswordGenerator.UPPERCASE));
			assertTrue(hasAny(p, PasswordGenerator.LOWERCASE));
			assertTrue(hasAny(p, PasswordGenerator.DIGITS));
			assertTrue(hasAny(p, PasswordGenerator.SYMBOLS));
		}
	}

	@Test
	public void lettersAloneGiveBothCasesAndNothingElse() {
		for (int i = 0; i < ROUNDS; i++) {
			char[] p = PasswordGenerator.generate(random, 12, true, false,
					false);
			assertTrue(hasAny(p, PasswordGenerator.UPPERCASE));
			assertTrue(hasAny(p, PasswordGenerator.LOWERCASE));
			assertFalse(hasAny(p, PasswordGenerator.DIGITS));
			assertFalse(hasAny(p, PasswordGenerator.SYMBOLS));
		}
	}

	@Test
	public void aClassThatWasSwitchedOffNeverAppears() {
		for (int i = 0; i < ROUNDS; i++) {
			char[] noSymbols = PasswordGenerator.generate(random, 32, true,
					true, false);
			assertFalse(hasAny(noSymbols, PasswordGenerator.SYMBOLS));
			assertTrue(hasLetter(noSymbols));
			assertTrue(hasAny(noSymbols, PasswordGenerator.DIGITS));

			char[] noNumbers = PasswordGenerator.generate(random, 32, true,
					false, true);
			assertFalse(hasAny(noNumbers, PasswordGenerator.DIGITS));
			assertTrue(hasAny(noNumbers, PasswordGenerator.SYMBOLS));

			char[] noLetters = PasswordGenerator.generate(random, 32, false,
					true, true);
			assertFalse(hasLetter(noLetters));
			assertTrue(hasAny(noLetters, PasswordGenerator.DIGITS));
			assertTrue(hasAny(noLetters, PasswordGenerator.SYMBOLS));

			char[] onlyNumbers = PasswordGenerator.generate(random, 32, false,
					true, false);
			assertFalse(hasLetter(onlyNumbers));
			assertFalse(hasAny(onlyNumbers, PasswordGenerator.SYMBOLS));

			char[] onlySymbols = PasswordGenerator.generate(random, 32, false,
					false, true);
			assertFalse(hasLetter(onlySymbols));
			assertFalse(hasAny(onlySymbols, PasswordGenerator.DIGITS));
		}
	}

	@Test
	public void everyCharacterComesFromTheKnownSets() {
		String known = PasswordGenerator.UPPERCASE
				+ PasswordGenerator.LOWERCASE + PasswordGenerator.DIGITS
				+ PasswordGenerator.SYMBOLS;
		for (int i = 0; i < ROUNDS; i++) {
			for (char c : PasswordGenerator.generate(random, 64, true, true,
					true)) {
				assertTrue(known.indexOf(c) >= 0);
			}
		}
	}

	@Test
	public void twoPasswordsInARowDiffer() {
		String first = new String(PasswordGenerator.generate(random, 20,
				true, true, true));
		String second = new String(PasswordGenerator.generate(random, 20,
				true, true, true));
		assertNotEquals(first, second);
	}

	@Test
	public void noClassAtAllIsRefused() {
		try {
			PasswordGenerator.generate(random, 20, false, false, false);
			fail();
		} catch (IllegalArgumentException expected) {
			assertEquals(IllegalArgumentException.class, expected.getClass());
		}
	}

	@Test
	public void theCharacterSetsAreTheOnesTheVaultAlwaysUsed() {
		assertEquals(26, PasswordGenerator.UPPERCASE.length());
		assertEquals(26, PasswordGenerator.LOWERCASE.length());
		assertEquals(10, PasswordGenerator.DIGITS.length());
		assertEquals("!@#$%^&*()-_=+[]{}|;:,.<>?", PasswordGenerator.SYMBOLS);
	}
}
