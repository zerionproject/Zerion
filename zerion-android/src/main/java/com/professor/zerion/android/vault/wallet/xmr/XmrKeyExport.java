package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

import javax.annotation.Nullable;

@NotNullByDefault
public final class XmrKeyExport {

	static final int TEXT_LENGTH = 2 * MoneroKeyMath.KEY_LENGTH;

	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private XmrKeyExport() {
	}

	public static WalletKeys reveal(char[] phrase,
			@Nullable String nativePrimaryAddress)
			throws WalletKeys.UnavailableException {
		if (nativePrimaryAddress == null || nativePrimaryAddress.length()
				!= MoneroKeyMath.ADDRESS_CHARS) {
			throw new WalletKeys.UnavailableException();
		}
		byte[] decoded = null;
		byte[] spend = null;
		byte[] view = null;
		char[] spendText = null;
		char[] viewText = null;
		try {
			decoded = MoneroSeedWords.decode(phrase);
			if (decoded == null) throw new WalletKeys.UnavailableException();
			spend = MoneroKeyMath.reduce(decoded);
			if (MoneroKeyMath.isZero(spend)) {
				throw new WalletKeys.UnavailableException();
			}
			view = MoneroKeyMath.viewKey(spend);
			if (MoneroKeyMath.isZero(view)) {
				throw new WalletKeys.UnavailableException();
			}
			spendText = text(spend);
			viewText = text(view);
			char[] address = addressOf(spendText, viewText);
			if (address == null || !same(address, nativePrimaryAddress)) {
				throw new WalletKeys.UnavailableException();
			}
			WalletKeys keys = new WalletKeys.Builder(WalletCoin.XMR)
					.add(WalletKeys.Kind.XMR_SPEND_KEY, spendText)
					.add(WalletKeys.Kind.XMR_VIEW_KEY, viewText)
					.add(WalletKeys.Kind.XMR_ADDRESS, address)
					.build();
			spendText = null;
			viewText = null;
			return keys;
		} catch (RuntimeException e) {
			throw new WalletKeys.UnavailableException();
		} finally {
			if (decoded != null) Arrays.fill(decoded, (byte) 0);
			if (spend != null) Arrays.fill(spend, (byte) 0);
			if (view != null) Arrays.fill(view, (byte) 0);
			if (spendText != null) Arrays.fill(spendText, '\0');
			if (viewText != null) Arrays.fill(viewText, '\0');
		}
	}

	@Nullable
	static char[] addressOf(char[] spendText, char[] viewText) {
		byte[] spend = parse(spendText);
		byte[] view = parse(viewText);
		try {
			if (spend == null || view == null) return null;
			return MoneroKeyMath.address(MoneroKeyMath.publicKey(spend),
					MoneroKeyMath.publicKey(view));
		} finally {
			if (spend != null) Arrays.fill(spend, (byte) 0);
			if (view != null) Arrays.fill(view, (byte) 0);
		}
	}

	static char[] text(byte[] key) {
		if (key.length != MoneroKeyMath.KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		char[] out = new char[TEXT_LENGTH];
		for (int i = 0; i < key.length; i++) {
			out[2 * i] = HEX[(key[i] >> 4) & 0xF];
			out[2 * i + 1] = HEX[key[i] & 0xF];
		}
		return out;
	}

	@Nullable
	static byte[] parse(char[] text) {
		if (text.length != TEXT_LENGTH) return null;
		byte[] out = new byte[MoneroKeyMath.KEY_LENGTH];
		for (int i = 0; i < out.length; i++) {
			int hi = digit(text[2 * i]);
			int lo = digit(text[2 * i + 1]);
			if (hi < 0 || lo < 0) {
				Arrays.fill(out, (byte) 0);
				return null;
			}
			out[i] = (byte) ((hi << 4) | lo);
		}
		return out;
	}

	private static boolean same(char[] address, String expected) {
		if (address.length != expected.length()) return false;
		int diff = 0;
		for (int i = 0; i < address.length; i++) {
			diff |= address[i] ^ expected.charAt(i);
		}
		return diff == 0;
	}

	private static int digit(char c) {
		if (c >= '0' && c <= '9') return c - '0';
		if (c >= 'a' && c <= 'f') return c - 'a' + 10;
		return -1;
	}
}
