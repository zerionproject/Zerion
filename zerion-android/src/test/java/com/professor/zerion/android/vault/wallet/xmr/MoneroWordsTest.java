package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MoneroWordsTest {

	private static final String LIST_SHA256 =
			"eaa6bce7dd92f4d6dd74f224264e0ef4ad21095d68ec77616b26ceb599baf4f7";

	@Test
	public void theListHasTheExpectedSizeAndHash() throws Exception {
		assertEquals(1626, MoneroWords.count());
		assertEquals(MoneroWords.COUNT, MoneroWords.count());
		StringBuilder lines = new StringBuilder();
		for (int i = 0; i < MoneroWords.count(); i++) {
			lines.append(MoneroWords.word(i)).append('\n');
		}
		byte[] hash = MessageDigest.getInstance("SHA-256").digest(
				lines.toString().getBytes(StandardCharsets.UTF_8));
		assertEquals(LIST_SHA256, MoneroReference.hex(hash));
	}

	@Test
	public void everyWordIsLowercaseAndTheThreeLetterStartsAreUnique() {
		Set<String> starts = new HashSet<>();
		String before = "";
		for (int i = 0; i < MoneroWords.count(); i++) {
			String w = MoneroWords.word(i);
			assertTrue(w, w.matches("[a-z]{4,12}"));
			assertTrue(w, starts.add(w.substring(0, 3)));
			assertTrue(w, before.compareTo(w) < 0);
			before = w;
		}
		assertEquals(1626, starts.size());
	}

	@Test
	public void aWordIsFoundByItsFirstThreeLetters() {
		for (int i = 0; i < MoneroWords.count(); i++) {
			char[] w = MoneroWords.word(i).toCharArray();
			assertEquals(i, MoneroWords.indexOfPrefix(w, 0, w.length));
			assertEquals(i, MoneroWords.indexOfPrefix(w, 0, 3));
		}
		assertEquals(-1, MoneroWords.indexOfPrefix("ab".toCharArray(), 0, 2));
		assertEquals(-1, MoneroWords.indexOfPrefix("qqqq".toCharArray(), 0,
				4));
		assertEquals(-1, MoneroWords.indexOfPrefix("Abbey".toCharArray(), 0,
				5));
	}
}
