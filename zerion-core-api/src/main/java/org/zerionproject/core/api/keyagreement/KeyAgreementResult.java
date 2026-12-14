package org.zerionproject.core.api.keyagreement;

import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.plugin.duplex.DuplexTransportConnection;

public class KeyAgreementResult {

	private final SecretKey masterKey;
	private final SecretKey exchangeKey;
	private final DuplexTransportConnection connection;
	private final TransportId transportId;
	private final boolean alice;

	public KeyAgreementResult(SecretKey masterKey,
			SecretKey exchangeKey,
			DuplexTransportConnection connection, TransportId transportId,
			boolean alice) {
		if (exchangeKey == null || exchangeKey == masterKey) {
			throw new IllegalArgumentException();
		}
		this.masterKey = masterKey;
		this.exchangeKey = exchangeKey;
		this.connection = connection;
		this.transportId = transportId;
		this.alice = alice;
	}

	public SecretKey getMasterKey() {
		return masterKey;
	}

	public SecretKey getExchangeKey() {
		return exchangeKey;
	}

	public DuplexTransportConnection getConnection() {
		return connection;
	}

	public TransportId getTransportId() {
		return transportId;
	}

	public boolean wasAlice() {
		return alice;
	}
}
