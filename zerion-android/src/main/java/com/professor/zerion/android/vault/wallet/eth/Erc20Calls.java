package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;

@NotNullByDefault
public final class Erc20Calls {

	public static final String TRANSFER_SIGNATURE = "transfer(address,uint256)";
	public static final String APPROVE_SIGNATURE = "approve(address,uint256)";
	public static final String ALLOWANCE_SIGNATURE =
			"allowance(address,address)";
	public static final String BALANCE_OF_SIGNATURE = "balanceOf(address)";
	public static final String DECIMALS_SIGNATURE = "decimals()";
	public static final String SYMBOL_SIGNATURE = "symbol()";
	public static final String IS_BLACKLISTED_SIGNATURE =
			"isBlackListed(address)";
	public static final String IS_BLACKLISTED_LOWER_SIGNATURE =
			"isBlacklisted(address)";
	public static final String PAUSED_SIGNATURE = "paused()";
	public static final String DEPRECATED_SIGNATURE = "deprecated()";
	public static final String BASIS_POINTS_RATE_SIGNATURE =
			"basisPointsRate()";
	public static final String MAXIMUM_FEE_SIGNATURE = "maximumFee()";
	public static final String UPGRADED_ADDRESS_SIGNATURE =
			"upgradedAddress()";
	public static final String DEPOSIT_WITH_EXPIRY_SIGNATURE =
			"depositWithExpiry(address,address,uint256,string,uint256)";

	public static final String TRANSFER_HEX = "a9059cbb";
	public static final String APPROVE_HEX = "095ea7b3";
	public static final String ALLOWANCE_HEX = "dd62ed3e";
	public static final String BALANCE_OF_HEX = "70a08231";
	public static final String DECIMALS_HEX = "313ce567";
	public static final String SYMBOL_HEX = "95d89b41";
	public static final String IS_BLACKLISTED_HEX = "e47d6060";
	public static final String IS_BLACKLISTED_LOWER_HEX = "fe575a87";
	public static final String PAUSED_HEX = "5c975abb";
	public static final String DEPRECATED_HEX = "0e136b19";
	public static final String BASIS_POINTS_RATE_HEX = "dd644f72";
	public static final String MAXIMUM_FEE_HEX = "35390714";
	public static final String UPGRADED_ADDRESS_HEX = "26976e3f";
	public static final String DEPOSIT_WITH_EXPIRY_HEX = "44bc937b";

	public static final int MAX_MEMO = 250;
	public static final BigInteger MAX_APPROVE_18_DECIMALS =
			BigInteger.ONE.shiftLeft(96).subtract(BigInteger.ONE);
	public static final BigInteger MAX_APPROVE_6_DECIMALS =
			BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);
	public static final BigInteger MAX_EXPIRATION =
			BigInteger.valueOf(0xFFFFFFFFL);
	public static final long MAX_DEPOSIT_WINDOW_SECONDS = 1_200L;
	public static final long MIN_DEPOSIT_WINDOW_SECONDS = 60L;

	private static final byte[] TRANSFER =
			pinned(TRANSFER_SIGNATURE, TRANSFER_HEX);
	private static final byte[] APPROVE =
			pinned(APPROVE_SIGNATURE, APPROVE_HEX);
	private static final byte[] ALLOWANCE =
			pinned(ALLOWANCE_SIGNATURE, ALLOWANCE_HEX);
	private static final byte[] BALANCE_OF =
			pinned(BALANCE_OF_SIGNATURE, BALANCE_OF_HEX);
	private static final byte[] DECIMALS =
			pinned(DECIMALS_SIGNATURE, DECIMALS_HEX);
	private static final byte[] SYMBOL = pinned(SYMBOL_SIGNATURE, SYMBOL_HEX);
	private static final byte[] IS_BLACKLISTED =
			pinned(IS_BLACKLISTED_SIGNATURE, IS_BLACKLISTED_HEX);
	private static final byte[] IS_BLACKLISTED_LOWER =
			pinned(IS_BLACKLISTED_LOWER_SIGNATURE, IS_BLACKLISTED_LOWER_HEX);
	private static final byte[] PAUSED = pinned(PAUSED_SIGNATURE, PAUSED_HEX);
	private static final byte[] DEPRECATED =
			pinned(DEPRECATED_SIGNATURE, DEPRECATED_HEX);
	private static final byte[] BASIS_POINTS_RATE =
			pinned(BASIS_POINTS_RATE_SIGNATURE, BASIS_POINTS_RATE_HEX);
	private static final byte[] MAXIMUM_FEE =
			pinned(MAXIMUM_FEE_SIGNATURE, MAXIMUM_FEE_HEX);
	private static final byte[] UPGRADED_ADDRESS =
			pinned(UPGRADED_ADDRESS_SIGNATURE, UPGRADED_ADDRESS_HEX);
	private static final byte[] DEPOSIT_WITH_EXPIRY =
			pinned(DEPOSIT_WITH_EXPIRY_SIGNATURE, DEPOSIT_WITH_EXPIRY_HEX);

	private static final int TWO_WORD_CALL = 4 + 2 * Abi.WORD;
	private static final int DEPOSIT_HEAD = 5 * Abi.WORD;

	private Erc20Calls() {
	}

	private static byte[] pinned(String signature, String hex) {
		byte[] computed = Abi.selector(signature);
		if (!Arrays.equals(computed, Hex.decode(hex))) {
			throw new IllegalStateException("selector mismatch");
		}
		return computed;
	}

	public static final class Transfer {

		public final EthAddress to;
		public final BigInteger amount;

		Transfer(EthAddress to, BigInteger amount) {
			this.to = to;
			this.amount = amount;
		}
	}

	public static final class Approve {

		public final EthAddress spender;
		public final BigInteger amount;

		Approve(EthAddress spender, BigInteger amount) {
			this.spender = spender;
			this.amount = amount;
		}
	}

	public static final class Deposit {

		public final EthAddress vault;
		public final EthAddress asset;
		public final BigInteger amount;
		public final String memo;
		public final BigInteger expiration;

		Deposit(EthAddress vault, EthAddress asset, BigInteger amount,
				String memo, BigInteger expiration) {
			this.vault = vault;
			this.asset = asset;
			this.amount = amount;
			this.memo = memo;
			this.expiration = expiration;
		}
	}

	public static byte[] transfer(EthAddress to, BigInteger amount) {
		return Abi.call(TRANSFER.clone(), Abi.Arg.address(to),
				Abi.Arg.uint256(amount));
	}

	public static BigInteger maxApprove(int tokenDecimals) {
		if (tokenDecimals == 18) return MAX_APPROVE_18_DECIMALS;
		if (tokenDecimals == 6) return MAX_APPROVE_6_DECIMALS;
		throw new IllegalArgumentException("token decimals");
	}

	public static byte[] approve(EthAddress spender, BigInteger amount,
			BigInteger expected, int tokenDecimals) {
		checkApprove(amount, expected, tokenDecimals);
		return Abi.call(APPROVE.clone(), Abi.Arg.address(spender),
				Abi.Arg.uint256(amount));
	}

	public static byte[] allowance(EthAddress owner, EthAddress spender) {
		return Abi.call(ALLOWANCE.clone(), Abi.Arg.address(owner),
				Abi.Arg.address(spender));
	}

	public static byte[] balanceOf(EthAddress owner) {
		return Abi.call(BALANCE_OF.clone(), Abi.Arg.address(owner));
	}

	public static byte[] decimals() {
		return DECIMALS.clone();
	}

	public static byte[] symbol() {
		return SYMBOL.clone();
	}

	public static byte[] isBlackListed(EthAddress who) {
		return Abi.call(IS_BLACKLISTED.clone(), Abi.Arg.address(who));
	}

	public static byte[] isBlacklisted(EthAddress who) {
		return Abi.call(IS_BLACKLISTED_LOWER.clone(), Abi.Arg.address(who));
	}

	public static byte[] paused() {
		return PAUSED.clone();
	}

	public static byte[] deprecated() {
		return DEPRECATED.clone();
	}

	public static byte[] basisPointsRate() {
		return BASIS_POINTS_RATE.clone();
	}

	public static byte[] maximumFee() {
		return MAXIMUM_FEE.clone();
	}

	public static byte[] upgradedAddress() {
		return UPGRADED_ADDRESS.clone();
	}

	public static byte[] depositWithExpiry(EthAddress vault, EthAddress asset,
			BigInteger amount, String memo, BigInteger expiration) {
		checkDeposit(amount, memo, expiration);
		return Abi.call(DEPOSIT_WITH_EXPIRY.clone(), Abi.Arg.address(vault),
				Abi.Arg.address(asset), Abi.Arg.uint256(amount),
				Abi.Arg.asciiString(memo), Abi.Arg.uint256(expiration));
	}

	public static boolean expiryInWindow(BigInteger expiration, long nowSec) {
		return expiration.compareTo(BigInteger.valueOf(
				nowSec + MIN_DEPOSIT_WINDOW_SECONDS)) >= 0
				&& expiration.compareTo(BigInteger.valueOf(
				nowSec + MAX_DEPOSIT_WINDOW_SECONDS)) <= 0;
	}

	public static Transfer decodeTransfer(byte[] calldata)
			throws EthDecodeException {
		checkSelector(calldata, TRANSFER, TWO_WORD_CALL);
		return new Transfer(Abi.wordAddress(calldata, 4),
				Abi.wordUint(calldata, 4 + Abi.WORD));
	}

	public static Approve decodeApprove(byte[] calldata, BigInteger expected,
			int tokenDecimals) throws EthDecodeException {
		checkSelector(calldata, APPROVE, TWO_WORD_CALL);
		BigInteger amount = Abi.wordUint(calldata, 4 + Abi.WORD);
		try {
			checkApprove(amount, expected, tokenDecimals);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("approval amount");
		}
		return new Approve(Abi.wordAddress(calldata, 4), amount);
	}

	public static Deposit decodeDepositWithExpiry(byte[] calldata)
			throws EthDecodeException {
		if (calldata.length < 4 + DEPOSIT_HEAD + Abi.WORD) {
			throw new EthDecodeException("length");
		}
		checkSelector(calldata, DEPOSIT_WITH_EXPIRY, calldata.length);
		EthAddress vault = Abi.wordAddress(calldata, 4);
		EthAddress asset = Abi.wordAddress(calldata, 4 + Abi.WORD);
		BigInteger amount = Abi.wordUint(calldata, 4 + 2 * Abi.WORD);
		BigInteger offset = Abi.wordUint(calldata, 4 + 3 * Abi.WORD);
		BigInteger expiration = Abi.wordUint(calldata, 4 + 4 * Abi.WORD);
		if (!offset.equals(BigInteger.valueOf(DEPOSIT_HEAD))) {
			throw new EthDecodeException("memo offset");
		}
		byte[] memoBytes = Abi.dynamicAt(calldata, 4 + DEPOSIT_HEAD,
				calldata.length);
		String memo = Abi.asciiString(memoBytes);
		try {
			checkDeposit(amount, memo, expiration);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("deposit values");
		}
		return new Deposit(vault, asset, amount, memo, expiration);
	}

	private static void checkSelector(byte[] calldata, byte[] selector,
			int expectedLength) throws EthDecodeException {
		if (calldata.length != expectedLength) {
			throw new EthDecodeException("length");
		}
		for (int i = 0; i < Abi.SELECTOR_LENGTH; i++) {
			if (calldata[i] != selector[i]) {
				throw new EthDecodeException("selector");
			}
		}
	}

	private static void checkApprove(BigInteger amount, BigInteger expected,
			int tokenDecimals) {
		BigInteger max = maxApprove(tokenDecimals);
		if (expected.signum() < 0 || expected.compareTo(max) > 0) {
			throw new IllegalArgumentException("approval amount");
		}
		if (amount.signum() != 0 && !amount.equals(expected)) {
			throw new IllegalArgumentException("approval amount");
		}
	}

	private static void checkDeposit(BigInteger amount, String memo,
			BigInteger expiration) {
		if (amount.signum() <= 0 || amount.bitLength() > 256) {
			throw new IllegalArgumentException("amount");
		}
		if (memo.isEmpty() || memo.length() > MAX_MEMO) {
			throw new IllegalArgumentException("memo length");
		}
		Abi.asciiBytes(memo);
		if (expiration.signum() <= 0
				|| expiration.compareTo(MAX_EXPIRATION) > 0) {
			throw new IllegalArgumentException("expiration");
		}
	}
}
