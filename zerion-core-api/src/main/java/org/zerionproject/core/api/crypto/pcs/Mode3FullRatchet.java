package org.zerionproject.core.api.crypto.pcs;

import org.zerionproject.core.api.crypto.SecretKey;
import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
public interface Mode3FullRatchet {

	Mode3FullState createInitialState();

	PqSendResult pqEncapsulateSend(Mode3FullState state,
			long ownSendsSinceRotation, long receivedSinceRotation);

	PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
			byte[] ciphertext, byte[] theirNewPqPk) throws PcsException;

	PqRecvResult pqDecapsulateRecv(Mode3FullState state, KpId kpId,
			byte[] ciphertext, byte[] theirNewPqPk,
			@Nullable byte[] theirX25519Pk) throws PcsException;

	SecretKey deriveHybridMessageKey(SecretKey classicalMessageKey,
			byte[] sharedSecret);

	SecretKey mixPqSecretIntoChainKey(SecretKey chainKey, byte[] sharedSecret);

	SecretKey deriveX25519MlKemMessageKey(SecretKey classicalMessageKey,
			byte[] hybridSecret);

	SecretKey mixX25519MlKemSecretIntoChainKey(SecretKey chainKey,
			byte[] hybridSecret);

	@NotNullByDefault
	final class PqSendResult {

		private final byte[] pkAdvertise;
		private final byte[] ciphertext;
		@Nullable
		private final KpId kpIdUsed;
		@Nullable
		private final byte[] sharedSecret;
		private final Mode3FullState newState;
		private final boolean rotated;
		@Nullable
		private final byte[] x25519Advertise;
		private final boolean x25519Hybrid;

		public PqSendResult(byte[] pkAdvertise, byte[] ciphertext,
				@Nullable KpId kpIdUsed, @Nullable byte[] sharedSecret,
				Mode3FullState newState, boolean rotated) {
			this(pkAdvertise, ciphertext, kpIdUsed, sharedSecret, newState,
					rotated, null, false);
		}

		public PqSendResult(byte[] pkAdvertise, byte[] ciphertext,
				@Nullable KpId kpIdUsed, @Nullable byte[] sharedSecret,
				Mode3FullState newState, boolean rotated,
				@Nullable byte[] x25519Advertise, boolean x25519Hybrid) {
			if (x25519Hybrid && (x25519Advertise == null
					|| sharedSecret == null)) {
				throw new IllegalArgumentException();
			}
			this.pkAdvertise = pkAdvertise;
			this.ciphertext = ciphertext;
			this.kpIdUsed = kpIdUsed;
			this.sharedSecret = sharedSecret;
			this.newState = newState;
			this.rotated = rotated;
			this.x25519Advertise = x25519Advertise;
			this.x25519Hybrid = x25519Hybrid;
		}

		public boolean isRotated() {
			return rotated;
		}

		public byte[] getPkAdvertise() {
			return pkAdvertise;
		}

		public byte[] getCiphertext() {
			return ciphertext;
		}

		@Nullable
		public KpId getKpIdUsed() {
			return kpIdUsed;
		}

		@Nullable
		public byte[] getSharedSecret() {
			return sharedSecret;
		}

		public Mode3FullState getNewState() {
			return newState;
		}

		@Nullable
		public byte[] getX25519Advertise() {
			return x25519Advertise;
		}

		public boolean isX25519Hybrid() {
			return x25519Hybrid;
		}
	}

	@NotNullByDefault
	final class PqRecvResult {

		@Nullable
		private final byte[] sharedSecret;
		private final Mode3FullState newState;
		private final boolean x25519Hybrid;

		public PqRecvResult(@Nullable byte[] sharedSecret,
				Mode3FullState newState) {
			this(sharedSecret, newState, false);
		}

		public PqRecvResult(@Nullable byte[] sharedSecret,
				Mode3FullState newState, boolean x25519Hybrid) {
			if (x25519Hybrid && sharedSecret == null) {
				throw new IllegalArgumentException();
			}
			this.sharedSecret = sharedSecret;
			this.newState = newState;
			this.x25519Hybrid = x25519Hybrid;
		}

		@Nullable
		public byte[] getSharedSecret() {
			return sharedSecret;
		}

		public Mode3FullState getNewState() {
			return newState;
		}

		public boolean isX25519Hybrid() {
			return x25519Hybrid;
		}
	}
}
