package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;

@NotNullByDefault
final class MoneroKeyMath {

	static final int KEY_LENGTH = 32;
	static final int ADDRESS_BYTES = 69;
	static final int ADDRESS_CHARS = 95;
	static final byte MAINNET_STANDARD = 0x12;

	static final BigInteger P =
			BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
	static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(
			new BigInteger("27742317777372353535851937790883648493"));
	static final BigInteger D = new BigInteger("370957059346694393431380835"
			+ "08754565189542113879843219016388785533085940283555");
	static final BigInteger BASE_X = new BigInteger("151122213495354007725"
			+ "01151409588531511454012693041857206046113283949847762202");
	static final BigInteger BASE_Y = new BigInteger("463168356949264781694"
			+ "28394003475163141307993866256225615783033603165251855960");

	private static final BigInteger TWO_D = D.shiftLeft(1).mod(P);
	private static final int FULL_BLOCK = 8;
	private static final int[] BLOCK_CHARS = {0, 2, 3, 5, 6, 7, 9, 10, 11};
	private static final char[] ALPHABET =
			("123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
					+ "abcdefghijkmnopqrstuvwxyz").toCharArray();

	private MoneroKeyMath() {
	}

	static byte[] reduce(byte[] littleEndian) {
		if (littleEndian.length != KEY_LENGTH) {
			throw new IllegalArgumentException("scalar length");
		}
		byte[] big = reversed(littleEndian);
		try {
			return littleEndian(new BigInteger(1, big).mod(L));
		} finally {
			Arrays.fill(big, (byte) 0);
		}
	}

	static boolean isZero(byte[] scalar) {
		int acc = 0;
		for (byte b : scalar) acc |= b;
		return acc == 0;
	}

	static byte[] viewKey(byte[] spendKey) {
		if (spendKey.length != KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		byte[] hash = Keccak.hash(spendKey);
		try {
			return reduce(hash);
		} finally {
			Arrays.fill(hash, (byte) 0);
		}
	}

	static byte[] publicKey(byte[] scalar) {
		if (scalar.length != KEY_LENGTH) {
			throw new IllegalArgumentException("scalar length");
		}
		BigInteger[] base = {BASE_X, BASE_Y, BigInteger.ONE,
				BASE_X.multiply(BASE_Y).mod(P)};
		BigInteger[] q = {BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE,
				BigInteger.ZERO};
		for (int bit = 8 * KEY_LENGTH - 1; bit >= 0; bit--) {
			q = add(q, q);
			if (((scalar[bit >>> 3] >>> (bit & 7)) & 1) == 1) {
				q = add(q, base);
			}
		}
		BigInteger inverse = q[2].modInverse(P);
		BigInteger x = q[0].multiply(inverse).mod(P);
		BigInteger y = q[1].multiply(inverse).mod(P);
		byte[] out = littleEndian(y);
		if (x.testBit(0)) out[KEY_LENGTH - 1] |= (byte) 0x80;
		return out;
	}

	private static BigInteger[] add(BigInteger[] a, BigInteger[] b) {
		BigInteger first = a[1].subtract(a[0]).multiply(b[1].subtract(b[0]))
				.mod(P);
		BigInteger second = a[1].add(a[0]).multiply(b[1].add(b[0])).mod(P);
		BigInteger third = a[3].multiply(TWO_D).mod(P).multiply(b[3]).mod(P);
		BigInteger fourth = a[2].shiftLeft(1).multiply(b[2]).mod(P);
		BigInteger e = second.subtract(first);
		BigInteger f = fourth.subtract(third);
		BigInteger g = fourth.add(third);
		BigInteger h = second.add(first);
		return new BigInteger[] {e.multiply(f).mod(P), g.multiply(h).mod(P),
				f.multiply(g).mod(P), e.multiply(h).mod(P)};
	}

	static char[] address(byte[] publicSpend, byte[] publicView) {
		if (publicSpend.length != KEY_LENGTH
				|| publicView.length != KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		byte[] data = new byte[ADDRESS_BYTES];
		data[0] = MAINNET_STANDARD;
		System.arraycopy(publicSpend, 0, data, 1, KEY_LENGTH);
		System.arraycopy(publicView, 0, data, 1 + KEY_LENGTH, KEY_LENGTH);
		byte[] hash = Keccak.hash(data, 0, 1 + 2 * KEY_LENGTH);
		System.arraycopy(hash, 0, data, 1 + 2 * KEY_LENGTH, 4);
		return base58(data);
	}

	static char[] base58(byte[] data) {
		int full = data.length / FULL_BLOCK;
		int rest = data.length % FULL_BLOCK;
		char[] out = new char[full * BLOCK_CHARS[FULL_BLOCK]
				+ BLOCK_CHARS[rest]];
		int at = 0;
		for (int b = 0; b < full; b++) {
			block(data, b * FULL_BLOCK, FULL_BLOCK, out, at);
			at += BLOCK_CHARS[FULL_BLOCK];
		}
		if (rest > 0) block(data, full * FULL_BLOCK, rest, out, at);
		return out;
	}

	private static void block(byte[] data, int from, int length, char[] out,
			int at) {
		long value = 0;
		for (int i = 0; i < length; i++) {
			value = (value << 8) | (data[from + i] & 0xFFL);
		}
		for (int i = BLOCK_CHARS[length] - 1; i >= 0; i--) {
			out[at + i] = ALPHABET[(int) Long.remainderUnsigned(value, 58)];
			value = Long.divideUnsigned(value, 58);
		}
	}

	private static byte[] littleEndian(BigInteger value) {
		byte[] big = value.toByteArray();
		byte[] out = new byte[KEY_LENGTH];
		try {
			for (int i = 0; i < big.length && i < KEY_LENGTH; i++) {
				out[i] = big[big.length - 1 - i];
			}
			return out;
		} finally {
			Arrays.fill(big, (byte) 0);
		}
	}

	private static byte[] reversed(byte[] in) {
		byte[] out = new byte[in.length];
		for (int i = 0; i < in.length; i++) out[i] = in[in.length - 1 - i];
		return out;
	}
}
