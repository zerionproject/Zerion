package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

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

public class EthWalletTest {

	private static void reason(EthWalletException.Reason r, Call c) {
		try {
			c.run();
			fail("expected " + r);
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private interface Call {
		void run() throws EthWalletException;
	}

	@Test
	public void broadcastOutcomesMapToJournalStates() throws Exception {
		EthFixture f = new EthFixture();
		assertEquals(Collections.singletonList(EthJournal.State.SENT),
				f.sendEth().states);
		f.source.echoOther = true;
		assertEquals(Collections.singletonList(EthJournal.State.POSSIBLY_SENT),
				f.sendEth().states);
		f.source.echoOther = false;
		f.source.outcome = EthChainSource.Broadcast.Outcome.UNCERTAIN;
		assertEquals(Collections.singletonList(EthJournal.State.POSSIBLY_SENT),
				f.sendEth().states);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		EthWallet.SendResult notSent = f.sendEth();
		assertEquals(Collections.singletonList(EthJournal.State.NOT_SENT),
				notSent.states);
		assertFalse(notSent.anySent());
		EthJournal.Record r = f.journal().find(notSent.txHashes().get(0));
		assertNotNull(r);
		assertNull(r.raw());
		assertEquals(4, f.journal().records().size());
		assertEquals(BigInteger.valueOf(3), f.journal().localFloor());
	}

	@Test
	public void signedRecordsAreRebroadcastAfterRestartOnlyWhileNonceIsFree()
			throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		List<byte[]> bytes = f.gate.consume(auth, plan);
		byte[] hash = Keccak.hash(bytes.get(0));
		EthJournal.Record signed = EthJournal.Record.signed(hash,
				plan.steps().get(0).tx, EthJournal.Kind.ETH_TRANSFER,
				WalletBalanceCache.Asset.ETH, DEST,
				plan.steps().get(0).amount, bytes.get(0), null,
				"0000000000000001", null, f.wall.get());
		f.journals.writeDurably(f.walletId, EthJournal.empty().put(signed));
		f.source.nonces = new EthChainSource.Nonces(BigInteger.ZERO,
				BigInteger.ZERO, BigInteger.ZERO);
		f.wallet.poll();
		assertEquals(1, f.source.broadcasts.size());
		assertArrayEquals(bytes.get(0), f.source.broadcasts.get(0));
		assertEquals(EthJournal.State.SENT, f.journal().find(hash).state);

		EthFixture g = new EthFixture();
		g.journals.writeDurably(g.walletId, EthJournal.empty().put(signed));
		g.source.nonces = new EthChainSource.Nonces(BigInteger.ONE,
				BigInteger.ZERO, BigInteger.ONE);
		g.wallet.poll();
		assertTrue(g.source.broadcasts.isEmpty());
	}

	@Test
	public void corruptJournalBlocksEverySend() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.store.secrets.put(f.walletId + "/" + EthJournalStore.JOURNAL_ITEM,
				"broken".getBytes());
		reason(EthWalletException.Reason.JOURNAL_UNREADABLE,
				() -> f.wallet.send(f.gate, auth, plan));
		reason(EthWalletException.Reason.JOURNAL_UNREADABLE, f::prepareEth);
		reason(EthWalletException.Reason.JOURNAL_UNREADABLE, f.wallet::poll);
		assertTrue(f.source.broadcasts.isEmpty());
	}

	@Test
	public void destinationChecksAndConfirmations() throws Exception {
		EthFixture f = new EthFixture();
		String lower = DEST.toLowerHex();
		EthWallet.SendRequest noChecksum = new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, lower, BigInteger.ONE, false,
				false, null, false);
		reason(EthWalletException.Reason.CONFIRM_NO_CHECKSUM,
				() -> f.wallet.prepare(noChecksum, null, "USD"));
		EthSendPlan ok = f.wallet.prepare(new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, lower, ETH.divide(BigInteger.TEN),
				true, false, null, false), null, "USD");
		assertTrue(ok.warnings().contains(EthSendPlan.Warning.NO_CHECKSUM));

		f.source.codes.put(DEST, new byte[] {1});
		reason(EthWalletException.Reason.CONFIRM_CONTRACT,
				() -> f.wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)), null,
						"USD"));
		f.source.estimate = BigInteger.valueOf(30_000);
		EthSendPlan contract = f.wallet.prepare(new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, DEST.toChecksumString(),
				ETH.divide(BigInteger.TEN), false, true, null, false), null,
				"USD");
		assertEquals(BigInteger.valueOf(36_000),
				contract.steps().get(0).tx.gasLimit());
		assertTrue(contract.warnings().contains(
				EthSendPlan.Warning.CONTRACT_DESTINATION));
		f.source.codes.remove(DEST);
		f.source.estimate = BigInteger.valueOf(30_000);
		reason(EthWalletException.Reason.SOURCES_DISAGREE,
				() -> f.wallet.prepare(f.eth(BigInteger.ONE), null, "USD"));
	}

	@Test
	public void lookalikeOfAKnownAddressNeedsTheRetype() throws Exception {
		EthFixture f = new EthFixture();
		EthAddress look = EthAddress.parse(
				"0x5aaeffffffffffffffffffffffffffffffffeaed");
		EthHistory h = EthHistory.empty().withStart(BigInteger.ONE).advanced(
				BigInteger.ONE, Collections.singletonList(
						new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
								WalletBalanceCache.Asset.USDT, BigInteger.TEN,
								look, EthJournalTest.hash(5), 0,
								BigInteger.ONE, BigInteger.ONE)),
				Collections.emptyMap());
		f.journals.writeHistory(f.walletId, h);
		assertTrue(f.wallet.knownAddresses().contains(look));
		reason(EthWalletException.Reason.LOOKALIKE, f::prepareEth);
		EthSendPlan plan = f.wallet.prepare(new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, DEST.toChecksumString(),
				BigInteger.TEN.pow(17), false, false, "ef1beaed", false), null,
				"USD");
		assertTrue(plan.warnings().contains(
				EthSendPlan.Warning.LOOKALIKE_CONFIRMED));
	}

	@Test
	public void tooLittleForTheAmountIsSaidBeforeTheSimulationIsAsked()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.failing.add("simulate");
		f.source.failure = EthSourceException.Reason.UNREACHABLE;
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(ETH), null, "USD"));
		reason(EthWalletException.Reason.SOURCES_UNAVAILABLE,
				() -> f.wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)), null,
						"USD"));
		BigInteger dai = ETH.multiply(BigInteger.TEN);
		f.source.tokenBalance(EthTokens.DAI, OWN, dai);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS, () ->
				f.wallet.prepare(f.token(WalletBalanceCache.Asset.DAI,
						dai.add(BigInteger.ONE)), null, "USD"));
	}

	@Test
	public void fundsAndFeeRatioAreChecked() throws Exception {
		EthFixture f = new EthFixture();
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(ETH), null, "USD"));
		reason(EthWalletException.Reason.INVALID_AMOUNT,
				() -> f.wallet.prepare(f.eth(BigInteger.ZERO), null, "USD"));
		EthSendPlan small = f.wallet.prepare(f.eth(BigInteger.valueOf(1000)),
				null, "USD");
		assertTrue(small.warnings().contains(
				EthSendPlan.Warning.HIGH_FEE_RATIO));
		assertFalse(f.prepareEth().warnings().contains(
				EthSendPlan.Warning.HIGH_FEE_RATIO));

		f.source.estimate = BigInteger.valueOf(50_000);
		BigInteger dai = ETH.multiply(BigInteger.valueOf(100));
		f.source.tokenBalance(EthTokens.DAI, OWN, dai);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS, () ->
				f.wallet.prepare(f.token(WalletBalanceCache.Asset.DAI,
						dai.add(BigInteger.ONE)), null, "USD"));
		EthSendPlan noPrice = f.wallet.prepare(f.token(
				WalletBalanceCache.Asset.DAI, dai), null, "USD");
		assertTrue(noPrice.warnings().contains(
				EthSendPlan.Warning.HIGH_FEE_RATIO));
		EthPrice.Rates rates = EthPrice.Rates.parse("ETH:USD:3000;DAI:USD:1");
		EthSendPlan priced = f.wallet.prepare(f.token(
				WalletBalanceCache.Asset.DAI, dai), rates, "USD");
		assertFalse(priced.warnings().contains(
				EthSendPlan.Warning.HIGH_FEE_RATIO));
		assertTrue(f.wallet.prepare(f.token(WalletBalanceCache.Asset.DAI,
				ETH), rates, "USD").warnings().contains(
				EthSendPlan.Warning.HIGH_FEE_RATIO));
		assertTrue(EthWallet.highFeeRatio(EthTokens.DAI, ETH, BigInteger.ONE,
				rates, "EUR"));
	}

	@Test
	public void historyRowsCombineJournalAndScannedEntries() throws Exception {
		EthFixture f = new EthFixture();
		byte[] sent = f.sendEth().txHashes().get(0);
		f.source.receipt(sent, 1, 995, (byte) 3, Collections.emptyList());
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(5_000_000), EthJournalTest.hash(7), 1,
				600));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.ZERO, EthJournalTest.hash(8), 2, 601));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, BigInteger.ONE, EthJournalTest.hash(9), 3, 602));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OWN,
				OTHER, BigInteger.TEN, EthJournalTest.hash(10), 4, 603));
		f.wallet.verifyTokens();
		f.wallet.poll();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(4, rows.size());
		EthWallet.HistoryRow first = rows.get(0);
		assertArrayEquals(sent, first.txHash());
		assertEquals(EthJournal.State.INCLUDED, first.state);
		int small = 0;
		int other = 0;
		for (EthWallet.HistoryRow r : rows) {
			if (r.visibility == EthPoisonGuard.Row.SMALL_INCOMING) small++;
			if (r.direction == EthWallet.HistoryRow.Direction.OUT_OTHER) other++;
		}
		assertEquals(1, small);
		assertEquals(1, other);
	}

	@Test
	public void unexplainedEthIncreaseShowsAsReceived() throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		f.source.head = BigInteger.valueOf(1050);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(3)));
		f.wallet.poll();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(WalletBalanceCache.Asset.ETH, rows.get(0).asset);
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), rows.get(0).amount);
		assertEquals(BigInteger.valueOf(989), rows.get(0).fromBlock);
		assertEquals(BigInteger.valueOf(1038), rows.get(0).block);
		assertNull(rows.get(0).counterparty);
	}

	@Test
	public void aFailingRangeBecomesAVisibleGapInsteadOfFreezingHistory()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.logs.add(new EthChainSource.Log(OTHER, Arrays.asList(
				EthTokens.transferTopic(), Abi.addressWord(OTHER),
				Abi.addressWord(OWN)), FakeChainSource.word(5),
				EthJournalTest.hash(1), 0, BigInteger.valueOf(700)));
		for (int i = 1; i < EthHistoryScanner.MAX_RANGE_FAILURES; i++) {
			f.wallet.poll();
			EthHistory h = f.journals.readHistory(f.walletId);
			assertNotNull(h);
			assertEquals(BigInteger.valueOf(699), h.scannedTo);
			assertEquals(i, h.failures);
		}
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(988), h.scannedTo);
		assertEquals(0, h.failures);
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(EthWallet.HistoryRow.Direction.GAP, rows.get(0).direction);
		assertEquals(BigInteger.valueOf(700), rows.get(0).fromBlock);
		assertEquals(BigInteger.valueOf(799), rows.get(0).block);
		for (BigInteger[] r : f.source.logRanges) {
			assertTrue(r[1].subtract(r[0]).compareTo(BigInteger.valueOf(100))
					< 0);
			assertTrue(r[1].compareTo(BigInteger.valueOf(988)) <= 0
					|| r[0].compareTo(BigInteger.valueOf(988)) > 0);
		}
	}

	@Test
	public void historyLeavesOutATokenThatFailedItsCheckAndReadsBalancesOnlyAtFinalBlocks()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.token(EthTokens.DAI, 8, "DAI");
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertEquals(BigInteger.valueOf(988), h.scannedTo);
		assertEquals(BigInteger.valueOf(988), h.baselineBlock);
		assertEquals(BigInteger.valueOf(500),
				h.behind().get(WalletBalanceCache.Asset.DAI));
		assertNull(h.refs().get(WalletBalanceCache.Asset.DAI));
		assertNotNull(h.refs().get(WalletBalanceCache.Asset.USDT));
		assertFalse(f.source.logContracts.isEmpty());
		for (List<EthAddress> asked : f.source.logContracts) {
			assertEquals(Arrays.asList(EthTokens.USDT.contract,
					EthTokens.USDC.contract), asked);
		}

		EthFixture far = new EthFixture();
		far.source.head = BigInteger.valueOf(100_000);
		far.source.finalized = BigInteger.valueOf(99_900);
		far.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		far.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		far.wallet.poll();
		EthHistory behind = far.journals.readHistory(far.walletId);
		assertNotNull(behind);
		assertEquals(BigInteger.valueOf(500 + 100
				* EthHistoryScanner.CHUNKS_PER_SCAN - 1), behind.scannedTo);
		assertEquals(BigInteger.valueOf(99_988), behind.baselineBlock);
		assertEquals(Collections.singletonList(BigInteger.valueOf(99_988)),
				far.source.balanceBlocks);
		assertEquals(BigInteger.valueOf(99_988), behind.refs().get(
				WalletBalanceCache.Asset.USDT).block);
		assertEquals(BigInteger.valueOf(99_988), behind.refs().get(
				WalletBalanceCache.Asset.DAI).block);
		for (int i = 0; i < 60; i++) far.wallet.poll();
		EthHistory caught = far.journals.readHistory(far.walletId);
		assertNotNull(caught);
		assertEquals(BigInteger.valueOf(99_988), caught.scannedTo);
		assertEquals(BigInteger.valueOf(99_988), caught.baselineBlock);
		for (BigInteger b : far.source.balanceBlocks) {
			assertEquals(BigInteger.valueOf(99_988), b);
		}
		assertEquals(BigInteger.valueOf(99_988), caught.refs().get(
				WalletBalanceCache.Asset.USDT).block);
		assertEquals(BigInteger.valueOf(99_988), caught.refs().get(
				WalletBalanceCache.Asset.DAI).block);
	}

	@Test
	public void aTokenTransferShowsAtOnceAndSettlesAfterTwelveBlocks()
			throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		assertTrue(f.wallet.history().isEmpty());
		byte[] hash = EthJournalTest.hash(11);
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.valueOf(5_000_000), hash, 0, 999));
		f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI, OTHER,
				OWN, BigInteger.ZERO, EthJournalTest.hash(12), 1, 999));
		f.wallet.poll();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		EthWallet.HistoryRow r = rows.get(0);
		assertEquals(EthWallet.HistoryRow.Direction.IN, r.direction);
		assertEquals(WalletBalanceCache.Asset.USDT, r.asset);
		assertEquals(BigInteger.valueOf(5_000_000), r.amount);
		assertEquals(OTHER, r.counterparty);
		assertArrayEquals(hash, r.txHash());
		assertEquals(BigInteger.valueOf(999), r.block);
		assertTrue(r.confirming);
		EthHistory durable = f.journals.readHistory(f.walletId);
		assertNotNull(durable);
		assertTrue(durable.entries().isEmpty());

		f.source.head = BigInteger.valueOf(1011);
		f.wallet.poll();
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertArrayEquals(hash, rows.get(0).txHash());
		assertFalse(rows.get(0).confirming);

		f.source.logs.add(FakeChainSource.transferLog(EthTokens.USDT, OTHER,
				OWN, BigInteger.TEN, EthJournalTest.hash(13), 0, 1010));
		f.wallet.poll();
		assertEquals(2, f.wallet.history().size());
		assertTrue(f.wallet.history().get(0).confirming);
		f.wallet.forgetMemory();
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertFalse(rows.get(0).confirming);
	}

	@Test
	public void receivedEthShowsAtOnceAndSettlesAfterTwelveBlocks()
			throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		f.wallet.refreshBalances();
		f.wallet.poll();
		assertTrue(f.wallet.history().isEmpty());
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(3)));
		f.wallet.refreshBalances();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		EthWallet.HistoryRow r = rows.get(0);
		assertEquals(EthWallet.HistoryRow.Direction.IN, r.direction);
		assertEquals(WalletBalanceCache.Asset.ETH, r.asset);
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), r.amount);
		assertEquals(BigInteger.valueOf(989), r.fromBlock);
		assertEquals(BigInteger.valueOf(1000), r.block);
		assertTrue(r.provisional);
		f.wallet.poll();
		assertEquals(1, f.wallet.history().size());
		assertTrue(f.wallet.history().get(0).provisional);

		f.source.head = BigInteger.valueOf(1050);
		f.wallet.refreshBalances();
		f.wallet.poll();
		rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(ETH.multiply(BigInteger.valueOf(2)), rows.get(0).amount);
		assertFalse(rows.get(0).provisional);
		assertFalse(rows.get(0).confirming);
	}

	@Test
	public void receivedEthWaitsWhileAnOwnSendIsUnmined() throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		f.sendEth();
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(3)));
		f.wallet.poll();
		for (EthWallet.HistoryRow r : f.wallet.history()) {
			assertEquals(EthWallet.HistoryRow.Direction.OUT, r.direction);
			assertFalse(r.confirming);
		}
		f.source.failing.add("logs");
		f.wallet.poll();
		for (EthWallet.HistoryRow r : f.wallet.history()) {
			assertFalse(r.confirming);
		}
	}

	@Test
	public void balancesAreRememberedOnlyWhenConfirmed() throws Exception {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.TEN);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ONE);
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		m.put(WalletBalanceCache.Asset.ETH, ETH);
		EthBalances b = new EthBalances(m, Collections.emptySet(),
				BigInteger.ONE, 5);
		assertFalse(b.needsGasForTokens(BigInteger.ONE));
		m.put(WalletBalanceCache.Asset.DAI, BigInteger.TEN);
		EthBalances low = new EthBalances(m, Collections.emptySet(),
				BigInteger.ONE, 5);
		assertFalse(low.needsGasForTokens(EthSendPlan.GWEI));
		assertTrue(low.needsGasForTokens(ETH));
		assertFalse(low.asUnconfirmed().allConfirmed());
		EthBalances fresh = f.wallet.refreshBalances();
		assertEquals(BigInteger.TEN, fresh.get(WalletBalanceCache.Asset.DAI));
		assertEquals(BigInteger.ONE, fresh.get(WalletBalanceCache.Asset.USDT));
		assertEquals(BigInteger.ZERO,
				fresh.get(WalletBalanceCache.Asset.USDC));
		assertEquals(BigInteger.valueOf(1000), fresh.block);
	}

	@Test
	public void setupCreatesRestoresAndReusesABitcoinPhrase() throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthSettings settings = new EthSettings(store);
		char[] phrase = EthWalletSetup.newPhrase();
		assertEquals(12, new String(phrase).split(" ").length);
		String fresh = EthWalletSetup.create(store, settings, "Main", phrase,
				null, BigInteger.valueOf(123));
		assertEquals(WalletCoin.ETH, store.wallets.get(0).coin);
		assertEquals(EthKeys.address(phrase), settings.address(fresh));
		assertEquals(BigInteger.valueOf(123), settings.startBlock(fresh));
		assertEquals("Main", settings.displayName(fresh, "x"));

		String restored = EthWalletSetup.create(store, settings, "Old",
				EthFakeStore.WORDS.toCharArray(), "pw".toCharArray(), null);
		assertEquals(OWN, settings.address(restored));
		assertNull(settings.startBlock(restored));
		try {
			EthWalletSetup.create(store, settings, "Bad",
					"abandon abandon abandon".toCharArray(), null, null);
			fail();
		} catch (IllegalArgumentException expected) {
		}

		String btc = store.addWallet(WalletCoin.BTC, EthFakeStore.WORDS, "b");
		try {
			EthWalletSetup.reuseBitcoin(store, settings, btc, "x".toCharArray(),
					"Shared", null, null);
			fail();
		} catch (SecurityException expected) {
		}
		String shared = EthWalletSetup.reuseBitcoin(store, settings, btc,
				"b".toCharArray(), "Shared", "e".toCharArray(), null);
		assertEquals(OWN, settings.address(shared));
		assertArrayEquals("e".toCharArray(), store.passwords.get(shared));
		char[] loaded = store.handedOut.get(store.handedOut.size() - 1);
		assertArrayEquals(new char[loaded.length], loaded);
		try {
			EthWalletSetup.reuseBitcoin(store, settings, fresh, null, "No",
					null, null);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertEquals(BigInteger.valueOf(700), EthWalletSetup.blockForDate(
				1_000_000L, BigInteger.valueOf(1000), 1_000_000L + 3_600_000L));
		assertEquals(BigInteger.ZERO, EthWalletSetup.blockForDate(0,
				BigInteger.TEN, 1_000_000_000L));
	}

	@Test
	public void settingsLiveUnderTheEthSectionAndPricesRoundTrip()
			throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthSettings settings = new EthSettings(store);
		settings.saveWallet("abc", "Name", OWN, BigInteger.TEN);
		org.json.JSONObject o = new org.json.JSONObject(store.settings);
		org.json.JSONObject w = o.getJSONObject("eth").getJSONObject("abc");
		assertEquals("Name", w.getString("nm"));
		assertEquals(OWN.toChecksumString(), w.getString("addr"));
		assertEquals("10", w.getString("sb"));
		settings.saveDisplayName("abc", "Other");
		assertEquals("Other", settings.displayName("abc", "x"));
		EthPrice.Rates r = EthPrice.Rates.parse(
				"ETH:USD:3000.5;DAI:EUR:0.92;USDT:USD:1.0001");
		settings.saveRates(r, 77);
		EthSettings.Cached c = settings.cachedRates();
		assertNotNull(c);
		assertEquals(77, c.at);
		assertEquals(new BigDecimal("3000.5"),
				c.rates.get(WalletBalanceCache.Asset.ETH, "USD"));
		assertEquals(new BigDecimal("0.92"),
				c.rates.get(WalletBalanceCache.Asset.DAI, "EUR"));
		settings.removeWallet("abc");
		assertNull(settings.address("abc"));
	}

	@Test
	public void sendRechecksThePlanAgainstTheJournal() throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan first = f.prepareEth();
		EthSendPlan stale = f.prepareEth();
		assertEquals(first.firstNonce(), stale.firstNonce());
		f.wallet.send(f.gate, f.gate.authorize(first, null), first);
		EthSendGate.Authorization auth = f.gate.authorize(stale, null);
		reason(EthWalletException.Reason.REVIEW_AGAIN,
				() -> f.wallet.send(f.gate, auth, stale));
		assertTrue(auth.isInvalidated());
		assertEquals(1, f.source.broadcasts.size());

		byte[] hash = Keccak.hash(f.source.broadcasts.get(0));
		EthSendPlan speed = f.wallet.prepareSpeedUp(hash);
		EthTx t = speed.steps().get(0).tx;
		EthTx moved = EthTx.mainnet(t.nonce().add(BigInteger.ONE),
				t.maxPriorityFeePerGas(), t.maxFeePerGas(),
				EthSendPlan.GAS_PLAIN, OWN, BigInteger.ZERO, new byte[0]);
		EthSendPlan elsewhere = EthSendPlan.create(f.walletId, OWN,
				EthSendPlan.Purpose.CANCEL, Collections.singletonList(
						new EthSendPlan.Step(EthJournal.Kind.CANCEL, moved, null,
								OWN, BigInteger.ZERO, false)), hash, null, null,
				java.util.EnumSet.noneOf(EthSendPlan.Warning.class),
				EthSendPlan.GWEI);
		EthSendGate.Authorization wrongNonce =
				f.gate.authorize(elsewhere, null);
		reason(EthWalletException.Reason.REVIEW_AGAIN,
				() -> f.wallet.send(f.gate, wrongNonce, elsewhere));

		f.source.receipt(hash, 1, 995, (byte) 2, Collections.emptyList());
		f.wallet.poll();
		EthSendGate.Authorization late = f.gate.authorize(speed, null);
		reason(EthWalletException.Reason.REVIEW_AGAIN,
				() -> f.wallet.send(f.gate, late, speed));
		assertEquals(1, f.source.broadcasts.size());
	}

	@Test
	public void anUnrecordedNotSentStaysQueuedAndBlocksNewSends()
			throws Exception {
		EthFixture f = new EthFixture();
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		f.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		f.store.failAfter = f.store.writes + 1;
		EthWallet.SendResult result = f.wallet.send(f.gate, auth, plan);
		assertEquals(Collections.singletonList(EthJournal.State.SIGNED),
				result.states);
		assertTrue(result.anySent());
		byte[] hash = result.txHashes().get(0);
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		f.store.failAfter = -1;
		reason(EthWalletException.Reason.QUEUED_SEND_PENDING, f::prepareEth);

		EthSendPlan cancel = f.wallet.prepareCancel(hash);
		assertEquals(plan.firstNonce(), cancel.firstNonce());
		f.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		f.wallet.send(f.gate, f.gate.authorize(cancel, null), cancel);
		assertEquals(2, f.source.broadcasts.size());
		f.wallet.poll();
		assertEquals(2, f.source.broadcasts.size());
		assertEquals(EthJournal.State.SIGNED, f.journal().find(hash).state);
		assertFalse(f.journal().hasQueued());
		f.prepareEth();

		EthFixture g = new EthFixture();
		EthSendPlan p = g.prepareEth();
		EthSendGate.Authorization a = g.gate.authorize(p, null);
		g.source.outcome = EthChainSource.Broadcast.Outcome.NOT_SENT;
		g.store.failAfter = g.store.writes + 1;
		byte[] queued = g.wallet.send(g.gate, a, p).txHashes().get(0);
		g.store.failAfter = -1;
		g.source.outcome = EthChainSource.Broadcast.Outcome.ACCEPTED;
		g.wallet.poll();
		assertEquals(2, g.source.broadcasts.size());
		assertArrayEquals(g.source.broadcasts.get(0),
				g.source.broadcasts.get(1));
		assertEquals(EthJournal.State.SENT, g.journal().find(queued).state);
		g.prepareEth();
	}

	@Test
	public void twoWalletObjectsNeverLoseEachOthersJournalUpdates()
			throws Exception {
		EthFixture f = new EthFixture();
		EthWallet second = new EthWallet(f.walletId, OWN, f.source,
				new EthJournalStore(f.store), null, BigInteger.valueOf(500),
				f.wall::get);
		java.util.concurrent.CountDownLatch inBroadcast =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch release =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch polled =
				new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicBoolean once =
				new java.util.concurrent.atomic.AtomicBoolean();
		f.source.onBroadcast = () -> {
			if (!once.compareAndSet(false, true)) return;
			inBroadcast.countDown();
			try {
				release.await();
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		};
		EthSendPlan plan = f.prepareEth();
		EthSendGate.Authorization auth = f.gate.authorize(plan, null);
		java.util.concurrent.atomic.AtomicReference<Exception> failure =
				new java.util.concurrent.atomic.AtomicReference<>();
		Thread sender = new Thread(() -> {
			try {
				f.wallet.send(f.gate, auth, plan);
			} catch (Exception e) {
				failure.set(e);
			}
		});
		sender.start();
		assertTrue(inBroadcast.await(10, java.util.concurrent.TimeUnit.SECONDS));
		Thread poller = new Thread(() -> {
			try {
				second.poll();
			} catch (Exception e) {
				failure.set(e);
			}
			polled.countDown();
		});
		poller.start();
		assertFalse(polled.await(300,
				java.util.concurrent.TimeUnit.MILLISECONDS));
		release.countDown();
		sender.join(10_000);
		poller.join(10_000);
		assertNull(failure.get());
		assertEquals(1, f.source.broadcasts.size());
		EthJournal.Record r = f.journal().find(
				Keccak.hash(f.source.broadcasts.get(0)));
		assertNotNull(r);
		assertEquals(EthJournal.State.SENT, r.state);
	}

	@Test
	public void pendingSendsCountAgainstTheBalance() throws Exception {
		EthFixture f = new EthFixture();
		BigInteger half = ETH.divide(BigInteger.valueOf(2));
		EthSendPlan p0 = f.wallet.prepare(f.eth(half), null, "USD");
		f.wallet.send(f.gate, f.gate.authorize(p0, null), p0);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS,
				() -> f.wallet.prepare(f.eth(half), null, "USD"));
		f.wallet.prepare(f.eth(ETH.divide(BigInteger.TEN)), null, "USD");

		EthFixture g = new EthFixture();
		g.source.estimate = BigInteger.valueOf(50_000);
		BigInteger dai = ETH.multiply(BigInteger.TEN);
		g.source.tokenBalance(EthTokens.DAI, OWN, dai);
		EthSendPlan p = g.wallet.prepare(g.token(WalletBalanceCache.Asset.DAI,
				BigInteger.valueOf(6).multiply(ETH)), null, "USD");
		g.wallet.send(g.gate, g.gate.authorize(p, null), p);
		reason(EthWalletException.Reason.INSUFFICIENT_FUNDS, () ->
				g.wallet.prepare(g.token(WalletBalanceCache.Asset.DAI,
						BigInteger.valueOf(5).multiply(ETH)), null, "USD"));
		g.wallet.prepare(g.token(WalletBalanceCache.Asset.DAI,
				BigInteger.valueOf(4).multiply(ETH)), null, "USD");
	}

	@Test
	public void storedAddressIsVerifiedAndDeleteRemovesEverything()
			throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthSettings settings = new EthSettings(store);
		EthJournalStore journals = new EthJournalStore(store);
		String id = EthWalletSetup.create(store, settings, "Main",
				EthFakeStore.WORDS.toCharArray(), "pw".toCharArray(), null);
		assertEquals(OWN, EthWalletSetup.verifiedAddress(store, settings, id,
				"pw".toCharArray()));
		char[] loaded = store.handedOut.get(store.handedOut.size() - 1);
		assertArrayEquals(new char[loaded.length], loaded);
		try {
			EthWalletSetup.verifiedAddress(store, settings, id,
					"no".toCharArray());
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.WRONG_PASSWORD, e.reason());
		}
		settings.saveWallet(id, "Main", DEST, null);
		try {
			EthWalletSetup.verifiedAddress(store, settings, id,
					"pw".toCharArray());
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.ADDRESS_MISMATCH, e.reason());
		}

		journals.writeDurably(id, EthJournal.empty().put(
				EthJournalTest.record(1, 1)));
		assertTrue(journals.writeHistory(id, EthHistory.empty()));
		EthWalletSetup.delete(store, settings, journals, null, id);
		assertTrue(store.wallets.isEmpty());
		assertTrue(store.secrets.isEmpty());
		assertNull(settings.address(id));
		assertFalse(settings.journalExists(id));
		assertEquals(EthJournalStore.Kind.ABSENT, journals.read(id).kind);
	}

	@Test
	public void pricesExistOnlyForDollarsAndEuros() throws Exception {
		EthPrice.Rates rates = EthPrice.Rates.parse("ETH:USD:3000;ETH:EUR:2800");
		assertEquals(new BigDecimal("3000"),
				rates.get(WalletBalanceCache.Asset.ETH, "USD"));
		assertEquals(new BigDecimal("2800"),
				rates.get(WalletBalanceCache.Asset.ETH, "EUR"));
		assertNull(rates.get(WalletBalanceCache.Asset.ETH, "GBP"));
		assertNull(rates.fiatValue(WalletBalanceCache.Asset.ETH, ETH, "CHF"));
	}
}
