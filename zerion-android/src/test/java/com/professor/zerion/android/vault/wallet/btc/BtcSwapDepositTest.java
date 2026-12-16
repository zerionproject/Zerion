package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyEngine;
import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyMergeException;

import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.TransactionOutput;
import org.bitcoinj.core.Utils;
import org.bitcoinj.script.Script;
import org.bitcoinj.script.ScriptPattern;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BtcSwapDepositTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String VAULT =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	private static final String OTHER =
			"bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g";
	private static final String TX0 =
			"2222222222222222222222222222222222222222222222222222222222222222";
	private static final String TX1 =
			"3333333333333333333333333333333333333333333333333333333333333333";
	private static final byte[] MEMO =
			"=:e:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:29502e6/1/0"
					.getBytes(StandardCharsets.US_ASCII);
	private static final byte[] SWAP = filled(32, 7);

	private final List<String> httpCalls = new ArrayList<>();

	private static byte[] filled(int n, int v) {
		byte[] b = new byte[n];
		Arrays.fill(b, (byte) v);
		return b;
	}

	private BtcWallet wallet(FakeElectrum e, PendingLog log,
			PrivacyEngine.Policy policy) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host",
				50001, "walletA", new FakeElectrum.RecordingFactory(e),
				(url, tag) -> {
					httpCalls.add(url);
					return null;
				});
		w.setPendingLog(log);
		w.setPrivacyStore(new BtcWalletPrivacyTest.MemStore());
		w.setPrivacyPolicy(policy);
		return w;
	}

	private BtcWallet wallet(FakeElectrum e) {
		return wallet(e, new BroadcastDurabilityTest.MemLog(),
				PrivacyEngine.Policy.STANDARD);
	}

	private static FakeElectrum funded(long sat) {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, sat);
		return e;
	}

	private static Transaction tx(String rawHex) {
		return new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(rawHex));
	}

	private static boolean ownChange(String address) {
		for (int i = 0; i < 25; i++) {
			if (TestKeys.changeAddress(MNEMONIC, 0, i).equals(address)) {
				return true;
			}
		}
		return false;
	}

	private static byte[] opReturnData(TransactionOutput o) {
		Script s = o.getScriptPubKey();
		assertTrue(ScriptPattern.isOpReturn(s));
		assertEquals(2, s.getChunks().size());
		return s.getChunks().get(1).data;
	}

	@Test
	public void depositHasOnlyTheVaultChangeAndMemoOutputs() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		assertEquals(3, plan.outputCount());
		assertEquals(VAULT, plan.vault);
		assertEquals(40_000, plan.amountSat);
		assertEquals(-(40_000 + plan.feeSat), plan.netSat);
		String txid = w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		assertEquals(plan.txid, txid);
		assertEquals(1, e.broadcasts.size());
		assertEquals(e.lastBroadcastTxid(), txid);
		Transaction t = tx(e.broadcasts.get(0));
		List<TransactionOutput> outs = t.getOutputs();
		assertEquals(3, outs.size());
		assertEquals(VAULT, outs.get(0).getScriptPubKey()
				.getToAddress(BtcKeys.PARAMS, true).toString());
		assertEquals(40_000, outs.get(0).getValue().value);
		assertTrue(ownChange(outs.get(1).getScriptPubKey()
				.getToAddress(BtcKeys.PARAMS, true).toString()));
		assertEquals(plan.changeSat, outs.get(1).getValue().value);
		assertEquals(0, outs.get(2).getValue().value);
		assertArrayEquals(MEMO, opReturnData(outs.get(2)));
		long paid = 0;
		for (TransactionOutput o : outs) paid += o.getValue().value;
		assertEquals(plan.feeSat, 100_000 - paid);
		assertTrue(plan.feeSat >= (long) Math.ceil(t.getVsize() * 5.0));
		assertTrue(plan.feeRateSatPerVb() >= 5.0);
		assertEquals(1, t.getInputs().size());
		for (TransactionInput in : t.getInputs()) {
			assertEquals(BtcTx.DEPOSIT_SEQUENCE, in.getSequenceNumber());
		}
		assertFalse(t.isOptInFullRBF());
		assertTrue(httpCalls.isEmpty());
	}

	@Test
	public void depositPaysTheHigherOfTheWalletRateAndTheSwapAsk()
			throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 12.0, 9.0);
		w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		Transaction t = tx(e.broadcasts.get(0));
		assertTrue(plan.feeSat >= (long) Math.ceil(t.getVsize() * 12.0));
		assertTrue((double) plan.feeSat / t.getVsize() >= 12.0);
	}

	@Test
	public void dustChangeGoesToTheFeeAndLeavesTwoOutputs() throws Exception {
		FakeElectrum e = funded(40_600);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 2.0, 2.0);
		assertEquals(2, plan.outputCount());
		assertEquals(0, plan.changeSat);
		assertEquals(600, plan.feeSat);
		w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		List<TransactionOutput> outs = tx(e.broadcasts.get(0)).getOutputs();
		assertEquals(2, outs.size());
		assertEquals(40_000, outs.get(0).getValue().value);
		assertArrayEquals(MEMO, opReturnData(outs.get(1)));
	}

	@Test
	public void aRateBelowTheSwapAskIsRefused() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.ScanResult scan = w.scan();
		IOException low = assertThrows(IOException.class, () -> w.planSwapDeposit(
				scan, VAULT, 40_000, MEMO, SWAP, 3.0, 5.0));
		assertEquals(BtcWallet.ERR_SWAP_FEE_RATE, low.getMessage());
		IOException none = assertThrows(IOException.class, () -> w.planSwapDeposit(
				scan, VAULT, 40_000, MEMO, SWAP, 3.0, 0.0));
		assertEquals(BtcWallet.ERR_SWAP_FEE_RATE, none.getMessage());
		IOException high = assertThrows(IOException.class, () -> w.planSwapDeposit(
				scan, VAULT, 40_000, MEMO, SWAP, 150.0, 101.0));
		assertEquals(BtcWallet.ERR_SWAP_FEE_RATE, high.getMessage());
		IOException nan = assertThrows(IOException.class, () -> w.planSwapDeposit(
				scan, VAULT, 40_000, MEMO, SWAP, 5.0, Double.NaN));
		assertEquals(BtcWallet.ERR_SWAP_FEE_RATE, nan.getMessage());
		assertTrue(e.broadcasts.isEmpty());
	}

	@Test
	public void memoAndInputsAreBounded() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.ScanResult scan = w.scan();
		assertThrows(IOException.class, () -> w.planSwapDeposit(scan, VAULT,
				40_000, filled(81, 'a'), SWAP, 5.0, 5.0));
		assertThrows(IOException.class, () -> w.planSwapDeposit(scan, VAULT,
				40_000, new byte[1], SWAP, 5.0, 5.0));
		assertThrows(IOException.class, () -> w.planSwapDeposit(scan, VAULT,
				40_000, MEMO, new byte[31], 5.0, 5.0));
		IOException bad = assertThrows(IOException.class, () -> w.planSwapDeposit(
				scan, "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyv", 40_000, MEMO,
				SWAP, 5.0, 5.0));
		assertEquals(BtcWallet.ERR_INVALID_ADDRESS, bad.getMessage());
		assertThrows(IOException.class, () -> w.planSwapDeposit(scan, VAULT,
				200, MEMO, SWAP, 5.0, 5.0));
		byte[] longest = filled(80, 'b');
		BtcWallet.DepositPlan plan = w.planSwapDeposit(scan, VAULT, 40_000,
				longest, SWAP, 5.0, 5.0);
		w.signDeposit(plan, VAULT, 40_000, longest, SWAP);
		TransactionOutput data = tx(e.broadcasts.get(0)).getOutputs().get(2);
		assertArrayEquals(longest, opReturnData(data));
		assertTrue(data.getScriptBytes().length <= 83);
	}

	@Test
	public void theSignedDepositIsTheReviewedDeposit() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		assertEquals(BtcWallet.depositReviewFingerprint(plan.txFingerprint,
				SWAP), plan.fingerprint);
		assertNotEquals(plan.fingerprint, BtcWallet.depositReviewFingerprint(
				plan.txFingerprint, filled(32, 8)));
		BtcWallet.DepositPlan otherSwap = w.planSwapDeposit(w.scan(), VAULT,
				40_000, MEMO, filled(32, 8), 5.0, 5.0);
		assertEquals(plan.txFingerprint, otherSwap.txFingerprint);
		assertNotEquals(plan.fingerprint, otherSwap.fingerprint);
		for (IOException ex : Arrays.asList(
				assertThrows(IOException.class, () -> w.signDeposit(plan, OTHER,
						40_000, MEMO, SWAP)),
				assertThrows(IOException.class, () -> w.signDeposit(plan, VAULT,
						40_001, MEMO, SWAP)),
				assertThrows(IOException.class, () -> w.signDeposit(plan, VAULT,
						40_000, filled(MEMO.length, 'x'), SWAP)),
				assertThrows(IOException.class, () -> w.signDeposit(plan, VAULT,
						40_000, MEMO, filled(32, 8))))) {
			assertEquals(BtcWallet.ERR_PLAN_CHANGED, ex.getMessage());
		}
		BtcWallet stranger = wallet(funded(100_000));
		BtcWallet.DepositPlan foreign = stranger.planSwapDeposit(
				stranger.scan(), VAULT, 40_000, MEMO, SWAP, 5.0, 5.0);
		IOException owner = assertThrows(IOException.class,
				() -> w.signDeposit(foreign, VAULT, 40_000, MEMO, SWAP));
		assertEquals(BtcWallet.ERR_PLAN_CHANGED, owner.getMessage());
		assertTrue(e.broadcasts.isEmpty());
		assertEquals(plan.txid, w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP));
		assertEquals(plan.txid, e.lastBroadcastTxid());
	}

	@Test
	public void theGateReleasesOnlyTheReviewedDepositOnce() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		SwapDepositGate<String> gate = new SwapDepositGate<>();
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, SWAP, true, "walletA"));
		gate.prepare(plan, "swap", "walletA");
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, filled(32, 8), true,
						"walletA"));
		assertNull(gate.pending());
		gate.prepare(plan, "swap", "walletA");
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint + "0", SWAP, true,
						"walletA"));
		assertNull(gate.pending());
		gate.prepare(plan, "swap", "walletA");
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, SWAP, true, "walletB"));
		assertNull(gate.pending());
		gate.prepare(plan, "swap", "walletA");
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, SWAP, false, "walletA"));
		assertSame(plan, gate.pending());
		SwapDepositGate.Authorized<String> a =
				gate.authorize(plan.fingerprint, SWAP, true, "walletA");
		assertSame(plan, a.plan);
		assertEquals("swap", a.swap);
		assertNull(gate.pending());
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, SWAP, true, "walletA"));
		gate.prepare(plan, "swap", "walletA");
		gate.clear();
		assertNull(gate.pending());
		assertThrows(SendGate.AuthorizationException.class,
				() -> gate.authorize(plan.fingerprint, SWAP, true, "walletA"));
	}

	private static boolean listed(BtcWallet.ScanResult scan, String outpoint) {
		for (BtcWallet.OwnedUtxo u : scan.utxos) {
			if ((u.txHash + ":" + u.txPos).equals(outpoint)) return true;
		}
		return false;
	}

	@Test
	public void aDepositCannotBeReplacedOrSpentByAChild() throws Exception {
		FakeElectrum e = funded(100_000);
		e.serverLike = true;
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(e, log, PrivacyEngine.Policy.STANDARD);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		String txid = w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		for (TransactionInput in : tx(e.broadcasts.get(0)).getInputs()) {
			assertTrue(in.getSequenceNumber() > 0xfffffffdL);
		}
		String change = txid + ":1";
		BtcWallet.ScanResult after = w.scan();
		assertTrue(listed(after, change));
		assertFalse(listed(after, TX0 + ":0"));
		Set<String> held = w.heldOutpoints();
		for (int i = 0; i < 3; i++) assertTrue(held.contains(txid + ":" + i));
		assertThrows(IOException.class,
				() -> w.planSend(after, OTHER, 1_000, 1.0, false, null, false));
		assertThrows(IOException.class,
				() -> w.planSend(OTHER, 1_000, 1.0, false, null, false));
		assertThrows(IOException.class, () -> w.planSwapDeposit(after, VAULT,
				1_000, MEMO, SWAP, 5.0, 5.0));
		BtcWallet.ScanResult again = w.scan();
		assertThrows(IOException.class,
				() -> w.planSend(again, OTHER, 1_000, 1.0, false, null, false));
		assertTrue(w.openDepositTxids().contains(txid));
		assertEquals(1, e.broadcasts.size());
		e.confirm(txid, e.tip);
		BtcWallet.ScanResult mined = w.scan();
		assertFalse(w.heldOutpoints().contains(change));
		assertTrue(w.openDepositTxids().isEmpty());
		BtcWallet.SendPlan child = w.planSend(mined, OTHER, 1_000, 1.0, false,
				null, false);
		assertTrue(child.outpoints.contains(change));
	}

	@Test
	public void normalSendChangeStaysSpendableAtOnceLikeBefore()
			throws Exception {
		FakeElectrum e = funded(100_000);
		e.serverLike = true;
		BtcWallet w = wallet(e, new BroadcastDurabilityTest.MemLog(),
				PrivacyEngine.Policy.STANDARD);
		String txid = w.signPlan(w.planSend(OTHER, 40_000, 2.0, false, null,
				false));
		BtcWallet.ScanResult after = w.scan();
		String change = null;
		for (BtcWallet.OwnedUtxo u : after.utxos) {
			if (u.txHash.equals(txid)) change = u.txHash + ":" + u.txPos;
		}
		assertTrue(change != null);
		assertFalse(w.heldOutpoints().contains(change));
		BtcWallet.SendPlan next = w.planSend(after, OTHER, 1_000, 1.0, false,
				null, false);
		assertTrue(next.outpoints.contains(change));
	}

	@Test
	public void aDepositWhoseCoinsWereSpentElsewhereIsGone() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e, new BroadcastDurabilityTest.MemLog(),
				PrivacyEngine.Policy.STANDARD);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		String txid = w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		assertTrue(w.goneDepositTxids().isEmpty());
		e.unspent.get(TestKeys.scriptHash(MNEMONIC, 0, 0)).clear();
		e.addHistoryOnly(TestKeys.scriptHash(MNEMONIC, 0, 0), TX1);
		w.scan();
		assertTrue(w.goneDepositTxids().contains(txid));
		assertTrue(w.openDepositTxids().isEmpty());
		assertFalse(w.mayHaveBroadcast(txid));
	}

	@Test
	public void aBroadcastAttemptCountsAsPossiblySent() throws Exception {
		FakeElectrum e = funded(100_000);
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(e, log, PrivacyEngine.Policy.STANDARD);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		assertFalse(w.mayHaveBroadcast(plan.txid));
		e.broadcastError = new IOException("connection reset");
		assertThrows(BroadcastUncertainException.class,
				() -> w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP));
		assertTrue(w.mayHaveBroadcast(plan.txid));
		PendingLog broken = new PendingLog() {
			@Override
			public List<PendingTx> all() {
				return new ArrayList<>();
			}

			@Override
			public void put(PendingTx tx) {
			}

			@Override
			public List<PendingTx> allOrThrow() throws Exception {
				throw new IOException("unreadable");
			}
		};
		BtcWallet blind = wallet(funded(100_000), broken,
				PrivacyEngine.Policy.STANDARD);
		assertTrue(blind.mayHaveBroadcast(plan.txid));
	}

	@Test
	public void normalSendsKeepTheirReplaceableShapeAndSpendableChange()
			throws Exception {
		FakeElectrum e = funded(100_000);
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(e, log, PrivacyEngine.Policy.STANDARD);
		BtcWallet.SendPlan plan = w.planSend(OTHER, 40_000, 2.0, false, null,
				false);
		String txid = w.signPlan(plan);
		Transaction t = tx(e.broadcasts.get(0));
		for (TransactionInput in : t.getInputs()) {
			assertEquals(0xfffffffdL, in.getSequenceNumber());
		}
		for (TransactionOutput o : t.getOutputs()) {
			assertFalse(ScriptPattern.isOpReturn(o.getScriptPubKey()));
		}
		Set<String> held = w.heldOutpoints();
		assertTrue(held.contains(TX0 + ":0"));
		for (int i = 0; i < t.getOutputs().size(); i++) {
			assertFalse(held.contains(txid + ":" + i));
		}
		assertTrue(httpCalls.isEmpty());
	}

	@Test
	public void strictPrivacyRefusesADepositThatJoinsClusters() throws Exception {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 30_000);
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 1), TX1, 0, 40_000);
		BtcWallet w = wallet(e, new BroadcastDurabilityTest.MemLog(),
				PrivacyEngine.Policy.STRICT);
		PrivacyMergeException ex = assertThrows(PrivacyMergeException.class,
				() -> w.planSwapDeposit(w.scan(), VAULT, 50_000, MEMO, SWAP,
						5.0, 5.0));
		assertEquals(2, ex.clusterCount);
		BtcWallet.DepositPlan single = w.planSwapDeposit(w.scan(), VAULT,
				20_000, MEMO, SWAP, 5.0, 5.0);
		assertEquals(1, single.outpoints.size());
		assertTrue(e.broadcasts.isEmpty());
	}

	@Test
	public void depositNeverReachesOutForPayjoin() throws Exception {
		FakeElectrum e = funded(100_000);
		BtcWallet w = wallet(e);
		BtcWallet.DepositPlan plan = w.planSwapDeposit(w.scan(), VAULT, 40_000,
				MEMO, SWAP, 5.0, 5.0);
		w.signDeposit(plan, VAULT, 40_000, MEMO, SWAP);
		Transaction t = tx(e.broadcasts.get(0));
		Set<String> spent = new HashSet<>();
		for (TransactionInput in : t.getInputs()) {
			spent.add(in.getOutpoint().getHash() + ":" + in.getOutpoint().getIndex());
		}
		assertEquals(new HashSet<>(plan.outpoints), spent);
		assertEquals(new HashSet<>(Arrays.asList(TX0 + ":0")), spent);
		assertTrue(httpCalls.isEmpty());
	}
}
