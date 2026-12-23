package com.professor.zerion.android.vault.wallet.swap;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorJsonNumberBoundsTest {

	private static final String[] RUNAWAY = {
			"1e2147483647",
			"9e2147483607",
			"1e-2147483647",
			"1e-2147483607",
			"1e-60000000",
			"7e-300000000",
			"1e41",
			"1e-41",
			"0e2147483647",
			"0e-2147483647",
			"1.5e2000000000",
			"12345678901234567890123456789012345678901",
			"1" + "0".repeat(40)
	};

	private static Map<String, Object> field(String literal) throws Exception {
		return ThorJson.obj(ThorJson.root("{\"v\":" + literal + "}"));
	}

	private static <T> T bounded(Callable<T> call) throws Exception {
		ExecutorService one = Executors.newSingleThreadExecutor(r -> {
			Thread t = new Thread(r);
			t.setDaemon(true);
			return t;
		});
		try {
			Future<T> f = one.submit(call);
			try {
				return f.get(5, TimeUnit.SECONDS);
			} catch (java.util.concurrent.TimeoutException e) {
				throw new AssertionError("the number parse did not end");
			} catch (java.util.concurrent.ExecutionException e) {
				Throwable cause = e.getCause();
				if (cause instanceof Exception) throw (Exception) cause;
				throw new AssertionError(cause);
			}
		} finally {
			one.shutdownNow();
		}
	}

	private static void refused(Callable<?> call, String label)
			throws Exception {
		try {
			bounded(call);
			fail(label);
		} catch (SwapException e) {
			assertEquals(label, SwapException.Reason.MALFORMED, e.reason());
		}
	}

	@Test
	public void aNumberWithAnExtremeExponentIsRefusedBeforeAnyConversion()
			throws Exception {
		for (String literal : RUNAWAY) {
			Map<String, Object> m = field(literal);
			refused(() -> ThorJson.uint(m, "v"), "uint " + literal);
			refused(() -> ThorJson.uintLong(m, "v"), "uintLong " + literal);
			refused(() -> ThorJson.optUint(m, "v", BigInteger.ZERO),
					"optUint " + literal);
			refused(() -> ThorJson.signedLong(m, "v"), "signedLong " + literal);
		}
	}

	@Test
	public void ordinaryNumbersStillRead() throws Exception {
		assertEquals(BigInteger.valueOf(150_000_000L),
				ThorJson.uint(field("1.5e8"), "v"));
		assertEquals(BigInteger.valueOf(123L), ThorJson.uint(field("123.0"), "v"));
		assertEquals(BigInteger.ZERO, ThorJson.uint(field("0"), "v"));
		assertEquals(new BigInteger("9".repeat(40)),
				ThorJson.uint(field("9".repeat(40)), "v"));
		assertEquals(BigInteger.TEN.pow(39), ThorJson.uint(field("1e39"), "v"));
		assertEquals(new BigInteger("9".repeat(40)),
				ThorJson.uint(field("\"" + "9".repeat(40) + "\""), "v"));
		assertEquals(-42L, ThorJson.signedLong(field("-42"), "v"));
		assertEquals(4200L, ThorJson.signedLong(field("4.2e3"), "v"));
		assertEquals(Long.MAX_VALUE,
				ThorJson.signedLong(field("9223372036854775807"), "v"));
		assertEquals(7L, ThorJson.uintLong(field("7"), "v"));
		assertTrue(ThorJson.has(field("1e2147483647"), "v"));
	}

	@Test
	public void aFractionOrANegativeAmountIsStillRefused() throws Exception {
		refused(() -> ThorJson.uint(field("1.5"), "v"), "fraction");
		refused(() -> ThorJson.uint(field("-1"), "v"), "negative");
		refused(() -> ThorJson.signedLong(field("1.5"), "v"), "fraction");
		refused(() -> ThorJson.signedLong(field("9223372036854775808"), "v"),
				"too large for a long");
	}
}
