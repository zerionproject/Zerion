package com.professor.zerion.android.vault.wallet.xmr;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.zip.CRC32;

import javax.annotation.Nullable;

@NotNullByDefault
final class MoneroSeedWords {

	static final int KEY_LENGTH = 32;
	static final int KEY_WORDS = 24;
	static final int PHRASE_WORDS = KEY_WORDS + 1;

	private static final long MAX_GROUP = 0xFFFFFFFFL;

	private MoneroSeedWords() {
	}

	@Nullable
	static byte[] decode(char[] phrase) {
		int[] index = indices(phrase);
		if (index == null) return null;
		byte[] key = new byte[KEY_LENGTH];
		int[] again = null;
		boolean ok = false;
		try {
			if (index[KEY_WORDS] != index[checksumPosition(index)]) {
				return null;
			}
			long n = MoneroWords.count();
			for (int g = 0; g < KEY_WORDS / 3; g++) {
				long w1 = index[3 * g];
				long w2 = index[3 * g + 1];
				long w3 = index[3 * g + 2];
				long value = w1 + n * ((n - w1 + w2) % n)
						+ n * n * ((n - w2 + w3) % n);
				if (value > MAX_GROUP) return null;
				key[4 * g] = (byte) value;
				key[4 * g + 1] = (byte) (value >>> 8);
				key[4 * g + 2] = (byte) (value >>> 16);
				key[4 * g + 3] = (byte) (value >>> 24);
			}
			again = encode(key);
			if (!Arrays.equals(again, index)) return null;
			ok = true;
			return key;
		} finally {
			Arrays.fill(index, 0);
			if (again != null) Arrays.fill(again, 0);
			if (!ok) Arrays.fill(key, (byte) 0);
		}
	}

	static int[] encode(byte[] key) {
		if (key.length != KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		int[] index = new int[PHRASE_WORDS];
		long n = MoneroWords.count();
		for (int g = 0; g < KEY_WORDS / 3; g++) {
			long value = (key[4 * g] & 0xFFL)
					| ((key[4 * g + 1] & 0xFFL) << 8)
					| ((key[4 * g + 2] & 0xFFL) << 16)
					| ((key[4 * g + 3] & 0xFFL) << 24);
			long w1 = value % n;
			long w2 = (value / n + w1) % n;
			long w3 = (value / n / n + w2) % n;
			index[3 * g] = (int) w1;
			index[3 * g + 1] = (int) w2;
			index[3 * g + 2] = (int) w3;
		}
		index[KEY_WORDS] = index[checksumPosition(index)];
		return index;
	}

	static int checksumPosition(int[] index) {
		CRC32 crc = new CRC32();
		for (int i = 0; i < KEY_WORDS; i++) {
			String word = MoneroWords.word(index[i]);
			for (int c = 0; c < MoneroWords.PREFIX_LENGTH; c++) {
				crc.update(word.charAt(c));
			}
		}
		return (int) (crc.getValue() % KEY_WORDS);
	}

	@Nullable
	private static int[] indices(char[] typed) {
		int[] index = new int[PHRASE_WORDS];
		char[] phrase = typed.clone();
		int count = 0;
		int i = 0;
		boolean ok = false;
		try {
			for (int c = 0; c < phrase.length; c++) {
				if (phrase[c] >= 'A' && phrase[c] <= 'Z') {
					phrase[c] = (char) (phrase[c] - 'A' + 'a');
				}
			}
			while (i < phrase.length) {
				while (i < phrase.length && space(phrase[i])) i++;
				int start = i;
				while (i < phrase.length && !space(phrase[i])) {
					if (phrase[i] < 'a' || phrase[i] > 'z') return null;
					i++;
				}
				if (i == start) break;
				if (count == PHRASE_WORDS) return null;
				int found = MoneroWords.indexOfPrefix(phrase, start, i);
				if (found < 0) return null;
				index[count++] = found;
			}
			if (count != PHRASE_WORDS) return null;
			ok = true;
			return index;
		} finally {
			Arrays.fill(phrase, '\0');
			if (!ok) Arrays.fill(index, 0);
		}
	}

	private static boolean space(char c) {
		return c == ' ' || c == '\n' || c == '\r' || c == '\t';
	}
}
