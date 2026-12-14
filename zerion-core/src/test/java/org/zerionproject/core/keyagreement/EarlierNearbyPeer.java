package org.zerionproject.core.keyagreement;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridEncapsulationResult;
import org.zerionproject.core.api.crypto.KeyAgreementCrypto;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.PublicKey;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.keyagreement.Payload;
import org.zerionproject.core.api.keyagreement.PayloadEncoder;

import java.security.MessageDigest;

import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.MASTER_KEY_LABEL;
import static org.zerionproject.core.api.keyagreement.KeyAgreementConstants.PROTOCOL_VERSION;

final class EarlierNearbyPeer {

	static final String EARLIER_SHARED_SECRET_LABEL =
			"org.zerionproject.core.keyagreement/HYBRID_SHARED_SECRET_V5";

	private final CryptoComponent crypto;
	private final KeyAgreementCrypto keyAgreementCrypto;
	private final PayloadEncoder payloadEncoder;
	private final KeyAgreementTransport transport;
	private final Payload theirPayload, ourPayload;
	private final KeyPair ourKeyPair;
	private final boolean alice;

	EarlierNearbyPeer(CryptoComponent crypto,
			KeyAgreementCrypto keyAgreementCrypto,
			PayloadEncoder payloadEncoder, KeyAgreementTransport transport,
			Payload theirPayload, Payload ourPayload, KeyPair ourKeyPair,
			boolean alice) {
		this.crypto = crypto;
		this.keyAgreementCrypto = keyAgreementCrypto;
		this.payloadEncoder = payloadEncoder;
		this.transport = transport;
		this.theirPayload = theirPayload.withoutCapabilities();
		this.ourPayload = ourPayload.withoutCapabilities();
		this.ourKeyPair = ourKeyPair;
		this.alice = alice;
	}

	SecretKey perform() throws Exception {
		try {
			byte[] ours = ourKeyPair.getPublic().getEncoded();
			PublicKey theirs;
			SecretKey s;
			if (alice) {
				transport.sendKey(ours);
				theirs = receiveKey();
				HybridEncapsulationResult enc = crypto.hybridEncapsulate(theirs);
				transport.sendKemCiphertext(enc.getCiphertext());
				s = crypto.deriveHybridSharedSecretAsResponder(
						EARLIER_SHARED_SECRET_LABEL, theirs, ourKeyPair,
						enc.getSharedSecret(), new byte[] {PROTOCOL_VERSION},
						ours, theirs.getEncoded(), enc.getCiphertext());
			} else {
				theirs = receiveKey();
				transport.sendKey(ours);
				byte[] ciphertext = transport.receiveKemCiphertext();
				s = crypto.deriveHybridSharedSecret(
						EARLIER_SHARED_SECRET_LABEL, theirs, ourKeyPair,
						ciphertext, new byte[] {PROTOCOL_VERSION},
						theirs.getEncoded(), ours, ciphertext);
			}
			byte[] theirEncoded = payloadEncoder.encode(theirPayload);
			byte[] ourEncoded = payloadEncoder.encode(ourPayload);
			byte[] ourConfirm = keyAgreementCrypto.deriveConfirmationRecord(s,
					theirEncoded, ourEncoded, theirs, ourKeyPair, alice, alice);
			byte[] expected = keyAgreementCrypto.deriveConfirmationRecord(s,
					theirEncoded, ourEncoded, theirs, ourKeyPair, alice, !alice);
			byte[] theirConfirm;
			if (alice) {
				transport.sendConfirm(ourConfirm);
				theirConfirm = transport.receiveConfirm();
			} else {
				theirConfirm = transport.receiveConfirm();
				transport.sendConfirm(ourConfirm);
			}
			if (!MessageDigest.isEqual(expected, theirConfirm)) {
				throw new AbortException();
			}
			return crypto.deriveKey(MASTER_KEY_LABEL, s);
		} catch (Exception e) {
			transport.sendAbort(!(e instanceof AbortException));
			throw e;
		}
	}

	private PublicKey receiveKey() throws Exception {
		PublicKey theirs = crypto.getHybridAgreementKeyParser()
				.parsePublicKey(transport.receiveKey());
		if (!MessageDigest.isEqual(theirPayload.getCommitment(),
				keyAgreementCrypto.deriveKeyCommitment(theirs))) {
			throw new AbortException();
		}
		return theirs;
	}
}
