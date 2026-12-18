package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

final class SwapWalletChecks {

	private SwapWalletChecks() {
	}

	static ThorSwapService.CheckedWallet made(String walletId) throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		kit.stored.put(walletId, EthSwapRig.DEST);
		return kit.checked(walletId);
	}

	static ThorSwapService.CheckedWallet deliver(EthSwapScreens.Form f,
			long request, String walletId) throws Exception {
		ThorSwapService.CheckedWallet c = made(walletId);
		assertTrue(f.walletChecked(new EthSwapViewModel.WalletCheck(request,
				walletId, c, 0)));
		shadowOf(Looper.getMainLooper()).idle();
		return c;
	}
}
