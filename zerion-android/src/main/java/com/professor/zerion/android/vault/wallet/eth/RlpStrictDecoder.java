package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@NotNullByDefault
public final class RlpStrictDecoder {

	public static final int MAX_DEPTH = 32;
	public static final int MAX_INPUT = 4 * 1024 * 1024;
	public static final int MAX_ITEMS = 16 * 1024;

	public static final class Item {

		private final boolean list;
		private final byte[] bytes;
		private final List<Item> items;

		private Item(byte[] bytes) {
			this.list = false;
			this.bytes = bytes;
			this.items = Collections.emptyList();
		}

		private Item(List<Item> items) {
			this.list = true;
			this.bytes = new byte[0];
			this.items = Collections.unmodifiableList(items);
		}

		public boolean isList() {
			return list;
		}

		public byte[] bytes() throws EthDecodeException {
			if (list) throw new EthDecodeException("expected bytes");
			return bytes.clone();
		}

		public int byteLength() throws EthDecodeException {
			if (list) throw new EthDecodeException("expected bytes");
			return bytes.length;
		}

		public List<Item> items() throws EthDecodeException {
			if (!list) throw new EthDecodeException("expected list");
			return items;
		}

		public BigInteger uint(int maxBytes) throws EthDecodeException {
			if (list) throw new EthDecodeException("expected integer");
			if (bytes.length > maxBytes) {
				throw new EthDecodeException("integer too large");
			}
			if (bytes.length > 0 && bytes[0] == 0) {
				throw new EthDecodeException("integer leading zero");
			}
			return new BigInteger(1, bytes);
		}
	}

	private final byte[] in;
	private int count;

	private RlpStrictDecoder(byte[] in) {
		this.in = in;
	}

	public static Item decode(byte[] encoded) throws EthDecodeException {
		if (encoded.length == 0) throw new EthDecodeException("empty");
		if (encoded.length > MAX_INPUT) throw new EthDecodeException("size");
		RlpStrictDecoder d = new RlpStrictDecoder(encoded);
		int[] end = new int[1];
		Item item = d.item(0, encoded.length, 0, end);
		if (end[0] != encoded.length) {
			throw new EthDecodeException("trailing bytes");
		}
		return item;
	}

	private Item item(int pos, int limit, int depth, int[] end)
			throws EthDecodeException {
		if (depth > MAX_DEPTH) throw new EthDecodeException("depth");
		if (++count > MAX_ITEMS) throw new EthDecodeException("items");
		if (pos >= limit) throw new EthDecodeException("truncated");
		int prefix = in[pos] & 0xFF;
		if (prefix < Rlp.STRING_OFFSET) {
			end[0] = pos + 1;
			return new Item(new byte[] {in[pos]});
		}
		if (prefix <= Rlp.LONG_STRING_OFFSET) {
			int length = prefix - Rlp.STRING_OFFSET;
			int start = pos + 1;
			checkRange(start, length, limit);
			if (length == 1 && (in[start] & 0xFF) < Rlp.STRING_OFFSET) {
				throw new EthDecodeException("non-canonical single byte");
			}
			end[0] = start + length;
			return new Item(copy(start, length));
		}
		if (prefix < Rlp.LIST_OFFSET) {
			int lengthOfLength = prefix - Rlp.LONG_STRING_OFFSET;
			int length = longLength(pos + 1, lengthOfLength, limit);
			int start = pos + 1 + lengthOfLength;
			checkRange(start, length, limit);
			end[0] = start + length;
			return new Item(copy(start, length));
		}
		int length;
		int start;
		if (prefix <= Rlp.LONG_LIST_OFFSET) {
			length = prefix - Rlp.LIST_OFFSET;
			start = pos + 1;
		} else {
			int lengthOfLength = prefix - Rlp.LONG_LIST_OFFSET;
			length = longLength(pos + 1, lengthOfLength, limit);
			start = pos + 1 + lengthOfLength;
		}
		checkRange(start, length, limit);
		int listEnd = start + length;
		List<Item> items = new ArrayList<>();
		int p = start;
		int[] childEnd = new int[1];
		while (p < listEnd) {
			items.add(item(p, listEnd, depth + 1, childEnd));
			p = childEnd[0];
		}
		if (p != listEnd) throw new EthDecodeException("list length");
		end[0] = listEnd;
		return new Item(items);
	}

	private int longLength(int pos, int lengthOfLength, int limit)
			throws EthDecodeException {
		if (lengthOfLength < 1 || lengthOfLength > 4) {
			throw new EthDecodeException("length of length");
		}
		checkRange(pos, lengthOfLength, limit);
		if (in[pos] == 0) throw new EthDecodeException("length leading zero");
		long length = 0;
		for (int i = 0; i < lengthOfLength; i++) {
			length = (length << 8) | (in[pos + i] & 0xFF);
		}
		if (length <= Rlp.SHORT_LIMIT) {
			throw new EthDecodeException("non-canonical long length");
		}
		if (length > MAX_INPUT) throw new EthDecodeException("length");
		return (int) length;
	}

	private static void checkRange(int start, int length, int limit)
			throws EthDecodeException {
		if (length < 0 || start > limit || length > limit - start) {
			throw new EthDecodeException("truncated");
		}
	}

	private byte[] copy(int start, int length) {
		byte[] out = new byte[length];
		System.arraycopy(in, start, out, 0, length);
		return out;
	}
}
