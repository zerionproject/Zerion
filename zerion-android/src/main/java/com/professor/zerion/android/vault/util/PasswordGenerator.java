package com.professor.zerion.android.vault.util;

import org.briarproject.nullsafety.NotNullByDefault;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

@NotNullByDefault
public final class PasswordGenerator {

	public static final int DEFAULT_LENGTH = 20;
	public static final int MIN_LENGTH = 8;
	public static final int MAX_LENGTH = 64;

	static final String UPPERCASE = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
	static final String LOWERCASE = "abcdefghijklmnopqrstuvwxyz";
	static final String DIGITS = "0123456789";
	static final String SYMBOLS = "!@#$%^&*()-_=+[]{}|;:,.<>?";

	private PasswordGenerator() {
	}

	public static int clampLength(int length) {
		return Math.max(MIN_LENGTH, Math.min(MAX_LENGTH, length));
	}

	public static char[] generate(SecureRandom random, int length,
			boolean letters, boolean numbers, boolean symbols) {
		if (!letters && !numbers && !symbols) {
			throw new IllegalArgumentException();
		}
		int size = clampLength(length);
		List<char[]> required = new ArrayList<>();
		if (letters) {
			required.add(UPPERCASE.toCharArray());
			required.add(LOWERCASE.toCharArray());
		}
		if (numbers) required.add(DIGITS.toCharArray());
		if (symbols) required.add(SYMBOLS.toCharArray());
		int total = 0;
		for (char[] set : required) total += set.length;
		char[] all = new char[total];
		int off = 0;
		for (char[] set : required) {
			System.arraycopy(set, 0, all, off, set.length);
			off += set.length;
		}
		char[] out = new char[size];
		int filled = 0;
		for (char[] set : required) {
			out[filled++] = set[random.nextInt(set.length)];
		}
		for (int i = filled; i < size; i++) {
			out[i] = all[random.nextInt(all.length)];
		}
		for (int i = out.length - 1; i > 0; i--) {
			int j = random.nextInt(i + 1);
			char held = out[i];
			out[i] = out[j];
			out[j] = held;
		}
		Arrays.fill(all, '\0');
		return out;
	}
}
