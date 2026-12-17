package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthJournalStore {

	public static final String JOURNAL_ITEM = "ETHJ";
	public static final String HISTORY_ITEM = "ETHH";
	public static final String SWAP_ITEM = "SWAPJ";
	public static final String TIMES_ITEM = "ETHT";
	public static final int MAX_BLOCK_TIMES = 1000;
	private static final String TIMES_MAGIC = "ZETHT1";

	public enum Kind {
		ABSENT,
		PRESENT,
		CORRUPTED
	}

	public static final class Status {

		public final Kind kind;
		public final EthJournal journal;

		Status(Kind kind, EthJournal journal) {
			this.kind = kind;
			this.journal = journal;
		}

		public boolean usable() {
			return kind != Kind.CORRUPTED;
		}
	}

	private static final ConcurrentHashMap<String, Object> LOCKS =
			new ConcurrentHashMap<>();

	private final XmrStore store;
	private final EthSettings settings;

	public EthJournalStore(XmrStore store) {
		this.store = store;
		this.settings = new EthSettings(store);
	}

	static Object lockFor(String walletId) {
		return LOCKS.computeIfAbsent(walletId, k -> new Object());
	}

	public Object swapLock(String walletId) {
		return lockFor(walletId);
	}

	public Status read(String walletId) {
		byte[] raw;
		try {
			raw = quietly(() -> store.readWalletSecret(walletId, JOURNAL_ITEM));
		} catch (Exception e) {
			return new Status(Kind.CORRUPTED, EthJournal.empty());
		}
		if (raw == null) {
			return new Status(settings.journalExists(walletId)
					? Kind.CORRUPTED : Kind.ABSENT, EthJournal.empty());
		}
		try {
			return new Status(Kind.PRESENT, EthJournal.fromBytes(raw));
		} catch (EthDecodeException e) {
			return new Status(Kind.CORRUPTED, EthJournal.empty());
		} finally {
			Arrays.fill(raw, (byte) 0);
		}
	}

	public void writeDurably(String walletId, EthJournal journal)
			throws EthWalletException {
		byte[] value = journal.toBytes();
		try {
			quietly(() -> {
				store.writeWalletSecret(walletId, JOURNAL_ITEM, value);
				return null;
			});
			byte[] back = quietly(() ->
					store.readWalletSecret(walletId, JOURNAL_ITEM));
			if (back == null || !Arrays.equals(back, value)) {
				throw new EthWalletException(
						EthWalletException.Reason.STORAGE_FAILED);
			}
			Arrays.fill(back, (byte) 0);
			if (!settings.journalExists(walletId)) {
				settings.markJournal(walletId);
			}
		} catch (EthWalletException e) {
			throw e;
		} catch (Exception e) {
			throw new EthWalletException(
					EthWalletException.Reason.STORAGE_FAILED);
		} finally {
			Arrays.fill(value, (byte) 0);
		}
	}

	@Nullable
	public EthHistory readHistory(String walletId) {
		byte[] raw;
		try {
			raw = quietly(() -> store.readWalletSecret(walletId, HISTORY_ITEM));
		} catch (Exception e) {
			return null;
		}
		if (raw == null) return EthHistory.empty();
		try {
			return EthHistory.fromBytes(raw);
		} catch (EthDecodeException e) {
			return null;
		} finally {
			Arrays.fill(raw, (byte) 0);
		}
	}

	public boolean writeHistory(String walletId, EthHistory history) {
		if (!recordExists(walletId)) return false;
		byte[] value = history.toBytes();
		try {
			quietly(() -> {
				store.writeWalletSecret(walletId, HISTORY_ITEM, value);
				return null;
			});
			return true;
		} catch (Exception e) {
			return false;
		} finally {
			Arrays.fill(value, (byte) 0);
		}
	}

	public Map<Long, Long> readBlockTimes(String walletId) {
		byte[] raw;
		try {
			raw = quietly(() -> store.readWalletSecret(walletId, TIMES_ITEM));
		} catch (Exception e) {
			return Collections.emptyMap();
		}
		if (raw == null) return Collections.emptyMap();
		try {
			return parseBlockTimes(new String(raw, StandardCharsets.US_ASCII));
		} finally {
			Arrays.fill(raw, (byte) 0);
		}
	}

	public boolean rememberBlockTime(String walletId, long block,
			long seconds) {
		if (block < 0 || seconds <= 0) return false;
		synchronized (lockFor(walletId)) {
			if (!recordExists(walletId)) return false;
			TreeMap<Long, Long> all = new TreeMap<>(readBlockTimes(walletId));
			Long known = all.get(block);
			if (known != null && known == seconds) return true;
			all.put(block, seconds);
			while (all.size() > MAX_BLOCK_TIMES) all.remove(all.firstKey());
			byte[] value = serializeBlockTimes(all)
					.getBytes(StandardCharsets.US_ASCII);
			try {
				quietly(() -> {
					store.writeWalletSecret(walletId, TIMES_ITEM, value);
					return null;
				});
				return true;
			} catch (Exception e) {
				return false;
			}
		}
	}

	static String serializeBlockTimes(Map<Long, Long> times) {
		StringBuilder sb = new StringBuilder(TIMES_MAGIC).append('\n');
		for (Map.Entry<Long, Long> e : new TreeMap<>(times).entrySet()) {
			sb.append(e.getKey()).append(',').append(e.getValue())
					.append('\n');
		}
		return sb.toString();
	}

	static Map<Long, Long> parseBlockTimes(String text) {
		String[] lines = text.split("\n", -1);
		if (lines.length == 0 || !lines[0].equals(TIMES_MAGIC)) {
			return Collections.emptyMap();
		}
		TreeMap<Long, Long> out = new TreeMap<>();
		for (int i = 1; i < lines.length; i++) {
			String[] f = lines[i].split(",", -1);
			if (f.length != 2) continue;
			try {
				long block = Long.parseLong(f[0]);
				long seconds = Long.parseLong(f[1]);
				if (block >= 0 && seconds > 0
						&& out.size() < MAX_BLOCK_TIMES) {
					out.put(block, seconds);
				}
			} catch (NumberFormatException ignored) {
			}
		}
		return Collections.unmodifiableMap(out);
	}

	@Nullable
	public byte[] readSwaps(String walletId) throws EthWalletException {
		try {
			return quietly(() -> store.readWalletSecret(walletId, SWAP_ITEM));
		} catch (Exception e) {
			throw new EthWalletException(
					EthWalletException.Reason.JOURNAL_UNREADABLE);
		}
	}

	public void writeSwapsDurably(String walletId, byte[] value)
			throws EthWalletException {
		synchronized (lockFor(walletId)) {
			if (!recordExists(walletId)) {
				throw new EthWalletException(
						EthWalletException.Reason.STORAGE_FAILED);
			}
			byte[] back = null;
			try {
				quietly(() -> {
					store.writeWalletSecret(walletId, SWAP_ITEM, value);
					return null;
				});
				back = quietly(() -> store.readWalletSecret(walletId, SWAP_ITEM));
				if (back == null || !Arrays.equals(back, value)) {
					throw new EthWalletException(
							EthWalletException.Reason.STORAGE_FAILED);
				}
			} catch (EthWalletException e) {
				throw e;
			} catch (Exception e) {
				throw new EthWalletException(
						EthWalletException.Reason.STORAGE_FAILED);
			} finally {
				if (back != null) Arrays.fill(back, (byte) 0);
			}
		}
	}

	public void remove(String walletId) throws Exception {
		synchronized (lockFor(walletId)) {
			quietly(() -> {
				store.removeWalletSecret(walletId, JOURNAL_ITEM);
				store.removeWalletSecret(walletId, HISTORY_ITEM);
				store.removeWalletSecret(walletId, SWAP_ITEM);
				store.removeWalletSecret(walletId, TIMES_ITEM);
				return null;
			});
		}
	}

	private boolean recordExists(String walletId) {
		try {
			for (WalletRecord w : quietly(store::listWallets)) {
				if (w.id.equals(walletId) && w.coin == WalletCoin.ETH) {
					return true;
				}
			}
		} catch (Exception e) {
			return false;
		}
		return false;
	}

	public void move(String oldId, String newId) throws EthWalletException {
		transfer(oldId, newId, true);
	}

	public void copy(String oldId, String newId) throws EthWalletException {
		transfer(oldId, newId, false);
	}

	private void transfer(String oldId, String newId, boolean removeOld)
			throws EthWalletException {
		if (oldId.isEmpty() || newId.isEmpty() || oldId.equals(newId)) {
			throw new IllegalArgumentException("wallet");
		}
		boolean first = oldId.compareTo(newId) < 0;
		synchronized (lockFor(first ? oldId : newId)) {
			synchronized (lockFor(first ? newId : oldId)) {
				transferLocked(oldId, newId, removeOld);
			}
		}
	}

	private void transferLocked(String oldId, String newId, boolean removeOld)
			throws EthWalletException {
		String[] items = {JOURNAL_ITEM, HISTORY_ITEM, SWAP_ITEM, TIMES_ITEM};
		try {
			for (String item : items) {
				byte[] value = quietly(() -> store.readWalletSecret(oldId, item));
				byte[] present = quietly(() ->
						store.readWalletSecret(newId, item));
				try {
					if (present != null) {
						if (value != null && !Arrays.equals(present, value)
								&& !TIMES_ITEM.equals(item)) {
							throw new EthWalletException(
									EthWalletException.Reason.STORAGE_FAILED);
						}
						continue;
					}
					if (value == null) continue;
					quietly(() -> {
						store.writeWalletSecret(newId, item, value);
						return null;
					});
					byte[] back = quietly(() ->
							store.readWalletSecret(newId, item));
					boolean same = back != null && Arrays.equals(back, value);
					if (back != null) Arrays.fill(back, (byte) 0);
					if (!same) {
						throw new EthWalletException(
								EthWalletException.Reason.STORAGE_FAILED);
					}
				} finally {
					if (value != null) Arrays.fill(value, (byte) 0);
					if (present != null) Arrays.fill(present, (byte) 0);
				}
			}
			if (!removeOld) return;
			for (String item : items) {
				quietly(() -> {
					store.removeWalletSecret(oldId, item);
					return null;
				});
			}
		} catch (EthWalletException e) {
			throw e;
		} catch (Exception e) {
			throw new EthWalletException(
					EthWalletException.Reason.STORAGE_FAILED);
		}
	}

	private <T> T quietly(Callable<T> access) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).quietly(access);
		}
		return access.call();
	}
}
