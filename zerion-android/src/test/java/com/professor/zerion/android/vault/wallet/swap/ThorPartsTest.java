package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorPartsTest {

	private static final String DEST =
			"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed";

	private static SwapJournal.Record record(String id, SwapJournal.Stage stage) {
		return new SwapJournal.Record(id, 1L, "w1", "w2", ThorAsset.ETH,
				ThorAsset.USDT, BigInteger.TEN, BigInteger.ONE, BigInteger.ONE,
				DEST, "=:ETH.ETH:" + DEST + ":1/1/0", ThorFake.VAULT, 99L,
				Collections.singletonList("ab"), stage, "");
	}

	@Test
	public void journalRoundTrips() throws Exception {
		SwapJournal j = SwapJournal.empty().put(record("a", SwapJournal.Stage.SENT))
				.put(record("b", SwapJournal.Stage.COMPLETED));
		SwapJournal back = SwapJournal.fromBytes(j.toBytes());
		assertEquals(2, back.records().size());
		SwapJournal.Record a = back.find("a");
		assertEquals(SwapJournal.Stage.SENT, a.stage);
		assertEquals(ThorAsset.USDT, a.to);
		assertEquals(BigInteger.TEN, a.amountNative);
		assertEquals("ab", a.depositHash());
		assertEquals(ThorFake.VAULT, a.vault);
		SwapJournal replaced = back.put(record("a", SwapJournal.Stage.REFUNDED));
		assertEquals(2, replaced.records().size());
		assertEquals(SwapJournal.Stage.REFUNDED, replaced.find("a").stage);
		byte[] raw = j.toBytes();
		byte[] longer = Arrays.copyOf(raw, raw.length + 1);
		try {
			SwapJournal.fromBytes(longer);
			fail();
		} catch (IOException expected) {
		}
		raw[0] = 9;
		try {
			SwapJournal.fromBytes(raw);
			fail();
		} catch (IOException expected) {
		}
	}

	@Test
	public void journalKeepsOpenSwapsWhenFull() {
		SwapJournal j = SwapJournal.empty().put(record("open",
				SwapJournal.Stage.SENT));
		for (int i = 0; i < SwapJournal.MAX_RECORDS + 5; i++) {
			j = j.put(record("done" + i, SwapJournal.Stage.COMPLETED));
		}
		assertEquals(SwapJournal.MAX_RECORDS, j.records().size());
		assertTrue(j.find("open") != null);
		assertNull(j.find("done0"));
	}

	@Test
	public void endpointsNeedTwoOperators() {
		assertFalse(ThorEndpoints.defaults().enabled);
		assertEquals(ThorEndpoints.DEFAULT_A, ThorEndpoints.defaults().a);
		assertFalse(ThorEndpoints.defaults().independent());
		assertTrue(new ThorEndpoints(true, ThorFake.A, ThorFake.B).usable());
		assertFalse(new ThorEndpoints(false, ThorFake.A, ThorFake.B).usable());
		assertFalse(new ThorEndpoints(true, ThorFake.A, ThorFake.A).usable());
		assertFalse(new ThorEndpoints(true, ThorFake.A,
				"https://other.alpha-example.org").usable());
		assertFalse(ThorEndpoints.validEntry("http://thornode.example.org"));
		assertFalse(ThorEndpoints.validEntry("https://node.example.org/?k=1"));
		assertTrue(ThorEndpoints.validEntry(""));
		assertTrue(ThorEndpoints.validEntry(ThorEndpoints.DEFAULT_A));
	}

	@Test
	public void statusStagesFollowTheNode() throws Exception {
		assertEquals(ThorStatus.Stage.NOT_SEEN, ThorStatus.parse("{}").stage);
		assertEquals(ThorStatus.Stage.OBSERVED, ThorStatus.parse(
				"{\"stages\":{\"inbound_observed\":{\"completed\":true}}}").stage);
		ThorStatus refund = ThorStatus.parse("{\"stages\":{"
				+ "\"inbound_observed\":{\"completed\":true},"
				+ "\"outbound_signed\":{\"completed\":true}},"
				+ "\"out_txs\":[{\"id\":\"FF00\",\"memo\":\"REFUND:AB\"}]}");
		assertEquals(ThorStatus.Stage.REFUNDED, refund.stage);
		assertEquals("FF00", refund.outHash);
		try {
			ThorStatus.parse("{\"stages\":{"
					+ "\"inbound_observed\":{\"completed\":true}},"
					+ "\"out_txs\":[{\"id\":\"<x>\",\"memo\":\"OUT:AB\"}]}");
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.MALFORMED, e.reason());
		}
		try {
			ThorStatus.parse("{\"a\":1,\"a\":2}");
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.MALFORMED, e.reason());
		}
	}

	@Test
	public void routerPlanMustMatchTheSwapExactly() throws Exception {
		EthSwapRig rig = new EthSwapRig();
		BigInteger amount = new BigInteger("5000000000000000000");
		rig.tokenBalance(EthTokens.DAI, amount);
		rig.allowance(EthTokens.DAI, BigInteger.ZERO);
		String memo = "=:ETH.ETH:" + DEST + ":1e6/1/0:"
				+ ThorAffiliate.THOR_ADDRESS + ":50";
		SwapPlan swap = new SwapPlan(ThorAffiliate.Route.THORCHAIN,
				rig.walletId(), "w2", EthSwapRig.OWN, ThorAsset.DAI,
				ThorAsset.ETH, amount, BigInteger.valueOf(500_000_000L), DEST,
				memo, ThorFake.VAULT, EthSwapRig.ROUTER, ThorFake.NOW + 900,
				BigInteger.valueOf(1_000_000L), BigInteger.valueOf(1_100_000L),
				ThorFake.A, ThorFake.B, ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.DAI));
		EthAddress vault = EthAddress.parse(ThorFake.VAULT);
		EthSendPlan good = rig.prepareRouterDeposit(new EthWallet.RouterDeposit(
				EthTokens.DAI, amount, EthSwapRig.ROUTER, vault, memo,
				BigInteger.valueOf(swap.expiry), swap.fingerprint()));
		ThorRouter.checkPlan(good, swap);
		EthSendPlan otherMemo = rig.prepareRouterDeposit(
				new EthWallet.RouterDeposit(EthTokens.DAI, amount,
						EthSwapRig.ROUTER, vault, memo.replace("1e6", "1e5"),
						BigInteger.valueOf(swap.expiry), swap.fingerprint()));
		mismatch(otherMemo, swap);
		EthSendPlan otherFingerprint = rig.prepareRouterDeposit(
				new EthWallet.RouterDeposit(EthTokens.DAI, amount,
						EthSwapRig.ROUTER, vault, memo,
						BigInteger.valueOf(swap.expiry), new byte[32]));
		mismatch(otherFingerprint, swap);
		EthSendPlan otherVault = rig.prepareRouterDeposit(
				new EthWallet.RouterDeposit(EthTokens.DAI, amount,
						EthSwapRig.ROUTER,
						EthAddress.parse("0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359"),
						memo, BigInteger.valueOf(swap.expiry), swap.fingerprint()));
		mismatch(otherVault, swap);
		EthSendPlan otherExpiry = rig.prepareRouterDeposit(
				new EthWallet.RouterDeposit(EthTokens.DAI, amount,
						EthSwapRig.ROUTER, vault, memo,
						BigInteger.valueOf(swap.expiry + 1), swap.fingerprint()));
		mismatch(otherExpiry, swap);
		assertArrayEquals(swap.fingerprint(), good.swapFingerprint());
	}

	private static void mismatch(EthSendPlan plan, SwapPlan swap) {
		try {
			ThorRouter.checkPlan(plan, swap);
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.MEMO_MISMATCH, e.reason());
		}
	}

	@Test
	public void routerCodeMustMatchThePin() throws Exception {
		byte[] code = {1, 2, 3};
		byte[] pin = Keccak.hash(code);
		ThorRouter.checkCode(EthSwapRig.ROUTER, code, pin);
		try {
			ThorRouter.checkCode(EthSwapRig.ROUTER, new byte[] {1, 2}, pin);
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.ROUTER_UNVERIFIED, e.reason());
		}
		try {
			ThorRouter.checkCode(EthSwapRig.ROUTER, code, null);
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.ROUTER_UNVERIFIED, e.reason());
		}
		try {
			ThorRouter.checkCode(EthSwapRig.OWN, code, pin);
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.ROUTER_UNVERIFIED, e.reason());
		}
		try {
			ThorRouter.checkVaultCode(new byte[] {0x60});
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.VAULT_UNCONFIRMED, e.reason());
		}
		ThorRouter.checkVaultCode(new byte[0]);
	}

	@Test
	public void theMeasuredRouterCodeMatchesThePin() throws Exception {
		byte[] code;
		try (InputStream in = ThorPartsTest.class.getResourceAsStream(
				"/thor/router_v4_1_code.hex")) {
			assertNotNull(in);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[4096];
			int n;
			while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
			code = Hex.decode(new String(out.toByteArray(),
					StandardCharsets.US_ASCII).trim());
		}
		assertEquals(5141, code.length);
		EthAddress router = EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
		byte[] pin = ThorRouter.pinnedCodeHash(router);
		assertNotNull(pin);
		assertArrayEquals(Keccak.hash(code), pin);
		ThorRouter.checkCode(router, code, pin);
		assertNull(ThorRouter.pinnedCodeHash(
				EthAddress.parse(EthAddressGuard.ROUTER_V6_1)));
		byte[] changed = Arrays.copyOf(code, code.length);
		changed[changed.length - 1] ^= 1;
		try {
			ThorRouter.checkCode(router, changed, pin);
			fail();
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.ROUTER_UNVERIFIED, e.reason());
		}
	}
}
