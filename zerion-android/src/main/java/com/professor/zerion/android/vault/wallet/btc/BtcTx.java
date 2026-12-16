package com.professor.zerion.android.vault.wallet.btc;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.Coin;
import org.bitcoinj.core.ECKey;
import org.bitcoinj.core.NetworkParameters;
import org.bitcoinj.core.Sha256Hash;
import org.bitcoinj.core.Transaction;
import org.bitcoinj.core.TransactionInput;
import org.bitcoinj.core.TransactionOutPoint;
import org.bitcoinj.core.TransactionOutput;
import org.bitcoinj.core.TransactionWitness;
import org.bitcoinj.core.Utils;
import org.bitcoinj.crypto.TransactionSignature;
import org.bitcoinj.script.Script;
import org.bitcoinj.script.ScriptBuilder;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.List;

@NotNullByDefault
public final class BtcTx {

	public static final class Input {
		public final String txHash;
		public final int txPos;
		public final long valueSat;
		public final ECKey key;

		public Input(String txHash, int txPos, long valueSat, ECKey key) {
			this.txHash = txHash;
			this.txPos = txPos;
			this.valueSat = valueSat;
			this.key = key;
		}
	}

	public static final class Output {
		public final String address;
		public final long valueSat;

		public Output(String address, long valueSat) {
			this.address = address;
			this.valueSat = valueSat;
		}
	}

	public static final class OrderedOutput {
		@javax.annotation.Nullable
		public final String address;
		public final long valueSat;
		@javax.annotation.Nullable
		private final byte[] data;

		private OrderedOutput(@javax.annotation.Nullable String address,
				long valueSat, @javax.annotation.Nullable byte[] data) {
			this.address = address;
			this.valueSat = valueSat;
			this.data = data;
		}

		public static OrderedOutput pay(String address, long valueSat) {
			return new OrderedOutput(address, valueSat, null);
		}

		public static OrderedOutput data(byte[] data) {
			if (data.length < MIN_DATA_BYTES || data.length > MAX_DATA_BYTES) {
				throw new IllegalArgumentException("data output size");
			}
			return new OrderedOutput(null, 0L, data.clone());
		}

		public boolean isData() {
			return data != null;
		}

		@javax.annotation.Nullable
		public byte[] data() {
			return data == null ? null : data.clone();
		}
	}

	public static final int MIN_DATA_BYTES = 2;
	public static final int MAX_DATA_BYTES = 80;
	public static final int MAX_ORDERED_OUTPUTS = 10;
	private static final long RBF_SEQUENCE = 0xfffffffdL;
	public static final long DEPOSIT_SEQUENCE = 0xfffffffeL;
	private static final int TAPROOT_SIGHASH_DEFAULT = 0;
	private static final byte[] FINGERPRINT_P2WPKH = "zerion-btc-p2wpkh-v1"
			.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
	private static final byte[] FINGERPRINT_P2TR = "zerion-btc-p2tr-key-v1"
			.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
	private static final byte[] FINGERPRINT_ORDERED =
			"ZERION:BTC:THORDEPOSIT:v1"
					.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
	private static final java.security.SecureRandom AUX_RANDOM =
			new java.security.SecureRandom();

	private BtcTx() {
	}

	public static int estimateVBytes(int numInputs, int numOutputs) {
		return 11 + numInputs * 68 + numOutputs * 31;
	}

	public static final int CHANGE_OUTPUT_VBYTES = 31;

	public static int estimateVBytes(int numInputs, List<Output> outputs) {
		int size = 11 + numInputs * 68;
		for (Output o : outputs) size += outputVBytes(o.address);
		return size;
	}

	public static int dataOutputVBytes(int dataLength) {
		if (dataLength < MIN_DATA_BYTES || dataLength > MAX_DATA_BYTES) {
			throw new IllegalArgumentException("data output size");
		}
		int script = 1 + (dataLength > 75 ? 2 : 1) + dataLength;
		return 8 + 1 + script;
	}

	public static int estimateVBytesOrdered(int numInputs,
			List<OrderedOutput> outputs) {
		int size = 11 + numInputs * 68;
		for (OrderedOutput o : outputs) {
			size += o.data != null ? dataOutputVBytes(o.data.length)
					: outputVBytes(o.address);
		}
		return size;
	}

	public static int outputVBytes(String address) {
		Script.ScriptType type = scriptTypeOf(address);
		if (type == Script.ScriptType.P2PKH) return 34;
		if (type == Script.ScriptType.P2SH) return 32;
		if (type == Script.ScriptType.P2WPKH) return 31;
		return 43;
	}

	public static long dustThresholdSat(String address) {
		Script.ScriptType type = scriptTypeOf(address);
		if (type == Script.ScriptType.P2WPKH) return 294L;
		if (type == Script.ScriptType.P2WSH
				|| type == Script.ScriptType.P2TR) return 330L;
		if (type == Script.ScriptType.P2SH) return 540L;
		return 546L;
	}

	@javax.annotation.Nullable
	private static Script.ScriptType scriptTypeOf(String address) {
		try {
			return Address.fromString(BtcKeys.PARAMS, address.trim())
					.getOutputScriptType();
		} catch (RuntimeException unknownType) {
			return null;
		}
	}

	public static String buildAndSign(List<Input> inputs, List<Output> outputs) {
		List<Input> ins = sortedInputs(inputs);
		return sign(unsigned(ins, outputs), ins);
	}

	@javax.annotation.Nullable
	static String buildAndSignApproved(List<Input> inputs, List<Output> outputs,
			String approvedFingerprint) {
		List<Input> ins = sortedInputs(inputs);
		Transaction tx = unsigned(ins, outputs);
		if (!fingerprint(tx, ins).equals(approvedFingerprint)) {
			return null;
		}
		return sign(tx, ins);
	}

	static String fingerprint(List<Input> inputs, List<Output> outputs) {
		List<Input> ins = sortedInputs(inputs);
		return fingerprint(unsigned(ins, outputs), ins);
	}

	public static String orderedFingerprint(List<Input> inputs,
			List<OrderedOutput> outputs) {
		Transaction tx = unsignedOrdered(inputs, outputs);
		return orderedFingerprint(tx, inputs);
	}

	@javax.annotation.Nullable
	public static String buildAndSignOrderedApproved(List<Input> inputs,
			List<OrderedOutput> outputs, String approvedFingerprint) {
		Transaction tx = unsignedOrdered(inputs, outputs);
		if (!orderedFingerprint(tx, inputs).equals(approvedFingerprint)) {
			return null;
		}
		return sign(tx, inputs);
	}

	private static Transaction unsignedOrdered(List<Input> inputs,
			List<OrderedOutput> outputs) {
		int last = outputs.size() - 1;
		if (inputs.isEmpty() || outputs.size() < 2
				|| outputs.size() > MAX_ORDERED_OUTPUTS
				|| outputs.get(0).data != null
				|| outputs.get(last).data == null) {
			throw new IllegalArgumentException("not a deposit shape");
		}
		java.util.Set<String> outpoints = new java.util.HashSet<>();
		for (Input in : inputs) {
			String key = in.txHash.toLowerCase(java.util.Locale.ROOT) + ":"
					+ in.txPos;
			if (in.valueSat <= 0 || in.txPos < 0 || !outpoints.add(key)) {
				throw new IllegalArgumentException("invalid input");
			}
		}
		NetworkParameters params = BtcKeys.PARAMS;
		Transaction tx = new Transaction(params);
		tx.setVersion(2);
		for (int i = 0; i <= last; i++) {
			OrderedOutput o = outputs.get(i);
			if (o.data != null) {
				if (i != last) {
					throw new IllegalArgumentException("data output not last");
				}
				tx.addOutput(new TransactionOutput(params, tx, Coin.ZERO,
						ScriptBuilder.createOpReturnScript(o.data)
								.getProgram()));
			} else {
				String address = o.address;
				if (address == null
						|| o.valueSat < dustThresholdSat(address)) {
					throw new IllegalArgumentException("invalid output");
				}
				tx.addOutput(Coin.valueOf(o.valueSat),
						Address.fromString(params, address));
			}
		}
		for (Input in : inputs) {
			TransactionOutPoint outPoint = new TransactionOutPoint(params,
					in.txPos, Sha256Hash.wrap(in.txHash));
			TransactionInput ti = new TransactionInput(params, tx, new byte[0],
					outPoint, Coin.valueOf(in.valueSat));
			ti.setSequenceNumber(DEPOSIT_SEQUENCE);
			tx.addInput(ti);
		}
		return tx;
	}

	public static String orderedTxid(List<Input> inputs,
			List<OrderedOutput> outputs) {
		return unsignedOrdered(inputs, outputs).getTxId().toString();
	}

	public static boolean carriesData(String rawHex) {
		try {
			Transaction tx = new Transaction(BtcKeys.PARAMS,
					Utils.HEX.decode(rawHex));
			for (TransactionOutput o : tx.getOutputs()) {
				if (org.bitcoinj.script.ScriptPattern.isOpReturn(
						o.getScriptPubKey())) {
					return true;
				}
			}
			return false;
		} catch (RuntimeException unreadable) {
			return true;
		}
	}

	public static int outputCount(String rawHex) {
		try {
			return new Transaction(BtcKeys.PARAMS, Utils.HEX.decode(rawHex))
					.getOutputs().size();
		} catch (RuntimeException unreadable) {
			return 0;
		}
	}

	private static String orderedFingerprint(Transaction tx, List<Input> ins) {
		java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
		writeField(b, FINGERPRINT_ORDERED);
		writeField(b, tx.bitcoinSerialize());
		for (Input in : ins) {
			writeAmount(b, in.valueSat);
			writeField(b, ScriptBuilder.createP2PKHOutputScript(in.key)
					.getProgram());
		}
		b.write(Transaction.SigHash.ALL.byteValue());
		return TlsTrust.sha256Hex(b.toByteArray());
	}

	static List<Input> sortedInputs(List<Input> inputs) {
		List<Input> ins = new java.util.ArrayList<>(inputs);
		ins.sort(BtcTx::compareInputsBip69);
		return ins;
	}

	private static Transaction unsigned(List<Input> ins, List<Output> outputs) {
		NetworkParameters params = BtcKeys.PARAMS;
		List<Output> outs = new java.util.ArrayList<>(outputs);
		outs.sort((a, b) -> compareOutputsBip69(params, a, b));
		Transaction tx = new Transaction(params);
		tx.setVersion(2);
		for (Output o : outs) {
			tx.addOutput(Coin.valueOf(o.valueSat),
					Address.fromString(params, o.address));
		}
		for (Input in : ins) {
			TransactionOutPoint outPoint = new TransactionOutPoint(params,
					in.txPos, Sha256Hash.wrap(in.txHash));
			TransactionInput ti = new TransactionInput(params, tx, new byte[0],
					outPoint, Coin.valueOf(in.valueSat));
			ti.setSequenceNumber(RBF_SEQUENCE);
			tx.addInput(ti);
		}
		return tx;
	}

	private static String sign(Transaction tx, List<Input> ins) {
		for (int i = 0; i < ins.size(); i++) {
			Input in = ins.get(i);
			Script scriptCode = ScriptBuilder.createP2PKHOutputScript(in.key);
			TransactionSignature sig = tx.calculateWitnessSignature(i, in.key,
					scriptCode, Coin.valueOf(in.valueSat),
					Transaction.SigHash.ALL, false);
			tx.getInput(i).setWitness(TransactionWitness.redeemP2WPKH(sig, in.key));
		}
		return Utils.HEX.encode(tx.bitcoinSerialize());
	}

	private static String fingerprint(Transaction tx, List<Input> ins) {
		java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
		writeField(b, FINGERPRINT_P2WPKH);
		writeField(b, tx.bitcoinSerialize());
		for (Input in : ins) {
			writeAmount(b, in.valueSat);
			writeField(b, ScriptBuilder.createP2PKHOutputScript(in.key)
					.getProgram());
		}
		b.write(Transaction.SigHash.ALL.byteValue());
		return TlsTrust.sha256Hex(b.toByteArray());
	}

	private static String taprootFingerprint(Transaction tx,
			List<TaprootInput> ins) {
		java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
		writeField(b, FINGERPRINT_P2TR);
		writeField(b, tx.bitcoinSerialize());
		for (TaprootInput in : ins) {
			writeAmount(b, in.valueSat);
			writeField(b, in.scriptPubKey);
		}
		b.write(TAPROOT_SIGHASH_DEFAULT);
		return TlsTrust.sha256Hex(b.toByteArray());
	}

	static void writeField(java.io.ByteArrayOutputStream b,
			byte[] field) {
		writeAmount(b, field.length);
		b.write(field, 0, field.length);
	}

	static void writeAmount(java.io.ByteArrayOutputStream b,
			long value) {
		for (int i = 0; i < 8; i++) {
			b.write((int) (value >>> (8 * i)) & 0xff);
		}
	}

	private static int compareInputsBip69(Input a, Input b) {
		int c = compareUnsigned(Utils.HEX.decode(a.txHash),
				Utils.HEX.decode(b.txHash));
		return c != 0 ? c : Integer.compare(a.txPos, b.txPos);
	}

	private static int compareOutputsBip69(NetworkParameters params, Output a,
			Output b) {
		int c = Long.compare(a.valueSat, b.valueSat);
		if (c != 0) {
			return c;
		}
		return compareUnsigned(scriptOf(params, a.address),
				scriptOf(params, b.address));
	}

	private static byte[] scriptOf(NetworkParameters params, String address) {
		return ScriptBuilder.createOutputScript(
				Address.fromString(params, address)).getProgram();
	}

	private static int compareUnsigned(byte[] a, byte[] b) {
		int n = Math.min(a.length, b.length);
		for (int i = 0; i < n; i++) {
			int x = (a[i] & 0xff) - (b[i] & 0xff);
			if (x != 0) {
				return x;
			}
		}
		return a.length - b.length;
	}

	public static final class TaprootInput {
		public final String txHash;
		public final int txPos;
		public final long valueSat;
		public final byte[] scriptPubKey;
		public final java.math.BigInteger privKey;

		public TaprootInput(String txHash, int txPos, long valueSat,
				byte[] scriptPubKey, java.math.BigInteger privKey) {
			this.txHash = txHash;
			this.txPos = txPos;
			this.valueSat = valueSat;
			this.scriptPubKey = scriptPubKey;
			this.privKey = privKey;
		}
	}

	public static String buildAndSignTaproot(List<TaprootInput> inputs,
			List<Output> outputs) {
		List<TaprootInput> tin = sortedTaproot(inputs);
		return signTaproot(unsignedTaproot(tin, outputs), tin);
	}

	@javax.annotation.Nullable
	static String buildAndSignTaprootApproved(List<TaprootInput> inputs,
			List<Output> outputs, String approvedFingerprint) {
		List<TaprootInput> tin = sortedTaproot(inputs);
		Transaction tx = unsignedTaproot(tin, outputs);
		if (!taprootFingerprint(tx, tin).equals(approvedFingerprint)) {
			return null;
		}
		return signTaproot(tx, tin);
	}

	static String taprootFingerprint(List<TaprootInput> inputs,
			List<Output> outputs) {
		List<TaprootInput> tin = sortedTaproot(inputs);
		return taprootFingerprint(unsignedTaproot(tin, outputs), tin);
	}

	private static List<TaprootInput> sortedTaproot(
			List<TaprootInput> inputs) {
		List<TaprootInput> tin = new java.util.ArrayList<>(inputs);
		tin.sort((a, b) -> {
			int c = compareUnsigned(Utils.HEX.decode(a.txHash),
					Utils.HEX.decode(b.txHash));
			return c != 0 ? c : Integer.compare(a.txPos, b.txPos);
		});
		return tin;
	}

	private static Transaction unsignedTaproot(List<TaprootInput> inputs,
			List<Output> outputs) {
		NetworkParameters params = BtcKeys.PARAMS;
		List<Output> outs = new java.util.ArrayList<>(outputs);
		outs.sort((a, b) -> compareOutputsBip69(params, a, b));
		Transaction tx = new Transaction(params);
		tx.setVersion(2);
		for (Output o : outs) {
			tx.addOutput(Coin.valueOf(o.valueSat),
					Address.fromString(params, o.address));
		}
		for (TaprootInput in : inputs) {
			TransactionOutPoint outPoint = new TransactionOutPoint(params,
					in.txPos, Sha256Hash.wrap(in.txHash));
			TransactionInput ti = new TransactionInput(params, tx, new byte[0],
					outPoint, Coin.valueOf(in.valueSat));
			ti.setSequenceNumber(RBF_SEQUENCE);
			tx.addInput(ti);
		}
		return tx;
	}

	private static String signTaproot(Transaction tx,
			List<TaprootInput> inputs) {
		java.util.List<TaprootSign.Prevout> prevouts =
				new java.util.ArrayList<>();
		for (TaprootInput in : inputs) {
			prevouts.add(new TaprootSign.Prevout(in.scriptPubKey, in.valueSat));
		}
		for (int i = 0; i < inputs.size(); i++) {
			byte[] sighash = TaprootSign.keyPathSigHash(tx, prevouts, i,
					TAPROOT_SIGHASH_DEFAULT);
			byte[] aux = new byte[32];
			AUX_RANDOM.nextBytes(aux);
			byte[] sig = TaprootSign.schnorrSign(inputs.get(i).privKey, sighash,
					aux);
			byte[] spk = inputs.get(i).scriptPubKey;
			byte[] xonly = java.util.Arrays.copyOfRange(spk, 2, 34);
			if (!TaprootSign.schnorrVerify(xonly, sighash, sig)) {
				throw new IllegalStateException("taproot signature self-check failed");
			}
			TransactionWitness w = new TransactionWitness(1);
			w.setPush(0, sig);
			tx.getInput(i).setWitness(w);
		}
		return Utils.HEX.encode(tx.bitcoinSerialize());
	}
}
