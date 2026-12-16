package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.math.BigInteger;
import java.security.GeneralSecurityException;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.hex;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class EthSelfCheckTest {

	private static final byte[] KEY = hex(
			"1ab42cc412b618bdea3a599e3c9bae199ebf030895b039e9db1e30dafb12b727");
	private static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	private static final EthAddress DEST =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");

	private static EthTx reviewed() {
		return EthTx.mainnet(BigInteger.valueOf(4), BigInteger.valueOf(1_500_000_000L),
				BigInteger.valueOf(30_000_000_000L), BigInteger.valueOf(65000),
				EthAddress.parse("0xdAC17F958D2ee523a2206206994597C13D831ec7"),
				BigInteger.ZERO, Erc20Calls.transfer(DEST,
						BigInteger.valueOf(250_000_000L)));
	}

	@Test
	public void knownAnswersPass() throws Exception {
		assertTrue(EthSelfCheck.runKnownAnswers());
		assertTrue(EthSelfCheck.passed());
		EthSelfCheck.require();
	}

	@Test
	public void acceptedSignedBytesGiveTheTransactionHash() throws Exception {
		EthTx tx = reviewed();
		byte[] signed = tx.sign(KEY).encoded();
		byte[] copy = signed.clone();
		byte[] txid = EthSelfCheck.verifySigned(signed, tx, OWN);
		assertArrayEquals(Keccak.hash(copy), txid);
		assertArrayEquals(copy, signed);
	}

	@Test
	public void everyMutatedFieldIsRefusedAndTheBytesAreDestroyed()
			throws Exception {
		EthTx tx = reviewed();
		byte[] signed = tx.sign(KEY).encoded();
		EthTx[] others = {
				EthTx.mainnet(BigInteger.valueOf(5), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), tx.gasLimit(), tx.to(), tx.value(),
						tx.data()),
				EthTx.mainnet(tx.nonce(), BigInteger.valueOf(1_500_000_001L),
						tx.maxFeePerGas(), tx.gasLimit(), tx.to(), tx.value(),
						tx.data()),
				EthTx.mainnet(tx.nonce(), tx.maxPriorityFeePerGas(),
						BigInteger.valueOf(30_000_000_001L), tx.gasLimit(),
						tx.to(), tx.value(), tx.data()),
				EthTx.mainnet(tx.nonce(), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), BigInteger.valueOf(65001), tx.to(),
						tx.value(), tx.data()),
				EthTx.mainnet(tx.nonce(), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), tx.gasLimit(), DEST, tx.value(),
						tx.data()),
				EthTx.mainnet(tx.nonce(), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), tx.gasLimit(), tx.to(), BigInteger.ONE,
						tx.data()),
				EthTx.mainnet(tx.nonce(), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), tx.gasLimit(), tx.to(), tx.value(),
						Erc20Calls.transfer(DEST, BigInteger.valueOf(250_000_001L))),
				EthTx.forChain(5, tx.nonce(), tx.maxPriorityFeePerGas(),
						tx.maxFeePerGas(), tx.gasLimit(), tx.to(), tx.value(),
						tx.data())
		};
		for (int i = 0; i < others.length; i++) {
			byte[] bytes = signed.clone();
			mutated(bytes, others[i], OWN, "field " + i);
		}
		for (int i = 0; i < others.length - 1; i++) {
			byte[] bytes = others[i].sign(KEY).encoded();
			mutated(bytes, tx, OWN, "signed other " + i);
		}
		mutated(signed.clone(), tx, DEST, "sender");
		byte[] flipped = signed.clone();
		flipped[flipped.length - 1] ^= 1;
		mutated(flipped, tx, OWN, "signature");
		byte[] other = EthTx.forChain(5, tx.nonce(), tx.maxPriorityFeePerGas(),
				tx.maxFeePerGas(), tx.gasLimit(), tx.to(), tx.value(), tx.data())
				.sign(KEY).encoded();
		mutated(other, tx, OWN, "other chain");
	}

	@Test
	public void oversizedOrTruncatedBytesAreRefusedAndDestroyed()
			throws Exception {
		EthTx tx = reviewed();
		byte[] signed = tx.sign(KEY).encoded();
		byte[] oversized = new byte[EthTx.MAX_SIGNED + 1];
		System.arraycopy(signed, 0, oversized, 0, signed.length);
		mutated(oversized, tx, OWN, "oversized");
		byte[] truncated = java.util.Arrays.copyOf(signed, signed.length - 1);
		mutated(truncated, tx, OWN, "truncated");
		mutated(new byte[0], tx, OWN, "empty");
	}

	private static void mutated(byte[] bytes, EthTx reviewed,
			EthAddress sender, String label) {
		try {
			EthSelfCheck.verifySigned(bytes, reviewed, sender);
			fail(label);
		} catch (EthSelfCheck.TransactionMutatedException e) {
			assertArrayEquals(label, new byte[bytes.length], bytes);
		} catch (GeneralSecurityException e) {
			fail(label + " wrong exception");
		}
	}
}
