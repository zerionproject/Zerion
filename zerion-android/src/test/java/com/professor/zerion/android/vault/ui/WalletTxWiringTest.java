package com.professor.zerion.android.vault.ui;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WalletTxWiringTest {

	private static final String UI =
			"src/main/java/com/professor/zerion/android/vault/ui/";
	private static final String[] WALLETS = {"VaultWalletFragment.java",
			"XmrWalletDetailFragment.java", "EthWalletDetailFragment.java"};

	private static String read(String name) throws Exception {
		return new String(Files.readAllBytes(new File(UI + name).toPath()),
				StandardCharsets.UTF_8);
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int at = text.indexOf(part); at >= 0;
				at = text.indexOf(part, at + part.length())) {
			n++;
		}
		return n;
	}

	private static String body(String text, String signature) {
		int start = text.indexOf(signature);
		assertTrue(signature, start >= 0);
		int open = text.indexOf('{', start);
		int depth = 0;
		for (int i = open; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return text.substring(start, i + 1);
		}
		throw new AssertionError(signature);
	}

	@Test
	public void everyWalletUsesTheSharedListDetailsAndSentScreen()
			throws Exception {
		for (String name : WALLETS) {
			String code = read(name);
			assertEquals(name, 1, count(code, "WalletTxList.render("));
			assertEquals(name, 1, count(code, "WalletTxDetailScreen.open("));
			assertEquals(name, 1, count(code, "WalletTxSentScreen.open("));
			assertFalse(name, code.contains("R.layout.item_vault_wallet_tx"));
			assertFalse(name, code.contains("R.layout.dialog_xmr_tx_detail"));
			assertFalse(name, code.contains(
					"R.layout.fragment_xmr_send_result"));
		}
		File layouts = new File("src/main/res/layout");
		for (String gone : new String[] {"item_vault_wallet_tx.xml",
				"dialog_xmr_tx_detail.xml", "fragment_xmr_send_result.xml",
				"xr_row_txid.xml"}) {
			assertFalse(gone, new File(layouts, gone).exists());
		}
	}

	@Test
	public void theSharedScreensCloseWithTheWalletTheyBelongTo()
			throws Exception {
		String btc = read("VaultWalletFragment.java");
		String btcDetails = body(btc,
				"private void showTxDetailDialog(String txid)");
		assertTrue(btcDetails.contains("track(screen.dialog).show();"));
		assertTrue(btcDetails.contains(
				"return isAdded() && viewModel.walletSessionValid();"));
		String btcSent = body(btc, "private void showSendResult(");
		assertTrue(btcSent.contains("swapSendDialog(screen.dialog);"));
		assertTrue(btcSent.contains(
				"return isAdded() && viewModel.walletSessionValid();"));
		String xmr = read("XmrWalletDetailFragment.java");
		assertTrue(body(xmr, "private boolean sessionLive()")
				.contains(".moneroSessionValid();"));
		String xmrDetails = body(xmr,
				"private void showTxDetails(String txid)");
		assertTrue(xmrDetails.contains("trackedDialogs.add(screen.dialog);"));
		assertTrue(xmrDetails.contains("return sessionLive();"));
		String xmrSent = body(xmr, "private void showSendResult(");
		assertTrue(xmrSent.contains("swapSendDialog(screen.dialog);"));
		assertTrue(xmrSent.contains("return sessionLive();"));
		String eth = read("EthWalletDetailFragment.java");
		String ethDetails = body(eth,
				"private void showTxDetails(String key)");
		assertTrue(ethDetails.contains("track(screen.dialog).show();"));
		assertTrue(ethDetails.contains("return isAdded() && walletOpen();"));
		String ethSent = body(eth,
				"private void showResult(EthViewModel.Sent s)");
		assertTrue(ethSent.contains("track(screen.dialog).show();"));
		assertTrue(ethSent.contains("return isAdded() && walletOpen();"));
	}

	@Test
	public void theSharedViewsHoldNoWalletAndReachNoNetwork()
			throws Exception {
		for (String name : new String[] {"WalletTxView.java",
				"WalletTxRows.java", "WalletTxList.java",
				"WalletTxDetailScreen.java", "WalletTxSentScreen.java",
				"WalletTxDates.java"}) {
			String code = read(name);
			assertFalse(name, code.contains("VaultManager"));
			assertFalse(name, code.contains("WalletStore"));
			assertFalse(name, code.contains("SharedPreferences"));
			assertFalse(name, code.contains("java.net."));
			assertFalse(name, code.contains("ClipboardManager"));
		}
		assertTrue(read("WalletTxRows.java").contains(
				"SecureClipboard.copy(ctx, clipLabel, copied);"));
	}
}
