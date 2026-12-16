package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class EthSourceException extends Exception {

	public enum Reason {
		UNREACHABLE,
		DISAGREE,
		WRONG_CHAIN,
		REVERTED,
		MALFORMED
	}

	private final Reason reason;

	public EthSourceException(Reason reason) {
		super(reason.name());
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}
}
