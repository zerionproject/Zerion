package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthTokens {

	public static final String DAI_CONTRACT =
			"0x6B175474E89094C44Da98b954EedeAC495271d0F";
	public static final String USDT_CONTRACT =
			"0xdAC17F958D2ee523a2206206994597C13D831ec7";
	public static final String USDC_CONTRACT =
			"0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48";

	public static final String TRANSFER_EVENT =
			"Transfer(address,address,uint256)";
	public static final String APPROVAL_EVENT =
			"Approval(address,address,uint256)";
	public static final String TRANSFER_TOPIC_HEX =
			"ddf252ad1be2c89b69c2b068fc378daa952ba7f163c4a11628f55a4df523b3ef";
	public static final String APPROVAL_TOPIC_HEX =
			"8c5be1e5ebec7d5bd14f71427d1e84f3dd0314c0f7b2291e5b200ac8c7c3b925";

	private static final int MAX_INTEGER_DIGITS = 30;
	private static final Pattern AMOUNT =
			Pattern.compile("^(0|[1-9][0-9]*)(\\.[0-9]+)?$");

	public static final class Token {

		public final WalletBalanceCache.Asset asset;
		public final String symbol;
		public final EthAddress contract;
		public final int decimals;
		public final boolean enabled;
		public final boolean resetApprovalFirst;
		public final boolean issuerControls;
		public final boolean addedLater;

		private Token(WalletBalanceCache.Asset asset, String symbol,
				String contract, int decimals, boolean enabled,
				boolean resetApprovalFirst, boolean issuerControls,
				boolean addedLater) {
			if (asset.decimals != decimals || !asset.symbol.equals(symbol)) {
				throw new IllegalStateException("token table");
			}
			if (EthAddress.form(contract) != EthAddress.Form.CHECKSUMMED) {
				throw new IllegalStateException("token contract");
			}
			this.asset = asset;
			this.symbol = symbol;
			this.contract = EthAddress.parse(contract);
			this.decimals = decimals;
			this.enabled = enabled;
			this.resetApprovalFirst = resetApprovalFirst;
			this.issuerControls = issuerControls;
			this.addedLater = addedLater;
		}

		public BigInteger parseAmount(String text) {
			return EthTokens.parseAmount(text, decimals);
		}

		public String format(BigInteger atomic) {
			return EthTokens.format(atomic, decimals);
		}

		public BigInteger dustFloor() {
			return BigInteger.TEN.pow(decimals - 1);
		}
	}

	public static final Token DAI = new Token(WalletBalanceCache.Asset.DAI,
			"DAI", DAI_CONTRACT, 18, true, false, false, false);
	public static final Token USDT = new Token(WalletBalanceCache.Asset.USDT,
			"USDT", USDT_CONTRACT, 6, true, true, true, false);
	public static final Token USDC = new Token(WalletBalanceCache.Asset.USDC,
			"USDC", USDC_CONTRACT, 6, true, false, true, true);

	private static final List<Token> ALL =
			Collections.unmodifiableList(Arrays.asList(DAI, USDT, USDC));

	private static final byte[] TRANSFER_TOPIC =
			pinnedTopic(TRANSFER_EVENT, TRANSFER_TOPIC_HEX);
	private static final byte[] APPROVAL_TOPIC =
			pinnedTopic(APPROVAL_EVENT, APPROVAL_TOPIC_HEX);

	private EthTokens() {
	}

	private static byte[] pinnedTopic(String event, String hex) {
		byte[] computed = Keccak.hash(event.getBytes(
				java.nio.charset.StandardCharsets.US_ASCII));
		if (!org.bouncycastle.util.encoders.Hex.toHexString(computed)
				.equals(hex)) {
			throw new IllegalStateException("event topic");
		}
		return computed;
	}

	public static byte[] transferTopic() {
		return TRANSFER_TOPIC.clone();
	}

	public static byte[] approvalTopic() {
		return APPROVAL_TOPIC.clone();
	}

	public static List<Token> all() {
		return ALL;
	}

	public static List<Token> enabled() {
		List<Token> out = new ArrayList<>();
		for (Token t : ALL) if (t.enabled) out.add(t);
		return Collections.unmodifiableList(out);
	}

	public static List<Token> shown(Set<WalletBalanceCache.Asset> hidden) {
		List<Token> out = new ArrayList<>();
		for (Token t : ALL) {
			if (t.enabled && !hidden.contains(t.asset)) out.add(t);
		}
		return Collections.unmodifiableList(out);
	}

	public static boolean hideable(WalletBalanceCache.Asset asset) {
		if (asset == WalletBalanceCache.Asset.ETH) return false;
		Token t = forAsset(asset);
		return t != null && t.enabled;
	}

	@Nullable
	public static Token byContract(EthAddress contract) {
		for (Token t : ALL) if (t.contract.equals(contract)) return t;
		return null;
	}

	@Nullable
	public static Token forAsset(WalletBalanceCache.Asset asset) {
		for (Token t : ALL) if (t.asset == asset) return t;
		return null;
	}

	public static boolean isPinnedContract(EthAddress address) {
		return byContract(address) != null;
	}

	public enum Verdict {
		OK,
		MISMATCH,
		UNKNOWN
	}

	public static boolean verify(Token token, EthChainSource source) {
		return check(token, source) == Verdict.OK;
	}

	public static Verdict check(Token token, EthChainSource source) {
		if (!token.enabled) return Verdict.MISMATCH;
		try {
			List<EthChainSource.Answer> got = source.readAll(
					checkQueries(token, source.head()));
			if (got.size() != 3) return Verdict.UNKNOWN;
			return check(token, got.get(0), got.get(1), got.get(2));
		} catch (EthSourceException e) {
			return verdictFor(e);
		} catch (RuntimeException e) {
			return Verdict.MISMATCH;
		}
	}

	public static List<EthChainSource.Query> checkQueries(Token token,
			BigInteger block) {
		List<EthChainSource.Query> out = new ArrayList<>();
		out.add(EthChainSource.Query.code(token.contract, block));
		out.add(EthChainSource.Query.call(token.contract,
				Erc20Calls.decimals(), block));
		out.add(EthChainSource.Query.call(token.contract, Erc20Calls.symbol(),
				block));
		return out;
	}

	public static Verdict check(Token token, EthChainSource.Answer code,
			EthChainSource.Answer decimals, EthChainSource.Answer symbol) {
		if (!token.enabled) return Verdict.MISMATCH;
		try {
			return matches(token, code.bytes(), decimals.bytes(),
					symbol.bytes());
		} catch (EthSourceException e) {
			return verdictFor(e);
		} catch (RuntimeException e) {
			return Verdict.MISMATCH;
		}
	}

	private static Verdict matches(Token token, byte[] code, byte[] decimals,
			byte[] symbol) {
		try {
			if (code.length == 0) return Verdict.MISMATCH;
			if (Abi.decodeUint8(decimals) != token.decimals) {
				return Verdict.MISMATCH;
			}
			return Abi.decodeAsciiString(symbol).equals(token.symbol)
					? Verdict.OK : Verdict.MISMATCH;
		} catch (EthDecodeException | RuntimeException e) {
			return Verdict.MISMATCH;
		}
	}

	private static Verdict verdictFor(EthSourceException e) {
		return e.reason() == EthSourceException.Reason.UNREACHABLE
				? Verdict.UNKNOWN : Verdict.MISMATCH;
	}

	public static BigInteger parseAmount(String text, int decimals) {
		String t = text.trim();
		if (!AMOUNT.matcher(t).matches()) {
			throw new IllegalArgumentException("amount");
		}
		int dot = t.indexOf('.');
		String whole = dot < 0 ? t : t.substring(0, dot);
		String fraction = dot < 0 ? "" : t.substring(dot + 1);
		if (whole.length() > MAX_INTEGER_DIGITS) {
			throw new IllegalArgumentException("amount");
		}
		if (fraction.length() > decimals) {
			throw new IllegalArgumentException("decimals");
		}
		BigInteger out = new BigDecimal(t).movePointRight(decimals)
				.toBigIntegerExact();
		if (out.signum() < 0 || out.bitLength() > 256) {
			throw new IllegalArgumentException("amount");
		}
		return out;
	}

	public static String format(BigInteger atomic, int decimals) {
		if (atomic.signum() < 0) throw new IllegalArgumentException("amount");
		BigDecimal d = new BigDecimal(atomic).movePointLeft(decimals)
				.stripTrailingZeros();
		if (d.scale() < 0) d = d.setScale(0);
		return d.toPlainString();
	}
}
