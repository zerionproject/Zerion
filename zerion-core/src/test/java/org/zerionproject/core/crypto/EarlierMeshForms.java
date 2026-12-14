package org.zerionproject.core.crypto;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.HybridEncapsulationResult;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.PrivateKey;
import org.zerionproject.core.api.crypto.PublicKey;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.crypto.async.AsyncEnvelope;
import org.zerionproject.core.crypto.async.AsyncPrekeyBundle;
import org.zerionproject.core.crypto.async.AsyncSealedSender;
import org.zerionproject.core.util.ByteUtils;

import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.List;

import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_AGREEMENT_PUBLIC_KEY_BYTES;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_BYTES;
import static org.zerionproject.core.api.crypto.PostQuantumConstants.HYBRID_SIGNATURE_PUBLIC_KEY_BYTES;
import static org.zerionproject.core.api.transport.TransportConstants.MAC_LENGTH;
import static org.zerionproject.core.api.transport.TransportConstants.STREAM_HEADER_NONCE_LENGTH;

public final class EarlierMeshForms {

	public static final int SIGNED_BUNDLE_VERSION = 0x01;

	private static final String LABEL_SIGNED_PREKEY =
			"org.zerionproject.async/SIGNED_PREKEY";
	private static final String LABEL_BUNDLE =
			"org.zerionproject.async/PREKEY_BUNDLE";
	private static final String LABEL_AGREE = "ASYNC_SEALED_SENDER_V1";
	private static final String LABEL_ENVELOPE_KEY =
			"org.zerionproject.async/ENVELOPE_KEY";
	private static final String LABEL_ENVELOPE_NONCE =
			"org.zerionproject.async/ENVELOPE_NONCE";
	private static final String LABEL_SENDER_AUTH =
			"org.zerionproject.async/SENDER_AUTH";
	private static final String LABEL_SENDER_AUTH_KEY_V2 =
			"org.zerionproject.async/SENDER_AUTH_KEY_V2";
	private static final String LABEL_SENDER_AUTH_V2 =
			"org.zerionproject.async/SENDER_AUTH_V2";

	private static final int SIG_PUB = HYBRID_SIGNATURE_PUBLIC_KEY_BYTES;
	private static final int AGREE_PUB = HYBRID_AGREEMENT_PUBLIC_KEY_BYTES;
	private static final int SIG = HYBRID_SIGNATURE_BYTES;

	public interface Trailer {
		byte[] over(byte[] signedContent) throws GeneralSecurityException;
	}

	private EarlierMeshForms() {
	}

	public static byte[] signedBundle(CryptoComponent crypto,
			byte[] identitySigPub, PrivateKey identitySigPriv,
			byte[] identityAgreePub, long signedPrekeyId,
			byte[] signedPrekeyPub, long signedPrekeyExpiry,
			List<AsyncPrekeyBundle.OneTimePrekey> oneTimePrekeys)
			throws GeneralSecurityException {
		byte[] prekeySig = crypto.hybridSign(LABEL_SIGNED_PREKEY,
				signedPrekeyContent(signedPrekeyId, signedPrekeyPub,
						signedPrekeyExpiry), identitySigPriv);
		byte[] content = bundleContent(identitySigPub, identityAgreePub,
				signedPrekeyId, signedPrekeyPub, signedPrekeyExpiry,
				prekeySig, oneTimePrekeys);
		byte[] bundleSig = crypto.hybridSign(LABEL_BUNDLE, content,
				identitySigPriv);
		return concat(content, bundleSig);
	}

	public static boolean signedBundleSignaturesHold(CryptoComponent crypto,
			byte[] encoded) throws GeneralSecurityException {
		if ((encoded[0] & 0xFF) != SIGNED_BUNDLE_VERSION) return false;
		int off = 1;
		byte[] identitySigPub = Arrays.copyOfRange(encoded, off,
				off + SIG_PUB);
		off += SIG_PUB + AGREE_PUB;
		long signedPrekeyId = ByteUtils.readUint32(encoded, off);
		off += ByteUtils.INT_32_BYTES;
		byte[] signedPrekeyPub = Arrays.copyOfRange(encoded, off,
				off + AGREE_PUB);
		off += AGREE_PUB;
		long expiry = ByteUtils.readUint64(encoded, off);
		off += ByteUtils.INT_64_BYTES;
		byte[] prekeySig = Arrays.copyOfRange(encoded, off, off + SIG);
		PublicKey identity = crypto.getHybridSignatureKeyParser()
				.parsePublicKey(identitySigPub);
		if (!crypto.verifyHybridSignature(prekeySig, LABEL_SIGNED_PREKEY,
				signedPrekeyContent(signedPrekeyId, signedPrekeyPub, expiry),
				identity)) {
			return false;
		}
		byte[] content = Arrays.copyOf(encoded, encoded.length - SIG);
		byte[] bundleSig = Arrays.copyOfRange(encoded, encoded.length - SIG,
				encoded.length);
		return crypto.verifyHybridSignature(bundleSig, LABEL_BUNDLE, content,
				identity);
	}

	public static byte[] signedEnvelope(CryptoComponent crypto,
			AsyncSealedSender.SealRequest r, PrivateKey senderIdentitySigPriv)
			throws GeneralSecurityException {
		return sealWithTrailer(crypto, r, signedContent -> crypto.hybridSign(
				LABEL_SENDER_AUTH, signedContent, senderIdentitySigPriv));
	}

	public static byte[] keyedEnvelopeWithPadding(CryptoComponent crypto,
			AsyncSealedSender.SealRequest r, byte[] linkKey, byte[] padding)
			throws GeneralSecurityException {
		if (padding.length != SIG - AsyncSealedSender.TAG_BYTES) {
			throw new IllegalArgumentException("bad padding length");
		}
		return sealWithTrailer(crypto, r, signedContent -> concat(
				tag(crypto, linkKey, signedContent), padding));
	}

	public static byte[] sealWithTrailer(CryptoComponent crypto,
			AsyncSealedSender.SealRequest r, Trailer trailer)
			throws GeneralSecurityException {
		KeyPair ephemeral = crypto.generateHybridAgreementKeyPair();
		byte[] ephemeralPub = ephemeral.getPublic().getEncoded();
		HybridEncapsulationResult enc =
				crypto.hybridEncapsulate(r.recipientAgreementPub);
		byte[] kemCt = enc.getCiphertext();
		byte[] transcript = transcript(r.recipientIdentitySigPub,
				r.recipientIdentityAgreePub, r.prekeyKind, r.prekeyId,
				r.signedPrekeyId, ephemeralPub, kemCt, r.ttl, r.dedupId);
		SecretKey mk = crypto.deriveHybridSharedSecretAsResponder(LABEL_AGREE,
				r.recipientAgreementPub, ephemeral, enc.getSharedSecret(),
				transcript);
		byte[] innerPrefix = concat(r.senderIdentitySigPub,
				new byte[] {(byte) r.messageType}, r.payload, uint32(r.ttl),
				r.dedupId, uint64(r.sendTimestamp));
		byte[] trailerBytes = trailer.over(concat(transcript, innerPrefix));
		if (trailerBytes.length != SIG) {
			throw new IllegalArgumentException("bad trailer length");
		}
		byte[] aeadBlob = aead(crypto, true, mk, transcript,
				concat(innerPrefix, trailerBytes));
		return new AsyncEnvelope(r.prekeyKind, r.prekeyId, r.signedPrekeyId,
				ephemeralPub, kemCt, r.ttl, r.dedupId, aeadBlob).encode();
	}

	public static boolean signedEnvelopeSignatureHolds(CryptoComponent crypto,
			byte[] envelopeBytes, AsyncSealedSender.OpenRequest r)
			throws Exception {
		AsyncEnvelope env = AsyncEnvelope.decode(envelopeBytes);
		PublicKey ephemeralPub = crypto.getHybridAgreementKeyParser()
				.parsePublicKey(env.getSenderEphemeralPub());
		byte[] transcript = transcript(r.recipientIdentitySigPub,
				r.recipientIdentityAgreePub, env.getPrekeyKind(),
				env.getPrekeyId(), env.getSignedPrekeyId(),
				env.getSenderEphemeralPub(), env.getKemCiphertext(),
				env.getTtl(), env.getDedupId());
		SecretKey mk = crypto.deriveHybridSharedSecret(LABEL_AGREE,
				ephemeralPub, r.recipientAgreementKeyPair,
				env.getKemCiphertext(), transcript);
		byte[] inner = aead(crypto, false, mk, transcript, env.getAeadBlob());
		byte[] senderSigPub = Arrays.copyOfRange(inner, 0, SIG_PUB);
		byte[] innerPrefix = Arrays.copyOf(inner, inner.length - SIG);
		byte[] sig = Arrays.copyOfRange(inner, inner.length - SIG,
				inner.length);
		boolean zeroPadded = true;
		for (int i = AsyncSealedSender.TAG_BYTES; i < SIG; i++) {
			if (sig[i] != 0) zeroPadded = false;
		}
		if (zeroPadded) return false;
		return crypto.verifyHybridSignature(sig, LABEL_SENDER_AUTH,
				concat(transcript, innerPrefix),
				crypto.getHybridSignatureKeyParser()
						.parsePublicKey(senderSigPub));
	}

	private static byte[] tag(CryptoComponent crypto, byte[] linkKey,
			byte[] signedContent) {
		SecretKey authKey = crypto.deriveKey(LABEL_SENDER_AUTH_KEY_V2,
				new SecretKey(linkKey.clone()));
		return crypto.mac(LABEL_SENDER_AUTH_V2, authKey, signedContent);
	}

	private static byte[] transcript(byte[] recipientIdentitySigPub,
			byte[] recipientIdentityAgreePub, int prekeyKind, byte[] prekeyId,
			long signedPrekeyId, byte[] ephemeralPub, byte[] kemCt, long ttl,
			byte[] dedupId) {
		return concat(new byte[] {(byte) AsyncEnvelope.VERSION},
				recipientIdentitySigPub, recipientIdentityAgreePub,
				new byte[] {(byte) prekeyKind}, prekeyId,
				uint32(signedPrekeyId), ephemeralPub, kemCt, uint32(ttl),
				dedupId);
	}

	private static byte[] aead(CryptoComponent crypto, boolean encrypt,
			SecretKey mk, byte[] transcript, byte[] input)
			throws GeneralSecurityException {
		SecretKey envKey = crypto.deriveKey(LABEL_ENVELOPE_KEY, mk);
		byte[] nonce = Arrays.copyOf(
				crypto.mac(LABEL_ENVELOPE_NONCE, mk, transcript),
				STREAM_HEADER_NONCE_LENGTH);
		XSalsa20Poly1305AuthenticatedCipher cipher =
				new XSalsa20Poly1305AuthenticatedCipher();
		cipher.init(encrypt, envKey, nonce);
		int outLen = encrypt ? input.length + MAC_LENGTH
				: input.length - MAC_LENGTH;
		byte[] out = new byte[outLen];
		cipher.process(input, 0, input.length, out, 0);
		return out;
	}

	private static byte[] signedPrekeyContent(long id, byte[] pub,
			long expiry) {
		return concat(new byte[] {(byte) SIGNED_BUNDLE_VERSION}, uint32(id),
				pub, uint64(expiry));
	}

	private static byte[] bundleContent(byte[] identitySigPub,
			byte[] identityAgreePub, long signedPrekeyId,
			byte[] signedPrekeyPub, long signedPrekeyExpiry,
			byte[] signedPrekeySig,
			List<AsyncPrekeyBundle.OneTimePrekey> oneTimePrekeys) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		out.write(SIGNED_BUNDLE_VERSION);
		out.write(identitySigPub, 0, identitySigPub.length);
		out.write(identityAgreePub, 0, identityAgreePub.length);
		byte[] id = uint32(signedPrekeyId);
		out.write(id, 0, id.length);
		out.write(signedPrekeyPub, 0, signedPrekeyPub.length);
		byte[] expiry = uint64(signedPrekeyExpiry);
		out.write(expiry, 0, expiry.length);
		out.write(signedPrekeySig, 0, signedPrekeySig.length);
		byte[] count = new byte[ByteUtils.INT_16_BYTES];
		ByteUtils.writeUint16(oneTimePrekeys.size(), count, 0);
		out.write(count, 0, count.length);
		for (AsyncPrekeyBundle.OneTimePrekey p : oneTimePrekeys) {
			out.write(p.id, 0, p.id.length);
			out.write(p.pub, 0, p.pub.length);
		}
		return out.toByteArray();
	}

	private static byte[] uint32(long v) {
		byte[] b = new byte[ByteUtils.INT_32_BYTES];
		ByteUtils.writeUint32(v, b, 0);
		return b;
	}

	private static byte[] uint64(long v) {
		byte[] b = new byte[ByteUtils.INT_64_BYTES];
		ByteUtils.writeUint64(v, b, 0);
		return b;
	}

	private static byte[] concat(byte[]... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (byte[] p : parts) out.write(p, 0, p.length);
		return out.toByteArray();
	}
}
