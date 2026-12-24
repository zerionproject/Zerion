package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthKeyExportTest {

	private static final String OTHER =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";

	private static Map<String, String> vector() throws Exception {
		return EthVectors.properties("bip44-vector.txt");
	}

	private static String text(WalletKeys keys, WalletKeys.Kind kind) {
		for (WalletKeys.Value v : keys.values()) {
			if (v.kind == kind) return new String(v.text);
		}
		throw new AssertionError(kind.name());
	}

	@Test
	public void theVectorPhraseShowsItsPublishedKeyAndAddress()
			throws Exception {
		Map<String, String> v = vector();
		char[] mnemonic = v.get("mnemonic").toCharArray();
		WalletKeys keys = EthKeyExport.reveal(mnemonic,
				EthAddress.parse(v.get("address")));
		assertEquals(WalletCoin.ETH, keys.coin);
		assertEquals(2, keys.values().size());
		assertEquals(v.get("privateKey"),
				text(keys, WalletKeys.Kind.ETH_PRIVATE_KEY));
		assertTrue(text(keys, WalletKeys.Kind.ETH_PRIVATE_KEY)
				.matches("0x[0-9a-f]{64}"));
		assertEquals(v.get("address"),
				text(keys, WalletKeys.Kind.ETH_ADDRESS));
		assertArrayEquals(v.get("mnemonic").toCharArray(), mnemonic);
		keys.wipe();
		assertTrue(keys.wiped());
		for (WalletKeys.Value value : keys.values()) {
			assertArrayEquals(new char[value.text.length], value.text);
		}
	}

	@Test
	public void nothingIsShownWhenTheKeyBelongsToAnotherAddress()
			throws Exception {
		Map<String, String> v = vector();
		char[] mnemonic = v.get("mnemonic").toCharArray();
		try {
			EthKeyExport.reveal(mnemonic, EthAddress.parse(OTHER));
			fail();
		} catch (WalletKeys.UnavailableException expected) {
			assertArrayEquals(v.get("mnemonic").toCharArray(), mnemonic);
		}
	}

	@Test
	public void aPhraseThatIsNotValidShowsNothing() throws Exception {
		Map<String, String> v = vector();
		String[] bad = {
				"abandon abandon abandon",
				v.get("mnemonic").replace("about", "abuot"),
				v.get("mnemonic").replace("about", "abandon"),
				""
		};
		for (String s : bad) {
			try {
				EthKeyExport.reveal(s.toCharArray(),
						EthAddress.parse(v.get("address")));
				fail(s);
			} catch (WalletKeys.UnavailableException expected) {
				assertNull(expected.getCause());
			}
		}
	}

	@Test
	public void theCheckReadsTheShownTextBack() throws Exception {
		Map<String, String> v = vector();
		EthAddress own = EthAddress.parse(v.get("address"));
		byte[] key = EthKeys.privateKey(v.get("mnemonic").toCharArray());
		char[] shown = EthKeyExport.text(key);
		assertEquals(66, shown.length);
		assertArrayEquals(key, EthKeyExport.parse(shown));
		assertTrue(EthKeyExport.belongsTo(shown, own));
		assertFalse(EthKeyExport.belongsTo(shown, EthAddress.parse(OTHER)));
		char[] changed = shown.clone();
		changed[10] = changed[10] == '0' ? '1' : '0';
		assertFalse(EthKeyExport.belongsTo(changed, own));
		char[] upper = shown.clone();
		upper[1] = 'X';
		assertNull(EthKeyExport.parse(upper));
		assertFalse(EthKeyExport.belongsTo(upper, own));
		assertNull(EthKeyExport.parse(new char[65]));
		char[] zero = EthKeyExport.text(new byte[32]);
		assertFalse(EthKeyExport.belongsTo(zero, own));
	}
}
