package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

@NotNullByDefault
public final class Abi {

	public static final int WORD = 32;
	public static final int SELECTOR_LENGTH = 4;
	public static final int MAX_DYNAMIC = 4096;

	private Abi() {
	}

	public static final class Arg {

		private final boolean dynamic;
		private final byte[] value;

		private Arg(boolean dynamic, byte[] value) {
			this.dynamic = dynamic;
			this.value = value;
		}

		public static Arg address(EthAddress a) {
			return new Arg(false, addressWord(a));
		}

		public static Arg uint256(BigInteger v) {
			return new Arg(false, uint256Word(v));
		}

		public static Arg bytes(byte[] data) {
			if (data.length > MAX_DYNAMIC) {
				throw new IllegalArgumentException("too long");
			}
			return new Arg(true, data.clone());
		}

		public static Arg asciiString(String s) {
			return bytes(asciiBytes(s));
		}
	}

	public static byte[] selector(String signature) {
		byte[] hash = Keccak.hash(signature.getBytes(StandardCharsets.US_ASCII));
		return Arrays.copyOf(hash, SELECTOR_LENGTH);
	}

	public static byte[] call(byte[] selector, Arg... args) {
		if (selector.length != SELECTOR_LENGTH) {
			throw new IllegalArgumentException("selector");
		}
		ByteArrayOutputStream head = new ByteArrayOutputStream();
		ByteArrayOutputStream tail = new ByteArrayOutputStream();
		int headSize = args.length * WORD;
		for (Arg a : args) {
			if (a.dynamic) {
				byte[] offset = uint256Word(
						BigInteger.valueOf(headSize + tail.size()));
				head.write(offset, 0, WORD);
				byte[] len = uint256Word(BigInteger.valueOf(a.value.length));
				tail.write(len, 0, WORD);
				tail.write(a.value, 0, a.value.length);
				int pad = padding(a.value.length);
				tail.write(new byte[pad], 0, pad);
			} else {
				head.write(a.value, 0, WORD);
			}
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(selector, 0, SELECTOR_LENGTH);
		byte[] h = head.toByteArray();
		out.write(h, 0, h.length);
		byte[] t = tail.toByteArray();
		out.write(t, 0, t.length);
		return out.toByteArray();
	}

	public static byte[] addressWord(EthAddress a) {
		byte[] out = new byte[WORD];
		System.arraycopy(a.bytes(), 0, out, WORD - EthAddress.LENGTH,
				EthAddress.LENGTH);
		return out;
	}

	public static byte[] uint256Word(BigInteger v) {
		if (v.signum() < 0 || v.bitLength() > 256) {
			throw new IllegalArgumentException("uint256 range");
		}
		byte[] raw = Rlp.uintBytes(v);
		byte[] out = new byte[WORD];
		System.arraycopy(raw, 0, out, WORD - raw.length, raw.length);
		return out;
	}

	static int padding(int length) {
		int rem = length % WORD;
		return rem == 0 ? 0 : WORD - rem;
	}

	static byte[] asciiBytes(String s) {
		byte[] out = new byte[s.length()];
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c < 0x20 || c > 0x7e) {
				throw new IllegalArgumentException("not printable ASCII");
			}
			out[i] = (byte) c;
		}
		return out;
	}

	public static BigInteger decodeUint256(byte[] ret)
			throws EthDecodeException {
		if (ret.length != WORD) throw new EthDecodeException("word length");
		return new BigInteger(1, ret);
	}

	public static int decodeUint8(byte[] ret) throws EthDecodeException {
		BigInteger v = decodeUint256(ret);
		if (v.bitLength() > 8) throw new EthDecodeException("uint8 range");
		return v.intValue();
	}

	public static boolean decodeBool(byte[] ret) throws EthDecodeException {
		BigInteger v = decodeUint256(ret);
		if (v.signum() == 0) return false;
		if (v.equals(BigInteger.ONE)) return true;
		throw new EthDecodeException("bool range");
	}

	public static EthAddress decodeAddress(byte[] ret)
			throws EthDecodeException {
		if (ret.length != WORD) throw new EthDecodeException("word length");
		return wordAddress(ret, 0);
	}

	public static String decodeAsciiString(byte[] ret)
			throws EthDecodeException {
		if (ret.length < 2 * WORD) throw new EthDecodeException("length");
		BigInteger offset = new BigInteger(1, Arrays.copyOf(ret, WORD));
		if (!offset.equals(BigInteger.valueOf(WORD))) {
			throw new EthDecodeException("offset");
		}
		byte[] data = dynamicAt(ret, WORD, ret.length);
		return asciiString(data);
	}

	static EthAddress wordAddress(byte[] buf, int pos)
			throws EthDecodeException {
		if (pos < 0 || buf.length - pos < WORD) {
			throw new EthDecodeException("truncated");
		}
		for (int i = 0; i < WORD - EthAddress.LENGTH; i++) {
			if (buf[pos + i] != 0) throw new EthDecodeException("address word");
		}
		return EthAddress.fromBytes(Arrays.copyOfRange(buf,
				pos + WORD - EthAddress.LENGTH, pos + WORD));
	}

	static BigInteger wordUint(byte[] buf, int pos) throws EthDecodeException {
		if (pos < 0 || buf.length - pos < WORD) {
			throw new EthDecodeException("truncated");
		}
		return new BigInteger(1, Arrays.copyOfRange(buf, pos, pos + WORD));
	}

	static byte[] dynamicAt(byte[] buf, int lengthPos, int expectedEnd)
			throws EthDecodeException {
		BigInteger length = wordUint(buf, lengthPos);
		if (length.compareTo(BigInteger.valueOf(MAX_DYNAMIC)) > 0) {
			throw new EthDecodeException("dynamic length");
		}
		int len = length.intValue();
		int start = lengthPos + WORD;
		int end = start + len + padding(len);
		if (end != expectedEnd || end > buf.length) {
			throw new EthDecodeException("dynamic size");
		}
		for (int i = start + len; i < end; i++) {
			if (buf[i] != 0) throw new EthDecodeException("padding");
		}
		return Arrays.copyOfRange(buf, start, start + len);
	}

	static String asciiString(byte[] data) throws EthDecodeException {
		char[] out = new char[data.length];
		for (int i = 0; i < data.length; i++) {
			int c = data[i] & 0xFF;
			if (c < 0x20 || c > 0x7e) {
				throw new EthDecodeException("not printable ASCII");
			}
			out[i] = (char) c;
		}
		return new String(out);
	}
}
