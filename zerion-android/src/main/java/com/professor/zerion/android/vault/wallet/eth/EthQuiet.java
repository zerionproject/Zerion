package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.concurrent.Callable;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthQuiet {

	private EthQuiet() {
	}

	@Nullable
	static String read(XmrStore store) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).readSettingsQuiet();
		}
		return store.readSettings();
	}

	static void write(XmrStore store, String json) throws Exception {
		if (store instanceof WalletStore) {
			((WalletStore) store).writeSettingsQuiet(json);
		} else {
			store.writeSettings(json);
		}
	}

	static <T> T call(XmrStore store, Callable<T> access) throws Exception {
		if (store instanceof WalletStore) {
			return ((WalletStore) store).quietly(access);
		}
		return access.call();
	}
}
