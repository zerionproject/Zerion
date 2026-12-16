package com.professor.zerion.android.vault.wallet;

import org.junit.After;
import org.junit.Test;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class WalletLockHooksTest {

	private static final class CountingGate implements WalletLockHooks.Gate {

		final AtomicInteger count = new AtomicInteger();

		@Override
		public void invalidateActive() {
			count.incrementAndGet();
		}
	}

	private static final class ExampleSendGate implements WalletLockHooks.Gate {

		private final LongSupplier lockGeneration;
		private WalletLockHooks.LockBinding binding;
		private boolean live;

		ExampleSendGate(LongSupplier lockGeneration) {
			this.lockGeneration = lockGeneration;
		}

		synchronized void approve() {
			binding = WalletLockHooks.LockBinding.atApproval(lockGeneration);
			live = true;
		}

		synchronized boolean consume() {
			boolean ok = live && binding != null
					&& binding.stillValidAtConsume();
			live = false;
			return ok;
		}

		@Override
		public synchronized void invalidateActive() {
			live = false;
		}
	}

	private final List<WalletLockHooks.Gate> registered = new ArrayList<>();

	private <G extends WalletLockHooks.Gate> G registered(G gate) {
		registered.add(gate);
		WalletLockHooks.register(gate);
		return gate;
	}

	@After
	public void tearDown() {
		for (WalletLockHooks.Gate g : registered) WalletLockHooks.unregister(g);
	}

	@Test
	public void everyRegisteredGateIsInvalidatedOnce() {
		CountingGate eth = registered(new CountingGate());
		CountingGate swap = registered(new CountingGate());
		WalletLockHooks.register(eth);
		WalletLockHooks.invalidateAll();
		assertEquals(1, eth.count.get());
		assertEquals(1, swap.count.get());
	}

	@Test
	public void aFailingGateDoesNotStopTheOthers() {
		registered(new WalletLockHooks.Gate() {
			@Override
			public void invalidateActive() {
				throw new IllegalStateException();
			}
		});
		CountingGate later = registered(new CountingGate());
		WalletLockHooks.invalidateAll();
		assertEquals(1, later.count.get());
	}

	@Test
	public void anUnregisteredGateIsLeftAlone() {
		CountingGate g = registered(new CountingGate());
		assertTrue(WalletLockHooks.isRegistered(g));
		WalletLockHooks.unregister(g);
		assertFalse(WalletLockHooks.isRegistered(g));
		WalletLockHooks.invalidateAll();
		assertEquals(0, g.count.get());
	}

	@Test
	public void aGateMayUnregisterItselfWhileBeingInvalidated() {
		AtomicInteger count = new AtomicInteger();
		WalletLockHooks.Gate self = new WalletLockHooks.Gate() {
			@Override
			public void invalidateActive() {
				count.incrementAndGet();
				WalletLockHooks.unregister(this);
			}
		};
		registered(self);
		WalletLockHooks.invalidateAll();
		WalletLockHooks.invalidateAll();
		assertEquals(1, count.get());
	}

	@Test
	public void aLambdaIsRefusedBecauseItCouldBeCollectedBeforeItsGate() {
		AtomicInteger count = new AtomicInteger();
		CountingGate gate = new CountingGate();
		assertThrows(IllegalArgumentException.class,
				() -> WalletLockHooks.register(count::incrementAndGet));
		assertThrows(IllegalArgumentException.class,
				() -> WalletLockHooks.register(gate::invalidateActive));
		assertThrows(IllegalArgumentException.class,
				() -> WalletLockHooks.register(() -> count.set(1)));
	}

	private static WeakReference<CountingGate> registerAndForget() {
		CountingGate g = new CountingGate();
		WalletLockHooks.register(g);
		assertTrue(WalletLockHooks.isRegistered(g));
		return new WeakReference<>(g);
	}

	@Test
	public void aForgottenGateDoesNotStayRegistered() throws Exception {
		int before = WalletLockHooks.registeredCount();
		WeakReference<CountingGate> ref = registerAndForget();
		assertEquals(before + 1, WalletLockHooks.registeredCount());
		for (int i = 0; i < 100 && ref.get() != null; i++) {
			System.gc();
			byte[][] pressure = new byte[16][];
			for (int k = 0; k < pressure.length; k++) {
				pressure[k] = new byte[64 * 1024];
			}
			Thread.sleep(10);
		}
		assertNull(ref.get());
		assertEquals(before, WalletLockHooks.registeredCount());
		WalletLockHooks.invalidateAll();
	}

	@Test
	public void aBindingTakesTheLockGenerationAtApprovalAndChecksItAtConsume() {
		AtomicLong generation = new AtomicLong(7);
		WalletLockHooks.LockBinding binding =
				WalletLockHooks.LockBinding.atApproval(generation::get);
		assertEquals(7, binding.boundGeneration());
		assertTrue(binding.stillValidAtConsume());
		generation.incrementAndGet();
		assertFalse(binding.stillValidAtConsume());
		generation.decrementAndGet();
		assertTrue(binding.stillValidAtConsume());
		WalletLockHooks.LockBinding broken =
				WalletLockHooks.LockBinding.atApproval(new LongSupplier() {
					private int calls;

					@Override
					public long getAsLong() {
						if (calls++ > 0) throw new IllegalStateException();
						return 1;
					}
				});
		assertFalse(broken.stillValidAtConsume());
	}

	@Test
	public void aGateRefusesConsumeAfterALockEvenIfItsHookNeverRan() {
		AtomicLong generation = new AtomicLong();
		ExampleSendGate gate = new ExampleSendGate(generation::get);
		gate.approve();
		assertTrue(gate.consume());
		assertFalse("single use", gate.consume());
		gate.approve();
		generation.incrementAndGet();
		assertFalse(gate.consume());
	}

	@Test
	public void aGateRefusesConsumeAfterTheLockHookRan() {
		AtomicLong generation = new AtomicLong();
		ExampleSendGate gate = registered(new ExampleSendGate(generation::get));
		gate.approve();
		WalletLockHooks.invalidateAll();
		assertFalse(gate.consume());
	}
}
