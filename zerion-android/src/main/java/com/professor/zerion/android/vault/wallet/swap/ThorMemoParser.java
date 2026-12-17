package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorMemoParser {

	public static final int ABSENT = -1;

	private static final Pattern LIMIT =
			Pattern.compile("^([0-9]{1,30})(?:[eE]([0-9]{1,2}))?$");
	private static final Pattern SMALL = Pattern.compile("^[0-9]{1,6}$");

	public static final class Parsed {

		public final String assetField;
		public final String destination;
		@Nullable
		public final String refund;
		public final BigInteger limit;
		public final int interval;
		public final int quantity;
		@Nullable
		public final String affiliate;
		public final int affiliateBps;

		Parsed(String assetField, String destination, @Nullable String refund,
				BigInteger limit, int interval, int quantity,
				@Nullable String affiliate, int affiliateBps) {
			this.assetField = assetField;
			this.destination = destination;
			this.refund = refund;
			this.limit = limit;
			this.interval = interval;
			this.quantity = quantity;
			this.affiliate = affiliate;
			this.affiliateBps = affiliateBps;
		}
	}

	private ThorMemoParser() {
	}

	public static Parsed parse(String memo) throws SwapException {
		if (memo.isEmpty() || memo.length() > ThorMemo.MAX_ETHEREUM_BYTES) {
			throw mismatch();
		}
		for (int i = 0; i < memo.length(); i++) {
			char c = memo.charAt(i);
			if (c < 0x21 || c > 0x7e) throw mismatch();
		}
		String[] parts = memo.split(":", -1);
		if (parts.length != 4 && parts.length != 6) throw mismatch();
		String kind = parts[0].toLowerCase(Locale.ROOT);
		if (!kind.equals("=") && !kind.equals("s") && !kind.equals("swap")) {
			throw mismatch();
		}
		String asset = parts[1];
		if (asset.isEmpty()) throw mismatch();
		String dest = parts[2];
		String refund = null;
		int slash = dest.indexOf('/');
		if (slash >= 0) {
			refund = dest.substring(slash + 1);
			dest = dest.substring(0, slash);
		}
		if (dest.isEmpty()) throw mismatch();
		String[] lim = parts[3].split("/", -1);
		if (lim.length != 1 && lim.length != 3) throw mismatch();
		BigInteger limit = lim[0].isEmpty() ? BigInteger.ZERO
				: limitValue(lim[0]);
		int interval = ABSENT;
		int quantity = ABSENT;
		if (lim.length == 3) {
			interval = small(lim[1]);
			quantity = small(lim[2]);
		}
		String affiliate = null;
		int bps = ABSENT;
		if (parts.length == 6) {
			affiliate = parts[4];
			if (affiliate.isEmpty()) throw mismatch();
			bps = small(parts[5]);
			if (bps > ThorAffiliate.MAX_BPS) throw mismatch();
		}
		return new Parsed(asset, dest, refund, limit, interval, quantity,
				affiliate, bps);
	}

	public static BigInteger limitValue(String text) throws SwapException {
		Matcher m = LIMIT.matcher(text);
		if (!m.matches()) throw mismatch();
		BigInteger v = new BigInteger(m.group(1));
		String e = m.group(2);
		return e == null ? v : v.multiply(BigInteger.TEN.pow(Integer.parseInt(e)));
	}

	private static int small(String text) throws SwapException {
		if (!SMALL.matcher(text).matches()) throw mismatch();
		return Integer.parseInt(text);
	}

	@Nullable
	public static ThorAsset resolve(String field) {
		return resolveNode(field, null);
	}

	static boolean ownField(String field, SwapAsset to) {
		if (field.equals(to.pool())) return true;
		String prefix = to.head() + "-";
		return to.isToken() && field.startsWith(prefix)
				&& to.tail(field.substring(prefix.length()));
	}

	static boolean nodeField(String field, SwapAsset to,
			@Nullable List<String> pools) {
		String f = field.toUpperCase(Locale.ROOT);
		if (f.equals(to.pool())) return true;
		String code = to.nodeCode();
		if (!code.isEmpty() && f.equals(code)) return true;
		if (!to.isToken()) return false;
		String head = to.head();
		if (f.equals(head)) {
			if (pools == null) return false;
			String only = null;
			int count = 0;
			for (String p : pools) {
				String pool = p.toUpperCase(Locale.ROOT);
				if (!pool.startsWith(head + "-")) continue;
				count++;
				only = pool;
			}
			return count == 1 && to.pool().equals(only);
		}
		String prefix = head + "-";
		if (!f.startsWith(prefix) || !to.tail(f.substring(prefix.length()))) {
			return false;
		}
		return pools == null || suffixMatches(f, pools) == 1;
	}

	static int suffixMatches(String field, List<String> pools) {
		String f = field.toUpperCase(Locale.ROOT);
		int dash = f.indexOf('-');
		if (dash < 0) return 0;
		String head = f.substring(0, dash + 1);
		String suffix = f.substring(dash + 1);
		int count = 0;
		for (String p : pools) {
			String pool = p.toUpperCase(Locale.ROOT);
			if (!pool.startsWith(head)) continue;
			String contract = pool.substring(head.length());
			if (contract.startsWith("0X")) contract = contract.substring(2);
			if (contract.endsWith(suffix)) count++;
		}
		return count;
	}

	public static void verifyOwn(ThorMemo memo, ThorAsset to)
			throws SwapException {
		verifyOwn(memo, SwapAsset.of(to));
	}

	public static void verifyOwn(ThorMemo memo, SwapAsset to)
			throws SwapException {
		Parsed p = parse(memo.text);
		if (memo.text.length() > ThorMemo.MAX_ETHEREUM_BYTES
				|| !memo.assetField.equals(p.assetField)
				|| !ownField(p.assetField, to) || p.refund != null
				|| !p.destination.equals(memo.destination)
				|| !memo.destination.equals(memo.target.memo)
				|| !p.limit.equals(memo.limit)
				|| p.interval != ThorMemo.STREAMING_INTERVAL
				|| p.quantity != ThorMemo.STREAMING_QUANTITY
				|| !sameAffiliate(p, memo.affiliate)) {
			throw mismatch();
		}
	}

	@Nullable
	static ThorAsset resolveNode(String field, @Nullable List<String> pools) {
		for (ThorAsset a : ThorAsset.values()) {
			if (nodeField(field, SwapAsset.of(a), pools)) return a;
		}
		return null;
	}

	public static void requireCompatible(String nodeMemo, ThorMemo ours,
			ThorAsset to, BigInteger nodeExpectedOut) throws SwapException {
		requireCompatible(nodeMemo, ours, SwapAsset.of(to), nodeExpectedOut,
				null);
	}

	public static void requireCompatible(String nodeMemo, ThorMemo ours,
			ThorAsset to, BigInteger nodeExpectedOut,
			@Nullable List<String> pools) throws SwapException {
		requireCompatible(nodeMemo, ours, SwapAsset.of(to), nodeExpectedOut,
				pools);
	}

	public static void requireCompatible(String nodeMemo, ThorMemo ours,
			SwapAsset to, BigInteger nodeExpectedOut,
			@Nullable List<String> pools) throws SwapException {
		Parsed p = parse(nodeMemo);
		if (!nodeField(p.assetField, to, pools) || p.refund != null
				|| !ours.target.sameAs(p.destination)
				|| p.limit.compareTo(nodeExpectedOut) > 0
				|| (p.interval != ABSENT
				&& p.interval != ThorMemo.STREAMING_INTERVAL)
				|| (p.quantity != ABSENT
				&& p.quantity != ThorMemo.STREAMING_QUANTITY)
				|| !sameAffiliate(p, ours.affiliate)) {
			throw mismatch();
		}
	}

	private static boolean sameAffiliate(Parsed p,
			@Nullable ThorAffiliate.Fee fee) {
		if (fee == null) return p.affiliate == null;
		return p.affiliate != null && p.affiliate.equals(fee.name)
				&& p.affiliateBps == fee.bps;
	}

	private static SwapException mismatch() {
		return new SwapException(SwapException.Reason.MEMO_MISMATCH);
	}
}
