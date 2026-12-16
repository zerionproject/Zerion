package com.professor.zerion.android.vault.wallet.btc;

import org.junit.Test;

import java.io.IOException;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SpSweepRecordTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String DESTINATION =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";
	private static final String COIN_TX = "ab".repeat(32);
	private static final String SWEEP_TX = "cd".repeat(32);
	private static final long MINUTE = 60_000L;

	private static BtcWallet wallet(FakeElectrum backend, PendingLog log) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("primary.example:50001"),
				ElectrumEndpoint.parse("other.example:50001"), "walletA",
				(endpoint, socksPort, tag) -> backend, (url, tag) -> null);
		w.setPendingLog(log);
		return w;
	}

	private static byte[] script(byte[] xonly) {
		byte[] spk = new byte[34];
		spk[0] = 0x51;
		spk[1] = 0x20;
		System.arraycopy(xonly, 0, spk, 2, 32);
		return spk;
	}

	private static SilentPaymentScanner.Found coin(FakeElectrum backend,
			byte[] xonly, byte[] tweak) {
		backend.addUtxo(BtcKeys.scriptHashOfBytes(script(xonly)), COIN_TX, 0,
				100_000);
		return new SilentPaymentScanner.Found(COIN_TX, 0, 100_000, xonly,
				tweak);
	}

	private static byte[] randomBytes() {
		byte[] b = new byte[32];
		new SecureRandom().nextBytes(b);
		return b;
	}

	private static SilentPaymentScanner.Found ownCoin(FakeElectrum backend)
			throws Exception {
		byte[] tweak = randomBytes();
		tweak[0] &= 0x7f;
		BtcKeys.Account account =
				BtcKeys.Account.fromMnemonic(MNEMONIC.toCharArray(), 0);
		BigInteger priv = account.silentSpendPriv().add(new BigInteger(1, tweak))
				.mod(org.bitcoinj.core.ECKey.CURVE.getN());
		account.close();
		byte[] pub = org.bitcoinj.core.ECKey.fromPrivate(priv).getPubKey();
		return coin(backend, Arrays.copyOfRange(pub, 1, 33), tweak);
	}

	private static String spendOf(FakeElectrum backend,
			SilentPaymentScanner.Found c) {
		org.bitcoinj.core.Transaction spend =
				new org.bitcoinj.core.Transaction(BtcKeys.PARAMS);
		spend.addInput(org.bitcoinj.core.Sha256Hash.wrap(c.txid), c.vout,
				new org.bitcoinj.script.ScriptBuilder().build());
		spend.addOutput(org.bitcoinj.core.Coin.valueOf(c.valueSat - 1000),
				new org.bitcoinj.script.Script(script(randomBytes())));
		String id = spend.getTxId().toString();
		backend.txs.put(id, org.bitcoinj.core.Utils.HEX.encode(
				spend.bitcoinSerialize()));
		return id;
	}

	private static PendingTx sweepRecord(SilentPaymentScanner.Found c,
			String state, long createdAt) {
		return new PendingTx("p1", SWEEP_TX, "00",
				Collections.singletonList(c.txid + ":" + c.vout), state,
				createdAt, -c.valueSat, true, Collections.singletonList(
						BtcKeys.scriptHashOfBytes(script(c.xonly))));
	}

	@Test
	public void aSweepIsRecordedWithItsSilentPaymentInputs() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = ownCoin(backend);
		BtcWallet.SpSweepPlan plan = w.planSweepSilentPayments(
				Collections.singletonList(c), DESTINATION, 5.0);
		w.signSpSweep(plan);
		PendingTx record = log.only();
		assertEquals(PendingTx.SENT, record.state);
		assertTrue(record.silent);
		assertEquals(Collections.singletonList(
				BtcKeys.scriptHashOfBytes(script(c.xonly))),
				record.inputScripts);
		IOException again = assertThrows(IOException.class,
				() -> w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0));
		assertEquals(BtcWallet.ERR_SP_NONE, again.getMessage());
	}

	@Test
	public void aSecondSweepOfTheSameCoinsIsRefusedAtSign() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = ownCoin(backend);
		BtcWallet.SpSweepPlan a = w.planSweepSilentPayments(
				Collections.singletonList(c), DESTINATION, 5.0);
		BtcWallet.SpSweepPlan b = w.planSweepSilentPayments(
				Collections.singletonList(c), DESTINATION, 7.0);
		w.signSpSweep(a);
		IOException refused = assertThrows(IOException.class,
				() -> w.signSpSweep(b));
		assertEquals(BtcWallet.ERR_PLAN_CHANGED, refused.getMessage());
		assertEquals(1, backend.broadcasts.size());
	}

	@Test
	public void aRegularScanNeverSettlesASilentPaymentRecord()
			throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis()));
		for (int i = 0; i < 4; i++) {
			w.scan();
			assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
		}
		backend.txs.put(SWEEP_TX, "00");
		w.scan();
		assertEquals("a known sweep is sent, not settled", PendingTx.SENT,
				log.map.get("p1").state);
		assertEquals("the held note counts the sweep", 100_000,
				w.scan().heldSat);
		assertTrue(!log.stateHistory.contains(PendingTx.SETTLED));
		IOException held = assertThrows(IOException.class,
				() -> w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0));
		assertEquals(BtcWallet.ERR_SP_NONE, held.getMessage());
	}

	@Test
	public void aRejectedSweepFreesItsCoinsAfterTheMissRule() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		long[] now = {200 * MINUTE};
		w.setClock(() -> now[0]);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT, 0L));
		for (int i = 0; i < 3; i++) {
			w.scan();
			assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
			IOException held = assertThrows(IOException.class,
					() -> w.planSweepSilentPayments(
							Collections.singletonList(c), DESTINATION, 5.0));
			assertEquals(BtcWallet.ERR_SP_NONE, held.getMessage());
			now[0] += 11 * MINUTE;
		}
		w.scan();
		assertEquals(PendingTx.FAILED, log.map.get("p1").state);
		assertEquals("the coin can be swept again",
				Collections.singletonList(c.txid + ":" + c.vout),
				w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0).outpoints);
	}

	@Test
	public void aRecentRejectedSweepStaysHeldDuringTheGrace() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis()));
		for (int i = 0; i < 5; i++) {
			w.scan();
		}
		assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
	}

	@Test
	public void anUnreachableLookupChangesNothing() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT, 0L));
		backend.transportErrorOnGetTransaction = true;
		for (int i = 0; i < 5; i++) {
			w.scan();
		}
		assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
	}

	@Test
	public void aConfirmedSweepIsSettledAndItsCoinsStaySpent()
			throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		String sh = BtcKeys.scriptHashOfBytes(script(c.xonly));
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis()));
		backend.unspent.remove(sh);
		backend.history.get(sh).add(new ElectrumClient.HistItem(
				spendOf(backend, c), 0));
		w.scan();
		assertEquals("a sweep still in the mempool stays held", PendingTx.SENT,
				log.map.get("p1").state);
		List<ElectrumClient.HistItem> confirmed = new ArrayList<>();
		for (ElectrumClient.HistItem h : backend.history.get(sh)) {
			confirmed.add(new ElectrumClient.HistItem(h.txHash,
					h.height > 0 ? h.height : backend.tip));
		}
		backend.history.put(sh, confirmed);
		w.scan();
		assertEquals(PendingTx.SETTLED, log.map.get("p1").state);
		IOException spent = assertThrows(IOException.class,
				() -> w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0));
		assertEquals(BtcWallet.ERR_SP_NONE, spent.getMessage());
		int writes = log.stateHistory.size();
		w.scan();
		assertEquals("a settled record is left alone", writes,
				log.stateHistory.size());
		assertNotEquals(PendingTx.FAILED, log.map.get("p1").state);
	}

	@Test
	public void emptyAnswersDoNotSettleASweep() throws Exception {
		for (String state : Arrays.asList(PendingTx.POSSIBLY_SENT,
				PendingTx.SENT)) {
			FakeElectrum backend = new FakeElectrum();
			BroadcastDurabilityTest.MemLog log =
					new BroadcastDurabilityTest.MemLog();
			BtcWallet w = wallet(backend, log);
			SilentPaymentScanner.Found c = coin(backend, randomBytes(),
					randomBytes());
			String sh = BtcKeys.scriptHashOfBytes(script(c.xonly));
			log.put(sweepRecord(c, state, System.currentTimeMillis()));
			backend.unspent.remove(sh);
			backend.history.remove(sh);
			for (int i = 0; i < 4; i++) {
				w.scan();
			}
			assertEquals(state, log.map.get("p1").state);
			backend.addHistoryOnly(sh, COIN_TX);
			w.scan();
			assertEquals("a funding entry is no spend", state,
					log.map.get("p1").state);
			assertTrue(!log.stateHistory.contains(PendingTx.SETTLED));
			assertEquals(100_000, w.scan().heldSat);
		}
	}

	@Test
	public void aConfirmedSpendByAnotherTransactionSettlesTheSweep()
			throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		String sh = BtcKeys.scriptHashOfBytes(script(c.xonly));
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis()));
		backend.unspent.remove(sh);
		backend.addHistoryOnly(sh, spendOf(backend, c));
		w.scan();
		assertEquals(PendingTx.SETTLED, log.map.get("p1").state);
		assertEquals(0, w.scan().heldSat);
	}

	@Test
	public void lookupErrorsChangeNothing() throws Exception {
		for (int mode = 0; mode < 2; mode++) {
			FakeElectrum backend = new FakeElectrum();
			BroadcastDurabilityTest.MemLog log =
					new BroadcastDurabilityTest.MemLog();
			BtcWallet w = wallet(backend, log);
			SilentPaymentScanner.Found c = coin(backend, randomBytes(),
					randomBytes());
			String sh = BtcKeys.scriptHashOfBytes(script(c.xonly));
			log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT, 0L));
			if (mode == 0) {
				backend.failUnspent.add(sh);
			} else {
				backend.failHistory.add(sh);
			}
			for (int i = 0; i < 5; i++) {
				w.scan();
			}
			assertEquals("mode " + mode, PendingTx.POSSIBLY_SENT,
					log.map.get("p1").state);
			assertEquals("only the first sight is written", 2,
					log.stateHistory.size());
			assertEquals(0, log.map.get("p1").misses);
			assertEquals(100_000, w.scan().heldSat);
		}
	}

	@Test
	public void inputsThatReappearAreHeldAgain() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.SETTLED, System.currentTimeMillis()));
		assertEquals("the coin looks free before the scan",
				Collections.singletonList(c.txid + ":" + c.vout),
				w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0).outpoints);
		w.scan();
		assertTrue(log.map.get("p1").holdsCoins());
		IOException held = assertThrows(IOException.class,
				() -> w.planSweepSilentPayments(Collections.singletonList(c),
						DESTINATION, 5.0));
		assertEquals(BtcWallet.ERR_SP_NONE, held.getMessage());
		backend.txs.put(SWEEP_TX, "00");
		w.scan();
		assertEquals(PendingTx.SENT, log.map.get("p1").state);
	}

	@Test
	public void aSingleHostSweepFailsOnlyAfterADay() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				"primary.example", 50001, "walletA",
				(endpoint, socksPort, tag) -> backend, (url, tag) -> null);
		w.setPendingLog(log);
		long start = 5_000_000L;
		long[] now = {start};
		w.setClock(() -> now[0]);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT, start));
		w.scan();
		for (int i = 0; i < 23; i++) {
			now[0] += 60 * MINUTE;
			w.scan();
		}
		assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
		now[0] = start + 24 * 60 * MINUTE + MINUTE;
		w.scan();
		assertEquals(PendingTx.FAILED, log.map.get("p1").state);
		assertEquals(0, w.scan().heldSat);
	}

	@Test
	public void aDustDepositToTheScriptDoesNotSettleASweep() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		byte[] spk = script(c.xonly);
		String sh = BtcKeys.scriptHashOfBytes(spk);
		log.put(sweepRecord(c, PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis()));
		org.bitcoinj.core.Transaction dust =
				new org.bitcoinj.core.Transaction(BtcKeys.PARAMS);
		dust.addInput(org.bitcoinj.core.Sha256Hash.wrap("12".repeat(32)), 0,
				new org.bitcoinj.script.ScriptBuilder().build());
		dust.addOutput(org.bitcoinj.core.Coin.valueOf(546),
				new org.bitcoinj.script.Script(spk));
		String dustId = dust.getTxId().toString();
		backend.txs.put(dustId, org.bitcoinj.core.Utils.HEX.encode(
				dust.bitcoinSerialize()));
		backend.unspent.remove(sh);
		backend.addHistoryOnly(sh, dustId);
		for (int i = 0; i < 3; i++) {
			w.scan();
		}
		assertTrue(!log.stateHistory.contains(PendingTx.SETTLED));
		assertTrue(log.map.get("p1").holdsCoins());
		org.bitcoinj.core.Transaction spend =
				new org.bitcoinj.core.Transaction(BtcKeys.PARAMS);
		spend.addInput(org.bitcoinj.core.Sha256Hash.wrap(c.txid), c.vout,
				new org.bitcoinj.script.ScriptBuilder().build());
		spend.addOutput(org.bitcoinj.core.Coin.valueOf(90_000),
				new org.bitcoinj.script.Script(spk));
		String spendId = spend.getTxId().toString();
		backend.txs.put(spendId, org.bitcoinj.core.Utils.HEX.encode(
				spend.bitcoinSerialize()));
		backend.addHistoryOnly(sh, spendId);
		w.scan();
		assertEquals("a confirmed spend of the input settles it",
				PendingTx.SETTLED, log.map.get("p1").state);
		assertEquals(backend.tip - 3, log.map.get("p1").spendHeight);
	}

	@Test
	public void aDeeplyConfirmedSweepIsNoLongerChecked() throws Exception {
		FakeElectrum backend = new FakeElectrum();
		BroadcastDurabilityTest.MemLog log = new BroadcastDurabilityTest.MemLog();
		BtcWallet w = wallet(backend, log);
		SilentPaymentScanner.Found c = coin(backend, randomBytes(), randomBytes());
		String sh = BtcKeys.scriptHashOfBytes(script(c.xonly));
		log.put(new PendingTx("p1", SWEEP_TX, "00",
				Collections.singletonList(c.txid + ":" + c.vout),
				PendingTx.SETTLED, System.currentTimeMillis(), -c.valueSat, true,
				Collections.singletonList(sh), 0, 0L, backend.tip - 10, false));
		w.scan();
		assertEquals("a deep settle is not checked again", PendingTx.SETTLED,
				log.map.get("p1").state);
		assertEquals(0, w.scan().heldSat);
		log.put(new PendingTx("p1", SWEEP_TX, "00",
				Collections.singletonList(c.txid + ":" + c.vout),
				PendingTx.SETTLED, System.currentTimeMillis(), -c.valueSat, true,
				Collections.singletonList(sh), 0, 0L, backend.tip - 2, false));
		w.scan();
		assertTrue("a shallow settle is checked again and re-held",
				log.map.get("p1").holdsCoins());
	}

	@Test
	public void unknownStatesHoldTheirCoins() {
		PendingTx odd = new PendingTx("p", "t", "00",
				Collections.singletonList("a:0"), "", 0L, -1L);
		assertTrue(odd.holdsCoins());
		assertTrue(odd.withState("later").holdsCoins());
		assertTrue(!odd.withState(PendingTx.FAILED).holdsCoins());
		assertTrue(!odd.withState(PendingTx.SETTLED).holdsCoins());
	}
}
