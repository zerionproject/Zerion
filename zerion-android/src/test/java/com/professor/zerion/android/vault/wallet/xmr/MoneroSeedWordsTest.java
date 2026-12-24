package com.professor.zerion.android.vault.wallet.xmr;

import org.junit.Test;

import java.util.Arrays;
import java.util.Random;
import java.util.zip.CRC32;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class MoneroSeedWordsTest {

	private static byte[] key(long seed) {
		byte[] k = new byte[32];
		new Random(seed).nextBytes(k);
		return k;
	}

	private static String phraseOf(int[] index) {
		StringBuilder sb = new StringBuilder();
		for (int i : index) {
			if (sb.length() > 0) sb.append(' ');
			sb.append(MoneroWords.word(i));
		}
		return sb.toString();
	}

	@Test
	public void aKeyBecomesTwentyFiveWordsAndComesBack() {
		for (long seed = 1; seed <= 200; seed++) {
			byte[] k = key(seed);
			int[] index = MoneroSeedWords.encode(k);
			assertEquals(25, index.length);
			String phrase = phraseOf(index);
			assertEquals("the second encoder agrees",
					MoneroReference.phrase(k), phrase);
			assertArrayEquals(k,
					MoneroSeedWords.decode(phrase.toCharArray()));
		}
	}

	@Test
	public void theExtremeKeysComeBackToo() {
		byte[] zero = new byte[32];
		byte[] ones = new byte[32];
		Arrays.fill(ones, (byte) 0xFF);
		for (byte[] k : new byte[][] {zero, ones}) {
			String phrase = phraseOf(MoneroSeedWords.encode(k));
			assertArrayEquals(k,
					MoneroSeedWords.decode(phrase.toCharArray()));
		}
		StringBuilder abbey = new StringBuilder();
		for (int i = 0; i < 25; i++) abbey.append("abbey ");
		assertArrayEquals(zero,
				MoneroSeedWords.decode(abbey.toString().toCharArray()));
	}

	@Test
	public void theChecksumPositionUsesTheStandardCrcOfTheWordStarts() {
		for (long seed = 1; seed <= 50; seed++) {
			int[] index = MoneroSeedWords.encode(key(seed));
			StringBuilder starts = new StringBuilder();
			for (int i = 0; i < 24; i++) {
				starts.append(MoneroWords.word(index[i]), 0, 3);
			}
			byte[] ascii = starts.toString().getBytes(
					java.nio.charset.StandardCharsets.US_ASCII);
			CRC32 crc = new CRC32();
			crc.update(ascii);
			assertEquals(crc.getValue(), MoneroReference.crc32(ascii));
			int position = (int) (MoneroReference.crc32(ascii) % 24);
			assertEquals(position, MoneroSeedWords.checksumPosition(index));
			assertEquals(index[position], index[24]);
		}
	}

	@Test
	public void aWrongChecksumWordIsRefused() {
		int refused = 0;
		for (long seed = 1; seed <= 50; seed++) {
			int[] index = MoneroSeedWords.encode(key(seed));
			assertNotNull(MoneroSeedWords.decode(
					phraseOf(index).toCharArray()));
			int[] wrong = index.clone();
			wrong[24] = (wrong[24] + 1) % MoneroWords.count();
			assertNull(MoneroSeedWords.decode(phraseOf(wrong).toCharArray()));
			refused++;
		}
		assertEquals(50, refused);
	}

	@Test
	public void aChangedWordIsRefusedUnlessTheChecksumStillFits() {
		int refused = 0;
		for (long seed = 1; seed <= 200; seed++) {
			int[] index = MoneroSeedWords.encode(key(seed));
			int at = (int) (seed % 24);
			int[] changed = index.clone();
			changed[at] = (changed[at] + 7) % MoneroWords.count();
			StringBuilder starts = new StringBuilder();
			for (int i = 0; i < 24; i++) {
				starts.append(MoneroWords.word(changed[i]), 0, 3);
			}
			int position = (int) (MoneroReference.crc32(starts.toString()
					.getBytes(java.nio.charset.StandardCharsets.US_ASCII)) % 24);
			boolean fits = changed[position] == changed[24];
			int group = at / 3;
			java.math.BigInteger n =
					java.math.BigInteger.valueOf(MoneroWords.count());
			java.math.BigInteger value = java.math.BigInteger.valueOf(
					changed[3 * group])
					.add(n.multiply(java.math.BigInteger.valueOf(Math.floorMod(
							changed[3 * group + 1] - changed[3 * group],
							MoneroWords.count()))))
					.add(n.multiply(n).multiply(java.math.BigInteger.valueOf(
							Math.floorMod(changed[3 * group + 2]
									- changed[3 * group + 1],
									MoneroWords.count()))));
			boolean overflow = value.bitLength() > 32;
			byte[] got = MoneroSeedWords.decode(
					phraseOf(changed).toCharArray());
			assertEquals("seed " + seed, fits && !overflow, got != null);
			if (got == null) refused++;
		}
		assertEquals("most changed phrases are refused", true, refused > 150);
	}

	@Test
	public void onlyTwentyFiveWordsFromTheListAreRead() {
		String good = phraseOf(MoneroSeedWords.encode(key(7)));
		String[] words = good.split(" ");
		assertNotNull(MoneroSeedWords.decode(good.toCharArray()));
		assertNull(MoneroSeedWords.decode(new char[0]));
		assertNull(MoneroSeedWords.decode(String.join(" ",
				Arrays.copyOf(words, 24)).toCharArray()));
		assertNull(MoneroSeedWords.decode((good + " " + words[0])
				.toCharArray()));
		assertNull(MoneroSeedWords.decode(good.replaceFirst(words[3],
				"\u00e4bc").toCharArray()));
		assertNull(MoneroSeedWords.decode(good.replaceFirst(words[3],
				words[3] + "1").toCharArray()));
		assertNull(MoneroSeedWords.decode(good.replaceFirst(words[3],
				"qqqq").toCharArray()));
		assertNull(MoneroSeedWords.decode(good.replaceFirst(words[3],
				"ab").toCharArray()));
		assertNull(MoneroSeedWords.decode(good.replace(' ', ',')
				.toCharArray()));
		assertNull(MoneroSeedWords.decode(("abandon ability able about "
				+ "above absent absorb abstract absurd abuse access "
				+ "accident").toCharArray()));
	}

	@Test
	public void wordsCutToTheirFirstThreeLettersAndOddSpacingReadTheSame() {
		byte[] k = key(11);
		String good = phraseOf(MoneroSeedWords.encode(k));
		StringBuilder cut = new StringBuilder();
		for (String w : good.split(" ")) cut.append(w, 0, 3).append(' ');
		assertArrayEquals(k,
				MoneroSeedWords.decode(cut.toString().toCharArray()));
		String spaced = "\n  " + good.replace(" ", " \t\r\n ") + "  \n";
		assertArrayEquals(k, MoneroSeedWords.decode(spaced.toCharArray()));
		assertArrayEquals(k, MoneroSeedWords.decode(good.toUpperCase(
				java.util.Locale.ROOT).toCharArray()));
		String first = good.substring(0, 1).toUpperCase(java.util.Locale.ROOT)
				+ good.substring(1);
		assertArrayEquals(k, MoneroSeedWords.decode(first.toCharArray()));
	}

	@Test
	public void readingDoesNotChangeThePhrase() {
		char[] phrase = phraseOf(MoneroSeedWords.encode(key(13)))
				.toCharArray();
		char[] before = phrase.clone();
		assertNotNull(MoneroSeedWords.decode(phrase));
		assertArrayEquals(before, phrase);
	}

	@Test
	public void aGroupThatDoesNotFitFourBytesIsRefused() {
		int last = MoneroWords.count() - 1;
		int[] index = new int[25];
		index[0] = last;
		index[1] = last - 1;
		index[2] = last - 2;
		index[24] = index[MoneroSeedWords.checksumPosition(index)];
		assertNull(MoneroSeedWords.decode(phraseOf(index).toCharArray()));
	}
}
