package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.util.Map;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthKeysTest {

	private static Map<String, String> vector() throws Exception {
		return EthVectors.properties("bip44-vector.txt");
	}

	@Test
	public void abandonAboutDerivesThePublishedKeyAndAddress()
			throws Exception {
		Map<String, String> v = vector();
		assertEquals(EthKeys.PATH, v.get("path"));
		char[] mnemonic = v.get("mnemonic").toCharArray();
		byte[] key = EthKeys.privateKey(mnemonic);
		assertEquals(v.get("privateKey"), "0x" + toHex(key));
		assertEquals(v.get("address"),
				EthKeys.address(mnemonic).toChecksumString());
		assertEquals(v.get("address"),
				EthSigner.address(key).toChecksumString());
		assertArrayEquals(v.get("mnemonic").toCharArray(), mnemonic);
	}

	@Test
	public void whitespaceIsNormalisedLikeTheBitcoinWallet() throws Exception {
		Map<String, String> v = vector();
		String spaced = "  " + v.get("mnemonic").replace(" ", " \n\t ") + "\n";
		assertEquals(v.get("address"),
				EthKeys.address(spaced.toCharArray()).toChecksumString());
	}

	@Test
	public void invalidPhrasesAreRefused() {
		String[] bad = {
				"abandon abandon abandon abandon abandon abandon abandon "
						+ "abandon abandon abandon abandon abandon",
				"abandon abandon abandon",
				"abandon abandon abandon abandon abandon abandon abandon "
						+ "abandon abandon abandon abandon abuot",
				""
		};
		for (String s : bad) {
			try {
				EthKeys.privateKey(s.toCharArray());
				fail(s);
			} catch (IllegalArgumentException | GeneralSecurityException e) {
				assertTrue(e.getMessage() == null
						|| !e.getMessage().contains("abandon"));
			}
		}
	}

	@Test
	public void signChecksTheExpectedWalletAndRecoversTheSender()
			throws Exception {
		Map<String, String> v = vector();
		EthAddress own = EthAddress.parse(v.get("address"));
		EthTx tx = EthTx.mainnet(BigInteger.ZERO, BigInteger.ONE,
				BigInteger.valueOf(30_000_000_000L), BigInteger.valueOf(21000),
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"),
				BigInteger.ONE, new byte[0]);
		EthTx.Signed s = EthKeys.sign(v.get("mnemonic").toCharArray(), own, tx);
		assertEquals(own, s.recoverSender());
		assertEquals(own, EthTx.decodeSigned(s.encoded()).recoverSender());

		EthAddress other =
				EthAddress.parse("0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359");
		try {
			EthKeys.sign(v.get("mnemonic").toCharArray(), other, tx);
			fail();
		} catch (GeneralSecurityException expected) {
		}
	}

	@Test
	public void seedMatchesTheBip39Vector() throws Exception {
		byte[] seed = EthKeys.seed(vector().get("mnemonic").toCharArray());
		assertEquals("5eb00bbddcf069084889a8ab9155568165f5c453ccb85e70811aaed6"
				+ "f6da5fc19a5ac40b389cd370d086206dec8aa6c43daea6690f20ad3d8d4"
				+ "8b2d2ce9e38e4", toHex(seed));
	}
}
