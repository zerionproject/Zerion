package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthBalances {

	private final Map<WalletBalanceCache.Asset, BigInteger> amounts;
	private final Set<WalletBalanceCache.Asset> unconfirmed;
	@Nullable
	public final BigInteger block;
	public final long at;
	private final Map<WalletBalanceCache.Asset, Long> times;

	public EthBalances(Map<WalletBalanceCache.Asset, BigInteger> amounts,
			Set<WalletBalanceCache.Asset> unconfirmed,
			@Nullable BigInteger block, long at) {
		this(amounts, unconfirmed, block, at, Collections.emptyMap());
	}

	public EthBalances(Map<WalletBalanceCache.Asset, BigInteger> amounts,
			Set<WalletBalanceCache.Asset> unconfirmed,
			@Nullable BigInteger block, long at,
			Map<WalletBalanceCache.Asset, Long> times) {
		Map<WalletBalanceCache.Asset, BigInteger> copy =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: amounts.entrySet()) {
			BigInteger v = e.getValue();
			if (v.signum() < 0 || v.bitLength() > 256) {
				throw new IllegalArgumentException("balance");
			}
			copy.put(e.getKey(), v);
		}
		Set<WalletBalanceCache.Asset> u =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		u.addAll(unconfirmed);
		this.amounts = Collections.unmodifiableMap(copy);
		this.unconfirmed = Collections.unmodifiableSet(u);
		this.block = block;
		this.at = at;
		Map<WalletBalanceCache.Asset, Long> t =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Map.Entry<WalletBalanceCache.Asset, Long> e : times.entrySet()) {
			if (copy.containsKey(e.getKey()) && e.getValue() > 0) {
				t.put(e.getKey(), e.getValue());
			}
		}
		this.times = Collections.unmodifiableMap(t);
	}

	public long seenAt(WalletBalanceCache.Asset asset) {
		Long t = times.get(asset);
		return t == null ? at : t;
	}

	public long oldestAt() {
		long oldest = 0;
		for (WalletBalanceCache.Asset a : amounts.keySet()) {
			long t = seenAt(a);
			if (t > 0 && (oldest == 0 || t < oldest)) oldest = t;
		}
		return oldest == 0 ? at : oldest;
	}

	public static EthBalances none() {
		return new EthBalances(Collections.emptyMap(), Collections.emptySet(),
				null, 0);
	}

	public static EthBalances fromSeen(WalletBalanceCache.Seen seen) {
		Map<WalletBalanceCache.Asset, BigInteger> m = seen.assets();
		return new EthBalances(m, m.keySet(), null, seen.at);
	}

	public Map<WalletBalanceCache.Asset, BigInteger> amounts() {
		return amounts;
	}

	@Nullable
	public BigInteger get(WalletBalanceCache.Asset asset) {
		return amounts.get(asset);
	}

	public BigInteger getOrZero(WalletBalanceCache.Asset asset) {
		BigInteger v = amounts.get(asset);
		return v == null ? BigInteger.ZERO : v;
	}

	public boolean isEmpty() {
		return amounts.isEmpty();
	}

	public boolean isConfirmed(WalletBalanceCache.Asset asset) {
		return amounts.containsKey(asset) && !unconfirmed.contains(asset);
	}

	public boolean allConfirmed() {
		return !amounts.isEmpty() && unconfirmed.isEmpty();
	}

	public Set<WalletBalanceCache.Asset> unconfirmed() {
		return unconfirmed;
	}

	public EthBalances without(Set<WalletBalanceCache.Asset> hidden) {
		if (hidden.isEmpty()) return this;
		Map<WalletBalanceCache.Asset, BigInteger> kept =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		Set<WalletBalanceCache.Asset> open =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: amounts.entrySet()) {
			if (e.getKey() == WalletBalanceCache.Asset.ETH
					|| !hidden.contains(e.getKey())) {
				kept.put(e.getKey(), e.getValue());
				if (unconfirmed.contains(e.getKey())) open.add(e.getKey());
			}
		}
		if (kept.size() == amounts.size()) return this;
		return new EthBalances(kept, open, block, at, times);
	}

	public EthBalances confirmedOnly() {
		if (unconfirmed.isEmpty()) return this;
		Map<WalletBalanceCache.Asset, BigInteger> kept =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: amounts.entrySet()) {
			if (!unconfirmed.contains(e.getKey())) {
				kept.put(e.getKey(), e.getValue());
			}
		}
		return new EthBalances(kept, Collections.emptySet(), block, at, times);
	}

	public EthBalances asUnconfirmed() {
		return new EthBalances(amounts, amounts.keySet(), block, at, times);
	}

	public boolean remember(WalletBalanceCache cache, String walletId) {
		if (amounts.isEmpty() || !unconfirmed.isEmpty()) return false;
		return cache.remember(walletId, amounts);
	}

	public static BigInteger worstCaseTokenFee(BigInteger maxFeePerGas) {
		return EthSendPlan.GAS_TOKEN_CAP.multiply(maxFeePerGas);
	}

	public boolean needsGasForTokens(BigInteger maxFeePerGas) {
		boolean holdsTokens = false;
		for (Map.Entry<WalletBalanceCache.Asset, BigInteger> e
				: amounts.entrySet()) {
			if (e.getKey() != WalletBalanceCache.Asset.ETH
					&& e.getValue().signum() > 0) {
				holdsTokens = true;
			}
		}
		return holdsTokens && getOrZero(WalletBalanceCache.Asset.ETH)
				.compareTo(worstCaseTokenFee(maxFeePerGas)) < 0;
	}
}
