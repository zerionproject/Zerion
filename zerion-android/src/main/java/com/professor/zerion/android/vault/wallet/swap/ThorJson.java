package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.StrictJson;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
final class ThorJson {

	static final int MAX_TEXT = 4 * 1024 * 1024;
	private static final int MAX_DIGITS = 40;
	private static final Pattern DIGITS = Pattern.compile("^[0-9]{1,40}$");
	private static final Pattern SIGNED = Pattern.compile("^-?[0-9]{1,19}$");

	private ThorJson() {
	}

	static Object root(@Nullable String text) throws SwapException {
		if (text == null) throw new SwapException(SwapException.Reason.UNREACHABLE);
		if (text.length() > MAX_TEXT) throw malformed();
		try {
			return StrictJson.parse(text);
		} catch (IOException | RuntimeException e) {
			throw malformed();
		}
	}

	static Map<String, Object> obj(Object v) throws SwapException {
		try {
			return StrictJson.object(v);
		} catch (IOException e) {
			throw malformed();
		}
	}

	static List<Object> arr(Object v) throws SwapException {
		try {
			return StrictJson.array(v);
		} catch (IOException e) {
			throw malformed();
		}
	}

	static boolean has(Map<String, Object> m, String key) {
		Object v = m.get(key);
		return v != null && v != StrictJson.NULL;
	}

	static String str(Map<String, Object> m, String key) throws SwapException {
		Object v = m.get(key);
		if (!(v instanceof String)) throw malformed();
		return (String) v;
	}

	@Nullable
	static String optStr(Map<String, Object> m, String key)
			throws SwapException {
		if (!has(m, key)) return null;
		return str(m, key);
	}

	static BigInteger uint(Map<String, Object> m, String key)
			throws SwapException {
		Object v = m.get(key);
		if (v instanceof String) {
			String s = (String) v;
			if (!DIGITS.matcher(s).matches()) throw malformed();
			return new BigInteger(s);
		}
		if (v instanceof BigDecimal) {
			BigDecimal d = (BigDecimal) v;
			if (d.signum() < 0 || outOfBounds(d)) throw malformed();
			try {
				return d.toBigIntegerExact();
			} catch (ArithmeticException e) {
				throw malformed();
			}
		}
		throw malformed();
	}

	private static boolean outOfBounds(BigDecimal d) {
		int scale = d.scale();
		return scale < -MAX_DIGITS || scale > MAX_DIGITS
				|| (long) d.precision() - scale > MAX_DIGITS;
	}

	static BigInteger optUint(Map<String, Object> m, String key,
			BigInteger fallback) throws SwapException {
		return has(m, key) ? uint(m, key) : fallback;
	}

	static long signedLong(Map<String, Object> m, String key)
			throws SwapException {
		Object v = m.get(key);
		if (v instanceof String) {
			String s = (String) v;
			if (!SIGNED.matcher(s).matches()) throw malformed();
			try {
				return Long.parseLong(s);
			} catch (NumberFormatException e) {
				throw malformed();
			}
		}
		if (v instanceof BigDecimal) {
			if (outOfBounds((BigDecimal) v)) throw malformed();
			try {
				return ((BigDecimal) v).longValueExact();
			} catch (ArithmeticException e) {
				throw malformed();
			}
		}
		throw malformed();
	}

	static long uintLong(Map<String, Object> m, String key)
			throws SwapException {
		BigInteger v = uint(m, key);
		if (v.bitLength() > 62) throw malformed();
		return v.longValue();
	}

	static boolean bool(Map<String, Object> m, String key)
			throws SwapException {
		Object v = m.get(key);
		if (!(v instanceof Boolean)) throw malformed();
		return (Boolean) v;
	}

	static boolean optBool(Map<String, Object> m, String key)
			throws SwapException {
		return has(m, key) && bool(m, key);
	}

	static SwapException malformed() {
		return new SwapException(SwapException.Reason.MALFORMED);
	}
}
