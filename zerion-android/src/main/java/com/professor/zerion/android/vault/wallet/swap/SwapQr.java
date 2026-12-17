package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Locale;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapQr {

	public static final int MAX_LENGTH = 1024;
	private static final Pattern PLAIN = Pattern.compile("^[0-9A-Za-z]{1,110}$");
	private static final Pattern CHAIN_ID = Pattern.compile("^[0-9]{1,12}$");
	private static final String TAG_PART = "tag";
	private static final String MEMO_PART = "memo";
	private static final String SHORT_TAG_KEY = "dt";
	private static final String HEX = "0123456789abcdefABCDEF";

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
				Boolean tag = namesTag(rest.substring(query + 1));
				if (tag == null) return refused();
				if (tag) return new Result(Kind.NEEDS_TAG, null);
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

	@Nullable
	private static Boolean namesTag(String query) {
		boolean found = false;
		if (query.isEmpty()) return false;
		for (String part : query.split("[&;]", -1)) {
			int eq = part.indexOf('=');
			if (eq <= 0) return null;
			String key = plainKey(part.substring(0, eq));
			if (key == null || key.isEmpty()) return null;
			if (key.contains(MEMO_PART) || key.contains(TAG_PART)
					|| key.equals(SHORT_TAG_KEY)) {
				found = true;
			}
		}
		return found;
	}

	@Nullable
	private static String plainKey(String raw) {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			if (c == '%') {
				if (i + 2 >= raw.length()) return null;
				int hi = HEX.indexOf(raw.charAt(i + 1));
				int lo = HEX.indexOf(raw.charAt(i + 2));
				if (hi < 0 || lo < 0) return null;
				c = (char) (Character.digit(raw.charAt(i + 1), 16) * 16
						+ Character.digit(raw.charAt(i + 2), 16));
				i += 2;
				if (c == '%') return null;
			}
			if (c < 0x20 || c > 0x7e) return null;
			boolean letter = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
			if (letter || (c >= '0' && c <= '9')) {
				out.append(Character.toLowerCase(c));
			}
		}
		return out.toString();
	}

	private static Result refused() {
		return new Result(Kind.NOT_AN_ADDRESS, null);
	}
}
