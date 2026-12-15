package com.professor.zerion.android.vault.wallet;

import org.junit.After;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WalletLockHooksTest {

	private final List<WalletLockHooks.Gate> registered = new ArrayList<>();

	private WalletLockHooks.Gate counting(AtomicInteger count) {
		WalletLockHooks.Gate g = count::incrementAndGet;
		registered.add(g);
		return g;
	}

	@After
	public void tearDown() {
		for (WalletLockHooks.Gate g : registered) WalletLockHooks.unregister(g);
	}

	@Test
	public void everyRegisteredGateIsInvalidatedOnce() {
		AtomicInteger eth = new AtomicInteger();
		AtomicInteger swap = new AtomicInteger();
		WalletLockHooks.Gate a = counting(eth);
		WalletLockHooks.Gate b = counting(swap);
		WalletLockHooks.register(a);
		WalletLockHooks.register(b);
		WalletLockHooks.register(a);
		WalletLockHooks.invalidateAll();
		assertEquals(1, eth.get());
		assertEquals(1, swap.get());
	}

	@Test
	public void aFailingGateDoesNotStopTheOthers() {
		AtomicInteger later = new AtomicInteger();
		WalletLockHooks.Gate broken = () -> {
			throw new IllegalStateException();
		};
		registered.add(broken);
		WalletLockHooks.register(broken);
		WalletLockHooks.register(counting(later));
		WalletLockHooks.invalidateAll();
		assertEquals(1, later.get());
	}

	@Test
	public void anUnregisteredGateIsLeftAlone() {
		AtomicInteger count = new AtomicInteger();
		WalletLockHooks.Gate g = counting(count);
		WalletLockHooks.register(g);
		assertTrue(WalletLockHooks.isRegistered(g));
		WalletLockHooks.unregister(g);
		assertFalse(WalletLockHooks.isRegistered(g));
		WalletLockHooks.invalidateAll();
		assertEquals(0, count.get());
	}

	@Test
	public void aGateMayUnregisterItselfWhileBeingInvalidated() {
		AtomicInteger count = new AtomicInteger();
		WalletLockHooks.Gate[] self = new WalletLockHooks.Gate[1];
		self[0] = () -> {
			count.incrementAndGet();
			WalletLockHooks.unregister(self[0]);
		};
		registered.add(self[0]);
		WalletLockHooks.register(self[0]);
		WalletLockHooks.invalidateAll();
		WalletLockHooks.invalidateAll();
		assertEquals(1, count.get());
	}
}
