package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.bitcoinj.core.Base58;
import org.bitcoinj.core.SegwitAddress;
import org.bitcoinj.crypto.ChildNumber;
import org.bitcoinj.crypto.DeterministicKey;
import org.bitcoinj.crypto.HDKeyDerivation;
import org.bitcoinj.crypto.MnemonicCode;
import org.bitcoinj.script.Script;
import org.junit.Test;

import java.util.Random;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class BtcKeyExportTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String BIP84_ACCOUNT_KEY =
			"zprvAdG4iTXWBoARxkkzNpNh8r6Qag3irQB8PzEMkAFeTRXxHpbF9z4QgEvBRmf"
					+ "vqWvGp42t42nvgGpNgYSJA9iefm1yYNZKEm7z6qUWCroSQnE";
	private static final String BIP84_FIRST_ADDRESS =
			"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";

	private static String phrase(long seed) throws Exception {
		byte[] entropy = new byte[32];
		new Random(seed).nextBytes(entropy);
		return String.join(" ", MnemonicCode.INSTANCE.toMnemonic(entropy));
	}

	private static DeterministicKey libraryAccount(String mnemonic,
			int account) throws Exception {
		byte[] seed = Bip39Seed.fromMnemonic(mnemonic.toCharArray());
		DeterministicKey k = HDKeyDerivation.createMasterPrivateKey(seed);
		k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(84, true));
		k = HDKeyDerivation.deriveChildKey(k, new ChildNumber(0, true));
		return HDKeyDerivation.deriveChildKey(k,
				new ChildNumber(account, true));
	}

	private static String text(WalletKeys keys, WalletKeys.Kind kind) {
		for (WalletKeys.Value v : keys.values()) {
			if (v.kind == kind) return new String(v.text);
		}
		throw new AssertionError(kind.name());
	}

	private static void refused(String mnemonic, int account,
			String address) {
		char[] words = mnemonic.toCharArray();
		try {
			BtcKeyExport.reveal(words, account, address);
			fail(address);
		} catch (WalletKeys.UnavailableException expected) {
			assertArrayEquals(mnemonic.toCharArray(), words);
		}
	}

	@Test
	public void theBip84VectorPhraseShowsItsAccountKey() throws Exception {
		char[] words = MNEMONIC.toCharArray();
		WalletKeys keys = BtcKeyExport.reveal(words, 0, BIP84_FIRST_ADDRESS);
		assertArrayEquals(MNEMONIC.toCharArray(), words);
		assertEquals(WalletCoin.BTC, keys.coin);
		assertEquals(3, keys.values().size());
		assertEquals(BIP84_ACCOUNT_KEY,
				text(keys, WalletKeys.Kind.BTC_ACCOUNT_KEY));
		assertEquals("m/84'/0'/0'", text(keys, WalletKeys.Kind.BTC_PATH));
		assertEquals(BIP84_FIRST_ADDRESS,
				text(keys, WalletKeys.Kind.BTC_FIRST_ADDRESS));
		assertEquals(libraryAccount(MNEMONIC, 0).serializePrivB58(
				BtcKeys.PARAMS, Script.ScriptType.P2WPKH),
				text(keys, WalletKeys.Kind.BTC_ACCOUNT_KEY));
		keys.wipe();
		for (WalletKeys.Value v : keys.values()) {
			assertArrayEquals(new char[v.text.length], v.text);
		}
	}

	@Test
	public void theShownKeyMatchesTheLibraryFormAndTheWalletAddresses()
			throws Exception {
		for (long seed = 1; seed <= 12; seed++) {
			String mnemonic = phrase(seed);
			BtcKeys.Account wallet = BtcKeys.Account.fromMnemonic(
					mnemonic.toCharArray(), 0);
			WalletKeys keys = BtcKeyExport.reveal(mnemonic.toCharArray(), 0,
					wallet.address(0));
			String shown = text(keys, WalletKeys.Kind.BTC_ACCOUNT_KEY);
			assertTrue(shown, shown.startsWith("zprv"));
			assertEquals(111, shown.length());
			assertEquals(libraryAccount(mnemonic, 0).serializePrivB58(
					BtcKeys.PARAMS, Script.ScriptType.P2WPKH), shown);
			DeterministicKey read = DeterministicKey.deserializeB58(shown,
					BtcKeys.PARAMS);
			assertEquals(3, read.getDepth());
			assertEquals(new ChildNumber(0, true), read.getChildNumber());
			DeterministicKey receive = HDKeyDerivation.deriveChildKey(read,
					new ChildNumber(0, false));
			DeterministicKey change = HDKeyDerivation.deriveChildKey(read,
					new ChildNumber(1, false));
			for (int i = 0; i < 3; i++) {
				assertEquals(wallet.address(i), SegwitAddress.fromKey(
						BtcKeys.PARAMS, HDKeyDerivation.deriveChildKey(
								receive, new ChildNumber(i, false)))
						.toString());
				assertEquals(wallet.changeAddress(i), SegwitAddress.fromKey(
						BtcKeys.PARAMS, HDKeyDerivation.deriveChildKey(
								change, new ChildNumber(i, false)))
						.toString());
			}
			assertEquals(wallet.address(0),
					text(keys, WalletKeys.Kind.BTC_FIRST_ADDRESS));
		}
	}

	@Test
	public void nothingIsShownWhenTheFirstAddressIsNotTheWallets()
			throws Exception {
		String other = BtcKeys.Account.fromMnemonic(
				phrase(99).toCharArray(), 0).address(0);
		refused(MNEMONIC, 0, other);
		refused(MNEMONIC, 0, "");
		refused(MNEMONIC, 0, BIP84_FIRST_ADDRESS.substring(1));
		refused(MNEMONIC, 1, BIP84_FIRST_ADDRESS);
		refused(MNEMONIC, -1, BIP84_FIRST_ADDRESS);
		String second = BtcKeys.Account.fromMnemonic(
				MNEMONIC.toCharArray(), 0).address(1);
		refused(MNEMONIC, 0, second);
	}

	@Test
	public void anotherAccountShowsItsOwnPathAndKey() throws Exception {
		String first = BtcKeys.Account.fromMnemonic(
				MNEMONIC.toCharArray(), 1).address(0);
		WalletKeys keys = BtcKeyExport.reveal(MNEMONIC.toCharArray(), 1,
				first);
		assertEquals("m/84'/0'/1'", text(keys, WalletKeys.Kind.BTC_PATH));
		assertEquals(libraryAccount(MNEMONIC, 1).serializePrivB58(
				BtcKeys.PARAMS, Script.ScriptType.P2WPKH),
				text(keys, WalletKeys.Kind.BTC_ACCOUNT_KEY));
	}

	@Test
	public void theCheckReadsTheShownTextBack() throws Exception {
		DeterministicKey account = libraryAccount(MNEMONIC, 0);
		char[] shown = account.serializePrivB58(BtcKeys.PARAMS,
				Script.ScriptType.P2WPKH).toCharArray();
		assertEquals(BIP84_FIRST_ADDRESS,
				BtcKeyExport.firstReceiveAddress(shown, 0));
		assertNull(BtcKeyExport.firstReceiveAddress(shown, 1));
		char[] changed = shown.clone();
		changed[40] = changed[40] == 'a' ? 'b' : 'a';
		assertNull(BtcKeyExport.firstReceiveAddress(changed, 0));
		assertNull(BtcKeyExport.firstReceiveAddress(account
				.serializePrivB58(BtcKeys.PARAMS).toCharArray(), 0));
		assertNull(BtcKeyExport.firstReceiveAddress(account
				.serializePubB58(BtcKeys.PARAMS, Script.ScriptType.P2WPKH)
				.toCharArray(), 0));
		DeterministicKey master = HDKeyDerivation.createMasterPrivateKey(
				Bip39Seed.fromMnemonic(MNEMONIC.toCharArray()));
		assertNull(BtcKeyExport.firstReceiveAddress(master.serializePrivB58(
				BtcKeys.PARAMS, Script.ScriptType.P2WPKH).toCharArray(), 0));
		assertNull(BtcKeyExport.firstReceiveAddress(new char[0], 0));
		assertNull(BtcKeyExport.firstReceiveAddress(
				"0OIl".toCharArray(), 0));
	}

	@Test
	public void theTextCodingMatchesTheLibrary() {
		Random r = new Random(5);
		for (int length = 1; length <= 90; length++) {
			byte[] data = new byte[length];
			r.nextBytes(data);
			if (length % 3 == 0) data[0] = 0;
			if (length % 6 == 0) data[1] = 0;
			char[] text = BtcKeyExport.encode(data);
			assertEquals(Base58.encode(data), new String(text));
			assertArrayEquals(data, BtcKeyExport.decode(text));
			assertArrayEquals(data, Base58.decode(new String(text)));
			char[] checked = BtcKeyExport.encodeChecked(data);
			assertArrayEquals(data, Base58.decodeChecked(
					new String(checked)));
			assertArrayEquals(data, BtcKeyExport.decodeChecked(checked));
			char[] broken = checked.clone();
			broken[broken.length - 1] =
					broken[broken.length - 1] == '2' ? '3' : '2';
			assertNull(BtcKeyExport.decodeChecked(broken));
		}
		assertArrayEquals(new byte[] {0, 0, 0},
				BtcKeyExport.decode("111".toCharArray()));
		assertEquals("111", new String(BtcKeyExport.encode(new byte[3])));
		assertNull(BtcKeyExport.decode("0".toCharArray()));
		assertEquals(0x04b2430c, BtcKeyExport.VERSION_P2WPKH_PRIVATE);
		assertEquals(BtcKeys.PARAMS.getBip32HeaderP2WPKHpriv(),
				BtcKeyExport.VERSION_P2WPKH_PRIVATE);
	}
}
