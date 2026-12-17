package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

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

	private final Set<String> active;
	private final Set<String> retiring;
	private final Set<String> known;

	private ThorVaults(Set<String> active, Set<String> retiring,
			Set<String> known) {
		this.active = active;
		this.retiring = retiring;
		this.known = known;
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

	private static void collect(Map<String, Object> v,
			@Nullable Set<String> target, Set<String> known)
			throws SwapException {
		if (!ThorJson.has(v, "addresses")) throw ThorJson.malformed();
		for (Object a : ThorJson.arr(v.get("addresses"))) {
			Map<String, Object> e = ThorJson.obj(a);
			String chain = ThorJson.str(e, "chain");
			String address = ThorJson.str(e, "address");
			if (chain.isEmpty() || address.isEmpty()) {
				throw ThorJson.malformed();
			}
			known.add(SwapAddress.normal(address));
			if (target != null) target.add(key(chain, address));
		}
	}

	public static ThorVaults parse(@Nullable String json) throws SwapException {
		List<Object> list = ThorJson.arr(ThorJson.root(json));
		Set<String> active = new HashSet<>();
		Set<String> retiring = new HashSet<>();
		Set<String> known = new HashSet<>();
		for (Object o : list) {
			Map<String, Object> v = ThorJson.obj(o);
			String status = ThorJson.str(v, "status");
			Set<String> target;
			if (ACTIVE.equals(status)) target = active;
			else if (RETIRING.equals(status)) target = retiring;
			else {
				try {
					collect(v, null, known);
				} catch (SwapException ignored) {
				}
				continue;
			}
			collect(v, target, known);
		}
		if (active.isEmpty()) throw ThorJson.malformed();
		return new ThorVaults(active, retiring, known);
	}
}
