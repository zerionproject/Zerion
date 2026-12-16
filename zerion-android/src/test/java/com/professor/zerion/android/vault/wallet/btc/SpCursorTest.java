package com.professor.zerion.android.vault.wallet.btc;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;

public class SpCursorTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String ORACLE = "https://oracle.example.org";

	private static BtcWallet wallet(SilentPaymentScanner.Fetcher fetcher) {
		BtcWallet w = new BtcWallet(MNEMONIC.toCharArray(), 0, 9999, "host", 50001, "walletA",
				new FakeElectrum.RecordingFactory(new FakeElectrum()), fetcher);
		w.setSilentPaymentsEnabled(true);
		return w;
	}

	@Test
	public void cursorReachesTipWhenEveryBlockScans() throws IOException {
		SilentPaymentScanner.Fetcher ok = (url, tag) -> {
			if (url.contains("block-height")) {
				return "{\"block_height\":800005}";
			}
			return "[]";
		};
		BtcWallet.SpScanResult r =
				wallet(ok).scanSilentPayments(ORACLE, 800000, 100);
		assertEquals(800005, r.scannedTo);
		assertTrue(r.found.isEmpty());
	}

	@Test
	public void midScanFailureFailsClosedAndDoesNotAdvance() {
		SilentPaymentScanner.Fetcher flaky = (url, tag) -> {
			if (url.contains("block-height")) {
				return "{\"block_height\":800005}";
			}
			if (url.contains("/tweaks/800003")) {
				return null;
			}
			return "[]";
		};
		assertThrows(IOException.class, () ->
				wallet(flaky).scanSilentPayments(ORACLE, 800000, 100));
	}

	@Test
	public void unreachableOracleThrows() {
		SilentPaymentScanner.Fetcher down = (url, tag) -> null;
		assertThrows(IOException.class, () ->
				wallet(down).scanSilentPayments(ORACLE, 800000, 100));
	}

	@Test
	public void aLockDuringTheScanStopsAtTheNextBlock() {
		BtcWallet[] ref = {null};
		int[] blocks = {0};
		SilentPaymentScanner.Fetcher fetcher = (url, tag) -> {
			if (url.contains("block-height")) {
				return "{\"block_height\":800005}";
			}
			blocks[0]++;
			ref[0].close();
			return "[]";
		};
		ref[0] = wallet(fetcher);
		IOException thrown = assertThrows(IOException.class,
				() -> ref[0].scanSilentPayments(ORACLE, 800000, 100));
		assertEquals(BtcWallet.ERR_WALLET_CLOSED, thrown.getMessage());
		assertEquals("no block is read after the lock", 1, blocks[0]);
	}

	@Test
	public void aBlockStopsBeforeItsOutputsWhenTheWalletCloses() {
		java.util.List<String> urls = new java.util.ArrayList<>();
		SilentPaymentScanner.Fetcher fetcher = (url, tag) -> {
			urls.add(url);
			if (url.contains("/tweaks/")) {
				return "[\"02" + "11".repeat(32) + "\"]";
			}
			return "[]";
		};
		IOException thrown = assertThrows(IOException.class,
				() -> SilentPaymentScanner.scanBlock(ORACLE, 800000,
						new byte[32], new byte[33], "w", fetcher, () -> {
							throw new IOException(BtcWallet.ERR_WALLET_CLOSED);
						}));
		assertEquals(BtcWallet.ERR_WALLET_CLOSED, thrown.getMessage());
		assertEquals(1, urls.size());
		assertTrue(urls.get(0).contains("/tweaks/"));
	}

	@Test
	public void anOpenWalletReadsTheOutputsOfABlock() throws IOException {
		java.util.List<String> urls = new java.util.ArrayList<>();
		SilentPaymentScanner.Fetcher fetcher = (url, tag) -> {
			urls.add(url);
			if (url.contains("/tweaks/")) {
				return "[\"02" + "11".repeat(32) + "\"]";
			}
			return "[]";
		};
		int[] checks = {0};
		SilentPaymentScanner.scanBlock(ORACLE, 800000, new byte[32],
				new byte[33], "w", fetcher, () -> checks[0]++);
		assertEquals(2, urls.size());
		assertTrue(urls.get(1).contains("/utxos/"));
		assertEquals(1, checks[0]);
	}
}
