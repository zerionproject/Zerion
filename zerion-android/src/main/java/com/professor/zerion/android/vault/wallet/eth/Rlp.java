package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.List;

@NotNullByDefault
public final class Rlp {

	static final int SHORT_LIMIT = 55;
	static final int STRING_OFFSET = 0x80;
	static final int LONG_STRING_OFFSET = 0xb7;
	static final int LIST_OFFSET = 0xc0;
	static final int LONG_LIST_OFFSET = 0xf7;

	private Rlp() {
	}

	public static byte[] encodeBytes(byte[] value) {
		if (value.length == 1 && (value[0] & 0xFF) < STRING_OFFSET) {
			return new byte[] {value[0]};
		}
		return withHeader(value, STRING_OFFSET, LONG_STRING_OFFSET);
	}

	public static byte[] encodeUint(BigInteger value) {
		return encodeBytes(uintBytes(value));
	}

	public static byte[] encodeUint(long value) {
		return encodeUint(BigInteger.valueOf(value));
	}

	public static byte[] encodeList(byte[]... encodedItems) {
		ByteArrayOutputStream payload = new ByteArrayOutputStream();
		for (byte[] item : encodedItems) payload.write(item, 0, item.length);
		return withHeader(payload.toByteArray(), LIST_OFFSET,
				LONG_LIST_OFFSET);
	}

	public static byte[] encodeList(List<byte[]> encodedItems) {
		return encodeList(encodedItems.toArray(new byte[0][]));
	}

	public static byte[] uintBytes(BigInteger value) {
		if (value.signum() < 0) throw new IllegalArgumentException("negative");
		if (value.signum() == 0) return new byte[0];
		byte[] raw = value.toByteArray();
		if (raw[0] != 0) return raw;
		byte[] out = new byte[raw.length - 1];
		System.arraycopy(raw, 1, out, 0, out.length);
		return out;
	}

	private static byte[] withHeader(byte[] payload, int shortOffset,
			int longOffset) {
		int length = payload.length;
		byte[] out;
		if (length <= SHORT_LIMIT) {
			out = new byte[1 + length];
			out[0] = (byte) (shortOffset + length);
			System.arraycopy(payload, 0, out, 1, length);
			return out;
		}
		byte[] lengthBytes = uintBytes(BigInteger.valueOf(length));
		out = new byte[1 + lengthBytes.length + length];
		out[0] = (byte) (longOffset + lengthBytes.length);
		System.arraycopy(lengthBytes, 0, out, 1, lengthBytes.length);
		System.arraycopy(payload, 0, out, 1 + lengthBytes.length, length);
		return out;
	}
}
