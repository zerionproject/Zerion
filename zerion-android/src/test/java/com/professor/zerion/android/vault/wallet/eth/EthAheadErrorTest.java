package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

public class EthAheadErrorTest {

	private static final class Broken extends Error {

		Broken() {
			super("broken");
		}
	}

	private static EthChainSource failing(Error error, AtomicInteger asked) {
		return (EthChainSource) Proxy.newProxyInstance(
				EthChainSource.class.getClassLoader(),
				new Class<?>[] {EthChainSource.class},
				(proxy, method, args) -> {
					asked.incrementAndGet();
					throw error;
				});
	}

	private static void endsWith(Error error, Runnable work)
			throws Exception {
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<?> done = pool.submit(work);
			try {
				done.get(5, TimeUnit.SECONDS);
				fail();
			} catch (ExecutionException e) {
				assertSame(error, e.getCause());
			} catch (TimeoutException e) {
				throw new AssertionError("the other questions kept waiting");
			}
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	public void anErrorInOneQuestionEndsTheOthersAndReachesTheCaller()
			throws Exception {
		for (int round = 0; round < 20; round++) {
			Broken broken = new Broken();
			AtomicInteger asked = new AtomicInteger();
			EthAhead ahead = new EthAhead(failing(broken, asked),
					EthTogether.threads(4));
			ahead.wantHead();
			endsWith(broken, ahead::ask);
			assertEquals(1, asked.get());
		}
	}

	@Test
	public void anErrorOnTheCallingThreadReachesTheCallerToo()
			throws Exception {
		Broken broken = new Broken();
		AtomicInteger asked = new AtomicInteger();
		EthAhead ahead = new EthAhead(failing(broken, asked),
				EthTogether.INLINE);
		ahead.wantHead().wantFinalized();
		endsWith(broken, ahead::ask);
		assertEquals(1, asked.get());
	}
}
