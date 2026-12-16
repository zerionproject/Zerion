package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthTx {

	public static final long MAINNET_CHAIN_ID = 1L;
	public static final int TYPE = 2;
	public static final int MAX_DATA = 128 * 1024;
	public static final int MAX_SIGNED = MAX_DATA + 1024;
	public static final BigInteger MAX_UINT256 =
			BigInteger.ONE.shiftLeft(256).subtract(BigInteger.ONE);
	public static final BigInteger MAX_NONCE =
			BigInteger.ONE.shiftLeft(64).subtract(BigInteger.valueOf(2));
	public static final BigInteger MAX_GAS_LIMIT =
			BigInteger.ONE.shiftLeft(64).subtract(BigInteger.ONE);

	private static final int FIELDS_UNSIGNED = 9;
	private static final int FIELDS_SIGNED = 12;

	private final long chainId;
	private final BigInteger nonce;
	private final BigInteger maxPriorityFeePerGas;
	private final BigInteger maxFeePerGas;
	private final BigInteger gasLimit;
	private final EthAddress to;
	private final BigInteger value;
	private final byte[] data;

	private EthTx(long chainId, BigInteger nonce,
			BigInteger maxPriorityFeePerGas, BigInteger maxFeePerGas,
			BigInteger gasLimit, EthAddress to, BigInteger value, byte[] data) {
		if (chainId <= 0) throw new IllegalArgumentException("chain id");
		checkUint(nonce, MAX_NONCE);
		checkUint(maxPriorityFeePerGas, MAX_UINT256);
		checkUint(maxFeePerGas, MAX_UINT256);
		checkUint(gasLimit, MAX_GAS_LIMIT);
		checkUint(value, MAX_UINT256);
		if (maxPriorityFeePerGas.compareTo(maxFeePerGas) > 0) {
			throw new IllegalArgumentException("tip above max fee");
		}
		if (gasLimit.multiply(maxFeePerGas).bitLength() > 256) {
			throw new IllegalArgumentException("fee overflow");
		}
		if (data.length > MAX_DATA) throw new IllegalArgumentException("data");
		this.chainId = chainId;
		this.nonce = nonce;
		this.maxPriorityFeePerGas = maxPriorityFeePerGas;
		this.maxFeePerGas = maxFeePerGas;
		this.gasLimit = gasLimit;
		this.to = to;
		this.value = value;
		this.data = data.clone();
	}

	public static EthTx mainnet(BigInteger nonce,
			BigInteger maxPriorityFeePerGas, BigInteger maxFeePerGas,
			BigInteger gasLimit, EthAddress to, BigInteger value,
			byte[] data) {
		return new EthTx(MAINNET_CHAIN_ID, nonce, maxPriorityFeePerGas,
				maxFeePerGas, gasLimit, to, value, data);
	}

	static EthTx forChain(long chainId, BigInteger nonce,
			BigInteger maxPriorityFeePerGas, BigInteger maxFeePerGas,
			BigInteger gasLimit, EthAddress to, BigInteger value,
			byte[] data) {
		return new EthTx(chainId, nonce, maxPriorityFeePerGas, maxFeePerGas,
				gasLimit, to, value, data);
	}

	private static void checkUint(BigInteger v, BigInteger max) {
		if (v.signum() < 0 || v.compareTo(max) > 0) {
			throw new IllegalArgumentException("out of range");
		}
	}

	public long chainId() {
		return chainId;
	}

	public BigInteger nonce() {
		return nonce;
	}

	public BigInteger maxPriorityFeePerGas() {
		return maxPriorityFeePerGas;
	}

	public BigInteger maxFeePerGas() {
		return maxFeePerGas;
	}

	public BigInteger gasLimit() {
		return gasLimit;
	}

	public EthAddress to() {
		return to;
	}

	public BigInteger value() {
		return value;
	}

	public byte[] data() {
		return data.clone();
	}

	public BigInteger maxFeeTotal() {
		return gasLimit.multiply(maxFeePerGas);
	}

	private byte[][] fieldItems() {
		return new byte[][] {
				Rlp.encodeUint(chainId),
				Rlp.encodeUint(nonce),
				Rlp.encodeUint(maxPriorityFeePerGas),
				Rlp.encodeUint(maxFeePerGas),
				Rlp.encodeUint(gasLimit),
				Rlp.encodeBytes(to.bytes()),
				Rlp.encodeUint(value),
				Rlp.encodeBytes(data),
				Rlp.encodeList()
		};
	}

	public byte[] unsignedPayload() {
		return typed(Rlp.encodeList(fieldItems()));
	}

	public byte[] signingHash() {
		return Keccak.hash(unsignedPayload());
	}

	public Signed sign(byte[] privateKey) {
		EthSigner.Signature sig = EthSigner.sign(signingHash(), privateKey);
		return new Signed(this, sig);
	}

	Signed withSignature(EthSigner.Signature signature) {
		return new Signed(this, signature);
	}

	public boolean sameFields(EthTx o) {
		return chainId == o.chainId && nonce.equals(o.nonce)
				&& maxPriorityFeePerGas.equals(o.maxPriorityFeePerGas)
				&& maxFeePerGas.equals(o.maxFeePerGas)
				&& gasLimit.equals(o.gasLimit) && to.equals(o.to)
				&& value.equals(o.value) && Arrays.equals(data, o.data);
	}

	@Override
	public boolean equals(@Nullable Object o) {
		return o instanceof EthTx && sameFields((EthTx) o);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(unsignedPayload());
	}

	private static byte[] typed(byte[] rlp) {
		byte[] out = new byte[rlp.length + 1];
		out[0] = (byte) TYPE;
		System.arraycopy(rlp, 0, out, 1, rlp.length);
		return out;
	}

	public static final class Signed {

		private final EthTx tx;
		private final EthSigner.Signature signature;

		private Signed(EthTx tx, EthSigner.Signature signature) {
			this.tx = tx;
			this.signature = signature;
		}

		public EthTx tx() {
			return tx;
		}

		public EthSigner.Signature signature() {
			return signature;
		}

		public byte[] encoded() {
			byte[][] fields = tx.fieldItems();
			byte[][] all = Arrays.copyOf(fields, FIELDS_SIGNED);
			all[FIELDS_UNSIGNED] = Rlp.encodeUint(signature.yParity());
			all[FIELDS_UNSIGNED + 1] = Rlp.encodeUint(signature.r());
			all[FIELDS_UNSIGNED + 2] = Rlp.encodeUint(signature.s());
			return typed(Rlp.encodeList(all));
		}

		public byte[] hash() {
			return Keccak.hash(encoded());
		}

		@Nullable
		public EthAddress recoverSender() {
			if (!signature.isLowS()) return null;
			return EthSigner.recoverAddress(tx.signingHash(), signature);
		}
	}

	public static Signed decodeSigned(byte[] raw) throws EthDecodeException {
		Signed s = decodeSignedAnyChain(raw);
		if (s.tx().chainId() != MAINNET_CHAIN_ID) {
			throw new EthDecodeException("chain id");
		}
		return s;
	}

	static Signed decodeSignedAnyChain(byte[] raw) throws EthDecodeException {
		if (raw.length > MAX_SIGNED) throw new EthDecodeException("size");
		if (raw.length < 2 || raw[0] != TYPE) {
			throw new EthDecodeException("type");
		}
		RlpStrictDecoder.Item root =
				RlpStrictDecoder.decode(Arrays.copyOfRange(raw, 1, raw.length));
		List<RlpStrictDecoder.Item> f = root.items();
		if (f.size() != FIELDS_SIGNED) throw new EthDecodeException("fields");
		BigInteger chain = f.get(0).uint(8);
		if (chain.signum() <= 0 || chain.bitLength() > 63) {
			throw new EthDecodeException("chain id");
		}
		BigInteger nonce = f.get(1).uint(8);
		BigInteger tip = f.get(2).uint(32);
		BigInteger maxFee = f.get(3).uint(32);
		BigInteger gas = f.get(4).uint(8);
		if (f.get(5).byteLength() != EthAddress.LENGTH) {
			throw new EthDecodeException("destination");
		}
		EthAddress to = EthAddress.fromBytes(f.get(5).bytes());
		BigInteger value = f.get(6).uint(32);
		byte[] data = f.get(7).bytes();
		if (!f.get(8).items().isEmpty()) {
			throw new EthDecodeException("access list");
		}
		BigInteger y = f.get(9).uint(1);
		BigInteger r = f.get(10).uint(32);
		BigInteger s = f.get(11).uint(32);
		if (y.intValue() > 1) throw new EthDecodeException("y parity");
		if (!EthSigner.inRange(r) || !EthSigner.inRange(s)) {
			throw new EthDecodeException("signature range");
		}
		if (s.compareTo(EthSigner.HALF_N) > 0) {
			throw new EthDecodeException("high s");
		}
		EthTx tx;
		try {
			tx = new EthTx(chain.longValue(), nonce, tip, maxFee, gas, to,
					value, data);
		} catch (IllegalArgumentException e) {
			throw new EthDecodeException("field values");
		}
		Signed signed = tx.withSignature(
				new EthSigner.Signature(y.intValue(), r, s));
		if (!Arrays.equals(signed.encoded(), raw)) {
			throw new EthDecodeException("not canonical");
		}
		return signed;
	}
}
