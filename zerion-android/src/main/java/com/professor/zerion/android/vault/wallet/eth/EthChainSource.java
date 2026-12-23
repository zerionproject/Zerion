package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public interface EthChainSource {

	BigInteger chainId() throws EthSourceException;

	BigInteger head() throws EthSourceException;

	BigInteger finalizedBlock() throws EthSourceException;

	BigInteger balance(EthAddress owner, BigInteger block)
			throws EthSourceException;

	byte[] call(EthAddress to, byte[] data, @Nullable BigInteger block)
			throws EthSourceException;

	byte[] code(EthAddress address) throws EthSourceException;

	Nonces nonces(EthAddress owner, int unconsumedOwn)
			throws EthSourceException;

	default void noncesDiffered() {
	}

	Fees fees() throws EthSourceException;

	BigInteger simulate(EthAddress from, EthAddress to, BigInteger value,
			byte[] data) throws EthSourceException;

	@Nullable
	Receipt receipt(byte[] txHash) throws EthSourceException;

	int maxLogRange();

	List<Log> transferLogs(List<EthAddress> contracts,
			@Nullable EthAddress from, @Nullable EthAddress to,
			BigInteger fromBlock, BigInteger toBlock)
			throws EthSourceException;

	Broadcast broadcast(byte[] signedTx);

	default long blockTime(BigInteger block) throws EthSourceException {
		throw new EthSourceException(EthSourceException.Reason.UNREACHABLE);
	}

	default BlockMoves blockMoves(EthAddress owner, BigInteger block,
			BigInteger floor) throws EthSourceException {
		throw new EthSourceException(EthSourceException.Reason.UNREACHABLE);
	}

	default List<Answer> readAll(List<Query> queries) {
		List<Answer> out = new ArrayList<>();
		for (Query q : queries) {
			try {
				switch (q.kind) {
					case BALANCE:
						out.add(Answer.number(balance(q.target, q.block)));
						break;
					case CALL:
						out.add(Answer.bytes(call(q.target, q.data(), q.block)));
						break;
					default:
						out.add(Answer.bytes(code(q.target)));
						break;
				}
			} catch (EthSourceException e) {
				out.add(Answer.failed(e));
			} catch (RuntimeException e) {
				out.add(Answer.failed(new EthSourceException(
						EthSourceException.Reason.MALFORMED)));
			}
		}
		return out;
	}

	default void together(List<Runnable> questions) {
		for (Runnable q : questions) q.run();
	}

	final class Query {

		public enum Kind {
			BALANCE,
			CALL,
			CODE
		}

		public final Kind kind;
		public final EthAddress target;
		public final BigInteger block;
		private final byte[] data;

		private Query(Kind kind, EthAddress target, byte[] data,
				BigInteger block) {
			if (block.signum() < 0) throw new IllegalArgumentException("block");
			this.kind = kind;
			this.target = target;
			this.data = data.clone();
			this.block = block;
		}

		public static Query balance(EthAddress owner, BigInteger block) {
			return new Query(Kind.BALANCE, owner, new byte[0], block);
		}

		public static Query call(EthAddress to, byte[] data, BigInteger block) {
			return new Query(Kind.CALL, to, data, block);
		}

		public static Query code(EthAddress address, BigInteger block) {
			return new Query(Kind.CODE, address, new byte[0], block);
		}

		public byte[] data() {
			return data.clone();
		}
	}

	final class Answer {

		@Nullable
		private final BigInteger number;
		@Nullable
		private final byte[] bytes;
		@Nullable
		private final EthSourceException failure;

		private Answer(@Nullable BigInteger number, @Nullable byte[] bytes,
				@Nullable EthSourceException failure) {
			this.number = number;
			this.bytes = bytes == null ? null : bytes.clone();
			this.failure = failure;
		}

		public static Answer number(BigInteger value) {
			return new Answer(value, null, null);
		}

		public static Answer bytes(byte[] value) {
			return new Answer(null, value, null);
		}

		public static Answer failed(EthSourceException failure) {
			return new Answer(null, null, failure);
		}

		@Nullable
		public EthSourceException failure() {
			return failure;
		}

		public BigInteger number() throws EthSourceException {
			if (failure != null) throw failure;
			if (number == null) {
				throw new EthSourceException(
						EthSourceException.Reason.MALFORMED);
			}
			return number;
		}

		public byte[] bytes() throws EthSourceException {
			if (failure != null) throw failure;
			if (bytes == null) {
				throw new EthSourceException(
						EthSourceException.Reason.MALFORMED);
			}
			return bytes.clone();
		}
	}

	final class Nonces {

		public final BigInteger pending;
		public final BigInteger pendingLow;
		public final BigInteger latestLow;
		public final BigInteger latestHigh;

		public Nonces(BigInteger pending, BigInteger latestLow,
				BigInteger latestHigh) {
			this(pending, pending, latestLow, latestHigh);
		}

		public Nonces(BigInteger pending, BigInteger pendingLow,
				BigInteger latestLow, BigInteger latestHigh) {
			if (pending.signum() < 0 || latestLow.signum() < 0
					|| latestHigh.compareTo(latestLow) < 0
					|| pendingLow.signum() < 0
					|| pendingLow.compareTo(pending) > 0) {
				throw new IllegalArgumentException("nonces");
			}
			this.pending = pending;
			this.pendingLow = pendingLow;
			this.latestLow = latestLow;
			this.latestHigh = latestHigh;
		}
	}

	final class Fees {

		public final BigInteger baseFee;
		public final BigInteger normalTip;
		public final BigInteger fastTip;
		public final boolean disagree;

		public Fees(BigInteger baseFee, BigInteger normalTip,
				BigInteger fastTip, boolean disagree) {
			if (baseFee.signum() < 0 || normalTip.signum() < 0
					|| fastTip.signum() < 0) {
				throw new IllegalArgumentException("fees");
			}
			this.baseFee = baseFee;
			this.normalTip = normalTip;
			this.fastTip = fastTip.max(normalTip);
			this.disagree = disagree;
		}
	}

	final class Log {

		public final EthAddress address;
		public final List<byte[]> topics;
		public final byte[] data;
		public final byte[] txHash;
		public final long logIndex;
		public final BigInteger blockNumber;

		public Log(EthAddress address, List<byte[]> topics, byte[] data,
				byte[] txHash, long logIndex, BigInteger blockNumber) {
			if (txHash.length != Keccak.HASH_LENGTH || logIndex < 0
					|| blockNumber.signum() < 0) {
				throw new IllegalArgumentException("log");
			}
			List<byte[]> copy = new ArrayList<>();
			for (byte[] t : topics) copy.add(t.clone());
			this.address = address;
			this.topics = Collections.unmodifiableList(copy);
			this.data = data.clone();
			this.txHash = txHash.clone();
			this.logIndex = logIndex;
			this.blockNumber = blockNumber;
		}
	}

	final class Received {

		private final byte[] txHash;
		private final byte[] blockHash;
		public final BigInteger block;
		public final EthAddress from;
		public final BigInteger value;

		public Received(byte[] txHash, byte[] blockHash, BigInteger block,
				EthAddress from, BigInteger value) {
			if (txHash.length != Keccak.HASH_LENGTH
					|| blockHash.length != Keccak.HASH_LENGTH
					|| block.signum() < 0 || value.signum() <= 0
					|| value.bitLength() > 256) {
				throw new IllegalArgumentException("received");
			}
			this.txHash = txHash.clone();
			this.blockHash = blockHash.clone();
			this.block = block;
			this.from = from;
			this.value = value;
		}

		public byte[] txHash() {
			return txHash.clone();
		}

		public byte[] blockHash() {
			return blockHash.clone();
		}
	}

	final class BlockMoves {

		public final List<Received> received;
		private final List<byte[]> sent;

		public BlockMoves(List<Received> received, List<byte[]> sent) {
			List<byte[]> copy = new ArrayList<>();
			for (byte[] h : sent) {
				if (h.length != Keccak.HASH_LENGTH) {
					throw new IllegalArgumentException("sent");
				}
				copy.add(h.clone());
			}
			this.received = Collections.unmodifiableList(
					new ArrayList<>(received));
			this.sent = copy;
		}

		public List<byte[]> sent() {
			List<byte[]> out = new ArrayList<>();
			for (byte[] h : sent) out.add(h.clone());
			return out;
		}
	}

	final class Receipt {

		public final byte[] txHash;
		public final int status;
		public final BigInteger blockNumber;
		public final byte[] blockHash;
		public final BigInteger gasUsed;
		public final BigInteger effectiveGasPrice;
		public final List<Log> logs;

		public Receipt(byte[] txHash, int status, BigInteger blockNumber,
				byte[] blockHash, BigInteger gasUsed,
				BigInteger effectiveGasPrice, List<Log> logs) {
			if (txHash.length != Keccak.HASH_LENGTH
					|| blockHash.length != Keccak.HASH_LENGTH
					|| (status != 0 && status != 1)
					|| blockNumber.signum() < 0 || gasUsed.signum() < 0
					|| effectiveGasPrice.signum() < 0) {
				throw new IllegalArgumentException("receipt");
			}
			this.txHash = txHash.clone();
			this.status = status;
			this.blockNumber = blockNumber;
			this.blockHash = blockHash.clone();
			this.gasUsed = gasUsed;
			this.effectiveGasPrice = effectiveGasPrice;
			this.logs = Collections.unmodifiableList(new ArrayList<>(logs));
		}

		public BigInteger feePaid() {
			return gasUsed.multiply(effectiveGasPrice);
		}
	}

	final class Broadcast {

		public enum Outcome {
			ACCEPTED,
			NOT_SENT,
			UNCERTAIN
		}

		public final Outcome outcome;
		@Nullable
		private final byte[] echoedHash;

		public Broadcast(Outcome outcome, @Nullable byte[] echoedHash) {
			this.outcome = outcome;
			this.echoedHash = echoedHash == null ? null : echoedHash.clone();
		}

		@Nullable
		public byte[] echoedHash() {
			return echoedHash == null ? null : echoedHash.clone();
		}
	}
}
