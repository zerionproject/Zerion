package com.professor.zerion.android.settings;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PasswordFingerprintTest {

	@Test
	public void theSamePasswordDoesNotDiffer() throws Exception {
		PasswordFingerprint mark =
				PasswordFingerprint.of("account pass 7#Qx".toCharArray());
		assertFalse(mark.differsFrom("account pass 7#Qx".toCharArray()));
		assertTrue(mark.differsFrom("account pass 7#Qy".toCharArray()));
	}

	@Test
	public void twoWaysOfTypingTheSameTextDoNotDiffer() throws Exception {
		PasswordFingerprint mark =
				PasswordFingerprint.of("p\u00e4ssword 9(Lk".toCharArray());
		assertFalse(mark.differsFrom("pa\u0308ssword 9(Lk".toCharArray()));
	}

	@Test
	public void twoMarksOfOnePasswordShareNothing() throws Exception {
		PasswordFingerprint a = PasswordFingerprint.of("same".toCharArray());
		PasswordFingerprint b = PasswordFingerprint.of("same".toCharArray());
		a.clear();
		assertFalse(b.differsFrom("same".toCharArray()));
		assertTrue(b.differsFrom("other".toCharArray()));
	}

	@Test
	public void aClearedMarkNeverSaysAPasswordIsDifferent() throws Exception {
		PasswordFingerprint mark =
				PasswordFingerprint.of("account pass".toCharArray());
		assertFalse(mark.isCleared());
		mark.clear();
		assertTrue(mark.isCleared());
		assertFalse(mark.differsFrom("something else".toCharArray()));
	}
}
