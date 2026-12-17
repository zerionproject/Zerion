package com.professor.zerion.android.vault.ui;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BtcSwapWiringTest {

	private static final File UI = new File(
			"src/main/java/com/professor/zerion/android/vault/ui");

	private static String read(String name) throws Exception {
		return new String(Files.readAllBytes(new File(UI, name).toPath()),
				StandardCharsets.UTF_8);
	}

	private static String between(String text, String from, String to) {
		int a = text.indexOf(from);
		int b = text.indexOf(to, a + 1);
		assertTrue(from, a >= 0);
		assertTrue(to, b > a);
		return text.substring(a, b);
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
	public void swapDepositsNeverTouchPayjoin() throws Exception {
		String vm = read("VaultViewModel.java");
		String swap = between(vm, "public void prepareSwapDeposit(",
				"public void bitcoinSwapDestination(");
		assertFalse(swap.toLowerCase(Locale.ROOT).contains("payjoin"));
		assertFalse(swap.contains("signPlan("));
		assertTrue(swap.contains("planSwapDeposit("));
		assertTrue(swap.contains("signDeposit("));
		String fragment = read("VaultWalletFragment.java");
		String flow = between(fragment, "private void requestSwap()",
				"private void leaveSection()");
		assertFalse(flow.toLowerCase(Locale.ROOT).contains("payjoin"));
		assertTrue(flow.contains("authorizeSwapDeposit("));
	}

	@Test
	public void theJournalIsWrittenAfterTheRecheckAndBeforeTheBroadcast()
			throws Exception {
		String vm = read("VaultViewModel.java");
		String auth = body(vm, "public void authorizeSwapDeposit(");
		int gate = auth.indexOf("depositGate.authorize(");
		int session = auth.indexOf("walletSessionValidChecked()", gate);
		int recheck = auth.indexOf("recheckBitcoin(");
		int record = auth.indexOf("recordBitcoinDeposit(");
		int sign = auth.indexOf("signDeposit(");
		assertTrue(gate > 0);
		assertTrue(session > gate);
		assertTrue(recheck > session);
		assertTrue(record > recheck);
		assertTrue(sign > record);
		assertTrue(auth.contains("checkWalletCredentialThen("));
		assertTrue(auth.contains("Stage.UNCLEAR"));
		assertTrue(auth.contains("Stage.NOT_SENT"));
	}

	@Test
	public void lockAndSectionResetWipeTheReviewedDeposit() throws Exception {
		String vm = read("VaultViewModel.java");
		String drop = body(vm, "void dropReviewedPlans()");
		assertTrue(drop.contains("depositGate.clear()"));
		assertFalse(drop.contains("btcSwapReview.postValue("));
		assertFalse(drop.contains("btcSwapDestination.postValue("));
		assertFalse(drop.contains("swapEthTargets.postValue("));
		assertFalse(drop.contains("swapBtcTargets.postValue("));
		assertTrue(body(vm, "public void closeBtcWallet()")
				.contains("dropReviewedPlans()"));
		assertTrue(body(vm, "public void cancelSwapDeposit()")
				.contains("depositGate.clear()"));
		String fragment = read("VaultWalletFragment.java");
		assertTrue(body(fragment, "public void onDestroyView()")
				.contains("closeSwapScreens()"));
		assertTrue(body(fragment, "public void onPause()")
				.contains("closeSwapReview()"));
		assertTrue(body(fragment, "private void leaveSection()")
				.contains("closeSwapScreens()"));
		String show = body(fragment, "private void showSwapReview(");
		assertTrue(show.contains("viewModel.pendingSwapDeposit()"));
		assertTrue(show.contains("pending.fingerprint.equals(r.fingerprint)"));
		assertTrue(show.contains("swapQuotePending = false"));
	}

	@Test
	public void theSwapFormsReadTheListAndDropAScanOnceTheWalletIsClosed()
			throws Exception {
		String fragment = read("VaultWalletFragment.java");
		String launch = body(fragment, "private void launchSwapScanner(");
		assertTrue(launch.contains("viewModel.walletSessionValid()"));
		assertTrue(launch.contains("setExpectingChildResult()"));
		assertTrue(launch.contains("TransferQrScannerActivity"));
		assertTrue(launch.contains("swapScanLauncher.launch("));
		String result = between(fragment,
				"swapScanLauncher = registerForActivityResult(",
				"private void launchSwapScanner(");
		assertTrue(result.contains("swapScanChain = null"));
		assertTrue(result.contains("!viewModel.walletSessionValid()"));
		assertTrue(result.contains("form.scanned(chain, scanned)"));
		assertFalse(result.contains("handleScanned("));
		assertTrue(body(fragment, "private void closeSwapScreens()")
				.contains("swapScanChain = null"));
		String open = body(fragment, "private void openSwapForm(");
		assertTrue(open.contains(
				"swapModel.loadDestinations(swapListWallet)"));
		assertTrue(open.contains("openWalletId"));
		assertTrue(open.contains(
				"viewModel.prepareSwapDeposit(ethWalletId, to,"));
		assertTrue(body(fragment, "private void handleScanned(")
				.contains("Bip21Request"));

		String eth = read("EthWalletDetailFragment.java");
		String ethLaunch = body(eth, "private void launchSwapScanner(");
		assertTrue(ethLaunch.contains("walletOpen()"));
		assertTrue(ethLaunch.contains("setExpectingChildResult()"));
		assertTrue(ethLaunch.contains("swapScanLauncher.launch("));
		String ethResult = between(eth, "swapScanLauncher =",
				"public static EthWalletDetailFragment newInstance(");
		assertTrue(ethResult.contains("swapScanChain = null"));
		assertTrue(ethResult.contains("!walletOpen()"));
		assertTrue(ethResult.contains("form.scanned(chain, scanned)"));
		String ethOpen = body(eth, "private void openSwapForm()");
		assertTrue(ethOpen.contains("swapModel.loadDestinations(walletId)"));
		assertTrue(ethOpen.contains("!request.outside"));
		assertTrue(eth.contains("!r.swap.outside()"));
		String model = read("EthSwapViewModel.java");
		assertTrue(body(model, "private void clearData()")
				.contains("destinations.postValue(null)"));
		String load = body(model, "void loadDestinations(");
		assertTrue(load.contains("live(epoch)"));
		assertFalse(load.contains("synchronized"));
	}

	@Test
	public void preparingADepositNeverScansUnderTheWalletMonitor()
			throws Exception {
		String vm = read("VaultViewModel.java");
		String prepare = body(vm, "public void prepareSwapDeposit(");
		assertFalse(prepare.contains(".scan()"));
		assertFalse(prepare.contains("scanLight()"));
		assertTrue(prepare.contains("w.cachedScan()"));
		assertTrue(prepare.indexOf("w.cachedScan()")
				< prepare.indexOf("quoteBitcoin("));
	}

	@Test
	public void aBroadcastDepositIsNeverReportedAsFailed() throws Exception {
		String vm = read("VaultViewModel.java");
		String auth = body(vm, "public void authorizeSwapDeposit(");
		int sign = auth.indexOf("signDeposit(");
		String after = auth.substring(sign);
		int sent = after.indexOf("Stage.SENT");
		String broadcastTail = after.substring(sent,
				after.indexOf("} catch (Throwable e) {", sent));
		assertFalse(broadcastTail.contains("Stage.NOT_SENT"));
		assertFalse(broadcastTail.contains("BtcSendOutcome.FAILED"));
		assertTrue(broadcastTail.contains("BtcSendOutcome.SENT"));
		assertTrue(broadcastTail.contains("afterSwapBroadcast("));
		assertTrue(after.contains("mayHaveBroadcast(plan.txid)"));
		assertTrue(after.contains("BroadcastRejectedException"));
		assertTrue(after.contains("R.string.wallet_swap_deposit_refused_open"));
		int refused = after.indexOf("wallet_swap_deposit_refused_open");
		assertTrue(after.lastIndexOf("BtcSendOutcome.UNCERTAIN", refused) > 0);
		assertTrue(auth.contains("finally"));
		assertTrue(auth.contains("if (!posted[0])"));
		String tail = body(vm, "private void afterSwapBroadcast(");
		assertTrue(tail.contains("catch (Throwable ignored)"));
	}

	@Test
	public void goneDepositsReachTheSwapJournalAndStopWaitingWarns()
			throws Exception {
		String vm = read("VaultViewModel.java");
		String note = body(vm, "private void noteSwapDeposits(");
		assertTrue(note.contains("goneDepositTxids()"));
		assertTrue(note.contains("releasedDepositTxids()"));
		assertTrue(note.contains("confirmedDepositTxids()"));
		assertTrue(note.contains("ThorSwapService::markBitcoinDepositsGone"));
		assertTrue(note.contains("ThorSwapService::markBitcoinDepositsReleased"));
		assertTrue(note.contains("ThorSwapService::markBitcoinDepositsConfirmed"));
		assertTrue(body(vm, "private void scanOpenBtc(")
				.contains("noteSwapDeposits(w)"));
		String fragment = read("VaultWalletFragment.java");
		assertTrue(body(fragment, "private void confirmStopWaiting(")
				.contains("R.string.wallet_swap_stop_waiting_open"));
	}

	@Test
	public void eachEthereumWalletIsUpdatedOnItsOwn() throws Exception {
		String vm = read("VaultViewModel.java");
		String sync = body(vm, "private void syncDeposits(");
		int loop = sync.indexOf("for (WalletRecord r : all)");
		int guard = sync.indexOf("try {", loop);
		int apply = sync.indexOf("move.apply(", loop);
		int caught = sync.indexOf("catch (Throwable", apply);
		assertTrue(loop > 0);
		assertTrue(guard > loop);
		assertTrue(apply > guard);
		assertTrue(caught > apply);
		assertTrue(sync.indexOf("goneSynced.add(") > caught);
		assertTrue(sync.contains("if (!everyWallet) return;"));
	}

	@Test
	public void lockingForgetsSwapTargetsAndDestinations() throws Exception {
		String vm = read("VaultViewModel.java");
		assertTrue(body(vm, "public void clearSensitiveMemory()")
				.contains("forgetSwapEvents()"));
		String forget = body(vm, "void forgetSwapEvents()");
		assertTrue(forget.contains("swapBtcTargets.postValue(null)"));
		assertTrue(forget.contains("btcSwapDestination.postValue(null)"));
		assertTrue(forget.contains("swapEthTargets.postValue(null)"));
		assertTrue(body(vm, "private void onVaultLocked()")
				.contains("clearSensitiveMemory()"));
		String eth = read("EthWalletDetailFragment.java");
		String targets = between(eth, "vaultModel.getSwapBtcTargets().observe(",
				"vaultModel.getBtcSwapDestination().observe(");
		assertTrue(targets.contains("ev == null ? null"));
	}

	@Test
	public void theSwapFormShowsOnlyConfirmedUnheldCoins() throws Exception {
		String vm = read("VaultViewModel.java");
		assertTrue(body(vm, "private void noteSwappable(")
				.contains("w.swappableSat(r)"));
		assertTrue(body(vm, "private void scanOpenBtc(")
				.contains("noteSwappable(w, r)"));
		assertTrue(body(vm, "private void afterSwapBroadcast(")
				.contains("plan.netSat - plan.changeSat"));
		String fragment = read("VaultWalletFragment.java");
		assertTrue(body(fragment, "private void openSwapForm(")
				.contains("viewModel.swapAvailableSat()"));
	}

	@Test
	public void bitcoinDestinationsComeFromTheOwnWalletKeys() throws Exception {
		String vm = read("VaultViewModel.java");
		String dest = body(vm, "public void bitcoinSwapDestination(");
		assertTrue(dest.contains("walletSessionValidChecked()"));
		assertTrue(dest.contains("WalletCoin.BTC"));
		assertTrue(dest.contains("receiveAddressAt("));
		assertTrue(dest.contains("address(index)"));
		assertTrue(dest.contains("SecureMemory.shred(mnemonic)"));
		assertTrue(dest.contains("SecureMemory.shred(password)"));
		String eth = read("EthWalletDetailFragment.java");
		assertTrue(eth.contains("bitcoinGate.open(WalletCoin.BTC)"));
		assertTrue(eth.contains("vaultModel.bitcoinSwapDestination("));
		assertTrue(eth.contains("vaultModel.noteSwapDestinationUsed("));
	}
}
