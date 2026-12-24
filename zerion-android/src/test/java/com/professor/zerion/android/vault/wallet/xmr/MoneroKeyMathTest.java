package com.professor.zerion.android.vault.wallet.xmr;

import org.bouncycastle.crypto.digests.SHA512Digest;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MoneroKeyMathTest {

	private static final String REPOSITORY_ADDRESS =
			"42ey1afDFnn4886T7196doS9GPMzexD9gXpsZJDwVjeRVdFCSoHnv7KPbBeGpzJB"
					+ "zHRCAs9UxqeoyFQMYbqSWYTfJJQAWDm";

	private static byte[] bytes(long seed) {
		byte[] b = new byte[32];
		new Random(seed).nextBytes(b);
		return b;
	}

	private static byte[] scalar(long value) {
		return MoneroReference.littleEndian(BigInteger.valueOf(value));
	}

	@Test
	public void theCurveNumbersMatchTheirDefinitions() {
		assertEquals(MoneroReference.P, MoneroKeyMath.P);
		assertEquals(MoneroReference.L, MoneroKeyMath.L);
		assertEquals(MoneroReference.D, MoneroKeyMath.D);
		assertEquals(MoneroReference.BASE_X, MoneroKeyMath.BASE_X);
		assertEquals(MoneroReference.BASE_Y, MoneroKeyMath.BASE_Y);
		assertTrue(MoneroKeyMath.L.isProbablePrime(64));
		assertTrue(MoneroReference.onCurve(new BigInteger[] {
				MoneroKeyMath.BASE_X, MoneroKeyMath.BASE_Y}));
	}

	@Test
	public void oneTimesTheBasePointIsTheWellKnownEncoding() {
		assertEquals("58666666666666666666666666666666"
						+ "66666666666666666666666666666666",
				MoneroReference.hex(MoneroKeyMath.publicKey(scalar(1))));
	}

	@Test
	public void theGroupOrderTimesTheBasePointIsTheNeutralPoint() {
		byte[] neutral = new byte[32];
		neutral[0] = 1;
		assertArrayEquals(neutral, MoneroKeyMath.publicKey(
				MoneroReference.littleEndian(MoneroKeyMath.L)));
		assertArrayEquals(neutral, MoneroKeyMath.publicKey(new byte[32]));
	}

	@Test
	public void publicKeysMatchTheSecondImplementation() {
		for (long v : new long[] {1, 2, 3, 7, 255, 256, 65537}) {
			byte[] s = scalar(v);
			assertArrayEquals("scalar " + v, MoneroReference.publicKey(s),
					MoneroKeyMath.publicKey(s));
		}
		byte[] top = MoneroReference.littleEndian(
				MoneroKeyMath.L.subtract(BigInteger.ONE));
		assertArrayEquals(MoneroReference.publicKey(top),
				MoneroKeyMath.publicKey(top));
		for (long seed = 1; seed <= 40; seed++) {
			byte[] reduced = MoneroKeyMath.reduce(bytes(seed));
			BigInteger[] point = MoneroReference.multiplyBase(
					MoneroReference.number(reduced));
			assertTrue(MoneroReference.onCurve(point));
			assertArrayEquals("seed " + seed,
					MoneroReference.encodePoint(point),
					MoneroKeyMath.publicKey(reduced));
			byte[] raw = bytes(1000 + seed);
			assertArrayEquals("unreduced seed " + seed,
					MoneroReference.publicKey(raw),
					MoneroKeyMath.publicKey(raw));
		}
	}

	@Test
	public void publicKeysMatchTheSigningLibraryOnItsOwnScalars() {
		for (long seed = 1; seed <= 40; seed++) {
			byte[] secret = bytes(seed);
			byte[] expected = new byte[32];
			Ed25519.generatePublicKey(secret, 0, expected, 0);
			SHA512Digest sha = new SHA512Digest();
			sha.update(secret, 0, 32);
			byte[] hash = new byte[64];
			sha.doFinal(hash, 0);
			byte[] a = Arrays.copyOf(hash, 32);
			a[0] &= (byte) 0xF8;
			a[31] &= 0x7F;
			a[31] |= 0x40;
			assertArrayEquals("seed " + seed, expected,
					MoneroKeyMath.publicKey(a));
			assertArrayEquals("reduced, seed " + seed, expected,
					MoneroKeyMath.publicKey(MoneroKeyMath.reduce(a)));
		}
	}

	@Test
	public void reducingKeepsSmallNumbersAndWrapsAtTheGroupOrder() {
		assertArrayEquals(scalar(0), MoneroKeyMath.reduce(scalar(0)));
		assertArrayEquals(scalar(5), MoneroKeyMath.reduce(scalar(5)));
		assertArrayEquals(scalar(0), MoneroKeyMath.reduce(
				MoneroReference.littleEndian(MoneroKeyMath.L)));
		assertArrayEquals(scalar(1), MoneroKeyMath.reduce(
				MoneroReference.littleEndian(
						MoneroKeyMath.L.add(BigInteger.ONE))));
		byte[] ones = new byte[32];
		Arrays.fill(ones, (byte) 0xFF);
		assertArrayEquals(MoneroReference.littleEndian(
				BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE)
						.mod(MoneroReference.L)),
				MoneroKeyMath.reduce(ones));
		for (long seed = 1; seed <= 40; seed++) {
			byte[] raw = bytes(seed);
			byte[] before = raw.clone();
			byte[] reduced = MoneroKeyMath.reduce(raw);
			assertArrayEquals(before, raw);
			assertEquals(MoneroReference.number(raw).mod(MoneroReference.L),
					MoneroReference.number(reduced));
			assertTrue(MoneroReference.number(reduced)
					.compareTo(MoneroReference.L) < 0);
		}
	}

	@Test
	public void theViewKeyIsTheReducedHashOfTheSpendKey() {
		for (long seed = 1; seed <= 40; seed++) {
			byte[] spend = MoneroKeyMath.reduce(bytes(seed));
			byte[] view = MoneroKeyMath.viewKey(spend);
			assertArrayEquals(MoneroReference.viewKey(spend), view);
			assertTrue(MoneroReference.number(view)
					.compareTo(MoneroReference.L) < 0);
		}
	}

	@Test
	public void anAddressFromTheRepositoryIsRebuiltFromItsPublicKeys() {
		byte[] raw = MoneroReference.decodeBase58(REPOSITORY_ADDRESS);
		assertEquals(69, raw.length);
		assertEquals(0x12, raw[0]);
		byte[] spend = Arrays.copyOfRange(raw, 1, 33);
		byte[] view = Arrays.copyOfRange(raw, 33, 65);
		byte[] sum = MoneroReference.keccak(Arrays.copyOf(raw, 65));
		assertArrayEquals(Arrays.copyOf(sum, 4),
				Arrays.copyOfRange(raw, 65, 69));
		assertEquals(REPOSITORY_ADDRESS,
				new String(MoneroKeyMath.address(spend, view)));
		assertEquals(REPOSITORY_ADDRESS,
				MoneroReference.address(spend, view));
	}

	@Test
	public void addressesMatchTheSecondImplementation() {
		for (long seed = 1; seed <= 40; seed++) {
			byte[] spend = bytes(seed);
			byte[] view = bytes(500 + seed);
			String address = new String(MoneroKeyMath.address(spend, view));
			assertEquals(95, address.length());
			assertEquals('4', address.charAt(0));
			assertEquals(MoneroReference.address(spend, view), address);
			byte[] back = MoneroReference.decodeBase58(address);
			assertArrayEquals(spend, Arrays.copyOfRange(back, 1, 33));
			assertArrayEquals(view, Arrays.copyOfRange(back, 33, 65));
		}
	}

	@Test
	public void theBlockEncodingPadsShortBlocks() {
		assertEquals("11111111111", new String(
				MoneroKeyMath.base58(new byte[8])));
		assertEquals("1111111", new String(
				MoneroKeyMath.base58(new byte[5])));
		byte[] ones = new byte[8];
		Arrays.fill(ones, (byte) 0xFF);
		assertEquals("jpXCZedGfVQ", new String(MoneroKeyMath.base58(ones)));
		assertEquals(MoneroReference.base58(ones),
				new String(MoneroKeyMath.base58(ones)));
		for (int length = 1; length <= 20; length++) {
			byte[] data = Arrays.copyOf(bytes(length), length);
			assertEquals(MoneroReference.base58(data),
					new String(MoneroKeyMath.base58(data)));
		}
	}
}
