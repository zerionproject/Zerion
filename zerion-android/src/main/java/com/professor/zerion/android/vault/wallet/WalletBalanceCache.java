package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import javax.annotation.Nullable;

@NotNullByDefault
public final class WalletBalanceCache {

	public static final String ITEM_NAME = "seen-balance";
	static final long REWRITE_AFTER_MS = 5L * 60L * 1000L;
	private static final byte FORMAT = 1;
	private static final int SIZE = 1 + 8 + 8;

	public static final class Seen {

		public final long amount;
		public final long at;

		public Seen(long amount, long at) {
			this.amount = amount;
			this.at = at;
		}
	}

	private final XmrStore store;
	private final BooleanSupplier open;
	private final LongSupplier clock;
	private final Predicate<String> moneroViewable;
	private final Map<String, Seen> written = new HashMap<>();
	private final Set<String> ownPassword = new HashSet<>();

	public WalletBalanceCache(XmrStore store, BooleanSupplier open) {
		this(store, open, System::currentTimeMillis);
	}

	public WalletBalanceCache(XmrStore store, BooleanSupplier open,
			LongSupplier clock) {
		this(store, open, clock, id -> false);
	}

	public WalletBalanceCache(XmrStore store, BooleanSupplier open,
			Predicate<String> moneroViewable) {
		this(store, open, System::currentTimeMillis, moneroViewable);
	}

	public WalletBalanceCache(XmrStore store, BooleanSupplier open,
			LongSupplier clock, Predicate<String> moneroViewable) {
		this.store = store;
		this.open = open;
		this.clock = clock;
		this.moneroViewable = moneroViewable;
	}

	public static boolean shownWithoutOwnPassword(WalletRecord w,
			Predicate<String> moneroViewable) {
		if (!w.hasPassword) return true;
		if (w.coin != WalletCoin.XMR) return false;
		try {
			return moneroViewable.test(w.id);
		} catch (RuntimeException e) {
			return false;
		}
	}

	public boolean remember(String walletId, long amount) {
		if (amount < 0 || walletId.isEmpty() || !open.getAsBoolean()) {
			return false;
		}
		long now = clock.getAsLong();
		synchronized (written) {
			Seen last = written.get(walletId);
			if (last != null && last.amount == amount && now >= last.at
					&& now - last.at < REWRITE_AFTER_MS) {
				return false;
			}
			if (ownPassword.contains(walletId)) return false;
		}
		WalletRecord record = recordOf(walletId);
		if (record == null) return false;
		boolean allowed;
		try {
			allowed = quietly(() ->
					shownWithoutOwnPassword(record, moneroViewable));
		} catch (Throwable e) {
			allowed = false;
		}
		if (!allowed) {
			try {
				forget(walletId);
			} catch (Throwable ignored) {
			}
			if (record.coin != WalletCoin.XMR) {
				synchronized (written) {
					ownPassword.add(walletId);
				}
			}
			return false;
		}
		byte[] value = encode(amount, now);
		try {
			quietly(() -> {
				store.writeWalletSecret(walletId, ITEM_NAME, value);
				return null;
			});
		} catch (Throwable e) {
			return false;
		} finally {
			Arrays.fill(value, (byte) 0);
		}
		synchronized (written) {
			written.put(walletId, new Seen(amount, now));
		}
		if (!open.getAsBoolean()) forgetMemory();
		return true;
	}

	@Nullable
	public Seen read(String walletId) {
		if (!open.getAsBoolean()) return null;
		byte[] stored;
		try {
			stored = quietly(() -> store.readWalletSecret(walletId, ITEM_NAME));
		} catch (Throwable e) {
			return null;
		}
		if (stored == null) return null;
		try {
			return decode(stored);
		} finally {
			Arrays.fill(stored, (byte) 0);
		}
	}

	public void forget(String walletId) throws Exception {
		synchronized (written) {
			written.remove(walletId);
		}
		quietly(() -> {
			store.removeWalletSecret(walletId, ITEM_NAME);
			return null;
		});
	}

	public void forgetMemory() {
		synchronized (written) {
			written.clear();
			ownPassword.clear();
		}
	}

	public boolean holdsMemory() {
		synchronized (written) {
			return !written.isEmpty() || !ownPassword.isEmpty();
		}
	}

	@Nullable
	private WalletRecord recordOf(String walletId) {
		List<WalletRecord> all;
		try {
			all = quietly(store::listWallets);
		} catch (Throwable e) {
			return null;
		}
		for (WalletRecord w : all) {
			if (w.id.equals(walletId)) return w;
		}
		return null;
	}

	static byte[] encode(long amount, long at) {
		return ByteBuffer.allocate(SIZE).put(FORMAT).putLong(amount).putLong(at)
				.array();
	}

	@Nullable
	static Seen decode(byte[] stored) {
		if (stored.length != SIZE || stored[0] != FORMAT) return null;
		ByteBuffer b = ByteBuffer.wrap(stored, 1, SIZE - 1);
		long amount = b.getLong();
		long at = b.getLong();
		if (amount < 0 || at <= 0) return null;
		return new Seen(amount, at);
	}

	private <T> T quietly(Callable<T> access) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).quietly(access);
		}
		return access.call();
	}
}
