package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthDecodeException;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.Erc20Calls;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorRouter {

	@Nullable
	public static final String ROUTER_V4_1_CODE_HASH =
			"7f7ad48242b36385bc30ce3e3be2347d6954dd2e0fe872e05be8383db74768cc";

	private ThorRouter() {
	}

	public static boolean allowed(EthAddress router) {
		return EthAddressGuard.depositRouters().contains(router);
	}

	@Nullable
	public static byte[] pinnedCodeHash(EthAddress router) {
		if (!allowed(router)) return null;
		String hex = ROUTER_V4_1_CODE_HASH;
		return hex == null ? null : Hex.decode(hex);
	}

	public static void checkCode(EthAddress router, byte[] code,
			@Nullable byte[] pinnedHash) throws SwapException {
		if (!allowed(router) || pinnedHash == null || code.length == 0
				|| !MessageDigest.isEqual(Keccak.hash(code), pinnedHash)) {
			throw new SwapException(SwapException.Reason.ROUTER_UNVERIFIED);
		}
	}

	public static void checkVaultCode(byte[] code) throws SwapException {
		if (code.length != 0) {
			throw new SwapException(SwapException.Reason.VAULT_UNCONFIRMED);
		}
	}

	public static void checkPlan(EthSendPlan plan, SwapPlan swap)
			throws SwapException {
		try {
			checkPlanUnchecked(plan, swap);
		} catch (EthDecodeException | IllegalArgumentException e) {
			throw mismatch();
		}
	}

	private static void checkPlanUnchecked(EthSendPlan plan, SwapPlan swap)
			throws SwapException, EthDecodeException {
		EthAddress router = swap.router;
		byte[] fp = plan.swapFingerprint();
		if (router == null || !swap.from.onEthereum()
				|| plan.purpose() != EthSendPlan.Purpose.ROUTER_DEPOSIT
				|| !plan.walletId().equals(swap.fromWalletId)
				|| !plan.sender().equals(swap.sender) || fp == null
				|| !MessageDigest.isEqual(fp, swap.fingerprint())
				|| !allowed(router)) {
			throw mismatch();
		}
		List<EthSendPlan.Step> steps = plan.steps();
		EthSendPlan.Step deposit = steps.get(steps.size() - 1);
		EthTokens.Token token = swap.from.token();
		if (swap.from.isToken() && token == null) throw mismatch();
		EthAddress vault = EthAddress.tryParse(swap.vault);
		if (vault == null || deposit.kind != EthJournal.Kind.ROUTER_DEPOSIT
				|| !deposit.tx.to().equals(router)
				|| !deposit.counterparty.equals(vault)
				|| !deposit.amount.equals(swap.amountNative)
				|| deposit.token != token) {
			throw mismatch();
		}
		Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(
				deposit.tx.data());
		EthAddress asset = token == null ? EthAddress.fromBytes(new byte[20])
				: token.contract;
		if (!d.vault.equals(vault) || !d.asset.equals(asset)
				|| !d.amount.equals(swap.amountNative)
				|| !d.memo.equals(swap.memo)
				|| !d.expiration.equals(BigInteger.valueOf(swap.expiry))
				|| !deposit.tx.value().equals(token == null ? swap.amountNative
				: BigInteger.ZERO)) {
			throw mismatch();
		}
		if (token == null) {
			if (steps.size() != 1 || plan.approvalServes() != null) {
				throw mismatch();
			}
			return;
		}
		BigInteger serves = plan.approvalServes();
		if (serves == null || !serves.equals(swap.amountNative)) {
			throw mismatch();
		}
		int approvals = steps.size() - 1;
		for (int i = 0; i < approvals; i++) {
			EthSendPlan.Step s = steps.get(i);
			Erc20Calls.Approve a = Erc20Calls.decodeApprove(s.tx.data(),
					swap.amountNative, token.decimals);
			boolean last = i == approvals - 1;
			boolean exact = a.amount.equals(swap.amountNative);
			boolean zero = a.amount.signum() == 0;
			if (s.kind != EthJournal.Kind.APPROVE || s.token != token
					|| !s.tx.to().equals(token.contract)
					|| s.tx.value().signum() != 0
					|| !a.spender.equals(router)
					|| !s.counterparty.equals(router)
					|| !s.amount.equals(a.amount)
					|| (last ? !exact : !(zero && i == 0))) {
				throw mismatch();
			}
		}
		if (approvals > 2) throw mismatch();
	}

	private static SwapException mismatch() {
		return new SwapException(SwapException.Reason.MEMO_MISMATCH);
	}
}
