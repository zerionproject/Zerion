package com.professor.zerion.android.vault.wallet.eth;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Locale;

@NotNullByDefault
public final class EthSelfCheck {

	public static final class TransactionMutatedException
			extends GeneralSecurityException {

		TransactionMutatedException() {
			super("transaction mutated");
		}
	}

	private static final String KECCAK_EMPTY =
			"c5d2460186f7233c927e7db2dcc703c0e500b653ca82273b7bfad8045d85a470";
	private static final String KEY_HEX =
			"4646464646464646464646464646464646464646464646464646464646464646";
	private static final String KEY_ADDRESS =
			"0x9d8A62f656a8d1615C1294fd71e9CFb3E4855A4F";
	private static final String EIP155_HASH =
			"daf5a779ae972f972197303d7b574746c7ef83eadac0f2791ad23db92e4c8e53";
	private static final String EIP155_R =
			"18515461264373351373200002665853028612451056578545711640558177340181847433846";
	private static final String EIP155_S =
			"46948507304638947509940763649030358759909902576025900602547168820602576006531";
	private static final String EIP1559_SIGNED =
			"02f8698206178082162e8310c8e082753094627306090abab3a6e1400e9345bc"
					+ "60c78a8bef577b80c001a0d1f9ee3bdde4d4e0792c7089b84059fb28"
					+ "e17f494556d8a775450b1dd6c318a1a038bd3e2fb9e018528e0a41f5"
					+ "7c7a32a8d23b2693e0451aa6ef4519b234466e7f";
	private static final String EIP55_MIXED =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";

	private static volatile boolean passed = false;

	private EthSelfCheck() {
	}

	public static boolean passed() {
		if (passed) return true;
		synchronized (EthSelfCheck.class) {
			if (!passed) passed = runKnownAnswers();
			return passed;
		}
	}

	public static void require() throws GeneralSecurityException {
		if (!passed()) throw new GeneralSecurityException("self check failed");
	}

	static boolean runKnownAnswers() {
		byte[] key = Hex.decode(KEY_HEX);
		try {
			if (!Arrays.equals(Keccak.hash(new byte[0]),
					Hex.decode(KECCAK_EMPTY))) {
				return false;
			}
			if (!Arrays.equals(Abi.selector(Erc20Calls.TRANSFER_SIGNATURE),
					Hex.decode(Erc20Calls.TRANSFER_HEX))) {
				return false;
			}
			if (!Arrays.equals(Erc20Calls.decimals(),
					Hex.decode(Erc20Calls.DECIMALS_HEX))) {
				return false;
			}
			if (!checkAddresses()) return false;
			if (!checkRlp()) return false;
			if (!checkEip155(key)) return false;
			return checkEip1559(key);
		} catch (RuntimeException | ExceptionInInitializerError
				| EthDecodeException e) {
			return false;
		} finally {
			Arrays.fill(key, (byte) 0);
		}
	}

	private static boolean checkAddresses() {
		if (EthAddress.form(EIP55_MIXED) != EthAddress.Form.CHECKSUMMED) {
			return false;
		}
		String lower = EIP55_MIXED.toLowerCase(Locale.ROOT);
		if (EthAddress.form(lower) != EthAddress.Form.NO_CHECKSUM) return false;
		String broken = "0x5AAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
		if (EthAddress.form(broken) != EthAddress.Form.BAD_CHECKSUM) {
			return false;
		}
		return EthAddress.parse(lower).toChecksumString().equals(EIP55_MIXED);
	}

	private static boolean checkRlp() throws EthDecodeException {
		byte[] list = Rlp.encodeList(
				Rlp.encodeBytes("dog".getBytes(StandardCharsets.US_ASCII)),
				Rlp.encodeBytes("god".getBytes(StandardCharsets.US_ASCII)),
				Rlp.encodeBytes("cat".getBytes(StandardCharsets.US_ASCII)));
		if (!Arrays.equals(list, Hex.decode("cc83646f6783676f6483636174"))) {
			return false;
		}
		if (RlpStrictDecoder.decode(list).items().size() != 3) return false;
		try {
			RlpStrictDecoder.decode(Hex.decode("8100"));
			return false;
		} catch (EthDecodeException expected) {
			return true;
		}
	}

	private static boolean checkEip155(byte[] key) {
		byte[] hash = Hex.decode(EIP155_HASH);
		EthSigner.Signature sig = EthSigner.sign(hash, key);
		if (sig.yParity() != 0) return false;
		if (!sig.r().equals(new BigInteger(EIP155_R))) return false;
		if (!sig.s().equals(new BigInteger(EIP155_S))) return false;
		EthAddress expected = EthAddress.parse(KEY_ADDRESS);
		if (!expected.equals(EthSigner.address(key))) return false;
		return expected.equals(EthSigner.recoverAddress(hash, sig));
	}

	private static boolean checkEip1559(byte[] key) throws EthDecodeException {
		EthTx tx = EthTx.forChain(1559L, BigInteger.ZERO,
				BigInteger.valueOf(5678), BigInteger.valueOf(1100000),
				BigInteger.valueOf(30000),
				EthAddress.parse("0x627306090abaB3A6e1400e9345bC60c78a8BEf57"),
				BigInteger.valueOf(123), new byte[0]);
		EthTx.Signed signed = tx.sign(key);
		byte[] expected = Hex.decode(EIP1559_SIGNED);
		if (!Arrays.equals(signed.encoded(), expected)) return false;
		EthTx.Signed decoded = EthTx.decodeSignedAnyChain(expected);
		if (!decoded.tx().sameFields(tx)) return false;
		if (!decoded.signature().equals(signed.signature())) return false;
		EthAddress sender = decoded.recoverSender();
		return sender != null && sender.equals(EthSigner.address(key));
	}

	public static byte[] verifySigned(byte[] signedBytes, EthTx reviewed,
			EthAddress sender) throws GeneralSecurityException {
		try {
			require();
		} catch (GeneralSecurityException e) {
			Arrays.fill(signedBytes, (byte) 0);
			throw e;
		}
		try {
			if (reviewed.chainId() != EthTx.MAINNET_CHAIN_ID) {
				throw new TransactionMutatedException();
			}
			EthTx.Signed decoded = EthTx.decodeSigned(signedBytes);
			if (!decoded.tx().sameFields(reviewed)) {
				throw new TransactionMutatedException();
			}
			if (!Arrays.equals(decoded.tx().signingHash(),
					reviewed.signingHash())) {
				throw new TransactionMutatedException();
			}
			EthAddress recovered = decoded.recoverSender();
			if (recovered == null || !recovered.equals(sender)) {
				throw new TransactionMutatedException();
			}
			if (!Arrays.equals(decoded.encoded(), signedBytes)) {
				throw new TransactionMutatedException();
			}
			return Keccak.hash(signedBytes);
		} catch (EthDecodeException | RuntimeException e) {
			Arrays.fill(signedBytes, (byte) 0);
			throw new TransactionMutatedException();
		} catch (TransactionMutatedException e) {
			Arrays.fill(signedBytes, (byte) 0);
			throw e;
		}
	}
}
