package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthTokenGuard {

	public enum Verdict {
		OK,
		UPDATE_NEEDED,
		FEE_ACTIVE,
		PAUSED,
		FROZEN,
		UNAVAILABLE
	}

	public enum Rule {
		NOT_REPLACED,
		NO_TRANSFER_FEE,
		NOT_PAUSED,
		NOT_BLOCKED
	}

	private static final Set<Rule> USDT_RULES = Collections.unmodifiableSet(
			EnumSet.allOf(Rule.class));
	private static final Set<Rule> USDC_RULES = Collections.unmodifiableSet(
			EnumSet.of(Rule.NOT_PAUSED, Rule.NOT_BLOCKED));
	private static final Set<Rule> NO_RULES = Collections.unmodifiableSet(
			EnumSet.noneOf(Rule.class));

	static {
		for (EthTokens.Token t : EthTokens.all()) {
			requireRules(t.issuerControls, rules(t));
		}
	}

	private EthTokenGuard() {
	}

	static void requireRules(boolean issuerControls, Set<Rule> rules) {
		if (issuerControls == rules.isEmpty()) {
			throw new IllegalStateException("token rules");
		}
	}

	public static Set<Rule> rules(EthTokens.Token token) {
		if (token == EthTokens.USDT) return USDT_RULES;
		if (token == EthTokens.USDC) return USDC_RULES;
		return NO_RULES;
	}

	private static byte[] blockedCall(EthTokens.Token token, EthAddress who) {
		return token == EthTokens.USDT ? Erc20Calls.isBlackListed(who)
				: Erc20Calls.isBlacklisted(who);
	}

	static List<byte[]> calls(EthTokens.Token token, EthAddress own,
			@Nullable EthAddress counterparty) {
		Set<Rule> rules = rules(token);
		List<byte[]> out = new ArrayList<>();
		if (rules.contains(Rule.NOT_REPLACED)) {
			out.add(Erc20Calls.deprecated());
			out.add(Erc20Calls.upgradedAddress());
		}
		if (rules.contains(Rule.NO_TRANSFER_FEE)) {
			out.add(Erc20Calls.basisPointsRate());
			out.add(Erc20Calls.maximumFee());
		}
		if (rules.contains(Rule.NOT_PAUSED)) out.add(Erc20Calls.paused());
		if (rules.contains(Rule.NOT_BLOCKED)) {
			out.add(blockedCall(token, own));
			if (counterparty != null) {
				out.add(blockedCall(token, counterparty));
			}
		}
		return out;
	}

	public static Verdict check(EthChainSource source, EthTokens.Token token,
			EthAddress own, @Nullable EthAddress counterparty) {
		Set<Rule> rules = rules(token);
		if (rules.isEmpty()) {
			return token.issuerControls ? Verdict.UNAVAILABLE : Verdict.OK;
		}
		EthAddress at = token.contract;
		try {
			if (rules.contains(Rule.NOT_REPLACED)) {
				if (Abi.decodeBool(source.call(at, Erc20Calls.deprecated(),
						null))) {
					return Verdict.UPDATE_NEEDED;
				}
				if (!Abi.decodeAddress(source.call(at,
						Erc20Calls.upgradedAddress(), null)).isZero()) {
					return Verdict.UPDATE_NEEDED;
				}
			}
			if (rules.contains(Rule.NO_TRANSFER_FEE)) {
				if (Abi.decodeUint256(source.call(at,
						Erc20Calls.basisPointsRate(), null)).signum() != 0) {
					return Verdict.FEE_ACTIVE;
				}
				if (Abi.decodeUint256(source.call(at,
						Erc20Calls.maximumFee(), null)).signum() != 0) {
					return Verdict.FEE_ACTIVE;
				}
			}
			if (rules.contains(Rule.NOT_PAUSED) && Abi.decodeBool(
					source.call(at, Erc20Calls.paused(), null))) {
				return Verdict.PAUSED;
			}
			if (rules.contains(Rule.NOT_BLOCKED)) {
				if (Abi.decodeBool(source.call(at, blockedCall(token, own),
						null))) {
					return Verdict.FROZEN;
				}
				if (counterparty != null && Abi.decodeBool(source.call(at,
						blockedCall(token, counterparty), null))) {
					return Verdict.FROZEN;
				}
			}
			return Verdict.OK;
		} catch (EthSourceException | EthDecodeException
				| RuntimeException e) {
			return Verdict.UNAVAILABLE;
		}
	}

	public static EthWalletException.Reason reasonFor(EthTokens.Token token,
			Verdict v) {
		if (token == EthTokens.USDT) {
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
		if (token == EthTokens.USDC) {
			switch (v) {
				case PAUSED:
					return EthWalletException.Reason.USDC_PAUSED;
				case FROZEN:
					return EthWalletException.Reason.USDC_FROZEN;
				default:
					return EthWalletException.Reason.TOKEN_UNAVAILABLE;
			}
		}
		return EthWalletException.Reason.TOKEN_UNAVAILABLE;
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
