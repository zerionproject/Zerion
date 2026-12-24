package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.bitcoinj.core.SegwitAddress;
import org.bitcoinj.core.Sha256Hash;
import org.bitcoinj.crypto.ChildNumber;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.crypto.HDKeyDerivation;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

import javax.annotation.Nullable;

@NotNullByDefault
public final class BtcKeyExport {

	static final int VERSION_P2WPKH_PRIVATE = 0x04b2430c;
	static final int PURPOSE = 84;
	static final int COIN_TYPE = 0;
	static final int ACCOUNT_DEPTH = 3;
	static final int PAYLOAD_LENGTH = 78;
	static final int CHECKSUM_LENGTH = 4;

	private static final char[] ALPHABET =
			("123456789ABCDEFGHJKLMNPQRSTUVWXYZ"
					+ "abcdefghijkmnopqrstuvwxyz").toCharArray();

	private BtcKeyExport() {
	}

	public static String path(int account) {
		return "m/" + PURPOSE + "'/" + COIN_TYPE + "'/" + account + "'";
	}

	public static WalletKeys reveal(char[] mnemonic, int account,
			String walletFirstAddress) throws WalletKeys.UnavailableException {
		if (account < 0) throw new WalletKeys.UnavailableException();
		byte[] seed = null;
		byte[] payload = null;
		char[] text = null;
		try {
			try {
				seed = Bip39Seed.fromMnemonic(mnemonic);
				DeterministicKey k =
						HDKeyDerivation.createMasterPrivateKey(seed);
				k = HDKeyDerivation.deriveChildKey(k,
						new ChildNumber(PURPOSE, true));
				k = HDKeyDerivation.deriveChildKey(k,
						new ChildNumber(COIN_TYPE, true));
				k = HDKeyDerivation.deriveChildKey(k,
						new ChildNumber(account, true));
				payload = payload(k);
			} catch (Exception e) {
				throw new WalletKeys.UnavailableException();
			}
			text = encodeChecked(payload);
			String derived = firstReceiveAddress(text, account);
			if (derived == null || walletFirstAddress.isEmpty()
					|| !derived.equals(walletFirstAddress)) {
				throw new WalletKeys.UnavailableException();
			}
			WalletKeys keys = new WalletKeys.Builder(WalletCoin.BTC)
					.add(WalletKeys.Kind.BTC_ACCOUNT_KEY, text)
					.add(WalletKeys.Kind.BTC_PATH,
							path(account).toCharArray())
					.add(WalletKeys.Kind.BTC_FIRST_ADDRESS,
							derived.toCharArray())
					.build();
			text = null;
			return keys;
		} finally {
			if (seed != null) Arrays.fill(seed, (byte) 0);
			if (payload != null) Arrays.fill(payload, (byte) 0);
			if (text != null) Arrays.fill(text, '\0');
		}
	}

	private static byte[] payload(DeterministicKey k) {
		byte[] chain = k.getChainCode();
		byte[] priv = k.getPrivKeyBytes();
		try {
			if (k.getDepth() != ACCOUNT_DEPTH || chain.length != 32
					|| priv.length != 32) {
				throw new IllegalStateException("account key");
			}
			byte[] out = new byte[PAYLOAD_LENGTH];
			putInt(out, 0, VERSION_P2WPKH_PRIVATE);
			out[4] = (byte) ACCOUNT_DEPTH;
			putInt(out, 5, k.getParentFingerprint());
			putInt(out, 9, k.getChildNumber().i());
			System.arraycopy(chain, 0, out, 13, 32);
			out[45] = 0;
			System.arraycopy(priv, 0, out, 46, 32);
			return out;
		} finally {
			Arrays.fill(priv, (byte) 0);
		}
	}

	@Nullable
	static String firstReceiveAddress(char[] text, int account) {
		byte[] payload = decodeChecked(text);
		if (payload == null) return null;
		byte[] priv = null;
		try {
			if (payload.length != PAYLOAD_LENGTH
					|| getInt(payload, 0) != VERSION_P2WPKH_PRIVATE
					|| payload[4] != ACCOUNT_DEPTH
					|| getInt(payload, 9)
							!= new ChildNumber(account, true).i()
					|| payload[45] != 0) {
				return null;
			}
			byte[] chain = Arrays.copyOfRange(payload, 13, 45);
			priv = Arrays.copyOfRange(payload, 46, 78);
			DeterministicKey k =
					HDKeyDerivation.createMasterPrivKeyFromBytes(priv, chain);
			k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, false));
			k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, false));
			return SegwitAddress.fromKey(BtcKeys.PARAMS, k).toString();
		} catch (RuntimeException e) {
			return null;
		} finally {
			Arrays.fill(payload, (byte) 0);
			if (priv != null) Arrays.fill(priv, (byte) 0);
		}
	}

	static char[] encodeChecked(byte[] payload) {
		byte[] checksum = Sha256Hash.hashTwice(payload);
		byte[] all = new byte[payload.length + CHECKSUM_LENGTH];
		try {
			System.arraycopy(payload, 0, all, 0, payload.length);
			System.arraycopy(checksum, 0, all, payload.length,
					CHECKSUM_LENGTH);
			return encode(all);
		} finally {
			Arrays.fill(all, (byte) 0);
		}
	}

	@Nullable
	static byte[] decodeChecked(char[] text) {
		byte[] all = decode(text);
		if (all == null) return null;
		try {
			if (all.length <= CHECKSUM_LENGTH) return null;
			byte[] payload =
					Arrays.copyOf(all, all.length - CHECKSUM_LENGTH);
			byte[] checksum = Sha256Hash.hashTwice(payload);
			for (int i = 0; i < CHECKSUM_LENGTH; i++) {
				if (checksum[i] != all[payload.length + i]) {
					Arrays.fill(payload, (byte) 0);
					return null;
				}
			}
			return payload;
		} finally {
			Arrays.fill(all, (byte) 0);
		}
	}

	static char[] encode(byte[] input) {
		int zeros = 0;
		while (zeros < input.length && input[zeros] == 0) zeros++;
		byte[] number = input.clone();
		char[] buffer = new char[number.length * 2];
		try {
			int start = buffer.length;
			int first = zeros;
			while (first < number.length) {
				buffer[--start] = ALPHABET[divmod(number, first, 256, 58)];
				if (number[first] == 0) first++;
			}
			while (start < buffer.length && buffer[start] == ALPHABET[0]) {
				start++;
			}
			for (int i = 0; i < zeros; i++) buffer[--start] = ALPHABET[0];
			return Arrays.copyOfRange(buffer, start, buffer.length);
		} finally {
			Arrays.fill(number, (byte) 0);
			Arrays.fill(buffer, '\0');
		}
	}

	@Nullable
	static byte[] decode(char[] text) {
		if (text.length == 0) return null;
		byte[] digits = new byte[text.length];
		byte[] buffer = new byte[text.length];
		try {
			for (int i = 0; i < text.length; i++) {
				int d = digit(text[i]);
				if (d < 0) return null;
				digits[i] = (byte) d;
			}
			int zeros = 0;
			while (zeros < digits.length && digits[zeros] == 0) zeros++;
			int start = buffer.length;
			int first = zeros;
			while (first < digits.length) {
				buffer[--start] = (byte) divmod(digits, first, 58, 256);
				if (digits[first] == 0) first++;
			}
			while (start < buffer.length && buffer[start] == 0) start++;
			return Arrays.copyOfRange(buffer, start - zeros, buffer.length);
		} finally {
			Arrays.fill(digits, (byte) 0);
			Arrays.fill(buffer, (byte) 0);
		}
	}

	private static int digit(char c) {
		for (int i = 0; i < ALPHABET.length; i++) {
			if (ALPHABET[i] == c) return i;
		}
		return -1;
	}

	private static int divmod(byte[] number, int first, int base,
			int divisor) {
		int remainder = 0;
		for (int i = first; i < number.length; i++) {
			int digit = number[i] & 0xFF;
			int temp = remainder * base + digit;
			number[i] = (byte) (temp / divisor);
			remainder = temp % divisor;
		}
		return remainder;
	}

	private static void putInt(byte[] out, int at, int v) {
		out[at] = (byte) (v >>> 24);
		out[at + 1] = (byte) (v >>> 16);
		out[at + 2] = (byte) (v >>> 8);
		out[at + 3] = (byte) v;
	}

	private static int getInt(byte[] in, int at) {
		return ((in[at] & 0xFF) << 24) | ((in[at + 1] & 0xFF) << 16)
				| ((in[at + 2] & 0xFF) << 8) | (in[at + 3] & 0xFF);
	}
}
