package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapJournal {

	public static final int FORMAT = 1;
	public static final int FORMAT_ANY_ASSET = 2;
	public static final int FORMAT_PAID_OUT = 3;
	public static final int MAX_RECORDS = 200;
	public static final int READ_LIMIT = 4_096;
	static final int MAX_TEXT = 512;
	public static final int MAX_HASHES = 8;

	public enum Stage {
		PREPARED(true),
		NOT_SENT(false),
		SENT(true),
		UNCLEAR(true),
		OBSERVED(true),
		SWAPPING(true),
		OUTBOUND(true),
		CHECKING(true),
		COMPLETED(false),
		REFUNDED(false);

		public final boolean open;

		Stage(boolean open) {
			this.open = open;
		}
	}

	public static final class Record {

		public final String id;
		public final long createdAt;
		public final String fromWalletId;
		public final String toWalletId;
		public final ThorAsset from;
		public final SwapAsset to;
		public final BigInteger amountNative;
		public final BigInteger expectedOut;
		public final BigInteger minimumOut;
		public final String destination;
		public final String memo;
		public final String vault;
		public final long expiry;
		public final List<String> depositHashes;
		public final Stage stage;
		public final String outHash;
		@Nullable
		public final BigInteger paidOut;

		public Record(String id, long createdAt, String fromWalletId,
				String toWalletId, ThorAsset from, ThorAsset to,
				BigInteger amountNative, BigInteger expectedOut,
				BigInteger minimumOut, String destination, String memo,
				String vault, long expiry, List<String> depositHashes,
				Stage stage, String outHash) {
			this(id, createdAt, fromWalletId, toWalletId, from,
					SwapAsset.of(to), amountNative, expectedOut, minimumOut,
					destination, memo, vault, expiry, depositHashes, stage,
					outHash);
		}

		public Record(String id, long createdAt, String fromWalletId,
				String toWalletId, ThorAsset from, SwapAsset to,
				BigInteger amountNative, BigInteger expectedOut,
				BigInteger minimumOut, String destination, String memo,
				String vault, long expiry, List<String> depositHashes,
				Stage stage, String outHash) {
			this(id, createdAt, fromWalletId, toWalletId, from, to,
					amountNative, expectedOut, minimumOut, destination, memo,
					vault, expiry, depositHashes, stage, outHash, null);
		}

		public Record(String id, long createdAt, String fromWalletId,
				String toWalletId, ThorAsset from, SwapAsset to,
				BigInteger amountNative, BigInteger expectedOut,
				BigInteger minimumOut, String destination, String memo,
				String vault, long expiry, List<String> depositHashes,
				Stage stage, String outHash, @Nullable BigInteger paidOut) {
			if (id.isEmpty() || depositHashes.size() > MAX_HASHES) {
				throw new IllegalArgumentException("record");
			}
			this.id = id;
			this.createdAt = createdAt;
			this.fromWalletId = fromWalletId;
			this.toWalletId = toWalletId;
			this.from = from;
			this.to = to;
			this.amountNative = amountNative;
			this.expectedOut = expectedOut;
			this.minimumOut = minimumOut;
			this.destination = destination;
			this.memo = memo;
			this.vault = vault;
			this.expiry = expiry;
			this.depositHashes = Collections.unmodifiableList(
					new ArrayList<>(depositHashes));
			this.stage = stage;
			this.outHash = outHash;
			this.paidOut = keepsPaidOut(stage) && paidOut != null
					&& paidOut.signum() > 0 ? paidOut : null;
		}

		public Record with(Stage next, List<String> hashes, String out) {
			return with(next, hashes, out, next == stage ? paidOut : null);
		}

		public Record with(Stage next, List<String> hashes, String out,
				@Nullable BigInteger paid) {
			return new Record(id, createdAt, fromWalletId, toWalletId, from, to,
					amountNative, expectedOut, minimumOut, destination, memo,
					vault, expiry, hashes, next, out, paid);
		}

		public boolean outside() {
			return toWalletId.isEmpty();
		}

		boolean firstFormat() {
			return to.own != null && !toWalletId.isEmpty();
		}

		@Nullable
		public String depositHash() {
			return depositHashes.isEmpty() ? null
					: depositHashes.get(depositHashes.size() - 1);
		}
	}

	private final List<Record> records;

	private SwapJournal(List<Record> records) {
		this.records = Collections.unmodifiableList(records);
	}

	public static SwapJournal empty() {
		return new SwapJournal(new ArrayList<>());
	}

	public List<Record> records() {
		return records;
	}

	@Nullable
	public Record find(String id) {
		for (Record r : records) if (r.id.equals(id)) return r;
		return null;
	}

	public boolean canAdd() {
		if (records.size() < MAX_RECORDS) return true;
		for (Record r : records) if (!r.stage.open) return true;
		return false;
	}

	public SwapJournal put(Record record) {
		List<Record> out = new ArrayList<>();
		boolean replaced = false;
		for (Record r : records) {
			if (r.id.equals(record.id)) {
				out.add(record);
				replaced = true;
			} else {
				out.add(r);
			}
		}
		if (!replaced) {
			if (!canAdd()) throw new IllegalStateException("full");
			out.add(record);
		}
		while (out.size() > MAX_RECORDS) {
			int drop = -1;
			for (int i = 0; i < out.size(); i++) {
				if (!out.get(i).stage.open && out.get(i) != record) {
					drop = i;
					break;
				}
			}
			if (drop < 0) break;
			out.remove(drop);
		}
		return new SwapJournal(out);
	}

	public byte[] toBytes() {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			DataOutputStream out = new DataOutputStream(bytes);
			if (records.size() > READ_LIMIT) throw new IOException("count");
			boolean first = true;
			boolean paid = false;
			for (Record r : records) {
				first &= r.firstFormat();
				paid |= r.paidOut != null;
			}
			first &= !paid;
			out.writeByte(paid ? FORMAT_PAID_OUT
					: first ? FORMAT : FORMAT_ANY_ASSET);
			out.writeInt(records.size());
			for (Record r : records) {
				text(out, r.id);
				out.writeLong(r.createdAt);
				text(out, r.fromWalletId);
				text(out, r.toWalletId);
				text(out, r.from.name());
				ThorAsset own = r.to.own;
				text(out, first && own != null ? own.name() : r.to.pool());
				boolean wide = !first && networkUnits(r.to);
				text(out, r.amountNative.toString());
				text(out, stored(r.expectedOut, wide).toString());
				text(out, stored(r.minimumOut, wide).toString());
				text(out, r.destination);
				text(out, r.memo);
				text(out, r.vault);
				out.writeLong(r.expiry);
				out.writeByte(r.depositHashes.size());
				for (String h : r.depositHashes) text(out, h);
				text(out, r.stage.name());
				text(out, r.outHash);
				if (paid) {
					BigInteger given = r.paidOut;
					text(out, given == null ? ""
							: stored(given, wide).toString());
				}
			}
			out.flush();
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	static boolean keepsPaidOut(Stage stage) {
		return stage == Stage.COMPLETED || stage == Stage.REFUNDED;
	}

	public static SwapJournal fromBytes(byte[] raw) throws IOException {
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
		int format = in.readUnsignedByte();
		if (format != FORMAT && format != FORMAT_ANY_ASSET
				&& format != FORMAT_PAID_OUT) {
			throw new IOException("format");
		}
		int n = in.readInt();
		if (n < 0 || n > READ_LIMIT) throw new IOException("count");
		List<Record> out = new ArrayList<>();
		for (int i = 0; i < n; i++) {
			String id = text(in);
			long created = in.readLong();
			String fromWallet = text(in);
			String toWallet = text(in);
			ThorAsset from = asset(text(in));
			SwapAsset to = format == FORMAT ? SwapAsset.of(asset(text(in)))
					: pool(text(in));
			boolean wide = format != FORMAT && networkUnits(to);
			BigInteger amount = number(text(in));
			BigInteger expected = read(number(text(in)), wide);
			BigInteger minimum = read(number(text(in)), wide);
			String dest = text(in);
			String memo = text(in);
			String vault = text(in);
			long expiry = in.readLong();
			int hashes = in.readUnsignedByte();
			if (hashes > MAX_HASHES) throw new IOException("hashes");
			List<String> list = new ArrayList<>();
			for (int h = 0; h < hashes; h++) list.add(text(in));
			Stage stage;
			try {
				stage = Stage.valueOf(text(in));
			} catch (IllegalArgumentException e) {
				throw new IOException("stage");
			}
			String outHash = text(in);
			BigInteger paid = null;
			if (format == FORMAT_PAID_OUT) {
				String given = text(in);
				if (!given.isEmpty()) {
					paid = number(given);
					if (paid.signum() <= 0 || !keepsPaidOut(stage)) {
						throw new IOException("paid");
					}
					paid = read(paid, wide);
				}
			}
			try {
				out.add(new Record(id, created, fromWallet, toWallet, from, to,
						amount, expected, minimum, dest, memo, vault, expiry,
						list, stage, outHash, paid));
			} catch (IllegalArgumentException e) {
				throw new IOException("record");
			}
		}
		if (in.read() != -1) throw new IOException("trailing");
		return new SwapJournal(out);
	}

	static boolean networkUnits(SwapAsset to) {
		return to.own == ThorAsset.USDC;
	}

	private static BigInteger stored(BigInteger own, boolean wide) {
		return wide ? ThorAsset.USDC.to1e8(own) : own;
	}

	private static BigInteger read(BigInteger stored, boolean wide) {
		return wide ? ThorAsset.USDC.fromThorFloor(stored) : stored;
	}

	private static ThorAsset asset(String name) throws IOException {
		try {
			return ThorAsset.valueOf(name);
		} catch (IllegalArgumentException e) {
			throw new IOException("asset");
		}
	}

	private static SwapAsset pool(String name) throws IOException {
		SwapAsset a = SwapAsset.parse(name);
		if (a == null) throw new IOException("asset");
		return a;
	}

	private static BigInteger number(String s) throws IOException {
		if (s.isEmpty() || s.length() > 80) throw new IOException("number");
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c < '0' || c > '9') throw new IOException("number");
		}
		return new BigInteger(s);
	}

	private static void text(DataOutputStream out, String s) throws IOException {
		byte[] b = s.getBytes(StandardCharsets.UTF_8);
		if (b.length > MAX_TEXT) throw new IOException("text");
		out.writeShort(b.length);
		out.write(b);
	}

	private static String text(DataInputStream in) throws IOException {
		int len = in.readUnsignedShort();
		if (len > MAX_TEXT) throw new IOException("text");
		byte[] b = new byte[len];
		in.readFully(b);
		return new String(b, StandardCharsets.UTF_8);
	}
}
