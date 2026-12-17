package com.professor.zerion.android.vault.wallet.swap;

import java.io.ByteArrayOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

public final class SwapAddressKit {

	static final String BITCOIN_ALPHABET =
			"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
	static final String RIPPLE_ALPHABET =
			"rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz";
	static final String FIVE_BIT = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";
	static final int BECH32 = 1;
	static final int BECH32M = 0x2bc830a3;

	private SwapAddressKit() {
	}

	public static byte[] bytes(int length, int first) {
		byte[] out = new byte[length];
		for (int i = 0; i < length; i++) out[i] = (byte) (first + 7 * i);
		return out;
	}

	static byte[] hex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		}
		return out;
	}

	static byte[] join(byte[] a, byte[] b) {
		byte[] out = new byte[a.length + b.length];
		System.arraycopy(a, 0, out, 0, a.length);
		System.arraycopy(b, 0, out, a.length, b.length);
		return out;
	}

	static String base58(byte[] data, String alphabet) {
		int[] digits = new int[data.length];
		for (int i = 0; i < data.length; i++) digits[i] = data[i] & 0xff;
		StringBuilder reversed = new StringBuilder();
		int start = 0;
		while (start < digits.length && digits[start] == 0) start++;
		int from = start;
		while (from < digits.length) {
			int remainder = 0;
			for (int i = from; i < digits.length; i++) {
				int value = remainder * 256 + digits[i];
				digits[i] = value / 58;
				remainder = value % 58;
			}
			reversed.append(alphabet.charAt(remainder));
			while (from < digits.length && digits[from] == 0) from++;
		}
		for (int i = 0; i < start; i++) reversed.append(alphabet.charAt(0));
		return reversed.reverse().toString();
	}

	static byte[] decode58(String text) {
		java.math.BigInteger v = java.math.BigInteger.ZERO;
		int zeros = 0;
		boolean leading = true;
		for (int i = 0; i < text.length(); i++) {
			int d = BITCOIN_ALPHABET.indexOf(text.charAt(i));
			if (d < 0) throw new IllegalArgumentException(text);
			if (leading && d == 0) zeros++;
			else leading = false;
			v = v.multiply(java.math.BigInteger.valueOf(58)).add(
					java.math.BigInteger.valueOf(d));
		}
		int size = (v.bitLength() + 7) / 8;
		byte[] out = new byte[zeros + size];
		byte[] magnitude = v.toByteArray();
		int take = Math.min(size, magnitude.length);
		System.arraycopy(magnitude, magnitude.length - take, out,
				out.length - take, take);
		return out;
	}

	static String base58Check(byte[] payload, String alphabet) throws Exception {
		MessageDigest d = MessageDigest.getInstance("SHA-256");
		byte[] sum = d.digest(d.digest(payload));
		byte[] four = {sum[0], sum[1], sum[2], sum[3]};
		return base58(join(payload, four), alphabet);
	}

	static String versioned(int[] version, byte[] hash) throws Exception {
		byte[] v = new byte[version.length];
		for (int i = 0; i < v.length; i++) v[i] = (byte) version[i];
		return base58Check(join(v, hash), BITCOIN_ALPHABET);
	}

	static List<Integer> toFive(byte[] data) {
		List<Integer> out = new ArrayList<>();
		int acc = 0;
		int bits = 0;
		for (byte b : data) {
			acc = (acc << 8) | (b & 0xff);
			bits += 8;
			while (bits >= 5) {
				bits -= 5;
				out.add((acc >> bits) & 31);
			}
			acc &= (1 << bits) - 1;
		}
		if (bits > 0) out.add((acc << (5 - bits)) & 31);
		return out;
	}

	private static int bech32Polymod(List<Integer> values) {
		int[] gen = {0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3};
		int chk = 1;
		for (int v : values) {
			int top = chk >>> 25;
			chk = ((chk & 0x1ffffff) << 5) ^ v;
			for (int i = 0; i < 5; i++) {
				if (((top >>> i) & 1) != 0) chk ^= gen[i];
			}
		}
		return chk;
	}

	static String bech32(String hrp, List<Integer> data, int constant) {
		List<Integer> values = new ArrayList<>();
		for (int i = 0; i < hrp.length(); i++) values.add(hrp.charAt(i) >>> 5);
		values.add(0);
		for (int i = 0; i < hrp.length(); i++) values.add(hrp.charAt(i) & 31);
		values.addAll(data);
		for (int i = 0; i < 6; i++) values.add(0);
		int mod = bech32Polymod(values) ^ constant;
		StringBuilder sb = new StringBuilder(hrp).append('1');
		for (int v : data) sb.append(FIVE_BIT.charAt(v));
		for (int i = 0; i < 6; i++) {
			sb.append(FIVE_BIT.charAt((mod >>> (5 * (5 - i))) & 31));
		}
		return sb.toString();
	}

	public static String witness(String hrp, int version, byte[] program) {
		List<Integer> data = new ArrayList<>();
		data.add(version);
		data.addAll(toFive(program));
		return bech32(hrp, data, version == 0 ? BECH32 : BECH32M);
	}

	static String account(String hrp, byte[] bytes) {
		return bech32(hrp, toFive(bytes), BECH32);
	}

	static String cashAddr(String prefix, int versionByte, byte[] hash) {
		ByteArrayOutputStream payload = new ByteArrayOutputStream();
		payload.write(versionByte);
		payload.write(hash, 0, hash.length);
		List<Integer> data = toFive(payload.toByteArray());
		List<Integer> values = new ArrayList<>();
		for (int i = 0; i < prefix.length(); i++) {
			values.add(prefix.charAt(i) & 31);
		}
		values.add(0);
		values.addAll(data);
		for (int i = 0; i < 8; i++) values.add(0);
		long c = 1L;
		long[] gen = {0x98f2bc8e61L, 0x79b76d99e2L, 0xf33e5fb3c4L,
				0xae2eabe2a8L, 0x1e4f43e470L};
		for (int v : values) {
			long top = c >>> 35;
			c = ((c & 0x07ffffffffL) << 5) ^ v;
			for (int i = 0; i < 5; i++) {
				if (((top >>> i) & 1L) != 0L) c ^= gen[i];
			}
		}
		long mod = c ^ 1L;
		StringBuilder sb = new StringBuilder(prefix).append(':');
		for (int v : data) sb.append(FIVE_BIT.charAt(v));
		for (int i = 0; i < 8; i++) {
			sb.append(FIVE_BIT.charAt((int) ((mod >>> (5 * (7 - i))) & 31L)));
		}
		return sb.toString();
	}

	static String xrp(byte[] account) throws Exception {
		return base58Check(join(new byte[] {0}, account), RIPPLE_ALPHABET);
	}

	public static String solana(byte[] key) {
		return base58(key, BITCOIN_ALPHABET);
	}

	public static byte[] solanaKey(int seed) {
		byte[] secret = new byte[32];
		new java.util.Random(0x501A4AL + seed).nextBytes(secret);
		return new org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters(
				secret, 0).generatePublicKey().getEncoded();
	}

	static String evmLower(byte[] address) {
		StringBuilder sb = new StringBuilder("0x");
		for (byte b : address) sb.append(String.format("%02x", b & 0xff));
		return sb.toString();
	}

	public static String sample(SwapChain chain) throws Exception {
		return sample(chain, 0x11);
	}

	public static String sample(SwapChain chain, int first) throws Exception {
		byte[] h = bytes(20, first);
		switch (chain) {
			case BTC:
				return versioned(new int[] {0x00}, h);
			case ETH:
			case BSC:
			case AVAX:
			case BASE:
				return evmLower(h);
			case LTC:
				return versioned(new int[] {0x30}, h);
			case BCH:
				return cashAddr("bitcoincash", 0x00, h).substring(12);
			case DOGE:
				return versioned(new int[] {0x1e}, h);
			case ZEC:
				return versioned(new int[] {0x1c, 0xb8}, h);
			case GAIA:
				return account("cosmos", h);
			case THOR:
				return account("thor", h);
			case XRP:
				return xrp(h);
			case SOL:
				return solana(solanaKey(first));
			case TRON:
				return versioned(new int[] {0x41}, h);
			default:
				throw new IllegalArgumentException(chain.name());
		}
	}
}
