package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.btc.Bip39Seed;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.bitcoinj.crypto.MnemonicCode;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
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

	public static EthAddress verifiedAddress(XmrStore store,
			EthSettings settings, String walletId, @Nullable char[] password)
			throws EthWalletException {
		EthAddress stored = settings.address(walletId);
		if (stored == null) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		}
		char[] mnemonic;
		try {
			mnemonic = store.loadMnemonicChars(walletId, password);
		} catch (Exception e) {
			throw new EthWalletException(password == null || password.length == 0
					? EthWalletException.Reason.EMPTY_PASSWORD
					: EthWalletException.Reason.WRONG_PASSWORD);
		}
		try {
			if (!EthKeys.address(mnemonic).equals(stored)) {
				throw new EthWalletException(
						EthWalletException.Reason.ADDRESS_MISMATCH);
			}
			return stored;
		} catch (GeneralSecurityException | RuntimeException e) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		} finally {
			Arrays.fill(mnemonic, '\0');
		}
	}

	public static void delete(XmrStore store, EthSettings settings,
			EthJournalStore journals, @Nullable WalletBalanceCache cache,
			String walletId) throws Exception {
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		synchronized (EthJournalStore.lockFor(walletId)) {
			store.deleteWallet(walletId);
			Exception failure = null;
			try {
				journals.remove(walletId);
			} catch (Exception e) {
				failure = e;
			}
			try {
				settings.removeWallet(walletId);
			} catch (Exception e) {
				if (failure == null) failure = e;
			}
			if (cache != null) {
				try {
					cache.forget(walletId);
				} catch (Exception e) {
					if (failure == null) failure = e;
				}
			}
			if (failure != null) throw failure;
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
