package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.SegwitAddress;
import org.bitcoinj.script.Script;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorMemo {

	public static final int MAX_BITCOIN_BYTES = 80;
	public static final int MAX_ETHEREUM_BYTES = 250;
	public static final int MIN_SUFFIX = 10;
	public static final int SIGNIFICANT_DIGITS = 5;
	public static final int STREAMING_INTERVAL = 1;
	public static final int STREAMING_QUANTITY = 0;
	public static final int BPS_DENOMINATOR = 10_000;
	public static final BigInteger LONGEST_LIMIT =
			new BigInteger("123450000000000");

	public final String text;
	public final String assetField;
	public final String destination;
	public final SwapAddress.Checked target;
	public final BigInteger limit;
	@Nullable
	public final ThorAffiliate.Fee affiliate;

	private ThorMemo(String text, String assetField,
			SwapAddress.Checked target, BigInteger limit,
			@Nullable ThorAffiliate.Fee affiliate) {
		this.text = text;
		this.assetField = assetField;
		this.destination = target.memo;
		this.target = target;
		this.limit = limit;
		this.affiliate = affiliate;
	}

	public byte[] bytes() {
		return text.getBytes(StandardCharsets.US_ASCII);
	}

	public static int maxBytes(ThorAsset from) {
		return from.onEthereum() ? MAX_ETHEREUM_BYTES : MAX_BITCOIN_BYTES;
	}

	public static ThorMemo build(ThorAsset from, ThorAsset to,
			String destination, BigInteger limit,
			@Nullable ThorAffiliate.Fee affiliate, List<String> pools)
			throws SwapException {
		if (from == to) throw new SwapException(SwapException.Reason.UNSUPPORTED_PAIR);
		return build(from, SwapAsset.of(to), ownTarget(to, destination), limit,
				affiliate, pools);
	}

	public static SwapAddress.Checked ownTarget(ThorAsset to,
			String destination) throws SwapException {
		return new SwapAddress.Checked(SwapChain.valueOf(to.chain),
				destinationField(to, destination), false);
	}

	public static ThorMemo build(ThorAsset from, SwapAsset to,
			SwapAddress.Checked target, BigInteger limit,
			@Nullable ThorAffiliate.Fee affiliate, List<String> pools)
			throws SwapException {
		SwapChain chain = to.chainInfo();
		if (to.own == from || chain == null || !to.supported()) {
			throw new SwapException(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		SwapAddress.Checked again = SwapAddress.check(chain, target.memo);
		if (target.chain != chain || !again.memo.equals(target.memo)
				|| again.caseSensitive != target.caseSensitive) {
			throw new SwapException(SwapException.Reason.DESTINATION_INVALID);
		}
		String dest = target.memo;
		if (limit.signum() <= 0 || !limit.equals(roundLimit(limit))) {
			throw new SwapException(SwapException.Reason.MEMO_MISMATCH);
		}
		int max = maxBytes(from);
		String full = to.pool();
		String memo = compose(full, dest, limit, affiliate);
		if (memo.length() <= max) {
			return new ThorMemo(memo, full, target, limit, affiliate);
		}
		if (!to.isToken()) {
			throw new SwapException(SwapException.Reason.MEMO_TOO_LONG);
		}
		String id = to.contractId();
		for (int n = id.length() - 1; n >= MIN_SUFFIX; n--) {
			String field = to.head() + "-" + id.substring(id.length() - n);
			String m = compose(field, dest, limit, affiliate);
			if (m.length() > max) continue;
			if (!to.tail(id.substring(id.length() - n))
					|| ThorMemoParser.suffixMatches(field, pools) != 1) {
				throw new SwapException(SwapException.Reason.MEMO_MISMATCH);
			}
			return new ThorMemo(m, field, target, limit, affiliate);
		}
		throw new SwapException(SwapException.Reason.MEMO_TOO_LONG);
	}

	public static boolean fits(ThorAsset from, SwapAsset to,
			SwapAddress.Checked target, @Nullable ThorAffiliate.Fee affiliate,
			List<String> pools) {
		try {
			build(from, to, target, LONGEST_LIMIT, affiliate, pools);
			return true;
		} catch (SwapException e) {
			return false;
		}
	}

	public static boolean carries(ThorAsset from, SwapAsset to,
			SwapAddress.Checked target, ThorAffiliate.Fee affiliate,
			List<String> pools) {
		try {
			ThorMemo with = build(from, to, target, LONGEST_LIMIT, affiliate,
					pools);
			ThorMemo without = build(from, to, target, LONGEST_LIMIT, null,
					pools);
			return with.assetField.equals(without.assetField);
		} catch (SwapException e) {
			return false;
		}
	}

	public static void requireRoom(ThorAsset from, SwapAsset to,
			SwapAddress.Checked target, @Nullable ThorAffiliate.Fee affiliate,
			List<String> pools) throws SwapException {
		try {
			build(from, to, target, LONGEST_LIMIT, affiliate, pools);
		} catch (SwapException e) {
			if (e.reason() != SwapException.Reason.MEMO_MISMATCH) throw e;
		}
	}

	private static String compose(String asset, String dest, BigInteger limit,
			@Nullable ThorAffiliate.Fee affiliate) {
		StringBuilder sb = new StringBuilder("=:");
		sb.append(asset).append(':').append(dest).append(':')
				.append(limitText(limit)).append('/')
				.append(STREAMING_INTERVAL).append('/')
				.append(STREAMING_QUANTITY);
		if (affiliate != null) {
			sb.append(':').append(affiliate.name).append(':')
					.append(affiliate.bps);
		}
		return sb.toString();
	}

	public static String destinationField(ThorAsset to, String destination)
			throws SwapException {
		if (to.onEthereum()) {
			EthAddress a = EthAddress.tryParse(destination);
			if (a == null || a.isZero()) {
				throw new SwapException(SwapException.Reason.DESTINATION_INVALID);
			}
			return a.toLowerHex();
		}
		String lower = destination.toLowerCase(Locale.ROOT);
		if (!lower.equals(destination)) {
			throw new SwapException(SwapException.Reason.DESTINATION_INVALID);
		}
		try {
			Address a = Address.fromString(BtcKeys.PARAMS, lower);
			if (!(a instanceof SegwitAddress)
					|| a.getOutputScriptType() != Script.ScriptType.P2WPKH) {
				throw new SwapException(SwapException.Reason.DESTINATION_INVALID);
			}
		} catch (RuntimeException e) {
			throw new SwapException(SwapException.Reason.DESTINATION_INVALID);
		}
		return lower;
	}

	public static BigInteger limitFor(BigInteger lowerExpectedOut,
			int toleranceBps) {
		if (lowerExpectedOut.signum() <= 0 || toleranceBps < 0
				|| toleranceBps >= BPS_DENOMINATOR) {
			throw new IllegalArgumentException("limit");
		}
		BigInteger raw = lowerExpectedOut.multiply(
				BigInteger.valueOf(BPS_DENOMINATOR - toleranceBps))
				.divide(BigInteger.valueOf(BPS_DENOMINATOR));
		return roundLimit(raw);
	}

	static BigInteger roundLimit(BigInteger v) {
		String digits = v.toString();
		if (v.signum() <= 0 || digits.length() <= SIGNIFICANT_DIGITS) return v;
		BigInteger scale = BigInteger.TEN.pow(digits.length()
				- SIGNIFICANT_DIGITS);
		return v.divide(scale).multiply(scale);
	}

	public static String limitText(BigInteger limit) {
		if (limit.signum() < 0) throw new IllegalArgumentException("limit");
		String digits = limit.toString();
		if (digits.length() <= SIGNIFICANT_DIGITS) return digits;
		String mantissa = digits.substring(0, SIGNIFICANT_DIGITS);
		int exponent = digits.length() - SIGNIFICANT_DIGITS;
		for (int i = SIGNIFICANT_DIGITS; i < digits.length(); i++) {
			if (digits.charAt(i) != '0') {
				throw new IllegalArgumentException("not rounded");
			}
		}
		while (mantissa.length() > 1 && mantissa.endsWith("0")) {
			mantissa = mantissa.substring(0, mantissa.length() - 1);
			exponent++;
		}
		return mantissa + "e" + exponent;
	}
}
