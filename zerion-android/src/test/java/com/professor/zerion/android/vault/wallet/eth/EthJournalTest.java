package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Collections;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthJournalTest {

	static byte[] hash(int tag) {
		byte[] h = new byte[32];
		h[0] = (byte) tag;
		h[31] = (byte) (tag >> 8);
		return h;
	}

	static EthJournal.Record record(int tag, long nonce) {
		EthTx tx = EthTx.mainnet(BigInteger.valueOf(nonce), BigInteger.ONE,
				BigInteger.TEN, BigInteger.valueOf(21_000), DEST,
				BigInteger.valueOf(5), new byte[0]);
		return EthJournal.Record.signed(hash(tag), tx,
				EthJournal.Kind.ETH_TRANSFER, WalletBalanceCache.Asset.ETH,
				DEST, BigInteger.valueOf(5), new byte[] {2, 3, 4}, null,
				"0011223344556677", null, 1000);
	}

	@Test
	public void roundTripKeepsEveryField() throws Exception {
		EthJournal.Record a = record(1, 4).unmined(EthJournal.State.SENT, 1001);
		EthJournal.Record b = record(2, 5).included(EthJournal.State.CONFIRMED,
				BigInteger.valueOf(77), hash(9), BigInteger.valueOf(210_000),
				EthJournal.Outcome.SUCCEEDED, 1002);
		EthJournal.Record c = record(3, 4).replacedBy(hash(2),
				BigInteger.valueOf(990), 1003).settled(1004);
		EthJournal.Record d = record(4, 6).unmined(EthJournal.State.SENT, 1001)
				.dropCandidate(BigInteger.valueOf(880), 1005);
		EthJournal j = EthJournal.empty().put(a).put(b).put(c).put(d);
		EthJournal back = EthJournal.fromBytes(j.toBytes());
		assertEquals(j.serialize(), back.serialize());
		EthJournal.Record rb = back.find(hash(2));
		assertNotNull(rb);
		assertEquals(EthJournal.State.CONFIRMED, rb.state);
		assertEquals(BigInteger.valueOf(77), rb.block);
		assertArrayEquals(hash(9), rb.blockHash);
		assertEquals(BigInteger.valueOf(210_000), rb.feePaid);
		assertArrayEquals(new byte[] {2, 3, 4}, back.find(hash(1)).raw());
		assertNull(back.find(hash(3)).raw());
		assertArrayEquals(hash(2), back.find(hash(3)).replacedBy);
		assertFalse(back.find(hash(3)).watched());
		assertEquals(BigInteger.valueOf(880), back.find(hash(4)).watchBlock);
		assertNull(back.find(hash(1)).watchBlock);
		assertEquals(3, back.active().size());
	}

	@Test
	public void malformedJournalsAreRefused() {
		String good = EthJournal.empty().put(record(1, 1)).serialize();
		String[] bad = {
				"", "ZETHJ1", "ZETHJ2\n", good.replace("ETH_TRANSFER", "MINT"),
				good.replace(",SIGNED,", ",LOST,"), good + good.substring(7),
				good.replace("0011223344556677", "zz"),
				good.substring(0, good.length() - 1) + ",x\n",
				good.replace("\n", "\r\n")
		};
		for (String b : bad) {
			try {
				EthJournal.parse(b);
				fail(b);
			} catch (EthDecodeException expected) {
			}
		}
		try {
			EthJournal.fromBytes(new byte[] {'Z', 0, '\n'});
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void localFloorIgnoresOnlyNotSent() {
		EthJournal j = EthJournal.empty().put(record(1, 4))
				.put(record(2, 9).notSent(1001));
		assertEquals(BigInteger.valueOf(5), j.localFloor());
		j = j.put(record(3, 6).dropped(BigInteger.TEN, 1002));
		assertEquals(BigInteger.valueOf(7), j.localFloor());
		assertEquals(BigInteger.ZERO, EthJournal.empty().localFloor());
	}

	@Test
	public void terminalRecordsDropRawBytesAndPruningKeepsActive() {
		EthJournal.Record watched = record(1, 1).dropped(BigInteger.TEN, 2000);
		assertNotNull(watched.raw());
		assertTrue(watched.watched());
		assertNull(watched.settled(2001).raw());
		assertNull(record(1, 1).notSent(2000).raw());
		EthJournal j = EthJournal.empty().put(record(1, 0))
				.put(record(2, 1).dropped(BigInteger.TEN, 1001));
		for (int i = 3; i < EthJournal.MAX_RECORDS + 20; i++) {
			j = j.put(record(i, i).dropped(BigInteger.TEN, 1001)
					.settled(1001));
		}
		assertEquals(EthJournal.MAX_RECORDS, j.records().size());
		assertNotNull(j.find(hash(1)));
		assertTrue(j.find(hash(1)).state.active());
		assertNotNull(j.find(hash(2)));
		assertNull(j.find(hash(3)));
	}

	@Test
	public void storeQuarantinesUnreadableJournals() throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthJournalStore js = new EthJournalStore(store);
		assertEquals(EthJournalStore.Kind.ABSENT, js.read("w").kind);
		js.writeDurably("w", EthJournal.empty().put(record(1, 1)));
		assertEquals(EthJournalStore.Kind.PRESENT, js.read("w").kind);
		store.secrets.put("w/" + EthJournalStore.JOURNAL_ITEM,
				"junk".getBytes());
		EthJournalStore.Status s = js.read("w");
		assertEquals(EthJournalStore.Kind.CORRUPTED, s.kind);
		assertFalse(s.usable());
		assertTrue(store.secrets.containsKey("w/" + EthJournalStore.JOURNAL_ITEM));
	}

	@Test
	public void aMissingJournalIsUnusableOnceOneWasWritten() throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthJournalStore js = new EthJournalStore(store);
		assertTrue(js.read("w").usable());
		js.writeDurably("w", EthJournal.empty().put(record(1, 1)));
		assertTrue(new EthSettings(store).journalExists("w"));
		store.secrets.remove("w/" + EthJournalStore.JOURNAL_ITEM);
		EthJournalStore.Status s = js.read("w");
		assertEquals(EthJournalStore.Kind.CORRUPTED, s.kind);
		assertFalse(s.usable());
		assertEquals(EthJournalStore.Kind.ABSENT, js.read("other").kind);
		store.settings = "{";
		assertFalse(js.read("other").usable());
	}

	@Test
	public void journalHistoryAndSettingsMoveToANewWalletId()
			throws Exception {
		EthFakeStore store = new EthFakeStore();
		EthJournalStore js = new EthJournalStore(store);
		EthSettings settings = new EthSettings(store);
		store.wallets.add(new WalletRecord("old", WalletCoin.ETH, "Main", 1,
				false));
		settings.saveWallet("old", "Main", DEST, BigInteger.valueOf(42));
		EthJournal journal = EthJournal.empty().put(record(1, 1));
		js.writeDurably("old", journal);
		EthHistory history = EthHistory.empty().withStart(BigInteger.ONE);
		assertTrue(js.writeHistory("old", history));
		js.move("old", "new");
		settings.move("old", "new");
		assertTrue(js.read("new").journal.sameAs(journal));
		assertEquals(history.serialize(), js.readHistory("new").serialize());
		assertEquals(DEST, settings.address("new"));
		assertEquals(BigInteger.valueOf(42), settings.startBlock("new"));
		assertTrue(settings.journalExists("new"));
		assertNull(settings.address("old"));
		assertFalse(settings.journalExists("old"));
		assertFalse(store.secrets.containsKey("old/"
				+ EthJournalStore.JOURNAL_ITEM));
		assertFalse(store.secrets.containsKey("old/"
				+ EthJournalStore.HISTORY_ITEM));
		js.move("new", "again");
		js.move("new", "again");
		assertTrue(js.read("again").journal.sameAs(journal));

		js.writeDurably("x", EthJournal.empty().put(record(2, 2)));
		js.writeDurably("y", EthJournal.empty().put(record(3, 3)));
		try {
			js.move("x", "y");
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.STORAGE_FAILED, e.reason());
		}
		assertNotNull(js.read("x").journal.find(hash(2)));
		store.corruptReadBack = true;
		try {
			js.move("x", "z");
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.STORAGE_FAILED, e.reason());
		}
		store.corruptReadBack = false;
		assertNotNull(js.read("x").journal.find(hash(2)));
	}

	@Test
	public void historyRoundTripAndDeduplication() throws Exception {
		EthHistory.Entry in = new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
				WalletBalanceCache.Asset.USDT, BigInteger.TEN, OTHER, hash(4),
				3, BigInteger.valueOf(10), BigInteger.valueOf(10));
		EthHistory.Entry eth = new EthHistory.Entry(EthHistory.Kind.ETH_IN,
				WalletBalanceCache.Asset.ETH, BigInteger.ONE, null, null, -1,
				BigInteger.valueOf(5), BigInteger.valueOf(12));
		EthHistory h = EthHistory.empty().withStart(BigInteger.ONE).advanced(
				BigInteger.valueOf(12), java.util.Arrays.asList(in, eth, in),
				java.util.Collections.emptyMap()).settledEth(
				BigInteger.valueOf(12), BigInteger.valueOf(99),
				BigInteger.ZERO);
		assertEquals(BigInteger.valueOf(99), h.baselineWei);
		assertEquals(2, h.entries().size());
		EthHistory back = EthHistory.fromBytes(h.toBytes());
		assertEquals(h.serialize(), back.serialize());
		assertEquals(BigInteger.valueOf(12), back.scannedTo);
		try {
			EthHistory.parse(h.serialize().replace("TOKEN_IN", "ETH_IN"));
			fail();
		} catch (EthDecodeException expected) {
		}
		try {
			new EthHistory.Entry(EthHistory.Kind.TOKEN_IN,
					WalletBalanceCache.Asset.ETH, BigInteger.ONE, OTHER,
					hash(1), 0, BigInteger.ONE, BigInteger.ONE);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertTrue(EthHistory.empty().entries().isEmpty());
		assertEquals(Collections.emptyList(), EthHistory.empty().entries());
	}
}
