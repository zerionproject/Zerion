package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthKeyExport {

	static final int TEXT_LENGTH = 2 + 2 * EthSigner.PRIVATE_KEY_LENGTH;

	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private EthKeyExport() {
	}

	public static WalletKeys reveal(char[] mnemonic, EthAddress walletAddress)
			throws WalletKeys.UnavailableException {
		byte[] key = null;
		char[] text = null;
		try {
			try {
				EthSelfCheck.require();
				key = EthKeys.privateKey(mnemonic);
			} catch (Exception e) {
				throw new WalletKeys.UnavailableException();
			}
			text = text(key);
			if (!belongsTo(text, walletAddress)) {
				throw new WalletKeys.UnavailableException();
			}
			WalletKeys keys = new WalletKeys.Builder(WalletCoin.ETH)
					.add(WalletKeys.Kind.ETH_PRIVATE_KEY, text)
					.add(WalletKeys.Kind.ETH_ADDRESS,
							walletAddress.toChecksumString().toCharArray())
					.build();
			text = null;
			return keys;
		} finally {
			if (key != null) Arrays.fill(key, (byte) 0);
			if (text != null) Arrays.fill(text, '\0');
		}
	}

	static char[] text(byte[] key) {
		if (key.length != EthSigner.PRIVATE_KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		char[] out = new char[TEXT_LENGTH];
		out[0] = '0';
		out[1] = 'x';
		for (int i = 0; i < key.length; i++) {
			out[2 + 2 * i] = HEX[(key[i] >> 4) & 0xF];
			out[3 + 2 * i] = HEX[key[i] & 0xF];
		}
		return out;
	}

	@Nullable
	static byte[] parse(char[] text) {
		if (text.length != TEXT_LENGTH || text[0] != '0' || text[1] != 'x') {
			return null;
		}
		byte[] out = new byte[EthSigner.PRIVATE_KEY_LENGTH];
		for (int i = 0; i < out.length; i++) {
			int hi = digit(text[2 + 2 * i]);
			int lo = digit(text[3 + 2 * i]);
			if (hi < 0 || lo < 0) {
				Arrays.fill(out, (byte) 0);
				return null;
			}
			out[i] = (byte) ((hi << 4) | lo);
		}
		return out;
	}

	static boolean belongsTo(char[] text, EthAddress walletAddress) {
		byte[] again = parse(text);
		if (again == null) return false;
		try {
			return EthSigner.address(again).equals(walletAddress);
		} catch (RuntimeException e) {
			return false;
		} finally {
			Arrays.fill(again, (byte) 0);
		}
	}

	private static int digit(char c) {
		if (c >= '0' && c <= '9') return c - '0';
		if (c >= 'a' && c <= 'f') return c - 'a' + 10;
		return -1;
	}
}
