package org.zerionproject.core.crypto.pcs;

import org.zerionproject.core.api.crypto.AgreementPrivateKey;
import org.zerionproject.core.api.crypto.AgreementPublicKey;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.KeyPair;
import org.zerionproject.core.api.crypto.pcs.MlKemKeyPair;
import org.zerionproject.core.api.crypto.pcs.Mode3FullX25519Keys;
import org.briarproject.nullsafety.NotNullByDefault;

import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.function.Supplier;

import javax.annotation.concurrent.Immutable;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.MODE3_FULL_X25519_MLKEM_LABEL;

@Immutable
@NotNullByDefault
class Mode3FullX25519 {

	private final CryptoComponent crypto;
	private final Supplier<KeyPair> keyPairs;

	Mode3FullX25519(CryptoComponent crypto) {
		this(crypto, crypto::generateAgreementKeyPair);
	}

	Mode3FullX25519(CryptoComponent crypto, Supplier<KeyPair> keyPairs) {
		this.crypto = crypto;
		this.keyPairs = keyPairs;
	}

	MlKemKeyPair withFreshKey(MlKemKeyPair mlKem) {
		KeyPair x = keyPairs.get();
		byte[] pub = x.getPublic().getEncoded();
		byte[] priv = x.getPrivate().getEncoded();
		try {
			return new MlKemKeyPair(mlKem.getEncapsulationKey(),
					mlKem.getDecapsulationKey(), mlKem.getEkSeed(),
					mlKem.getEkVector(), pub, priv);
		} finally {
			Arrays.fill(priv, (byte) 0);
			mlKem.destroy();
		}
	}

	byte[] combine(MlKemKeyPair own, byte[] peerPublicKey, byte[] mlKemSecret,
			byte[] mlKemCiphertext, byte[] senderPublicKey,
			byte[] recipientPublicKey) throws GeneralSecurityException {
		byte[] ownPublic = own.getX25519PublicKey();
		byte[] ownPrivate = own.getX25519PrivateKey();
		if (ownPublic == null || ownPrivate == null) {
			throw new GeneralSecurityException();
		}
		if (!isAcceptablePublicKey(peerPublicKey)) {
			throw new GeneralSecurityException();
		}
		KeyPair ours = new KeyPair(new AgreementPublicKey(ownPublic),
				new AgreementPrivateKey(ownPrivate));
		return crypto.deriveSharedSecret(MODE3_FULL_X25519_MLKEM_LABEL,
				new AgreementPublicKey(peerPublicKey), ours, mlKemSecret,
				mlKemCiphertext, senderPublicKey, recipientPublicKey).getBytes();
	}

	static boolean isAcceptablePublicKey(byte[] key) {
		return Mode3FullX25519Keys.isAcceptablePublicKey(key);
	}
}
