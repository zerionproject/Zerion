package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.crypto.digests.SHA3Digest;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class KeccakTest {

	private static final long[] RC = {
			0x0000000000000001L, 0x0000000000008082L, 0x800000000000808AL,
			0x8000000080008000L, 0x000000000000808BL, 0x0000000080000001L,
			0x8000000080008081L, 0x8000000000008009L, 0x000000000000008AL,
			0x0000000000000088L, 0x0000000080008009L, 0x000000008000000AL,
			0x000000008000808BL, 0x800000000000008BL, 0x8000000000008089L,
			0x8000000000008003L, 0x8000000000008002L, 0x8000000000000080L,
			0x000000000000800AL, 0x800000008000000AL, 0x8000000080008081L,
			0x8000000000008080L, 0x0000000080000001L, 0x8000000080008008L
	};

	private static final int[][] ROT = {
			{0, 36, 3, 41, 18}, {1, 44, 10, 45, 2}, {62, 6, 43, 15, 61},
			{28, 55, 25, 21, 56}, {27, 20, 39, 8, 14}
	};

	private static long[][] permute(long[][] a) {
		for (long rc : RC) {
			long[] c = new long[5];
			for (int x = 0; x < 5; x++) {
				c[x] = a[x][0] ^ a[x][1] ^ a[x][2] ^ a[x][3] ^ a[x][4];
			}
			for (int x = 0; x < 5; x++) {
				long d = c[(x + 4) % 5] ^ Long.rotateLeft(c[(x + 1) % 5], 1);
				for (int y = 0; y < 5; y++) a[x][y] ^= d;
			}
			long[][] b = new long[5][5];
			for (int x = 0; x < 5; x++) {
				for (int y = 0; y < 5; y++) {
					b[y][(2 * x + 3 * y) % 5] =
							Long.rotateLeft(a[x][y], ROT[x][y]);
				}
			}
			for (int x = 0; x < 5; x++) {
				for (int y = 0; y < 5; y++) {
					a[x][y] = b[x][y] ^ (~b[(x + 1) % 5][y] & b[(x + 2) % 5][y]);
				}
			}
			a[0][0] ^= rc;
		}
		return a;
	}

	private static byte[] sponge(byte[] data, int pad) {
		int rate = 136;
		int padded = ((data.length / rate) + 1) * rate;
		byte[] msg = Arrays.copyOf(data, padded);
		msg[data.length] ^= (byte) pad;
		msg[padded - 1] ^= (byte) 0x80;
		long[][] a = new long[5][5];
		for (int off = 0; off < padded; off += rate) {
			for (int i = 0; i < rate / 8; i++) {
				long lane = 0;
				for (int j = 7; j >= 0; j--) {
					lane = (lane << 8) | (msg[off + 8 * i + j] & 0xFFL);
				}
				a[i % 5][i / 5] ^= lane;
			}
			a = permute(a);
		}
		byte[] out = new byte[32];
		for (int i = 0; i < 4; i++) {
			long lane = a[i % 5][i / 5];
			for (int j = 0; j < 8; j++) out[8 * i + j] = (byte) (lane >>> (8 * j));
		}
		return out;
	}

	private static byte[] sha3(byte[] data) {
		SHA3Digest d = new SHA3Digest(256);
		d.update(data, 0, data.length);
		byte[] out = new byte[32];
		d.doFinal(out, 0);
		return out;
	}

	private static byte[][] inputs() {
		byte[] long1 = new byte[300];
		for (int i = 0; i < long1.length; i++) long1[i] = (byte) (i * 7);
		return new byte[][] {
				new byte[0], "abc".getBytes(StandardCharsets.US_ASCII),
				new byte[135], new byte[136], new byte[137], long1
		};
	}

	@Test
	public void emptyInputGivesTheKnownKeccak256() {
		assertEquals(
				"c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470",
				toHex(Keccak.hash(new byte[0])));
	}

	@Test
	public void secondImplementationAgrees() {
		for (byte[] in : inputs()) {
			assertArrayEquals(sponge(in, 0x01), Keccak.hash(in));
			assertArrayEquals(sha3(in), sponge(in, 0x06));
		}
		assertEquals(
				"c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470",
				toHex(sponge(new byte[0], 0x01)));
	}

	@Test
	public void isNotSha3() {
		for (byte[] in : inputs()) {
			assertFalse(Arrays.equals(sha3(in), Keccak.hash(in)));
		}
		assertEquals(
				"a7ffc6f8bf1ed76651c14756a061d662f580ff4de43b49fa82d80a4b80f8434a",
				toHex(sha3(new byte[0])));
	}

	@Test
	public void rangeAndConcatMatchWholeInput() {
		byte[] in = "hello world".getBytes(StandardCharsets.US_ASCII);
		byte[] framed = EthVectors.concat(hex("ffee"), in, hex("dd"));
		assertArrayEquals(Keccak.hash(in), Keccak.hash(framed, 2, in.length));
		assertArrayEquals(Keccak.hash(in), Keccak.hashConcat(
				Arrays.copyOf(in, 5), Arrays.copyOfRange(in, 5, in.length)));
	}

	@Test(expected = IllegalArgumentException.class)
	public void refusesRangeOutsideInput() {
		Keccak.hash(new byte[4], 2, 3);
	}

	@Test
	public void selectorsEqualPinnedConstants() {
		assertEquals("a9059cbb",
				toHex(Abi.selector("transfer(address,uint256)")));
		assertEquals("095ea7b3",
				toHex(Abi.selector("approve(address,uint256)")));
		assertEquals("dd62ed3e",
				toHex(Abi.selector("allowance(address,address)")));
		assertEquals("70a08231", toHex(Abi.selector("balanceOf(address)")));
		assertEquals("44bc937b", toHex(Abi.selector(
				"depositWithExpiry(address,address,uint256,string,uint256)")));
		assertEquals("313ce567", toHex(Abi.selector("decimals()")));
		assertEquals("95d89b41", toHex(Abi.selector("symbol()")));
		assertEquals("e47d6060", toHex(Abi.selector("isBlackListed(address)")));
		assertEquals("5c975abb", toHex(Abi.selector("paused()")));
		assertEquals("0e136b19", toHex(Abi.selector("deprecated()")));
		assertEquals("dd644f72", toHex(Abi.selector("basisPointsRate()")));
		assertEquals("35390714", toHex(Abi.selector("maximumFee()")));
		assertEquals("26976e3f", toHex(Abi.selector("upgradedAddress()")));
	}

	@Test
	public void selectorsMatchSecondImplementation() {
		String[] sigs = {
				Erc20Calls.TRANSFER_SIGNATURE, Erc20Calls.APPROVE_SIGNATURE,
				Erc20Calls.ALLOWANCE_SIGNATURE, Erc20Calls.BALANCE_OF_SIGNATURE,
				Erc20Calls.DEPOSIT_WITH_EXPIRY_SIGNATURE
		};
		String[] pinned = {
				Erc20Calls.TRANSFER_HEX, Erc20Calls.APPROVE_HEX,
				Erc20Calls.ALLOWANCE_HEX, Erc20Calls.BALANCE_OF_HEX,
				Erc20Calls.DEPOSIT_WITH_EXPIRY_HEX
		};
		for (int i = 0; i < sigs.length; i++) {
			byte[] h = sponge(sigs[i].getBytes(StandardCharsets.US_ASCII), 0x01);
			assertEquals(pinned[i], toHex(Arrays.copyOf(h, 4)));
		}
	}
}
