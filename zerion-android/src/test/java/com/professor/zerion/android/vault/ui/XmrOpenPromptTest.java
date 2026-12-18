package com.professor.zerion.android.vault.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class XmrOpenPromptTest {

	private static final String DIR = "src/main/java/com/professor/zerion/"
			+ "android/vault/ui/";

	private static String source(String name) throws Exception {
		return new String(Files.readAllBytes(Paths.get(DIR + name)),
				StandardCharsets.UTF_8);
	}

	private static String body(String s, String signature) {
		int i = s.indexOf(signature);
		assertTrue(signature, i >= 0);
		int open = s.indexOf('{', s.indexOf(')', i));
		int depth = 0;
		for (int k = open; k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return s.substring(open, k + 1);
		}
		throw new AssertionError("unbalanced");
	}

	@Test
	public void aTapOnAMoneroWalletWithAPasswordAlwaysAsksIt()
			throws Exception {
		String s = source("XmrWalletFragment.java");
		assertTrue(s.contains("row.setOnClickListener(x -> openWallet(w));"));
		String open = body(s, "private void openWallet(WalletRecord w)");
		int asks = open.indexOf("if (w.hasPassword) {");
		int prompt = open.indexOf("showUnlockDialog(w);");
		int leaves = open.indexOf("return;");
		int viewCheck = open.indexOf("viewModel.whenNeedsPassword(");
		assertTrue(asks >= 0 && asks < prompt && prompt < leaves
				&& leaves < viewCheck);
		String dialog = body(s, "private void showUnlockDialog(WalletRecord w)");
		assertTrue(dialog.contains("WalletPasswordScreen.forWallet("));
		assertTrue(dialog.contains(
				"viewModel.openWallet(w.id, entry.password)"));
		assertEquals("only a wallet without its own password opens for view "
				+ "directly", 1,
				s.split("viewModel\\.openWalletForView\\(", -1).length - 1);
	}

	@Test
	public void thePasswordOpenGoesToThePasswordCheckingOpenOfTheManager()
			throws Exception {
		String s = source("XmrViewModel.java");
		String open = body(s,
				"public long openWallet(String walletId, char[] password)");
		assertTrue(open.contains("if (!sectionOpen(password)) return 0;"));
		assertTrue(open.contains("return manager.openWallet(walletId, password);"));
	}
}
