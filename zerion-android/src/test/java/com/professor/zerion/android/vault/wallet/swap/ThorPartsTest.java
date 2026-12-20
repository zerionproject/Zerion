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
		assertEquals(ThorAsset.USDT, a.to.own);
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
	public void journalStopsAddingWhenFullOfOpenSwaps() throws Exception {
		SwapJournal j = SwapJournal.empty();
		for (int i = 0; i < SwapJournal.MAX_RECORDS; i++) {
			j = j.put(record("open" + i, SwapJournal.Stage.SENT));
		}
		assertFalse(j.canAdd());
		try {
			j.put(record("one more", SwapJournal.Stage.PREPARED));
			fail();
		} catch (IllegalStateException expected) {
		}
		SwapJournal updated = j.put(record("open7", SwapJournal.Stage.OBSERVED));
		assertEquals(SwapJournal.MAX_RECORDS, updated.records().size());
		SwapJournal back = SwapJournal.fromBytes(updated.toBytes());
		assertEquals(SwapJournal.MAX_RECORDS, back.records().size());
		SwapJournal oneClosed = back.put(record("open3",
				SwapJournal.Stage.COMPLETED));
		assertTrue(oneClosed.canAdd());
		SwapJournal added = oneClosed.put(record("new", SwapJournal.Stage.PREPARED));
		assertEquals(SwapJournal.MAX_RECORDS, added.records().size());
		assertNull(added.find("open3"));
		assertTrue(added.find("new") != null);
	}

	@Test
	public void aPaidOutAmountIsStoredInItsOwnFormatAndReadBack()
			throws Exception {
		BigInteger given = new BigInteger("987654321");
		SwapJournal.Record open = record("a", SwapJournal.Stage.SENT);
		SwapJournal.Record done = record("b", SwapJournal.Stage.COMPLETED);
		assertNull(done.paidOut);
		byte[] before = SwapJournal.empty().put(open).put(done).toBytes();
		assertEquals(SwapJournal.FORMAT, before[0]);
		assertArrayEquals(before, SwapJournal.fromBytes(before).toBytes());
		SwapJournal.Record paid = done.with(SwapJournal.Stage.COMPLETED,
				done.depositHashes, "EF", given);
		assertEquals(given, paid.paidOut);
		byte[] raw = SwapJournal.fromBytes(before).put(paid).toBytes();
		assertEquals(SwapJournal.FORMAT_PAID_OUT, raw[0]);
		SwapJournal back = SwapJournal.fromBytes(raw);
		assertEquals(2, back.records().size());
		SwapJournal.Record b = back.find("b");
		assertEquals(given, b.paidOut);
		assertEquals("EF", b.outHash);
		assertEquals(ThorAsset.USDT, b.to.own);
		assertEquals(BigInteger.ONE, b.expectedOut);
		SwapJournal.Record a = back.find("a");
		assertNull(a.paidOut);
		assertEquals(SwapJournal.Stage.SENT, a.stage);
		assertEquals(ThorAsset.USDT, a.to.own);
		assertEquals("ab", a.depositHash());
		assertArrayEquals(raw, back.toBytes());
		assertEquals(given, b.with(SwapJournal.Stage.COMPLETED,
				b.depositHashes, "EF").paidOut);
		assertNull(b.with(SwapJournal.Stage.REFUNDED, b.depositHashes,
				"EF").paidOut);
		assertNull(open.with(SwapJournal.Stage.SWAPPING, open.depositHashes,
				"", given).paidOut);
		assertNull(done.with(SwapJournal.Stage.COMPLETED, done.depositHashes,
				"", BigInteger.ZERO).paidOut);
		byte[] plain = back.put(b.with(SwapJournal.Stage.COMPLETED,
				b.depositHashes, "EF", null)).toBytes();
		assertEquals(SwapJournal.FORMAT, plain[0]);
		byte[] short3 = before.clone();
		short3[0] = SwapJournal.FORMAT_PAID_OUT;
		for (byte[] bad : new byte[][] {short3,
				new String(raw, StandardCharsets.ISO_8859_1).replace(
						"987654321", "98765432x").getBytes(
						StandardCharsets.ISO_8859_1),
				new String(raw, StandardCharsets.ISO_8859_1).replace(
						"987654321", "000000000").getBytes(
						StandardCharsets.ISO_8859_1),
				new String(raw, StandardCharsets.ISO_8859_1).replace(
						"\tCOMPLETED", "\bREFUNDED").getBytes(
						StandardCharsets.ISO_8859_1)}) {
			try {
				SwapJournal.fromBytes(bad);
				fail("unreadable bytes were accepted");
			} catch (IOException expected) {
				assertNotNull(expected);
			}
		}
	}

	private static String paidStatus(String memo, String more) {
		return "{\"stages\":{\"inbound_observed\":{\"completed\":true},"
				+ "\"outbound_signed\":{\"completed\":true}},"
				+ "\"out_txs\":[{\"id\":\"FF00\",\"memo\":\"" + memo + "\""
				+ more + "}]}";
	}

	@Test
	public void aStatusCarriesThePayoutOnlyOfOnePlainOutTransaction()
			throws Exception {
		String coins = ",\"to_address\":\"" + DEST + "\",\"coins\":"
				+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"12345\"}]";
		ThorStatus paid = ThorStatus.parse(paidStatus("OUT:AB", coins));
		assertEquals(ThorStatus.Stage.COMPLETED, paid.stage);
		assertNotNull(paid.payout);
		assertEquals("ETH.ETH", paid.payout.asset);
		assertEquals(DEST, paid.payout.address);
		assertEquals(BigInteger.valueOf(12345), paid.payout.amount);
		assertTrue(paid.sameAs(ThorStatus.parse(paidStatus("OUT:AB", ""))));
		ThorStatus refund = ThorStatus.parse(paidStatus("REFUND:AB", coins));
		assertEquals(ThorStatus.Stage.REFUNDED, refund.stage);
		assertNull(refund.payout);
		String[] none = {
				"",
				",\"to_address\":\"" + DEST + "\"",
				",\"coins\":[{\"asset\":\"ETH.ETH\",\"amount\":\"12345\"}]",
				",\"to_address\":\"" + DEST + "\",\"coins\":[]",
				",\"to_address\":\"" + DEST + "\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"1\"},"
						+ "{\"asset\":\"ETH.ETH\",\"amount\":\"2\"}]",
				",\"to_address\":\"" + DEST + "\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"0\"}]",
				",\"to_address\":\"" + DEST + "\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"-5\"}]",
				",\"to_address\":\"" + DEST + "\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"1.5\"}]",
				",\"to_address\":\"" + DEST + "\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\"}]",
				",\"to_address\":\"\",\"coins\":"
						+ "[{\"asset\":\"ETH.ETH\",\"amount\":\"12345\"}]"};
		for (String more : none) {
			ThorStatus s = ThorStatus.parse(paidStatus("OUT:AB", more));
			assertEquals(more, ThorStatus.Stage.COMPLETED, s.stage);
			assertEquals(more, "FF00", s.outHash);
			assertNull(more, s.payout);
		}
		ThorStatus twice = ThorStatus.parse("{\"stages\":{"
				+ "\"inbound_observed\":{\"completed\":true},"
				+ "\"outbound_signed\":{\"completed\":true}},"
				+ "\"out_txs\":[{\"id\":\"FF00\",\"memo\":\"OUT:AB\"" + coins
				+ "},{\"id\":\"FF01\",\"memo\":\"OUT:AB\"" + coins + "}]}");
		assertEquals(ThorStatus.Stage.COMPLETED, twice.stage);
		assertNull(twice.payout);
	}

	@Test
	public void journalsFromAnOlderBuildStayReadable() throws Exception {
		java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
		java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
		int n = SwapJournal.MAX_RECORDS + 50;
		out.writeByte(SwapJournal.FORMAT);
		out.writeInt(n);
		for (int i = 0; i < n; i++) {
			out.writeUTF("old" + i);
			out.writeLong(5L);
			out.writeUTF("w1");
			out.writeUTF("w2");
			out.writeUTF("ETH");
			out.writeUTF("DAI");
			out.writeUTF("10");
			out.writeUTF("9");
			out.writeUTF("8");
			out.writeUTF(DEST);
			out.writeUTF("=:ETH.DAI:" + DEST + ":1/1/0");
			out.writeUTF(ThorFake.VAULT);
			out.writeLong(99L);
			out.writeByte(4);
			for (int h = 0; h < 4; h++) out.writeUTF("ab" + h);
			out.writeUTF("SENT");
			out.writeUTF("");
		}
		out.flush();
		SwapJournal old = SwapJournal.fromBytes(bytes.toByteArray());
		assertEquals(n, old.records().size());
		assertEquals("ab3", old.find("old0").depositHash());
		assertFalse(old.canAdd());
		SwapJournal moved = old.put(record("old1", SwapJournal.Stage.COMPLETED));
		assertEquals(n, SwapJournal.fromBytes(moved.toBytes()).records().size());
	}

	@Test
	public void worstCaseOutTakesTheZerionShareOffTheLimit() {
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.ETH);
		assertEquals(new BigInteger("29353990000"), SwapPlan.worstCaseOut(
				new BigInteger("29502000000"), BigInteger.valueOf(50_000_000L),
				fee));
		assertEquals(BigInteger.valueOf(9_949L), SwapPlan.worstCaseOut(
				BigInteger.valueOf(10_000L), BigInteger.valueOf(1L), fee));
		assertEquals(new BigInteger("29502000000"), SwapPlan.worstCaseOut(
				new BigInteger("29502000000"), BigInteger.valueOf(50_000_000L),
				null));
		assertEquals(BigInteger.ZERO, SwapPlan.worstCaseOut(BigInteger.ZERO,
				BigInteger.valueOf(50_000_000L), fee));
	}

	@Test
	public void swapPlanRefusesAFarOrPastExpiry() {
		long[] bad = {ThorFake.NOW, ThorFake.NOW - 5,
				ThorFake.NOW + ThorCrossCheck.MAX_EXPIRY_SECONDS + 1,
				4_000_000_000L};
		for (long expiry : bad) {
			try {
				new SwapPlan(ThorAffiliate.Route.THORCHAIN, "w1", "w2",
						EthSwapRig.OWN, ThorAsset.ETH, ThorAsset.DAI,
						new BigInteger("100000000000000000"),
						BigInteger.valueOf(10_000_000L), DEST, "=:x", ThorFake.VAULT,
						EthSwapRig.ROUTER, expiry, BigInteger.TEN, BigInteger.TEN,
						BigInteger.ONE, ThorFake.A, ThorFake.B, null, ThorFake.NOW);
				fail(String.valueOf(expiry));
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	@Test
	public void endpointsNeedTwoOperators() {
		assertFalse(ThorEndpoints.defaults().enabled);
		assertEquals(ThorEndpoints.DEFAULT_A, ThorEndpoints.defaults().a);
		assertEquals(ThorEndpoints.DEFAULT_B, ThorEndpoints.defaults().b);
		assertTrue(ThorEndpoints.defaults().independent());
		assertFalse(ThorEndpoints.defaults().usable());
		assertTrue(new ThorEndpoints(true, ThorEndpoints.DEFAULT_A,
				ThorEndpoints.DEFAULT_B).usable());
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
	public void aVaultEntryWithoutItsKeyIsListedButNeverKeyed() throws Exception {
		String keyed = "{\"pub_key\":\"thorpub1one\",\"pub_key_eddsa\":"
				+ "\"thorpub1two\",\"status\":\"ActiveVault\",\"addresses\":"
				+ "[{\"chain\":\"BTC\",\"address\":\"bc1qone\"},"
				+ "{\"chain\":\"ETH\",\"address\":\"0xAbC1\"}]}";
		String bare = "{\"status\":\"ActiveVault\",\"addresses\":"
				+ "[{\"chain\":\"BTC\",\"address\":\"bc1qtwo\"}]}";
		String empty = "{\"pub_key\":\"\",\"status\":\"ActiveVault\","
				+ "\"addresses\":[{\"chain\":\"BTC\",\"address\":"
				+ "\"bc1qthree\"}]}";
		String other = "{\"pub_key_eddsa\":\"thorpub1two\",\"status\":"
				+ "\"RetiringVault\",\"addresses\":[{\"chain\":\"BTC\","
				+ "\"address\":\"bc1qfour\"}]}";
		String again = "{\"status\":\"ActiveVault\",\"addresses\":"
				+ "[{\"chain\":\"ETH\",\"address\":\"0xabc1\"}]}";
		String gone = "{\"status\":\"InactiveVault\",\"addresses\":"
				+ "[{\"chain\":\"BTC\",\"address\":\"bc1qone\"}]}";
		ThorVaults v = ThorVaults.parse("[" + keyed + "," + bare + "," + empty
				+ "," + other + "," + gone + "]");
		assertTrue(v.isActive("BTC", "bc1qone"));
		assertTrue(v.keyed("BTC", "bc1qone"));
		assertTrue(v.keyed("btc", "BC1QONE"));
		assertTrue(v.keyed("ETH", "0xabc1"));
		assertEquals(2, v.keysOf("BTC", "bc1qone").size());
		assertTrue(v.isActive("BTC", "bc1qtwo"));
		assertFalse(v.keyed("BTC", "bc1qtwo"));
		assertTrue(v.isActive("BTC", "bc1qthree"));
		assertFalse(v.keyed("BTC", "bc1qthree"));
		assertTrue(v.isRetiring("BTC", "bc1qfour"));
		assertFalse(v.keyed("BTC", "bc1qfour"));
		assertEquals(1, v.keysOf("BTC", "bc1qfour").size());
		assertFalse(v.keyed("BTC", "bc1qfive"));
		assertFalse(v.keyed("LTC", "bc1qone"));
		assertTrue(v.names("bc1qtwo"));
		ThorVaults twice = ThorVaults.parse("[" + keyed + "," + again + "]");
		assertTrue(twice.isActive("ETH", "0xabc1"));
		assertFalse(twice.keyed("ETH", "0xabc1"));
		assertTrue(twice.keyed("BTC", "bc1qone"));
		try {
			ThorVaults.parse("[{\"pub_key\":7,\"status\":\"ActiveVault\","
					+ "\"addresses\":[]}]");
			fail("a key that is no text was read");
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.MALFORMED, e.reason());
		}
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
				BigInteger.valueOf(20_000L), ThorFake.A, ThorFake.B,
				ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
						ThorAsset.DAI), ThorFake.NOW);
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
