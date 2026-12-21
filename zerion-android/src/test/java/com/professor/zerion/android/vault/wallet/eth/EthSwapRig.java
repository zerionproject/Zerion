package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.xmr.VaultGate;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import java.math.BigInteger;

public final class EthSwapRig {

	public static final EthAddress OWN = EthFixture.OWN;
	public static final EthAddress DEST = EthFixture.DEST;
	public static final EthAddress ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V4_1);

	private final EthFixture f = new EthFixture();

	public String walletId() {
		return f.walletId;
	}

	public XmrStore store() {
		return f.store;
	}

	public VaultGate vault() {
		return f.vault;
	}

	public void setWallMs(long ms) {
		f.wall.set(ms);
	}

	public void feesDisagree() {
		EthChainSource.Fees old = f.source.fees;
		f.source.fees = new EthChainSource.Fees(old.baseFee, old.normalTip,
				old.fastTip, true);
	}

	public EthSendPlan prepareSpeedUp(byte[] txHash) throws EthWalletException {
		return f.wallet.prepareSpeedUp(txHash);
	}

	public void lock() {
		f.vault.lock();
	}

	public void setCode(EthAddress address, byte[] code) {
		f.source.codes.put(address, code.clone());
	}

	public void tokenBalance(EthTokens.Token token, BigInteger value) {
		f.source.tokenBalance(token, OWN, value);
	}

	public void allowance(EthTokens.Token token, BigInteger value) {
		f.source.answer(token.contract, Erc20Calls.allowance(OWN, ROUTER),
				FakeChainSource.word(value));
	}

	public void usdcPaused(boolean paused) {
		f.source.usdc(paused);
	}

	public void usdcBlocks(EthAddress who) {
		f.source.answer(EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(who), FakeChainSource.word(1));
	}

	public void usdcSilentOnPause() {
		f.source.answer(EthTokens.USDC.contract, Erc20Calls.paused(),
				new byte[0]);
	}

	public void callsDisagree() {
		f.source.failure = EthSourceException.Reason.DISAGREE;
		f.source.failing.add("call");
	}

	public boolean askedUsdc(byte[] call) {
		return f.source.asked.contains(FakeChainSource.key(
				EthTokens.USDC.contract, call));
	}

	public void hide(java.util.Set<com.professor.zerion.android.vault.wallet
			.WalletBalanceCache.Asset> assets) {
		f.wallet.setHiddenTokens(assets);
	}

	public byte[] code(EthAddress address) throws EthWalletException {
		return f.wallet.code(address);
	}

	public EthSendPlan prepareRouterDeposit(EthWallet.RouterDeposit d)
			throws EthWalletException {
		return f.wallet.prepareRouterDeposit(d);
	}

	public EthSendGate.Authorization authorize(EthSendPlan plan)
			throws EthWalletException {
		return f.gate.authorize(plan, null);
	}

	public EthWallet.SendResult send(EthSendGate.Authorization auth,
			EthSendPlan plan) throws EthWalletException {
		return f.wallet.send(f.gate, auth, plan);
	}

	public void dropAuthorization() {
		f.gate.invalidateActive();
	}

	public int broadcasts() {
		return f.source.broadcasts.size();
	}
}
