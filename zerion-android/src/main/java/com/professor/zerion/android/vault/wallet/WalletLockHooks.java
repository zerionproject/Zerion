package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.concurrent.CopyOnWriteArraySet;

@NotNullByDefault
public final class WalletLockHooks {

	public interface Gate {
		void invalidateActive();
	}

	private static final CopyOnWriteArraySet<Gate> GATES =
			new CopyOnWriteArraySet<>();

	private WalletLockHooks() {
	}

	public static void register(Gate gate) {
		GATES.add(gate);
	}

	public static void unregister(Gate gate) {
		GATES.remove(gate);
	}

	public static boolean isRegistered(Gate gate) {
		return GATES.contains(gate);
	}

	public static void invalidateAll() {
		for (Gate gate : GATES) {
			try {
				gate.invalidateActive();
			} catch (Throwable ignored) {
			}
		}
	}
}
