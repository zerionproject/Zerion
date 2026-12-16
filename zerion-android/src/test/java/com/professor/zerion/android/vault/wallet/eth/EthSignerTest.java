package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthSignerTest {

	@Test
	public void eip155VectorSignsAndRecovers() throws Exception {
		Map<String, String> v = EthVectors.properties("eip155-vector.txt");
		byte[] signingData = Rlp.encodeList(
				Rlp.encodeUint(new BigInteger(v.get("nonce"))),
				Rlp.encodeUint(new BigInteger(v.get("gasprice"))),
				Rlp.encodeUint(new BigInteger(v.get("startgas"))),
				Rlp.encodeBytes(hex(v.get("to"))),
				Rlp.encodeUint(new BigInteger(v.get("value"))),
				Rlp.encodeBytes(hex(v.get("data"))),
				Rlp.encodeUint(1), Rlp.encodeUint(0), Rlp.encodeUint(0));
		assertEquals(v.get("signingData"), "0x" + toHex(signingData));
		byte[] hash = Keccak.hash(signingData);
		assertEquals(v.get("signingHash"), "0x" + toHex(hash));

		byte[] key = hex(v.get("privateKey"));
		EthSigner.Signature sig = EthSigner.sign(hash, key);
		assertEquals(new BigInteger(v.get("r")), sig.r());
		assertEquals(new BigInteger(v.get("s")), sig.s());
		assertEquals(Integer.parseInt(v.get("v")), 35 + 2 + sig.yParity());
		assertTrue(sig.isLowS());

		byte[] signed = Rlp.encodeList(
				Rlp.encodeUint(new BigInteger(v.get("nonce"))),
				Rlp.encodeUint(new BigInteger(v.get("gasprice"))),
				Rlp.encodeUint(new BigInteger(v.get("startgas"))),
				Rlp.encodeBytes(hex(v.get("to"))),
				Rlp.encodeUint(new BigInteger(v.get("value"))),
				Rlp.encodeBytes(hex(v.get("data"))),
				Rlp.encodeUint(35 + 2 + sig.yParity()),
				Rlp.encodeUint(sig.r()), Rlp.encodeUint(sig.s()));
		assertEquals(v.get("signedTx"), "0x" + toHex(signed));

		EthAddress signer = EthSigner.address(key);
		assertEquals(signer, EthSigner.recoverAddress(hash, sig));
		assertArrayEquals(EthSigner.publicKey(key),
				EthSigner.recoverPublicKey(hash, sig));
		EthSigner.Signature wrongParity =
				new EthSigner.Signature(1 - sig.yParity(), sig.r(), sig.s());
		assertNotEquals(signer, EthSigner.recoverAddress(hash, wrongParity));
	}

	@Test
	public void signaturesAreDeterministicLowSAndRecoverable() {
		byte[] key = hex(
				"1ab42cc412b618bdea3a599e3c9bae199ebf030895b039e9db1e30dafb12b727");
		EthAddress own = EthSigner.address(key);
		boolean sawParity0 = false;
		boolean sawParity1 = false;
		for (int i = 0; i < 64; i++) {
			byte[] hash = Keccak.hash(("message " + i)
					.getBytes(StandardCharsets.US_ASCII));
			EthSigner.Signature a = EthSigner.sign(hash, key);
			EthSigner.Signature b = EthSigner.sign(hash, key);
			assertEquals(a, b);
			assertTrue(a.isLowS());
			assertTrue(a.s().compareTo(EthSigner.HALF_N) <= 0);
			assertEquals(own, EthSigner.recoverAddress(hash, a));
			if (a.yParity() == 0) sawParity0 = true;
			else sawParity1 = true;
		}
		assertTrue(sawParity0 && sawParity1);
	}

	@Test
	public void signDoesNotChangeTheCallersKey() {
		byte[] key = hex(
				"4646464646464646464646464646464646464646464646464646464646464646");
		byte[] copy = key.clone();
		EthSigner.sign(new byte[32], key);
		assertArrayEquals(copy, key);
	}

	@Test
	public void invalidKeysAreRefused() {
		byte[][] bad = {
				new byte[32], new byte[31], new byte[33],
				EthSigner.toFixed(EthSigner.N),
				hex("ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff")
		};
		for (byte[] k : bad) {
			try {
				EthSigner.sign(new byte[32], k);
				fail(toHex(k));
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	@Test(expected = IllegalArgumentException.class)
	public void shortHashIsRefused() {
		EthSigner.sign(new byte[31], hex(
				"4646464646464646464646464646464646464646464646464646464646464646"));
	}

	@Test
	public void outOfRangeSignaturesAreRefused() {
		try {
			new EthSigner.Signature(0, BigInteger.ZERO, BigInteger.ONE);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new EthSigner.Signature(0, BigInteger.ONE, EthSigner.N);
			fail();
		} catch (IllegalArgumentException expected) {
		}
		try {
			new EthSigner.Signature(2, BigInteger.ONE, BigInteger.ONE);
			fail();
		} catch (IllegalArgumentException expected) {
		}
	}

	@Test
	public void highSDoesNotRecoverInTransactions() {
		byte[] key = hex(
				"4646464646464646464646464646464646464646464646464646464646464646");
		byte[] hash = Keccak.hash(new byte[] {1});
		EthSigner.Signature low = EthSigner.sign(hash, key);
		EthSigner.Signature high = new EthSigner.Signature(
				1 - low.yParity(), low.r(), EthSigner.N.subtract(low.s()));
		assertEquals(EthSigner.address(key),
				EthSigner.recoverAddress(hash, high));
		assertTrue(!high.isLowS());
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, BigInteger.ONE,
				BigInteger.ONE, BigInteger.valueOf(21000),
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"),
				BigInteger.ONE, new byte[0]);
		EthSigner.Signature s = EthSigner.sign(tx.signingHash(), key);
		EthSigner.Signature flipped = new EthSigner.Signature(
				1 - s.yParity(), s.r(), EthSigner.N.subtract(s.s()));
		assertNull(tx.withSignature(flipped).recoverSender());
	}
}
