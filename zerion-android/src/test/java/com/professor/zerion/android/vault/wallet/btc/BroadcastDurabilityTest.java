package com.professor.zerion.android.vault.wallet.btc;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;
import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class BroadcastDurabilityTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String DEST =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	private static final String TX0 =
			"2222222222222222222222222222222222222222222222222222222222222222";

	static class MemLog implements PendingLog {
		final Map<String, PendingTx> map = new LinkedHashMap<>();
		final List<String> stateHistory = new ArrayList<>();

		@Override
		public List<PendingTx> all() {
			return new ArrayList<>(map.values());
		}

		@Override
		public void put(PendingTx tx) {
			map.put(tx.id, tx);
			stateHistory.add(tx.state);
		}

		PendingTx only() {
			return map.values().iterator().next();
		}
	}

	private static BtcWallet wallet(FakeElectrum e, PendingLog log) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("host:50001"),
				ElectrumEndpoint.parse("other.example:50001"), "walletA",
				new FakeElectrum.RecordingFactory(e), (url, tag) -> null);
		w.setPendingLog(log);
		return w;
	}

	private static final long MINUTE = 60_000L;

	private static long[] clock(BtcWallet w, long start) {
		long[] now = {start};
		w.setClock(() -> now[0]);
		return now;
	}

	private static final String TX1 =
			"3333333333333333333333333333333333333333333333333333333333333333";

	private static String outpoint0() {
		return TX0 + ":0";
	}

	@Test
	public void connectionFailureBeforeSendingIsFailedNotPossiblySent()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		final boolean[] refuse = {false};
		FakeElectrum.RecordingFactory scanFactory =
				new FakeElectrum.RecordingFactory(e);
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (refuse[0] && tag.endsWith("-b")) {
				throw new IOException("Tor is down");
			}
			return scanFactory.open(ep, port, tag);
		};
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host", 50001,
				"walletA", factory, (url, tag) -> null);
		w.setPendingLog(log);
		BtcWallet.SendPlan plan = w.planSend(DEST, 40000, 2.0, false, null,
				false);
		refuse[0] = true;
		try {
			w.signPlan(plan);
			fail();
		} catch (BroadcastUncertainException uncertain) {
			fail("an unopened connection is not an uncertain broadcast");
		} catch (IOException expected) {
		}
		assertEquals(PendingTx.FAILED, log.only().state);
		assertEquals("the record is saved before the connection opens",
				Arrays.asList(PendingTx.BROADCASTING, PendingTx.FAILED),
				log.stateHistory);
		assertFalse(log.stateHistory.contains(PendingTx.POSSIBLY_SENT));
		assertTrue(e.broadcasts.isEmpty());
		refuse[0] = false;
		BtcWallet.ScanResult r = w.scan();
		assertEquals("inputs stay spendable", 100000, r.balanceSat);
	}

	@Test
	public void agedSentInputsStayReservedWhileTheTransactionIsLive()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		String txid = "4".repeat(64);
		e.txs.put(txid, "01000000000000000000");
		long threeHoursAgo = System.currentTimeMillis() - 3L * 60 * 60 * 1000;
		log.put(new PendingTx("p1", txid, "00", java.util.Arrays.asList(
				outpoint0()), PendingTx.SENT, threeHoursAgo, -100000));
		BtcWallet w = wallet(e, log);
		assertEquals("live sent inputs stay reserved", 0,
				w.scan().balanceSat);
	}

	@Test
	public void agedSentInputsAreReleasedOnlyWhenProvablyAbsent()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		String txid = "5".repeat(64);
		long start = 10_000_000L;
		log.put(new PendingTx("p1", txid, "00", java.util.Arrays.asList(
				outpoint0()), PendingTx.SENT, start - 3 * 60 * MINUTE, -100000));
		BtcWallet w = wallet(e, log);
		long[] now = clock(w, start);
		assertEquals("first miss keeps the reservation", 0,
				w.scan().balanceSat);
		assertEquals("a quick rescan is not another miss", 0,
				w.scan().balanceSat);
		assertEquals(1, log.only().misses);
		now[0] += 11 * MINUTE;
		assertEquals(0, w.scan().balanceSat);
		now[0] += 11 * MINUTE;
		assertEquals("three misses inside half an hour are not enough", 0,
				w.scan().balanceSat);
		assertEquals(PendingTx.SENT, log.only().state);
		now[0] += 11 * MINUTE;
		w.scan();
		assertEquals("spaced misses and a not found elsewhere release",
				PendingTx.FAILED, log.only().state);
		assertEquals(100000, w.scan().balanceSat);
	}

	@Test
	public void successfulSendIsRecordedThenMarkedSent() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		wallet(e, log).send(DEST, 50000, 1.0, false);
		assertEquals(PendingTx.SENT, log.only().state);
		assertTrue(log.stateHistory.contains(PendingTx.BROADCASTING));
		assertTrue(log.stateHistory.contains(PendingTx.SENT));
		assertTrue(log.only().outpoints.contains(outpoint0()));
	}

	@Test
	public void lostAckIsRecordedAsPossiblySentNotFailed() {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.broadcastError = new IOException("connection closed");
		MemLog log = new MemLog();
		assertThrows(IOException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		assertTrue(log.only().outpoints.contains(outpoint0()));
	}

	@Test
	public void reservedInputIsExcludedSoRetryCannotDoubleSpend()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.broadcastError = new IOException("connection closed");
		MemLog log = new MemLog();
		assertThrows(IOException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));

		e.broadcastError = null;
		BtcWallet.ScanResult r = wallet(e, log).scan();
		assertEquals(0L, r.balanceSat);
		assertTrue(r.utxos.isEmpty());
		assertThrows(IOException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
	}

	@Test
	public void reconcileMarksSentWhenTxIsOnChain() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.txs.put("theTxid", "00");
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "theTxid", "", Arrays.asList(outpoint0()),
				PendingTx.POSSIBLY_SENT, System.currentTimeMillis(), -50000L));
		wallet(e, log).scan();
		assertEquals(PendingTx.SENT, log.map.get("p1").state);
	}

	@Test
	public void aDefiniteBroadcastRejectionIsFailedAtOnce()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		e.addUtxo(sh, TX0, 0, 100000);
		e.rejectBroadcast = true;
		MemLog log = new MemLog();
		BtcWallet.PaymentRefusedException refused = assertThrows(
				BtcWallet.PaymentRefusedException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
		assertTrue(refused.feeTooLow);
		assertEquals(1, e.broadcasts.size());
		assertEquals(PendingTx.FAILED, log.only().state);
		assertFalse(log.stateHistory.contains(PendingTx.POSSIBLY_SENT));
		e.rejectBroadcast = false;
		assertEquals("the coins are free again", 100000,
				wallet(e, log).scan().balanceSat);
	}

	@Test
	public void onlyDefiniteRejectionReasonsAreFailedAtOnce() {
		String[] fee = {"min relay fee not met, 110 < 141",
				"mempool min fee not met, 166 < 4000"};
		String[] rejected = {"dust", "tx-size", "scriptsig-size",
				"scriptsig-not-pushonly", "scriptpubkey",
				"non-mandatory-script-verify-flag (Signature must be zero)",
				"mandatory-script-verify-flag-failed (Script failed)",
				"bad-txns-in-belowout", "bad-txns-vout-negative",
				"absurdly-high-fee", "max-fee-exceeded",
				"Fee exceeds maximum configured by user"};
		for (String[] group : new String[][]{fee, rejected}) {
			for (String reason : group) {
				FakeElectrum e = new FakeElectrum();
				e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
				e.rejectBroadcast = true;
				e.rejectReason = reason;
				MemLog log = new MemLog();
				BtcWallet.PaymentRefusedException refused = assertThrows(reason,
						BtcWallet.PaymentRefusedException.class,
						() -> wallet(e, log).send(DEST, 50000, 1.0, false));
				assertEquals(reason, group == fee, refused.feeTooLow);
				assertEquals(reason, PendingTx.FAILED, log.only().state);
				for (Throwable t = refused; t != null; t = t.getCause()) {
					String m = t.getMessage();
					assertFalse(reason, m != null && m.contains(reason));
				}
			}
		}
	}

	@Test
	public void anUncertainRejectionStaysPossiblySent() throws IOException {
		for (String reason : Arrays.asList(
				"bad-txns-inputs-missingorspent",
				"missing-inputs",
				"insufficient fee, rejecting replacement 7f3a, not enough "
						+ "additional fees to relay; 0.00 < 0.0001",
				"replacement-adds-unconfirmed",
				"too many potential replacements",
				"txn-mempool-conflict",
				"too-long-mempool-chain, too many descendants",
				"daemon error: DaemonError({'code': -1, 'message': 'timeout'})",
				"Work queue depth exceeded",
				"something new and unexpected",
				"")) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			e.rejectBroadcast = true;
			e.rejectReason = reason;
			MemLog log = new MemLog();
			assertThrows(reason, BroadcastUncertainException.class,
					() -> wallet(e, log).send(DEST, 50000, 1.0, false));
			assertEquals(reason, PendingTx.POSSIBLY_SENT, log.only().state);
			assertEquals(reason, 0, wallet(e, log).scan().balanceSat);
		}
	}

	@Test
	public void aRejectionSayingItIsAlreadyKnownIsSent() throws IOException {
		for (String reason : Arrays.asList("txn-already-in-mempool",
				"txn-already-known", "txn-same-nonwitness-data-in-mempool",
				"Transaction already in block chain",
				"transaction outputs already in utxo set")) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			e.rejectBroadcast = true;
			e.rejectReason = reason;
			MemLog log = new MemLog();
			String txid = wallet(e, log).send(DEST, 50000, 1.0, false);
			assertEquals(reason, e.lastBroadcastTxid(), txid);
			assertEquals(reason, PendingTx.SENT, log.only().state);
			assertFalse(reason, log.stateHistory.contains(PendingTx.FAILED));
		}
	}

	@Test
	public void aTransportErrorDuringTheBroadcastStaysUncertain() {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.broadcastError = new java.net.SocketTimeoutException("no answer");
		MemLog log = new MemLog();
		assertThrows(BroadcastUncertainException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
	}

	@Test
	public void onlySettledOrFailedRecordsArePrunable() {
		long cutoff = 1_000L;
		PendingTx sent = new PendingTx("p", "t", "00", Arrays.asList(outpoint0()),
				PendingTx.SENT, 0L, -1L);
		assertFalse("live inputs keep the record", sent.prunableAt(cutoff));
		assertFalse(sent.withState(PendingTx.POSSIBLY_SENT).prunableAt(cutoff));
		assertTrue(sent.withState(PendingTx.SETTLED).prunableAt(cutoff));
		assertTrue(sent.withState(PendingTx.FAILED).prunableAt(cutoff));
		assertFalse("not before the cutoff", new PendingTx("p", "t", "00",
				Arrays.asList(outpoint0()), PendingTx.SETTLED, cutoff, -1L)
				.prunableAt(cutoff));
	}

	@Test
	public void reconcileMarksSettledWhenInputsNoLongerUnspent()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT,
				System.currentTimeMillis(), -50000L));
		wallet(e, log).scan();
		assertEquals(PendingTx.SETTLED, log.map.get("p1").state);
	}

	@Test
	public void reconcileReleasesAfterGraceAndRepeatedDefinitiveMisses()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -50000L));
		BtcWallet w = wallet(e, log);
		long[] now = clock(w, 100 * MINUTE);
		w.scan();
		assertEquals("a creation time far in the past is not the first sight",
				100 * MINUTE, log.map.get("p1").firstSeenAt);
		for (int i = 0; i < 2; i++) {
			now[0] += 11 * MINUTE;
			w.scan();
			assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
		}
		assertEquals(3, log.map.get("p1").misses);
		now[0] += 11 * MINUTE;
		w.scan();
		assertEquals(PendingTx.FAILED, log.map.get("p1").state);
		assertEquals(100000L, w.scan().balanceSat);
	}

	@Test
	public void txidMismatchIsUncertainAndKeepsInputsReserved()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.returnWrongTxid = true;
		MemLog log = new MemLog();
		assertThrows(BroadcastUncertainException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
	}

	@Test
	public void reconcileNeverFailsOnTransportErrors() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.transportErrorOnGetTransaction = true;
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -50000L));
		BtcWallet w = wallet(e, log);
		for (int i = 0; i < 5; i++) {
			w.scan();
		}
		assertEquals(PendingTx.POSSIBLY_SENT, log.map.get("p1").state);
	}

	@Test
	public void aRecordThatCannotBeSavedMeansNothingIsBroadcast() {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog() {
			@Override
			public void put(PendingTx tx) {
				if (PendingTx.BROADCASTING.equals(tx.state)) {
					throw new RuntimeException("disk full");
				}
				super.put(tx);
			}
		};
		IOException thrown = assertThrows(IOException.class,
				() -> wallet(e, log).send(DEST, 50000, 1.0, false));
		assertFalse(thrown instanceof BroadcastUncertainException);
		assertEquals(BtcWallet.ERR_NOT_RECORDED, thrown.getMessage());
		assertTrue("nothing reached a server", e.broadcasts.isEmpty());
		assertEquals("the failed write is marked failed", PendingTx.FAILED,
				log.only().state);
	}

	@Test
	public void aLockAfterTheRecordMeansNothingIsBroadcast() {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		BtcWallet[] ref = {null};
		MemLog log = new MemLog() {
			@Override
			public void put(PendingTx tx) {
				super.put(tx);
				if (PendingTx.BROADCASTING.equals(tx.state)) ref[0].close();
			}
		};
		ref[0] = wallet(e, log);
		IOException thrown = assertThrows(IOException.class,
				() -> ref[0].send(DEST, 50000, 1.0, false));
		assertFalse(thrown instanceof BroadcastUncertainException);
		assertTrue("nothing reached a server", e.broadcasts.isEmpty());
		assertEquals(PendingTx.FAILED, log.only().state);
	}

	@Test
	public void aBroadcastingRecordHoldsTheCoinsAfterARelock()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog() {
			@Override
			public void put(PendingTx tx) {
				if (!PendingTx.BROADCASTING.equals(tx.state)) {
					throw new RuntimeException("disk full");
				}
				super.put(tx);
			}
		};
		BtcWallet first = wallet(e, log);
		first.send(DEST, 50000, 1.0, false);
		assertEquals(1, e.broadcasts.size());
		assertEquals(PendingTx.BROADCASTING, log.only().state);
		first.close();
		assertEquals("the coins stay held after a relock", 0,
				wallet(e, log).scan().balanceSat);
	}

	@Test
	public void aStaleScanNeverMakesAPendingInputSpendable()
			throws IOException {
		for (String state : Arrays.asList(PendingTx.BROADCASTING,
				PendingTx.POSSIBLY_SENT, PendingTx.SENT)) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			MemLog log = new MemLog();
			BtcWallet w = wallet(e, log);
			BtcWallet.ScanResult stale = w.scan();
			assertEquals(100000, stale.balanceSat);
			log.put(new PendingTx("p1", "6".repeat(64), "00",
					Arrays.asList(outpoint0()), state,
					System.currentTimeMillis(), -100000));
			IOException amount = assertThrows(IOException.class,
					() -> w.planSend(stale, DEST, 40000, 2.0, false, null,
							false));
			assertEquals(state, BtcWallet.ERR_INSUFFICIENT, amount.getMessage());
			IOException max = assertThrows(IOException.class,
					() -> w.planSend(stale, DEST, 0, 2.0, true, null, false));
			assertEquals(state, BtcWallet.ERR_NO_COINS, max.getMessage());
			IOException manual = assertThrows(IOException.class,
					() -> w.planSend(stale, DEST, 40000, 2.0, false,
							java.util.Collections.singleton(outpoint0()),
							false));
			assertEquals(state, BtcWallet.ERR_COIN_GONE, manual.getMessage());
			assertTrue(e.broadcasts.isEmpty());
		}
	}

	@Test
	public void aSettledOrFailedRecordNoLongerHoldsItsCoins()
			throws IOException {
		for (String state : Arrays.asList(PendingTx.SETTLED,
				PendingTx.FAILED)) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			MemLog log = new MemLog();
			BtcWallet w = wallet(e, log);
			BtcWallet.ScanResult scan = w.scan();
			log.put(new PendingTx("p1", "6".repeat(64), "00",
					Arrays.asList(outpoint0()), state,
					System.currentTimeMillis(), -100000));
			assertEquals(state, Arrays.asList(outpoint0()),
					w.planSend(scan, DEST, 40000, 2.0, false, null, false)
							.outpoints);
		}
	}

	@Test
	public void aSecondReviewIsRefusedAtSignWhileTheFirstOpensItsConnection()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		BtcWallet[] ref = {null};
		BtcWallet.SendPlan[] second = {null};
		IOException[] refusedAtSign = {null};
		IOException[] refusedAtPlan = {null};
		boolean[] first = {true};
		FakeElectrum.RecordingFactory plain = new FakeElectrum.RecordingFactory(e);
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (tag.endsWith("-b") && first[0]) {
				first[0] = false;
				try {
					ref[0].signPlan(second[0]);
				} catch (IOException refused) {
					refusedAtSign[0] = refused;
				}
				try {
					ref[0].planSend(DEST, 30000, 2.0, false, null, false);
				} catch (IOException refused) {
					refusedAtPlan[0] = refused;
				}
			}
			return plain.open(ep, port, tag);
		};
		ref[0] = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host", 50001,
				"walletA", factory, (url, tag) -> null);
		ref[0].setPendingLog(log);
		BtcWallet.SendPlan a = ref[0].planSend(DEST, 40000, 2.0, false, null,
				false);
		second[0] = ref[0].planSend(DEST, 30000, 2.0, false, null, false);
		assertEquals(a.outpoints, second[0].outpoints);
		ref[0].signPlan(a);
		assertNotNull(refusedAtSign[0]);
		assertFalse(refusedAtSign[0] instanceof BroadcastUncertainException);
		assertEquals(BtcWallet.ERR_PLAN_CHANGED, refusedAtSign[0].getMessage());
		assertNotNull(refusedAtPlan[0]);
		assertEquals(BtcWallet.ERR_INSUFFICIENT, refusedAtPlan[0].getMessage());
		assertEquals("only the first payment reached a server", 1,
				e.broadcasts.size());
		assertEquals(1, log.map.size());
		assertEquals(PendingTx.SENT, log.only().state);
	}

	@Test
	public void theRecordIsSavedAndTheCacheDroppedBeforeTheConnectionOpens()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		BtcWallet[] ref = {null};
		List<String> seenAtOpen = new ArrayList<>();
		boolean[] cachedAtOpen = {true};
		FakeElectrum.RecordingFactory plain = new FakeElectrum.RecordingFactory(e);
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (tag.endsWith("-b")) {
				for (PendingTx p : log.all()) seenAtOpen.add(p.state);
				cachedAtOpen[0] = ref[0].cachedScan() != null;
			}
			return plain.open(ep, port, tag);
		};
		ref[0] = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host", 50001,
				"walletA", factory, (url, tag) -> null);
		ref[0].setPendingLog(log);
		ref[0].scan();
		assertNotNull(ref[0].cachedScan());
		ref[0].signPlan(ref[0].planSend(ref[0].cachedScan(), DEST, 40000, 2.0,
				false, null, false));
		assertEquals(Arrays.asList(PendingTx.BROADCASTING), seenAtOpen);
		assertFalse(cachedAtOpen[0]);
	}

	@Test
	public void newEndpointsDropAScanAlreadyRunning() throws Exception {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		BtcWallet[] ref = {null};
		boolean[] once = {true};
		MemLog log = new MemLog() {
			@Override
			public List<PendingTx> all() {
				if (once[0] && ref[0] != null) {
					once[0] = false;
					ElectrumEndpoint ep = ElectrumEndpoint.parse("host:50001");
					ref[0].updateEndpoints(ep, ep, new ArrayList<>(),
							new ArrayList<>());
				}
				return super.all();
			}
		};
		ref[0] = wallet(e, log);
		ref[0].scan();
		assertNull(ref[0].cachedScan());
		ref[0].scan();
		assertNotNull(ref[0].cachedScan());
		ref[0].close();
		assertNull(ref[0].cachedScan());
	}

	@Test
	public void aClosedWalletScanSaysTheWalletClosed() {
		FakeElectrum e = new FakeElectrum();
		BtcWallet w = wallet(e, new MemLog());
		w.close();
		IOException thrown = assertThrows(IOException.class, w::scan);
		assertEquals(BtcWallet.ERR_WALLET_CLOSED, thrown.getMessage());
	}

	private static BtcWallet singleHost(FakeElectrum e, MemLog log,
			ElectrumRpc.Factory factory, String broadcast) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("host:50001"),
				ElectrumEndpoint.parse(broadcast), "walletA", factory,
				(url, tag) -> null);
		w.setPendingLog(log);
		return w;
	}

	@Test
	public void aSingleHostWalletFailsOnlyAfterADayOfNotFound()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		long start = 1_000_000_000L;
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, start,
				-50000L));
		BtcWallet w = singleHost(e, log, new FakeElectrum.RecordingFactory(e),
				"host:50002");
		long[] now = clock(w, start);
		w.scan();
		for (int i = 0; i < 20; i++) {
			now[0] += 60 * MINUTE;
			assertEquals("held at hour " + (i + 1), 0, w.scan().balanceSat);
		}
		assertTrue(log.only().misses >= 3);
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		now[0] = start + 24 * 60 * MINUTE - 1;
		w.scan();
		assertEquals("not before a full day", PendingTx.POSSIBLY_SENT,
				log.only().state);
		now[0] = start + 24 * 60 * MINUTE + 11 * MINUTE;
		w.scan();
		assertEquals(PendingTx.FAILED, log.only().state);
		assertEquals(100000, w.scan().balanceSat);
	}

	@Test
	public void aSingleHostNeedsADayOfSpacedMissesWhateverTheCreationTime()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 1L, -1L));
		BtcWallet w = singleHost(e, log, new FakeElectrum.RecordingFactory(e),
				"host:50001");
		long first = 30L * 24 * 60 * MINUTE;
		long[] now = clock(w, first);
		for (int i = 0; i < 5; i++) w.scan();
		assertEquals(1, log.only().misses);
		for (int i = 0; i < 4; i++) {
			now[0] += 11 * MINUTE;
			w.scan();
		}
		assertEquals(5, log.only().misses);
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		now[0] = first + 24 * 60 * MINUTE - 1;
		w.scan();
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		now[0] = first + 24 * 60 * MINUTE + 11 * MINUTE;
		w.scan();
		assertEquals(PendingTx.FAILED, log.only().state);
	}

	@Test
	public void aClockSetBackStartsTheWaitAgain() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L));
		BtcWallet w = wallet(e, log);
		long start = 500L * 60 * MINUTE;
		long[] now = clock(w, start);
		for (int i = 0; i < 3; i++) {
			w.scan();
			now[0] += 11 * MINUTE;
		}
		assertEquals(3, log.only().misses);
		now[0] = start - 300 * MINUTE;
		w.scan();
		assertEquals("the baseline moves with the clock", 1, log.only().misses);
		assertEquals(now[0], log.only().firstSeenAt);
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		for (int i = 0; i < 2; i++) {
			now[0] += 11 * MINUTE;
			w.scan();
			assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		}
		assertEquals("misses keep counting after the jump", 3,
				log.only().misses);
		now[0] += 11 * MINUTE;
		w.scan();
		assertEquals(PendingTx.FAILED, log.only().state);
	}

	@Test
	public void aRecordFromTheFutureIsSeenAgainFromNow() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		long future = 900L * 60 * MINUTE;
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L,
				false, new ArrayList<>(), 5, future, 0, false, 1L, future - 1));
		BtcWallet w = singleHost(e, log, new FakeElectrum.RecordingFactory(e),
				"host:50001");
		long[] now = clock(w, 100 * MINUTE);
		w.scan();
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		assertEquals(1, log.only().misses);
		assertEquals(100 * MINUTE, log.only().firstSeenAt);
	}

	@Test
	public void theOtherHostIsAskedAtMostOnceInTenMinutes() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L));
		FakeElectrum other = new FakeElectrum();
		other.refuseLookups = true;
		int[] asked = {0};
		FakeElectrum.RecordingFactory plain = new FakeElectrum.RecordingFactory(e);
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (ep.host.equals("other.example")) {
				asked[0]++;
				return other;
			}
			return plain.open(ep, port, tag);
		};
		BtcWallet w = singleHost(e, log, factory, "other.example:50001");
		long[] now = clock(w, 1000 * MINUTE);
		w.scan();
		for (int i = 0; i < 3; i++) {
			now[0] += 11 * MINUTE;
			w.scan();
		}
		assertEquals(1, asked[0]);
		for (int i = 0; i < 9; i++) {
			now[0] += MINUTE;
			w.scan();
		}
		assertEquals("no new ask inside ten minutes", 1, asked[0]);
		now[0] += 2 * MINUTE;
		w.scan();
		assertEquals(2, asked[0]);
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
	}

	@Test
	public void aRecordChangedDuringTheOtherHostCheckIsNotOverwritten()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L));
		FakeElectrum.RecordingFactory plain = new FakeElectrum.RecordingFactory(e);
		boolean[] change = {false};
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (ep.host.equals("other.example") && change[0]) {
				log.put(log.only().withoutMisses().withState(PendingTx.SENT));
			}
			return plain.open(ep, port, tag);
		};
		BtcWallet w = singleHost(e, log, factory, "other.example:50001");
		long[] now = clock(w, 1000 * MINUTE);
		for (int i = 0; i < 3; i++) {
			w.scan();
			now[0] += 11 * MINUTE;
		}
		change[0] = true;
		w.scan();
		assertEquals("the newer state wins", PendingTx.SENT, log.only().state);
		assertFalse(log.stateHistory.contains(PendingTx.FAILED));
	}

	private static final String FULCRUM_MISSING =
			"{\"code\":2,\"message\":\"daemon error: DaemonError({'code': -5, "
					+ "'message': 'No such mempool or blockchain transaction. Use "
					+ "gettransaction for wallet transactions.'})\"}";

	private static final String ROMANZ_MISSING =
			"{\"code\":2,\"message\":\"No such mempool or blockchain "
					+ "transaction. Use gettransaction for wallet transactions.\"}";

	@Test
	public void theDefaultTorSetupResolvesWithEachServersOwnNotFound()
			throws IOException {
		for (String onionForm : Arrays.asList(FULCRUM_MISSING, ROMANZ_MISSING)) {
			for (String electrs : Arrays.asList("\"missing transaction\"",
					"{\"code\":-32603,\"message\":\"missing transaction\"}")) {
				String label = onionForm + " " + electrs;
				FakeElectrum onion = new FakeElectrum();
				onion.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
				onion.missingAnswer = onionForm;
				FakeElectrum blockstream = new FakeElectrum();
				blockstream.missingAnswer = electrs;
				ElectrumEndpoint onionEp =
						ElectrumEndpoint.parse(BtcNodeRouting.DEFAULT_ONION_NODE);
				ElectrumEndpoint clearEp =
						ElectrumEndpoint.parse(BtcNodeRouting.DEFAULT_NODE);
				ElectrumRpc.Factory factory = (ep, port, tag) ->
						ep.host.equals(onionEp.host) ? onion : blockstream;
				MemLog log = new MemLog();
				log.put(new PendingTx("p1", "9".repeat(64), "",
						Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L,
						-1L));
				BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
						onionEp, onionEp, "walletA", factory, (url, tag) -> null);
				w.setFallbacks(Arrays.asList(clearEp), Arrays.asList(clearEp));
				w.setPendingLog(log);
				long[] now = clock(w, 1000 * MINUTE);
				for (int i = 0; i < 3; i++) {
					w.scan();
					assertEquals(label, i + 1, log.only().misses);
					now[0] += 11 * MINUTE;
				}
				w.scan();
				assertEquals(label, PendingTx.FAILED, log.only().state);
				assertEquals(label, 100000, w.scan().balanceSat);
			}
		}
	}

	@Test
	public void theDirectSetupCountsBlockstreamMissesAndResolvesAfterADay()
			throws IOException {
		FakeElectrum blockstream = new FakeElectrum();
		blockstream.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		blockstream.missingAnswer = "\"missing transaction\"";
		ElectrumEndpoint direct =
				ElectrumEndpoint.parse(BtcNodeRouting.DEFAULT_NODE).asDirect();
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "9".repeat(64), "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L));
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, direct,
				direct, "walletA", (ep, port, tag) -> blockstream,
				(url, tag) -> null);
		w.setPendingLog(log);
		long start = 1000 * MINUTE;
		long[] now = clock(w, start);
		w.scan();
		assertEquals(1, log.only().misses);
		for (int i = 0; i < 24; i++) {
			now[0] += 60 * MINUTE;
			w.scan();
		}
		assertEquals(PendingTx.FAILED, log.only().state);
		assertEquals(100000, w.scan().balanceSat);
	}

	@Test
	public void anUnclearNotFoundAnswerNeverCounts() throws IOException {
		for (String answer : Arrays.asList(
				"\"missing transaction: daemon unavailable\"",
				"{\"code\":-32603,\"message\":\"daemon unavailable\"}",
				"{\"code\":2,\"message\":\"daemon error: No such mempool or "
						+ "blockchain transaction\"}",
				"{\"code\":1,\"message\":\"missing transaction\"}")) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			e.missingAnswer = answer;
			MemLog log = new MemLog();
			log.put(new PendingTx("p1", "9".repeat(64), "",
					Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L,
					-1L));
			BtcWallet w = singleHost(e, log, new FakeElectrum.RecordingFactory(e),
					"host:50001");
			long[] now = clock(w, 1000 * MINUTE);
			for (int i = 0; i < 30; i++) {
				w.scan();
				now[0] += 60 * MINUTE;
			}
			assertEquals(answer, 0, log.only().misses);
			assertEquals(answer, PendingTx.POSSIBLY_SENT, log.only().state);
		}
	}

	@Test
	public void anUnreachableOtherHostKeepsHolding() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog();
		log.put(new PendingTx("p1", "unknownTxid", "",
				Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L, -1L));
		FakeElectrum.RecordingFactory plain = new FakeElectrum.RecordingFactory(e);
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (ep.host.equals("other.example")) {
				throw new IOException("unreachable");
			}
			return plain.open(ep, port, tag);
		};
		BtcWallet w = singleHost(e, log, factory, "other.example:50001");
		long[] now = clock(w, 0L);
		for (int i = 0; i < 12; i++) {
			now[0] += 6 * 60 * MINUTE;
			assertEquals(0, w.scan().balanceSat);
		}
		assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
	}

	@Test
	public void refusedLookupsAndHandshakesNeverCountAsNotFound()
			throws IOException {
		for (int mode = 0; mode < 2; mode++) {
			FakeElectrum e = new FakeElectrum();
			e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			MemLog log = new MemLog();
			log.put(new PendingTx("p1", "unknownTxid", "",
					Arrays.asList(outpoint0()), PendingTx.POSSIBLY_SENT, 0L,
					-1L));
			FakeElectrum.RecordingFactory plain =
					new FakeElectrum.RecordingFactory(e);
			FakeElectrum other = new FakeElectrum();
			other.refuseLookups = true;
			int m = mode;
			ElectrumRpc.Factory factory = (ep, port, tag) -> {
				if (ep.host.equals("other.example")) {
					if (m == 0) {
						throw new ElectrumClient.ServerRejectedException(
								"refused", -5L,
								"No such mempool or blockchain transaction");
					}
					return other;
				}
				return plain.open(ep, port, tag);
			};
			BtcWallet w = singleHost(e, log, factory, "other.example:50001");
			long[] now = clock(w, 0L);
			for (int i = 0; i < 12; i++) {
				now[0] += 6 * 60 * MINUTE;
				w.scan();
			}
			assertEquals("mode " + m, PendingTx.POSSIBLY_SENT,
					log.only().state);
			e.refuseLookups = true;
			int misses = log.only().misses;
			for (int i = 0; i < 6; i++) {
				now[0] += 6 * 60 * MINUTE;
				w.scan();
			}
			assertEquals("a refused lookup is no miss", misses,
					log.only().misses);
			assertEquals(PendingTx.POSSIBLY_SENT, log.only().state);
		}
	}

	@Test
	public void aSecondSignerWaitsForTheFirstRecordThenIsRefused()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		java.util.concurrent.CountDownLatch saving =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch release =
				new java.util.concurrent.CountDownLatch(1);
		boolean[] first = {true};
		MemLog log = new MemLog() {
			@Override
			public void put(PendingTx tx) {
				if (first[0] && PendingTx.BROADCASTING.equals(tx.state)) {
					first[0] = false;
					saving.countDown();
					try {
						release.await(30, java.util.concurrent.TimeUnit.SECONDS);
					} catch (InterruptedException interrupted) {
						Thread.currentThread().interrupt();
					}
				}
				super.put(tx);
			}
		};
		BtcWallet w = wallet(e, log);
		BtcWallet.SendPlan a = w.planSend(DEST, 40000, 2.0, false, null, false);
		BtcWallet.SendPlan b = w.planSend(DEST, 30000, 2.0, false, null, false);
		Throwable[] errors = new Throwable[2];
		String[] sent = {null};
		Thread one = new Thread(() -> {
			try {
				sent[0] = w.signPlan(a);
			} catch (Throwable t) {
				errors[0] = t;
			}
		});
		Thread two = new Thread(() -> {
			try {
				w.signPlan(b);
			} catch (Throwable t) {
				errors[1] = t;
			}
		});
		one.start();
		assertTrue(saving.await(30, java.util.concurrent.TimeUnit.SECONDS));
		two.start();
		long deadline = System.currentTimeMillis() + 30_000;
		while (two.isAlive() && !(two.getState() == Thread.State.BLOCKED
				&& waitsInBroadcastTracked(two))
				&& System.currentTimeMillis() < deadline) {
			Thread.sleep(5);
		}
		assertEquals(Thread.State.BLOCKED, two.getState());
		assertTrue("the second signer waits on the record lock",
				waitsInBroadcastTracked(two));
		boolean firstHoldsIt = false;
		for (StackTraceElement f : one.getStackTrace()) {
			if (f.getMethodName().equals("broadcastTracked")) firstHoldsIt = true;
		}
		assertTrue("the first signer is saving inside the record lock",
				firstHoldsIt);
		assertNull(errors[1]);
		release.countDown();
		one.join(30_000);
		two.join(30_000);
		assertNull(errors[0]);
		assertNotNull(sent[0]);
		assertTrue(errors[1] instanceof IOException);
		assertFalse(errors[1] instanceof BroadcastUncertainException);
		assertEquals(BtcWallet.ERR_PLAN_CHANGED, errors[1].getMessage());
		assertEquals(1, e.broadcasts.size());
		assertEquals(1, log.map.size());
	}

	private static final String TX2 =
			"4444444444444444444444444444444444444444444444444444444444444444";

	private static String spending(String txid, int vout) {
		org.bitcoinj.core.Transaction t =
				new org.bitcoinj.core.Transaction(BtcKeys.PARAMS);
		t.addInput(org.bitcoinj.core.Sha256Hash.wrap(txid), vout,
				new org.bitcoinj.script.ScriptBuilder().build());
		t.addOutput(org.bitcoinj.core.Coin.valueOf(1000),
				new org.bitcoinj.script.Script(new byte[]{0x6a}));
		return org.bitcoinj.core.Utils.HEX.encode(t.bitcoinSerialize());
	}

	@Test
	public void stoppingTheWaitReleasesOnlyAnOldPaymentWithUnspentInputs()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 1), TX1, 0, 70000);
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 2), TX2, 0, 50000);
		e.addMempoolTx(spending(TX2, 0));
		e.transportErrorOnGetTransaction = true;
		MemLog log = new MemLog();
		BtcWallet w = wallet(e, log);
		long start = 50_000_000L;
		long[] now = clock(w, start);
		BtcWallet.ScanResult free = w.scan();
		String txid = "6".repeat(64);
		String partly = "7".repeat(64);
		log.put(new PendingTx("p1", txid, "00", Arrays.asList(outpoint0()),
				PendingTx.POSSIBLY_SENT, start, -100000).withHost("host"));
		log.put(new PendingTx("p2", partly, "00", Arrays.asList(TX1 + ":0",
				TX2 + ":0"), PendingTx.SENT, start, -5).withHost("host"));
		w.scan();
		now[0] = start + 30 * MINUTE;
		w.scan();
		IOException young = assertThrows(IOException.class,
				() -> w.stopWaiting(txid));
		assertEquals(BtcWallet.ERR_CANNOT_STOP_WAITING, young.getMessage());
		IOException held = assertThrows(IOException.class,
				() -> w.planSend(free, DEST, 40000, 2.0, false, null, false));
		assertEquals(BtcWallet.ERR_INSUFFICIENT, held.getMessage());
		now[0] = start + 61 * MINUTE;
		w.scan();
		assertEquals("one input is spent in the mempool, so it stays sent",
				PendingTx.SENT, log.map.get("p2").state);
		for (BtcWallet.TxSummary t : w.pendingSummaries()) {
			assertEquals(t.txid, t.txid.equals(txid),
					t.canStopWaiting(now[0]));
		}
		IOException spent = assertThrows(IOException.class,
				() -> w.stopWaiting(partly));
		assertEquals(BtcWallet.ERR_CANNOT_STOP_WAITING, spent.getMessage());
		assertThrows(IOException.class, () -> w.stopWaiting("9".repeat(64)));
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(txid));
		assertEquals(PendingTx.FAILED, log.map.get("p1").state);
		assertTrue(log.map.get("p1").abandoned);
		assertEquals(PendingTx.SENT, log.map.get("p2").state);
		assertFalse(log.map.get("p2").abandoned);
		assertEquals(Arrays.asList(outpoint0()),
				w.planSend(free, DEST, 40000, 2.0, false,
						java.util.Collections.singleton(outpoint0()), false)
						.outpoints);
		BtcWallet.TxSummary shown = null;
		for (BtcWallet.TxSummary t : w.pendingSummaries()) {
			if (t.txid.equals(txid)) shown = t;
		}
		assertNotNull(shown);
		assertEquals(BtcWallet.STATE_FAILED, shown.state);
		assertFalse(shown.canStopWaiting(Long.MAX_VALUE));
	}

	@Test
	public void aSentPaymentWithUnspentInputsCanBeReleased() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.transportErrorOnGetTransaction = true;
		MemLog log = new MemLog();
		String txid = "6".repeat(64);
		log.put(new PendingTx("p1", txid, "00", Arrays.asList(outpoint0()),
				PendingTx.SENT, 1L, -100000).withHost("host"));
		BtcWallet w = wallet(e, log);
		long start = 50_000_000L;
		long[] now = clock(w, start);
		assertEquals(0, w.scan().balanceSat);
		now[0] = start + 61 * MINUTE;
		IOException noProof = assertThrows(IOException.class,
				() -> w.stopWaiting(txid));
		assertEquals("the proof is older than ten minutes",
				BtcWallet.ERR_CANNOT_STOP_WAITING, noProof.getMessage());
		w.scan();
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(txid));
		assertEquals(PendingTx.FAILED, log.only().state);
		assertTrue(log.only().abandoned);
		assertEquals(100000, w.scan().balanceSat);
	}

	@Test
	public void aPaymentTheNetworkHasIsReportedInsteadOfRefused()
			throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.mempool = true;
		MemLog log = new MemLog();
		BtcWallet w = wallet(e, log);
		String txid = w.send(DEST, 50000, 1.0, false);
		assertEquals("other.example:50001", log.only().broadcastHost);
		w.scan();
		assertEquals(PendingTx.SETTLED, log.only().state);
		assertEquals(BtcWallet.STOP_RESOLVED, w.stopWaiting(txid));
		assertFalse(log.only().abandoned);
		String failed = "5".repeat(64);
		log.put(new PendingTx("p2", failed, "00", Arrays.asList(TX1 + ":0"),
				PendingTx.FAILED, 1L, -5));
		assertEquals(BtcWallet.STOP_ALREADY_FREE, w.stopWaiting(failed));
	}

	@Test
	public void onlyTheServerThatTookThePaymentCanProveItIsGone()
			throws IOException {
		FakeElectrum a = new FakeElectrum();
		a.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		a.mempool = true;
		FakeElectrum b = new FakeElectrum();
		b.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		boolean[] aUp = {true};
		ElectrumEndpoint aEp = ElectrumEndpoint.parse("a.example:50001");
		ElectrumEndpoint bEp = ElectrumEndpoint.parse("b.example:50001");
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (ep.host.equals("a.example")) {
				if (!aUp[0]) throw new IOException("unreachable");
				return a;
			}
			return b;
		};
		MemLog log = new MemLog();
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, aEp, aEp,
				"walletA", factory, (url, tag) -> null);
		w.setFallbacks(Arrays.asList(bEp), Arrays.asList(bEp));
		w.setPendingLog(log);
		long start = 50_000_000L;
		long[] now = clock(w, start);
		String txid = w.send(DEST, 50000, 1.0, false);
		assertEquals("a.example:50001", log.only().broadcastHost);
		assertEquals(PendingTx.SENT, log.only().state);
		aUp[0] = false;
		for (int i = 0; i < 6; i++) {
			now[0] += 11 * MINUTE;
			assertEquals(0, w.scan().balanceSat);
		}
		assertEquals(PendingTx.SENT, log.only().state);
		IOException later = assertThrows(IOException.class,
				() -> w.stopWaiting(txid));
		assertEquals("a proof from the fallback alone is refused",
				BtcWallet.ERR_CHECK_LATER, later.getMessage());
		aUp[0] = true;
		assertEquals("the server that took it still has it",
				BtcWallet.STOP_RESOLVED, w.stopWaiting(txid));
		assertFalse(log.only().abandoned);
		assertEquals(PendingTx.SENT, log.only().state);
		a.dropFromMempool(txid);
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(txid));
		assertTrue(log.only().abandoned);
	}

	private static final String OLD_TXID = "9".repeat(64);

	private static PendingTx waitingRecord(String host, long seen) {
		return new PendingTx("p1", OLD_TXID, "00", Arrays.asList(outpoint0()),
				PendingTx.POSSIBLY_SENT, seen, -100000, false, new ArrayList<>(),
				0, 0L, 0, false, seen, 0L, host);
	}

	private static BtcWallet hosts(MemLog log, Map<String, FakeElectrum> byKey,
			java.util.Set<String> down, String scan, String broadcast,
			String... fallbacks) {
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			String key = ep.host + ":" + ep.port;
			if (down.contains(key)) throw new IOException("unreachable");
			FakeElectrum f = byKey.get(key);
			if (f == null) throw new IOException("unknown");
			return f;
		};
		List<ElectrumEndpoint> fbs = new ArrayList<>();
		for (String fb : fallbacks) fbs.add(ElectrumEndpoint.parse(fb));
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse(scan), ElectrumEndpoint.parse(broadcast),
				"walletA", factory, (url, tag) -> null);
		w.setFallbacks(fbs, fbs);
		w.setPendingLog(log);
		return w;
	}

	private static FakeElectrum scanServer() {
		FakeElectrum f = new FakeElectrum();
		f.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		return f;
	}

	@Test
	public void aRecordWithoutAnAcceptingHostNeedsEveryHostToSayNotFound()
			throws IOException {
		long seen = 50_000_000L;
		for (int mode = 0; mode < 5; mode++) {
			FakeElectrum a = scanServer();
			FakeElectrum b = new FakeElectrum();
			FakeElectrum c = new FakeElectrum();
			java.util.Set<String> down = new java.util.HashSet<>();
			if (mode == 1) down.add("c.example:50002");
			if (mode == 2) b.txs.put(OLD_TXID, "00");
			if (mode == 3) b.refuseLookups = true;
			if (mode == 4) c.transportErrorOnGetTransaction = true;
			Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
			byKey.put("a.example:50001", a);
			byKey.put("b.example:50001", b);
			byKey.put("c.example:50002", c);
			MemLog log = new MemLog();
			log.put(waitingRecord("", seen));
			BtcWallet w = hosts(log, byKey, down, "a.example:50001",
					"b.example:50001", "c.example:50002");
			clock(w, seen + 61 * MINUTE);
			w.scan();
			String label = "mode " + mode;
			if (mode == 0) {
				assertEquals(label, BtcWallet.STOP_RELEASED,
						w.stopWaiting(OLD_TXID));
				assertTrue(label, log.only().abandoned);
				continue;
			}
			if (mode == 2) {
				assertEquals(label, BtcWallet.STOP_RESOLVED,
						w.stopWaiting(OLD_TXID));
			} else {
				IOException later = assertThrows(label, IOException.class,
						() -> w.stopWaiting(OLD_TXID));
				assertEquals(label, BtcWallet.ERR_CHECK_LATER,
						later.getMessage());
			}
			assertFalse(label, log.only().abandoned);
			assertEquals(label, PendingTx.POSSIBLY_SENT, log.only().state);
		}
	}

	@Test
	public void anOldRecordOnASingleHostNeedsThatHostToSayNotFound()
			throws IOException {
		long seen = 50_000_000L;
		for (int mode = 0; mode < 2; mode++) {
			FakeElectrum solo = scanServer();
			Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
			byKey.put("solo.example:50001", solo);
			MemLog log = new MemLog();
			log.put(waitingRecord(mode == 0 ? "" : "solo.example", seen));
			BtcWallet w = hosts(log, byKey, new java.util.HashSet<>(),
					"solo.example:50001", "solo.example:50001");
			clock(w, seen + 61 * MINUTE);
			w.scan();
			solo.transportErrorOnGetTransaction = true;
			if (mode == 0) {
				IOException later = assertThrows(IOException.class,
						() -> w.stopWaiting(OLD_TXID));
				assertEquals("unspent inputs alone are not enough",
						BtcWallet.ERR_CHECK_LATER, later.getMessage());
				assertFalse(log.only().abandoned);
				solo.transportErrorOnGetTransaction = false;
				assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
			} else {
				assertEquals("a named accepting host that gave the proof",
						BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
			}
			assertTrue(log.only().abandoned);
		}
	}

	@Test
	public void anErrorFromTheAcceptingHostThatIsNotANotFoundMeansCheckLater()
			throws IOException {
		long seen = 50_000_000L;
		FakeElectrum a = scanServer();
		FakeElectrum b = new FakeElectrum();
		b.refuseLookups = true;
		Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
		byKey.put("a.example:50001", a);
		byKey.put("b.example:50001", b);
		MemLog log = new MemLog();
		log.put(waitingRecord("b.example:50001", seen));
		BtcWallet w = hosts(log, byKey, new java.util.HashSet<>(),
				"a.example:50001", "b.example:50001");
		clock(w, seen + 61 * MINUTE);
		w.scan();
		IOException later = assertThrows(IOException.class,
				() -> w.stopWaiting(OLD_TXID));
		assertEquals(BtcWallet.ERR_CHECK_LATER, later.getMessage());
		assertFalse(log.only().abandoned);
		b.refuseLookups = false;
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
	}

	@Test
	public void anAcceptingHostThatIsNoLongerConfiguredNeedsEveryHostToSayNotFound()
			throws IOException {
		long seen = 50_000_000L;
		for (int mode = 0; mode < 6; mode++) {
			FakeElectrum a = scanServer();
			FakeElectrum b = new FakeElectrum();
			FakeElectrum c = new FakeElectrum();
			FakeElectrum gone = new FakeElectrum();
			gone.txs.put(OLD_TXID, "00");
			java.util.Set<String> down = new java.util.HashSet<>();
			if (mode == 1) down.add("c.example:50002");
			if (mode == 2) b.txs.put(OLD_TXID, "00");
			if (mode == 3) b.refuseLookups = true;
			if (mode == 4) c.transportErrorOnGetTransaction = true;
			Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
			byKey.put("a.example:50001", a);
			byKey.put("b.example:50001", b);
			byKey.put("c.example:50002", c);
			byKey.put("gone.example:50001", gone);
			MemLog log = new MemLog();
			log.put(waitingRecord("gone.example:50001", seen));
			BtcWallet w = hosts(log, byKey, down, "a.example:50001",
					"b.example:50001", "c.example:50002");
			clock(w, seen + 61 * MINUTE);
			w.scan();
			if (mode == 5) a.txs.put(OLD_TXID, "00");
			String label = "mode " + mode;
			if (mode == 0) {
				assertEquals(label, BtcWallet.STOP_RELEASED,
						w.stopWaiting(OLD_TXID));
				assertTrue(label, log.only().abandoned);
				continue;
			}
			if (mode == 2 || mode == 5) {
				assertEquals(label, BtcWallet.STOP_RESOLVED,
						w.stopWaiting(OLD_TXID));
			} else {
				IOException later = assertThrows(label, IOException.class,
						() -> w.stopWaiting(OLD_TXID));
				assertEquals(label, BtcWallet.ERR_CHECK_LATER,
						later.getMessage());
			}
			assertFalse(label, log.only().abandoned);
			assertEquals(label, PendingTx.POSSIBLY_SENT, log.only().state);
		}
	}

	@Test
	public void anAcceptingHostThatIsNoLongerConfiguredIsNeverAsked()
			throws IOException {
		long seen = 50_000_000L;
		FakeElectrum a = scanServer();
		FakeElectrum b = new FakeElectrum();
		List<String> opened = new ArrayList<>();
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			opened.add(ep.host + ":" + ep.port);
			if (ep.host.equals("a.example")) return a;
			if (ep.host.equals("b.example")) return b;
			throw new IOException("unknown");
		};
		MemLog log = new MemLog();
		log.put(waitingRecord("gone.example:50001", seen));
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("a.example:50001"),
				ElectrumEndpoint.parse("b.example:50001"), "walletA", factory,
				(url, tag) -> null);
		w.setPendingLog(log);
		clock(w, seen + 61 * MINUTE);
		w.scan();
		opened.clear();
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
		assertTrue(log.only().abandoned);
		assertTrue(opened.contains("a.example:50001"));
		assertTrue(opened.contains("b.example:50001"));
		assertFalse(opened.contains("gone.example:50001"));
	}

	@Test
	public void theAcceptingHostIsMatchedByNameAndPort() throws IOException {
		long seen = 50_000_000L;
		for (int mode = 0; mode < 4; mode++) {
			FakeElectrum a = scanServer();
			FakeElectrum a2 = new FakeElectrum();
			FakeElectrum b = new FakeElectrum();
			java.util.Set<String> down = new java.util.HashSet<>();
			Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
			byKey.put("a.example:50001", a);
			byKey.put("a.example:50002", a2);
			byKey.put("b.example:50001", b);
			MemLog log = new MemLog();
			BtcWallet w;
			String label = "mode " + mode;
			if (mode == 0) {
				a2.txs.put(OLD_TXID, "00");
				log.put(waitingRecord("a.example:50002", seen));
				w = hosts(log, byKey, down, "a.example:50001",
						"a.example:50002");
			} else if (mode == 1) {
				down.add("a.example:50002");
				log.put(waitingRecord("a.example", seen));
				w = hosts(log, byKey, down, "a.example:50001",
						"a.example:50002");
			} else if (mode == 2) {
				down.add("b.example:50001");
				log.put(waitingRecord("a.example", seen));
				w = hosts(log, byKey, down, "a.example:50001",
						"b.example:50001");
			} else {
				down.add("a.example:50002");
				log.put(waitingRecord("A.Example:50002", seen));
				w = hosts(log, byKey, down, "a.example:50001",
						"a.example:50002", "b.example:50001");
			}
			clock(w, seen + 61 * MINUTE);
			w.scan();
			if (mode == 0) {
				assertEquals(label, BtcWallet.STOP_RESOLVED,
						w.stopWaiting(OLD_TXID));
				assertFalse(label, log.only().abandoned);
			} else if (mode == 2) {
				assertEquals("a unique name is that endpoint",
						BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
				assertTrue(label, log.only().abandoned);
			} else {
				IOException later = assertThrows(label, IOException.class,
						() -> w.stopWaiting(OLD_TXID));
				assertEquals(label, BtcWallet.ERR_CHECK_LATER,
						later.getMessage());
				assertFalse(label, log.only().abandoned);
			}
		}
	}

	@Test
	public void aRecordChangedDuringTheHostCheckIsNotReleased()
			throws IOException {
		long seen = 50_000_000L;
		String[] expected = {BtcWallet.ERR_CHECK_LATER, "resolved", "free",
				"resolved"};
		for (int mode = 0; mode < expected.length; mode++) {
			FakeElectrum a = scanServer();
			FakeElectrum b = new FakeElectrum();
			MemLog log = new MemLog();
			BtcWallet[] ref = {null};
			boolean[] heldLock = {false};
			int m = mode;
			ElectrumRpc.Factory factory = (ep, port, tag) -> {
				if (!ep.host.equals("b.example")) return a;
				heldLock[0] |= Thread.holdsLock(ref[0]);
				PendingTx cur = log.only();
				if (m == 0) log.put(cur.withMiss(seen + 61 * MINUTE));
				if (m == 1) log.put(cur.withoutMisses().withState(PendingTx.SENT));
				if (m == 2) log.put(cur.withState(PendingTx.FAILED));
				if (m == 3) log.put(cur.settledAt(800000));
				return b;
			};
			log.put(waitingRecord("b.example:50001", seen));
			ref[0] = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
					ElectrumEndpoint.parse("a.example:50001"),
					ElectrumEndpoint.parse("b.example:50001"), "walletA",
					factory, (url, tag) -> null);
			ref[0].setPendingLog(log);
			clock(ref[0], seen + 61 * MINUTE);
			ref[0].scan();
			int writes = log.stateHistory.size();
			String label = "mode " + mode;
			if (mode == 0) {
				IOException later = assertThrows(label, IOException.class,
						() -> ref[0].stopWaiting(OLD_TXID));
				assertEquals(label, BtcWallet.ERR_CHECK_LATER,
						later.getMessage());
			} else {
				int want = expected[mode].equals("free")
						? BtcWallet.STOP_ALREADY_FREE : BtcWallet.STOP_RESOLVED;
				assertEquals(label, want, ref[0].stopWaiting(OLD_TXID));
			}
			assertFalse(label, heldLock[0]);
			assertFalse(label, log.only().abandoned);
			assertEquals("only the change itself was written", writes + 1,
					log.stateHistory.size());
		}
	}

	@Test
	public void anIpv6LiteralIsANameUnlessItIsBracketedWithAPort() {
		assertArrayEquals(new String[]{"::1", ""},
				BtcWallet.splitStoredHost("::1"));
		assertArrayEquals(new String[]{"fe80::1234", ""},
				BtcWallet.splitStoredHost("FE80::1234"));
		assertArrayEquals(new String[]{"fe80::1234", "50002"},
				BtcWallet.splitStoredHost("[fe80::1234]:50002"));
		assertArrayEquals(new String[]{"::1", ""},
				BtcWallet.splitStoredHost("[::1]"));
		assertArrayEquals(new String[]{"a.example", "50001"},
				BtcWallet.splitStoredHost("a.example:50001"));
		assertArrayEquals(new String[]{"a.example", ""},
				BtcWallet.splitStoredHost("a.example"));
		assertArrayEquals(new String[]{"", ""},
				BtcWallet.splitStoredHost("[::1]x"));
		assertArrayEquals(new String[]{"", ""},
				BtcWallet.splitStoredHost("[::1]:port"));
		assertEquals("[::1]:50002",
				BtcWallet.keyOf(ElectrumEndpoint.parse("[::1]:50002")));
		assertEquals("[::1]:50002",
				BtcWallet.keyOf(ElectrumEndpoint.parse("::1:50002")));
		assertEquals("a.example:50001",
				BtcWallet.keyOf(ElectrumEndpoint.parse("A.Example:50001")));
	}

	@Test
	public void anOldIpv6RecordMatchesItsServer() throws IOException {
		long seen = 50_000_000L;
		String[][] cases = {{"::1", "[::1]:50002"},
				{"fe80::1234", "[fe80::1234]:50002"},
				{"[fe80::1234]:50002", "[fe80::1234]:50002"}};
		for (String[] c : cases) {
			FakeElectrum v6 = scanServer();
			Map<String, FakeElectrum> byKey = new java.util.HashMap<>();
			byKey.put(c[1], v6);
			java.util.Set<String> down = new java.util.HashSet<>();
			down.add("b.example:50001");
			MemLog log = new MemLog();
			log.put(waitingRecord(c[0], seen));
			BtcWallet w = hosts(log, byKey, down, c[1], "b.example:50001");
			clock(w, seen + 61 * MINUTE);
			w.scan();
			assertEquals(c[0], BtcWallet.STOP_RELEASED, w.stopWaiting(OLD_TXID));
			assertTrue(c[0], log.only().abandoned);
		}
	}

	@Test
	public void aChangeBetweenTheChecksMeansCheckLater() throws IOException {
		long seen = 50_000_000L;
		for (int mode = 0; mode < 6; mode++) {
			FakeElectrum a = new FakeElectrum();
			a.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			a.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 1), TX1, 0, 70000);
			a.transportErrorOnGetTransaction = true;
			FakeElectrum c = new FakeElectrum();
			c.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
			c.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 1), TX1, 0, 70000);
			c.transportErrorOnGetTransaction = true;
			FakeElectrum b = new FakeElectrum();
			java.util.Set<String> down = new java.util.HashSet<>();
			BtcWallet[] ref = {null};
			long[][] clockRef = {null};
			boolean[] once = {true};
			ElectrumEndpoint cEp = ElectrumEndpoint.parse("c.example:50002");
			int m = mode;
			ElectrumRpc.Factory factory = (ep, port, tag) -> {
				String key = ep.host + ":" + ep.port;
				if (down.contains(key)) throw new IOException("unreachable");
				if (key.equals("c.example:50002")) return c;
				if (!key.equals("b.example:50001")) return a;
				if (once[0]) {
					once[0] = false;
					if (m == 0) {
						ref[0].setFallbacks(Arrays.asList(cEp), Arrays.asList(cEp));
					} else if (m == 1) {
						clockRef[0][0] = seen - 300 * MINUTE;
						ref[0].scan();
					} else if (m == 2) {
						down.add("a.example:50001");
						ref[0].scan();
					} else if (m == 3) {
						a.addMempoolTx(spending(TX1, 0));
						ref[0].scan();
					} else if (m == 4) {
						clockRef[0][0] += 11 * MINUTE;
					}
				}
				return b;
			};
			MemLog log = new MemLog();
			log.put(new PendingTx("p1", OLD_TXID, "00", Arrays.asList(
					outpoint0(), TX1 + ":0"), PendingTx.POSSIBLY_SENT, seen,
					-170000, false, new ArrayList<>(), 0, 0L, 0, false, seen,
					0L, "b.example:50001"));
			ref[0] = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999,
					ElectrumEndpoint.parse("a.example:50001"),
					ElectrumEndpoint.parse("b.example:50001"), "walletA",
					factory, (url, tag) -> null);
			ref[0].setFallbacks(Arrays.asList(cEp), Arrays.asList(cEp));
			ref[0].setPendingLog(log);
			clockRef[0] = clock(ref[0], seen + 61 * MINUTE);
			ref[0].scan();
			String label = "mode " + mode;
			if (mode == 5) {
				assertEquals(label, BtcWallet.STOP_RELEASED,
						ref[0].stopWaiting(OLD_TXID));
				assertTrue(label, log.only().abandoned);
				continue;
			}
			IOException later = assertThrows(label, IOException.class,
					() -> ref[0].stopWaiting(OLD_TXID));
			assertEquals(label, BtcWallet.ERR_CHECK_LATER, later.getMessage());
			assertFalse(label, once[0]);
			assertFalse(label, log.only().abandoned);
			assertEquals(label, PendingTx.POSSIBLY_SENT, log.only().state);
			assertFalse(label, log.stateHistory.contains(PendingTx.FAILED));
		}
	}

	@Test
	public void aBroadcastThroughTheFallbackRecordsTheFallback()
			throws IOException {
		FakeElectrum b = new FakeElectrum();
		b.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		ElectrumEndpoint aEp = ElectrumEndpoint.parse("a.example:50001");
		ElectrumEndpoint bEp = ElectrumEndpoint.parse("b.example:50001");
		ElectrumRpc.Factory factory = (ep, port, tag) -> {
			if (ep.host.equals("a.example")) throw new IOException("unreachable");
			return b;
		};
		MemLog log = new MemLog();
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, aEp, aEp,
				"walletA", factory, (url, tag) -> null);
		w.setFallbacks(Arrays.asList(bEp), Arrays.asList(bEp));
		w.setPendingLog(log);
		w.send(DEST, 50000, 1.0, false);
		assertEquals("b.example:50001", log.only().broadcastHost);
	}

	@Test
	public void aClockSetBackDoesNotShortenTheStopWait() throws IOException {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		e.transportErrorOnGetTransaction = true;
		MemLog log = new MemLog();
		String txid = "6".repeat(64);
		log.put(new PendingTx("p1", txid, "00", Arrays.asList(outpoint0()),
				PendingTx.POSSIBLY_SENT, 1L, -100000).withHost("host"));
		BtcWallet w = wallet(e, log);
		long start = 50_000_000L;
		long[] now = clock(w, start);
		w.scan();
		now[0] = start - 300 * MINUTE;
		w.scan();
		now[0] += 30 * MINUTE;
		w.scan();
		assertThrows(IOException.class, () -> w.stopWaiting(txid));
		now[0] += 31 * MINUTE;
		w.scan();
		assertEquals(BtcWallet.STOP_RELEASED, w.stopWaiting(txid));
		assertEquals(PendingTx.FAILED, log.only().state);
	}

	@Test
	public void theStopActionIsOfferedOnlyForAnOldUnconfirmedPaymentShownUnspent()
			throws IOException {
		long seen = 1_000_000L;
		FakeElectrum e = new FakeElectrum();
		e.transportErrorOnGetTransaction = true;
		String sh = TestKeys.scriptHash(MNEMONIC, 0, 0);
		MemLog log = new MemLog();
		String[] states = {PendingTx.POSSIBLY_SENT, PendingTx.SENT,
				PendingTx.SETTLED, PendingTx.BROADCASTING, PendingTx.FAILED};
		for (int i = 0; i < states.length; i++) {
			String id = String.valueOf((char) ('a' + i));
			String funding = String.valueOf(i + 1).repeat(64);
			e.addUtxo(sh, funding, 0, 1000);
			log.put(new PendingTx(id, id.repeat(64), "00",
					Arrays.asList(funding + ":0"), states[i], seen, -1, false,
					new ArrayList<>(), 0, 0L, 0, false, seen, 0L));
		}
		e.addUtxo(sh, "6".repeat(64), 0, 1000);
		log.put(new PendingTx("f", "f".repeat(64), "00",
				Arrays.asList("6".repeat(64) + ":0"), PendingTx.POSSIBLY_SENT, 1L,
				-1));
		e.addUtxo(sh, "7".repeat(64), 0, 1000);
		log.put(new PendingTx("g", "0".repeat(64), "00", Arrays.asList(
				"7".repeat(64) + ":0", "8".repeat(64) + ":0"), PendingTx.SENT,
				seen, -1, false, new ArrayList<>(), 0, 0L, 0, false, seen, 0L));
		BtcWallet w = wallet(e, log);
		assertFalse("nothing is offered before a scan",
				w.pendingSummaries().get(0).canStopWaiting(seen + 61 * MINUTE));
		clock(w, seen + 61 * MINUTE);
		w.scan();
		int offered = 0;
		for (BtcWallet.TxSummary t : w.pendingSummaries()) {
			char c = t.txid.charAt(0);
			boolean open = c == 'a' || c == 'b' || c == 'd';
			if (open) offered++;
			assertEquals(t.txid, open, t.canStopWaiting(seen + 61 * MINUTE));
			assertFalse(t.canStopWaiting(seen + 59 * MINUTE));
			assertFalse(t.canStopWaiting(seen - 120 * MINUTE));
		}
		assertEquals(3, offered);
	}

	@Test
	public void thePendingKeyChangesWithTheStateAlone() {
		MemLog log = new MemLog();
		log.put(new PendingTx("a", "a".repeat(64), "00", Arrays.asList("a:0"),
				PendingTx.POSSIBLY_SENT, 1L, -1));
		BtcWallet w = wallet(new FakeElectrum(), log);
		String before = BtcWallet.pendingKey(w.pendingSummaries());
		log.put(log.only().withState(PendingTx.SENT));
		String sent = BtcWallet.pendingKey(w.pendingSummaries());
		assertFalse(before.equals(sent));
		log.put(log.only().withState(PendingTx.FAILED));
		assertFalse(sent.equals(BtcWallet.pendingKey(w.pendingSummaries())));
	}

	private static boolean waitsInBroadcastTracked(Thread t) {
		StackTraceElement[] frames = t.getStackTrace();
		return frames.length > 0
				&& frames[0].getClassName().equals(BtcWallet.class.getName())
				&& frames[0].getMethodName().equals("broadcastTracked");
	}

	@Test
	public void anUnreadableRecordListStopsPlanning() {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		MemLog log = new MemLog() {
			@Override
			public List<PendingTx> allOrThrow() throws Exception {
				throw new Exception("disk");
			}
		};
		BtcWallet w = wallet(e, log);
		IOException thrown = assertThrows(IOException.class,
				() -> w.planSend(DEST, 40000, 2.0, false, null, false));
		assertEquals(BtcWallet.ERR_PENDING_UNREADABLE, thrown.getMessage());
	}

	@Test
	public void aScanThatStartedBeforeAnInvalidateIsNotCached()
			throws Exception {
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(MNEMONIC, 0, 0), TX0, 0, 100000);
		BtcWallet[] ref = {null};
		boolean[] once = {true};
		MemLog log = new MemLog() {
			@Override
			public List<PendingTx> all() {
				if (once[0] && ref[0] != null) {
					once[0] = false;
					ref[0].invalidateCachedScan();
				}
				return super.all();
			}
		};
		ref[0] = wallet(e, log);
		ref[0].scan();
		assertEquals("the older scan does not overwrite the reset", null,
				ref[0].cachedScan());
		ref[0].scan();
		assertTrue(ref[0].cachedScan() != null);
	}
}
