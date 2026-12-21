package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Locale;

import javax.annotation.Nullable;

@NotNullByDefault
public enum ThorAsset {

	BTC("BTC", "BTC", 8, null),
	ETH("ETH", "ETH", 18, WalletBalanceCache.Asset.ETH),
	DAI(EthTokens.DAI),
	USDT(EthTokens.USDT),
	USDC(EthTokens.USDC);

	public static final int THOR_DECIMALS = 8;
	public static final String CHAIN_BTC = "BTC";
	public static final String CHAIN_ETH = "ETH";

	public final String chain;
	public final String symbol;
	@Nullable
	public final EthAddress contract;
	public final int decimals;
	@Nullable
	public final WalletBalanceCache.Asset ethAsset;

	ThorAsset(String chain, String symbol, int decimals,
			@Nullable WalletBalanceCache.Asset ethAsset) {
		this.chain = chain;
		this.symbol = symbol;
		this.contract = null;
		this.decimals = decimals;
		this.ethAsset = ethAsset;
	}

	ThorAsset(EthTokens.Token token) {
		this.chain = CHAIN_ETH;
		this.symbol = token.symbol;
		this.contract = token.contract;
		this.decimals = token.decimals;
		this.ethAsset = token.asset;
	}

	public boolean onEthereum() {
		return CHAIN_ETH.equals(chain);
	}

	public boolean isToken() {
		return contract != null;
	}

	@Nullable
	public EthTokens.Token token() {
		return ethAsset == null || contract == null ? null
				: EthTokens.forAsset(ethAsset);
	}

	public String contractHexUpper() {
		EthAddress c = contract;
		if (c == null) return "";
		return "0X" + c.toLowerHex().substring(2).toUpperCase(Locale.ROOT);
	}

	public String pool() {
		if (contract == null) return chain + "." + symbol;
		return chain + "." + symbol + "-" + contractHexUpper();
	}

	public BigInteger roundDown(BigInteger atomic) {
		if (atomic.signum() < 0) throw new IllegalArgumentException("amount");
		if (decimals <= THOR_DECIMALS) return atomic;
		BigInteger unit = BigInteger.TEN.pow(decimals - THOR_DECIMALS);
		return atomic.subtract(atomic.mod(unit));
	}

	public BigInteger to1e8(BigInteger atomic) {
		if (atomic.signum() < 0) throw new IllegalArgumentException("amount");
		if (decimals == THOR_DECIMALS) return atomic;
		if (decimals < THOR_DECIMALS) {
			return atomic.multiply(BigInteger.TEN.pow(THOR_DECIMALS - decimals));
		}
		BigInteger[] qr = atomic.divideAndRemainder(
				BigInteger.TEN.pow(decimals - THOR_DECIMALS));
		if (qr[1].signum() != 0) throw new IllegalArgumentException("precision");
		return qr[0];
	}

	public BigInteger fromThorExact(BigInteger thor) {
		if (thor.signum() < 0) throw new IllegalArgumentException("amount");
		if (decimals == THOR_DECIMALS) return thor;
		if (decimals > THOR_DECIMALS) {
			return thor.multiply(BigInteger.TEN.pow(decimals - THOR_DECIMALS));
		}
		BigInteger[] qr = thor.divideAndRemainder(
				BigInteger.TEN.pow(THOR_DECIMALS - decimals));
		if (qr[1].signum() != 0) throw new IllegalArgumentException("precision");
		return qr[0];
	}

	public BigInteger fromThorFloor(BigInteger thor) {
		if (thor.signum() < 0) throw new IllegalArgumentException("amount");
		if (decimals >= THOR_DECIMALS) {
			return thor.multiply(BigInteger.TEN.pow(decimals - THOR_DECIMALS));
		}
		return thor.divide(BigInteger.TEN.pow(THOR_DECIMALS - decimals));
	}

	@Nullable
	public static ThorAsset forEthAsset(WalletBalanceCache.Asset asset) {
		for (ThorAsset a : values()) if (a.ethAsset == asset) return a;
		return null;
	}

	@Nullable
	public static ThorAsset forPool(String pool) {
		for (ThorAsset a : values()) {
			if (a.pool().equalsIgnoreCase(pool)) return a;
		}
		return null;
	}
}
