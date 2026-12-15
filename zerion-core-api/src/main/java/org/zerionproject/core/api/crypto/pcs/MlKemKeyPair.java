package org.zerionproject.core.api.crypto.pcs;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

import javax.annotation.Nullable;
import javax.annotation.concurrent.NotThreadSafe;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.DH_PUBLIC_KEY_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_DECAPSULATION_KEY_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_EK_SEED_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_EK_VECTOR_SIZE;
import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MLKEM_ENCAPSULATION_KEY_SIZE;

@NotThreadSafe
@NotNullByDefault
public class MlKemKeyPair {

	private final byte[] encapsulationKey;
	private final byte[] decapsulationKey;
	private final byte[] ekSeed;
	private final byte[] ekVector;
	@Nullable
	private final byte[] x25519PublicKey;
	@Nullable
	private final byte[] x25519PrivateKey;

	public MlKemKeyPair(byte[] encapsulationKey, byte[] decapsulationKey,
			byte[] ekSeed, byte[] ekVector) {
		this(encapsulationKey, decapsulationKey, ekSeed, ekVector, null, null);
	}

	public MlKemKeyPair(byte[] encapsulationKey, byte[] decapsulationKey,
			byte[] ekSeed, byte[] ekVector, @Nullable byte[] x25519PublicKey,
			@Nullable byte[] x25519PrivateKey) {
		if (encapsulationKey.length != MLKEM_ENCAPSULATION_KEY_SIZE)
			throw new IllegalArgumentException();
		if (decapsulationKey.length != MLKEM_DECAPSULATION_KEY_SIZE)
			throw new IllegalArgumentException();
		if (ekSeed.length != MLKEM_EK_SEED_SIZE)
			throw new IllegalArgumentException();
		if (ekVector.length != MLKEM_EK_VECTOR_SIZE)
			throw new IllegalArgumentException();
		if ((x25519PublicKey == null) != (x25519PrivateKey == null))
			throw new IllegalArgumentException();
		if (x25519PublicKey != null
				&& (x25519PublicKey.length != DH_PUBLIC_KEY_SIZE
				|| x25519PrivateKey.length != DH_PUBLIC_KEY_SIZE))
			throw new IllegalArgumentException();
		this.encapsulationKey = encapsulationKey.clone();
		this.decapsulationKey = decapsulationKey.clone();
		this.ekSeed = ekSeed.clone();
		this.ekVector = ekVector.clone();
		this.x25519PublicKey =
				x25519PublicKey == null ? null : x25519PublicKey.clone();
		this.x25519PrivateKey =
				x25519PrivateKey == null ? null : x25519PrivateKey.clone();
	}

	public byte[] getEncapsulationKey() {
		return encapsulationKey;
	}

	public byte[] getDecapsulationKey() {
		return decapsulationKey;
	}

	public byte[] getEkSeed() {
		return ekSeed;
	}

	public byte[] getEkVector() {
		return ekVector;
	}

	public boolean hasX25519() {
		return x25519PublicKey != null;
	}

	@Nullable
	public byte[] getX25519PublicKey() {
		return x25519PublicKey;
	}

	@Nullable
	public byte[] getX25519PrivateKey() {
		return x25519PrivateKey;
	}

	public boolean isDestroyed() {
		for (byte b : decapsulationKey) {
			if (b != 0) return false;
		}
		return true;
	}

	public void destroy() {
		Arrays.fill(decapsulationKey, (byte) 0);
		if (x25519PrivateKey != null) {
			Arrays.fill(x25519PrivateKey, (byte) 0);
		}
	}

	public static MlKemKeyPair fromComponents(byte[] ekSeed, byte[] ekVector,
			byte[] decapsulationKey) {
		byte[] encapsulationKey = new byte[MLKEM_ENCAPSULATION_KEY_SIZE];
		System.arraycopy(ekSeed, 0, encapsulationKey, 0, ekSeed.length);
		System.arraycopy(ekVector, 0, encapsulationKey, ekSeed.length, ekVector.length);
		return new MlKemKeyPair(encapsulationKey, decapsulationKey, ekSeed, ekVector);
	}
}
