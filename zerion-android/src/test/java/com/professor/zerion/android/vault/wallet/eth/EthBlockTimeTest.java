package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static com.professor.zerion.android.vault.wallet.eth.EthNetFake.filled;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class EthBlockTimeTest {

	private static final String WALLET = "wallet-time-0123";
	private static final long TIME = 1_700_000_000L;

	private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
	private final EthEndpointConfig.Health health =
			new EthEndpointConfig.Health();
	private final EthNetFake.Node a = new EthNetFake.Node();
	private final EthNetFake.Node b = new EthNetFake.Node();
	private final EthNetFake.Node f = new EthNetFake.Node();
	private final EthNetFake net = new EthNetFake()
			.on(cfg.readAEndpoint().url, a)
			.on(cfg.readBEndpoint().url, b)
			.on(EthEndpointConfig.defaultReads().get(2).url, f);

	private EthCrossCheck check() {
		EthCrossCheck c = EthCrossCheck.forPlan(cfg.readPlan(health), net,
				WALLET, health);
		assertNotNull(c);
		c.chainIds();
		return c;
	}

	private EthNetworkSource source() {
		return new EthNetworkSource(WALLET, () -> cfg, () -> health, net,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				EthFeeGuard.inMemory());
	}

	private int blockReads() {
		int n = 0;
		synchronized (net) {
			for (EthNetFake.Call c : net.calls) {
				if (c.body.contains("eth_getBlockByNumber")) n++;
			}
		}
		return n;
	}

	@Test
	public void twoSourcesThatAgreeGiveTheBlockTime() throws Exception {
		EthCrossCheck.Outcome<Long> o = check().blockTime(900);
		assertTrue(o.agreed());
		assertEquals(Long.valueOf(TIME), o.value);
		assertEquals(2, blockReads());
		assertEquals(TIME, source().blockTime(BigInteger.valueOf(900)));
	}

	@Test
	public void aTimeOnlyOneSourceGivesIsNotUsed() {
		b.blockTimestamp = TIME + 60;
		EthCrossCheck.Outcome<Long> o = check().blockTime(900);
		assertFalse(o.agreed());
		assertNull(o.value);
		assertEquals(Arrays.asList(TIME, TIME + 60), o.perSource);
		assertThrows(EthSourceException.class,
				() -> source().blockTime(BigInteger.valueOf(900)));
	}

	@Test
	public void sourcesOnDifferentBlocksDoNotAgreeOnATime() {
		b.blockHash = filled(32, 0x22);
		EthCrossCheck.Outcome<Long> o = check().blockTime(900);
		assertFalse(o.agreed());
		assertNull(o.value);
		assertThrows(EthSourceException.class,
				() -> source().blockTime(BigInteger.valueOf(900)));
	}

	@Test
	public void sourcesThatAreDownLeaveTheDateUnknown() {
		b.down = true;
		f.down = true;
		EthCrossCheck.Outcome<Long> o = check().blockTime(900);
		assertFalse(o.agreed());
		assertNull(o.value);
	}

	@Test
	public void aSourceThatGivesNoTimeLeavesTheDateUnknown() {
		EthCrossCheck c = check();
		b.blockTimestamp = 0;
		EthCrossCheck.Outcome<Long> o = c.blockTime(900);
		assertFalse(o.agreed());
		assertNull(o.value);
	}

	private static EthFixture fixture() {
		EthFixture f = new EthFixture();
		f.source.tokenBalance(EthTokens.DAI, OWN, BigInteger.ZERO);
		f.source.tokenBalance(EthTokens.USDT, OWN, BigInteger.ZERO);
		return f;
	}

	@Test
	public void theWalletReadsABlockTimeOnceAndKeepsItWithItsHistory()
			throws Exception {
		EthFixture f = fixture();
		f.source.blockTimes.put(BigInteger.valueOf(900), TIME);
		f.wallet.refreshBalances();
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(900)));
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(900)));
		assertEquals(Collections.singletonList(BigInteger.valueOf(900)),
				f.source.blockTimeReads);
		assertEquals(Long.valueOf(TIME),
				f.journals.readBlockTimes(f.walletId).get(900L));
		assertEquals("ZETHT1\n900," + TIME + "\n", new String(
				f.store.secrets.get(f.walletId + "/"
						+ EthJournalStore.TIMES_ITEM),
				StandardCharsets.US_ASCII));
		EthWallet again = new EthWallet(f.walletId, OWN, f.source,
				new EthJournalStore(f.store), null, BigInteger.valueOf(500),
				f.wall::get);
		f.source.blockTimes.clear();
		assertEquals(TIME, again.blockTime(BigInteger.valueOf(900)));
		assertEquals(1, f.source.blockTimeReads.size());
	}

	@Test
	public void aTimeForABlockThatCanStillChangeIsShownButNotKept()
			throws Exception {
		EthFixture f = fixture();
		f.source.blockTimes.put(BigInteger.valueOf(995), TIME);
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(995)));
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
		f.wallet.refreshBalances();
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(995)));
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
		assertEquals(2, f.source.blockTimeReads.size());
		f.source.head = BigInteger.valueOf(1007);
		f.wallet.refreshBalances();
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(995)));
		assertEquals(Long.valueOf(TIME),
				f.journals.readBlockTimes(f.walletId).get(995L));
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(995)));
		assertEquals(3, f.source.blockTimeReads.size());
	}

	@Test
	public void aTimeFromTheFutureOrAFailedReadIsRefused() throws Exception {
		EthFixture f = fixture();
		f.wallet.refreshBalances();
		long now = f.wall.get() / 1000L;
		f.source.blockTimes.put(BigInteger.valueOf(900), now + 3 * 3600L);
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(900)));
		f.source.blockTimes.put(BigInteger.valueOf(900), 0L);
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(900)));
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(901)));
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(-1)));
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
		f.source.blockTimes.put(BigInteger.valueOf(900), now + 3600L);
		assertEquals(now + 3600L,
				f.wallet.blockTime(BigInteger.valueOf(900)));
	}

	@Test
	public void aClosedWalletReadsAndKeepsNothing() throws Exception {
		EthFixture f = fixture();
		f.source.blockTimes.put(BigInteger.valueOf(900), TIME);
		f.wallet.refreshBalances();
		f.wallet.close();
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(900)));
		assertTrue(f.source.blockTimeReads.isEmpty());
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
	}

	@Test
	public void aKeptTimeIsNotHandedOutOnceTheWalletIsClosedOrNotLive()
			throws Exception {
		EthFixture f = fixture();
		assertTrue(f.journals.rememberBlockTime(f.walletId, 900, TIME));
		boolean[] live = {true};
		EthWallet guarded = new EthWallet(f.walletId, OWN, f.source,
				new EthJournalStore(f.store), null, BigInteger.valueOf(500),
				f.wall::get, () -> live[0]);
		assertEquals(TIME, guarded.blockTime(BigInteger.valueOf(900)));
		live[0] = false;
		assertThrows(EthSourceException.class,
				() -> guarded.blockTime(BigInteger.valueOf(900)));
		live[0] = true;
		assertEquals(TIME, guarded.blockTime(BigInteger.valueOf(900)));
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(900)));
		f.wallet.close();
		assertThrows(EthSourceException.class,
				() -> f.wallet.blockTime(BigInteger.valueOf(900)));
		assertTrue(f.source.blockTimeReads.isEmpty());
		assertEquals(Long.valueOf(TIME),
				f.journals.readBlockTimes(f.walletId).get(900L));
	}

	@Test
	public void historyRowsCarryTheHeadAndAKeptBlockTime() throws Exception {
		EthFixture f = fixture();
		f.wallet.verifyTokens();
		f.wallet.poll();
		f.source.head = BigInteger.valueOf(1050);
		f.source.balances.put(OWN, ETH.multiply(BigInteger.valueOf(3)));
		f.wallet.poll();
		f.wallet.refreshBalances();
		List<EthWallet.HistoryRow> rows = f.wallet.history();
		assertEquals(1, rows.size());
		assertEquals(BigInteger.valueOf(1038), rows.get(0).block);
		assertEquals(BigInteger.valueOf(1050), rows.get(0).head);
		assertEquals(0L, rows.get(0).blockTime);
		f.source.blockTimes.put(BigInteger.valueOf(1038), TIME);
		assertEquals(TIME, f.wallet.blockTime(BigInteger.valueOf(1038)));
		assertEquals(TIME, f.wallet.history().get(0).blockTime);
	}

	@Test
	public void anOwnPaymentCarriesItsFeeLimitThenTheFeeItPaid()
			throws Exception {
		EthFixture f = new EthFixture();
		EthWallet.SendResult sent = f.sendEth();
		EthWallet.HistoryRow row = f.wallet.history().get(0);
		assertEquals(EthWallet.HistoryRow.Direction.OUT, row.direction);
		assertNotNull(row.feeCap);
		assertTrue(row.feeCap.signum() > 0);
		assertNull(row.feePaid);
		assertTrue(row.createdAt > 0);
		assertEquals(1, sent.txHashes().size());
	}

	@Test
	public void historyStoredBeforeTimesWereKeptStillLoads() throws Exception {
		EthFixture f = new EthFixture();
		f.sendEth();
		assertNull(f.store.readWalletSecret(f.walletId,
				EthJournalStore.TIMES_ITEM));
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
		EthWallet again = new EthWallet(f.walletId, OWN, f.source,
				new EthJournalStore(f.store), null, BigInteger.valueOf(500),
				f.wall::get);
		List<EthWallet.HistoryRow> rows = again.history();
		assertEquals(1, rows.size());
		assertEquals(0L, rows.get(0).blockTime);
		assertNotNull(f.journal());
	}

	@Test
	public void theTimesItemIgnoresWhatItCannotReadAndStaysBounded() {
		assertTrue(EthJournalStore.parseBlockTimes("").isEmpty());
		assertTrue(EthJournalStore.parseBlockTimes("ZETHH1\n1,2\n").isEmpty());
		Map<Long, Long> some = EthJournalStore.parseBlockTimes(
				"ZETHT1\n900," + TIME + "\nbroken\n-4,5\n901,0\n902,x\n"
						+ "903," + (TIME + 12) + "\n");
		assertEquals(2, some.size());
		assertEquals(Long.valueOf(TIME), some.get(900L));
		assertEquals(Long.valueOf(TIME + 12), some.get(903L));
		assertEquals(some, EthJournalStore.parseBlockTimes(
				EthJournalStore.serializeBlockTimes(some)));
		EthFixture f = new EthFixture();
		for (long i = 1; i <= EthJournalStore.MAX_BLOCK_TIMES + 5; i++) {
			assertTrue(f.journals.rememberBlockTime(f.walletId, i, TIME + i));
		}
		Map<Long, Long> kept = f.journals.readBlockTimes(f.walletId);
		assertEquals(EthJournalStore.MAX_BLOCK_TIMES, kept.size());
		assertNull(kept.get(5L));
		assertEquals(Long.valueOf(TIME + 6), kept.get(6L));
		assertFalse(f.journals.rememberBlockTime("missing", 9, TIME));
		assertFalse(f.journals.rememberBlockTime(f.walletId, 9, 0));
	}

	@Test
	public void timesFollowAWalletThatMovesAndGoWhenItIsRemoved()
			throws Exception {
		EthFixture f = new EthFixture();
		f.sendEth();
		assertTrue(f.journals.rememberBlockTime(f.walletId, 900, TIME));
		String next = f.store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS,
				null);
		f.journals.move(f.walletId, next);
		assertEquals(Long.valueOf(TIME),
				f.journals.readBlockTimes(next).get(900L));
		assertTrue(f.journals.readBlockTimes(f.walletId).isEmpty());
		f.journals.remove(next);
		assertTrue(f.journals.readBlockTimes(next).isEmpty());
	}
}
