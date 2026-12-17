package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapAsset {

	public static final String RUNE_POOL = "THOR.RUNE";
	public static final int MAX_NAME = 96;
	private static final Pattern NAME = Pattern.compile(
			"^([A-Z]{2,8})\\.([A-Z0-9]{1,24})(?:-([A-Z0-9]{1,64}))?$");
	private static final Pattern EVM_CONTRACT =
			Pattern.compile("^0X[0-9A-F]{40}$");
	private static final Pattern HEX_TAIL = Pattern.compile("^[0-9A-F]{1,40}$");
	private static final Pattern PLAIN_TAIL =
			Pattern.compile("^[0-9A-Z]{1,64}$");
	private static final String[][] NODE_CODES = {
			{RUNE_POOL, "R"}, {"BTC.BTC", "B"}, {"ETH.ETH", "E"},
			{"GAIA.ATOM", "G"}, {"DOGE.DOGE", "D"}, {"LTC.LTC", "L"},
			{"BCH.BCH", "C"}, {"AVAX.AVAX", "A"}, {"BSC.BNB", "S"},
			{"BASE.ETH", "F"}, {"XRP.XRP", "X"}, {"TRON.TRX", "TR"},
			{"SOL.SOL", "O"}, {"ZEC.ZEC", "Z"}};

	public final String chain;
	public final String symbol;
	public final String contract;
	@Nullable
	public final ThorAsset own;
	public final int decimals;
	private final String pool;

	private SwapAsset(String chain, String symbol, String contract,
			@Nullable ThorAsset own, int decimals, String pool) {
		this.chain = chain;
		this.symbol = symbol;
		this.contract = contract;
		this.own = own;
		this.decimals = decimals;
		this.pool = pool;
	}

	public static SwapAsset of(ThorAsset a) {
		return new SwapAsset(a.chain, a.symbol,
				a.isToken() ? a.contractHexUpper() : "", a, a.decimals, a.pool());
	}

	public static SwapAsset rune() {
		return new SwapAsset("THOR", "RUNE", "", null,
				ThorAsset.THOR_DECIMALS, RUNE_POOL);
	}

	@Nullable
	public static SwapAsset parse(String name) {
		if (name.length() > MAX_NAME) return null;
		Matcher m = NAME.matcher(name);
		if (!m.matches()) return null;
		for (ThorAsset a : ThorAsset.values()) {
			if (a.pool().equals(name)) return of(a);
		}
		String contract = m.group(3);
		return new SwapAsset(m.group(1), m.group(2),
				contract == null ? "" : contract, null,
				ThorAsset.THOR_DECIMALS, name);
	}

	public String pool() {
		return pool;
	}

	public boolean isRune() {
		return RUNE_POOL.equals(pool);
	}

	public boolean isToken() {
		return !contract.isEmpty();
	}

	@Nullable
	public SwapChain chainInfo() {
		return SwapChain.of(chain);
	}

	public boolean supported() {
		SwapChain c = chainInfo();
		if (c == null) return false;
		if (own != null) return true;
		if (c.evm() && isToken()) return EVM_CONTRACT.matcher(contract).matches();
		return true;
	}

	public String contractId() {
		SwapChain c = chainInfo();
		if (c != null && c.evm() && contract.startsWith("0X")) {
			return contract.substring(2);
		}
		return contract;
	}

	boolean tail(String suffix) {
		SwapChain c = chainInfo();
		Pattern p = c != null && c.evm() ? HEX_TAIL : PLAIN_TAIL;
		return suffix.length() >= ThorMemo.MIN_SUFFIX
				&& p.matcher(suffix).matches()
				&& contractId().endsWith(suffix);
	}

	String nodeCode() {
		for (String[] code : NODE_CODES) {
			if (code[0].equals(pool)) return code[1];
		}
		return "";
	}

	public String head() {
		return chain + "." + symbol;
	}

	public String contractLower() {
		return contract.toLowerCase(Locale.ROOT);
	}

	public BigInteger fromThorFloor(BigInteger thor) {
		ThorAsset a = own;
		if (a != null) return a.fromThorFloor(thor);
		if (thor.signum() < 0) throw new IllegalArgumentException("amount");
		return thor;
	}

	@Override
	public boolean equals(@Nullable Object o) {
		return o instanceof SwapAsset && pool.equals(((SwapAsset) o).pool);
	}

	@Override
	public int hashCode() {
		return pool.hashCode();
	}

	@Override
	public String toString() {
		return pool;
	}
}
