package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class XmrKeyExportTest {

	private static byte[] spendKey(long seed) {
		byte[] raw = new byte[32];
		new Random(seed).nextBytes(raw);
		return MoneroReference.littleEndian(
				MoneroReference.number(raw).mod(MoneroReference.L));
	}

	private static void refused(String phrase, String address) {
		char[] words = phrase.toCharArray();
		try {
			XmrKeyExport.reveal(words, address);
			fail("shown: " + address);
		} catch (WalletKeys.UnavailableException expected) {
			assertArrayEquals(phrase.toCharArray(), words);
		}
	}

	private static String text(WalletKeys keys, WalletKeys.Kind kind) {
		for (WalletKeys.Value v : keys.values()) {
			if (v.kind == kind) return new String(v.text);
		}
		throw new AssertionError(kind.name());
	}

	@Test
	public void thePhraseGivesBothKeysOfTheAddressTheWalletReports()
			throws Exception {
		for (long seed = 1; seed <= 25; seed++) {
			byte[] spend = spendKey(seed);
			String phrase = MoneroReference.phrase(spend);
			String address = MoneroReference.addressOfSpendKey(spend);
			char[] words = phrase.toCharArray();
			WalletKeys keys = XmrKeyExport.reveal(words, address);
			assertArrayEquals(phrase.toCharArray(), words);
			assertEquals(WalletCoin.XMR, keys.coin);
			assertEquals(3, keys.values().size());
			assertEquals(MoneroReference.hex(spend),
					text(keys, WalletKeys.Kind.XMR_SPEND_KEY));
			assertEquals(MoneroReference.hex(MoneroReference.viewKey(spend)),
					text(keys, WalletKeys.Kind.XMR_VIEW_KEY));
			assertEquals(address, text(keys, WalletKeys.Kind.XMR_ADDRESS));
			assertTrue(text(keys, WalletKeys.Kind.XMR_SPEND_KEY)
					.matches("[0-9a-f]{64}"));
			assertTrue(text(keys, WalletKeys.Kind.XMR_VIEW_KEY)
					.matches("[0-9a-f]{64}"));
		}
	}

	@Test
	public void nothingIsShownWhenTheWalletReportsAnotherAddress() {
		byte[] spend = spendKey(1);
		String phrase = MoneroReference.phrase(spend);
		String own = MoneroReference.addressOfSpendKey(spend);
		String other = MoneroReference.addressOfSpendKey(spendKey(2));
		refused(phrase, other);
		char last = own.charAt(94);
		refused(phrase, own.substring(0, 94) + (last == 'A' ? 'B' : 'A'));
		refused(phrase, own.substring(0, 94));
		refused(phrase, own + "1");
		refused(phrase, "");
		refused(phrase, null);
	}

	@Test
	public void wipingClearsEveryValue() throws Exception {
		byte[] spend = spendKey(3);
		WalletKeys keys = XmrKeyExport.reveal(
				MoneroReference.phrase(spend).toCharArray(),
				MoneroReference.addressOfSpendKey(spend));
		keys.wipe();
		assertTrue(keys.wiped());
		for (WalletKeys.Value v : keys.values()) {
			assertArrayEquals(new char[v.text.length], v.text);
		}
	}

	@Test
	public void otherPhraseFormsAreNotAvailable() {
		byte[] spend = spendKey(4);
		String phrase = MoneroReference.phrase(spend);
		String address = MoneroReference.addressOfSpendKey(spend);
		String[] words = phrase.split(" ");
		refused(String.join(" ", java.util.Arrays.copyOf(words, 24)),
				address);
		refused(String.join(" ", java.util.Arrays.copyOf(words, 13)),
				address);
		refused("abandon abandon abandon abandon abandon abandon abandon "
				+ "abandon abandon abandon abandon about", address);
		refused(phrase.toUpperCase(java.util.Locale.ROOT), address);
		refused("", address);
		int position = -1;
		for (int i = 0; i < 24; i++) {
			if (!words[i].equals(words[24])) position = i;
		}
		String[] wrongSum = words.clone();
		wrongSum[24] = words[position];
		refused(String.join(" ", wrongSum), address);
	}

	@Test
	public void aPhraseForTheZeroKeyIsNotAvailable() {
		StringBuilder abbey = new StringBuilder();
		for (int i = 0; i < 25; i++) abbey.append("abbey ");
		byte[] zero = new byte[32];
		refused(abbey.toString().trim(),
				MoneroReference.address(MoneroReference.publicKey(zero),
						MoneroReference.publicKey(
								MoneroReference.viewKey(zero))));
	}

	@Test
	public void aPhraseAboveTheGroupOrderShowsTheReducedKeyOfItsAddress()
			throws Exception {
		byte[] raw = new byte[32];
		java.util.Arrays.fill(raw, (byte) 0xFF);
		byte[] reduced = MoneroReference.littleEndian(
				MoneroReference.number(raw).mod(MoneroReference.L));
		String phrase = MoneroReference.phrase(raw);
		String address = MoneroReference.addressOfSpendKey(reduced);
		WalletKeys keys = XmrKeyExport.reveal(phrase.toCharArray(), address);
		assertEquals(MoneroReference.hex(reduced),
				text(keys, WalletKeys.Kind.XMR_SPEND_KEY));
		refused(phrase, MoneroReference.address(
				MoneroReference.publicKey(raw),
				MoneroReference.publicKey(MoneroReference.keccak(raw))));
	}

	@Test
	public void theTextFormReadsBackToTheSameBytes() {
		for (long seed = 1; seed <= 20; seed++) {
			byte[] k = spendKey(seed);
			char[] t = XmrKeyExport.text(k);
			assertEquals(MoneroReference.hex(k), new String(t));
			assertArrayEquals(k, XmrKeyExport.parse(t));
		}
		assertEquals(null, XmrKeyExport.parse("0x".toCharArray()));
		assertEquals(null, XmrKeyExport.parse(new char[63]));
		char[] upper = XmrKeyExport.text(spendKey(1));
		upper[0] = 'G';
		assertEquals(null, XmrKeyExport.parse(upper));
	}
}
