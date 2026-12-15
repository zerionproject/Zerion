package org.zerionproject.core.crypto.pcs;

import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.KpId;
import org.zerionproject.core.api.crypto.pcs.MlKemEncapsulation;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.Mode3FullState;
import org.zerionproject.core.api.crypto.pcs.PcsException;
import org.briarproject.nullsafety.NotNullByDefault;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.function.Supplier;

import javax.annotation.Nullable;
import javax.inject.Inject;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_CIPHERTEXT_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_RECV_ROTATION_INTERVAL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_SEND_ROTATION_INTERVAL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_ENCAPSULATION_KEY_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_CK_PQ_LABEL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_MK_LABEL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_X25519_MLKEM_CK_LABEL;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_X25519_MLKEM_MK_LABEL;

@NotNullByDefault
class Mode3FullRatchetImpl implements Mode3FullRatchet {

	private final CryptoComponent crypto;
	private final MlKemProvider mlKemProvider;
	private final Mode3FullX25519 x25519;

	@Inject
	Mode3FullRatchetImpl(CryptoComponent crypto, MlKemProvider mlKemProvider) {
		this(crypto, mlKemProvider, crypto::generateAgreementKeyPair);
	}

	Mode3FullRatchetImpl(CryptoComponent crypto, MlKemProvider mlKemProvider,
			Supplier<KeyPair> x25519KeyPairs) {
		this.crypto = crypto;
		this.mlKemProvider = mlKemProvider;
		this.x25519 = new Mode3FullX25519(crypto, x25519KeyPairs);
	}

	@Override
	public SecretKey deriveHybridMessageKey(SecretKey classicalMessageKey,
			byte[] sharedSecret) {
		return crypto.deriveKey(MODE3_FULL_MK_LABEL, classicalMessageKey,
				sharedSecret);
	}

	@Override
	public SecretKey mixPqSecretIntoChainKey(SecretKey chainKey,
			byte[] sharedSecret) {
		return crypto.deriveKey(MODE3_FULL_CK_PQ_LABEL, chainKey, sharedSecret);
	}

	@Override
	public SecretKey deriveX25519MlKemMessageKey(SecretKey classicalMessageKey,
			byte[] hybridSecret) {
		return crypto.deriveKey(MODE3_FULL_X25519_MLKEM_MK_LABEL,
				classicalMessageKey, hybridSecret);
	}

	@Override
	public SecretKey mixX25519MlKemSecretIntoChainKey(SecretKey chainKey,
			byte[] hybridSecret) {
		return crypto.deriveKey(MODE3_FULL_X25519_MLKEM_CK_LABEL, chainKey,
				hybridSecret);
	}

	@Override
	public Mode3FullState createInitialState() {
		MlKemKeyPair initialKp =
				x25519.withFreshKey(mlKemProvider.generateKeyPair());
		return new Mode3FullState(null, initialKp, new LinkedHashMap<>(), 0);
	}

	@Override
	public PqSendResult pqEncapsulateSend(Mode3FullState state,
			long ownSendsSinceRotation, long receivedSinceRotation) {
		byte[] theirPk = state.getTheirActivePqPk();
		byte[] ct;
		byte[] sharedSecret;
		boolean rotate;
		KpId kpIdUsed;
		if (theirPk == null) {
			ct = new byte[MLKEM_CIPHERTEXT_SIZE];
			sharedSecret = null;
			rotate = false;
			kpIdUsed = null;
		} else {
			MlKemEncapsulation enc = mlKemProvider.encapsulate(theirPk);
			ct = enc.getCiphertext();
			sharedSecret = enc.getSharedSecret().clone();
			Arrays.fill(enc.getSharedSecret(), (byte) 0);
			rotate = (ownSendsSinceRotation
					>= MODE3_FULL_SEND_ROTATION_INTERVAL - 1
					|| receivedSinceRotation
					>= MODE3_FULL_RECV_ROTATION_INTERVAL)
					&& state.canRotate();
			kpIdUsed = KpId.of(theirPk);
		}

		MlKemKeyPair nextKp = rotate
				? x25519.withFreshKey(mlKemProvider.generateKeyPair())
				: state.getOurActiveKeyPair();
		byte[] pkAdvertise = nextKp.getEncapsulationKey();
		byte[] theirX25519 = state.getTheirActiveX25519Pk();
		boolean hybrid = sharedSecret != null && theirX25519 != null
				&& nextKp.hasX25519();
		if (hybrid) {
			byte[] pqSecret = sharedSecret;
			try {
				sharedSecret = x25519.combine(nextKp, theirX25519, pqSecret, ct,
						nextKp.getX25519PublicKey(), theirX25519);
			} catch (GeneralSecurityException e) {
				if (rotate) nextKp.destroy();
				throw new IllegalStateException(e);
			} finally {
				Arrays.fill(pqSecret, (byte) 0);
			}
		}

		Mode3FullState newState = rotate
				? state.withSendAdvance(nextKp)
				: state.withSendAdvanceNoRotate();

		return new PqSendResult(pkAdvertise, ct, kpIdUsed, sharedSecret,
				newState, rotate, nextKp.getX25519PublicKey(), hybrid);
	}

	@Override
	public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
			byte[] ciphertext, byte[] theirNewPqPk) throws PcsException {
		return pqDecapsulateRecv(state, kpId, ciphertext, theirNewPqPk, null);
	}

	@Override
	public PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
			byte[] ciphertext, byte[] theirNewPqPk,
			@Nullable byte[] theirX25519Pk) throws PcsException {
		if (ciphertext.length != MLKEM_CIPHERTEXT_SIZE) {
			throw new PcsException("Mode 3-Full CT length mismatch");
		}
		if (theirNewPqPk.length != MLKEM_ENCAPSULATION_KEY_SIZE) {
			throw new PcsException("Mode 3-Full advertised PK length mismatch");
		}
		if (!mlKemProvider.isValidEncapsulationKey(theirNewPqPk)) {
			throw new PcsException("Mode 3-Full advertised PK rejected");
		}
		if (theirX25519Pk != null
				&& !Mode3FullX25519.isAcceptablePublicKey(theirX25519Pk)) {
			throw new PcsException("Mode 3-Full X25519 key rejected");
		}

		byte[] sharedSecret = null;
		boolean hybrid = false;
		if (!isZeroSentinel(ciphertext)) {
			if (kpId == null) {
				throw new PcsException(
						"Mode 3-Full kpId missing for non-zero CT");
			}
			MlKemKeyPair kp = state.findKeypairById(kpId);
			if (kp == null) {
				throw new PcsException(
						"Mode 3-Full kpId not in retention window");
			}
			sharedSecret = mlKemProvider.decapsulate(
					kp.getDecapsulationKey(), ciphertext);
			if (theirX25519Pk != null && kp.hasX25519()) {
				byte[] pqSecret = sharedSecret;
				try {
					sharedSecret = x25519.combine(kp, theirX25519Pk, pqSecret,
							ciphertext, theirX25519Pk, kp.getX25519PublicKey());
				} catch (GeneralSecurityException e) {
					throw new PcsException("Mode 3-Full X25519 agreement failed");
				} finally {
					Arrays.fill(pqSecret, (byte) 0);
				}
				hybrid = true;
			}
		}

		KpId used = sharedSecret == null ? null : kpId;
		Mode3FullState newState = theirX25519Pk == null
				? state.withRecvAdvanceUnprunedMlKemOnly(theirNewPqPk, used)
				: state.withRecvAdvanceUnprunedHybrid(theirNewPqPk,
						theirX25519Pk.clone(), used);
		return new PqRecvResult(sharedSecret, newState, hybrid);
	}

	private boolean isZeroSentinel(byte[] ct) {
		for (byte b : ct) {
			if (b != 0) return false;
		}
		return true;
	}
}
