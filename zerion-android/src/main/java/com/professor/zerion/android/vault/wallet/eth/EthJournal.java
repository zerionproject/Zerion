package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthJournal {

	public static final int MAX_RECORDS = 512;
	public static final int MAX_ACTIVE = 64;

	private static final String MAGIC = "ZETHJ1";
	private static final int FIELDS = 22;
	private static final String NONE = "-";
	private static final Pattern HASH = Pattern.compile("^[0-9a-f]{64}$");
	private static final Pattern ADDRESS = Pattern.compile("^[0-9a-f]{40}$");
	private static final Pattern DECIMAL = Pattern.compile("^(0|[1-9][0-9]{0,77})$");
	private static final Pattern RAW = Pattern.compile("^([0-9a-f]{2})+$");
	private static final Pattern LINK = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");
	private static final Pattern BUNDLE = Pattern.compile("^[0-9a-f]{16}$");
	private static final int MAX_RAW_HEX = 2 * EthTx.MAX_SIGNED;

	public enum Kind {
		ETH_TRANSFER,
		TOKEN_TRANSFER,
		APPROVE,
		ROUTER_DEPOSIT,
		CANCEL
	}

	public enum State {
		SIGNED,
		SENT,
		POSSIBLY_SENT,
		NOT_SENT,
		INCLUDED,
		CONFIRMED,
		FINAL,
		FAILED_ONCHAIN,
		REPLACED,
		DROPPED;

		public boolean active() {
			switch (this) {
				case SIGNED:
				case SENT:
				case POSSIBLY_SENT:
				case INCLUDED:
				case CONFIRMED:
					return true;
				default:
					return false;
			}
		}

		public boolean unmined() {
			return this == SIGNED || this == SENT || this == POSSIBLY_SENT;
		}

		public boolean included() {
			return this == INCLUDED || this == CONFIRMED || this == FINAL
					|| this == FAILED_ONCHAIN;
		}
	}

	public enum Outcome {
		PENDING,
		SUCCEEDED,
		FAILED,
		UNCLEAR
	}

	public static final class Record {

		public final byte[] txHash;
		public final BigInteger nonce;
		public final Kind kind;
		public final EthAddress to;
		public final BigInteger value;
		@Nullable
		public final WalletBalanceCache.Asset asset;
		public final EthAddress counterparty;
		public final BigInteger amount;
		public final BigInteger feeCap;
		@Nullable
		private final byte[] raw;
		public final State state;
		@Nullable
		public final BigInteger block;
		@Nullable
		public final byte[] blockHash;
		@Nullable
		public final BigInteger feePaid;
		public final Outcome outcome;
		@Nullable
		public final byte[] replacedBy;
		@Nullable
		public final byte[] replaces;
		public final String bundle;
		@Nullable
		public final String link;
		public final long createdAt;
		public final long updatedAt;
		@Nullable
		public final BigInteger watchBlock;

		Record(byte[] txHash, BigInteger nonce, Kind kind, EthAddress to,
				BigInteger value, @Nullable WalletBalanceCache.Asset asset,
				EthAddress counterparty, BigInteger amount, BigInteger feeCap,
				@Nullable byte[] raw, State state, @Nullable BigInteger block,
				@Nullable byte[] blockHash, @Nullable BigInteger feePaid,
				Outcome outcome, @Nullable byte[] replacedBy,
				@Nullable byte[] replaces, String bundle,
				@Nullable String link, long createdAt, long updatedAt,
				@Nullable BigInteger watchBlock) {
			if (txHash.length != Keccak.HASH_LENGTH) throw bad();
			if (nonce.signum() < 0 || nonce.compareTo(EthTx.MAX_NONCE) > 0) {
				throw bad();
			}
			if (value.signum() < 0 || amount.signum() < 0 || feeCap.signum() < 0
					|| value.bitLength() > 256 || amount.bitLength() > 256
					|| feeCap.bitLength() > 256) {
				throw bad();
			}
			if (raw != null && (raw.length == 0 || raw.length > EthTx.MAX_SIGNED)) {
				throw bad();
			}
			if ((block == null) != (blockHash == null)) throw bad();
			if (blockHash != null && blockHash.length != Keccak.HASH_LENGTH) {
				throw bad();
			}
			if (block != null && block.signum() < 0) throw bad();
			if (state.included() && block == null) throw bad();
			if (feePaid != null && feePaid.signum() < 0) throw bad();
			if (replacedBy != null && replacedBy.length != Keccak.HASH_LENGTH) {
				throw bad();
			}
			if (replaces != null && replaces.length != Keccak.HASH_LENGTH) {
				throw bad();
			}
			if (!BUNDLE.matcher(bundle).matches()) throw bad();
			if (link != null && !LINK.matcher(link).matches()) throw bad();
			if (createdAt <= 0 || updatedAt < createdAt) throw bad();
			if (watchBlock != null && (watchBlock.signum() < 0
					|| state.included() || state == State.NOT_SENT)) {
				throw bad();
			}
			if ((state == State.REPLACED) != (replacedBy != null)) throw bad();
			this.txHash = txHash.clone();
			this.nonce = nonce;
			this.kind = kind;
			this.to = to;
			this.value = value;
			this.asset = asset;
			this.counterparty = counterparty;
			this.amount = amount;
			this.feeCap = feeCap;
			this.raw = raw == null ? null : raw.clone();
			this.state = state;
			this.block = block;
			this.blockHash = blockHash == null ? null : blockHash.clone();
			this.feePaid = feePaid;
			this.outcome = outcome;
			this.replacedBy = replacedBy == null ? null : replacedBy.clone();
			this.replaces = replaces == null ? null : replaces.clone();
			this.bundle = bundle;
			this.link = link;
			this.createdAt = createdAt;
			this.updatedAt = updatedAt;
			this.watchBlock = watchBlock;
		}

		public static Record signed(byte[] txHash, EthTx tx, Kind kind,
				@Nullable WalletBalanceCache.Asset asset,
				EthAddress counterparty, BigInteger amount, byte[] raw,
				@Nullable byte[] replaces, String bundle, @Nullable String link,
				long now) {
			return new Record(txHash, tx.nonce(), kind, tx.to(), tx.value(),
					asset, counterparty, amount, tx.maxFeeTotal(), raw,
					State.SIGNED, null, null, null, Outcome.PENDING, null,
					replaces, bundle, link, now, now, null);
		}

		public String hashHex() {
			return Hex.toHexString(txHash);
		}

		@Nullable
		public byte[] raw() {
			return raw == null ? null : raw.clone();
		}

		public boolean sameHash(byte[] other) {
			return Arrays.equals(txHash, other);
		}

		public boolean watched() {
			if (state.active()) return true;
			return (state == State.REPLACED || state == State.DROPPED)
					&& watchBlock != null;
		}

		public Record notSent(long now) {
			if (!state.unmined()) throw new IllegalArgumentException("state");
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, null, State.NOT_SENT, null,
					null, null, outcome, null, replaces, bundle, link, createdAt,
					Math.max(updatedAt, now), null);
		}

		public Record unmined(State next, long now) {
			if (!next.unmined()) throw new IllegalArgumentException("state");
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, raw, next, null, null, null,
					Outcome.PENDING, null, replaces, bundle, link, createdAt,
					Math.max(updatedAt, now), null);
		}

		public Record dropCandidate(@Nullable BigInteger atHead, long now) {
			if (!state.unmined()) throw new IllegalArgumentException("state");
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, raw, state, null, null, null,
					outcome, null, replaces, bundle, link, createdAt,
					Math.max(updatedAt, now), atHead);
		}

		public Record dropped(BigInteger atHead, long now) {
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, raw, State.DROPPED, null,
					null, null, Outcome.FAILED, null, replaces, bundle, link,
					createdAt, Math.max(updatedAt, now), atHead);
		}

		public Record included(State next, BigInteger atBlock,
				byte[] atBlockHash, BigInteger fee, Outcome result, long now) {
			if (!next.included()) throw new IllegalArgumentException("state");
			byte[] keepRaw = next.active() ? raw : null;
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, keepRaw, next, atBlock,
					atBlockHash, fee, result, null, replaces, bundle, link,
					createdAt, Math.max(updatedAt, now), null);
		}

		public Record replacedBy(byte[] winner, BigInteger atHead, long now) {
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, raw, State.REPLACED, null,
					null, null, Outcome.FAILED, winner, replaces, bundle, link,
					createdAt, Math.max(updatedAt, now), atHead);
		}

		public Record settled(long now) {
			if (state != State.REPLACED && state != State.DROPPED) {
				throw new IllegalArgumentException("state");
			}
			return new Record(txHash, nonce, kind, to, value, asset,
					counterparty, amount, feeCap, null, state, null, null, null,
					outcome, replacedBy, replaces, bundle, link, createdAt,
					Math.max(updatedAt, now), null);
		}

		String serialize() {
			String[] f = new String[FIELDS];
			f[0] = Hex.toHexString(txHash);
			f[1] = nonce.toString();
			f[2] = kind.name();
			f[3] = Hex.toHexString(to.bytes());
			f[4] = value.toString();
			f[5] = asset == null ? NONE : asset.name();
			f[6] = Hex.toHexString(counterparty.bytes());
			f[7] = amount.toString();
			f[8] = feeCap.toString();
			f[9] = raw == null ? NONE : Hex.toHexString(raw);
			f[10] = state.name();
			f[11] = block == null ? NONE : block.toString();
			f[12] = blockHash == null ? NONE : Hex.toHexString(blockHash);
			f[13] = feePaid == null ? NONE : feePaid.toString();
			f[14] = outcome.name();
			f[15] = replacedBy == null ? NONE : Hex.toHexString(replacedBy);
			f[16] = replaces == null ? NONE : Hex.toHexString(replaces);
			f[17] = bundle;
			f[18] = link == null ? NONE : link;
			f[19] = Long.toString(createdAt);
			f[20] = Long.toString(updatedAt);
			f[21] = watchBlock == null ? NONE : watchBlock.toString();
			return String.join(",", f);
		}

		static Record parse(String line) {
			String[] f = line.split(",", -1);
			if (f.length != FIELDS) throw bad();
			return new Record(hash(f[0]), decimal(f[1]),
					Kind.valueOf(f[2]), address(f[3]), decimal(f[4]),
					f[5].equals(NONE) ? null
							: WalletBalanceCache.Asset.valueOf(f[5]),
					address(f[6]), decimal(f[7]), decimal(f[8]),
					f[9].equals(NONE) ? null : rawBytes(f[9]), State.valueOf(f[10]),
					f[11].equals(NONE) ? null : decimal(f[11]),
					f[12].equals(NONE) ? null : hash(f[12]),
					f[13].equals(NONE) ? null : decimal(f[13]),
					Outcome.valueOf(f[14]),
					f[15].equals(NONE) ? null : hash(f[15]),
					f[16].equals(NONE) ? null : hash(f[16]), f[17],
					f[18].equals(NONE) ? null : f[18], longValue(f[19]),
					longValue(f[20]),
					f[21].equals(NONE) ? null : decimal(f[21]));
		}
	}

	private final List<Record> records;

	private EthJournal(List<Record> records) {
		this.records = Collections.unmodifiableList(new ArrayList<>(records));
	}

	public static EthJournal empty() {
		return new EthJournal(Collections.emptyList());
	}

	public List<Record> records() {
		return records;
	}

	public List<Record> active() {
		List<Record> out = new ArrayList<>();
		for (Record r : records) if (r.state.active()) out.add(r);
		return out;
	}

	public List<Record> watched() {
		List<Record> out = new ArrayList<>();
		for (Record r : records) if (r.watched()) out.add(r);
		return out;
	}

	public boolean hasQueued() {
		for (Record r : records) {
			if (r.state == State.SIGNED && !replacementRecorded(r)) return true;
		}
		return false;
	}

	public boolean replacementRecorded(Record r) {
		for (Record o : records) {
			if (o.nonce.equals(r.nonce) && !o.sameHash(r.txHash)
					&& o.state != State.NOT_SENT) {
				return true;
			}
		}
		return false;
	}

	public boolean hasUnmined() {
		for (Record r : records) if (r.state.unmined()) return true;
		return false;
	}

	public int unconsumedNonces() {
		Set<BigInteger> nonces = new HashSet<>();
		for (Record r : records) if (r.state.unmined()) nonces.add(r.nonce);
		return nonces.size();
	}

	@Nullable
	public Record find(byte[] txHash) {
		for (Record r : records) if (r.sameHash(txHash)) return r;
		return null;
	}

	public List<Record> withNonce(BigInteger nonce) {
		List<Record> out = new ArrayList<>();
		for (Record r : records) if (r.nonce.equals(nonce)) out.add(r);
		return out;
	}

	public BigInteger localFloor() {
		BigInteger floor = BigInteger.ZERO;
		for (Record r : records) {
			if (r.state == State.NOT_SENT) continue;
			BigInteger next = r.nonce.add(BigInteger.ONE);
			if (next.compareTo(floor) > 0) floor = next;
		}
		return floor;
	}

	public boolean holds(BigInteger nonce) {
		for (Record r : records) {
			if (r.state != State.NOT_SENT && r.nonce.equals(nonce)) return true;
		}
		return false;
	}

	public boolean waitsAbove(BigInteger nonce) {
		for (Record r : records) {
			if (r.state.unmined() && r.nonce.compareTo(nonce) > 0) return true;
		}
		return false;
	}

	@Nullable
	public BigInteger openGap(BigInteger pendingLow, BigInteger minedHigh) {
		BigInteger gap = pendingLow;
		for (int steps = 0; holds(gap); steps++) {
			if (steps >= MAX_RECORDS) return null;
			gap = gap.add(BigInteger.ONE);
		}
		BigInteger above = null;
		for (Record r : records) {
			if (!r.state.unmined() || r.nonce.compareTo(gap) <= 0) continue;
			if (above == null || r.nonce.compareTo(above) < 0) above = r.nonce;
		}
		if (above == null || minedHigh.compareTo(above) >= 0) return null;
		return gap;
	}

	public EthJournal put(Record record) {
		List<Record> out = new ArrayList<>(records.size() + 1);
		boolean replaced = false;
		for (Record r : records) {
			if (r.sameHash(record.txHash)) {
				out.add(record);
				replaced = true;
			} else {
				out.add(r);
			}
		}
		if (!replaced) out.add(record);
		return new EthJournal(prune(out));
	}

	public EthJournal putAll(List<Record> added) {
		EthJournal j = this;
		for (Record r : added) j = j.put(r);
		return j;
	}

	public boolean sameAs(EthJournal other) {
		return serialize().equals(other.serialize());
	}

	private static List<Record> prune(List<Record> all) {
		int excess = all.size() - MAX_RECORDS;
		if (excess <= 0) return all;
		List<Record> out = new ArrayList<>(all);
		for (int i = 0; i < out.size() && excess > 0; ) {
			if (!out.get(i).watched()) {
				out.remove(i);
				excess--;
			} else {
				i++;
			}
		}
		return out;
	}

	public String serialize() {
		StringBuilder sb = new StringBuilder(MAGIC).append('\n');
		for (Record r : records) sb.append(r.serialize()).append('\n');
		return sb.toString();
	}

	public byte[] toBytes() {
		return serialize().getBytes(StandardCharsets.US_ASCII);
	}

	public static EthJournal parse(String text) throws EthDecodeException {
		try {
			if (!text.endsWith("\n")) throw bad();
			String[] lines = text.substring(0, text.length() - 1)
					.split("\n", -1);
			if (lines.length < 1 || !lines[0].equals(MAGIC)) throw bad();
			if (lines.length - 1 > MAX_RECORDS) throw bad();
			List<Record> out = new ArrayList<>();
			for (int i = 1; i < lines.length; i++) {
				Record r = Record.parse(lines[i]);
				for (Record o : out) if (o.sameHash(r.txHash)) throw bad();
				out.add(r);
			}
			return new EthJournal(out);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("journal");
		}
	}

	public static EthJournal fromBytes(byte[] stored) throws EthDecodeException {
		for (byte b : stored) {
			if (b != '\n' && (b < 0x20 || b > 0x7e)) {
				throw new EthDecodeException("journal");
			}
		}
		return parse(new String(stored, StandardCharsets.US_ASCII));
	}

	private static IllegalArgumentException bad() {
		return new IllegalArgumentException("journal");
	}

	private static byte[] hash(String s) {
		if (!HASH.matcher(s).matches()) throw bad();
		return Hex.decode(s);
	}

	private static EthAddress address(String s) {
		if (!ADDRESS.matcher(s).matches()) throw bad();
		return EthAddress.fromBytes(Hex.decode(s));
	}

	private static BigInteger decimal(String s) {
		if (!DECIMAL.matcher(s).matches()) throw bad();
		return new BigInteger(s);
	}

	private static byte[] rawBytes(String s) {
		if (s.length() > MAX_RAW_HEX || !RAW.matcher(s).matches()) throw bad();
		return Hex.decode(s);
	}

	private static long longValue(String s) {
		if (!DECIMAL.matcher(s).matches() || s.length() > 18) throw bad();
		return Long.parseLong(s);
	}
}
