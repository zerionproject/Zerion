package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorVaults {

	public static final String ACTIVE = "ActiveVault";
	public static final String RETIRING = "RetiringVault";
	private static final int MAX_KEY_TEXT = 160;
	private static final String MAIN_KEY = "pub_key";

	private final Set<String> active;
	private final Set<String> retiring;
	private final Set<String> known;
	private final Map<String, Set<String>> keys;
	private final Set<String> keyless;

	private ThorVaults(Set<String> active, Set<String> retiring,
			Set<String> known, Map<String, Set<String>> keys,
			Set<String> keyless) {
		this.active = active;
		this.retiring = retiring;
		this.known = known;
		this.keys = keys;
		this.keyless = keyless;
	}

	public boolean keyed(String chain, String address) {
		String k = key(chain, address);
		return keys.containsKey(k) && !keyless.contains(k);
	}

	public Set<String> keysOf(String chain, String address) {
		Set<String> found = keys.get(key(chain, address));
		return found == null ? Collections.emptySet()
				: Collections.unmodifiableSet(found);
	}

	public boolean names(String normalAddress) {
		return known.contains(normalAddress);
	}

	private static String key(String chain, String address) {
		return chain.toUpperCase(Locale.ROOT) + ":"
				+ address.toLowerCase(Locale.ROOT);
	}

	public boolean isActive(String chain, String address) {
		String k = key(chain, address);
		return active.contains(k) && !retiring.contains(k);
	}

	public boolean isRetiring(String chain, String address) {
		return retiring.contains(key(chain, address));
	}

	private static boolean has(Map<String, Object> v, String field)
			throws SwapException {
		String k = ThorJson.optStr(v, field);
		return k != null && !k.isEmpty();
	}

	private static Set<String> vaultKeys(Map<String, Object> v)
			throws SwapException {
		Set<String> out = new HashSet<>();
		for (String field : new String[] {MAIN_KEY, "pub_key_eddsa"}) {
			String k = ThorJson.optStr(v, field);
			if (k == null || k.isEmpty()) continue;
			if (k.length() > MAX_KEY_TEXT) throw ThorJson.malformed();
			out.add(k);
		}
		return out;
	}

	private static void collect(Map<String, Object> v,
			@Nullable Set<String> target, Set<String> known,
			Map<String, Set<String>> keys, Set<String> keyless)
			throws SwapException {
		Set<String> own = target == null ? Collections.emptySet()
				: vaultKeys(v);
		boolean named = target != null && has(v, MAIN_KEY);
		if (!ThorJson.has(v, "addresses")) throw ThorJson.malformed();
		for (Object a : ThorJson.arr(v.get("addresses"))) {
			Map<String, Object> e = ThorJson.obj(a);
			String chain = ThorJson.str(e, "chain");
			String address = ThorJson.str(e, "address");
			if (chain.isEmpty() || address.isEmpty()) {
				throw ThorJson.malformed();
			}
			known.add(SwapAddress.normal(address));
			if (target == null) continue;
			String k = key(chain, address);
			target.add(k);
			Set<String> held = keys.get(k);
			if (held == null) {
				held = new HashSet<>();
				keys.put(k, held);
			}
			held.addAll(own);
			if (!named) keyless.add(k);
		}
	}

	public static ThorVaults parse(@Nullable String json) throws SwapException {
		List<Object> list = ThorJson.arr(ThorJson.root(json));
		Set<String> active = new HashSet<>();
		Set<String> retiring = new HashSet<>();
		Set<String> known = new HashSet<>();
		Map<String, Set<String>> keys = new HashMap<>();
		Set<String> keyless = new HashSet<>();
		for (Object o : list) {
			Map<String, Object> v = ThorJson.obj(o);
			String status = ThorJson.str(v, "status");
			Set<String> target;
			if (ACTIVE.equals(status)) target = active;
			else if (RETIRING.equals(status)) target = retiring;
			else {
				try {
					collect(v, null, known, keys, keyless);
				} catch (SwapException ignored) {
				}
				continue;
			}
			collect(v, target, known, keys, keyless);
		}
		if (active.isEmpty()) throw ThorJson.malformed();
		return new ThorVaults(active, retiring, known, keys, keyless);
	}
}
