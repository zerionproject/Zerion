package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
		EthChainSource.Nonces nonces = source.nonces(own,
				journal.unconsumedNonces());
		Set<BigInteger> watchedNonces = new HashSet<>();
		for (EthJournal.Record r : journal.watched()) watchedNonces.add(r.nonce);
		Map<String, Reading> readings = new HashMap<>();
		for (EthJournal.Record r : journal.records()) {
			if (watchedNonces.contains(r.nonce)) {
				readings.put(r.hashHex(), read(source, r));
			}
		}
		EthJournal j = journal;
		for (EthJournal.Record r : journal.records()) {
			Reading reading = readings.get(r.hashHex());
			if (reading == null) continue;
			EthJournal.Record next = apply(r, reading, own, head, finalized,
					now);
			if (next != r) j = j.put(next);
		}
		for (EthJournal.Record r : j.records()) {
			if (r.state != EthJournal.State.REPLACED || !r.watched()) continue;
			EthJournal.Record winner = r.replacedBy == null ? null
					: j.find(r.replacedBy);
			if (winner != null && !winner.state.included()) {
				j = j.put(r.unmined(EthJournal.State.SENT, now));
			}
		}
		for (EthJournal.Record r : j.records()) {
			if (!readings.containsKey(r.hashHex())) continue;
			Reading reading = readings.get(r.hashHex());
			boolean candidate = r.state.unmined()
					|| (r.state == EthJournal.State.DROPPED && r.watched());
			if (!candidate || reading == null || reading.seen != Seen.ABSENT) {
				continue;
			}
			EthJournal.Record winner = includedSibling(j, r);
			if (winner != null) {
				j = j.put(r.replacedBy(winner.txHash, head, now));
				continue;
			}
			Group g = group(j, r.nonce, readings);
			if (r.state == EthJournal.State.DROPPED) {
				if (g == Group.ALL_ABSENT
						&& nonces.latestHigh.compareTo(r.nonce) <= 0) {
					j = j.put(r.unmined(EthJournal.State.SENT, now));
				}
				continue;
			}
			boolean consumed = nonces.latestLow.compareTo(r.nonce) > 0;
			if (g == Group.ALL_ABSENT && consumed) {
				if (r.watchBlock == null || r.watchBlock.compareTo(head) > 0) {
					j = j.put(r.dropCandidate(head, now));
				} else if (head.subtract(r.watchBlock).compareTo(
						BigInteger.valueOf(CONFIRMATIONS)) >= 0) {
					j = j.put(r.dropped(head, now));
				}
			} else if (r.watchBlock != null && (g == Group.CONTRADICTED
					|| nonces.latestHigh.compareTo(r.nonce) <= 0)) {
				j = j.put(r.dropCandidate(null, now));
			}
		}
		for (EthJournal.Record r : j.records()) {
			if (!r.watched() || r.state.active()) continue;
			if (r.state == EthJournal.State.DROPPED) {
				if (r.watchBlock != null
						&& finalized.compareTo(r.watchBlock) >= 0) {
					j = j.put(r.settled(now));
				}
			} else if (r.state == EthJournal.State.REPLACED) {
				EthJournal.Record winner = r.replacedBy == null ? null
						: j.find(r.replacedBy);
				if (winner == null || winner.state == EthJournal.State.FINAL
						|| winner.state == EthJournal.State.FAILED_ONCHAIN) {
					j = j.put(r.settled(now));
				}
			}
		}
		return j;
	}

	static List<byte[]> receiptsRead(EthJournal journal) {
		Set<BigInteger> watchedNonces = new HashSet<>();
		for (EthJournal.Record r : journal.watched()) watchedNonces.add(r.nonce);
		List<byte[]> out = new ArrayList<>();
		for (EthJournal.Record r : journal.records()) {
			if (watchedNonces.contains(r.nonce)) out.add(r.txHash.clone());
		}
		return out;
	}

	private enum Group {
		ALL_ABSENT,
		CONTRADICTED,
		UNKNOWN
	}

	@Nullable
	private static EthJournal.Record includedSibling(EthJournal j,
			EthJournal.Record r) {
		for (EthJournal.Record o : j.withNonce(r.nonce)) {
			if (!o.sameHash(r.txHash) && o.state.included()) return o;
		}
		return null;
	}

	private static Group group(EthJournal j, BigInteger nonce,
			Map<String, Reading> readings) {
		Group result = Group.ALL_ABSENT;
		for (EthJournal.Record o : j.withNonce(nonce)) {
			if (o.state.included()) return Group.CONTRADICTED;
			Reading g = readings.get(o.hashHex());
			if (g == null || g.seen == Seen.UNKNOWN) {
				if (o.state != EthJournal.State.NOT_SENT) result = Group.UNKNOWN;
				continue;
			}
			if (g.seen == Seen.FOUND) return Group.CONTRADICTED;
		}
		return result;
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
		if (r.state == EthJournal.State.FINAL
				|| r.state == EthJournal.State.FAILED_ONCHAIN) {
			return r;
		}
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
			if (r.state == state && r.outcome == outcome
					&& rc.blockNumber.equals(r.block)
					&& Arrays.equals(rc.blockHash, r.blockHash)
					&& rc.feePaid().equals(r.feePaid)) {
				return r;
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
		if (!r.state.unmined()) return false;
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
