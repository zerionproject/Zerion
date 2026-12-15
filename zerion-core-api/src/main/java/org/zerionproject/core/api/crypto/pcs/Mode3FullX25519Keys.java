package org.zerionproject.core.api.crypto.pcs;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;

import javax.annotation.concurrent.Immutable;

import static org.zerionproject.core.api.crypto.pcs.PcsConstants.DH_PUBLIC_KEY_SIZE;

@Immutable
@NotNullByDefault
public final class Mode3FullX25519Keys {

	private static final byte[][] LOW_ORDER = {
			hex("0000000000000000000000000000000000000000000000000000000000000000"),
			hex("0100000000000000000000000000000000000000000000000000000000000000"),
			hex("e0eb7a7c3b41b8ae1656e3faf19fc46ada098deb9c32b1fd866205165f49b800"),
			hex("5f9c95bca3508c24b1d0b1559c83ef5b04445cc4581c8e86d8224eddd09f1157"),
			hex("ecffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"),
			hex("edffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f"),
			hex("eeffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff7f")
	};

	private Mode3FullX25519Keys() {
	}

	public static boolean isAcceptablePublicKey(byte[] key) {
		if (key.length != DH_PUBLIC_KEY_SIZE) return false;
		if ((key[DH_PUBLIC_KEY_SIZE - 1] & 0x80) != 0) return false;
		if (!isCanonical(key)) return false;
		for (byte[] bad : LOW_ORDER) {
			if (Arrays.equals(bad, key)) return false;
		}
		return true;
	}

	private static boolean isCanonical(byte[] key) {
		if (key[DH_PUBLIC_KEY_SIZE - 1] != 0x7f) return true;
		for (int i = DH_PUBLIC_KEY_SIZE - 2; i >= 1; i--) {
			if (key[i] != (byte) 0xff) return true;
		}
		return (key[0] & 0xff) < 0xed;
	}

	private static byte[] hex(String s) {
		byte[] out = new byte[s.length() / 2];
		for (int i = 0; i < out.length; i++) {
			out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
		}
		return out;
	}
}
