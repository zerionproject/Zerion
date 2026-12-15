package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthAddressTest {

	private static List<String> vectors() throws Exception {
		List<String> out = new ArrayList<>();
		for (String line : EthVectors.text("eip55-vectors.txt").split("\n")) {
			if (!line.isEmpty()) out.add(line);
		}
		return out;
	}

	@Test
	public void theEightEip55VectorsAreChecksummed() throws Exception {
		List<String> v = vectors();
		assertEquals(8, v.size());
		for (String a : v) {
			assertEquals(a, EthAddress.Form.CHECKSUMMED, EthAddress.form(a));
			assertEquals(a, EthAddress.parse(a).toChecksumString());
			String lower = "0x" + a.substring(2).toLowerCase(Locale.ROOT);
			String upper = "0x" + a.substring(2).toUpperCase(Locale.ROOT);
			assertEquals(a, EthAddress.parse(lower).toChecksumString());
			assertEquals(a, EthAddress.parse(upper).toChecksumString());
			assertEquals(lower, EthAddress.parse(a).toLowerHex());
			assertEquals(EthAddress.parse(a), EthAddress.parse(lower));
		}
	}

	@Test
	public void singleCaseFormsHaveNoChecksumUnlessTheyMatch() throws Exception {
		List<String> v = vectors();
		assertEquals(EthAddress.Form.NO_CHECKSUM, EthAddress.form(
				"0x" + v.get(4).substring(2).toLowerCase(Locale.ROOT)));
		assertEquals(EthAddress.Form.NO_CHECKSUM, EthAddress.form(
				"0x" + v.get(4).substring(2).toUpperCase(Locale.ROOT)));
		assertEquals(EthAddress.Form.NO_CHECKSUM, EthAddress.form(
				"0x" + v.get(0).substring(2).toLowerCase(Locale.ROOT)));
		assertEquals(EthAddress.Form.NO_CHECKSUM, EthAddress.form(
				"0x" + v.get(2).substring(2).toUpperCase(Locale.ROOT)));
	}

	@Test
	public void mixedCaseWithAWrongChecksumIsRefused() throws Exception {
		for (String a : vectors().subList(4, 8)) {
			for (int i = 2; i < a.length(); i++) {
				char c = a.charAt(i);
				if (!Character.isLetter(c)) continue;
				char flipped = Character.isUpperCase(c)
						? Character.toLowerCase(c) : Character.toUpperCase(c);
				String bad = a.substring(0, i) + flipped + a.substring(i + 1);
				if (EthAddress.form(bad) == EthAddress.Form.NO_CHECKSUM) continue;
				assertEquals(bad, EthAddress.Form.BAD_CHECKSUM,
						EthAddress.form(bad));
				assertNull(bad, EthAddress.tryParse(bad));
				try {
					EthAddress.parse(bad);
					fail(bad);
				} catch (IllegalArgumentException expected) {
				}
			}
		}
	}

	@Test
	public void malformedInputIsRefused() {
		String good = "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
		String[] bad = {
				"", "0x", "5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				"0X5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				good + "0", good.substring(0, 41), " " + good, good + " ",
				good + "\n", "0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAeg",
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeA١d",
				"0x000000000000000000000000" + "5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				"-0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				"vitalik.eth"
		};
		for (String s : bad) {
			assertEquals(s, EthAddress.Form.MALFORMED, EthAddress.form(s));
			assertNull(s, EthAddress.tryParse(s));
		}
	}

	@Test
	public void zeroAddressParsesAndIsMarked() {
		EthAddress z = EthAddress.parse(
				"0x0000000000000000000000000000000000000000");
		assertTrue(z.isZero());
		assertFalse(EthAddress.parse(
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed").isZero());
	}

	@Test
	public void addressFromPublicKey() {
		byte[] pub = EthSigner.publicKey(hex(
				"4646464646464646464646464646464646464646464646464646464646464646"));
		assertEquals(65, pub.length);
		EthAddress a = EthAddress.fromPublicKey(pub);
		assertEquals("0x9d8A62f656a8d1615C1294fd71e9CFb3E4855A4F",
				a.toChecksumString());
		byte[] raw = new byte[64];
		System.arraycopy(pub, 1, raw, 0, 64);
		assertEquals(a, EthAddress.fromPublicKey(raw));
	}

	@Test(expected = IllegalArgumentException.class)
	public void compressedPublicKeyIsRefused() {
		EthAddress.fromPublicKey(new byte[33]);
	}

	@Test(expected = IllegalArgumentException.class)
	public void wrongLengthBytesAreRefused() {
		EthAddress.fromBytes(new byte[32]);
	}

	@Test
	public void bytesAreCopied() {
		EthAddress a = EthAddress.parse(
				"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
		byte[] b = a.bytes();
		b[0] = 0;
		assertEquals("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed",
				a.toChecksumString());
	}
}
