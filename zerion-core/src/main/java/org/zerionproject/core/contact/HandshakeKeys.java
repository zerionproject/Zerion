package org.zerionproject.core.contact;

import org.zerionproject.core.api.crypto.SecretKey;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.concurrent.Immutable;

@Immutable
@NotNullByDefault
final class HandshakeKeys {

	private final SecretKey confirmationKey;
	private final SecretKey exchangeKey;
	private final SecretKey rootKey;

	HandshakeKeys(SecretKey confirmationKey, SecretKey exchangeKey,
			SecretKey rootKey) {
		this.confirmationKey = confirmationKey;
		this.exchangeKey = exchangeKey;
		this.rootKey = rootKey;
	}

	SecretKey getConfirmationKey() {
		return confirmationKey;
	}

	SecretKey getExchangeKey() {
		return exchangeKey;
	}

	SecretKey getRootKey() {
		return rootKey;
	}

	void clear() {
		confirmationKey.clear();
		exchangeKey.clear();
		rootKey.clear();
	}
}
