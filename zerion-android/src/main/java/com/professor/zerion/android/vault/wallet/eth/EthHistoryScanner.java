package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthHistoryScanner {

	public static final BigInteger MAX_SPAN = BigInteger.valueOf(10_000);

	private EthHistoryScanner() {
	}

	public static EthHistory scan(EthHistory history, EthJournal journal,
			EthChainSource source, EthAddress own,
			List<EthTokens.Token> tokens) throws EthSourceException {
		BigInteger head = source.head();
		EthHistory h = history.startBlock == null ? history.withStart(head)
				: history;
		BigInteger start = h.startBlock;
		if (start == null) throw new EthSourceException(
				EthSourceException.Reason.MALFORMED);
		BigInteger from = h.scannedTo == null ? start
				: h.scannedTo.add(BigInteger.ONE);
		if (from.compareTo(head) > 0) return h;
		BigInteger to = head.min(from.add(MAX_SPAN).subtract(BigInteger.ONE));
		List<EthAddress> contracts = new ArrayList<>();
		for (EthTokens.Token t : tokens) contracts.add(t.contract);
		List<EthHistory.Entry> added = new ArrayList<>();
		if (!contracts.isEmpty()) {
			for (EthChainSource.Log log : source.transferLogs(contracts, null,
					own, from, to)) {
				Parsed p = parse(log, contracts, from, to);
				if (!p.to.equals(own)) throw malformed();
				if (p.amount.signum() == 0 || p.from.equals(own)) continue;
				added.add(new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
						p.token.asset, p.amount, p.from, log.txHash,
						log.logIndex, log.blockNumber, log.blockNumber));
			}
			for (EthChainSource.Log log : source.transferLogs(contracts, own,
					null, from, to)) {
				Parsed p = parse(log, contracts, from, to);
				if (!p.from.equals(own)) throw malformed();
				if (p.amount.signum() == 0 || p.to.equals(own)) continue;
				if (journal.find(log.txHash) != null) continue;
				added.add(new EthHistory.Entry(
						EthHistory.Kind.TOKEN_OUT_OTHER, p.token.asset,
						p.amount, p.to, log.txHash, log.logIndex,
						log.blockNumber, log.blockNumber));
			}
		}
		BigInteger baseBlock = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (!journal.hasUnmined()) {
			BigInteger balance = source.balance(own, to);
			if (baseBlock == null || baseWei == null) {
				baseBlock = to;
				baseWei = balance;
			} else if (to.compareTo(baseBlock) > 0) {
				BigInteger spent = spentBetween(journal, baseBlock, to);
				if (spent != null) {
					BigInteger increase = balance.subtract(baseWei).add(spent);
					if (increase.signum() > 0) {
						added.add(new EthHistory.Entry(EthHistory.Kind.ETH_IN,
								WalletBalanceCache.Asset.ETH, increase, null,
								null, -1, baseBlock.add(BigInteger.ONE), to));
					}
					baseBlock = to;
					baseWei = balance;
				}
			}
		}
		return h.advanced(to, baseBlock, baseWei, added);
	}

	@Nullable
	static BigInteger spentBetween(EthJournal journal, BigInteger after,
			BigInteger upTo) {
		BigInteger spent = BigInteger.ZERO;
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.included() || r.block == null) continue;
			if (r.block.compareTo(after) <= 0 || r.block.compareTo(upTo) > 0) {
				continue;
			}
			if (r.feePaid == null) return null;
			BigInteger value = r.outcome == EthJournal.Outcome.FAILED
					? BigInteger.ZERO : r.value;
			spent = spent.add(value).add(r.feePaid);
		}
		return spent;
	}

	private static final class Parsed {

		final EthTokens.Token token;
		final EthAddress from;
		final EthAddress to;
		final BigInteger amount;

		Parsed(EthTokens.Token token, EthAddress from, EthAddress to,
				BigInteger amount) {
			this.token = token;
			this.from = from;
			this.to = to;
			this.amount = amount;
		}
	}

	private static Parsed parse(EthChainSource.Log log,
			List<EthAddress> contracts, BigInteger from, BigInteger to)
			throws EthSourceException {
		if (!contracts.contains(log.address)) throw malformed();
		EthTokens.Token token = EthTokens.byContract(log.address);
		if (token == null) throw malformed();
		if (log.blockNumber.compareTo(from) < 0
				|| log.blockNumber.compareTo(to) > 0) {
			throw malformed();
		}
		if (log.topics.size() != 3) throw malformed();
		if (!Arrays.equals(log.topics.get(0), EthTokens.transferTopic())) {
			throw malformed();
		}
		try {
			EthAddress sender = topicAddress(log.topics.get(1));
			EthAddress recipient = topicAddress(log.topics.get(2));
			BigInteger amount = Abi.decodeUint256(log.data);
			return new Parsed(token, sender, recipient, amount);
		} catch (EthDecodeException e) {
			throw malformed();
		}
	}

	static EthAddress topicAddress(byte[] topic) throws EthDecodeException {
		return Abi.decodeAddress(topic);
	}

	private static EthSourceException malformed() {
		return new EthSourceException(EthSourceException.Reason.MALFORMED);
	}
}
