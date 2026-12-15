package com.professor.zerion.android.vault.wallet;

import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.LongFunction;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import javax.annotation.Nullable;

@NotNullByDefault
public final class WalletBalanceCache {

	public static final String ITEM_NAME = "seen-balance";
	static final long REWRITE_AFTER_MS = 5L * 60L * 1000L;
	private static final byte FORMAT = 1;
	private static final byte FORMAT_ASSETS = 2;
	private static final int SIZE = 1 + 8 + 8;
	static final int MAX_AMOUNT_BYTES = 32;

	public enum Asset {
		ETH(0, "ETH", 18),
		DAI(1, "DAI", 18),
		USDT(2, "USDT", 6),
		USDC(3, "USDC", 6);

		public final int id;
		public final String symbol;
		public final int decimals;

		Asset(int id, String symbol, int decimals) {
			this.id = id;
			this.symbol = symbol;
			this.decimals = decimals;
		}

		@Nullable
		public static Asset fromId(int id) {
			for (Asset a : values()) {
				if (a.id == id) return a;
			}
			return null;
		}
	}

	public static final class Seen {

		public final long amount;
		public final long at;
		private final Map<Asset, BigInteger> assets;

		public Seen(long amount, long at) {
			this.amount = amount;
			this.at = at;
			this.assets = Collections.emptyMap();
		}

		public Seen(Map<Asset, BigInteger> assets, long at) {
			if (!validAssets(assets)) {
				throw new IllegalArgumentException("invalid balances");
			}
			this.amount = 0;
			this.at = at;
			this.assets = Collections.unmodifiableMap(new EnumMap<>(assets));
		}

		public boolean hasAssets() {
			return !assets.isEmpty();
		}

		public Map<Asset, BigInteger> assets() {
			return assets;
		}

		boolean sameBalance(Seen other) {
			return amount == other.amount && assets.equals(other.assets);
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

	public static boolean holdsAssets(WalletCoin coin) {
		return coin == WalletCoin.ETH;
	}

	public boolean remember(String walletId, long amount) {
		if (amount < 0) return false;
		return remember(walletId, false, at -> new Seen(amount, at));
	}

	public boolean remember(String walletId, Map<Asset, BigInteger> amounts) {
		Map<Asset, BigInteger> copy;
		try {
			copy = new EnumMap<>(amounts);
		} catch (RuntimeException e) {
			return false;
		}
		if (!validAssets(copy)) return false;
		return remember(walletId, true, at -> new Seen(copy, at));
	}

	private boolean remember(String walletId, boolean assets,
			LongFunction<Seen> seenAt) {
		if (walletId.isEmpty() || !open.getAsBoolean()) {
			return false;
		}
		long now = clock.getAsLong();
		Seen next = seenAt.apply(now);
		synchronized (written) {
			Seen last = written.get(walletId);
			if (last != null && last.sameBalance(next) && now >= last.at
					&& now - last.at < REWRITE_AFTER_MS) {
				return false;
			}
			if (ownPassword.contains(walletId)) return false;
		}
		WalletRecord record = recordOf(walletId);
		if (record == null || holdsAssets(record.coin) != assets) return false;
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
		byte[] value = next.hasAssets() ? encode(next.assets, now)
				: encode(next.amount, now);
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
			written.put(walletId, next);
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

	static boolean validAssets(Map<Asset, BigInteger> assets) {
		if (assets.isEmpty()) return false;
		for (Map.Entry<Asset, BigInteger> e : assets.entrySet()) {
			BigInteger v = e.getValue();
			if (e.getKey() == null || v == null || v.signum() < 0
					|| v.bitLength() > MAX_AMOUNT_BYTES * 8) {
				return false;
			}
		}
		return true;
	}

	static byte[] encode(long amount, long at) {
		return ByteBuffer.allocate(SIZE).put(FORMAT).putLong(amount).putLong(at)
				.array();
	}

	static byte[] encode(Map<Asset, BigInteger> assets, long at) {
		Map<Asset, BigInteger> sorted = new EnumMap<>(assets);
		if (!validAssets(sorted)) {
			throw new IllegalArgumentException("invalid balances");
		}
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(FORMAT_ASSETS);
		out.write(sorted.size());
		for (Map.Entry<Asset, BigInteger> e : sorted.entrySet()) {
			byte[] amount = unsigned(e.getValue());
			out.write(e.getKey().id);
			out.write(amount.length);
			out.write(amount, 0, amount.length);
			Arrays.fill(amount, (byte) 0);
		}
		byte[] time = ByteBuffer.allocate(8).putLong(at).array();
		out.write(time, 0, time.length);
		return out.toByteArray();
	}

	private static byte[] unsigned(BigInteger v) {
		if (v.signum() == 0) return new byte[0];
		byte[] raw = v.toByteArray();
		if (raw[0] != 0) return raw;
		byte[] trimmed = Arrays.copyOfRange(raw, 1, raw.length);
		Arrays.fill(raw, (byte) 0);
		return trimmed;
	}

	@Nullable
	static Seen decode(byte[] stored) {
		if (stored.length == 0) return null;
		if (stored[0] == FORMAT_ASSETS) return decodeAssets(stored);
		if (stored.length != SIZE || stored[0] != FORMAT) return null;
		ByteBuffer b = ByteBuffer.wrap(stored, 1, SIZE - 1);
		long amount = b.getLong();
		long at = b.getLong();
		if (amount < 0 || at <= 0) return null;
		return new Seen(amount, at);
	}

	@Nullable
	private static Seen decodeAssets(byte[] stored) {
		int end = stored.length - 8;
		if (end < 2) return null;
		int count = stored[1] & 0xff;
		if (count < 1 || count > Asset.values().length) return null;
		Map<Asset, BigInteger> assets = new EnumMap<>(Asset.class);
		int pos = 2;
		int lastId = -1;
		for (int i = 0; i < count; i++) {
			if (pos + 2 > end) return null;
			int id = stored[pos] & 0xff;
			int length = stored[pos + 1] & 0xff;
			pos += 2;
			Asset asset = Asset.fromId(id);
			if (asset == null || id <= lastId) return null;
			lastId = id;
			if (length > MAX_AMOUNT_BYTES || pos + length > end) return null;
			if (length > 0 && stored[pos] == 0) return null;
			BigInteger value;
			if (length == 0) {
				value = BigInteger.ZERO;
			} else {
				byte[] raw = Arrays.copyOfRange(stored, pos, pos + length);
				value = new BigInteger(1, raw);
				Arrays.fill(raw, (byte) 0);
			}
			assets.put(asset, value);
			pos += length;
		}
		if (pos != end) return null;
		long at = ByteBuffer.wrap(stored, end, 8).getLong();
		if (at <= 0) return null;
		return new Seen(assets, at);
	}

	private <T> T quietly(Callable<T> access) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).quietly(access);
		}
		return access.call();
	}
}
