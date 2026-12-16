package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BtcWalletSettingsTest {

	private final InMemoryVault vault;
	private final WalletStore store;
	private final BtcWalletSettings settings;

	public BtcWalletSettingsTest() throws Exception {
		vault = new InMemoryVault();
		store = new WalletStore(vault.manager);
		settings = new BtcWalletSettings(store);
	}

	@Test
	public void anAbsentDocumentReadsAsEmpty() throws Exception {
		assertNull(settings.readIfPresent());
		assertEquals(0, settings.read().length());
		assertEquals("USD", settings.currency());
		assertEquals(0, settings.receiveIndex("w"));
		assertEquals("fallback", settings.displayName("w", "fallback"));
		assertEquals(0, settings.privacy("w").length());
		assertTrue(settings.pendingLog("w").all().isEmpty());
	}

	@Test
	public void indexesOnlyEverRise() throws Exception {
		settings.raiseReceiveIndex("w", 4);
		settings.raiseReceiveIndex("w", 2);
		settings.raiseChangeIndex("w", 1);
		assertEquals(4, settings.receiveIndex("w"));
		assertEquals(1, settings.changeIndex("w"));
		String stored = vault.list().get(0).name;
		settings.raiseReceiveIndex("w", 4);
		assertEquals("an index that does not rise is not written",
				stored, vault.list().get(0).name);
		settings.raiseReceiveIndex("w", 5);
		assertFalse(stored.equals(vault.list().get(0).name));
		settings.raiseReceiveIndex("w", 4);
		JSONObject o = settings.read();
		o.getJSONObject("recv").put("w", -7);
		settings.write(o);
		assertEquals(0, settings.receiveIndex("w"));
	}

	@Test
	public void walletRecordsMoveAndDropTogether()
			throws Exception {
		JSONObject o = new JSONObject();
		for (String section : new String[] {"privacy", "recv", "pending",
				"btc", "chg"}) {
			o.put(section, new JSONObject().put("old", section)
					.put("other", 1));
		}
		settings.write(o);
		settings.moveWalletRecords("old", "new");
		JSONObject moved = settings.read();
		for (String section : new String[] {"privacy", "recv", "pending",
				"btc", "chg"}) {
			assertEquals(section, moved.getJSONObject(section)
					.getString("new"));
			assertFalse(moved.getJSONObject(section).has("old"));
			assertEquals(1, moved.getJSONObject(section).getInt("other"));
		}
		settings.removeWalletRecords("new");
		settings.removeWalletRecords("old");
		JSONObject removed = settings.read();
		for (String section : new String[] {"privacy", "recv", "pending",
				"btc", "chg"}) {
			assertEquals("{\"other\":1}",
					removed.getJSONObject(section).toString());
		}
	}

	@Test
	public void concurrentWritersDoNotLoseUpdates() throws Exception {
		int threads = 4;
		int rounds = 25;
		CountDownLatch start = new CountDownLatch(1);
		CountDownLatch done = new CountDownLatch(threads);
		List<Throwable> errors =
				Collections.synchronizedList(new ArrayList<>());
		for (int t = 0; t < threads; t++) {
			String id = "w" + t;
			int kind = t;
			new Thread(() -> {
				try {
					start.await();
					for (int i = 1; i <= rounds; i++) {
						int n = i;
						if (kind == 0) settings.raiseReceiveIndex(id, n);
						else if (kind == 1) settings.raiseChangeIndex(id, n);
						else if (kind == 2) {
							settings.mutatePrivacy(id, w -> w.put("n", n));
						} else {
							settings.saveDisplayName(id, "name" + n);
						}
					}
				} catch (Throwable e) {
					errors.add(e);
				} finally {
					done.countDown();
				}
			}).start();
		}
		start.countDown();
		assertTrue(done.await(120, TimeUnit.SECONDS));
		assertTrue(errors.toString(), errors.isEmpty());
		assertEquals(rounds, settings.receiveIndex("w0"));
		assertEquals(rounds, settings.changeIndex("w1"));
		assertEquals(rounds, settings.privacy("w2").getInt("n"));
		assertEquals("name" + rounds, settings.displayName("w3", ""));
	}

	@Test
	public void pendingEntriesKeepTheirShapeAndOrder() throws Exception {
		PendingLog log = settings.pendingLog("w");
		long now = System.currentTimeMillis();
		log.put(new PendingTx("a", "ta", "aa", Collections.singletonList(
				"x:0"), PendingTx.BROADCASTING, now, -5L));
		log.put(new PendingTx("b", "tb", "bb", Collections.emptyList(),
				PendingTx.SENT, now, 7L));
		JSONArray arr = settings.read().getJSONObject("pending")
				.getJSONArray("w");
		assertEquals(2, arr.length());
		assertEquals("a", arr.getJSONObject(0).getString("id"));
		assertEquals("b", arr.getJSONObject(1).getString("id"));
		assertTrue(settings.pendingLog("other").all().isEmpty());
		List<PendingTx> all = log.all();
		assertEquals(-5L, all.get(0).netSat);
		assertEquals(Collections.singletonList("x:0"), all.get(0).outpoints);
	}

	@Test
	public void cachedPriceAndCurrencyRoundTrip() throws Exception {
		settings.saveCurrency("CHF");
		assertEquals("CHF", settings.currency());
		BtcPrice.Rates r = BtcPrice.Rates.fromJson(
				"{\"EUR\":40000.0,\"USD\":45000.0}");
		long before = System.currentTimeMillis();
		settings.saveRates(r);
		BtcWalletSettings.CachedPrice cached = settings.cachedPrice();
		assertEquals(r.toJson(), cached.ratesJson);
		assertTrue(cached.at >= before);
		assertEquals("CHF", settings.read().getString("currency"));
	}

	@Test
	public void aBroadcastingRecordSurvivesARestartAndHoldsItsCoins()
			throws Exception {
		String mnemonic = "abandon abandon abandon abandon abandon abandon "
				+ "abandon abandon abandon abandon abandon about";
		String tx0 = "2".repeat(64);
		settings.pendingLog("walletA").put(new PendingTx("p1", "7".repeat(64),
				"00", java.util.Collections.singletonList(tx0 + ":0"),
				PendingTx.BROADCASTING, System.currentTimeMillis(), -100000));
		BtcWalletSettings restarted =
				new BtcWalletSettings(new WalletStore(vault.manager));
		PendingLog log = restarted.pendingLog("walletA");
		assertEquals(PendingTx.BROADCASTING, log.allOrThrow().get(0).state);
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(mnemonic, 0, 0), tx0, 0, 100000);
		BtcWallet w = new BtcWallet(mnemonic.toCharArray(), 0, 9999, "host",
				50001, "walletA", new FakeElectrum.RecordingFactory(e),
				(url, tag) -> null);
		BtcWallet.ScanResult before = w.scan();
		assertEquals(100000, before.balanceSat);
		w.setPendingLog(log);
		String dest = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
		java.io.IOException amount = org.junit.Assert.assertThrows(
				java.io.IOException.class, () -> w.planSend(before, dest, 40000,
						2.0, false, null, false));
		assertEquals(BtcWallet.ERR_INSUFFICIENT, amount.getMessage());
		java.io.IOException max = org.junit.Assert.assertThrows(
				java.io.IOException.class, () -> w.planSend(before, dest, 0,
						2.0, true, null, false));
		assertEquals(BtcWallet.ERR_NO_COINS, max.getMessage());
		BtcWallet.ScanResult fresh = w.scan();
		assertEquals("a fresh scan holds the coins too", 0, fresh.balanceSat);
		assertEquals(100000, fresh.heldSat);
	}

	@Test
	public void theMissCountSurvivesARestart() throws Exception {
		String mnemonic = "abandon abandon abandon abandon abandon abandon "
				+ "abandon abandon abandon abandon abandon about";
		String tx0 = "2".repeat(64);
		long start = 10_000_000L;
		settings.pendingLog("walletA").put(new PendingTx("p1", "7".repeat(64),
				"00", Collections.singletonList(tx0 + ":0"),
				PendingTx.POSSIBLY_SENT, start, -100000));
		FakeElectrum e = new FakeElectrum();
		e.addUtxo(TestKeys.scriptHash(mnemonic, 0, 0), tx0, 0, 100000);
		long[] now = {start + 25L * 60 * 60 * 1000};
		BtcWallet first = new BtcWallet(mnemonic.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("host:50001"),
				ElectrumEndpoint.parse("host:50001"), "walletA",
				new FakeElectrum.RecordingFactory(e), (url, tag) -> null);
		first.setPendingLog(settings.pendingLog("walletA"));
		first.setClock(() -> now[0]);
		long seen = now[0];
		first.scan();
		now[0] += 11 * 60 * 1000;
		first.scan();
		first.close();
		PendingLog log = new BtcWalletSettings(new WalletStore(vault.manager))
				.pendingLog("walletA");
		PendingTx kept = log.allOrThrow().get(0);
		assertEquals(2, kept.misses);
		assertEquals(now[0], kept.lastMissAt);
		assertEquals(seen, kept.firstMissAt);
		assertEquals(seen, kept.firstSeenAt);
		BtcWallet second = new BtcWallet(mnemonic.toCharArray(), 0, 9999,
				ElectrumEndpoint.parse("host:50001"),
				ElectrumEndpoint.parse("host:50001"), "walletA",
				new FakeElectrum.RecordingFactory(e), (url, tag) -> null);
		second.setPendingLog(log);
		second.setClock(() -> now[0]);
		second.scan();
		assertEquals("a rescan right after the restart is not a miss", 2,
				log.allOrThrow().get(0).misses);
		now[0] += 11 * 60 * 1000;
		second.scan();
		assertEquals("three misses are not a day", PendingTx.POSSIBLY_SENT,
				log.allOrThrow().get(0).state);
		now[0] = seen + 24L * 60 * 60 * 1000;
		second.scan();
		assertEquals(PendingTx.FAILED, log.allOrThrow().get(0).state);
	}

	@Test
	public void theAcceptingHostIsKeptAfterARestart() throws Exception {
		settings.pendingLog("walletA").put(new PendingTx("p1", "7".repeat(64),
				"00", Collections.singletonList("8".repeat(64) + ":1"),
				PendingTx.SENT, 5L, -100000).withHost("a.example:50002"));
		PendingTx read = new BtcWalletSettings(new WalletStore(vault.manager))
				.pendingLog("walletA").allOrThrow().get(0);
		assertEquals("a.example:50002", read.broadcastHost);
		assertEquals("a.example:50002", read.withState(PendingTx.FAILED)
				.observedAt(9L).withMiss(10L).abandon().broadcastHost);
	}

	@Test
	public void aSilentPaymentRecordKeepsItsMarkAfterARestart()
			throws Exception {
		settings.pendingLog("walletA").put(new PendingTx("p1", "7".repeat(64),
				"00", Collections.singletonList("8".repeat(64) + ":1"),
				PendingTx.POSSIBLY_SENT, 5L, -100000, true,
				Collections.singletonList("9".repeat(64))));
		settings.pendingLog("walletA").put(new PendingTx("p2", "6".repeat(64),
				"00", Collections.singletonList("5".repeat(64) + ":0"),
				PendingTx.SENT, 6L, -1000));
		List<PendingTx> read = new BtcWalletSettings(
				new WalletStore(vault.manager)).pendingLog("walletA")
				.allOrThrow();
		assertEquals(2, read.size());
		PendingTx silent = read.get(0).id.equals("p1") ? read.get(0)
				: read.get(1);
		PendingTx regular = silent == read.get(0) ? read.get(1) : read.get(0);
		assertTrue(silent.silent);
		assertEquals(Collections.singletonList("9".repeat(64)),
				silent.inputScripts);
		assertTrue(silent.withState(PendingTx.SENT).silent);
		assertEquals(silent.inputScripts,
				silent.withState(PendingTx.SENT).inputScripts);
		assertFalse(regular.silent);
		assertTrue(regular.inputScripts.isEmpty());
	}
}
