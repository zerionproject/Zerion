package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.asn1.x9.X9ECParameters;
import org.bouncycastle.crypto.digests.SHA256Digest;
import org.bouncycastle.crypto.ec.CustomNamedCurves;
import org.bouncycastle.crypto.params.ECDomainParameters;
import org.bouncycastle.crypto.params.ECPrivateKeyParameters;
import org.bouncycastle.crypto.params.ECPublicKeyParameters;
import org.bouncycastle.crypto.signers.ECDSASigner;
import org.bouncycastle.crypto.signers.HMacDSAKCalculator;
import org.bouncycastle.math.ec.ECAlgorithms;
import org.bouncycastle.math.ec.ECPoint;
import org.bouncycastle.math.ec.FixedPointCombMultiplier;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSigner {

	public static final int PRIVATE_KEY_LENGTH = 32;
	public static final int PUBLIC_KEY_LENGTH = 65;

	private static final X9ECParameters CURVE =
			CustomNamedCurves.getByName("secp256k1");
	static final ECDomainParameters DOMAIN = new ECDomainParameters(
			CURVE.getCurve(), CURVE.getG(), CURVE.getN(), CURVE.getH());
	public static final BigInteger N = CURVE.getN();
	public static final BigInteger HALF_N = N.shiftRight(1);
	private static final BigInteger P = CURVE.getCurve().getField()
			.getCharacteristic();

	private EthSigner() {
	}

	public static final class Signature {

		private final int yParity;
		private final BigInteger r;
		private final BigInteger s;

		public Signature(int yParity, BigInteger r, BigInteger s) {
			if (yParity != 0 && yParity != 1) {
				throw new IllegalArgumentException("y parity");
			}
			if (!inRange(r) || !inRange(s)) {
				throw new IllegalArgumentException("signature range");
			}
			this.yParity = yParity;
			this.r = r;
			this.s = s;
		}

		public int yParity() {
			return yParity;
		}

		public BigInteger r() {
			return r;
		}

		public BigInteger s() {
			return s;
		}

		public boolean isLowS() {
			return s.compareTo(HALF_N) <= 0;
		}

		@Override
		public boolean equals(@Nullable Object o) {
			if (!(o instanceof Signature)) return false;
			Signature x = (Signature) o;
			return yParity == x.yParity && r.equals(x.r) && s.equals(x.s);
		}

		@Override
		public int hashCode() {
			return (r.hashCode() * 31 + s.hashCode()) * 2 + yParity;
		}
	}

	public static Signature sign(byte[] hash, byte[] privateKey) {
		if (hash.length != Keccak.HASH_LENGTH) {
			throw new IllegalArgumentException("hash length");
		}
		if (privateKey.length != PRIVATE_KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		BigInteger d = new BigInteger(1, privateKey);
		if (!inRange(d)) throw new IllegalArgumentException("key range");
		byte[] own = publicKeyOf(d);
		try {
			ECDSASigner signer =
					new ECDSASigner(new HMacDSAKCalculator(new SHA256Digest()));
			signer.init(true, new ECPrivateKeyParameters(d, DOMAIN));
			BigInteger[] rs = signer.generateSignature(hash);
			BigInteger r = rs[0];
			BigInteger s = rs[1];
			if (s.compareTo(HALF_N) > 0) s = N.subtract(s);
			if (!inRange(r) || !inRange(s)) {
				throw new IllegalStateException("signature range");
			}
			int found = -1;
			for (int recId = 0; recId < 2; recId++) {
				byte[] q = recover(hash, recId, r, s);
				if (q != null && Arrays.equals(q, own)) {
					found = recId;
					break;
				}
			}
			if (found < 0) throw new IllegalStateException("recovery");
			ECDSASigner verifier = new ECDSASigner();
			verifier.init(false, new ECPublicKeyParameters(
					DOMAIN.getCurve().decodePoint(own), DOMAIN));
			if (!verifier.verifySignature(hash, r, s)) {
				throw new IllegalStateException("verify");
			}
			return new Signature(found, r, s);
		} finally {
			Arrays.fill(own, (byte) 0);
		}
	}

	public static byte[] publicKey(byte[] privateKey) {
		if (privateKey.length != PRIVATE_KEY_LENGTH) {
			throw new IllegalArgumentException("key length");
		}
		BigInteger d = new BigInteger(1, privateKey);
		if (!inRange(d)) throw new IllegalArgumentException("key range");
		return publicKeyOf(d);
	}

	public static EthAddress address(byte[] privateKey) {
		return EthAddress.fromPublicKey(publicKey(privateKey));
	}

	@Nullable
	public static byte[] recoverPublicKey(byte[] hash, Signature signature) {
		return recover(hash, signature.yParity(), signature.r(),
				signature.s());
	}

	@Nullable
	public static EthAddress recoverAddress(byte[] hash, Signature signature) {
		byte[] q = recoverPublicKey(hash, signature);
		return q == null ? null : EthAddress.fromPublicKey(q);
	}

	@Nullable
	static byte[] recover(byte[] hash, int recId, BigInteger r, BigInteger s) {
		if (hash.length != Keccak.HASH_LENGTH) return null;
		if (recId != 0 && recId != 1) return null;
		if (!inRange(r) || !inRange(s)) return null;
		if (r.compareTo(P) >= 0) return null;
		ECPoint rPoint;
		try {
			byte[] enc = new byte[33];
			enc[0] = (byte) (recId == 0 ? 0x02 : 0x03);
			byte[] x = toFixed(r);
			System.arraycopy(x, 0, enc, 1, 32);
			rPoint = DOMAIN.getCurve().decodePoint(enc);
		} catch (IllegalArgumentException e) {
			return null;
		}
		if (!rPoint.isValid()) return null;
		BigInteger e = new BigInteger(1, hash);
		BigInteger rInv = r.modInverse(N);
		BigInteger u1 = N.subtract(e.mod(N)).multiply(rInv).mod(N);
		BigInteger u2 = s.multiply(rInv).mod(N);
		ECPoint q = ECAlgorithms.sumOfTwoMultiplies(DOMAIN.getG(), u1,
				rPoint, u2).normalize();
		if (q.isInfinity()) return null;
		return q.getEncoded(false);
	}

	private static byte[] publicKeyOf(BigInteger d) {
		ECPoint q = new FixedPointCombMultiplier()
				.multiply(DOMAIN.getG(), d).normalize();
		return q.getEncoded(false);
	}

	static boolean inRange(BigInteger v) {
		return v.signum() > 0 && v.compareTo(N) < 0;
	}

	static byte[] toFixed(BigInteger v) {
		byte[] raw = Rlp.uintBytes(v);
		if (raw.length > 32) throw new IllegalArgumentException("too large");
		byte[] out = new byte[32];
		System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
		return out;
	}
}
