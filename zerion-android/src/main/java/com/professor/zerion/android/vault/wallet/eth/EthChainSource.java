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

	final class Nonces {

		public final BigInteger pending;
		public final BigInteger latestLow;
		public final BigInteger latestHigh;

		public Nonces(BigInteger pending, BigInteger latestLow,
				BigInteger latestHigh) {
			if (pending.signum() < 0 || latestLow.signum() < 0
					|| latestHigh.compareTo(latestLow) < 0) {
				throw new IllegalArgumentException("nonces");
			}
			this.pending = pending;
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
