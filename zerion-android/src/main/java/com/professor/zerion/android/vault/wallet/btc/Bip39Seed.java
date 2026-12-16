package com.professor.zerion.android.vault.wallet.btc;

import org.bouncycastle.crypto.digests.SHA512Digest;
import org.bouncycastle.crypto.macs.HMac;
import org.bouncycastle.crypto.params.KeyParameter;
import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

@NotNullByDefault
public final class Bip39Seed {

	private static final int ROUNDS = 2048;
	private static final int SEED_BYTES = 64;
	private static final byte[] SALT =
			"mnemonic".getBytes(StandardCharsets.US_ASCII);

	private Bip39Seed() {
	}

	public static void check(char[] words) {
		byte[] joined = normalizedBytes(words);
		try {
			int count = joined.length == 0 ? 0 : 1;
			for (byte b : joined) if (b == ' ') count++;
			if (count < 12 || count > 24 || count % 3 != 0) {
				throw new IllegalArgumentException("word count");
			}
			java.util.List<String> list =
					org.bitcoinj.crypto.MnemonicCode.INSTANCE.getWordList();
			int entropyBits = count * 11 - count / 3;
			byte[] entropy = new byte[entropyBits / 8];
			int checksumBits = count / 3;
			int checksumValue = 0;
			int bit = 0;
			int start = 0;
			for (int w = 0; w < count; w++) {
				int end = start;
				while (end < joined.length && joined[end] != ' ') end++;
				int index = indexOf(list, joined, start, end);
				if (index < 0) throw new IllegalArgumentException("word");
				for (int i = 10; i >= 0; i--) {
					int v = (index >> i) & 1;
					if (bit < entropyBits) {
						if (v == 1) entropy[bit / 8] |= (byte) (0x80 >> (bit % 8));
					} else {
						checksumValue = (checksumValue << 1) | v;
					}
					bit++;
				}
				start = end + 1;
			}
			byte[] hash;
			try {
				hash = java.security.MessageDigest.getInstance("SHA-256")
						.digest(entropy);
			} catch (java.security.NoSuchAlgorithmException e) {
				throw new IllegalStateException(e);
			} finally {
				Arrays.fill(entropy, (byte) 0);
			}
			int expected = (hash[0] & 0xFF) >> (8 - checksumBits);
			if (expected != checksumValue) {
				throw new IllegalArgumentException("checksum");
			}
		} finally {
			Arrays.fill(joined, (byte) 0);
		}
	}

	private static int indexOf(java.util.List<String> list, byte[] joined,
			int start, int end) {
		int lo = 0, hi = list.size() - 1;
		while (lo <= hi) {
			int mid = (lo + hi) >>> 1;
			int c = compare(list.get(mid), joined, start, end);
			if (c == 0) return mid;
			if (c < 0) lo = mid + 1;
			else hi = mid - 1;
		}
		return -1;
	}

	private static int compare(String word, byte[] joined, int start,
			int end) {
		int len = end - start;
		int n = Math.min(word.length(), len);
		for (int i = 0; i < n; i++) {
			int d = word.charAt(i) - (joined[start + i] & 0xFF);
			if (d != 0) return d;
		}
		return word.length() - len;
	}

	public static byte[] fromMnemonic(char[] words) throws GeneralSecurityException {
		byte[] password = normalizedBytes(words);
		try {
			return pbkdf2HmacSha512(password, SALT, ROUNDS, SEED_BYTES);
		} finally {
			Arrays.fill(password, (byte) 0);
		}
	}

	static byte[] normalizedBytes(char[] words) {
		byte[] buf = new byte[words.length];
		int n = 0;
		boolean pendingSpace = false;
		for (char c : words) {
			if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
				if (n > 0) pendingSpace = true;
				continue;
			}
			if (c < 0x21 || c > 0x7e) {
				Arrays.fill(buf, (byte) 0);
				throw new IllegalArgumentException("mnemonic is not ASCII");
			}
			if (pendingSpace) {
				buf[n++] = ' ';
				pendingSpace = false;
			}
			buf[n++] = (byte) c;
		}
		byte[] out = Arrays.copyOf(buf, n);
		Arrays.fill(buf, (byte) 0);
		return out;
	}

	private static byte[] pbkdf2HmacSha512(byte[] password, byte[] salt,
			int rounds, int length) {
		HMac mac = new HMac(new SHA512Digest());
		KeyParameter key = new KeyParameter(password);
		int hLen = mac.getMacSize();
		byte[] out = new byte[((length + hLen - 1) / hLen) * hLen];
		byte[] u = new byte[hLen];
		byte[] t = new byte[hLen];
		try {
			mac.init(key);
			int blocks = out.length / hLen;
			for (int block = 1; block <= blocks; block++) {
				mac.update(salt, 0, salt.length);
				mac.update((byte) (block >>> 24));
				mac.update((byte) (block >>> 16));
				mac.update((byte) (block >>> 8));
				mac.update((byte) block);
				mac.doFinal(u, 0);
				System.arraycopy(u, 0, t, 0, hLen);
				for (int i = 1; i < rounds; i++) {
					mac.update(u, 0, hLen);
					mac.doFinal(u, 0);
					for (int j = 0; j < hLen; j++) t[j] ^= u[j];
				}
				System.arraycopy(t, 0, out, (block - 1) * hLen, hLen);
			}
			return Arrays.copyOf(out, length);
		} finally {
			Arrays.fill(key.getKey(), (byte) 0);
			mac.init(new KeyParameter(new byte[hLen]));
			Arrays.fill(u, (byte) 0);
			Arrays.fill(t, (byte) 0);
			Arrays.fill(out, (byte) 0);
		}
	}
}
