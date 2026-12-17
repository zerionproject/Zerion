package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;

import org.bitcoinj.core.LegacyAddress;
import org.bitcoinj.core.SegwitAddress;
import org.junit.Test;

import java.util.Locale;

import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.BECH32;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.BECH32M;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.BITCOIN_ALPHABET;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.RIPPLE_ALPHABET;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.account;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.base58;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.base58Check;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.bech32;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.bytes;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.cashAddr;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.evmLower;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.hex;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.join;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.solana;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.toFive;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.versioned;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.witness;
import static com.professor.zerion.android.vault.wallet.swap.SwapAddressKit.xrp;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SwapAddressTest {

	private static final byte[] H = bytes(20, 0x11);
	private static final byte[] H32 = bytes(32, 0x21);
	private static final byte[] REPO_HASH =
			hex("751e76e8199196d454941c45d1b3a323f1433bd6");
	private static final String REPO_SEGWIT =
			"bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4";

	private static String ok(SwapChain chain, String text) throws Exception {
		return SwapAddress.check(chain, text).memo;
	}

	private static void refused(SwapChain chain, String text) {
		try {
			SwapAddress.check(chain, text);
			fail(chain + " accepted " + text);
		} catch (SwapException e) {
			assertEquals(SwapException.Reason.DESTINATION_INVALID, e.reason());
		}
	}

	private static void everySingleCharacterChangeIsRefused(SwapChain chain,
			String address, String alphabet, int from) {
		for (int i = from; i < address.length(); i++) {
			char was = address.charAt(i);
			for (int k = 0; k < alphabet.length(); k++) {
				char c = alphabet.charAt(k);
				if (c == was) continue;
				String changed = address.substring(0, i) + c
						+ address.substring(i + 1);
				refused(chain, changed);
			}
		}
	}

	private static String swapCase(String s, int from) {
		int index = from;
		while (!Character.isLetter(s.charAt(index))) index++;
		char c = s.charAt(index);
		char flipped = Character.isUpperCase(c) ? Character.toLowerCase(c)
				: Character.toUpperCase(c);
		String out = s.substring(0, index) + flipped + s.substring(index + 1);
		assertFalse(out.equals(s));
		return out;
	}

	@Test
	public void theTestEncodersMatchBitcoinjAndTheAddressAlreadyInTheRepository()
			throws Exception {
		assertEquals(LegacyAddress.fromPubKeyHash(BtcKeys.PARAMS, REPO_HASH)
				.toBase58(), versioned(new int[] {0x00}, REPO_HASH));
		assertEquals(LegacyAddress.fromScriptHash(BtcKeys.PARAMS, H).toBase58(),
				versioned(new int[] {0x05}, H));
		assertEquals(REPO_SEGWIT, witness("bc", 0, REPO_HASH));
		assertEquals(SegwitAddress.fromHash(BtcKeys.PARAMS, H).toBech32(),
				witness("bc", 0, H));
		assertEquals(SegwitAddress.fromHash(BtcKeys.PARAMS, H32).toBech32(),
				witness("bc", 0, H32));
		assertEquals(ThorAffiliate.THOR_ADDRESS.length(),
				account("thor", H).length());
		assertTrue(ThorAffiliate.validAddress(account("thor", H), "thor"));
		assertEquals(EthAddress.fromBytes(H).toLowerHex(), evmLower(H));
	}

	@Test
	public void bitcoinAcceptsTheFiveMainnetForms() throws Exception {
		String p2pkh = versioned(new int[] {0x00}, H);
		String p2sh = versioned(new int[] {0x05}, H);
		String p2wpkh = witness("bc", 0, H);
		String p2wsh = witness("bc", 0, H32);
		String p2tr = witness("bc", 1, H32);
		assertEquals(p2pkh, ok(SwapChain.BTC, p2pkh));
		assertEquals(p2sh, ok(SwapChain.BTC, p2sh));
		assertEquals(p2wpkh, ok(SwapChain.BTC, p2wpkh));
		assertEquals(p2wsh, ok(SwapChain.BTC, p2wsh));
		assertEquals(p2tr, ok(SwapChain.BTC, p2tr));
		assertTrue(p2pkh.startsWith("1"));
		assertTrue(p2sh.startsWith("3"));
		assertTrue(p2tr.startsWith("bc1p"));
		assertTrue(SwapAddress.check(SwapChain.BTC, p2pkh).caseSensitive);
		assertFalse(SwapAddress.check(SwapChain.BTC, p2wpkh).caseSensitive);
		assertEquals(p2wpkh, ok(SwapChain.BTC,
				p2wpkh.toUpperCase(Locale.ROOT)));
		assertEquals(p2tr, ok(SwapChain.BTC, "  " + p2tr + "\n"));
	}

	@Test
	public void bitcoinRefusesTestnetOtherVersionsAndDamage() throws Exception {
		refused(SwapChain.BTC, versioned(new int[] {0x6f}, H));
		refused(SwapChain.BTC, versioned(new int[] {0xc4}, H));
		refused(SwapChain.BTC, witness("tb", 0, H));
		refused(SwapChain.BTC, witness("bcrt", 0, H));
		refused(SwapChain.BTC, witness("bc", 2, H32));
		refused(SwapChain.BTC, witness("bc", 0, bytes(21, 1)));
		refused(SwapChain.BTC, witness("bc", 1, H));
		refused(SwapChain.BTC, bech32("bc", prepend(1, H32), BECH32));
		refused(SwapChain.BTC, bech32("bc", prepend(0, H), BECH32M));
		String p2wpkh = witness("bc", 0, H);
		refused(SwapChain.BTC, swapCase(p2wpkh, 6));
		refused(SwapChain.BTC, versioned(new int[] {0x00}, bytes(19, 1)));
		refused(SwapChain.BTC, versioned(new int[] {0x00}, bytes(21, 1)));
		String p2pkh = versioned(new int[] {0x00}, H);
		refused(SwapChain.BTC, swapCase(p2pkh, 9));
		refused(SwapChain.BTC, p2pkh.substring(0, p2pkh.length() - 1));
		refused(SwapChain.BTC, p2pkh + "1");
		refused(SwapChain.BTC, p2pkh.substring(0, 10) + " "
				+ p2pkh.substring(10));
		refused(SwapChain.BTC, "bitcoin:" + p2pkh);
		everySingleCharacterChangeIsRefused(SwapChain.BTC, p2pkh,
				BITCOIN_ALPHABET, 0);
		everySingleCharacterChangeIsRefused(SwapChain.BTC, p2wpkh,
				SwapAddressKit.FIVE_BIT, 3);
		everySingleCharacterChangeIsRefused(SwapChain.BTC,
				witness("bc", 1, H32), SwapAddressKit.FIVE_BIT, 3);
	}

	private static java.util.List<Integer> prepend(int version, byte[] program) {
		java.util.List<Integer> out = new java.util.ArrayList<>();
		out.add(version);
		out.addAll(toFive(program));
		return out;
	}

	@Test
	public void evmChainsAcceptHexAndCheckTheMixedCaseChecksum()
			throws Exception {
		byte[] letters = hex("abcdefabcdefabcdefabcdefabcdefabcdefabcd");
		String lower = evmLower(letters);
		String checksummed = EthAddress.fromBytes(letters).toChecksumString();
		int upperCount = 0;
		int lowerCount = 0;
		for (int i = 2; i < checksummed.length(); i++) {
			if (Character.isUpperCase(checksummed.charAt(i))) upperCount++;
			else lowerCount++;
		}
		assertTrue(upperCount >= 3);
		assertTrue(lowerCount >= 3);
		assertEquals(evmLower(H), ok(SwapChain.ETH, evmLower(H)));
		for (SwapChain c : new SwapChain[] {SwapChain.ETH, SwapChain.BSC,
				SwapChain.AVAX, SwapChain.BASE}) {
			assertEquals(lower, ok(c, lower));
			assertEquals(lower, ok(c, checksummed));
			assertEquals(lower, ok(c, "0x" + lower.substring(2)
					.toUpperCase(Locale.ROOT)));
			assertFalse(SwapAddress.check(c, checksummed).caseSensitive);
			refused(c, swapCase(checksummed, 7));
			refused(c, swapCase(checksummed, 41));
			refused(c, "0x0000000000000000000000000000000000000000");
			refused(c, EthAddressGuard.ROUTER_V4_1);
			refused(c, EthAddressGuard.ROUTER_V6_1);
			refused(c, EthAddressGuard.ROUTER_V4_1.toLowerCase(Locale.ROOT));
			refused(c, EthTokens.DAI_CONTRACT);
			refused(c, EthTokens.USDT_CONTRACT);
			refused(c, EthTokens.USDC_CONTRACT.toLowerCase(Locale.ROOT));
			refused(c, lower.substring(2));
			refused(c, "0X" + lower.substring(2));
			refused(c, lower.substring(0, 41));
			refused(c, lower + "0");
			refused(c, lower.substring(0, 20) + "g" + lower.substring(21));
			refused(c, versioned(new int[] {0x00}, H));
		}
		String hexDigits = "0123456789abcdefABCDEF";
		for (int i = 2; i < checksummed.length(); i++) {
			char was = checksummed.charAt(i);
			for (int k = 0; k < hexDigits.length(); k++) {
				char ch = hexDigits.charAt(k);
				if (Character.toLowerCase(ch) == Character.toLowerCase(was)) {
					continue;
				}
				String changed = checksummed.substring(0, i) + ch
						+ checksummed.substring(i + 1);
				refused(SwapChain.ETH, changed);
			}
		}
	}

	@Test
	public void litecoinAcceptsItsOwnVersionsAndRefusesTheBitcoinLookalike()
			throws Exception {
		String l = versioned(new int[] {0x30}, H);
		String m = versioned(new int[] {0x32}, H);
		String w20 = witness("ltc", 0, H);
		String w32 = witness("ltc", 0, H32);
		assertTrue(l.startsWith("L"));
		assertTrue(m.startsWith("M"));
		assertEquals(l, ok(SwapChain.LTC, l));
		assertEquals(m, ok(SwapChain.LTC, m));
		assertEquals(w20, ok(SwapChain.LTC, w20));
		assertEquals(w32, ok(SwapChain.LTC, w32));
		assertEquals(w20, ok(SwapChain.LTC, w20.toUpperCase(Locale.ROOT)));
		assertTrue(SwapAddress.check(SwapChain.LTC, l).caseSensitive);
		assertFalse(SwapAddress.check(SwapChain.LTC, w20).caseSensitive);
		String legacyScript = versioned(new int[] {0x05}, H);
		assertEquals(legacyScript, ok(SwapChain.BTC, legacyScript));
		refused(SwapChain.LTC, legacyScript);
		refused(SwapChain.LTC, versioned(new int[] {0x00}, H));
		refused(SwapChain.LTC, witness("ltc", 1, H32));
		refused(SwapChain.LTC, witness("bc", 0, H));
		refused(SwapChain.LTC, witness("tltc", 0, H));
		refused(SwapChain.LTC, witness("ltc", 0, bytes(21, 1)));
		refused(SwapChain.LTC, bech32("ltc", prepend(0, H), BECH32M));
		refused(SwapChain.LTC, swapCase(w20, 8));
		refused(SwapChain.LTC, versioned(new int[] {0x30}, bytes(21, 1)));
		everySingleCharacterChangeIsRefused(SwapChain.LTC, l, BITCOIN_ALPHABET,
				0);
		everySingleCharacterChangeIsRefused(SwapChain.LTC, w20,
				SwapAddressKit.FIVE_BIT, 4);
	}

	@Test
	public void bitcoinCashAcceptsCashAddrOnlyAndWritesItWithoutThePrefix()
			throws Exception {
		String p2pkh = cashAddr("bitcoincash", 0x00, H);
		String p2sh = cashAddr("bitcoincash", 0x08, H);
		String bare = p2pkh.substring(12);
		assertTrue(bare.startsWith("q"));
		assertTrue(p2sh.substring(12).startsWith("p"));
		assertEquals(42, bare.length());
		assertEquals(bare, ok(SwapChain.BCH, p2pkh));
		assertEquals(bare, ok(SwapChain.BCH, bare));
		assertEquals(p2sh.substring(12), ok(SwapChain.BCH, p2sh));
		assertEquals(bare, ok(SwapChain.BCH, p2pkh.toUpperCase(Locale.ROOT)));
		assertEquals(bare, ok(SwapChain.BCH, bare.toUpperCase(Locale.ROOT)));
		assertFalse(SwapAddress.check(SwapChain.BCH, bare).caseSensitive);
		refused(SwapChain.BCH, "bitcoincash:" + bare.toUpperCase(Locale.ROOT));
		refused(SwapChain.BCH, swapCase(bare, 5));
		refused(SwapChain.BCH, versioned(new int[] {0x00}, H));
		refused(SwapChain.BCH, versioned(new int[] {0x05}, H));
		refused(SwapChain.BCH, cashAddr("bchtest", 0x00, H));
		refused(SwapChain.BCH, cashAddr("bchtest", 0x00, H).substring(8));
		refused(SwapChain.BCH, cashAddr("bitcoincash", 0x10, H));
		refused(SwapChain.BCH, cashAddr("bitcoincash", 0x18, H));
		refused(SwapChain.BCH, cashAddr("bitcoincash", 0x80, H));
		refused(SwapChain.BCH, cashAddr("bitcoincash", 0x03, H32));
		refused(SwapChain.BCH, cashAddr("bitcoincash", 0x01, H));
		refused(SwapChain.BCH, "bitcoincash:" + p2pkh);
		refused(SwapChain.BCH, "bitcoin:" + bare);
		everySingleCharacterChangeIsRefused(SwapChain.BCH, bare,
				SwapAddressKit.FIVE_BIT, 0);
		everySingleCharacterChangeIsRefused(SwapChain.BCH, p2sh,
				SwapAddressKit.FIVE_BIT, 12);
	}

	@Test
	public void theCashAddrEncoderLinksTheLegacyAndTheNewFormOfOneHash()
			throws Exception {
		byte[] hash = hex("76a04053bda0a88bda5177b86a15c3b29f559873");
		assertEquals("1BpEi6DfDAUFd7GtittLSdBeYJvcoaVggu",
				versioned(new int[] {0x00}, hash));
		assertEquals("bitcoincash:qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a",
				cashAddr("bitcoincash", 0x00, hash));
		assertEquals("qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a",
				ok(SwapChain.BCH,
						"bitcoincash:qpm2qsznhks23z7629mms6s4cwef74vcwvy22gdx6a"));
		refused(SwapChain.BCH, "1BpEi6DfDAUFd7GtittLSdBeYJvcoaVggu");
	}

	@Test
	public void dogecoinAcceptsItsTwoVersions() throws Exception {
		String d = versioned(new int[] {0x1e}, H);
		String s = versioned(new int[] {0x16}, H);
		assertTrue(d.startsWith("D"));
		assertEquals(d, ok(SwapChain.DOGE, d));
		assertEquals(s, ok(SwapChain.DOGE, s));
		assertTrue(SwapAddress.check(SwapChain.DOGE, d).caseSensitive);
		refused(SwapChain.DOGE, versioned(new int[] {0x00}, H));
		refused(SwapChain.DOGE, versioned(new int[] {0x05}, H));
		refused(SwapChain.DOGE, versioned(new int[] {0x30}, H));
		refused(SwapChain.DOGE, versioned(new int[] {0x71}, H));
		refused(SwapChain.DOGE, versioned(new int[] {0x1e}, bytes(19, 1)));
		refused(SwapChain.DOGE, versioned(new int[] {0x1e}, bytes(21, 1)));
		refused(SwapChain.DOGE, swapCase(d, 7));
		everySingleCharacterChangeIsRefused(SwapChain.DOGE, d, BITCOIN_ALPHABET,
				0);
	}

	@Test
	public void zcashAcceptsTransparentOnly() throws Exception {
		String t1 = versioned(new int[] {0x1c, 0xb8}, H);
		String t3 = versioned(new int[] {0x1c, 0xbd}, H);
		assertTrue(t1.startsWith("t1"));
		assertTrue(t3.startsWith("t3"));
		assertEquals(t1, ok(SwapChain.ZEC, t1));
		assertEquals(t3, ok(SwapChain.ZEC, t3));
		assertTrue(SwapAddress.check(SwapChain.ZEC, t1).caseSensitive);
		refused(SwapChain.ZEC, versioned(new int[] {0x1c, 0xb9}, H));
		refused(SwapChain.ZEC, versioned(new int[] {0x1d, 0x25}, H));
		refused(SwapChain.ZEC, versioned(new int[] {0x16, 0x9a},
				bytes(64, 3)));
		refused(SwapChain.ZEC, versioned(new int[] {0x1c}, bytes(21, 1)));
		refused(SwapChain.ZEC, versioned(new int[] {0x00}, H));
		refused(SwapChain.ZEC, account("zs", bytes(43, 5)));
		refused(SwapChain.ZEC, bech32("u", toFive(bytes(43, 5)), BECH32M));
		String tex = bech32("tex", toFive(H), BECH32M);
		assertTrue(tex.startsWith("tex1"));
		refused(SwapChain.ZEC, tex);
		refused(SwapChain.ZEC, tex.toUpperCase(Locale.ROOT));
		refused(SwapChain.ZEC, versioned(new int[] {0x1c, 0xb8},
				bytes(19, 1)));
		everySingleCharacterChangeIsRefused(SwapChain.ZEC, t1, BITCOIN_ALPHABET,
				0);
	}

	@Test
	public void cosmosAndThorAcceptTwentyByteAccountsOfTheirOwnPrefix()
			throws Exception {
		String cosmos = account("cosmos", H);
		String thor = account("thor", H);
		assertEquals(cosmos, ok(SwapChain.GAIA, cosmos));
		assertEquals(thor, ok(SwapChain.THOR, thor));
		assertEquals(cosmos, ok(SwapChain.GAIA,
				cosmos.toUpperCase(Locale.ROOT)));
		assertEquals(ThorAffiliate.THOR_ADDRESS, ok(SwapChain.THOR,
				ThorAffiliate.THOR_ADDRESS));
		assertFalse(SwapAddress.check(SwapChain.GAIA, cosmos).caseSensitive);
		refused(SwapChain.GAIA, thor);
		refused(SwapChain.THOR, cosmos);
		refused(SwapChain.THOR, ThorAffiliate.MAYA_ADDRESS);
		refused(SwapChain.GAIA, account("osmo", H));
		refused(SwapChain.GAIA, account("cosmosvaloper", H));
		refused(SwapChain.GAIA, account("cosmos", H32));
		refused(SwapChain.GAIA, account("cosmos", bytes(19, 1)));
		refused(SwapChain.THOR, account("thor", H32));
		refused(SwapChain.THOR, account("tthor", H));
		refused(SwapChain.GAIA, bech32("cosmos", toFive(H), BECH32M));
		refused(SwapChain.THOR, bech32("thor", toFive(H), BECH32M));
		refused(SwapChain.GAIA, swapCase(cosmos, 10));
		refused(SwapChain.THOR, swapCase(thor, 10));
		everySingleCharacterChangeIsRefused(SwapChain.GAIA, cosmos,
				SwapAddressKit.FIVE_BIT, 7);
		everySingleCharacterChangeIsRefused(SwapChain.THOR, thor,
				SwapAddressKit.FIVE_BIT, 5);
	}

	@Test
	public void xrpAcceptsClassicAddressesOnly() throws Exception {
		String classic = xrp(H);
		assertTrue(classic.startsWith("r"));
		assertEquals(classic, ok(SwapChain.XRP, classic));
		assertTrue(SwapAddress.check(SwapChain.XRP, classic).caseSensitive);
		assertEquals("rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh",
				xrp(hex("b5f762798a53d543a014caf8b297cff8f2f937e8")));
		assertEquals("rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh", ok(SwapChain.XRP,
				"rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh"));
		byte[] tagged = join(join(new byte[] {0x05, 0x44}, H), new byte[9]);
		String x = base58Check(tagged, RIPPLE_ALPHABET);
		assertTrue(x.startsWith("X"));
		refused(SwapChain.XRP, x);
		refused(SwapChain.XRP, base58Check(join(new byte[] {0x01}, H),
				RIPPLE_ALPHABET));
		refused(SwapChain.XRP, base58Check(join(new byte[] {0x00},
				bytes(19, 1)), RIPPLE_ALPHABET));
		refused(SwapChain.XRP, versioned(new int[] {0x00}, H));
		refused(SwapChain.XRP, swapCase(classic, 12));
		refused(SwapChain.BTC, classic);
		everySingleCharacterChangeIsRefused(SwapChain.XRP, classic,
				RIPPLE_ALPHABET, 0);
	}

	private static final java.math.BigInteger ED_P = java.math.BigInteger.ONE
			.shiftLeft(255).subtract(java.math.BigInteger.valueOf(19));
	private static final java.math.BigInteger ED_D =
			java.math.BigInteger.valueOf(-121665).multiply(
					java.math.BigInteger.valueOf(121666).modInverse(ED_P))
					.mod(ED_P);

	private static boolean onCurve(byte[] key) {
		byte[] big = new byte[32];
		for (int i = 0; i < 32; i++) big[i] = key[31 - i];
		boolean odd = (big[0] & 0x80) != 0;
		big[0] &= 0x7f;
		java.math.BigInteger y = new java.math.BigInteger(1, big);
		if (y.compareTo(ED_P) >= 0) return false;
		java.math.BigInteger yy = y.multiply(y).mod(ED_P);
		java.math.BigInteger u = yy.subtract(java.math.BigInteger.ONE).mod(ED_P);
		java.math.BigInteger v = ED_D.multiply(yy)
				.add(java.math.BigInteger.ONE).mod(ED_P);
		java.math.BigInteger xx = u.multiply(v.modInverse(ED_P)).mod(ED_P);
		if (xx.signum() == 0) return !odd;
		return xx.modPow(ED_P.subtract(java.math.BigInteger.ONE).shiftRight(1),
				ED_P).equals(java.math.BigInteger.ONE);
	}

	@Test
	public void solanaAcceptsAThirtyTwoByteKeyOfAWallet() throws Exception {
		String key = solana(SwapAddressKit.solanaKey(1));
		assertEquals(key, ok(SwapChain.SOL, key));
		assertTrue(SwapAddress.check(SwapChain.SOL, key).caseSensitive);
		byte[] leadingZero = null;
		for (int i = 0; i < 20_000 && leadingZero == null; i++) {
			byte[] k = SwapAddressKit.solanaKey(1000 + i);
			if (k[0] == 0) leadingZero = k;
		}
		assertNotNull(leadingZero);
		String zeros = solana(leadingZero);
		assertTrue(zeros.startsWith("1"));
		assertEquals(zeros, ok(SwapChain.SOL, zeros));
		assertEquals(32, solana(new byte[32]).length());
		refused(SwapChain.SOL, solana(new byte[32]));
		refused(SwapChain.SOL, solana(bytes(31, 1)));
		refused(SwapChain.SOL, solana(bytes(33, 1)));
		refused(SwapChain.SOL, "1" + key);
		refused(SwapChain.SOL, key.substring(0, 5) + "0" + key.substring(6));
		refused(SwapChain.SOL, key.substring(0, 5) + "O" + key.substring(6));
		refused(SwapChain.SOL, key.substring(0, 5) + "I" + key.substring(6));
		refused(SwapChain.SOL, key.substring(0, 5) + "l" + key.substring(6));
		refused(SwapChain.SOL, versioned(new int[] {0x00}, H));
		refused(SwapChain.SOL, evmLower(H));
	}

	@Test
	public void solanaAcceptsEveryGeneratedKeyAndOnlyPointsOnTheCurve()
			throws Exception {
		for (int i = 0; i < 3000; i++) {
			byte[] key = SwapAddressKit.solanaKey(50_000 + i);
			assertTrue(onCurve(key));
			String text = solana(key);
			assertEquals(text, ok(SwapChain.SOL, text));
		}
		java.util.Random random = new java.util.Random(0x5EEDL);
		int on = 0;
		int off = 0;
		for (int i = 0; i < 6000; i++) {
			byte[] value = new byte[32];
			random.nextBytes(value);
			String text = solana(value);
			boolean expected = onCurve(value);
			assertEquals(text, expected, SwapAddress.valid(SwapChain.SOL, text));
			if (expected) on++;
			else off++;
		}
		assertTrue(on > 2000);
		assertTrue(off > 2000);
		byte[] noSquareRoot = new byte[32];
		noSquareRoot[0] = 2;
		assertFalse(onCurve(noSquareRoot));
		refused(SwapChain.SOL, solana(noSquareRoot));
		byte[] one = new byte[32];
		one[0] = 1;
		refused(SwapChain.SOL, solana(one));
		byte[] aboveTheField = new byte[32];
		java.util.Arrays.fill(aboveTheField, (byte) 0xff);
		aboveTheField[31] = 0x7f;
		refused(SwapChain.SOL, solana(aboveTheField));
	}

	@Test
	public void solanaRefusesProgramsAndTokenMintsThatAreNotWallets()
			throws Exception {
		String[] notWallets = {
				"11111111111111111111111111111111",
				"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA",
				"TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb",
				"ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL",
				"Stake11111111111111111111111111111111111111",
				"Vote111111111111111111111111111111111111111",
				"So11111111111111111111111111111111111111112",
				"EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
				"Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"};
		int onTheCurve = 0;
		for (String id : notWallets) {
			byte[] raw = SwapAddressKit.decode58(id);
			assertEquals(id, 32, raw.length);
			assertEquals(id, solana(raw));
			if (onCurve(raw)) onTheCurve++;
			refused(SwapChain.SOL, id);
			refused(SwapChain.SOL, " " + id + " ");
		}
		assertTrue(onTheCurve > 0);
	}

	@Test
	public void theSwapNetworksOwnModuleAccountsAreRefusedAsItsOwn()
			throws Exception {
		assertEquals("thor1g98cy3n9mmjrpn0sxmn63lztelera37n8n67c0",
				SwapAddress.moduleAccount("thor", "asgard"));
		assertEquals("thor1dheycdevq39qlkxs2a6wuuzyn4aqxhve4qxtxt",
				SwapAddress.moduleAccount("thor", "reserve"));
		assertEquals("thor17gw75axcnr8747pkanye45pnrwk7p9c3cqncsv",
				SwapAddress.moduleAccount("thor", "bond"));
		assertEquals(java.util.Arrays.asList("asgard", "bond", "reserve",
				"thorchain", "affiliate_collector", "treasury", "lending",
				"rune_pool", "tcy_claim", "tcy_stake", "trade", "secured",
				"fee_collector", "distribution", "gov", "mint", "transfer",
				"wasm"), SwapAddress.thorModules());
		for (String module : SwapAddress.thorModules()) {
			byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
					.digest(module.getBytes("US-ASCII"));
			String address = account("thor",
					java.util.Arrays.copyOf(hash, 20));
			assertEquals(address, SwapAddress.moduleAccount("thor", module));
			for (String form : new String[] {address,
					address.toUpperCase(Locale.ROOT), " " + address + " "}) {
				try {
					SwapAddress.check(SwapChain.THOR, form);
					fail(module);
				} catch (SwapException e) {
					assertEquals(SwapException.Reason.DESTINATION_NETWORK,
							e.reason());
				}
				assertFalse(SwapAddress.valid(SwapChain.THOR, form));
			}
			refused(SwapChain.GAIA, address);
		}
		String ordinary = account("thor", H);
		assertEquals(ordinary, ok(SwapChain.THOR, ordinary));
		assertEquals(ThorAffiliate.THOR_ADDRESS, ok(SwapChain.THOR,
				ThorAffiliate.THOR_ADDRESS));
	}

	@Test
	public void aLitecoinLegacyAddressThatStartsLikeBech32IsStillRead()
			throws Exception {
		byte[] hash = hex("5762f9ccc245e03ef00d90e9981c699b1fbe49b8");
		String legacy = versioned(new int[] {0x30}, hash);
		assertEquals("LTC1crqVPZWYidev5bi4TmGvbfREEbRq4C", legacy);
		assertEquals(legacy, ok(SwapChain.LTC, legacy));
		assertTrue(SwapAddress.check(SwapChain.LTC, legacy).caseSensitive);
		refused(SwapChain.LTC, legacy.toLowerCase(Locale.ROOT));
		refused(SwapChain.LTC, legacy.toUpperCase(Locale.ROOT));
		refused(SwapChain.LTC, legacy.substring(0, legacy.length() - 1) + "D");
		String taproot = witness("ltc", 1, H32);
		assertTrue(taproot.startsWith("ltc1p"));
		refused(SwapChain.LTC, taproot);
		refused(SwapChain.LTC, taproot.toUpperCase(Locale.ROOT));
		refused(SwapChain.LTC, witness("ltc", 0, bytes(21, 1)));
		String segwit = witness("ltc", 0, H);
		assertEquals(segwit, ok(SwapChain.LTC, segwit));
		assertEquals(segwit, ok(SwapChain.LTC,
				segwit.toUpperCase(Locale.ROOT)));
		refused(SwapChain.LTC, swapCase(segwit, 8));
	}

	@Test
	public void solanaRefusesAnAccountAddressOfAnotherNetworkThatFitsThirtyTwoBytes()
			throws Exception {
		String found = null;
		for (int i = 0; i < 4000 && found == null; i++) {
			byte[] h = new byte[20];
			new java.util.Random(i).nextBytes(h);
			String thor = account("thor", h);
			if (thor.indexOf('0') >= 0 || thor.indexOf('l') >= 0) continue;
			if (SwapAddressKit.decode58(thor).length == 32) found = thor;
		}
		assertTrue(found != null);
		assertEquals(found, ok(SwapChain.THOR, found));
		refused(SwapChain.SOL, found);
		String other = null;
		for (int i = 0; i < 4000 && other == null; i++) {
			byte[] h = new byte[20];
			new java.util.Random(50_000L + i).nextBytes(h);
			String maya = account("maya", h);
			if (maya.indexOf('0') >= 0 || maya.indexOf('l') >= 0) continue;
			if (SwapAddressKit.decode58(maya).length == 32) other = maya;
		}
		assertTrue(other != null);
		refused(SwapChain.SOL, other);
	}

	@Test
	public void tronAcceptsBase58WithItsVersionOnly() throws Exception {
		String t = versioned(new int[] {0x41}, H);
		assertTrue(t.startsWith("T"));
		assertEquals(34, t.length());
		assertEquals(t, ok(SwapChain.TRON, t));
		assertTrue(SwapAddress.check(SwapChain.TRON, t).caseSensitive);
		assertEquals("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t", versioned(
				new int[] {0x41},
				hex("a614f803b6fd780986a42c78ec9c7f77e6ded13c")));
		refused(SwapChain.TRON, "41" + evmLower(H).substring(2));
		refused(SwapChain.TRON, evmLower(H));
		refused(SwapChain.TRON, versioned(new int[] {0x42}, H));
		refused(SwapChain.TRON, versioned(new int[] {0x00}, H));
		refused(SwapChain.TRON, versioned(new int[] {0x41}, bytes(21, 1)));
		refused(SwapChain.TRON, t.toUpperCase(Locale.ROOT));
		everySingleCharacterChangeIsRefused(SwapChain.TRON, t, BITCOIN_ALPHABET,
				0);
	}

	@Test
	public void anAddressOfOneChainIsRefusedOnEveryOtherChain()
			throws Exception {
		for (SwapChain own : SwapChain.values()) {
			String address = SwapAddressKit.sample(own);
			assertEquals(address, ok(own, address));
			for (SwapChain other : SwapChain.values()) {
				if (other == own || (own.evm() && other.evm())) continue;
				refused(other, address);
			}
		}
	}

	@Test
	public void aLetterFromOutsideAsciiThatFoldsToAsciiIsRefused()
			throws Exception {
		String upper = null;
		for (int first = 1; first < 60 && upper == null; first++) {
			String bare = cashAddr("bitcoincash", 0x00,
					SwapAddressKit.bytes(20, first)).substring(12);
			if (bare.indexOf('k') >= 0) upper = bare.toUpperCase(Locale.ROOT);
		}
		assertNotNull(upper);
		assertTrue(SwapAddress.valid(SwapChain.BCH, upper));
		String kelvin = upper.replaceFirst("K", "\u212a");
		assertEquals(upper.toLowerCase(Locale.ROOT),
				kelvin.toLowerCase(Locale.ROOT));
		assertFalse(upper.equals(kelvin));
		refused(SwapChain.BCH, kelvin);
		refused(SwapChain.BCH, "BITCOINCASH:" + kelvin);
		String evm = SwapAddressKit.sample(SwapChain.ETH)
				.toUpperCase(Locale.ROOT).replace("0X", "0x");
		for (SwapChain c : new SwapChain[] {SwapChain.ETH, SwapChain.BSC,
				SwapChain.AVAX, SwapChain.BASE}) {
			refused(c, evm.replaceFirst("[A-F]", "\uff21"));
		}
		String thor = SwapAddressKit.sample(SwapChain.THOR)
				.toUpperCase(Locale.ROOT);
		if (thor.indexOf('K') >= 0) {
			refused(SwapChain.THOR, thor.replaceFirst("K", "\u212a"));
		}
	}

	@Test
	public void emptyLongAndNonAsciiTextIsRefusedOnEveryChain()
			throws Exception {
		StringBuilder longText = new StringBuilder();
		for (int i = 0; i < 120; i++) longText.append('1');
		for (SwapChain c : SwapChain.values()) {
			refused(c, "");
			refused(c, "   ");
			refused(c, longText.toString());
			String address = SwapAddressKit.sample(c);
			refused(c, address + "é");
			refused(c, address.substring(0, 4) + "\u200b"
					+ address.substring(4));
			refused(c, address + "?amount=1");
			refused(c, address + "/");
			refused(c, address.substring(0, 6) + "\t" + address.substring(6));
			assertTrue(SwapAddress.valid(c, " " + address + " "));
		}
	}

	@Test
	public void comparingWithTheNodesCopyIsExactForBase58AndFoldedOtherwise()
			throws Exception {
		SwapAddress.Checked legacy = SwapAddress.check(SwapChain.BTC,
				versioned(new int[] {0x00}, H));
		assertTrue(legacy.sameAs(legacy.memo));
		assertFalse(legacy.sameAs(legacy.memo.toLowerCase(Locale.ROOT)));
		assertFalse(legacy.sameAs(legacy.memo.toUpperCase(Locale.ROOT)));
		SwapAddress.Checked segwit = SwapAddress.check(SwapChain.BTC,
				witness("bc", 0, H));
		assertTrue(segwit.sameAs(segwit.memo.toUpperCase(Locale.ROOT)));
		SwapAddress.Checked evm = SwapAddress.check(SwapChain.BSC, evmLower(H));
		assertTrue(evm.sameAs(EthAddress.fromBytes(H).toChecksumString()));
		assertFalse(evm.sameAs(evmLower(bytes(20, 0x12))));
		SwapAddress.Checked cash = SwapAddress.check(SwapChain.BCH,
				cashAddr("bitcoincash", 0x00, H));
		assertTrue(cash.sameAs(cashAddr("bitcoincash", 0x00, H)));
		assertTrue(cash.sameAs(cash.memo));
		assertFalse(cash.sameAs(cashAddr("bitcoincash", 0x08, H)));
		assertEquals(cash.memo, SwapAddress.normal(
				cashAddr("bitcoincash", 0x00, H).toUpperCase(Locale.ROOT)));
	}

	@Test
	public void base58EncodersAgreeOnLeadingZeros() {
		assertEquals("1", base58(new byte[] {0}, BITCOIN_ALPHABET));
		assertEquals("r", base58(new byte[] {0}, RIPPLE_ALPHABET));
		assertEquals("2", base58(new byte[] {1}, BITCOIN_ALPHABET));
		assertEquals("112", base58(new byte[] {0, 0, 1}, BITCOIN_ALPHABET));
		assertEquals("21", base58(new byte[] {58}, BITCOIN_ALPHABET));
	}
}
