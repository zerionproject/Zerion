package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.wallet.WalletSection;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;

@ThreadSafe
@NotNullByDefault
public final class MoneroSectionGuard {

	private static final WalletSection SECTION = new WalletSection();
	@Nullable
	private static volatile Runnable onClose;

	private MoneroSectionGuard() {
	}

	public static long resets() {
		return SECTION.resets();
	}

	public static boolean open(long ticketGeneration, long ticketResets,
			boolean vaultUnlocked, long currentGeneration) {
		return SECTION.open(ticketGeneration, ticketResets, vaultUnlocked,
				currentGeneration);
	}

	public static void close() {
		boolean wasOpen = SECTION.close();
		Runnable r = onClose;
		if (wasOpen && r != null) {
			try {
				r.run();
			} catch (Throwable ignored) {
			}
		}
	}

	public static boolean valid(boolean vaultUnlocked, long currentGeneration) {
		return SECTION.valid(vaultUnlocked, currentGeneration);
	}

	static void onClose(@Nullable Runnable r) {
		onClose = r;
	}
}
