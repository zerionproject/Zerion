package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthIncoming {

	private EthIncoming() {
	}

	@Nullable
	static BigInteger eth(EthHistory h, EthJournal journal) {
		EthHistory.Reading seen = h.last().get(WalletBalanceCache.Asset.ETH);
		BigInteger base = h.baselineBlock;
		BigInteger baseWei = h.baselineWei;
		if (seen == null || base == null || baseWei == null
				|| seen.block.compareTo(base) <= 0) {
			return null;
		}
		BigInteger spent = ethSpent(journal, base, seen.block);
		if (spent == null) return null;
		BigInteger increase = seen.amount.subtract(baseWei).add(spent);
		return increase.signum() > 0 ? increase : null;
	}

	@Nullable
	static BigInteger ethSpent(EthJournal journal, BigInteger after,
			BigInteger upTo) {
		if (journal.hasUnmined()) return null;
		BigInteger spent = BigInteger.ZERO;
		for (EthJournal.Record r : journal.records()) {
			if (!r.state.included()) continue;
			BigInteger block = r.block;
			if (block == null) return null;
			if (block.compareTo(after) <= 0 || block.compareTo(upTo) > 0) {
				continue;
			}
			if (r.state == EthJournal.State.INCLUDED) return null;
			BigInteger fee = r.feePaid;
			if (fee == null) return null;
			BigInteger value = r.outcome == EthJournal.Outcome.FAILED
					? BigInteger.ZERO : r.value;
			spent = spent.add(value).add(fee);
		}
		return spent;
	}

	@Nullable
	static BigInteger token(EthHistory h, EthJournal journal,
			WalletBalanceCache.Asset asset, EthHistory.Reading upTo,
			List<EthHistory.Entry> recent) {
		EthHistory.Reading ref = h.refs().get(asset);
		if (asset == WalletBalanceCache.Asset.ETH || ref == null
				|| upTo.block.compareTo(ref.block) <= 0) {
			return null;
		}
		BigInteger out = tokenSpent(journal, asset, ref.block, upTo.block);
		if (out == null) return null;
		BigInteger explained = BigInteger.ZERO;
		Set<String> counted = new HashSet<>();
		for (int pass = 0; pass < 2; pass++) {
			for (EthHistory.Entry e : pass == 0 ? h.entries() : recent) {
				if (e.asset != asset || e.kind == EthHistory.Kind.GAP) continue;
				if (e.toBlock.compareTo(ref.block) <= 0
						|| e.toBlock.compareTo(upTo.block) > 0) {
					continue;
				}
				byte[] hash = e.txHash();
				String key = hash == null ? "p" + e.toBlock
						: Hex.toHexString(hash) + ":" + e.logIndex + ":"
						+ e.kind.name();
				if (!counted.add(key)) continue;
				if (e.kind == EthHistory.Kind.TOKEN_OUT_OTHER) {
					out = out.add(e.amount);
				} else {
					explained = explained.add(e.amount);
				}
			}
		}
		BigInteger rest = upTo.amount.subtract(ref.amount).subtract(explained)
				.add(out);
		return rest.signum() > 0 && rest.bitLength() <= 256 ? rest : null;
	}

	@Nullable
	static BigInteger tokenSpent(EthJournal journal,
			WalletBalanceCache.Asset asset, BigInteger after, BigInteger upTo) {
		BigInteger out = BigInteger.ZERO;
		for (EthJournal.Record r : journal.records()) {
			if (r.asset != asset) continue;
			if (r.kind != EthJournal.Kind.TOKEN_TRANSFER
					&& r.kind != EthJournal.Kind.ROUTER_DEPOSIT) {
				continue;
			}
			if (r.state.unmined()) return null;
			if (!r.state.included()) continue;
			BigInteger block = r.block;
			if (block == null) return null;
			if (block.compareTo(after) <= 0 || block.compareTo(upTo) > 0) {
				continue;
			}
			if (r.state == EthJournal.State.INCLUDED) return null;
			if (r.outcome == EthJournal.Outcome.FAILED) continue;
			if (r.outcome != EthJournal.Outcome.SUCCEEDED) return null;
			out = out.add(r.amount);
		}
		return out;
	}
}
