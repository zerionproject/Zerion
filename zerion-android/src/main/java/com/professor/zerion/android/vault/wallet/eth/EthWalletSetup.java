package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.btc.Bip39Seed;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.bitcoinj.crypto.MnemonicCode;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthWalletSetup {

	public static final int NEW_PHRASE_ENTROPY_BYTES = 16;
	public static final long SECONDS_PER_BLOCK = 12;

	public enum Source {
		NEW_PHRASE,
		RESTORE,
		BITCOIN_PHRASE
	}

	private EthWalletSetup() {
	}

	public static char[] newPhrase() throws Exception {
		byte[] entropy = new byte[NEW_PHRASE_ENTROPY_BYTES];
		new SecureRandom().nextBytes(entropy);
		List<String> words;
		try {
			words = MnemonicCode.INSTANCE.toMnemonic(entropy);
		} finally {
			Arrays.fill(entropy, (byte) 0);
		}
		int length = words.size() - 1;
		for (String w : words) length += w.length();
		char[] out = new char[length];
		int pos = 0;
		for (int i = 0; i < words.size(); i++) {
			if (i > 0) out[pos++] = ' ';
			String w = words.get(i);
			w.getChars(0, w.length(), out, pos);
			pos += w.length();
		}
		return out;
	}

	public static String create(XmrStore store, EthSettings settings,
			String name, char[] mnemonic, @Nullable char[] password,
			@Nullable BigInteger startBlock) throws Exception {
		if (name.isEmpty() || name.indexOf('\n') >= 0) {
			throw new IllegalArgumentException("name");
		}
		Bip39Seed.check(mnemonic);
		EthAddress address = EthKeys.address(mnemonic);
		String id = store.createWallet(WalletCoin.ETH, name, mnemonic,
				password);
		try {
			settings.saveWallet(id, name, address, startBlock);
		} catch (Exception e) {
			try {
				store.deleteWallet(id);
			} catch (Exception ignored) {
			}
			throw e;
		}
		return id;
	}

	public static String reuseBitcoin(XmrStore store, EthSettings settings,
			String bitcoinWalletId, @Nullable char[] bitcoinPassword,
			String name, @Nullable char[] password,
			@Nullable BigInteger startBlock) throws Exception {
		WalletRecord source = null;
		for (WalletRecord w : store.listWallets()) {
			if (w.id.equals(bitcoinWalletId)) source = w;
		}
		if (source == null || source.coin != WalletCoin.BTC) {
			throw new IllegalArgumentException("not a Bitcoin wallet");
		}
		char[] mnemonic = store.loadMnemonicChars(bitcoinWalletId,
				bitcoinPassword);
		try {
			return create(store, settings, name, mnemonic, password,
					startBlock);
		} finally {
			Arrays.fill(mnemonic, '\0');
		}
	}

	public static BigInteger blockForDate(long dateMs, BigInteger head,
			long nowMs) {
		if (dateMs >= nowMs) return head;
		long blocks = (nowMs - dateMs) / 1000L / SECONDS_PER_BLOCK;
		BigInteger b = head.subtract(BigInteger.valueOf(blocks));
		return b.signum() < 0 ? BigInteger.ZERO : b;
	}
}
