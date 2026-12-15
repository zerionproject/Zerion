package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.util.Arrays;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.concat;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class Erc20CallsTest {

	private static final EthAddress A =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	private static final EthAddress B =
			EthAddress.parse("0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359");
	private static final EthAddress VAULT =
			EthAddress.parse("0xdbF03B407c01E7cD3CBea99509d93f8DDDC8C6FB");
	private static final EthAddress USDT =
			EthAddress.parse("0xdAC17F958D2ee523a2206206994597C13D831ec7");
	private static final EthAddress ZERO =
			EthAddress.parse("0x0000000000000000000000000000000000000000");

	private static String word(int i, byte[] data) {
		return toHex(Arrays.copyOfRange(data, 4 + 32 * i, 4 + 32 * (i + 1)));
	}

	private static String pad(String hex) {
		StringBuilder sb = new StringBuilder();
		for (int i = hex.length(); i < 64; i++) sb.append('0');
		return sb.append(hex).toString();
	}

	private static String rightPad(String hex) {
		StringBuilder sb = new StringBuilder(hex);
		while (sb.length() % 64 != 0) sb.append('0');
		return sb.toString();
	}

	@Test
	public void transferLayout() throws Exception {
		byte[] data = Erc20Calls.transfer(B, BigInteger.valueOf(1_000_000));
		assertEquals(68, data.length);
		assertEquals("a9059cbb", toHex(Arrays.copyOf(data, 4)));
		assertEquals(pad("fb6916095ca1df60bb79ce92ce3ea74c37c5d359"), word(0, data));
		assertEquals(pad("0f4240"), word(1, data));
		Erc20Calls.Transfer t = Erc20Calls.decodeTransfer(data);
		assertEquals(B, t.to);
		assertEquals(BigInteger.valueOf(1_000_000), t.amount);
	}

	@Test
	public void approveAllowanceAndBalanceLayouts() throws Exception {
		byte[] ap = Erc20Calls.approve(A, BigInteger.ZERO, BigInteger.TEN, 18);
		assertEquals("095ea7b3", toHex(Arrays.copyOf(ap, 4)));
		assertEquals(pad("5aaeb6053f3e94c9b9a09f33669435e7ef1beaed"), word(0, ap));
		assertEquals(pad(""), word(1, ap));
		assertEquals(A, Erc20Calls.decodeApprove(ap, BigInteger.TEN, 18).spender);

		byte[] al = Erc20Calls.allowance(A, B);
		assertEquals(68, al.length);
		assertEquals("dd62ed3e", toHex(Arrays.copyOf(al, 4)));
		assertEquals(pad("5aaeb6053f3e94c9b9a09f33669435e7ef1beaed"), word(0, al));
		assertEquals(pad("fb6916095ca1df60bb79ce92ce3ea74c37c5d359"), word(1, al));

		byte[] bal = Erc20Calls.balanceOf(A);
		assertEquals(36, bal.length);
		assertEquals("70a08231" + pad("5aaeb6053f3e94c9b9a09f33669435e7ef1beaed"),
				toHex(bal));

		assertEquals("313ce567", toHex(Erc20Calls.decimals()));
		assertEquals("95d89b41", toHex(Erc20Calls.symbol()));
		assertEquals("e47d6060" + pad("5aaeb6053f3e94c9b9a09f33669435e7ef1beaed"),
				toHex(Erc20Calls.isBlackListed(A)));
		assertEquals("5c975abb", toHex(Erc20Calls.paused()));
		assertEquals("0e136b19", toHex(Erc20Calls.deprecated()));
		assertEquals("dd644f72", toHex(Erc20Calls.basisPointsRate()));
		assertEquals("35390714", toHex(Erc20Calls.maximumFee()));
		assertEquals("26976e3f", toHex(Erc20Calls.upgradedAddress()));
	}

	@Test
	public void unlimitedApprovalIsRefused() {
		BigInteger plan = BigInteger.valueOf(250_000_000L);
		BigInteger[] bad = {
				EthTx.MAX_UINT256, BigInteger.ONE.shiftLeft(255),
				BigInteger.ONE.shiftLeft(128).subtract(BigInteger.ONE),
				Erc20Calls.MAX_APPROVE_6_DECIMALS,
				plan.add(BigInteger.ONE), plan.subtract(BigInteger.ONE),
				BigInteger.ONE.negate()
		};
		for (BigInteger v : bad) {
			try {
				Erc20Calls.approve(A, v, plan, 6);
				fail(v.toString());
			} catch (IllegalArgumentException expected) {
			}
		}
		Erc20Calls.approve(A, plan, plan, 6);
		Erc20Calls.approve(A, BigInteger.ZERO, plan, 6);
		byte[] unlimited = concat(hex("095ea7b3"), Abi.addressWord(A),
				Abi.uint256Word(EthTx.MAX_UINT256));
		try {
			Erc20Calls.decodeApprove(unlimited, EthTx.MAX_UINT256, 18);
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void approvalMustEqualThePlanOrZero() throws Exception {
		BigInteger plan = new BigInteger("1500000000000000000");
		byte[] exact = Erc20Calls.approve(B, plan, plan, 18);
		assertEquals(plan, Erc20Calls.decodeApprove(exact, plan, 18).amount);
		byte[] reset = Erc20Calls.approve(B, BigInteger.ZERO, plan, 18);
		assertEquals(BigInteger.ZERO,
				Erc20Calls.decodeApprove(reset, plan, 18).amount);
		try {
			Erc20Calls.decodeApprove(exact, plan.add(BigInteger.ONE), 18);
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void approvalHasAHardUpperBoundPerToken() {
		Erc20Calls.approve(A, Erc20Calls.MAX_APPROVE_18_DECIMALS,
				Erc20Calls.MAX_APPROVE_18_DECIMALS, 18);
		Erc20Calls.approve(A, Erc20Calls.MAX_APPROVE_6_DECIMALS,
				Erc20Calls.MAX_APPROVE_6_DECIMALS, 6);
		BigInteger over18 = Erc20Calls.MAX_APPROVE_18_DECIMALS.add(BigInteger.ONE);
		BigInteger over6 = Erc20Calls.MAX_APPROVE_6_DECIMALS.add(BigInteger.ONE);
		Object[][] bad = {{over18, 18}, {over6, 6}, {BigInteger.ONE, 8},
				{BigInteger.ONE, 0}};
		for (Object[] c : bad) {
			try {
				Erc20Calls.approve(A, (BigInteger) c[0], (BigInteger) c[0],
						(Integer) c[1]);
				fail(c[0] + " " + c[1]);
			} catch (IllegalArgumentException expected) {
			}
		}
		byte[] over = concat(hex("095ea7b3"), Abi.addressWord(A),
				Abi.uint256Word(over6));
		try {
			Erc20Calls.decodeApprove(over, over6, 6);
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void depositWithExpiryForEthWordByWord() throws Exception {
		String memo = "=:BTC.BTC:bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu:13979e6/1/0";
		BigInteger amount = new BigInteger("100000000000000000");
		BigInteger expiry = BigInteger.valueOf(1_765_810_000L);
		byte[] data = Erc20Calls.depositWithExpiry(VAULT, ZERO, amount, memo,
				expiry);
		byte[] m = memo.getBytes("US-ASCII");
		assertEquals("44bc937b", toHex(Arrays.copyOf(data, 4)));
		assertEquals(pad("dbf03b407c01e7cd3cbea99509d93f8dddc8c6fb"), word(0, data));
		assertEquals(pad(""), word(1, data));
		assertEquals(pad(amount.toString(16)), word(2, data));
		assertEquals(pad("a0"), word(3, data));
		assertEquals(pad(expiry.toString(16)), word(4, data));
		assertEquals(pad(Integer.toHexString(m.length)), word(5, data));
		assertEquals(rightPad(toHex(m)), toHex(Arrays.copyOfRange(data,
				4 + 6 * 32, data.length)));
		assertEquals(64, m.length);
		assertEquals(4 + 6 * 32 + 64, data.length);

		Erc20Calls.Deposit d = Erc20Calls.decodeDepositWithExpiry(data);
		assertEquals(VAULT, d.vault);
		assertTrue(d.asset.isZero());
		assertEquals(amount, d.amount);
		assertEquals(memo, d.memo);
		assertEquals(expiry, d.expiration);
	}

	@Test
	public void depositWithExpiryForUsdtWordByWord() throws Exception {
		String memo = "=:ETH.ETH:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:12345e3/1/0";
		BigInteger amount = BigInteger.valueOf(250_000_000L);
		BigInteger expiry = BigInteger.valueOf(1_765_810_123L);
		byte[] data = Erc20Calls.depositWithExpiry(VAULT, USDT, amount, memo,
				expiry);
		byte[] m = memo.getBytes("US-ASCII");
		assertEquals(pad("dac17f958d2ee523a2206206994597c13d831ec7"), word(1, data));
		assertEquals(pad("0ee6b280"), word(2, data));
		assertEquals(pad("a0"), word(3, data));
		assertEquals(pad(Integer.toHexString(m.length)), word(5, data));
		assertEquals(4 + 6 * 32 + 32 * ((m.length + 31) / 32), data.length);
		assertEquals(USDT, Erc20Calls.decodeDepositWithExpiry(data).asset);
	}

	@Test
	public void depositRefusesBadMemoAmountAndExpiry() {
		BigInteger one = BigInteger.ONE;
		StringBuilder longMemo = new StringBuilder();
		for (int i = 0; i < Erc20Calls.MAX_MEMO + 1; i++) longMemo.append('a');
		Object[][] bad = {
				{"", one, one}, {longMemo.toString(), one, one},
				{"=:ETH.ETH:é", one, one}, {"=:a\nb", one, one},
				{"=:x", BigInteger.ZERO, one}, {"=:x", one, BigInteger.ZERO},
				{"=:x", one, Erc20Calls.MAX_EXPIRATION.add(one)}
		};
		for (Object[] c : bad) {
			try {
				Erc20Calls.depositWithExpiry(VAULT, ZERO, (BigInteger) c[1],
						(String) c[0], (BigInteger) c[2]);
				fail(String.valueOf(c[0]));
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	@Test
	public void strictDecodingRefusesTamperedCalldata() throws Exception {
		byte[] good = Erc20Calls.depositWithExpiry(VAULT, USDT,
				BigInteger.TEN, "=:ETH.ETH:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:1/1/0",
				BigInteger.valueOf(1_765_810_123L));
		Erc20Calls.decodeDepositWithExpiry(good);

		byte[] dirtyAddress = good.clone();
		dirtyAddress[4] = 1;
		refusedDeposit(dirtyAddress);
		byte[] offset = good.clone();
		offset[4 + 3 * 32 + 31] = (byte) 0xc0;
		refusedDeposit(offset);
		byte[] padding = good.clone();
		padding[padding.length - 1] = 1;
		refusedDeposit(padding);
		refusedDeposit(concat(good, new byte[32]));
		refusedDeposit(Arrays.copyOf(good, good.length - 32));
		byte[] length = good.clone();
		length[4 + 5 * 32 + 31] += 1;
		refusedDeposit(length);
		byte[] selector = good.clone();
		selector[0] ^= 1;
		refusedDeposit(selector);

		byte[] transfer = Erc20Calls.transfer(B, BigInteger.ONE);
		try {
			Erc20Calls.decodeApprove(transfer, BigInteger.ONE, 18);
			fail();
		} catch (EthDecodeException expected) {
		}
		try {
			Erc20Calls.decodeTransfer(concat(transfer, new byte[1]));
			fail();
		} catch (EthDecodeException expected) {
		}
		byte[] dirty = transfer.clone();
		dirty[4 + 11] = 1;
		try {
			Erc20Calls.decodeTransfer(dirty);
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	private static void refusedDeposit(byte[] data) {
		try {
			Erc20Calls.decodeDepositWithExpiry(data);
			fail(toHex(data));
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void returnValuesAreDecodedStrictly() throws Exception {
		assertEquals(18, Abi.decodeUint8(Abi.uint256Word(BigInteger.valueOf(18))));
		assertEquals(BigInteger.valueOf(5),
				Abi.decodeUint256(Abi.uint256Word(BigInteger.valueOf(5))));
		assertTrue(Abi.decodeBool(Abi.uint256Word(BigInteger.ONE)));
		assertFalse(Abi.decodeBool(new byte[32]));
		assertEquals(A, Abi.decodeAddress(Abi.addressWord(A)));
		byte[] symbol = concat(Abi.uint256Word(BigInteger.valueOf(32)),
				Abi.uint256Word(BigInteger.valueOf(4)),
				hex(rightPad(toHex("USDT".getBytes("US-ASCII")))));
		assertEquals("USDT", Abi.decodeAsciiString(symbol));

		byte[][] bad = {
				new byte[31], new byte[33], new byte[0],
				Abi.uint256Word(BigInteger.valueOf(256))
		};
		for (byte[] b : bad) {
			try {
				Abi.decodeUint8(b);
				fail(toHex(b));
			} catch (EthDecodeException expected) {
			}
		}
		try {
			Abi.decodeBool(Abi.uint256Word(BigInteger.valueOf(2)));
			fail();
		} catch (EthDecodeException expected) {
		}
		byte[] dirty = Abi.addressWord(A);
		dirty[0] = 1;
		try {
			Abi.decodeAddress(dirty);
			fail();
		} catch (EthDecodeException expected) {
		}
		byte[] badPad = symbol.clone();
		badPad[badPad.length - 1] = 1;
		byte[] extra = concat(symbol, new byte[32]);
		byte[] badOffset = symbol.clone();
		badOffset[31] = 64;
		for (byte[] b : new byte[][] {badPad, extra, badOffset}) {
			try {
				Abi.decodeAsciiString(b);
				fail(toHex(b));
			} catch (EthDecodeException expected) {
			}
		}
	}

	@Test
	public void uint256WordRefusesOutOfRange() {
		try {
			Abi.uint256Word(BigInteger.ONE.shiftLeft(256));
			fail();
		} catch (IllegalArgumentException expected) {
		}
		assertArrayEquals(hex(pad("ff")), Abi.uint256Word(BigInteger.valueOf(255)));
	}
}
