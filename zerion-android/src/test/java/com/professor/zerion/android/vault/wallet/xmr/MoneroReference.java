package com.professor.zerion.android.vault.wallet.xmr;

import org.bouncycastle.crypto.digests.KeccakDigest;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

final class MoneroReference {

	static final BigInteger P = BigInteger.valueOf(2).pow(255)
			.subtract(BigInteger.valueOf(19));
	static final BigInteger L = BigInteger.valueOf(2).pow(252)
			.add(new BigInteger("27742317777372353535851937790883648493"));
	static final BigInteger D = BigInteger.valueOf(-121665)
			.multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
	static final BigInteger BASE_Y = BigInteger.valueOf(4)
			.multiply(BigInteger.valueOf(5).modInverse(P)).mod(P);
	static final BigInteger BASE_X = evenX(BASE_Y);

	private static final String ALPHABET =
			"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
	private static final int[] CHARS_FOR_BYTES = {0, 2, 3, 5, 6, 7, 9, 10, 11};

	private MoneroReference() {
	}

	private static BigInteger evenX(BigInteger y) {
		BigInteger yy = y.multiply(y).mod(P);
		BigInteger u = yy.subtract(BigInteger.ONE).mod(P);
		BigInteger v = D.multiply(yy).add(BigInteger.ONE).mod(P);
		BigInteger xx = u.multiply(v.modInverse(P)).mod(P);
		BigInteger x = xx.modPow(P.add(BigInteger.valueOf(3))
				.divide(BigInteger.valueOf(8)), P);
		if (!x.multiply(x).mod(P).equals(xx)) {
			BigInteger root = BigInteger.valueOf(2).modPow(
					P.subtract(BigInteger.ONE).divide(BigInteger.valueOf(4)),
					P);
			x = x.multiply(root).mod(P);
		}
		if (!x.multiply(x).mod(P).equals(xx)) {
			throw new IllegalStateException("no root");
		}
		return x.testBit(0) ? P.subtract(x) : x;
	}

	static BigInteger[] affineAdd(BigInteger[] a, BigInteger[] b) {
		BigInteger x1 = a[0];
		BigInteger y1 = a[1];
		BigInteger x2 = b[0];
		BigInteger y2 = b[1];
		BigInteger cross = D.multiply(x1).multiply(x2).multiply(y1)
				.multiply(y2).mod(P);
		BigInteger x3 = x1.multiply(y2).add(x2.multiply(y1))
				.multiply(BigInteger.ONE.add(cross).modInverse(P)).mod(P);
		BigInteger y3 = y1.multiply(y2).add(x1.multiply(x2))
				.multiply(BigInteger.ONE.subtract(cross).mod(P)
						.modInverse(P)).mod(P);
		return new BigInteger[] {x3, y3};
	}

	static BigInteger[] multiplyBase(BigInteger scalar) {
		BigInteger[] result = {BigInteger.ZERO, BigInteger.ONE};
		BigInteger[] addend = {BASE_X, BASE_Y};
		for (int i = 0; i < scalar.bitLength(); i++) {
			if (scalar.testBit(i)) result = affineAdd(result, addend);
			addend = affineAdd(addend, addend);
		}
		return result;
	}

	static boolean onCurve(BigInteger[] point) {
		BigInteger xx = point[0].multiply(point[0]).mod(P);
		BigInteger yy = point[1].multiply(point[1]).mod(P);
		BigInteger left = yy.subtract(xx).mod(P);
		BigInteger right = BigInteger.ONE.add(D.multiply(xx).multiply(yy))
				.mod(P);
		return left.equals(right);
	}

	static byte[] encodePoint(BigInteger[] point) {
		byte[] out = littleEndian(point[1]);
		if (point[0].testBit(0)) out[31] |= (byte) 0x80;
		return out;
	}

	static byte[] publicKey(byte[] scalarLittleEndian) {
		return encodePoint(multiplyBase(number(scalarLittleEndian)));
	}

	static BigInteger number(byte[] littleEndian) {
		BigInteger out = BigInteger.ZERO;
		for (int i = littleEndian.length - 1; i >= 0; i--) {
			out = out.shiftLeft(8).or(BigInteger.valueOf(
					littleEndian[i] & 0xFF));
		}
		return out;
	}

	static byte[] littleEndian(BigInteger value) {
		byte[] out = new byte[32];
		BigInteger v = value;
		for (int i = 0; i < 32; i++) {
			out[i] = (byte) v.and(BigInteger.valueOf(0xFF)).intValue();
			v = v.shiftRight(8);
		}
		if (v.signum() != 0) throw new IllegalArgumentException("too big");
		return out;
	}

	static byte[] keccak(byte[] data) {
		KeccakDigest digest = new KeccakDigest(256);
		digest.update(data, 0, data.length);
		byte[] out = new byte[32];
		digest.doFinal(out, 0);
		return out;
	}

	static byte[] viewKey(byte[] spendKey) {
		return littleEndian(number(keccak(spendKey)).mod(L));
	}

	static String address(byte[] publicSpend, byte[] publicView) {
		byte[] body = new byte[65];
		body[0] = 0x12;
		System.arraycopy(publicSpend, 0, body, 1, 32);
		System.arraycopy(publicView, 0, body, 33, 32);
		byte[] sum = keccak(body);
		byte[] all = new byte[69];
		System.arraycopy(body, 0, all, 0, 65);
		System.arraycopy(sum, 0, all, 65, 4);
		return base58(all);
	}

	static String addressOfSpendKey(byte[] spendKey) {
		return address(publicKey(spendKey), publicKey(viewKey(spendKey)));
	}

	static String base58(byte[] data) {
		StringBuilder out = new StringBuilder();
		for (int from = 0; from < data.length; from += 8) {
			int length = Math.min(8, data.length - from);
			BigInteger value = BigInteger.ZERO;
			for (int i = 0; i < length; i++) {
				value = value.multiply(BigInteger.valueOf(256))
						.add(BigInteger.valueOf(data[from + i] & 0xFF));
			}
			StringBuilder block = new StringBuilder();
			while (value.signum() > 0) {
				BigInteger[] qr =
						value.divideAndRemainder(BigInteger.valueOf(58));
				block.append(ALPHABET.charAt(qr[1].intValue()));
				value = qr[0];
			}
			while (block.length() < CHARS_FOR_BYTES[length]) {
				block.append('1');
			}
			out.append(block.reverse());
		}
		return out.toString();
	}

	static byte[] decodeBase58(String text) {
		List<Byte> out = new ArrayList<>();
		for (int from = 0; from < text.length(); from += 11) {
			int chars = Math.min(11, text.length() - from);
			int length = -1;
			for (int i = 0; i < CHARS_FOR_BYTES.length; i++) {
				if (CHARS_FOR_BYTES[i] == chars) length = i;
			}
			if (length < 0) throw new IllegalArgumentException("length");
			BigInteger value = BigInteger.ZERO;
			for (int i = 0; i < chars; i++) {
				int digit = ALPHABET.indexOf(text.charAt(from + i));
				if (digit < 0) throw new IllegalArgumentException("digit");
				value = value.multiply(BigInteger.valueOf(58))
						.add(BigInteger.valueOf(digit));
			}
			if (value.bitLength() > 8 * length) {
				throw new IllegalArgumentException("overflow");
			}
			for (int i = length - 1; i >= 0; i--) {
				out.add((byte) value.shiftRight(8 * i).intValue());
			}
		}
		byte[] bytes = new byte[out.size()];
		for (int i = 0; i < bytes.length; i++) bytes[i] = out.get(i);
		return bytes;
	}

	static long crc32(byte[] data) {
		int crc = 0xFFFFFFFF;
		for (byte b : data) {
			crc ^= b & 0xFF;
			for (int i = 0; i < 8; i++) {
				crc = (crc & 1) != 0 ? (crc >>> 1) ^ 0xEDB88320 : crc >>> 1;
			}
		}
		return (~crc) & 0xFFFFFFFFL;
	}

	static String phrase(byte[] key) {
		int n = MoneroWords.count();
		List<String> words = new ArrayList<>();
		for (int g = 0; g < 8; g++) {
			BigInteger value = BigInteger.ZERO;
			for (int i = 3; i >= 0; i--) {
				value = value.shiftLeft(8).or(BigInteger.valueOf(
						key[4 * g + i] & 0xFF));
			}
			BigInteger size = BigInteger.valueOf(n);
			int first = value.mod(size).intValue();
			int second = value.divide(size).add(BigInteger.valueOf(first))
					.mod(size).intValue();
			int third = value.divide(size.multiply(size))
					.add(BigInteger.valueOf(second)).mod(size).intValue();
			words.add(MoneroWords.word(first));
			words.add(MoneroWords.word(second));
			words.add(MoneroWords.word(third));
		}
		StringBuilder prefixes = new StringBuilder();
		for (String w : words) prefixes.append(w, 0, 3);
		long crc = crc32(prefixes.toString().getBytes(
				StandardCharsets.US_ASCII));
		words.add(words.get((int) (crc % 24)));
		return String.join(" ", words);
	}

	static String hex(byte[] bytes) {
		StringBuilder sb = new StringBuilder();
		for (byte b : bytes) {
			sb.append(Character.forDigit((b >> 4) & 0xF, 16));
			sb.append(Character.forDigit(b & 0xF, 16));
		}
		return sb.toString();
	}

	static byte[] unhex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2),
					16);
		}
		return out;
	}
}
