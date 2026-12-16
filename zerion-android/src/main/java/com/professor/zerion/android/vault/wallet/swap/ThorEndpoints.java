package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorEndpoints {

	public static final String DEFAULT_A =
			"https://gateway.liquify.com/chain/thorchain_api";
	public static final String DEFAULT_B = "https://thorchain.ibs.team/api";
	static final String SETTINGS_KEY = "_thor";

	public final boolean enabled;
	public final String a;
	public final String b;
	public final boolean blocked;

	public ThorEndpoints(boolean enabled, String a, String b) {
		this(enabled, a, b, false);
	}

	private ThorEndpoints(boolean enabled, String a, String b,
			boolean blocked) {
		this.enabled = enabled;
		this.a = a.trim();
		this.b = b.trim();
		this.blocked = blocked;
	}

	public static ThorEndpoints defaults() {
		return new ThorEndpoints(false, DEFAULT_A, DEFAULT_B);
	}

	static ThorEndpoints blockedUntilConfirmed() {
		return new ThorEndpoints(false, DEFAULT_A, DEFAULT_B, true);
	}

	public ThorEndpoints withEnabled(boolean on) {
		return new ThorEndpoints(on, a, b);
	}

	public ThorEndpoints withA(String url) {
		return new ThorEndpoints(enabled, url, b);
	}

	public ThorEndpoints withB(String url) {
		return new ThorEndpoints(enabled, a, url);
	}

	@Nullable
	public static EthEndpoint parse(String url) {
		if (url.trim().isEmpty()) return null;
		return EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				url.trim().equals(DEFAULT_A) || url.trim().equals(DEFAULT_B)
						? EthEndpoint.Source.DEFAULT
						: EthEndpoint.Source.USER, 0);
	}

	public static boolean validEntry(String url) {
		return url.trim().isEmpty() || parse(url) != null;
	}

	@Nullable
	public EthEndpoint endpointA() {
		return parse(a);
	}

	@Nullable
	public EthEndpoint endpointB() {
		return parse(b);
	}

	public boolean isValid() {
		return validEntry(a) && validEntry(b);
	}

	public boolean independent() {
		EthEndpoint x = endpointA();
		EthEndpoint y = endpointB();
		return x != null && y != null && !x.url.equals(y.url)
				&& !x.sameOperator(y);
	}

	public boolean usable() {
		return enabled && !blocked && independent();
	}

	public static ThorEndpoints load(XmrStore store) {
		try {
			synchronized (store.settingsMonitor()) {
				String json = read(store);
				if (json == null) return defaults();
				JSONObject root = new JSONObject(json);
				if (!root.has(EthSettings.SECTION)) return defaults();
				Object eth = root.get(EthSettings.SECTION);
				if (!(eth instanceof JSONObject)) return blockedUntilConfirmed();
				JSONObject e = (JSONObject) eth;
				if (!e.has(SETTINGS_KEY)) return defaults();
				Object t = e.get(SETTINGS_KEY);
				if (!(t instanceof JSONObject)) return blockedUntilConfirmed();
				JSONObject n = (JSONObject) t;
				Object on = n.has("on") ? n.get("on") : Boolean.FALSE;
				Object a = n.has("a") ? n.get("a") : DEFAULT_A;
				Object b = n.has("b") ? n.get("b") : DEFAULT_B;
				if (!(on instanceof Boolean) || !(a instanceof String)
						|| !(b instanceof String)) {
					return blockedUntilConfirmed();
				}
				String sb = ((String) b).trim().isEmpty() ? DEFAULT_B : (String) b;
				ThorEndpoints cfg = new ThorEndpoints((Boolean) on, (String) a,
						sb);
				return cfg.isValid() ? cfg : blockedUntilConfirmed();
			}
		} catch (Exception e) {
			return blockedUntilConfirmed();
		}
	}

	public void save(XmrStore store) throws Exception {
		if (!isValid()) throw new IllegalArgumentException("invalid entry");
		synchronized (store.settingsMonitor()) {
			String json = read(store);
			JSONObject root = json == null ? new JSONObject()
					: new JSONObject(json);
			JSONObject eth;
			if (root.has(EthSettings.SECTION)) {
				Object o = root.get(EthSettings.SECTION);
				if (!(o instanceof JSONObject)) {
					throw new IllegalStateException("settings");
				}
				eth = (JSONObject) o;
			} else {
				eth = new JSONObject();
			}
			JSONObject n = new JSONObject();
			n.put("on", enabled);
			n.put("a", a);
			n.put("b", b);
			eth.put(SETTINGS_KEY, n);
			root.put(EthSettings.SECTION, eth);
			write(store, root.toString());
		}
	}

	@Nullable
	private static String read(XmrStore store) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).readSettingsQuiet();
		}
		return store.readSettings();
	}

	private static void write(XmrStore store, String json) throws Exception {
		if (store instanceof WalletStore) {
			((WalletStore) store).writeSettingsQuiet(json);
		} else {
			store.writeSettings(json);
		}
	}
}
