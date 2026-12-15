package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.crypto.digests.KeccakDigest;
import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
public final class Keccak {

	public static final int HASH_LENGTH = 32;

	private Keccak() {
	}

	public static byte[] hash(byte[] data) {
		return hash(data, 0, data.length);
	}

	public static byte[] hash(byte[] data, int offset, int length) {
		if (offset < 0 || length < 0 || offset > data.length - length) {
			throw new IllegalArgumentException("range");
		}
		KeccakDigest digest = new KeccakDigest(256);
		digest.update(data, offset, length);
		byte[] out = new byte[HASH_LENGTH];
		digest.doFinal(out, 0);
		return out;
	}

	public static byte[] hashConcat(byte[]... parts) {
		KeccakDigest digest = new KeccakDigest(256);
		for (byte[] part : parts) digest.update(part, 0, part.length);
		byte[] out = new byte[HASH_LENGTH];
		digest.doFinal(out, 0);
		return out;
	}
}
