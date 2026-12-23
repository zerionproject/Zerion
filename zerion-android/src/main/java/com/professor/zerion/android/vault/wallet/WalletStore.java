package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.model.VaultItem;
import com.professor.zerion.android.vault.utils.SecureMemory;
import com.professor.zerion.android.vault.wallet.btc.WalletCredentialThrottle;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public class WalletStore
		implements com.professor.zerion.android.vault.wallet.xmr.XmrStore {

	private static final byte CONTENT_VERSION = 1;
	private static final char NAME_SEP = '\n';

	public static final int MIN_PASSWORD = 6;
	static final String PASSWORD_TRIES = "password-tries";

	public static final class PasswordThrottledException
			extends SecurityException {

		PasswordThrottledException() {
			super("Too many wallet password attempts");
		}
	}

	public static final class ShortPasswordException
			extends IllegalArgumentException {

		ShortPasswordException() {
			super("Wallet password too short");
		}
	}

	private final VaultManager vaultManager;
	private final java.util.function.LongSupplier monotonicClock;
	private final Object passwordAttempts = new Object();
	private final java.util.concurrent.ConcurrentHashMap<String,
			WalletCredentialThrottle> passwordThrottles =
			new java.util.concurrent.ConcurrentHashMap<>();

	@Inject
	public WalletStore(VaultManager vaultManager) {
		this(vaultManager, android.os.SystemClock::elapsedRealtime);
	}

	public WalletStore(VaultManager vaultManager,
			java.util.function.LongSupplier monotonicClock) {
		this.vaultManager = vaultManager;
		this.monotonicClock = monotonicClock;
		vaultManager.addLockListener(passwordThrottles::clear);
	}

	public static boolean passwordTooShort(@Nullable char[] password) {
		return password != null && password.length > 0
				&& password.length < MIN_PASSWORD;
	}

	public static boolean passwordThrottled(@Nullable Throwable failure) {
		Throwable t = failure;
		while (t != null) {
			if (t instanceof PasswordThrottledException) return true;
			t = t.getCause();
		}
		return false;
	}

	@Override
	public boolean passwordThrottled(@Nullable String walletId) {
		if (walletId == null) return false;
		WalletCredentialThrottle throttle = passwordThrottles.get(walletId);
		return throttle != null && throttle.isThrottled();
	}

	static final int UNREADABLE_TRIES =
			WalletCredentialThrottle.FREE_FAILURES - 1;

	private WalletCredentialThrottle passwordThrottle(String walletId) {
		WalletCredentialThrottle known = passwordThrottles.get(walletId);
		if (known != null) return known;
		WalletCredentialThrottle made =
				new WalletCredentialThrottle(monotonicClock);
		made.restoreFailures(storedPasswordTries(walletId));
		passwordThrottles.put(walletId, made);
		return made;
	}

	private static int triesIn(byte[] stored) {
		try {
			return Math.max(0, Integer.parseInt(
					new String(stored, StandardCharsets.US_ASCII)));
		} catch (NumberFormatException e) {
			return UNREADABLE_TRIES;
		}
	}

	private int storedPasswordTries(String walletId) {
		String wanted = secretName(walletId, PASSWORD_TRIES);
		List<VaultItem> found = new ArrayList<>();
		VaultItem highestItem = null;
		int highest = 0;
		try {
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET
						|| !wanted.equals(item.name)) {
					continue;
				}
				found.add(item);
				int tries;
				try {
					tries = triesIn(vaultManager.getItemContent(item.id));
				} catch (Exception unreadable) {
					tries = UNREADABLE_TRIES;
				}
				if (highestItem == null || tries > highest) {
					highestItem = item;
					highest = tries;
				}
			}
		} catch (Exception unreadable) {
			return Math.max(highest, UNREADABLE_TRIES);
		}
		for (VaultItem item : found) {
			if (item == highestItem) continue;
			try {
				vaultManager.deleteItem(item.id);
			} catch (Exception ignored) {
			}
		}
		return highest;
	}

	private int countPasswordTry(String walletId, int known)
			throws Exception {
		int next = Math.max(storedPasswordTries(walletId), known) + 1;
		writeWalletSecret(walletId, PASSWORD_TRIES,
				Integer.toString(next).getBytes(StandardCharsets.US_ASCII));
		return next;
	}

	private void storePasswordTries(String walletId, int tries) {
		try {
			if (tries <= 0) {
				removeWalletSecret(walletId, PASSWORD_TRIES);
			} else {
				writeWalletSecret(walletId, PASSWORD_TRIES,
						Integer.toString(tries)
								.getBytes(StandardCharsets.US_ASCII));
			}
		} catch (Throwable ignored) {
		}
	}

	private byte[] openWithPassword(String walletId, char[] password)
			throws Exception {
		synchronized (passwordAttempts) {
			WalletCredentialThrottle throttle = passwordThrottle(walletId);
			if (throttle.isThrottled()) {
				throw new PasswordThrottledException();
			}
			int counted = countPasswordTry(walletId, throttle.failures());
			byte[] content;
			try {
				content = vaultManager.getItemContentWithPassword(walletId,
						password);
			} catch (VaultManager.WrongItemPasswordException wrong) {
				throttle.recordFailure();
				if (counted > throttle.failures()) {
					throttle.restoreFailures(counted);
				}
				throw wrong;
			} catch (Exception | Error notTested) {
				storePasswordTries(walletId, counted - 1);
				throw notTested;
			}
			throttle.recordSuccess();
			storePasswordTries(walletId, 0);
			return content;
		}
	}

	public String createWallet(WalletCoin coin, String name, char[] mnemonic,
			@Nullable char[] password) throws Exception {
		if (passwordTooShort(password)) throw new ShortPasswordException();
		String itemName = coin.getCode() + NAME_SEP + name;
		byte[] utf8 = toUtf8(mnemonic);
		byte[] content = new byte[1 + utf8.length];
		content[0] = CONTENT_VERSION;
		System.arraycopy(utf8, 0, content, 1, utf8.length);
		SecureMemory.shred(utf8);
		try {
			VaultItem item;
			if (password != null && password.length > 0) {
				item = vaultManager.addItemWithPassword(
						VaultItem.ItemType.WALLET, itemName, content, password);
			} else {
				item = vaultManager.addItem(
						VaultItem.ItemType.WALLET, itemName, content);
			}
			return item.id;
		} finally {
			SecureMemory.shred(content);
		}
	}

	public List<WalletRecord> listWallets() throws Exception {
		List<WalletRecord> out = new ArrayList<>();
		for (VaultItem item : vaultManager.listItems()) {
			if (item.type != VaultItem.ItemType.WALLET) {
				continue;
			}
			int sep = item.name.indexOf(NAME_SEP);
			if (sep < 0) {
				continue;
			}
			WalletCoin coin;
			try {
				coin = WalletCoin.fromCode(item.name.substring(0, sep));
			} catch (IllegalArgumentException e) {
				continue;
			}
			String label = item.name.substring(sep + 1);
			out.add(new WalletRecord(item.id, coin, label,
					item.createdTimestamp, item.hasExtraPassword));
		}
		return out;
	}

	public enum Access { REJECT, WITH_PASSWORD, NO_PASSWORD }

	public static Access accessFor(boolean walletProtected,
			@Nullable char[] password) {
		if (walletProtected) {
			return (password == null || password.length == 0)
					? Access.REJECT : Access.WITH_PASSWORD;
		}
		return Access.NO_PASSWORD;
	}

	public char[] loadMnemonicChars(String walletId, @Nullable char[] password)
			throws Exception {
		boolean walletProtected = vaultManager.itemHasExtraPassword(walletId);
		Access access = accessFor(walletProtected, password);
		if (access == Access.REJECT) {
			throw new SecurityException("Wallet password required");
		}
		byte[] content = access == Access.WITH_PASSWORD
				? openWithPassword(walletId, password)
				: vaultManager.getItemContent(walletId);
		try {
			if (content.length < 1) {
				throw new IllegalStateException("Empty wallet content");
			}
			java.nio.CharBuffer cb =
					StandardCharsets.UTF_8.decode(java.nio.ByteBuffer.wrap(
							content, 1, content.length - 1));
			char[] out = new char[cb.remaining()];
			cb.get(out);
			java.util.Arrays.fill(cb.array(), '\0');
			return out;
		} finally {
			SecureMemory.shred(content);
		}
	}

	public void deleteWallet(String walletId) throws Exception {
		vaultManager.deleteItem(walletId);
		passwordThrottles.remove(walletId);
		try {
			removeWalletSecret(walletId, WalletBalanceCache.ITEM_NAME);
		} catch (Exception ignored) {
		}
		try {
			removeWalletSecret(walletId, PASSWORD_TRIES);
		} catch (Exception ignored) {
		}
	}

	public <T> T quietly(java.util.concurrent.Callable<T> access)
			throws Exception {
		return vaultManager.withoutActivityRefresh(access);
	}

	public List<String> walletIdsWithSecret(String name) throws Exception {
		List<String> out = new ArrayList<>();
		String prefix = SECRET_CODE + NAME_SEP;
		String suffix = NAME_SEP + name;
		for (VaultItem item : vaultManager.listItems()) {
			if (item.type != VaultItem.ItemType.WALLET
					|| !item.name.startsWith(prefix)
					|| !item.name.endsWith(suffix)) {
				continue;
			}
			int end = item.name.length() - suffix.length();
			if (end > prefix.length()) {
				out.add(item.name.substring(prefix.length(), end));
			}
		}
		return out;
	}

	private static final String SECRET_CODE = "SEC";

	private static String secretName(String walletId, String name) {
		return SECRET_CODE + NAME_SEP + walletId + NAME_SEP + name;
	}

	@Override
	@Nullable
	public byte[] readWalletSecret(String walletId, String name)
			throws Exception {
		String wanted = secretName(walletId, name);
		for (VaultItem item : vaultManager.listItems()) {
			if (item.type == VaultItem.ItemType.WALLET
					&& wanted.equals(item.name)) {
				return vaultManager.getItemContent(item.id);
			}
		}
		return null;
	}

	@Override
	public void writeWalletSecret(String walletId, String name, byte[] value)
			throws Exception {
		String wanted = secretName(walletId, name);
		List<VaultItem> stale = new ArrayList<>();
		for (VaultItem item : vaultManager.listItems()) {
			if (item.type == VaultItem.ItemType.WALLET
					&& wanted.equals(item.name)) {
				stale.add(item);
			}
		}
		vaultManager.addItem(VaultItem.ItemType.WALLET, wanted, value);
		for (VaultItem item : stale) {
			vaultManager.deleteItem(item.id);
		}
	}

	@Override
	public void removeWalletSecret(String walletId, String name)
			throws Exception {
		String wanted = secretName(walletId, name);
		for (VaultItem item : vaultManager.listItems()) {
			if (item.type == VaultItem.ItemType.WALLET
					&& wanted.equals(item.name)) {
				vaultManager.deleteItem(item.id);
			}
		}
	}

	private static final String CONFIG_CODE = "CFG";

	public final Object settingsLock = new Object();

	@Override
	public Object settingsMonitor() {
		return settingsLock;
	}

	private static final String CONFIG_BASE = "cfg";

	private static long sequenceOf(VaultItem item) {
		String prefix = CONFIG_CODE + NAME_SEP + CONFIG_BASE;
		if (!item.name.startsWith(prefix)) {
			return -1;
		}
		String rest = item.name.substring(prefix.length());
		if (rest.isEmpty()) {
			return 0;
		}
		if (rest.charAt(0) != '.') {
			return -1;
		}
		try {
			return Long.parseLong(rest.substring(1));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	@Nullable
	public String readSettingsQuiet() throws Exception {
		return vaultManager.withoutActivityRefresh(this::readSettings);
	}

	public void writeSettingsQuiet(String json) throws Exception {
		vaultManager.withoutActivityRefresh(() -> {
			writeSettings(json);
			return null;
		});
	}

	public String readSettings() throws Exception {
		synchronized (settingsLock) {
			VaultItem newest = null;
			long newestSeq = -1;
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET) {
					continue;
				}
				long seq = sequenceOf(item);
				if (seq < 0) {
					continue;
				}
				if (newest == null || seq > newestSeq
						|| (seq == newestSeq && item.createdTimestamp
						> newest.createdTimestamp)) {
					newest = item;
					newestSeq = seq;
				}
			}
			if (newest == null) return null;
			byte[] content = vaultManager.getItemContent(newest.id);
			try {
				return new String(content, StandardCharsets.UTF_8);
			} finally {
				SecureMemory.shred(content);
			}
		}
	}

	public void writeSettings(String json) throws Exception {
		synchronized (settingsLock) {
			List<VaultItem> stale = new ArrayList<>();
			long maxSeq = -1;
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET) {
					continue;
				}
				long seq = sequenceOf(item);
				if (seq < 0) {
					continue;
				}
				stale.add(item);
				if (seq > maxSeq) {
					maxSeq = seq;
				}
			}
			vaultManager.addItem(VaultItem.ItemType.WALLET,
					CONFIG_CODE + NAME_SEP + CONFIG_BASE + "." + (maxSeq + 1),
					json.getBytes(StandardCharsets.UTF_8));
			for (VaultItem item : stale) {
				vaultManager.deleteItem(item.id);
			}
		}
	}

	private static final String JOURNAL_CODE = "SPENDQ";

	private static long journalSequenceOf(VaultItem item, String walletId) {
		String prefix = JOURNAL_CODE + NAME_SEP + walletId;
		if (!item.name.startsWith(prefix)) {
			return -1;
		}
		String rest = item.name.substring(prefix.length());
		if (rest.isEmpty()) {
			return 0;
		}
		if (rest.charAt(0) != '.') {
			return -1;
		}
		try {
			return Long.parseLong(rest.substring(1));
		} catch (NumberFormatException e) {
			return 0;
		}
	}

	@Override
	@Nullable
	public String readSpendJournal(String walletId) throws Exception {
		synchronized (settingsLock) {
			VaultItem newest = null;
			long newestSeq = -1;
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET) {
					continue;
				}
				long seq = journalSequenceOf(item, walletId);
				if (seq < 0) {
					continue;
				}
				if (newest == null || seq > newestSeq
						|| (seq == newestSeq && item.createdTimestamp
						> newest.createdTimestamp)) {
					newest = item;
					newestSeq = seq;
				}
			}
			if (newest == null) return null;
			byte[] content = vaultManager.getItemContent(newest.id);
			try {
				return new String(content, StandardCharsets.UTF_8);
			} finally {
				SecureMemory.shred(content);
			}
		}
	}

	@Override
	public void writeSpendJournal(String walletId, String journal)
			throws Exception {
		synchronized (settingsLock) {
			List<VaultItem> stale = new ArrayList<>();
			long maxSeq = -1;
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET) {
					continue;
				}
				long seq = journalSequenceOf(item, walletId);
				if (seq < 0) {
					continue;
				}
				stale.add(item);
				if (seq > maxSeq) {
					maxSeq = seq;
				}
			}
			vaultManager.addItem(VaultItem.ItemType.WALLET,
					JOURNAL_CODE + NAME_SEP + walletId + "." + (maxSeq + 1),
					journal.getBytes(StandardCharsets.UTF_8));
			for (VaultItem item : stale) {
				vaultManager.deleteItem(item.id);
			}
		}
	}

	@Override
	public void removeSpendJournal(String walletId) throws Exception {
		synchronized (settingsLock) {
			List<VaultItem> stale = new ArrayList<>();
			for (VaultItem item : vaultManager.listItems()) {
				if (item.type != VaultItem.ItemType.WALLET) {
					continue;
				}
				if (journalSequenceOf(item, walletId) < 0) {
					continue;
				}
				stale.add(item);
			}
			for (VaultItem item : stale) {
				vaultManager.deleteItem(item.id);
			}
		}
	}

	private static byte[] toUtf8(char[] chars) {
		ByteBuffer bb = StandardCharsets.UTF_8.encode(CharBuffer.wrap(chars));
		byte[] out = new byte[bb.remaining()];
		bb.get(out);
		SecureMemory.shred(bb);
		return out;
	}
}
