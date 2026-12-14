package org.zerionproject.core.contact;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridEncapsulationResult;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.PublicKey;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.record.Record;
import org.zerionproject.core.api.record.RecordReader;
import org.zerionproject.core.api.record.RecordReaderFactory;
import org.zerionproject.core.api.record.RecordWriter;
import org.zerionproject.core.api.record.RecordWriterFactory;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.annotation.Nullable;

import static org.zerionproject.core.api.Bytes.compare;
import static org.zerionproject.core.api.contact.HandshakeLinkConstants.HYBRID_COMMITMENT_BYTES;
import static org.zerionproject.core.api.contact.HandshakeLinkConstants.HYBRID_COMMITMENT_LABEL;
import static org.zerionproject.core.contact.HandshakeConstants.KCI_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeConstants.PROTOCOL_MAJOR_VERSION;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_HYBRID_STATIC_KEY;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_KEM_CIPHERTEXT;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_MINOR_VERSION;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_MODE3_CAPABILITY;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_PROOF_OF_OWNERSHIP;
import static org.zerionproject.core.contact.HandshakeRecordTypes.RECORD_TYPE_STATIC_KEM_CIPHERTEXT;

final class EarlierLinkPeer {

	static final int NO_MINOR_VERSION_RECORD = -1;

	private static final String MODE3_CAP_MAC_LABEL =
			"org.zerionproject/MODE3_CAPABILITY_MAC";

	private final CryptoComponent crypto;
	private final HandshakeCrypto handshakeCrypto;
	private final RecordReaderFactory recordReaderFactory;
	private final RecordWriterFactory recordWriterFactory;
	private final KeyPair staticKeys;
	private final byte[] theirCommitment;
	private final int minorVersion;

	@Nullable
	private volatile SecretKey secret;
	private volatile int minorVersionSeen = NO_MINOR_VERSION_RECORD;

	EarlierLinkPeer(CryptoComponent crypto,
			RecordReaderFactory recordReaderFactory,
			RecordWriterFactory recordWriterFactory, KeyPair staticKeys,
			byte[] theirLinkKey, int minorVersion) {
		this.crypto = crypto;
		this.handshakeCrypto = new HandshakeCryptoImpl(crypto);
		this.recordReaderFactory = recordReaderFactory;
		this.recordWriterFactory = recordWriterFactory;
		this.staticKeys = staticKeys;
		this.theirCommitment = Arrays.copyOfRange(theirLinkKey, 0,
				HYBRID_COMMITMENT_BYTES);
		this.minorVersion = minorVersion;
	}

	@Nullable
	SecretKey getSecret() {
		return secret;
	}

	int getMinorVersionSeen() {
		return minorVersionSeen;
	}

	boolean hasAliceRole() {
		return compare(crypto.hash(HYBRID_COMMITMENT_LABEL,
				staticKeys.getPublic().getEncoded()), theirCommitment) < 0;
	}

	void handshake(InputStream in, OutputStream out) throws IOException {
		RecordReader r = recordReaderFactory.createRecordReader(in, false);
		RecordWriter w = recordWriterFactory.createRecordWriter(out, false);
		boolean alice = hasAliceRole();

		PublicKey theirStatic;
		if (alice) {
			write(w, RECORD_TYPE_HYBRID_STATIC_KEY,
					staticKeys.getPublic().getEncoded());
			theirStatic = parse(read(r, RECORD_TYPE_HYBRID_STATIC_KEY));
		} else {
			theirStatic = parse(read(r, RECORD_TYPE_HYBRID_STATIC_KEY));
			write(w, RECORD_TYPE_HYBRID_STATIC_KEY,
					staticKeys.getPublic().getEncoded());
		}

		KeyPair ephemeral = crypto.generateHybridAgreementKeyPair();
		PublicKey theirEphemeral;
		if (alice) {
			writeEphemeral(w, ephemeral);
			theirEphemeral = readEphemeral(r);
		} else {
			theirEphemeral = readEphemeral(r);
			writeEphemeral(w, ephemeral);
		}
		if (minorVersionSeen < KCI_MINOR_VERSION) throw new FormatException();

		byte ourMinor = (byte) Math.max(minorVersion, 0);
		SecretKey k;
		try {
			byte[] ephemeralCt, toAliceCt, toBobCt;
			byte[] ephemeralSecret, toAliceSecret, toBobSecret;
			if (alice) {
				HybridEncapsulationResult e =
						handshakeCrypto.hybridEncapsulate(theirEphemeral);
				ephemeralCt = e.getCiphertext();
				ephemeralSecret = e.getSharedSecret();
				HybridEncapsulationResult toBob =
						handshakeCrypto.hybridEncapsulate(theirStatic);
				toBobCt = toBob.getCiphertext();
				toBobSecret = toBob.getSharedSecret();
				write(w, RECORD_TYPE_KEM_CIPHERTEXT, ephemeralCt);
				write(w, RECORD_TYPE_STATIC_KEM_CIPHERTEXT, toBobCt);
				toAliceCt = read(r, RECORD_TYPE_STATIC_KEM_CIPHERTEXT);
				toAliceSecret = handshakeCrypto.hybridDecapsulate(staticKeys,
						toAliceCt);
			} else {
				ephemeralCt = read(r, RECORD_TYPE_KEM_CIPHERTEXT);
				toBobCt = read(r, RECORD_TYPE_STATIC_KEM_CIPHERTEXT);
				ephemeralSecret = handshakeCrypto.hybridDecapsulate(ephemeral,
						ephemeralCt);
				toBobSecret = handshakeCrypto.hybridDecapsulate(staticKeys,
						toBobCt);
				HybridEncapsulationResult toAlice =
						handshakeCrypto.hybridEncapsulate(theirStatic);
				toAliceCt = toAlice.getCiphertext();
				toAliceSecret = toAlice.getSharedSecret();
				write(w, RECORD_TYPE_STATIC_KEM_CIPHERTEXT, toAliceCt);
			}
			k = handshakeCrypto.deriveHybridMasterKeyPqAuth(theirStatic,
					theirEphemeral, staticKeys, ephemeral, ephemeralCt,
					ephemeralSecret, toAliceCt, toAliceSecret, toBobCt,
					toBobSecret, alice, ourMinor, (byte) minorVersionSeen);
		} catch (GeneralSecurityException e) {
			throw new FormatException();
		}

		byte[] ourProof = handshakeCrypto.proveOwnership(k, alice);
		byte[] theirProof;
		if (alice) {
			write(w, RECORD_TYPE_PROOF_OF_OWNERSHIP, ourProof);
			theirProof = read(r, RECORD_TYPE_PROOF_OF_OWNERSHIP);
		} else {
			theirProof = read(r, RECORD_TYPE_PROOF_OF_OWNERSHIP);
			write(w, RECORD_TYPE_PROOF_OF_OWNERSHIP, ourProof);
		}
		if (!handshakeCrypto.verifyOwnership(k, !alice, theirProof)) {
			throw new FormatException();
		}
		byte[] cap = {0x01};
		byte[] mac = crypto.mac(MODE3_CAP_MAC_LABEL, k, cap);
		byte[] capability = new byte[1 + mac.length];
		capability[0] = cap[0];
		System.arraycopy(mac, 0, capability, 1, mac.length);
		write(w, RECORD_TYPE_MODE3_CAPABILITY, capability);
		out.close();
		byte[] theirCapability = read(r, RECORD_TYPE_MODE3_CAPABILITY);
		if (theirCapability.length < 1 || !crypto.verifyMac(
				Arrays.copyOfRange(theirCapability, 1, theirCapability.length),
				MODE3_CAP_MAC_LABEL, k, new byte[] {theirCapability[0]})) {
			throw new FormatException();
		}
		secret = k;
	}

	private void writeEphemeral(RecordWriter w, KeyPair ephemeral)
			throws IOException {
		if (minorVersion != NO_MINOR_VERSION_RECORD) {
			write(w, RECORD_TYPE_MINOR_VERSION,
					new byte[] {(byte) minorVersion});
		}
		write(w, RECORD_TYPE_HYBRID_STATIC_KEY,
				ephemeral.getPublic().getEncoded());
	}

	private PublicKey readEphemeral(RecordReader r) throws IOException {
		Record first = r.readRecord();
		if (first == null) throw new EOFException();
		if (first.getRecordType() == RECORD_TYPE_MINOR_VERSION) {
			byte[] mv = first.getPayload();
			if (mv.length == 1) minorVersionSeen = mv[0] & 0xFF;
			return parse(read(r, RECORD_TYPE_HYBRID_STATIC_KEY));
		}
		if (first.getRecordType() != RECORD_TYPE_HYBRID_STATIC_KEY) {
			throw new FormatException();
		}
		return parse(first.getPayload());
	}

	private PublicKey parse(byte[] key) throws FormatException {
		try {
			return crypto.getHybridAgreementKeyParser().parsePublicKey(key);
		} catch (GeneralSecurityException e) {
			throw new FormatException();
		}
	}

	private static byte[] read(RecordReader r, byte type) throws IOException {
		Record rec = r.readRecord();
		if (rec == null) throw new EOFException();
		if (rec.getRecordType() != type) throw new FormatException();
		return rec.getPayload();
	}

	private static void write(RecordWriter w, byte type, byte[] payload)
			throws IOException {
		w.writeRecord(new Record(PROTOCOL_MAJOR_VERSION, type, payload));
		w.flush();
	}
}
