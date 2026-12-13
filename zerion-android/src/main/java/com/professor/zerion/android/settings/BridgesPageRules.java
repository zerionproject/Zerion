package com.professor.zerion.android.settings;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.transport.TorBridgeConfigurator;

import javax.annotation.Nullable;

@NotNullByDefault
final class BridgesPageRules {

	private BridgesPageRules() {
	}

	@Nullable
	static String clean(@Nullable String typed) {
		if (typed == null) return "";
		StringBuilder sb = new StringBuilder();
		for (String line : typed.split("\\r?\\n")) {
			String trimmed = line.trim();
			if (trimmed.isEmpty()) continue;
			if (!TorBridgeConfigurator.isPlausibleBridgeLine(trimmed)) {
				return null;
			}
			if (sb.length() > 0) sb.append('\n');
			sb.append(trimmed);
		}
		return sb.toString();
	}

	static int helperChoice(@Nullable Integer stored, int choices) {
		int choice = stored == null ? TorConstants.HELPER_TRANSPORTS_ASK
				: stored;
		if (choice < 0 || choice >= choices) {
			return TorConstants.HELPER_TRANSPORTS_ASK;
		}
		return choice;
	}

	static boolean usesBridges(@Nullable String network) {
		return Integer.toString(TorConstants.PREF_TOR_NETWORK_WITH_BRIDGES)
				.equals(network);
	}

	static boolean avoidsBridges(@Nullable String network) {
		return Integer.toString(TorConstants.PREF_TOR_NETWORK_WITHOUT_BRIDGES)
				.equals(network);
	}
}
