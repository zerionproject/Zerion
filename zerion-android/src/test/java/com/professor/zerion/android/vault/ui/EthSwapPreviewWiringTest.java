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

	private static String upTo(String text, String from, String to) {
		int a = text.indexOf(from);
		assertTrue(from, a >= 0);
		int b = text.indexOf(to, a);
		assertTrue(to, b > a);
		return flat(text.substring(a, b));
	}

	@Test
	public void anOpenSwapFormFollowsLaterBalancesAndOnlyAFreshPrice()
			throws Exception {
		String eth = read(UI, "EthWalletDetailFragment.java");
		assertTrue(flat(eth).contains("if (s != null) s.balances(b); "
				+ "EthSwapScreens.Form form = swapForm; "
				+ "if (form != null && walletOpen()) { "
				+ "form.balances(EthSwapScreens.held(spendable(b))); } });"));
		String ethPrices = body(eth,
				"static EthSwapScreens.Prices swapPrices(");
		assertTrue(ethPrices.contains("EthPrice.Rates rates = f.rates;"));
		assertFalse(ethPrices.contains("lastKnown"));
		assertFalse(ethPrices.contains("ratesFor"));
		String ethOpen = flat(body(eth, "private void openSwapForm("));
		assertTrue(ethOpen.contains(
				"EthSwapScreens.value(f.rates, f.currency, asset, atomic)"));
		assertFalse(ethOpen.contains("lastKnown"));
		assertFalse(ethOpen.contains("ratesFor"));
		assertTrue(upTo(eth, "viewModel.getFiat().observe(", "});")
				.contains("if (form != null) form.prices(swapPrices());"));

		String btc = read(UI, "VaultWalletFragment.java");
		assertTrue(upTo(btc, "viewModel.getBtcBalanceSat().observe(", "});")
				.contains("if (swapping != null) { swapping.balances("
						+ "EthSwapScreens.heldSat( "
						+ "viewModel.swapAvailableSat())); }"));
		String btcOpen = flat(body(btc, "private void openSwapForm("));
		assertTrue(btcOpen.contains("screen.values((asset, sat) -> "
				+ "EthSwapScreens.value(sendRates(), fiatCurrency, sat));"));
		assertTrue(btcOpen.contains("screen.prices(swapPrices());"));
		assertTrue(btcOpen.contains(
				"if (fiatShown && sendRates() == null) viewModel.loadPrice();"));
		assertFalse(btcOpen.contains("(rates,"));
		assertFalse(btc.contains("fiatPrice("));
		assertTrue(body(btc, "private EthSwapScreens.Prices swapPrices()")
				.contains("EthSwapScreens.bitcoinPrices(sendRates(), "
						+ "fiatCurrency);"));
		assertTrue(body(btc, "sendRates() {").contains("PriceAge.forSend("));
		assertTrue(body(btc, "private void refreshSwapPrices()").contains(
				"if (form != null) form.prices(swapPrices());"));
		assertTrue(upTo(btc, "viewModel.getBtcRates().observe(", "});")
				.contains("refreshSwapPrices();"));
		assertTrue(upTo(btc, "viewModel.getWalletCurrency().observe(", "});")
				.contains("refreshSwapPrices();"));
		assertTrue(body(btc, "private void applyFiatShown(").contains(
				"refreshSwapPrices();"));
		assertTrue(flat(body(btc, "private void startPolling()")).contains(
				"if (openWalletId != null) { refreshSwapPrices();"));

		String scan = body(read(UI, "VaultViewModel.java"),
				"private void scanOpenBtc(");
		int noted = scan.indexOf("noteSwappable(w, r);");
		assertTrue(noted > 0);
		assertTrue(noted < scan.indexOf(
				"btcBalanceSat.postValue(r.balanceSat);"));
	}

	@Test
	public void theReviewGetsTheListTheOpenFormOffers() throws Exception {
		String eth = flat(body(read(UI, "EthWalletDetailFragment.java"),
				"private void showSwapReview("));
		assertTrue(eth.contains("? bitcoinWallets : swapWallets()), "
				+ "swapForm.listed(), new EthSwapScreens.ReviewHost() {"));
		String btc = flat(body(read(UI, "VaultWalletFragment.java"),
				"private void showSwapReview("));
		assertTrue(btc.contains("EthSwapScreens.recipientName(r, swapTargets), "
				+ "form.listed(), new EthSwapScreens.ReviewHost() {"));
		String screens = read(UI, "EthSwapScreens.java");
		assertTrue(flat(body(screens, "private static void fillSwap("))
				.contains("pool.setText(EthSwapNames.contractLine(s.to, "
						+ "listed));"));
	}

	@Test
	public void theHistoryOpensFromBothWalletScreensAndClosesWithThem()
			throws Exception {
		String eth = read(UI, "EthWalletDetailFragment.java");
		assertTrue(body(eth, "private void showSwapHistory(").contains(
				"EthSwapHistory.open(requireContext(),"));
		assertTrue(body(eth, "private void showSwapHistory(").contains(
				"track(made.dialog).show();"));
		String ethShow = flat(body(eth, "private void showSwapHistory("));
		assertTrue(ethShow.contains("if (walletOpen()) { swapHistoryAsked.ask( "
				+ "swapModel.refreshStatus(walletId)); }"));
		assertTrue(ethShow.contains("if (swapHistory != made) return; "
				+ "swapHistory = null; swapHistoryAsked.drop();"));
		assertTrue(body(eth, "private void requestSwapHistory()").contains(
				"swapHistoryAsked.ask(swapModel.loadRecords(walletId));"));
		int ethTaken = eth.indexOf("swapModel.getRecords().observe(");
		assertTrue(ethTaken > 0);
		String ethTake = flat(eth.substring(ethTaken,
				eth.indexOf("swapModel.getPreviewed().observe(", ethTaken)));
		assertTrue(ethTake.contains("if (!swapHistoryAsked.takes(answer, "
				+ "walletId, false, walletOpen())) { return; }"));
		assertTrue(ethTake.contains(
				"showError(EthSwapHistory.unreadText(answer.error, false));"));
		int ethFailed = eth.indexOf("swapModel.getError().observe(");
		assertTrue(ethFailed > 0);
		assertFalse(eth.substring(ethFailed, eth.indexOf(
				"swapModel.getSettings().observe(", ethFailed))
				.contains("swapHistory"));
		assertFalse(eth.contains("swapHistoryRequested"));
		assertTrue(body(eth, "private void showSwapResult(").contains(
				"this::requestSwapHistory"));
		assertTrue(flat(eth).contains(".action(R.drawable.hm_ic_clock, "
				+ "R.string.eth_sw9_history, this::requestSwapHistory)"));
		assertFalse(eth.contains("EthSwapScreens.history("));

		String btc = read(UI, "VaultWalletFragment.java");
		String ask = body(btc, "private void requestSwapHistory()");
		assertTrue(ask.contains("id == null || !viewModel.walletSessionValid()"));
		assertTrue(ask.contains(
				"swapHistoryAsked.ask(swapModel.loadBitcoinRecords(id));"));
		String show = flat(body(btc, "private void showSwapHistory("));
		assertTrue(show.contains("EthSwapHistory.open(requireContext(),"));
		assertTrue(show.contains("swapHistoryAsked.ask("
				+ "swapModel.refreshBitcoinStatus(id, "
				+ "viewModel.btcDepositJournal(id)));"));
		assertTrue(show.contains("if (swapHistory != made) return; "
				+ "swapHistory = null; swapHistoryAsked.drop();"));
		assertTrue(show.contains("track(made.dialog).show();"));
		String close = body(btc, "private void closeSwapScreens()");
		assertTrue(close.contains("swapHistoryAsked.drop();"));
		assertTrue(close.contains("if (h != null) h.close();"));
		assertTrue(body(btc, "private void backToList()").contains(
				"closeSwapScreens();"));
		int btcTaken = btc.indexOf("swapModel.getRecords().observe(");
		assertTrue(btcTaken > 0);
		String btcTake = flat(btc.substring(btcTaken,
				btc.indexOf("viewModel.getBtcSwapReview().observe(", btcTaken)));
		assertTrue(btcTake.contains("if (!swapHistoryAsked.takes(answer, "
				+ "openWalletId, true, isAdded() "
				+ "&& viewModel.walletSessionValid())) { return; }"));
		assertTrue(btcTake.contains("toast(getString("
				+ "EthSwapHistory.unreadText(answer.error, true)));"));
		assertFalse(btc.contains("swapModel.getError()"));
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
