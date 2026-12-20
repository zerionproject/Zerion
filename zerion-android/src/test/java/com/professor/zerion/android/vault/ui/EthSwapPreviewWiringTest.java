package com.professor.zerion.android.vault.ui;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EthSwapPreviewWiringTest {

	private static final File UI = new File(
			"src/main/java/com/professor/zerion/android/vault/ui");
	private static final File SWAP = new File(
			"src/main/java/com/professor/zerion/android/vault/wallet/swap");

	private static String read(File dir, String name) throws Exception {
		return new String(Files.readAllBytes(new File(dir, name).toPath()),
				StandardCharsets.UTF_8);
	}

	private static String flat(String text) {
		return text.replaceAll("\\s+", " ");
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
	public void thePreviewAsksForAPriceWithoutAnAddressAndSendsNothing()
			throws Exception {
		String client = body(read(SWAP, "ThorClient.java"),
				"public ThorPreview preview(");
		assertTrue(client.contains("/quote/swap"));
		assertFalse(client.contains("destination"));
		assertFalse(client.contains("tolerance"));
		assertFalse(client.contains("refund"));
		String service = body(read(SWAP, "ThorSwapService.java"),
				"public Preview preview(");
		assertTrue(service.contains("ThorPreview.agreed("));
		assertFalse(service.contains("journal"));
		assertFalse(service.contains("pending"));
		assertFalse(service.contains("destination"));
		assertFalse(service.contains("broadcast"));
		String agreed = body(read(SWAP, "ThorPreview.java"),
				"static ThorPreview agreed(");
		assertTrue(agreed.contains("ThorCrossCheck.AGREEMENT_BPS"));
		assertTrue(agreed.contains("PRICES_DISAGREE"));
	}

	@Test
	public void bothWalletScreensAskOnlyWhileTheirWalletIsOpen()
			throws Exception {
		String eth = read(UI, "EthWalletDetailFragment.java");
		String ethAsk = body(eth, "public long preview(ThorAsset from");
		assertTrue(ethAsk.contains("walletOpen() ? swapModel.preview("));
		assertTrue(ethAsk.contains("PreviewRequest(walletId,"));
		assertTrue(ethAsk.contains(": EthSwapScreens.NO_REQUEST"));
		int taken = eth.indexOf("swapModel.getPreviewed().observe(");
		assertTrue(taken > 0);
		String ethTake = eth.substring(taken, eth.indexOf("});", taken));
		assertTrue(ethTake.contains("form.dialog.isShowing()"));
		assertTrue(ethTake.contains("&& walletOpen()"));
		assertTrue(ethTake.contains("form.previewed(p)"));
		String ethOpen = body(eth, "private void openSwapForm(");
		assertTrue(ethOpen.contains("screen.forget();"));
		assertTrue(ethOpen.contains("swapModel.dropPreviews();"));

		String btc = read(UI, "VaultWalletFragment.java");
		String btcOpen = flat(body(btc, "private void openSwapForm("));
		assertTrue(btcOpen.contains("if (!viewModel.walletSessionValid()) { "
				+ "return EthSwapScreens.NO_REQUEST;"));
		assertTrue(btcOpen.contains("EthSwapScreens.listWallet( "
				+ "openWalletId, targets), from, amount, to)"));
		assertTrue(btcOpen.contains("screen.forget();"));
		assertTrue(btcOpen.contains("swapModel.dropPreviews();"));
		int btcTaken = btc.indexOf("swapModel.getPreviewed().observe(");
		assertTrue(btcTaken > 0);
		String btcTake = btc.substring(btcTaken, btc.indexOf("});", btcTaken));
		assertTrue(btcTake.contains("form.dialog.isShowing()"));
		assertTrue(btcTake.contains("&& viewModel.walletSessionValid()"));

		String model = read(UI, "EthSwapViewModel.java");
		String ask = body(model, "long preview(ThorSwapService.PreviewRequest");
		assertTrue(ask.contains("previewExecutor.execute("));
		assertFalse(ask.contains("busy"));
		assertFalse(ask.contains("synchronized"));
		assertTrue(body(model, "private void onVaultLocked()").contains(
				"previewTickets.incrementAndGet();"));
		assertTrue(body(model, "private void clearData()").contains(
				"previewed.postValue(null);"));
	}

	@Test
	public void theHistoryOpensFromBothWalletScreensAndClosesWithThem()
			throws Exception {
		String eth = read(UI, "EthWalletDetailFragment.java");
		assertTrue(body(eth, "private void showSwapHistory(").contains(
				"EthSwapHistory.open(requireContext(),"));
		assertTrue(body(eth, "private void showSwapHistory(").contains(
				"track(made.dialog).show();"));
		assertTrue(body(eth, "private void showSwapHistory(").contains(
				"if (walletOpen()) swapModel.refreshStatus(walletId);"));
		assertTrue(body(eth, "private void showSwapResult(").contains(
				"this::requestSwapHistory"));
		assertTrue(flat(eth).contains(".action(R.drawable.hm_ic_clock, "
				+ "R.string.eth_sw9_history, this::requestSwapHistory)"));
		assertFalse(eth.contains("EthSwapScreens.history("));

		String btc = read(UI, "VaultWalletFragment.java");
		String ask = body(btc, "private void requestSwapHistory()");
		assertTrue(ask.contains("id == null || !viewModel.walletSessionValid()"));
		assertTrue(ask.contains("swapModel.loadBitcoinRecords(id);"));
		String show = body(btc, "private void showSwapHistory(");
		assertTrue(show.contains("EthSwapHistory.open(requireContext(),"));
		assertTrue(show.contains("swapModel.refreshBitcoinStatus(id);"));
		assertTrue(show.contains("track(made.dialog).show();"));
		String close = body(btc, "private void closeSwapScreens()");
		assertTrue(close.contains("swapHistoryAsked = false;"));
		assertTrue(close.contains("if (h != null) h.close();"));
		assertTrue(body(btc, "private void leaveSection()").contains(
				"closeSwapScreens();"));
		assertTrue(body(btc, "private void onSwapOutcome(").contains(
				"this::requestSwapHistory"));
		assertTrue(flat(btc).contains("sheet.action(R.drawable.hm_ic_clock, "
				+ "R.string.eth_sw9_history, this::requestSwapHistory);"));

		String service = read(SWAP, "ThorSwapService.java");
		String records = body(service,
				"public List<SwapJournal.Record> bitcoinRecords(");
		assertTrue(records.indexOf("requireSection();") >= 0);
		assertTrue(records.lastIndexOf("requireSection();")
				> records.indexOf("readJournal(holder)"));
		assertTrue(records.contains("fromBitcoin(r, bitcoinWalletId)"));
	}
}
