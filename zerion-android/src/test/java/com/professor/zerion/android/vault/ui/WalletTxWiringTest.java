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
		assertTrue(btcDetails.contains("txScreens.showDetails(screen);"));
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
		assertTrue(xmrDetails.contains("screen.whenClosed("
				+ "() -> trackedDialogs.remove(screen.dialog));"));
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
	public void everyWalletClosesItsOpenScreensFirstWhenItIsNoLongerLive()
			throws Exception {
		String[][] refresh = {
				{"VaultWalletFragment.java", "private void refreshTxScreen()",
						"txScreens.closeUnlessLive("
								+ "viewModel.walletSessionValid())"},
				{"XmrWalletDetailFragment.java",
						"private void refreshTxScreen(",
						"txScreens.closeUnlessLive(sessionLive())"},
				{"EthWalletDetailFragment.java",
						"private void refreshTxScreen()",
						"txScreens.closeUnlessLive(walletOpen())"}};
		for (String[] r : refresh) {
			String code = read(r[0]);
			String body = body(code, r[1]);
			int close = body.indexOf(r[2]);
			int look = body.indexOf("txScreens.details()");
			assertTrue(r[0], close >= 0 && look > close);
			assertEquals(r[0], 1, count(code, "txScreens.showDetails(screen);"));
			assertEquals(r[0], 1, count(code, "txScreens.showSent(screen,"));
			assertFalse(r[0], code.contains("WalletTxDetailScreen txScreen;"));
		}
		assertTrue(read("VaultWalletFragment.java").contains(
				"txScreens.showSent(screen, this::finishSend);"));
		assertTrue(read("XmrWalletDetailFragment.java").contains(
				"txScreens.showSent(screen, this::finishSend);"));
	}

	@Test
	public void anEthereumWalletThatDrawsNothingStillClosesItsOpenScreens()
			throws Exception {
		String body = body(read("EthWalletDetailFragment.java"),
				"void renderHistory(");
		int guard = body.indexOf("if (drawsNothing()) {");
		int refresh = body.indexOf("refreshTxScreen();");
		assertTrue(guard >= 0 && refresh > guard);
		assertTrue(body.indexOf("return;", refresh) > refresh);
		assertTrue(refresh
				< body.indexOf("historyContainer.removeAllViews();"));
	}

	@Test
	public void theFragmentsLetGoOfTheirScreensAndRowsWithTheirView()
			throws Exception {
		String btc = read("VaultWalletFragment.java");
		assertEquals(1, count(btc, "txScreens.forget();"));
		String btcGone = body(btc, "public void onDestroyView()");
		assertTrue(btcGone.contains("txScreens.forget();"));
		assertTrue(btcGone.contains("shownHistory = null;"));
		String xmr = read("XmrWalletDetailFragment.java");
		assertEquals(1, count(xmr, "txScreens.forget();"));
		assertTrue(body(xmr, "public void onDestroyView()")
				.contains("txScreens.forget();"));
		String eth = read("EthWalletDetailFragment.java");
		assertEquals(1, count(eth, "txScreens.forget();"));
		assertTrue(body(eth, "private void closeAll()")
				.contains("txScreens.forget();"));
		assertTrue(body(eth, "public void onDestroyView()")
				.contains("closeAll();"));
	}

	@Test
	public void speedUpAndCancelAlwaysReachTheWallet() throws Exception {
		String details = body(read("EthWalletDetailFragment.java"),
				"private void showTxDetails(String key)");
		assertTrue(details.contains("EthTxViews.act(action, shown,"));
		assertFalse(details.contains("replaceable"));
		assertFalse(details.contains("shownRow(shown.key)"));
		assertEquals(1, count(details,
				"viewModel.prepareSpeedUp(walletId, hash);"));
		assertEquals(1, count(details,
				"viewModel.prepareCancel(walletId, hash);"));
		assertEquals(2, count(details, "replace(() -> {"));
		String replace = body(read("EthWalletDetailFragment.java"),
				"private void replace(Runnable ask)");
		assertEquals(1, count(replace, "if (reviewBusy()) return;"));
		assertTrue(replace.indexOf("if (reviewBusy()) return;")
				< replace.indexOf("ask.run();"));
	}

	@Test
	public void theDateAndFeeWordsAreUsedForTheirOwnRowsOnly() throws Exception {
		for (String name : WALLETS) {
			String code = read(name);
			assertFalse(name, code.contains("R.string.wtx_not_known_yet"));
			assertFalse(name, code.contains("R.string.wtx_fee_unknown"));
		}
		for (String name : new String[] {"BtcTxViews.java", "XmrTxViews.java",
				"EthTxViews.java"}) {
			String code = read(name).replaceAll("\\s+", " ");
			int dates = count(code, "R.string.wtx_not_known_yet");
			assertTrue(name, dates >= 1);
			assertFalse(name, code.contains(
					"b.txidNote(ctx.getString(R.string.wtx_not_known_yet"));
			assertFalse(name, code.contains(
					"b.amount(ctx.getString(R.string.wtx_fee_unknown"));
			assertEquals(name, count(code, "R.string.wtx_fee_unknown"),
					count(code, "b.fee(ctx.getString(R.string.wtx_fee_unknown"));
		}
		String btc = read("BtcTxViews.java");
		assertTrue(body(btc, "private static void date(")
				.contains("R.string.wtx_not_known_yet"));
		assertEquals(1, count(btc, "R.string.wtx_not_known_yet"));
		String eth = read("EthTxViews.java");
		assertEquals(1, count(eth, "R.string.wtx_not_known_yet"));
		assertTrue(body(eth, "private static void date(")
				.contains("R.string.wtx_not_known_yet"));
		assertEquals(1, count(eth, "R.string.wtx_txid_not_known_yet"));
		String xmr = read("XmrTxViews.java");
		assertEquals(1, count(xmr, "R.string.wtx_not_known_yet"));
		assertTrue(xmr.replaceAll("\\s+", " ").contains("b.date(tx.timestamp"
				+ " > 0 ? WalletTxView.dateTime(tx.timestamp * 1000L)"
				+ " : ctx.getString(R.string.wtx_not_known_yet));"));
	}

	@Test
	public void theBitcoinDateLoadIsBoundToTheSessionItBelongsTo()
			throws Exception {
		String vm = read("VaultViewModel.java");
		String note = body(vm, "private void noteTxTimes(BtcWallet w,");
		int taken = note.indexOf("long at = btcDates.generation();");
		int checked = note.indexOf("openBtc != w");
		int loaded = note.indexOf("btcDates.load(at,");
		assertTrue(taken >= 0 && checked > taken && loaded > checked);
		assertTrue(note.contains("publishBtcDates(at);"));
		String publish = body(vm, "private void publishBtcDates(long at)");
		assertTrue(publish.contains("btcDates.generation() != at"));
		assertTrue(publish.contains(
				"btcTxDates.postValue(WalletTxDates.NONE);"));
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

	@Test
	public void anOpenEthereumReceiptLooksForTheRowThatReplacedIt()
			throws Exception {
		String body = body(read("EthWalletDetailFragment.java"),
				"private void refreshTxScreen()");
		int own = body.indexOf("shownRow(screen.key())");
		int next = body.indexOf("EthTxViews.successor(screen.key(),");
		int update = body.indexOf("screen.update(tx);");
		assertTrue(own >= 0 && next > own && update > next);
		assertTrue(body.contains("if (r == null && walletOpen()) {"));
		int gone = body.indexOf(
				"if (r == null && EthTxViews.gone(screen.key(), rows)) {");
		int close = body.indexOf("screen.close();", gone);
		int leave = body.indexOf("return;", close);
		assertTrue(gone > next && close > gone && leave > close
				&& update > leave);
		assertTrue(body.substring(gone, leave).split("\\n").length <= 3);
	}
}
