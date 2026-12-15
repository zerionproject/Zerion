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
				BigInteger.ONE, null, null, Collections.singletonList(
						new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
								WalletBalanceCache.Asset.USDT, BigInteger.TEN,
								look, EthJournalTest.hash(5), 0,
								BigInteger.ONE, BigInteger.ONE)));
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
		assertEquals(BigInteger.valueOf(1001), rows.get(0).fromBlock);
		assertEquals(BigInteger.valueOf(1050), rows.get(0).block);
		assertNull(rows.get(0).counterparty);
	}

	@Test
	public void malformedLogsLeaveHistoryUntouched() throws Exception {
		EthFixture f = new EthFixture();
		f.wallet.verifyTokens();
		f.source.logs.add(new EthChainSource.Log(OTHER, Arrays.asList(
				EthTokens.transferTopic(), Abi.addressWord(OTHER),
				Abi.addressWord(OWN)), FakeChainSource.word(5),
				EthJournalTest.hash(1), 0, BigInteger.valueOf(700)));
		f.wallet.poll();
		EthHistory h = f.journals.readHistory(f.walletId);
		assertNotNull(h);
		assertNull(h.scannedTo);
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
		assertNull(fresh.get(WalletBalanceCache.Asset.USDC));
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
}
