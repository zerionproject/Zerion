package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.LongSupplier;

@NotNullByDefault
public final class WalletLockHooks {

	public interface Gate {
		void invalidateActive();
	}

	public static final class LockBinding {

		private final LongSupplier lockGeneration;
		private final long boundGeneration;

		private LockBinding(LongSupplier lockGeneration, long boundGeneration) {
			this.lockGeneration = lockGeneration;
			this.boundGeneration = boundGeneration;
		}

		public static LockBinding atApproval(LongSupplier lockGeneration) {
			return new LockBinding(lockGeneration, lockGeneration.getAsLong());
		}

		public long boundGeneration() {
			return boundGeneration;
		}

		public boolean stillValidAtConsume() {
			try {
				return lockGeneration.getAsLong() == boundGeneration;
			} catch (RuntimeException e) {
				return false;
			}
		}
	}

	private static final Set<Gate> GATES =
			Collections.newSetFromMap(new WeakHashMap<>());

	private WalletLockHooks() {
	}

	public static void register(Gate gate) {
		if (gate.getClass().isSynthetic()) {
			throw new IllegalArgumentException("register the gate itself");
		}
		synchronized (GATES) {
			GATES.add(gate);
		}
	}

	public static void unregister(Gate gate) {
		synchronized (GATES) {
			GATES.remove(gate);
		}
	}

	public static boolean isRegistered(Gate gate) {
		synchronized (GATES) {
			return GATES.contains(gate);
		}
	}

	static int registeredCount() {
		synchronized (GATES) {
			return GATES.size();
		}
	}

	public static void invalidateAll() {
		List<Gate> snapshot;
		synchronized (GATES) {
			snapshot = new ArrayList<>(GATES);
		}
		for (Gate gate : snapshot) {
			try {
				gate.invalidateActive();
			} catch (Throwable ignored) {
			}
		}
	}
}
