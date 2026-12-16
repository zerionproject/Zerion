package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.Bip39Seed;

import org.bitcoinj.crypto.ChildNumber;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.crypto.HDKeyDerivation;
import org.briarproject.nullsafety.NotNullByDefault;

import java.security.GeneralSecurityException;
import java.util.Arrays;

@NotNullByDefault
public final class EthKeys {

	public static final String PATH = "m/44'/60'/0'/0/0";

	private static final int PURPOSE = 44;
	private static final int COIN_TYPE = 60;

	private EthKeys() {
	}

	public static byte[] privateKey(char[] mnemonic)
			throws GeneralSecurityException {
		Bip39Seed.check(mnemonic);
		byte[] seed = seed(mnemonic);
		try {
			DeterministicKey k = HDKeyDerivation.createMasterPrivateKey(seed);
			k = HDKeyDerivation.deriveChildKey(k,
					new ChildNumber(PURPOSE, true));
			k = HDKeyDerivation.deriveChildKey(k,
					new ChildNumber(COIN_TYPE, true));
			k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, true));
			k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, false));
			k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, false));
			byte[] out = k.getPrivKeyBytes();
			if (out.length != EthSigner.PRIVATE_KEY_LENGTH) {
				Arrays.fill(out, (byte) 0);
				throw new GeneralSecurityException("key length");
			}
			return out;
		} finally {
			Arrays.fill(seed, (byte) 0);
		}
	}

	public static EthAddress address(char[] mnemonic)
			throws GeneralSecurityException {
		byte[] key = privateKey(mnemonic);
		try {
			return EthSigner.address(key);
		} finally {
			Arrays.fill(key, (byte) 0);
		}
	}

	public static EthTx.Signed sign(char[] mnemonic, EthAddress expected,
			EthTx tx) throws GeneralSecurityException {
		byte[] key = privateKey(mnemonic);
		try {
			if (!EthSigner.address(key).equals(expected)) {
				throw new GeneralSecurityException("wrong wallet");
			}
			EthTx.Signed signed = tx.sign(key);
			EthAddress sender = signed.recoverSender();
			if (sender == null || !sender.equals(expected)) {
				throw new GeneralSecurityException("recovery");
			}
			return signed;
		} finally {
			Arrays.fill(key, (byte) 0);
		}
	}

	static byte[] seed(char[] mnemonic) throws GeneralSecurityException {
		return Bip39Seed.fromMnemonic(mnemonic);
	}
}
