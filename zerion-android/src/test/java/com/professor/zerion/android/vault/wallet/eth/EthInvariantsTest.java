package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthInvariantsTest {

	private static final BigInteger GWEI = EthSendPlan.GWEI;

	private static EthSendPlan ethPlan(String walletId, EthTx tx)
			throws EthWalletException {
		return EthSendPlan.create(walletId, OWN,
				EthSendPlan.Purpose.ETH_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.ETH_TRANSFER, tx, null, tx.to(),
						tx.value(), false)),
				null, null, null, EnumSet.noneOf(EthSendPlan.Warning.class),
				GWEI);
	}

	private static EthSendPlan tokenPlan(String walletId, BigInteger nonce,
			BigInteger tip, BigInteger maxFee, BigInteger gas,
			EthTokens.Token token, EthAddress to, BigInteger amount)
			throws EthWalletException {
		EthTx tx = EthTx.mainnet(nonce, tip, maxFee, gas, token.contract,
				BigInteger.ZERO, Erc20Calls.transfer(to, amount));
		return EthSendPlan.create(walletId, OWN,
				EthSendPlan.Purpose.TOKEN_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.TOKEN_TRANSFER, tx, token, to, amount,
						false)),
				null, null, null, EnumSet.noneOf(EthSendPlan.Warning.class),
				GWEI);
	}

	private static void expect(EthWalletException.Reason reason,
			ThrowingRunnable r) {
		try {
			r.run();
			fail("expected " + reason);
		} catch (EthWalletException e) {
			assertEquals(reason, e.reason());
		} catch (Exception e) {
			fail(e.toString());
		}
	}

	private interface ThrowingRunnable {
		void run() throws Exception;
	}

	@Test
	public void e1ReviewedEqualsSignedEqualsBroadcast() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthTx t = plan.steps().get(0).tx;
		EthTx[] mutations = {
				EthTx.mainnet(t.nonce().add(BigInteger.ONE),
						t.maxPriorityFeePerGas(), t.maxFeePerGas(),
						t.gasLimit(), t.to(), t.value(), t.data()),
				EthTx.mainnet(t.nonce(), t.maxPriorityFeePerGas()
								.add(BigInteger.ONE), t.maxFeePerGas(),
						t.gasLimit(), t.to(), t.value(), t.data()),
				EthTx.mainnet(t.nonce(), t.maxPriorityFeePerGas(),
						t.maxFeePerGas().add(BigInteger.ONE), t.gasLimit(),
						t.to(), t.value(), t.data()),
				EthTx.mainnet(t.nonce(), t.maxPriorityFeePerGas(),
						t.maxFeePerGas(), t.gasLimit(), OTHER, t.value(),
						t.data()),
				EthTx.mainnet(t.nonce(), t.maxPriorityFeePerGas(),
						t.maxFeePerGas(), t.gasLimit(), t.to(),
						t.value().add(BigInteger.ONE), t.data())
		};
		for (EthTx m : mutations) {
			EthSendGate.Authorization auth = f.gate.authorize(plan, null);
			EthSendPlan other = ethPlan(f.walletId, m);
			expect(EthWalletException.Reason.TRANSACTION_MUTATED,
					() -> f.wallet.send(f.gate, auth, other));
			assertTrue(auth.isInvalidated());
		}
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		auth.signed.get(0)[auth.signed.get(0).length - 1] ^= 1;
		expect(EthWalletException.Reason.TRANSACTION_MUTATED,
				() -> f.wallet.send(f.gate, auth, plan));
		assertTrue(f.source.broadcasts.isEmpty());

		EthSendGate.Authorization good = f.gate.authorize(plan, null);
		EthWallet.SendResult result = f.wallet.send(f.gate, good, plan);
		assertEquals(1, f.source.broadcasts.size());
		byte[] sent = f.source.broadcasts.get(0);
		assertArrayEquals(good.txHashes().get(0), Keccak.hash(sent));
		assertArrayEquals(result.txHashes().get(0), Keccak.hash(sent));
		EthTx.Signed decoded = EthTx.decodeSigned(sent);
		assertTrue(decoded.tx().sameFields(t));
		assertEquals(OWN, decoded.recoverSender());
		EthJournal.Record r = f.journal().find(Keccak.hash(sent));
		assertNotNull(r);
		assertEquals(EthJournal.State.SENT, r.state);
	}

	@Test
	public void e2OnlyChainIdOne() throws Exception {
		EthFixture f = new EthFixture();
		f.source.chainId = BigInteger.valueOf(5);
		expect(EthWalletException.Reason.WRONG_CHAIN, f::prepareEth);
		EthTx other = EthTx.forChain(5, BigInteger.ZERO, GWEI, GWEI,
				EthSendPlan.GAS_PLAIN, DEST, BigInteger.ONE, new byte[0]);
		expect(EthWalletException.Reason.WRONG_CHAIN,
				() -> ethPlan(f.walletId, other));
		f.source.chainId = BigInteger.ONE;
		f.source.failing.add("chainId");
		f.source.failure = EthSourceException.Reason.WRONG_CHAIN;
		expect(EthWalletException.Reason.WRONG_CHAIN, f::prepareEth);
		assertTrue(f.source.broadcasts.isEmpty());
		assertTrue(f.store.handedOut.isEmpty());
	}

	@Test
	public void e3AuthorizationIsSingleUse() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.gate.consume(auth, plan);
		expect(EthWalletException.Reason.AUTHORIZATION_INVALID,
				() -> f.gate.consume(auth, plan));

		EthSendGate.Authorization locked = f.gate.authorize(plan, null);
		f.vault.lock();
		assertTrue(locked.isInvalidated());
		expect(EthWalletException.Reason.AUTHORIZATION_INVALID,
				() -> f.gate.consume(locked, plan));
		f.vault.unlocked = true;

		EthSendGate.Authorization switched = f.gate.authorize(plan, null);
		f.guard.wallet = "another";
		expect(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> f.gate.consume(switched, plan));
		f.guard.wallet = f.walletId;

		EthSendGate.Authorization late = f.gate.authorize(plan, null);
		f.monotonic.addAndGet(EthSendGate.TTL_MS + 1);
		expect(EthWalletException.Reason.AUTHORIZATION_INVALID,
				() -> f.gate.consume(late, plan));

		EthSendGate.Authorization first = f.gate.authorize(plan, null);
		EthSendGate.Authorization second = f.gate.authorize(plan, null);
		assertTrue(first.isInvalidated());
		expect(EthWalletException.Reason.AUTHORIZATION_INVALID,
				() -> f.gate.consume(first, plan));
		f.gate.consume(second, plan);
	}

	@Test
	public void e4NoBroadcastWithoutDurableJournal() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.store.failWrites = true;
		expect(EthWalletException.Reason.STORAGE_FAILED,
				() -> f.wallet.send(f.gate, auth, plan));
		assertTrue(f.source.broadcasts.isEmpty());

		f.store.failWrites = false;
		f.store.corruptReadBack = true;
		EthSendGate.Authorization again = f.gate.authorize(plan, null);
		expect(EthWalletException.Reason.STORAGE_FAILED,
				() -> f.wallet.send(f.gate, again, plan));
		assertTrue(f.source.broadcasts.isEmpty());
	}

	@Test
	public void e5NonceNeverBelowLocalFloorOrPending() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = new EthChainSource.Nonces(BigInteger.valueOf(7),
				BigInteger.valueOf(7), BigInteger.valueOf(7));
		f.sendEth();
		assertEquals(BigInteger.valueOf(8), f.journal().localFloor());
		f.source.nonces = new EthChainSource.Nonces(BigInteger.valueOf(7),
				BigInteger.valueOf(3), BigInteger.valueOf(3),
				BigInteger.valueOf(7));
		EthSendPlan next = f.prepareEth();
		assertEquals(BigInteger.valueOf(8), next.firstNonce());
		assertTrue(next.warnings().contains(
				EthSendPlan.Warning.PREVIOUS_PENDING));
		f.source.nonces = new EthChainSource.Nonces(BigInteger.valueOf(3),
				BigInteger.valueOf(3), BigInteger.valueOf(3));
		EthSendPlan before = f.prepareEth();
		assertEquals(BigInteger.valueOf(3), before.firstNonce());
		assertTrue(before.warnings().contains(
				EthSendPlan.Warning.GOES_BEFORE_EARLIER));
		f.source.nonces = new EthChainSource.Nonces(BigInteger.valueOf(12),
				BigInteger.valueOf(9), BigInteger.valueOf(10));
		assertEquals(BigInteger.valueOf(12), f.prepareEth().firstNonce());
	}

	@Test
	public void e6FeeCapsAtTheirBoundaries() throws Exception {
		String w = "w";
		BigInteger one = BigInteger.ONE;
		BigInteger amount = BigInteger.valueOf(1_000_000);
		BigInteger gas = BigInteger.valueOf(100_000);
		tokenPlan(w, BigInteger.ZERO, EthSendPlan.TIP_CAP,
				EthSendPlan.MAX_FEE_CAP, gas, EthTokens.USDT, DEST, amount);
		assertEquals(EthSendPlan.TX_FEE_CAP,
				gas.multiply(EthSendPlan.MAX_FEE_CAP));
		expect(EthWalletException.Reason.FEE_TOO_HIGH, () -> tokenPlan(w,
				BigInteger.ZERO, EthSendPlan.TIP_CAP.add(one),
				EthSendPlan.MAX_FEE_CAP, gas, EthTokens.USDT, DEST, amount));
		expect(EthWalletException.Reason.FEE_TOO_HIGH, () -> tokenPlan(w,
				BigInteger.ZERO, GWEI, EthSendPlan.MAX_FEE_CAP.add(one),
				BigInteger.valueOf(21_000), EthTokens.USDT, DEST, amount));
		expect(EthWalletException.Reason.FEE_TOO_HIGH, () -> tokenPlan(w,
				BigInteger.ZERO, GWEI, EthSendPlan.MAX_FEE_CAP,
				gas.add(one), EthTokens.USDT, DEST, amount));
		tokenPlan(w, BigInteger.ZERO, GWEI, GWEI, EthSendPlan.GAS_TOKEN_CAP,
				EthTokens.USDT, DEST, amount);
		expect(EthWalletException.Reason.GAS_TOO_HIGH, () -> tokenPlan(w,
				BigInteger.ZERO, GWEI, GWEI,
				EthSendPlan.GAS_TOKEN_CAP.add(one), EthTokens.USDT, DEST,
				amount));
		expect(EthWalletException.Reason.GAS_TOO_HIGH, () -> ethPlan(w,
				EthTx.mainnet(BigInteger.ZERO, GWEI, GWEI,
						BigInteger.valueOf(21_001), DEST, one, new byte[0])));

		EthFixture f = new EthFixture();
		BigInteger base = new BigInteger("249500000000");
		f.source.fees = new EthChainSource.Fees(base, GWEI, GWEI, false);
		assertEquals(EthSendPlan.MAX_FEE_CAP,
				f.prepareEth().steps().get(0).tx.maxFeePerGas());
		f.source.fees = new EthChainSource.Fees(base.add(one), GWEI, GWEI,
				false);
		expect(EthWalletException.Reason.FEE_TOO_HIGH, f::prepareEth);
		f.source.fees = new EthChainSource.Fees(GWEI, GWEI.multiply(
				BigInteger.valueOf(51)), GWEI, false);
		expect(EthWalletException.Reason.FEE_TOO_HIGH, f::prepareEth);
		f.source.fees = new EthChainSource.Fees(GWEI, GWEI, GWEI, false);
		f.source.estimate = BigInteger.valueOf(100_001);
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.TEN);
		expect(EthWalletException.Reason.GAS_TOO_HIGH, () -> f.wallet.prepare(
				f.token(WalletBalanceCache.Asset.DAI, BigInteger.ONE), null,
				"USD"));
	}

	@Test
	public void e7ReplacementBumpsBothFeesAndKeepsTheNonce() throws Exception {
		EthFixture f = new EthFixture();
		f.source.nonces = new EthChainSource.Nonces(BigInteger.valueOf(4),
				BigInteger.valueOf(4), BigInteger.valueOf(4));
		byte[] hash = f.sendEth().txHashes().get(0);
		EthTx original = f.source.broadcasts.isEmpty() ? null
				: EthTx.decodeSigned(f.source.broadcasts.get(0)).tx();
		assertNotNull(original);
		EthSendPlan speed = f.wallet.prepareSpeedUp(hash);
		EthTx s = speed.steps().get(0).tx;
		assertEquals(original.nonce(), s.nonce());
		assertEquals(original.to(), s.to());
		assertEquals(original.value(), s.value());
		assertArrayEquals(original.data(), s.data());
		assertTrue(s.maxPriorityFeePerGas().multiply(BigInteger.valueOf(1000))
				.compareTo(original.maxPriorityFeePerGas()
						.multiply(BigInteger.valueOf(1125))) >= 0);
		assertTrue(s.maxFeePerGas().multiply(BigInteger.valueOf(1000))
				.compareTo(original.maxFeePerGas()
						.multiply(BigInteger.valueOf(1125))) >= 0);
		assertArrayEquals(hash, speed.replaces());

		EthSendPlan cancel = f.wallet.prepareCancel(hash);
		EthTx c = cancel.steps().get(0).tx;
		assertEquals(original.nonce(), c.nonce());
		assertEquals(OWN, c.to());
		assertEquals(BigInteger.ZERO, c.value());
		assertEquals(0, c.data().length);
		assertTrue(EthPendingTracker.bumpedEnough(original, c));

		EthTx tooSmall = EthTx.mainnet(original.nonce(),
				original.maxPriorityFeePerGas().multiply(BigInteger.valueOf(1124))
						.divide(BigInteger.valueOf(1000)),
				original.maxFeePerGas().multiply(BigInteger.valueOf(2)),
				original.gasLimit(), original.to(), original.value(),
				original.data());
		assertFalse(EthPendingTracker.bumpedEnough(original, tooSmall));

		f.source.receipt(hash, 1, 990, (byte) 1, Collections.emptyList());
		expect(EthWalletException.Reason.CANNOT_REPLACE,
				() -> f.wallet.prepareSpeedUp(hash));
	}

	@Test
	public void e8PinnedTokensOnly() throws Exception {
		EthFixture f = new EthFixture();
		f.source.token(EthTokens.DAI, 8, "DAI");
		f.source.token(EthTokens.USDC, 6, "USDT");
		assertFalse(f.wallet.verifyTokens().contains(EthTokens.DAI));
		assertTrue(f.wallet.unavailableTokens().contains(EthTokens.DAI));
		expect(EthWalletException.Reason.TOKEN_UNAVAILABLE, () ->
				f.wallet.prepare(f.token(WalletBalanceCache.Asset.DAI,
						BigInteger.ONE), null, "USD"));
		assertFalse(f.wallet.verifyTokens().contains(EthTokens.USDC));
		assertTrue(f.wallet.unavailableTokens().contains(EthTokens.USDC));
		expect(EthWalletException.Reason.TOKEN_UNAVAILABLE, () ->
				f.wallet.prepare(f.token(WalletBalanceCache.Asset.USDC,
						BigInteger.ONE), null, "USD"));
		assertNull(EthTokens.byContract(OTHER));
		EthWallet.SendRequest toToken = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH,
				EthTokens.USDT_CONTRACT, BigInteger.ONE, false, false, null,
				false);
		expect(EthWalletException.Reason.TOKEN_CONTRACT,
				() -> f.wallet.prepare(toToken, null, "USD"));
	}

	@Test
	public void e9NoUnlimitedOrUnplannedApproval() throws Exception {
		EthAddress router = EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
		BigInteger serves = BigInteger.valueOf(5_000_000);
		try {
			Erc20Calls.approve(router, EthTx.MAX_UINT256, serves, 6);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		approvePlan(router, BigInteger.ZERO, BigInteger.ZERO);
		expect(EthWalletException.Reason.INVALID_PLAN,
				() -> approvePlan(router, serves, serves));
		expect(EthWalletException.Reason.INVALID_PLAN,
				() -> approvePlan(DEST, BigInteger.ZERO, BigInteger.ZERO));
		byte[] bigger = Erc20Calls.approve(router, serves.add(BigInteger.ONE),
				serves.add(BigInteger.ONE), 6);
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, GWEI, GWEI,
				BigInteger.valueOf(60_000), EthTokens.USDT.contract,
				BigInteger.ZERO, bigger);
		expect(EthWalletException.Reason.INVALID_PLAN, () ->
				EthSendPlan.create("w", OWN, EthSendPlan.Purpose.APPROVE,
						Collections.singletonList(new EthSendPlan.Step(
								EthJournal.Kind.APPROVE, tx, EthTokens.USDT,
								router, serves.add(BigInteger.ONE), false)),
						null, null, serves,
						EnumSet.noneOf(EthSendPlan.Warning.class), GWEI));
	}

	private static void approvePlan(EthAddress spender, BigInteger amount,
			BigInteger serves) throws EthWalletException {
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, GWEI, GWEI,
				BigInteger.valueOf(60_000), EthTokens.USDT.contract,
				BigInteger.ZERO, Erc20Calls.approve(spender, amount, serves, 6));
		EthSendPlan.create("w", OWN, EthSendPlan.Purpose.APPROVE,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.APPROVE, tx, EthTokens.USDT, spender,
						amount, false)),
				null, null, serves, EnumSet.noneOf(EthSendPlan.Warning.class),
				GWEI);
	}

	@Test
	public void e10UsdtSafety() throws Exception {
		Object[][] cases = {
				{new boolean[] {true, false, false}, 0L,
						EthWalletException.Reason.USDT_UPDATE_NEEDED},
				{new boolean[] {false, true, false}, 0L,
						EthWalletException.Reason.USDT_UPDATE_NEEDED},
				{new boolean[] {false, false, false}, 1L,
						EthWalletException.Reason.USDT_FEE_ACTIVE},
				{new boolean[] {false, false, true}, 0L,
						EthWalletException.Reason.USDT_PAUSED}
		};
		for (Object[] c : cases) {
			EthFixture f = new EthFixture();
			boolean[] b = (boolean[]) c[0];
			f.source.usdt(b[0], b[1], (Long) c[1], 0, b[2]);
			f.source.tokenBalance(EthTokens.USDT, OWN,
					BigInteger.valueOf(10_000_000));
			expect((EthWalletException.Reason) c[2], () -> f.wallet.prepare(
					f.token(WalletBalanceCache.Asset.USDT,
							BigInteger.valueOf(1_000_000)), null, "USD"));
			f.source.usdt(false, false, 0, 0, false);
			f.source.answer(EthTokens.USDT.contract,
					Erc20Calls.maximumFee(), FakeChainSource.word(1));
			expect(EthWalletException.Reason.USDT_FEE_ACTIVE, () ->
					f.wallet.prepare(f.token(WalletBalanceCache.Asset.USDT,
							BigInteger.valueOf(1_000_000)), null, "USD"));
			assertTrue(f.store.handedOut.isEmpty());
		}
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.USDT, OWN,
				BigInteger.valueOf(10_000_000));
		f.source.answer(EthTokens.USDT.contract,
				Erc20Calls.isBlackListed(DEST), FakeChainSource.word(1));
		expect(EthWalletException.Reason.USDT_FROZEN, () -> f.wallet.prepare(
				f.token(WalletBalanceCache.Asset.USDT,
						BigInteger.valueOf(1_000_000)), null, "USD"));
		f.source.answer(EthTokens.USDT.contract,
				Erc20Calls.isBlackListed(DEST), FakeChainSource.word(0));
		f.source.answer(EthTokens.USDT.contract,
				Erc20Calls.isBlackListed(OWN), FakeChainSource.word(1));
		expect(EthWalletException.Reason.USDT_FROZEN, () -> f.wallet.prepare(
				f.token(WalletBalanceCache.Asset.USDT,
						BigInteger.valueOf(1_000_000)), null, "USD"));
		assertEquals(Arrays.asList(BigInteger.ZERO, BigInteger.TEN),
				EthTokenGuard.approvalSteps(EthTokens.USDT, BigInteger.ONE,
						BigInteger.TEN));
		assertEquals(Collections.singletonList(BigInteger.TEN),
				EthTokenGuard.approvalSteps(EthTokens.DAI, BigInteger.ONE,
						BigInteger.TEN));
	}

	@Test
	public void e11TokenSuccessNeedsAMatchingTransferLog() throws Exception {
		EthFixture f = new EthFixture();
		BigInteger amount = BigInteger.valueOf(2_000_000);
		f.source.tokenBalance(EthTokens.USDT, OWN, amount);
		f.source.estimate = BigInteger.valueOf(50_000);
		EthSendPlan plan = f.wallet.prepare(f.token(
				WalletBalanceCache.Asset.USDT, amount), null, "USD");
		byte[] hash = f.wallet.send(f.gate, f.gate.authorize(plan, null),
				plan).txHashes().get(0);
		f.source.receipt(hash, 1, 995, (byte) 2, Collections.emptyList());
		f.wallet.poll();
		EthJournal.Record r = f.journal().find(hash);
		assertNotNull(r);
		assertEquals(EthJournal.State.INCLUDED, r.state);
		assertEquals(EthJournal.Outcome.UNCLEAR, r.outcome);

		f.source.receipt(hash, 1, 995, (byte) 2, Collections.singletonList(
				FakeChainSource.transferLog(EthTokens.USDT, OWN, DEST,
						amount.subtract(BigInteger.ONE), hash, 0, 995)));
		f.wallet.poll();
		assertEquals(EthJournal.Outcome.UNCLEAR, f.journal().find(hash).outcome);

		f.source.receipt(hash, 1, 995, (byte) 2, Collections.singletonList(
				FakeChainSource.transferLog(EthTokens.USDT, OWN, DEST, amount,
						hash, 0, 995)));
		f.wallet.poll();
		assertEquals(EthJournal.Outcome.SUCCEEDED,
				f.journal().find(hash).outcome);
	}

	@Test
	public void e12StrictAddressInput() throws Exception {
		for (String v : EthVectors.text("eip55-vectors.txt").split("\n")) {
			if (v.isEmpty()) continue;
			EthAddressGuard.Result r = EthAddressGuard.checkInput(v, OWN,
					false, false);
			assertEquals(v, EthAddressGuard.Verdict.OK, r.verdict);
		}
		String good = DEST.toChecksumString();
		String[] malformed = {
				good.substring(2), good.substring(0, 41), good + "0",
				"0x" + good.substring(2) + good.substring(2, 26),
				"vitalik.eth", "0X" + good.substring(2), good.replace('a', 'g'),
				good.substring(0, 20) + " " + good.substring(20), ""
		};
		for (String m : malformed) {
			assertEquals(m, EthAddressGuard.Verdict.MALFORMED,
					EthAddressGuard.checkInput(m, OWN, false, true).verdict);
		}
		String broken = "0x5AAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
		assertEquals(EthAddressGuard.Verdict.BAD_CHECKSUM,
				EthAddressGuard.checkInput(broken, OWN, false, true).verdict);
		String lower = good.toLowerCase(java.util.Locale.ROOT);
		assertEquals(EthAddressGuard.Verdict.CONFIRM_NO_CHECKSUM,
				EthAddressGuard.checkInput(lower, OWN, false, false).verdict);
		assertEquals(EthAddressGuard.Verdict.OK,
				EthAddressGuard.checkInput(" " + lower + "\n", OWN, false,
						true).verdict);
		assertEquals(EthAddressGuard.Verdict.ZERO_ADDRESS,
				EthAddressGuard.checkInput(
						"0x0000000000000000000000000000000000000000", OWN,
						false, true).verdict);
		for (EthTokens.Token t : EthTokens.all()) {
			assertEquals(EthAddressGuard.Verdict.TOKEN_CONTRACT,
					EthAddressGuard.checkInput(t.contract.toChecksumString(),
							OWN, false, false).verdict);
		}
		for (EthAddress router : EthAddressGuard.routers()) {
			assertEquals(EthAddressGuard.Verdict.ROUTER,
					EthAddressGuard.checkInput(router.toChecksumString(), OWN,
							false, false).verdict);
		}
		assertEquals(EthAddressGuard.Verdict.OWN_ADDRESS,
				EthAddressGuard.checkInput(OWN.toChecksumString(), OWN, false,
						false).verdict);
	}

	@Test
	public void e13BalancesNeedAgreementOrKeepLastKnownGood()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, ETH.multiply(
				BigInteger.valueOf(250)));
		f.source.tokenBalance(EthTokens.USDT, OWN,
				BigInteger.valueOf(1_000_000_000L));
		EthBalances first = f.wallet.refreshBalances();
		assertTrue(first.allConfirmed());
		assertEquals(ETH, first.get(WalletBalanceCache.Asset.ETH));
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(50)));
		f.source.failing.add("balance");
		f.source.failure = EthSourceException.Reason.DISAGREE;
		EthBalances second = f.wallet.refreshBalances();
		assertEquals(ETH, second.get(WalletBalanceCache.Asset.ETH));
		assertFalse(second.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertEquals(ETH.multiply(BigInteger.valueOf(250)),
				second.get(WalletBalanceCache.Asset.DAI));
		f.source.failing.clear();
		EthBalances third = f.wallet.refreshBalances();
		assertEquals(ETH.multiply(BigInteger.valueOf(50)),
				third.get(WalletBalanceCache.Asset.ETH));
		assertTrue(third.allConfirmed());
	}

	@Test
	public void e15SecretsAreWipedAfterSigning() throws Exception {
		EthFixture f = new EthFixture("pw");
		EthSendPlan plan = f.prepareEth();
		char[] password = "pw".toCharArray();
		f.gate.authorize(plan, password);
		assertArrayEquals(new char[2], password);
		assertEquals(1, f.store.handedOut.size());
		for (char[] m : f.store.handedOut) {
			assertArrayEquals(new char[m.length], m);
		}
		char[] wrong = "no".toCharArray();
		expect(EthWalletException.Reason.WRONG_PASSWORD,
				() -> f.gate.authorize(plan, wrong));
		assertArrayEquals(new char[2], wrong);
		EthSendGate.Authorization auth = f.gate.authorize(plan,
				"pw".toCharArray());
		f.vault.lock();
		for (byte[] b : auth.signed) assertArrayEquals(new byte[b.length], b);
	}

	@Test
	public void e16SentTransactionsNeverVanish() throws Exception {
		EthFixture f = new EthFixture();
		byte[] hash = f.sendEth().txHashes().get(0);
		f.source.receipt(hash, 1, 995, (byte) 1, Collections.emptyList());
		f.wallet.poll();
		assertEquals(EthJournal.State.INCLUDED, f.journal().find(hash).state);
		f.source.receipts.clear();
		f.wallet.poll();
		EthJournal.Record back = f.journal().find(hash);
		assertNotNull(back);
		assertEquals(EthJournal.State.SENT, back.state);
		assertNull(back.block);
		f.source.receipt(hash, 1, 995, (byte) 1, Collections.emptyList());
		f.wallet.poll();
		f.source.receipt(hash, 1, 996, (byte) 9, Collections.emptyList());
		f.wallet.poll();
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);
		f.wallet.poll();
		assertEquals(EthJournal.State.INCLUDED, f.journal().find(hash).state);
		EthJournal.Record mined = f.journal().find(hash);
		f.source.balances.put(OWN, ETH.subtract(mined.value)
				.subtract(mined.feePaid));
		f.source.head = BigInteger.valueOf(1100);
		f.source.finalized = BigInteger.valueOf(1000);
		f.wallet.poll();
		EthJournal.Record fin = f.journal().find(hash);
		assertEquals(EthJournal.State.FINAL, fin.state);
		assertFalse(fin.state.active());
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertArrayEquals(hash, rows.get(0).txHash());
	}
}
