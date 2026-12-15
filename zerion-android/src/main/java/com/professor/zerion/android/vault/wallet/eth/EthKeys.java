package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.Bip39Seed;

import org.bitcoinj.crypto.ChildNumber;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.crypto.HDKeyDerivation;
import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@NotNullByDefault
public final class EthKeys {

	public static final String PATH = "m/44'/60'/0'/0/0";

	private static final int PURPOSE = 44;
	private static final int COIN_TYPE = 60;
	private static final int ROUNDS = 2048;
	private static final int SEED_BYTES = 64;
	private static final byte[] SALT =
			"mnemonic".getBytes(StandardCharsets.US_ASCII);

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
		byte[] password = normalizedBytes(mnemonic);
		try {
			return pbkdf2HmacSha512(password);
		} finally {
			Arrays.fill(password, (byte) 0);
		}
	}

	private static byte[] normalizedBytes(char[] words) {
		byte[] buf = new byte[words.length];
		int n = 0;
		boolean pendingSpace = false;
		for (char c : words) {
			if (c == ' ' || c == '\n' || c == '\r' || c == '\t') {
				if (n > 0) pendingSpace = true;
				continue;
			}
			if (c < 0x21 || c > 0x7e) {
				Arrays.fill(buf, (byte) 0);
				throw new IllegalArgumentException("mnemonic is not ASCII");
			}
			if (pendingSpace) {
				buf[n++] = ' ';
				pendingSpace = false;
			}
			buf[n++] = (byte) c;
		}
		byte[] out = Arrays.copyOf(buf, n);
		Arrays.fill(buf, (byte) 0);
		return out;
	}

	private static byte[] pbkdf2HmacSha512(byte[] password)
			throws GeneralSecurityException {
		Mac mac = Mac.getInstance("HmacSHA512");
		mac.init(new SecretKeySpec(password, "HmacSHA512"));
		int hLen = mac.getMacLength();
		byte[] u = new byte[hLen];
		byte[] t = new byte[hLen];
		try {
			mac.update(SALT);
			mac.update(new byte[] {0, 0, 0, 1});
			mac.doFinal(u, 0);
			System.arraycopy(u, 0, t, 0, hLen);
			for (int i = 1; i < ROUNDS; i++) {
				mac.update(u);
				mac.doFinal(u, 0);
				for (int j = 0; j < hLen; j++) t[j] ^= u[j];
			}
			if (hLen != SEED_BYTES) {
				throw new GeneralSecurityException("seed length");
			}
			return t.clone();
		} finally {
			Arrays.fill(u, (byte) 0);
			Arrays.fill(t, (byte) 0);
		}
	}
}
