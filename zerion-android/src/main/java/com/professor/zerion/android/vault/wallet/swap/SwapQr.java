package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapQr {

	public static final int MAX_LENGTH = 1024;
	private static final Pattern PLAIN = Pattern.compile("^[0-9A-Za-z]{1,110}$");
	private static final Pattern CHAIN_ID = Pattern.compile("^[0-9]{1,12}$");
	private static final Set<String> TAG_KEYS = new HashSet<>(Arrays.asList(
			"dt", "tag", "memo", "memoid", "memo_id", "destinationtag",
			"destination_tag", "desttag", "dest_tag"));

	public enum Kind {
		ADDRESS,
		NOT_AN_ADDRESS,
		NEEDS_TAG
	}

	public static final class Result {

		public final Kind kind;
		@Nullable
		public final String address;

		Result(Kind kind, @Nullable String address) {
			this.kind = kind;
			this.address = address;
		}
	}

	private SwapQr() {
	}

	public static Result read(SwapChain chain, String scanned) {
		String t = scanned.trim();
		if (t.isEmpty() || t.length() > MAX_LENGTH) return refused();
		int colon = t.indexOf(':');
		String rest = t;
		if (colon >= 0) {
			String scheme = t.substring(0, colon).toLowerCase(Locale.ROOT);
			if (!chain.schemes().contains(scheme)) return refused();
			rest = t.substring(colon + 1);
			int query = rest.indexOf('?');
			if (query >= 0) {
				if (namesTag(rest.substring(query + 1))) {
					return new Result(Kind.NEEDS_TAG, null);
				}
				rest = rest.substring(0, query);
			}
			int at = rest.indexOf('@');
			if (at >= 0) {
				String id = rest.substring(at + 1);
				if (!chain.evm() || !CHAIN_ID.matcher(id).matches()
						|| Long.parseLong(id) != chain.evmChainId) {
					return refused();
				}
				rest = rest.substring(0, at);
			}
		}
		if (!PLAIN.matcher(rest).matches()) return refused();
		if (!SwapAddress.valid(chain, rest)) return refused();
		return new Result(Kind.ADDRESS, rest);
	}

	private static boolean namesTag(String query) {
		for (String part : query.split("[&;]", -1)) {
			int eq = part.indexOf('=');
			String key = (eq < 0 ? part : part.substring(0, eq))
					.toLowerCase(Locale.ROOT);
			if (TAG_KEYS.contains(key)) return true;
		}
		return false;
	}

	private static Result refused() {
		return new Result(Kind.NOT_AN_ADDRESS, null);
	}
}
