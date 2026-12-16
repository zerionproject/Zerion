package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

final class EthFakeStore implements XmrStore {

	static final String WORDS = "abandon abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon about";

	final Map<String, byte[]> secrets = new HashMap<>();
	final Map<String, char[]> mnemonics = new HashMap<>();
	final Map<String, char[]> passwords = new HashMap<>();
	final List<WalletRecord> wallets = new ArrayList<>();
	final List<char[]> handedOut = new ArrayList<>();
	final Object monitor = new Object();
	@Nullable
	String settings;
	boolean failWrites;
	boolean corruptReadBack;
	int writes;
	int failAfter = -1;
	int settingsWrites;
	int failSettingsAt = -1;
	final Set<String> failDelete = new HashSet<>();
	final Set<String> failRemove = new HashSet<>();
	private int next;

	@Override
	public String createWallet(WalletCoin coin, String name, char[] mnemonic,
			@Nullable char[] password) {
		String id = "w" + (++next);
		mnemonics.put(id, mnemonic.clone());
		if (password != null && password.length > 0) {
			passwords.put(id, password.clone());
		}
		wallets.add(new WalletRecord(id, coin, name, next,
				password != null && password.length > 0));
		return id;
	}

	String addWallet(WalletCoin coin, String words, @Nullable String password) {
		return createWallet(coin, "n", words.toCharArray(),
				password == null ? null : password.toCharArray());
	}

	@Override
	public char[] loadMnemonicChars(String walletId, @Nullable char[] password)
			throws Exception {
		char[] stored = mnemonics.get(walletId);
		if (stored == null) throw new IllegalStateException("missing");
		char[] expected = passwords.get(walletId);
		if (expected != null && (password == null
				|| !Arrays.equals(expected, password))) {
			throw new SecurityException("password");
		}
		char[] out = stored.clone();
		handedOut.add(out);
		return out;
	}

	@Override
	public List<WalletRecord> listWallets() {
		return new ArrayList<>(wallets);
	}

	@Override
	public void deleteWallet(String walletId) {
		if (failDelete.contains(walletId)) {
			throw new IllegalStateException("delete");
		}
		wallets.removeIf(w -> w.id.equals(walletId));
		mnemonics.remove(walletId);
	}

	@Nullable
	@Override
	public String readSettings() {
		return settings;
	}

	@Override
	public void writeSettings(String json) {
		if (settingsWrites++ == failSettingsAt) {
			throw new IllegalStateException("settings");
		}
		settings = json;
	}

	@Override
	public Object settingsMonitor() {
		return monitor;
	}

	@Nullable
	@Override
	public byte[] readWalletSecret(String walletId, String name) {
		byte[] v = secrets.get(walletId + "/" + name);
		if (v == null) return null;
		byte[] out = v.clone();
		if (corruptReadBack && out.length > 0) out[out.length - 1] ^= 1;
		return out;
	}

	@Override
	public void writeWalletSecret(String walletId, String name, byte[] value)
			throws Exception {
		if (failWrites || (failAfter >= 0 && writes >= failAfter)) {
			throw new IllegalStateException("write");
		}
		writes++;
		secrets.put(walletId + "/" + name, value.clone());
	}

	@Override
	public void removeWalletSecret(String walletId, String name) {
		if (failRemove.contains(walletId)) {
			throw new IllegalStateException("remove");
		}
		secrets.remove(walletId + "/" + name);
	}

	@Nullable
	@Override
	public String readSpendJournal(String walletId) {
		return null;
	}

	@Override
	public void writeSpendJournal(String walletId, String journal) {
	}

	@Override
	public void removeSpendJournal(String walletId) {
	}
}
