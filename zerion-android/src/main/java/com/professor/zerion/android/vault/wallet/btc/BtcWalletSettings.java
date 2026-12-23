package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.privacy.PrivacyStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public final class BtcWalletSettings {

	public interface PrivacyMutation {
		void apply(JSONObject walletPrivacy) throws Exception;
	}

	public static final class CachedPrice {

		public final String ratesJson;
		public final long at;

		CachedPrice(String ratesJson, long at) {
			this.ratesJson = ratesJson;
			this.at = at;
		}
	}

	public static final String SHOW_FIAT = "showFiat";
	public static final String CURRENCY = "currency";
	public static final String DEFAULT_CURRENCY = "USD";
	static final String PRICE_GUARD = "priceGuard";

	private static final long PENDING_RETENTION_MS = 7L * 24 * 3600 * 1000;
	static final String TX_TIMES = "txt";
	static final int MAX_TX_TIMES = 1000;
	static final long SEEN_GRACE_MS = 24L * 60L * 60L * 1000L;
	private static final String[] WALLET_SECTIONS =
			{"privacy", "recv", "chg", "pending", "btc", "fee", TX_TIMES};

	private final WalletStore store;

	public BtcWalletSettings(WalletStore store) {
		this.store = store;
	}

	public Object lock() {
		return store.settingsLock;
	}

	public JSONObject read() throws Exception {
		String json = store.readSettings();
		return json == null ? new JSONObject() : new JSONObject(json);
	}

	@Nullable
	public JSONObject readIfPresent() throws Exception {
		String json = store.readSettings();
		return json == null ? null : new JSONObject(json);
	}

	public JSONObject readQuiet() throws Exception {
		String json = store.readSettingsQuiet();
		return json == null ? new JSONObject() : new JSONObject(json);
	}

	public void write(JSONObject o) throws Exception {
		store.writeSettings(o.toString());
	}

	public void writeQuiet(JSONObject o) throws Exception {
		store.writeSettingsQuiet(o.toString());
	}

	public String currency() {
		try {
			return currencyIn(readIfPresent());
		} catch (Throwable ignored) {
			return DEFAULT_CURRENCY;
		}
	}

	public static String currencyIn(@Nullable JSONObject settings) {
		if (settings == null) return DEFAULT_CURRENCY;
		String chosen = settings.optString(CURRENCY, "");
		return chosen.isEmpty() ? DEFAULT_CURRENCY : chosen;
	}

	public void saveCurrency(String cur) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				o.put(CURRENCY, cur);
				write(o);
			}
		} catch (Throwable ignored) {
		}
	}

	public boolean showFiat() {
		try {
			JSONObject o = readIfPresent();
			return o == null || o.optBoolean(SHOW_FIAT, true);
		} catch (Throwable e) {
			return false;
		}
	}

	public boolean saveShowFiat(boolean show) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				o.put(SHOW_FIAT, show);
				write(o);
			}
			return true;
		} catch (Throwable e) {
			return false;
		}
	}

	public CachedPrice cachedPrice() throws Exception {
		JSONObject o = read();
		return new CachedPrice(o.optString("priceRates", ""),
				o.optLong("priceAt", 0));
	}

	@Nullable
	public BtcPrice.Rates accepted(@Nullable BtcPrice.Rates read) {
		return accepted(read, System.currentTimeMillis());
	}

	@Nullable
	BtcPrice.Rates accepted(@Nullable BtcPrice.Rates read, long now) {
		if (read == null || read.isEmpty()) return read;
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				BtcPrice.Guarded g = BtcPrice.guarded(read,
						o.optString(PRICE_GUARD, ""),
						BtcPrice.Rates.fromJson(o.optString("priceRates", "")),
						o.optLong("priceAt", 0), now);
				o.put(PRICE_GUARD, g.guard);
				write(o);
				return g.rates;
			}
		} catch (Throwable e) {
			return null;
		}
	}

	public void saveRates(BtcPrice.Rates r) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				o.put("priceRates", r.toJson());
				o.put("priceAt", System.currentTimeMillis());
				write(o);
			}
		} catch (Throwable ignored) {
		}
	}

	public int receiveIndex(String walletId) {
		return walletIndex("recv", walletId);
	}

	public int changeIndex(String walletId) {
		return walletIndex("chg", walletId);
	}

	public void raiseReceiveIndex(String walletId, int index) {
		raiseWalletIndex("recv", walletId, index);
	}

	public void raiseChangeIndex(String walletId, int index) {
		raiseWalletIndex("chg", walletId, index);
	}

	private int walletIndex(String section, String walletId) {
		try {
			JSONObject indexes = read().optJSONObject(section);
			if (indexes != null) {
				return Math.max(0, indexes.optInt(walletId, 0));
			}
		} catch (Throwable ignored) {
		}
		return 0;
	}

	private void raiseWalletIndex(String section, String walletId,
			int index) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				JSONObject indexes = o.optJSONObject(section);
				if (indexes == null) {
					indexes = new JSONObject();
				}
				if (index > indexes.optInt(walletId, 0)) {
					indexes.put(walletId, index);
					o.put(section, indexes);
					write(o);
				}
			}
		} catch (Throwable ignored) {
		}
	}

	public static final class TxTimes {

		public static final TxTimes NONE = new TxTimes(
				new java.util.HashMap<>(), new java.util.HashMap<>());

		private final Map<Integer, Long> blocks;
		private final Map<String, Long> seen;
		private final Map<String, Long> missing;

		TxTimes(Map<Integer, Long> blocks, Map<String, Long> seen) {
			this(blocks, seen, new java.util.HashMap<>());
		}

		TxTimes(Map<Integer, Long> blocks, Map<String, Long> seen,
				Map<String, Long> missing) {
			this.blocks = java.util.Collections.unmodifiableMap(
					new java.util.HashMap<>(blocks));
			this.seen = java.util.Collections.unmodifiableMap(
					new java.util.HashMap<>(seen));
			Map<String, Long> gone = new java.util.HashMap<>();
			for (Map.Entry<String, Long> e : missing.entrySet()) {
				if (seen.containsKey(e.getKey())) {
					gone.put(e.getKey(), e.getValue());
				}
			}
			this.missing = java.util.Collections.unmodifiableMap(gone);
		}

		public long missingSince(String txid) {
			Long t = missing.get(txid);
			return t == null ? 0L : t;
		}

		public long blockTime(int height) {
			Long t = blocks.get(height);
			return t == null ? 0L : t;
		}

		public long firstSeen(String txid) {
			Long t = seen.get(txid);
			return t == null ? 0L : t;
		}

		public Map<Integer, Long> blocks() {
			return blocks;
		}

		public Map<String, Long> seen() {
			return seen;
		}

		public int blockCount() {
			return blocks.size();
		}

		public int seenCount() {
			return seen.size();
		}
	}

	public TxTimes txTimes(String walletId) {
		try {
			return parseTxTimes(timesOf(read(), walletId));
		} catch (Throwable ignored) {
			return TxTimes.NONE;
		}
	}

	@Nullable
	private static JSONObject timesOf(JSONObject root, String walletId) {
		JSONObject all = root.optJSONObject(TX_TIMES);
		return all == null ? null : all.optJSONObject(walletId);
	}

	private static TxTimes parseTxTimes(@Nullable JSONObject w) {
		if (w == null) return TxTimes.NONE;
		Map<Integer, Long> blocks = new java.util.HashMap<>();
		Map<String, Long> seen = new java.util.HashMap<>();
		JSONObject b = w.optJSONObject("b");
		if (b != null) {
			java.util.Iterator<String> keys = b.keys();
			while (keys.hasNext()) {
				String k = keys.next();
				long t = b.optLong(k, 0L);
				try {
					int height = Integer.parseInt(k);
					if (height > 0 && t > 0) blocks.put(height, t);
				} catch (NumberFormatException ignored) {
				}
			}
		}
		JSONObject sn = w.optJSONObject("s");
		if (sn != null) {
			java.util.Iterator<String> keys = sn.keys();
			while (keys.hasNext()) {
				String k = keys.next();
				long t = sn.optLong(k, 0L);
				if (t > 0) seen.put(k, t);
			}
		}
		Map<String, Long> missing = new java.util.HashMap<>();
		JSONObject gone = w.optJSONObject("a");
		if (gone != null) {
			java.util.Iterator<String> keys = gone.keys();
			while (keys.hasNext()) {
				String k = keys.next();
				long t = gone.optLong(k, 0L);
				if (t > 0) missing.put(k, t);
			}
		}
		return new TxTimes(blocks, seen, missing);
	}

	public TxTimes rememberBlockTime(String walletId, int height,
			long seconds) {
		if (height <= 0 || seconds <= 0) return txTimes(walletId);
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				TxTimes now = parseTxTimes(timesOf(o, walletId));
				if (now.blockTime(height) == seconds) return now;
				Map<Integer, Long> blocks = new java.util.TreeMap<>(now.blocks);
				blocks.put(height, seconds);
				while (blocks.size() > MAX_TX_TIMES) {
					blocks.remove(blocks.keySet().iterator().next());
				}
				TxTimes next = new TxTimes(blocks, now.seen, now.missing);
				writeTxTimes(o, walletId, next);
				return next;
			}
		} catch (Throwable ignored) {
			return txTimes(walletId);
		}
	}

	public TxTimes noteUnconfirmed(String walletId, Set<String> unconfirmed,
			Set<Integer> heights, long nowMs) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				TxTimes now = parseTxTimes(timesOf(o, walletId));
				Map<String, Long> seen = new java.util.HashMap<>();
				Map<String, Long> missing = new java.util.HashMap<>();
				for (Map.Entry<String, Long> e : now.seen.entrySet()) {
					String txid = e.getKey();
					if (unconfirmed.contains(txid)) continue;
					long since = now.missingSince(txid);
					if (since <= 0 || since > nowMs) since = nowMs;
					if (nowMs - since >= SEEN_GRACE_MS) continue;
					seen.put(txid, e.getValue());
					missing.put(txid, since);
				}
				for (String txid : unconfirmed) {
					long at = now.firstSeen(txid);
					seen.put(txid, at > 0 ? at : nowMs);
				}
				if (seen.size() > MAX_TX_TIMES) {
					List<String> order = new ArrayList<>(seen.keySet());
					final Map<String, Long> times = seen;
					final Map<String, Long> gone = missing;
					java.util.Collections.sort(order, (x, y) -> {
						boolean xg = gone.containsKey(x);
						boolean yg = gone.containsKey(y);
						if (xg != yg) return xg ? -1 : 1;
						int c = Long.compare(times.get(x), times.get(y));
						return c != 0 ? c : x.compareTo(y);
					});
					for (int i = 0; seen.size() > MAX_TX_TIMES; i++) {
						seen.remove(order.get(i));
						missing.remove(order.get(i));
					}
				}
				Map<Integer, Long> blocks = new java.util.HashMap<>();
				for (Map.Entry<Integer, Long> e : now.blocks.entrySet()) {
					if (heights.contains(e.getKey())) {
						blocks.put(e.getKey(), e.getValue());
					}
				}
				if (seen.equals(now.seen) && blocks.equals(now.blocks)
						&& missing.equals(now.missing)) {
					return now;
				}
				TxTimes next = new TxTimes(blocks, seen, missing);
				writeTxTimes(o, walletId, next);
				return next;
			}
		} catch (Throwable ignored) {
			return txTimes(walletId);
		}
	}

	private void writeTxTimes(JSONObject root, String walletId, TxTimes t)
			throws Exception {
		JSONObject all = root.optJSONObject(TX_TIMES);
		if (all == null) all = new JSONObject();
		if (t.blocks.isEmpty() && t.seen.isEmpty()) {
			if (!all.has(walletId)) return;
			all.remove(walletId);
		} else {
			JSONObject b = new JSONObject();
			for (Map.Entry<Integer, Long> e : t.blocks.entrySet()) {
				b.put(String.valueOf(e.getKey()), e.getValue().longValue());
			}
			JSONObject sn = new JSONObject();
			for (Map.Entry<String, Long> e : t.seen.entrySet()) {
				sn.put(e.getKey(), e.getValue().longValue());
			}
			JSONObject w = new JSONObject();
			w.put("b", b);
			w.put("s", sn);
			if (!t.missing.isEmpty()) {
				JSONObject gone = new JSONObject();
				for (Map.Entry<String, Long> e : t.missing.entrySet()) {
					gone.put(e.getKey(), e.getValue().longValue());
				}
				w.put("a", gone);
			}
			all.put(walletId, w);
		}
		root.put(TX_TIMES, all);
		write(root);
	}

	public String displayName(String walletId, String fallback) {
		try {
			JSONObject btc = read().optJSONObject("btc");
			if (btc != null) {
				JSONObject w = btc.optJSONObject(walletId);
				if (w != null) {
					String nm = w.optString("nm", "");
					if (!nm.isEmpty()) {
						return nm;
					}
				}
			}
		} catch (Throwable ignored) {
		}
		return fallback;
	}

	public void saveDisplayName(String walletId, String name)
			throws Exception {
		synchronized (store.settingsLock) {
			JSONObject o = read();
			JSONObject btc = o.optJSONObject("btc");
			if (btc == null) {
				btc = new JSONObject();
			}
			JSONObject w = btc.optJSONObject(walletId);
			if (w == null) {
				w = new JSONObject();
			}
			w.put("nm", name);
			btc.put(walletId, w);
			o.put("btc", btc);
			write(o);
		}
	}

	public JSONObject privacy(String walletId) {
		try {
			JSONObject priv = read().optJSONObject("privacy");
			if (priv != null) {
				JSONObject w = priv.optJSONObject(walletId);
				if (w != null) {
					return w;
				}
			}
		} catch (Throwable ignored) {
		}
		return new JSONObject();
	}

	public void mutatePrivacy(String walletId, PrivacyMutation mutation) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				JSONObject priv = o.optJSONObject("privacy");
				if (priv == null) {
					priv = new JSONObject();
				}
				JSONObject w = priv.optJSONObject(walletId);
				if (w == null) {
					w = new JSONObject();
				}
				mutation.apply(w);
				priv.put(walletId, w);
				o.put("privacy", priv);
				write(o);
			}
		} catch (Throwable ignored) {
		}
	}

	public FeeGuard.Store feeBaselineStore(String walletId) {
		return new FeeGuard.Store() {
			@Nullable
			@Override
			public String load() {
				try {
					JSONObject fee = readQuiet().optJSONObject("fee");
					JSONObject w = fee == null ? null
							: fee.optJSONObject(walletId);
					return w == null ? null : w.toString();
				} catch (Throwable e) {
					return null;
				}
			}

			@Override
			public void save(String json) {
				try {
					synchronized (store.settingsLock) {
						JSONObject o = readQuiet();
						JSONObject fee = o.optJSONObject("fee");
						if (fee == null) {
							fee = new JSONObject();
						}
						fee.put(walletId, new JSONObject(json));
						o.put("fee", fee);
						writeQuiet(o);
					}
				} catch (Throwable ignored) {
				}
			}
		};
	}

	public PrivacyStore privacyStore(String walletId) {
		return new PrivacyStore() {
			@Override
			public Set<String> frozen() {
				Set<String> s = new HashSet<>();
				JSONArray a = privacy(walletId).optJSONArray("frozen");
				if (a != null) {
					for (int i = 0; i < a.length(); i++) {
						s.add(a.optString(i));
					}
				}
				return s;
			}

			@Override
			public Map<String, String> labels() {
				return toMap(privacy(walletId).optJSONObject("labels"));
			}

			@Override
			public Map<String, String> originHints() {
				return toMap(privacy(walletId).optJSONObject("originHints"));
			}

			@Override
			public void setFrozen(String outpoint, boolean frozen) {
				mutatePrivacy(walletId, w -> {
					JSONArray a = w.optJSONArray("frozen");
					JSONArray next = new JSONArray();
					if (a != null) {
						for (int i = 0; i < a.length(); i++) {
							if (!a.optString(i).equals(outpoint)) {
								next.put(a.optString(i));
							}
						}
					}
					if (frozen) {
						next.put(outpoint);
					}
					w.put("frozen", next);
				});
			}

			@Override
			public void setLabel(String outpoint, @Nullable String label) {
				mutatePrivacy(walletId, w -> {
					JSONObject labels = w.optJSONObject("labels");
					if (labels == null) {
						labels = new JSONObject();
					}
					if (label == null || label.isEmpty()) {
						labels.remove(outpoint);
					} else {
						labels.put(outpoint, label);
					}
					w.put("labels", labels);
				});
			}

			@Override
			public void putOriginHint(String address, String clusterId) {
				mutatePrivacy(walletId, w -> {
					JSONObject hints = w.optJSONObject("originHints");
					if (hints == null) {
						hints = new JSONObject();
					}
					hints.put(address, clusterId);
					w.put("originHints", hints);
				});
			}
		};
	}

	private static Map<String, String> toMap(@Nullable JSONObject o) {
		Map<String, String> m = new HashMap<>();
		if (o != null) {
			Iterator<String> it = o.keys();
			while (it.hasNext()) {
				String k = it.next();
				m.put(k, o.optString(k));
			}
		}
		return m;
	}

	private static JSONObject pendingToJson(PendingTx tx)
			throws JSONException {
		JSONObject r = new JSONObject();
		r.put("id", tx.id);
		r.put("txid", tx.txid);
		r.put("rawHex", tx.rawHex);
		r.put("state", tx.state);
		r.put("createdAt", tx.createdAt);
		r.put("netSat", tx.netSat);
		JSONArray ops = new JSONArray();
		for (String op : tx.outpoints) {
			ops.put(op);
		}
		r.put("outpoints", ops);
		if (tx.silent) {
			r.put("silent", true);
			JSONArray scripts = new JSONArray();
			for (String sh : tx.inputScripts) {
				scripts.put(sh);
			}
			r.put("inputScripts", scripts);
		}
		if (tx.misses > 0) {
			r.put("misses", tx.misses);
			r.put("lastMissAt", tx.lastMissAt);
		}
		if (tx.spendHeight > 0) {
			r.put("spendHeight", tx.spendHeight);
		}
		if (tx.abandoned) {
			r.put("abandoned", true);
		}
		if (tx.firstSeenAt > 0) {
			r.put("firstSeenAt", tx.firstSeenAt);
		}
		if (tx.firstMissAt > 0) {
			r.put("firstMissAt", tx.firstMissAt);
		}
		if (!tx.broadcastHost.isEmpty()) {
			r.put("broadcastHost", tx.broadcastHost);
		}
		if (tx.paymentRecorded()) {
			r.put("amountSat", tx.amountSat);
			r.put("feeSat", tx.feeSat);
		}
		return r;
	}

	public PendingLog pendingLog(String walletId) {
		return new PendingLog() {
			@Override
			public List<PendingTx> all() {
				try {
					return allOrThrow();
				} catch (Throwable ignored) {
					return new ArrayList<>();
				}
			}

			@Override
			public List<PendingTx> allOrThrow() throws Exception {
				List<PendingTx> out = new ArrayList<>();
				JSONObject byWallet = read().optJSONObject("pending");
				if (byWallet == null) {
					return out;
				}
				JSONArray arr = byWallet.optJSONArray(walletId);
				if (arr == null) {
					return out;
				}
				for (int i = 0; i < arr.length(); i++) {
					JSONObject r = arr.getJSONObject(i);
					List<String> ops = new ArrayList<>();
					JSONArray oa = r.optJSONArray("outpoints");
					if (oa != null) {
						for (int j = 0; j < oa.length(); j++) {
							ops.add(oa.getString(j));
						}
					}
					List<String> scripts = new ArrayList<>();
					JSONArray sa = r.optJSONArray("inputScripts");
					if (sa != null) {
						for (int j = 0; j < sa.length(); j++) {
							scripts.add(sa.getString(j));
						}
					}
					out.add(new PendingTx(r.optString("id"),
							r.optString("txid"), r.optString("rawHex"), ops,
							r.optString("state"), r.optLong("createdAt"),
							r.optLong("netSat"), r.optBoolean("silent", false),
							scripts, Math.max(0, r.optInt("misses", 0)),
							r.optLong("lastMissAt", 0L),
							Math.max(0, r.optInt("spendHeight", 0)),
							r.optBoolean("abandoned", false),
							r.optLong("firstSeenAt", 0L),
							r.optLong("firstMissAt", r.optInt("misses", 0) > 0
									? r.optLong("lastMissAt", 0L) : 0L),
							r.optString("broadcastHost", ""),
							r.optLong("amountSat", -1L),
							r.optLong("feeSat", -1L)));
				}
				return out;
			}

			@Override
			public void put(PendingTx tx) {
				try {
					synchronized (store.settingsLock) {
						JSONObject o = read();
						JSONObject byWallet = o.optJSONObject("pending");
						if (byWallet == null) {
							byWallet = new JSONObject();
						}
						JSONArray arr = byWallet.optJSONArray(walletId);
						JSONArray next = new JSONArray();
						long cutoff = System.currentTimeMillis()
								- PENDING_RETENTION_MS;
						boolean replaced = false;
						if (arr != null) {
							for (int i = 0; i < arr.length(); i++) {
								JSONObject r = arr.getJSONObject(i);
								if (tx.id.equals(r.optString("id"))) {
									next.put(pendingToJson(tx));
									replaced = true;
									continue;
								}
								String st = r.optString("state");
								boolean resolved = PendingTx.SETTLED.equals(st)
										|| "failed".equals(st);
								if (resolved && r.optLong("createdAt") < cutoff) {
									continue;
								}
								next.put(r);
							}
						}
						if (!replaced) {
							next.put(pendingToJson(tx));
						}
						byWallet.put(walletId, next);
						o.put("pending", byWallet);
						write(o);
					}
				} catch (Throwable e) {
					throw new RuntimeException("pending persist failed", e);
				}
			}
		};
	}

	public void moveWalletRecords(String oldId, String newId)
			throws Exception {
		synchronized (store.settingsLock) {
			JSONObject o = read();
			boolean changed = false;
			for (String section : WALLET_SECTIONS) {
				JSONObject sub = o.optJSONObject(section);
				if (sub != null && sub.has(oldId)) {
					sub.put(newId, sub.get(oldId));
					sub.remove(oldId);
					o.put(section, sub);
					changed = true;
				}
			}
			if (changed) {
				write(o);
			}
		}
	}

	public void removeWalletRecords(String walletId) {
		try {
			synchronized (store.settingsLock) {
				JSONObject o = read();
				boolean changed = false;
				for (String section : WALLET_SECTIONS) {
					JSONObject sub = o.optJSONObject(section);
					if (sub != null && sub.has(walletId)) {
						sub.remove(walletId);
						o.put(section, sub);
						changed = true;
					}
				}
				if (changed) {
					write(o);
				}
			}
		} catch (Throwable ignored) {
		}
	}
}
