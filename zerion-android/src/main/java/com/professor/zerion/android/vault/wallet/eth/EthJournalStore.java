package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.concurrent.Callable;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthJournalStore {

	public static final String JOURNAL_ITEM = "ETHJ";
	public static final String HISTORY_ITEM = "ETHH";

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

	private final XmrStore store;

	public EthJournalStore(XmrStore store) {
		this.store = store;
	}

	public Status read(String walletId) {
		byte[] raw;
		try {
			raw = quietly(() -> store.readWalletSecret(walletId, JOURNAL_ITEM));
		} catch (Exception e) {
			return new Status(Kind.CORRUPTED, EthJournal.empty());
		}
		if (raw == null) return new Status(Kind.ABSENT, EthJournal.empty());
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

	public void remove(String walletId) throws Exception {
		quietly(() -> {
			store.removeWalletSecret(walletId, JOURNAL_ITEM);
			store.removeWalletSecret(walletId, HISTORY_ITEM);
			return null;
		});
	}

	private <T> T quietly(Callable<T> access) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).quietly(access);
		}
		return access.call();
	}
}
