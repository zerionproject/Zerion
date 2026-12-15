package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthPendingTracker {

	public static final int CONFIRMATIONS = 12;
	public static final long STUCK_AFTER_MS = 30L * 60L * 1000L;
	public static final BigInteger BUMP_NUMERATOR = BigInteger.valueOf(1125);
	public static final BigInteger BUMP_DENOMINATOR = BigInteger.valueOf(1000);

	private enum Seen {
		FOUND,
		ABSENT,
		UNKNOWN
	}

	private static final class Reading {

		final Seen seen;
		@Nullable
		final EthChainSource.Receipt receipt;

		Reading(Seen seen, @Nullable EthChainSource.Receipt receipt) {
			this.seen = seen;
			this.receipt = receipt;
		}
	}

	public static final class Fees {

		public final BigInteger tip;
		public final BigInteger maxFee;

		Fees(BigInteger tip, BigInteger maxFee) {
			this.tip = tip;
			this.maxFee = maxFee;
		}
	}

	private EthPendingTracker() {
	}

	public static EthJournal poll(EthJournal journal, EthChainSource source,
			EthAddress own, long now) throws EthSourceException {
		BigInteger head = source.head();
		BigInteger finalized = source.finalizedBlock();
		EthChainSource.Nonces nonces = source.nonces(own);
		Map<String, Reading> readings = new HashMap<>();
		for (EthJournal.Record r : journal.active()) {
			readings.put(r.hashHex(), read(source, r));
		}
		EthJournal j = journal;
		for (EthJournal.Record r : journal.active()) {
			Reading reading = readings.get(r.hashHex());
			if (reading == null) continue;
			EthJournal.Record next = apply(r, reading, own, head, finalized,
					now);
			if (next != r) j = j.put(next);
		}
		for (EthJournal.Record r : j.records()) {
			if (!r.state.unmined()) continue;
			Reading reading = readings.get(r.hashHex());
			if (reading == null || reading.seen != Seen.ABSENT) continue;
			List<EthJournal.Record> group = j.withNonce(r.nonce);
			EthJournal.Record winner = null;
			for (EthJournal.Record o : group) {
				if (!o.sameHash(r.txHash) && o.state.included()) winner = o;
			}
			if (winner != null) {
				j = j.put(r.replacedBy(winner.txHash, now));
				continue;
			}
			if (nonces.latestLow.compareTo(r.nonce) > 0
					&& allAbsent(group, readings)) {
				j = j.put(r.withState(EthJournal.State.DROPPED, now));
			}
		}
		for (EthJournal.Record r : j.records()) {
			if (r.state != EthJournal.State.REPLACED || r.replacedBy == null) {
				continue;
			}
			EthJournal.Record winner = j.find(r.replacedBy);
			if (winner != null && winner.state.unmined()) {
				j = j.put(r.unmined(EthJournal.State.SENT, now));
			}
		}
		return j;
	}

	private static boolean allAbsent(List<EthJournal.Record> group,
			Map<String, Reading> readings) {
		for (EthJournal.Record o : group) {
			if (o.state.included()) return false;
			if (!o.state.unmined()) continue;
			Reading g = readings.get(o.hashHex());
			if (g == null || g.seen != Seen.ABSENT) return false;
		}
		return true;
	}

	private static Reading read(EthChainSource source, EthJournal.Record r) {
		try {
			EthChainSource.Receipt rc = source.receipt(r.txHash);
			if (rc == null) return new Reading(Seen.ABSENT, null);
			if (!Arrays.equals(rc.txHash, r.txHash)) {
				return new Reading(Seen.UNKNOWN, null);
			}
			return new Reading(Seen.FOUND, rc);
		} catch (EthSourceException | RuntimeException e) {
			return new Reading(Seen.UNKNOWN, null);
		}
	}

	private static EthJournal.Record apply(EthJournal.Record r,
			Reading reading, EthAddress own, BigInteger head,
			BigInteger finalized, long now) {
		EthChainSource.Receipt rc = reading.receipt;
		if (reading.seen == Seen.FOUND && rc != null) {
			boolean wasIncluded = r.state == EthJournal.State.INCLUDED
					|| r.state == EthJournal.State.CONFIRMED;
			if (wasIncluded && (r.blockHash == null
					|| !Arrays.equals(r.blockHash, rc.blockHash)
					|| r.block == null || !r.block.equals(rc.blockNumber))) {
				return r.unmined(EthJournal.State.SENT, now);
			}
			EthJournal.Outcome outcome = rc.status == 0
					? EthJournal.Outcome.FAILED : evidence(r, rc, own);
			EthJournal.State state;
			if (rc.blockNumber.compareTo(finalized) <= 0) {
				state = rc.status == 0 ? EthJournal.State.FAILED_ONCHAIN
						: EthJournal.State.FINAL;
			} else if (head.subtract(rc.blockNumber).add(BigInteger.ONE)
					.compareTo(BigInteger.valueOf(CONFIRMATIONS)) >= 0) {
				state = EthJournal.State.CONFIRMED;
			} else {
				state = EthJournal.State.INCLUDED;
			}
			return r.included(state, rc.blockNumber, rc.blockHash,
					rc.feePaid(), outcome, now);
		}
		if (reading.seen == Seen.ABSENT && (r.state == EthJournal.State.INCLUDED
				|| r.state == EthJournal.State.CONFIRMED)) {
			return r.unmined(EthJournal.State.SENT, now);
		}
		return r;
	}

	static EthJournal.Outcome evidence(EthJournal.Record r,
			EthChainSource.Receipt rc, EthAddress own) {
		switch (r.kind) {
			case ETH_TRANSFER:
			case CANCEL:
				return EthJournal.Outcome.SUCCEEDED;
			case TOKEN_TRANSFER:
				return hasLog(rc, r.to, EthTokens.transferTopic(), own,
						r.counterparty, r.amount)
						? EthJournal.Outcome.SUCCEEDED
						: EthJournal.Outcome.UNCLEAR;
			case APPROVE:
				return hasLog(rc, r.to, EthTokens.approvalTopic(), own,
						r.counterparty, r.amount)
						? EthJournal.Outcome.SUCCEEDED
						: EthJournal.Outcome.UNCLEAR;
			default:
				return EthJournal.Outcome.UNCLEAR;
		}
	}

	private static boolean hasLog(EthChainSource.Receipt rc,
			EthAddress contract, byte[] topic, EthAddress first,
			EthAddress second, BigInteger amount) {
		for (EthChainSource.Log log : rc.logs) {
			if (!log.address.equals(contract) || log.topics.size() != 3) {
				continue;
			}
			if (!Arrays.equals(log.topics.get(0), topic)) continue;
			try {
				if (!Abi.decodeAddress(log.topics.get(1)).equals(first)) {
					continue;
				}
				if (!Abi.decodeAddress(log.topics.get(2)).equals(second)) {
					continue;
				}
				if (Abi.decodeUint256(log.data).equals(amount)) return true;
			} catch (EthDecodeException e) {
				continue;
			}
		}
		return false;
	}

	public static boolean offersReplacement(EthJournal journal,
			EthJournal.Record r) {
		if (r.state != EthJournal.State.SENT
				&& r.state != EthJournal.State.POSSIBLY_SENT) {
			return false;
		}
		for (EthJournal.Record o : journal.withNonce(r.nonce)) {
			if (o.state.included()) return false;
		}
		return true;
	}

	public static boolean isStuck(EthJournal.Record r, long now) {
		return r.state.unmined() && now - r.createdAt >= STUCK_AFTER_MS;
	}

	public static BigInteger bump(BigInteger value) {
		BigInteger[] qr = value.multiply(BUMP_NUMERATOR)
				.divideAndRemainder(BUMP_DENOMINATOR);
		return qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
	}

	public static Fees replacementFees(EthTx original,
			EthChainSource.Fees current) {
		BigInteger tip = bump(original.maxPriorityFeePerGas())
				.max(current.fastTip);
		BigInteger maxFee = bump(original.maxFeePerGas())
				.max(current.baseFee.shiftLeft(1).add(tip));
		return new Fees(tip, maxFee.max(tip));
	}

	public static boolean bumpedEnough(EthTx original, EthTx replacement) {
		return replacement.nonce().equals(original.nonce())
				&& replacement.maxPriorityFeePerGas()
				.compareTo(bump(original.maxPriorityFeePerGas())) >= 0
				&& replacement.maxFeePerGas()
				.compareTo(bump(original.maxFeePerGas())) >= 0;
	}
}
