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
		assertTrue(drop.contains("btcSwapReview.postValue(null)"));
		assertTrue(drop.contains("btcSwapDestination.postValue(null)"));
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
