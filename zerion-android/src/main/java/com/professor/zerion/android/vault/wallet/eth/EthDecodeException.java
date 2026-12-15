package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class EthDecodeException extends Exception {

	public EthDecodeException(String reason) {
		super(reason);
	}
}
