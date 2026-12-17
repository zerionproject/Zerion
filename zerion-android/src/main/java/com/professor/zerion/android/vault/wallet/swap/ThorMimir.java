package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorMimir {

	public static final int MAX_KEY = 256;
	private static final String COMPROMISED_VAULT = "COMPROMISEDVAULT-";
	private static final String NODE_PAUSE_GLOBAL = "NODEPAUSECHAINGLOBAL";

	private final Map<String, Long> values;

	private ThorMimir(Map<String, Long> values) {
		this.values = Collections.unmodifiableMap(values);
	}

	public static List<String> globalHaltKeys() {
		return Arrays.asList("HALTTRADING", "HALTSIGNING", "HALTCHAINGLOBAL",
				"HALTTHORCHAIN");
	}

	public static List<String> haltKeys(String chain) {
		String c = chain.toUpperCase(Locale.ROOT);
		List<String> out = new ArrayList<>(globalHaltKeys());
		out.addAll(Arrays.asList("HALT" + c + "TRADING", "HALT" + c + "CHAIN",
				"HALTSIGNING" + c, "SOLVENCYHALT" + c + "CHAIN"));
		return Collections.unmodifiableList(out);
	}

	public boolean pausedAt(long height) {
		Long until = values.get(NODE_PAUSE_GLOBAL);
		return until != null && height < until;
	}

	public boolean halted(String chain, long height) {
		if (pausedAt(height)) return true;
		for (String k : haltKeys(chain)) {
			Long v = values.get(k);
			if (v != null && v != 0) return true;
		}
		String c = chain.toUpperCase(Locale.ROOT);
		String prefix = "HALT" + c;
		String vaultSuffix = "-" + c;
		for (Map.Entry<String, Long> e : values.entrySet()) {
			if (e.getValue() == 0) continue;
			String k = e.getKey();
			if (k.startsWith(prefix) || (k.startsWith("SOLVENCYHALT")
					&& k.endsWith(vaultSuffix))) {
				return true;
			}
		}
		return false;
	}

	public boolean compromised(String vaultKey) {
		if (vaultKey.isEmpty()) return false;
		Long v = values.get(COMPROMISED_VAULT
				+ vaultKey.toUpperCase(Locale.ROOT));
		return v != null && v != 0;
	}

	@Nullable
	public Long get(String key) {
		return values.get(key);
	}

	public static ThorMimir parse(@Nullable String json) throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		Map<String, Long> out = new HashMap<>();
		for (String key : m.keySet()) {
			if (key.isEmpty() || key.length() > MAX_KEY) {
				throw ThorJson.malformed();
			}
			out.put(key.toUpperCase(Locale.ROOT), ThorJson.signedLong(m, key));
		}
		return new ThorMimir(out);
	}
}
