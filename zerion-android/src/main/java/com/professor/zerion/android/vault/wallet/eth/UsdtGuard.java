package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class UsdtGuard {

	public enum Verdict {
		OK,
		UPDATE_NEEDED,
		FEE_ACTIVE,
		PAUSED,
		FROZEN,
		UNAVAILABLE
	}

	private UsdtGuard() {
	}

	public static Verdict check(EthChainSource source, EthAddress own,
			@Nullable EthAddress counterparty) {
		EthAddress usdt = EthTokens.USDT.contract;
		try {
			if (Abi.decodeBool(source.call(usdt, Erc20Calls.deprecated(),
					null))) {
				return Verdict.UPDATE_NEEDED;
			}
			if (!Abi.decodeAddress(source.call(usdt,
					Erc20Calls.upgradedAddress(), null)).isZero()) {
				return Verdict.UPDATE_NEEDED;
			}
			if (Abi.decodeUint256(source.call(usdt,
					Erc20Calls.basisPointsRate(), null)).signum() != 0) {
				return Verdict.FEE_ACTIVE;
			}
			if (Abi.decodeUint256(source.call(usdt, Erc20Calls.maximumFee(),
					null)).signum() != 0) {
				return Verdict.FEE_ACTIVE;
			}
			if (Abi.decodeBool(source.call(usdt, Erc20Calls.paused(), null))) {
				return Verdict.PAUSED;
			}
			if (Abi.decodeBool(source.call(usdt,
					Erc20Calls.isBlackListed(own), null))) {
				return Verdict.FROZEN;
			}
			if (counterparty != null && Abi.decodeBool(source.call(usdt,
					Erc20Calls.isBlackListed(counterparty), null))) {
				return Verdict.FROZEN;
			}
			return Verdict.OK;
		} catch (EthSourceException | EthDecodeException
				| RuntimeException e) {
			return Verdict.UNAVAILABLE;
		}
	}

	public static EthWalletException.Reason reasonFor(Verdict v) {
		switch (v) {
			case UPDATE_NEEDED:
				return EthWalletException.Reason.USDT_UPDATE_NEEDED;
			case FEE_ACTIVE:
				return EthWalletException.Reason.USDT_FEE_ACTIVE;
			case PAUSED:
				return EthWalletException.Reason.USDT_PAUSED;
			case FROZEN:
				return EthWalletException.Reason.USDT_FROZEN;
			default:
				return EthWalletException.Reason.TOKEN_UNAVAILABLE;
		}
	}

	public static List<BigInteger> approvalSteps(EthTokens.Token token,
			BigInteger currentAllowance, BigInteger amount) {
		if (amount.signum() <= 0 || currentAllowance.signum() < 0) {
			throw new IllegalArgumentException("amount");
		}
		if (currentAllowance.compareTo(amount) >= 0) {
			return Collections.emptyList();
		}
		List<BigInteger> out = new ArrayList<>();
		if (token.resetApprovalFirst && currentAllowance.signum() > 0) {
			out.add(BigInteger.ZERO);
		}
		out.add(amount);
		return Collections.unmodifiableList(out);
	}

	public static BigInteger allowance(EthChainSource source,
			EthTokens.Token token, EthAddress owner, EthAddress spender)
			throws EthSourceException, EthDecodeException {
		return Abi.decodeUint256(source.call(token.contract,
				Erc20Calls.allowance(owner, spender), null));
	}
}
