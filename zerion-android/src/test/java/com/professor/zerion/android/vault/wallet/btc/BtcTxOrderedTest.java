package com.professor.zerion.android.vault.wallet.btc;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.Coin;
import org.bitcoinj.core.ECKey;
import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.Utils;
import org.bitcoinj.script.Script;
import org.bitcoinj.script.ScriptBuilder;
import org.bitcoinj.script.ScriptPattern;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class BtcTxOrderedTest {

	private static final String MNEMONIC =
			"abandon abandon abandon abandon abandon abandon abandon abandon "
					+ "abandon abandon abandon about";
	private static final String HASH_LOW =
			"0000000000000000000000000000000000000000000000000000000000000001";
	private static final String HASH_HIGH =
			"0000000000000000000000000000000000000000000000000000000000000002";
	private static final byte[] MEMO = ("=:ETH.ETH:0x0123456789abcdef0123456789"
			+ "abcdef01234567:1234e5/1/0").getBytes(StandardCharsets.US_ASCII);

	private final ECKey first = TestKeys.receiveKey(MNEMONIC, 0, 0);
	private final ECKey second = TestKeys.receiveKey(MNEMONIC, 0, 1);
	private final String vault = TestKeys.address(MNEMONIC, 0, 5);
	private final String vin0 = TestKeys.address(MNEMONIC, 0, 0);

	private List<BtcTx.Input> inputs() {
		return Arrays.asList(
				new BtcTx.Input(HASH_HIGH, 3, 200_000L, first),
				new BtcTx.Input(HASH_LOW, 0, 50_000L, second));
	}

	private List<BtcTx.OrderedOutput> outputs(byte[] memo) {
		return Arrays.asList(
				BtcTx.OrderedOutput.pay(vault, 150_000L),
				BtcTx.OrderedOutput.pay(vin0, 90_000L),
				BtcTx.OrderedOutput.data(memo));
	}

	private static byte[] script(String address) {
		return ScriptBuilder.createOutputScript(
				Address.fromString(BtcKeys.PARAMS, address)).getProgram();
	}

	private Transaction signed(List<BtcTx.Input> ins,
			List<BtcTx.OrderedOutput> outs) {
		String hex = BtcTx.buildAndSignOrderedApproved(ins, outs,
				BtcTx.orderedFingerprint(ins, outs));
		assertNotNull(hex);
		return new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(hex));
	}

	@Test
	public void inputsAndOutputsKeepTheGivenOrderWithTheDataOutputLast() {
		Transaction tx = signed(inputs(), outputs(MEMO));
		assertEquals(2, tx.getInputs().size());
		assertEquals(HASH_HIGH,
				tx.getInput(0).getOutpoint().getHash().toString());
		assertEquals(3, tx.getInput(0).getOutpoint().getIndex());
		assertEquals(HASH_LOW,
				tx.getInput(1).getOutpoint().getHash().toString());
		assertEquals(3, tx.getOutputs().size());
		assertArrayEquals(script(vault),
				tx.getOutput(0).getScriptBytes());
		assertEquals(150_000L, tx.getOutput(0).getValue().value);
		assertArrayEquals(script(vin0), tx.getOutput(1).getScriptBytes());
		assertEquals(90_000L, tx.getOutput(1).getValue().value);
		byte[] expected = new byte[2 + MEMO.length];
		expected[0] = 0x6a;
		expected[1] = (byte) MEMO.length;
		System.arraycopy(MEMO, 0, expected, 2, MEMO.length);
		assertArrayEquals(expected, tx.getOutput(2).getScriptBytes());
		assertEquals(0L, tx.getOutput(2).getValue().value);
		assertTrue(ScriptPattern.isOpReturn(
				tx.getOutput(2).getScriptPubKey()));
	}

	@Test
	public void depositInputsDoNotSignalReplacement() {
		Transaction tx = signed(inputs(), outputs(MEMO));
		assertEquals(2, tx.getVersion());
		assertEquals(0L, tx.getLockTime());
		assertEquals(0xfffffffeL, BtcTx.DEPOSIT_SEQUENCE);
		for (TransactionInput in : tx.getInputs()) {
			assertEquals(BtcTx.DEPOSIT_SEQUENCE, in.getSequenceNumber());
			assertTrue(in.getSequenceNumber() > 0xfffffffdL);
		}
		assertFalse(tx.isOptInFullRBF());
	}

	@Test
	public void everyInputIsCorrectlySigned() {
		Transaction tx = signed(inputs(), outputs(MEMO));
		ECKey[] keys = {first, second};
		long[] values = {200_000L, 50_000L};
		for (int i = 0; i < 2; i++) {
			Script spk = ScriptBuilder.createP2WPKHOutputScript(keys[i]);
			boolean valid;
			try {
				tx.getInput(i).getScriptSig().correctlySpends(tx, i,
						tx.getInput(i).getWitness(), Coin.valueOf(values[i]),
						spk, Script.ALL_VERIFY_FLAGS);
				valid = true;
			} catch (Throwable e) {
				valid = false;
			}
			assertTrue("input " + i, valid);
		}
	}

	@Test
	public void aWrongFingerprintSignsNothing() {
		List<BtcTx.Input> ins = inputs();
		List<BtcTx.OrderedOutput> outs = outputs(MEMO);
		String fp = BtcTx.orderedFingerprint(ins, outs);
		assertNull(BtcTx.buildAndSignOrderedApproved(ins, outs,
				fp.substring(1) + "0"));
		byte[] other = MEMO.clone();
		other[other.length - 1] ^= 1;
		assertNull(BtcTx.buildAndSignOrderedApproved(ins, outputs(other), fp));
		List<BtcTx.OrderedOutput> swapped = Arrays.asList(outs.get(1),
				outs.get(0), outs.get(2));
		assertNull(BtcTx.buildAndSignOrderedApproved(ins, swapped, fp));
		List<BtcTx.Input> reversed = Arrays.asList(ins.get(1), ins.get(0));
		assertNull(BtcTx.buildAndSignOrderedApproved(reversed, outs, fp));
		assertNotNull(BtcTx.buildAndSignOrderedApproved(ins, outs, fp));
	}

	@Test
	public void theFingerprintCoversOrderDataAndAmounts() {
		List<BtcTx.Input> ins = inputs();
		List<BtcTx.OrderedOutput> outs = outputs(MEMO);
		String fp = BtcTx.orderedFingerprint(ins, outs);
		assertEquals(fp, BtcTx.orderedFingerprint(inputs(), outputs(MEMO)));
		assertEquals(64, fp.length());
		assertNotEquals(fp, BtcTx.orderedFingerprint(ins, Arrays.asList(
				outs.get(1), outs.get(0), outs.get(2))));
		assertNotEquals(fp, BtcTx.orderedFingerprint(Arrays.asList(
				ins.get(1), ins.get(0)), outs));
		assertNotEquals(fp, BtcTx.orderedFingerprint(ins, Arrays.asList(
				outs.get(0), outs.get(1),
				BtcTx.OrderedOutput.data(Arrays.copyOf(MEMO, MEMO.length - 1)))));
		assertNotEquals(fp, BtcTx.orderedFingerprint(ins, Arrays.asList(
				BtcTx.OrderedOutput.pay(vault, 150_001L), outs.get(1),
				outs.get(2))));
		assertNotEquals(fp, BtcTx.orderedFingerprint(Arrays.asList(
				new BtcTx.Input(HASH_HIGH, 3, 200_001L, first), ins.get(1)),
				outs));
	}

	@Test
	public void theOrderedFingerprintNeverAuthorizesTheBip69Path() {
		List<BtcTx.Input> ins = inputs();
		List<BtcTx.OrderedOutput> ordered = outputs(MEMO);
		List<BtcTx.Output> plain = Arrays.asList(
				new BtcTx.Output(vault, 150_000L),
				new BtcTx.Output(vin0, 90_000L));
		String orderedFp = BtcTx.orderedFingerprint(ins, ordered);
		assertNotEquals(orderedFp, BtcTx.fingerprint(ins, plain));
		assertNull(BtcTx.buildAndSignApproved(ins, plain, orderedFp));
		assertNull(BtcTx.buildAndSignOrderedApproved(ins, ordered,
				BtcTx.fingerprint(ins, plain)));
	}

	@Test
	public void theOrderedFingerprintUsesTheDepositDomain() throws Exception {
		java.lang.reflect.Field f =
				BtcTx.class.getDeclaredField("FINGERPRINT_ORDERED");
		f.setAccessible(true);
		assertArrayEquals("ZERION:BTC:THORDEPOSIT:v1".getBytes(
				StandardCharsets.US_ASCII), (byte[]) f.get(null));
	}

	@Test
	public void theBip69PathStillSortsInputsAndOutputs() {
		List<BtcTx.Output> plain = Arrays.asList(
				new BtcTx.Output(vault, 150_000L),
				new BtcTx.Output(vin0, 90_000L));
		Transaction tx = new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(
				BtcTx.buildAndSign(inputs(), plain)));
		assertEquals(HASH_LOW,
				tx.getInput(0).getOutpoint().getHash().toString());
		assertEquals(90_000L, tx.getOutput(0).getValue().value);
		assertEquals(150_000L, tx.getOutput(1).getValue().value);
	}

	@Test
	public void eightyBytesOfDataUseAPushdataOneScript() {
		byte[] data = new byte[BtcTx.MAX_DATA_BYTES];
		Arrays.fill(data, (byte) 'm');
		Transaction tx = signed(inputs(), outputs(data));
		byte[] s = tx.getOutput(2).getScriptBytes();
		assertEquals(83, s.length);
		assertEquals(0x6a, s[0] & 0xff);
		assertEquals(0x4c, s[1] & 0xff);
		assertEquals(80, s[2] & 0xff);
		assertArrayEquals(data, Arrays.copyOfRange(s, 3, 83));
		assertEquals(tx.getOutput(2).bitcoinSerialize().length,
				BtcTx.dataOutputVBytes(80));
		assertEquals(signed(inputs(), outputs(MEMO)).getOutput(2)
						.bitcoinSerialize().length,
				BtcTx.dataOutputVBytes(MEMO.length));
	}

	@Test
	public void theSizeEstimateCountsTheDataOutput() {
		List<BtcTx.OrderedOutput> outs = outputs(MEMO);
		assertEquals(11 + 2 * 68 + 31 + 31 + BtcTx.dataOutputVBytes(
				MEMO.length), BtcTx.estimateVBytesOrdered(2, outs));
	}

	@Test
	public void dataOutputsOutsideTwoToEightyBytesAreRefused() {
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.OrderedOutput.data(new byte[81]));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.OrderedOutput.data(new byte[0]));
		for (int b = 0; b < 256; b++) {
			byte[] one = {(byte) b};
			assertThrows(IllegalArgumentException.class,
					() -> BtcTx.OrderedOutput.data(one));
		}
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.dataOutputVBytes(1));
		Transaction tx = signed(inputs(), outputs(new byte[] {1, 2}));
		assertArrayEquals(new byte[] {0x6a, 2, 1, 2},
				tx.getOutput(2).getScriptBytes());
		assertEquals(tx.getOutput(2).bitcoinSerialize().length,
				BtcTx.dataOutputVBytes(2));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.dataOutputVBytes(81));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.dataOutputVBytes(0));
	}

	@Test
	public void theDataOutputKeepsItsOwnCopy() {
		byte[] data = MEMO.clone();
		BtcTx.OrderedOutput o = BtcTx.OrderedOutput.data(data);
		data[0] = 'X';
		assertArrayEquals(MEMO, o.data());
		byte[] out = o.data();
		out[0] = 'Y';
		assertArrayEquals(MEMO, o.data());
		assertTrue(o.isData());
		assertNull(o.address);
		assertEquals(0L, o.valueSat);
		assertFalse(BtcTx.OrderedOutput.pay(vault, 1000L).isData());
		assertNull(BtcTx.OrderedOutput.pay(vault, 1000L).data());
	}

	@Test
	public void onlyTheDepositShapeIsBuilt() {
		List<BtcTx.Input> ins = inputs();
		BtcTx.OrderedOutput data = BtcTx.OrderedOutput.data(MEMO);
		BtcTx.OrderedOutput pay = BtcTx.OrderedOutput.pay(vault, 150_000L);
		BtcTx.OrderedOutput change = BtcTx.OrderedOutput.pay(vin0, 90_000L);
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(pay,
						change)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.buildAndSignOrderedApproved(ins, Arrays.asList(
						pay, change), "00"));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins,
						Collections.singletonList(pay)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(pay, data,
						change)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(data, pay)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(data,
						pay, BtcTx.OrderedOutput.data(MEMO))));
		List<BtcTx.OrderedOutput> ten = new java.util.ArrayList<>();
		for (int i = 0; i < BtcTx.MAX_ORDERED_OUTPUTS - 1; i++) {
			ten.add(BtcTx.OrderedOutput.pay(TestKeys.address(MNEMONIC, 0,
					10 + i), 1_000L));
		}
		ten.add(data);
		assertEquals(10, ten.size());
		assertNotNull(BtcTx.orderedFingerprint(ins, ten));
		List<BtcTx.OrderedOutput> eleven = new java.util.ArrayList<>(
				ten.subList(0, ten.size() - 1));
		eleven.add(BtcTx.OrderedOutput.pay(vin0, 1_000L));
		eleven.add(data);
		assertEquals(11, eleven.size());
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, eleven));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(pay, data,
						BtcTx.OrderedOutput.data(MEMO))));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins,
						Collections.singletonList(data)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Collections.emptyList()));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(Collections.emptyList(),
						Arrays.asList(pay, data)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(
						BtcTx.OrderedOutput.pay(vault, 293L), data)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.orderedFingerprint(Arrays.asList(ins.get(0),
						ins.get(0)), Arrays.asList(pay, data)));
		assertThrows(RuntimeException.class,
				() -> BtcTx.orderedFingerprint(ins, Arrays.asList(
						BtcTx.OrderedOutput.pay("not-an-address", 150_000L),
						data)));
		assertThrows(IllegalArgumentException.class,
				() -> BtcTx.buildAndSignOrderedApproved(ins, Arrays.asList(
						pay, data, BtcTx.OrderedOutput.data(MEMO)), "00"));
		assertNotNull(BtcTx.orderedFingerprint(ins, Arrays.asList(
				BtcTx.OrderedOutput.pay(vault, 294L), data)));
	}
}
