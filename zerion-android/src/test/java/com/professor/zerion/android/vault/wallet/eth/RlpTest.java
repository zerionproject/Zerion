package com.professor.zerion.android.vault.wallet.eth;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class RlpTest {

	private static byte[] encode(Object in) throws Exception {
		if (in instanceof JSONArray) {
			JSONArray a = (JSONArray) in;
			List<byte[]> items = new ArrayList<>();
			for (int i = 0; i < a.length(); i++) items.add(encode(a.get(i)));
			return Rlp.encodeList(items);
		}
		if (in instanceof Number) {
			return Rlp.encodeUint(new BigInteger(in.toString()));
		}
		String s = (String) in;
		if (s.startsWith("#")) return Rlp.encodeUint(new BigInteger(s.substring(1)));
		return Rlp.encodeBytes(chars(s));
	}

	private static byte[] chars(String s) {
		byte[] out = new byte[s.length()];
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			assertTrue(c < 0x100);
			out[i] = (byte) c;
		}
		return out;
	}

	private static void assertMatches(String name, Object in,
			RlpStrictDecoder.Item item) throws Exception {
		if (in instanceof JSONArray) {
			JSONArray a = (JSONArray) in;
			assertTrue(name, item.isList());
			assertEquals(name, a.length(), item.items().size());
			for (int i = 0; i < a.length(); i++) {
				assertMatches(name, a.get(i), item.items().get(i));
			}
			return;
		}
		assertFalse(name, item.isList());
		if (in instanceof Number) {
			assertEquals(name, new BigInteger(in.toString()), item.uint(32));
			return;
		}
		String s = (String) in;
		if (s.startsWith("#")) {
			BigInteger v = new BigInteger(s.substring(1));
			assertArrayEquals(name, Rlp.uintBytes(v), item.bytes());
			if (item.byteLength() <= 32) assertEquals(name, v, item.uint(32));
			return;
		}
		assertArrayEquals(name, chars(s), item.bytes());
	}

	@Test
	public void everyValidCaseEncodesAndDecodes() throws Exception {
		JSONObject cases = new JSONObject(EthVectors.text("rlp/rlptest.json"));
		int n = 0;
		for (Iterator<String> it = cases.keys(); it.hasNext(); ) {
			String name = it.next();
			JSONObject c = cases.getJSONObject(name);
			Object in = c.get("in");
			byte[] out = hex(c.getString("out"));
			assertEquals(name, toHex(out), toHex(encode(in)));
			assertMatches(name, in, RlpStrictDecoder.decode(out));
			n++;
		}
		assertEquals(28, n);
	}

	@Test
	public void everyInvalidCaseIsRefused() throws Exception {
		JSONObject cases =
				new JSONObject(EthVectors.text("rlp/invalidRLPTest.json"));
		int n = 0;
		for (Iterator<String> it = cases.keys(); it.hasNext(); ) {
			String name = it.next();
			JSONObject c = cases.getJSONObject(name);
			assertEquals(name, "INVALID", c.getString("in"));
			byte[] out = hex(c.getString("out"));
			try {
				RlpStrictDecoder.decode(out);
				fail(name);
			} catch (EthDecodeException expected) {
				n++;
			}
		}
		assertEquals(26, n);
	}

	private static String repeat(String s, int n) {
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < n; i++) sb.append(s);
		return sb.toString();
	}

	private static void refused(String hexInput) {
		try {
			RlpStrictDecoder.decode(hex(hexInput));
			fail(hexInput);
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void refusesNonCanonicalAndTrailingInput() {
		refused("8100");
		refused("817f");
		refused("b800");
		refused("b80100");
		refused("b837" + repeat("00", 55));
		refused("f800");
		refused("f837" + repeat("80", 55));
		refused("8080");
		refused("c0c0");
		refused("c28080ff");
		refused("bc0000000000");
	}

	@Test
	public void refusesTooDeepNesting() {
		String deep = buildNested(RlpStrictDecoder.MAX_DEPTH + 2);
		refused(deep);
		String ok = buildNested(RlpStrictDecoder.MAX_DEPTH);
		try {
			RlpStrictDecoder.decode(hex(ok));
		} catch (EthDecodeException e) {
			fail(e.getMessage());
		}
	}

	@Test
	public void depthBoundaryIsExact() throws Exception {
		RlpStrictDecoder.decode(hex(buildNested(RlpStrictDecoder.MAX_DEPTH)));
		refused(buildNested(RlpStrictDecoder.MAX_DEPTH + 1));
		assertEquals(33, RlpStrictDecoder.MAX_DEPTH + 1);
	}

	@Test
	public void itemCountIsCapped() throws Exception {
		byte[] atCap = manySingleBytes(RlpStrictDecoder.MAX_ITEMS - 1);
		assertEquals(RlpStrictDecoder.MAX_ITEMS - 1,
				RlpStrictDecoder.decode(atCap).items().size());
		refused(toHex(manySingleBytes(RlpStrictDecoder.MAX_ITEMS)));
		refused(toHex(manySingleBytes(1_000_000)));
	}

	@Test
	public void signedDecoderRefusesOversizedInputBeforeDecoding() {
		byte[] big = new byte[EthTx.MAX_SIGNED + 1];
		big[0] = EthTx.TYPE;
		try {
			EthTx.decodeSigned(big);
			fail();
		} catch (EthDecodeException e) {
			assertEquals("size", e.getMessage());
		}
	}

	private static byte[] manySingleBytes(int count) {
		byte[][] items = new byte[count][];
		for (int i = 0; i < count; i++) items[i] = new byte[] {0x01};
		return Rlp.encodeList(items);
	}

	private static String buildNested(int depth) {
		byte[] cur = Rlp.encodeList();
		for (int i = 0; i < depth; i++) cur = Rlp.encodeList(cur);
		return toHex(cur);
	}

	@Test
	public void uintRefusesLeadingZerosAndOversize() throws Exception {
		RlpStrictDecoder.Item zeroLed = RlpStrictDecoder.decode(hex("820001"));
		try {
			zeroLed.uint(32);
			fail();
		} catch (EthDecodeException expected) {
		}
		RlpStrictDecoder.Item big = RlpStrictDecoder.decode(
				hex("a1" + "01" + repeat("00", 32)));
		try {
			big.uint(32);
			fail();
		} catch (EthDecodeException expected) {
		}
		assertEquals(BigInteger.ZERO, RlpStrictDecoder.decode(hex("80")).uint(1));
		try {
			RlpStrictDecoder.decode(hex("00")).uint(1);
			fail();
		} catch (EthDecodeException expected) {
		}
	}

	@Test
	public void longFormsRoundTrip() throws Exception {
		byte[] payload = new byte[1024];
		for (int i = 0; i < payload.length; i++) payload[i] = (byte) i;
		byte[] enc = Rlp.encodeBytes(payload);
		assertEquals("b90400", toHex(enc).substring(0, 6));
		assertArrayEquals(payload, RlpStrictDecoder.decode(enc).bytes());
		byte[][] items = new byte[60][];
		for (int i = 0; i < items.length; i++) items[i] = Rlp.encodeUint(i);
		byte[] list = Rlp.encodeList(items);
		assertEquals("f83c", toHex(list).substring(0, 4));
		assertEquals(60, RlpStrictDecoder.decode(list).items().size());
	}

	@Test(expected = IllegalArgumentException.class)
	public void encoderRefusesNegative() {
		Rlp.encodeUint(BigInteger.ONE.negate());
	}
}
