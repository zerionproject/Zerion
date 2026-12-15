package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.math.BigInteger;
import java.util.Iterator;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSettings {

	public static final String SECTION = "eth";
	public static final String NAME = "nm";
	public static final String ADDRESS = "addr";
	public static final String START_BLOCK = "sb";
	public static final String JOURNAL_EXISTS = "jx";
	public static final String PRICE_RATES = "ethPriceRates";
	public static final String PRICE_AT = "ethPriceAt";

	private static final Pattern DECIMAL =
			Pattern.compile("^(0|[1-9][0-9]{0,18})$");

	public static final class Cached {

		public final EthPrice.Rates rates;
		public final long at;

		Cached(EthPrice.Rates rates, long at) {
			this.rates = rates;
			this.at = at;
		}
	}

	private final XmrStore store;

	public EthSettings(XmrStore store) {
		this.store = store;
	}

	private JSONObject read() throws Exception {
		String json = EthQuiet.read(store);
		return json == null ? new JSONObject() : new JSONObject(json);
	}

	@Nullable
	private JSONObject wallet(String walletId) {
		try {
			JSONObject section = read().optJSONObject(SECTION);
			return section == null ? null : section.optJSONObject(walletId);
		} catch (Exception e) {
			return null;
		}
	}

	public void saveWallet(String walletId, String name, EthAddress address,
			@Nullable BigInteger startBlock) throws Exception {
		mutate(walletId, w -> {
			w.put(NAME, name);
			w.put(ADDRESS, address.toChecksumString());
			if (startBlock != null) w.put(START_BLOCK, startBlock.toString());
		});
	}

	public String displayName(String walletId, String fallback) {
		JSONObject w = wallet(walletId);
		String nm = w == null ? "" : w.optString(NAME, "");
		return nm.isEmpty() ? fallback : nm;
	}

	public void saveDisplayName(String walletId, String name) throws Exception {
		mutate(walletId, w -> w.put(NAME, name));
	}

	@Nullable
	public EthAddress address(String walletId) {
		JSONObject w = wallet(walletId);
		if (w == null) return null;
		String text = w.optString(ADDRESS, "");
		EthAddress.Form form = EthAddress.form(text);
		if (form != EthAddress.Form.CHECKSUMMED) return null;
		return EthAddress.parse(text);
	}

	@Nullable
	public BigInteger startBlock(String walletId) {
		JSONObject w = wallet(walletId);
		if (w == null) return null;
		String text = w.optString(START_BLOCK, "");
		return DECIMAL.matcher(text).matches() ? new BigInteger(text) : null;
	}

	public void saveStartBlock(String walletId, BigInteger block)
			throws Exception {
		if (block.signum() < 0) throw new IllegalArgumentException("block");
		mutate(walletId, w -> w.put(START_BLOCK, block.toString()));
	}

	public boolean journalExists(String walletId) {
		try {
			JSONObject section = read().optJSONObject(SECTION);
			JSONObject w = section == null ? null
					: section.optJSONObject(walletId);
			return w != null && w.optBoolean(JOURNAL_EXISTS, false);
		} catch (Exception e) {
			return true;
		}
	}

	public void markJournal(String walletId) throws Exception {
		mutate(walletId, w -> w.put(JOURNAL_EXISTS, true));
		if (!journalExists(walletId)) throw new IllegalStateException("marker");
	}

	public void move(String oldId, String newId) throws Exception {
		synchronized (store.settingsMonitor()) {
			if (!copy(oldId, newId)) return;
			JSONObject all = read();
			JSONObject back = all.optJSONObject(SECTION);
			if (back == null) throw new IllegalStateException("read back");
			back.remove(oldId);
			all.put(SECTION, back);
			EthQuiet.write(store, all.toString());
		}
	}

	public boolean copy(String oldId, String newId) throws Exception {
		if (oldId.isEmpty() || newId.isEmpty() || oldId.equals(newId)) {
			throw new IllegalArgumentException("wallet");
		}
		synchronized (store.settingsMonitor()) {
			JSONObject o = read();
			JSONObject section = o.optJSONObject(SECTION);
			JSONObject w = section == null ? null : section.optJSONObject(oldId);
			if (w == null) return false;
			JSONObject present = section.optJSONObject(newId);
			if (present != null) {
				if (!same(present, w)) throw new IllegalStateException("target");
				return true;
			}
			section.put(newId, new JSONObject(w.toString()));
			o.put(SECTION, section);
			EthQuiet.write(store, o.toString());
			JSONObject back = read().optJSONObject(SECTION);
			JSONObject copied = back == null ? null : back.optJSONObject(newId);
			if (copied == null || !same(copied, w)) {
				throw new IllegalStateException("read back");
			}
			return true;
		}
	}

	private static boolean same(JSONObject a, JSONObject b) {
		if (a.length() != b.length()) return false;
		Iterator<String> keys = a.keys();
		while (keys.hasNext()) {
			String k = keys.next();
			if (!b.has(k)) return false;
			if (!String.valueOf(a.opt(k)).equals(String.valueOf(b.opt(k)))) {
				return false;
			}
		}
		return true;
	}

	public void removeWallet(String walletId) throws Exception {
		synchronized (store.settingsMonitor()) {
			JSONObject o = read();
			JSONObject section = o.optJSONObject(SECTION);
			if (section != null && section.has(walletId)) {
				section.remove(walletId);
				o.put(SECTION, section);
				EthQuiet.write(store, o.toString());
			}
		}
	}

	public void saveRates(EthPrice.Rates rates, long now) {
		try {
			synchronized (store.settingsMonitor()) {
				JSONObject o = read();
				o.put(PRICE_RATES, rates.serialize());
				o.put(PRICE_AT, now);
				EthQuiet.write(store, o.toString());
			}
		} catch (Exception ignored) {
		}
	}

	@Nullable
	public Cached cachedRates() {
		try {
			JSONObject o = read();
			String text = o.optString(PRICE_RATES, "");
			long at = o.optLong(PRICE_AT, 0);
			if (text.isEmpty() || at <= 0) return null;
			return new Cached(EthPrice.Rates.parse(text), at);
		} catch (Exception e) {
			return null;
		}
	}

	private interface Mutation {
		void apply(JSONObject wallet) throws Exception;
	}

	private void mutate(String walletId, Mutation m) throws Exception {
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		synchronized (store.settingsMonitor()) {
			JSONObject o = read();
			JSONObject section = o.optJSONObject(SECTION);
			if (section == null) section = new JSONObject();
			JSONObject w = section.optJSONObject(walletId);
			if (w == null) w = new JSONObject();
			m.apply(w);
			section.put(walletId, w);
			o.put(SECTION, section);
			EthQuiet.write(store, o.toString());
		}
	}
}
