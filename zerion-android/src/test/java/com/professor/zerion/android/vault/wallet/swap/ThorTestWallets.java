package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;

import java.util.Arrays;

import javax.annotation.Nullable;

public final class ThorTestWallets {

	private ThorTestWallets() {
	}

	public static char[] password() {
		return new char[] {'w', 'a', 'l', 'l', 'e', 't', '-', '7', '7'};
	}

	static EthAddress receive(String walletId, String open)
			throws EthWalletException {
		if (walletId.equals(open)) return EthSwapRig.OWN;
		throw new EthWalletException(EthWalletException.Reason.OPEN_AGAIN);
	}

	static EthAddress checked(EthAddress stored, @Nullable char[] password)
			throws EthWalletException {
		try {
			if (password != null && !Arrays.equals(password, password())) {
				throw new EthWalletException(
						EthWalletException.Reason.WRONG_PASSWORD);
			}
			return stored;
		} finally {
			if (password != null) Arrays.fill(password, '\0');
		}
	}
}
