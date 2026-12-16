package com.professor.zerion.android.vault.wallet.eth;

import org.json.JSONObject;
import org.junit.Test;

import java.math.BigInteger;
import java.util.Map;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.concat;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthTxTest {

	private static final String[] TT_REFUSED = {
			"GasLimitPriceProductOverflow",
			"GasLimitPriceProductPlusOneOverflow",
			"maxFeePerGas00prefix",
			"maxFeePerGas32BytesValue",
			"maxFeePerGasOverflow",
			"maxPriorityFeePerGas00prefix",
			"maxPriorityFeePerGasOverflow",
			"maxPriorityFeePerGass32BytesValue"
	};

	private static EthTx web3jTx(Map<String, String> v) {
		return EthTx.forChain(Long.parseLong(v.get("chainId")),
				new BigInteger(v.get("nonce")),
				new BigInteger(v.get("maxPriorityFeePerGas")),
				new BigInteger(v.get("maxFeePerGas")),
				new BigInteger(v.get("gasLimit")),
				EthAddress.parse(v.get("to")),
				new BigInteger(v.get("value")), new byte[0]);
	}

	private static byte[] firstPrinciplesUnsigned() {
		byte[] chainId = {(byte) 0x82, 0x06, 0x17};
		byte[] nonce = {(byte) 0x80};
		byte[] tip = {(byte) 0x82, 0x16, 0x2e};
		byte[] maxFee = {(byte) 0x83, 0x10, (byte) 0xc8, (byte) 0xe0};
		byte[] gas = {(byte) 0x82, 0x75, 0x30};
		byte[] to = concat(new byte[] {(byte) (0x80 + 20)},
				hex("627306090abab3a6e1400e9345bc60c78a8bef57"));
		byte[] value = {0x7b};
		byte[] data = {(byte) 0x80};
		byte[] accessList = {(byte) 0xc0};
		byte[] payload = concat(chainId, nonce, tip, maxFee, gas, to, value,
				data, accessList);
		assertTrue(payload.length <= 55);
		return concat(new byte[] {0x02, (byte) (0xc0 + payload.length)},
				payload);
	}

	private static byte[] firstPrinciplesSigned(int y, BigInteger r,
			BigInteger s) {
		byte[] unsigned = firstPrinciplesUnsigned();
		byte[] fields = new byte[unsigned.length - 2];
		System.arraycopy(unsigned, 2, fields, 0, fields.length);
		byte[] yb = y == 0 ? new byte[] {(byte) 0x80} : new byte[] {(byte) y};
		byte[] rb = concat(new byte[] {(byte) 0xa0}, EthSigner.toFixed(r));
		byte[] sb = concat(new byte[] {(byte) 0xa0}, EthSigner.toFixed(s));
		assertEquals(32, r.toByteArray().length - (r.toByteArray()[0] == 0 ? 1 : 0));
		assertEquals(32, s.toByteArray().length - (s.toByteArray()[0] == 0 ? 1 : 0));
		byte[] payload = concat(fields, yb, rb, sb);
		int len = payload.length;
		assertTrue(len > 55 && len < 256);
		return concat(new byte[] {0x02, (byte) 0xf8, (byte) len}, payload);
	}

	@Test
	public void eip1559VectorEncodesSignsAndDecodes() throws Exception {
		Map<String, String> v = EthVectors.properties("eip1559-web3j-vector.txt");
		EthTx tx = web3jTx(v);
		assertArrayEquals(firstPrinciplesUnsigned(), tx.unsignedPayload());
		assertArrayEquals(Keccak.hash(firstPrinciplesUnsigned()),
				tx.signingHash());
		byte[] key = hex(v.get("privateKey"));
		EthTx.Signed signed = tx.sign(key);
		byte[] expected = hex(v.get("signedTx"));
		assertEquals(toHex(expected), toHex(signed.encoded()));
		EthSigner.Signature sig = signed.signature();
		assertArrayEquals(expected,
				firstPrinciplesSigned(sig.yParity(), sig.r(), sig.s()));

		EthTx.Signed decoded = EthTx.decodeSignedAnyChain(expected);
		assertTrue(decoded.tx().sameFields(tx));
		assertEquals(sig, decoded.signature());
		assertEquals(EthSigner.address(key), decoded.recoverSender());
		assertArrayEquals(Keccak.hash(expected), decoded.hash());
		assertEquals("74b21cb3dc711292a4946fbd95fcfd3b4a571ee5bcfbd6a60c6891cf37cac78f",
				toHex(decoded.hash()));
	}

	@Test
	public void productionDecoderRefusesOtherChains() throws Exception {
		Map<String, String> v = EthVectors.properties("eip1559-web3j-vector.txt");
		try {
			EthTx.decodeSigned(hex(v.get("signedTx")));
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void mainnetFactoryUsesChainIdOne() throws Exception {
		EthTx tx = EthTx.mainnet(BigInteger.valueOf(7),
				BigInteger.valueOf(2_000_000_000L),
				BigInteger.valueOf(40_000_000_000L), BigInteger.valueOf(21000),
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"),
				new BigInteger("1000000000000000000"), new byte[0]);
		assertEquals(1L, tx.chainId());
		assertEquals(0x02, tx.unsignedPayload()[0]);
		byte[] key = hex(
				"4646464646464646464646464646464646464646464646464646464646464646");
		EthTx.Signed s = tx.sign(key);
		EthTx.Signed back = EthTx.decodeSigned(s.encoded());
		assertTrue(back.tx().sameFields(tx));
		assertEquals(EthSigner.address(key), back.recoverSender());
		assertEquals(new BigInteger("840000000000000"), tx.maxFeeTotal());
	}

	@Test
	public void ttEip1559CasesDecodeOrAreRefused() throws Exception {
		JSONObject ok = new JSONObject(EthVectors.text(
				"ttEIP1559/GasLimitPriceProductOverflowtMinusOne.json"))
				.getJSONObject("GasLimitPriceProductOverflowtMinusOne");
		JSONObject result = ok.getJSONObject("result").getJSONObject("Prague");
		byte[] raw = hex(ok.getString("txbytes"));
		EthTx.Signed s = EthTx.decodeSigned(raw);
		assertEquals(result.getString("hash"), "0x" + toHex(s.hash()));
		EthAddress sender = s.recoverSender();
		assertNotNull(sender);
		assertEquals(result.getString("sender"), sender.toLowerHex());
		assertArrayEquals(raw, s.encoded());

		for (String name : TT_REFUSED) {
			JSONObject file = new JSONObject(EthVectors.text(
					"ttEIP1559/" + name + ".json"));
			assertEquals(name, 1, file.length());
			JSONObject c = file.getJSONObject(file.keys().next());
			assertTrue(name, c.getJSONObject("result").getJSONObject("Prague")
					.has("exception"));
			try {
				EthTx.decodeSigned(hex(c.getString("txbytes")));
				fail(name);
			} catch (EthDecodeException expected) {
			}
		}
	}

	@Test
	public void decoderRefusesMalformedEnvelopes() throws Exception {
		byte[] key = hex(
				"4646464646464646464646464646464646464646464646464646464646464646");
		EthTx tx = EthTx.mainnet(BigInteger.ONE, BigInteger.ONE,
				BigInteger.TEN, BigInteger.valueOf(21000),
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"),
				BigInteger.ONE, new byte[] {1, 2, 3});
		byte[] good = tx.sign(key).encoded();
		EthTx.decodeSigned(good);

		byte[] wrongType = good.clone();
		wrongType[0] = 0x01;
		refused(wrongType);
		refused(concat(good, new byte[] {0}));
		refused(new byte[] {0x02});
		refused(new byte[0]);

		byte[] items = Rlp.encodeList(
				Rlp.encodeUint(1), Rlp.encodeUint(1), Rlp.encodeUint(1),
				Rlp.encodeUint(10), Rlp.encodeUint(21000), Rlp.encodeBytes(new byte[0]),
				Rlp.encodeUint(1), Rlp.encodeBytes(new byte[0]), Rlp.encodeList(),
				Rlp.encodeUint(0), Rlp.encodeUint(1), Rlp.encodeUint(1));
		refused(concat(new byte[] {2}, items));

		byte[] accessList = Rlp.encodeList(Rlp.encodeList(
				Rlp.encodeBytes(new byte[20]), Rlp.encodeList()));
		byte[] withAccess = Rlp.encodeList(
				Rlp.encodeUint(1), Rlp.encodeUint(1), Rlp.encodeUint(1),
				Rlp.encodeUint(10), Rlp.encodeUint(21000),
				Rlp.encodeBytes(new byte[20]), Rlp.encodeUint(1),
				Rlp.encodeBytes(new byte[0]), accessList, Rlp.encodeUint(0),
				Rlp.encodeUint(1), Rlp.encodeUint(1));
		refused(concat(new byte[] {2}, withAccess));

		byte[] parity2 = Rlp.encodeList(
				Rlp.encodeUint(1), Rlp.encodeUint(1), Rlp.encodeUint(1),
				Rlp.encodeUint(10), Rlp.encodeUint(21000),
				Rlp.encodeBytes(new byte[20]), Rlp.encodeUint(1),
				Rlp.encodeBytes(new byte[0]), Rlp.encodeList(), Rlp.encodeUint(2),
				Rlp.encodeUint(1), Rlp.encodeUint(1));
		refused(concat(new byte[] {2}, parity2));

		EthTx.Signed s = tx.sign(key);
		EthSigner.Signature sig = s.signature();
		byte[] highS = Rlp.encodeList(
				Rlp.encodeUint(1), Rlp.encodeUint(1), Rlp.encodeUint(1),
				Rlp.encodeUint(10), Rlp.encodeUint(21000),
				Rlp.encodeBytes(tx.to().bytes()), Rlp.encodeUint(1),
				Rlp.encodeBytes(tx.data()), Rlp.encodeList(),
				Rlp.encodeUint(1 - sig.yParity()), Rlp.encodeUint(sig.r()),
				Rlp.encodeUint(EthSigner.N.subtract(sig.s())));
		refused(concat(new byte[] {2}, highS));
	}

	private static void refused(byte[] raw) {
		try {
			EthTx.decodeSigned(raw);
			fail(toHex(raw));
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void constructorRefusesBadFields() {
		EthAddress to =
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
		BigInteger one = BigInteger.ONE;
		BigInteger gas = BigInteger.valueOf(21000);
		BigInteger neg = BigInteger.ONE.negate();
		BigInteger over = BigInteger.ONE.shiftLeft(256);
		Runnable[] bad = {
				() -> EthTx.mainnet(neg, one, one, gas, to, one, new byte[0]),
				() -> EthTx.mainnet(EthTx.MAX_NONCE.add(one), one, one, gas, to,
						one, new byte[0]),
				() -> EthTx.mainnet(one, BigInteger.TEN, one, gas, to, one,
						new byte[0]),
				() -> EthTx.mainnet(one, one, over, gas, to, one, new byte[0]),
				() -> EthTx.mainnet(one, one, one, gas, to, over, new byte[0]),
				() -> EthTx.mainnet(one, one, one, gas, to, neg, new byte[0]),
				() -> EthTx.mainnet(one, one, EthTx.MAX_UINT256, gas, to, one,
						new byte[0]),
				() -> EthTx.mainnet(one, one, one, gas, to, one,
						new byte[EthTx.MAX_DATA + 1]),
				() -> EthTx.forChain(0, one, one, one, gas, to, one, new byte[0])
		};
		for (int i = 0; i < bad.length; i++) {
			try {
				bad[i].run();
				fail("case " + i);
			} catch (IllegalArgumentException expected) {
			}
		}
	}

	@Test
	public void dataIsCopiedInAndOut() {
		byte[] data = {1, 2, 3};
		EthTx tx = EthTx.mainnet(BigInteger.ONE, BigInteger.ONE,
				BigInteger.ONE, BigInteger.valueOf(60000),
				EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed"),
				BigInteger.ZERO, data);
		data[0] = 9;
		assertEquals(1, tx.data()[0]);
		tx.data()[1] = 9;
		assertEquals(2, tx.data()[1]);
	}
}
