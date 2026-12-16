package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSendFingerprint {

	public static final int VERSION = 1;

	private static final byte[] DOMAIN =
			"ZERION:ETH:SEND:v1".getBytes(StandardCharsets.UTF_8);

	private EthSendFingerprint() {
	}

	public static byte[] review(EthSendPlan plan) {
		return compute(plan, null);
	}

	public static byte[] compute(EthSendPlan plan,
			@Nullable List<byte[]> txHashes) {
		List<EthSendPlan.Step> steps = plan.steps();
		if (txHashes != null && txHashes.size() != steps.size()) {
			throw new IllegalArgumentException("hash count");
		}
		ByteArrayOutputStream buf = new ByteArrayOutputStream(512);
		bytes(buf, DOMAIN);
		u32(buf, VERSION);
		bytes(buf, plan.walletId().getBytes(StandardCharsets.UTF_8));
		bytes(buf, plan.sender().bytes());
		uint(buf, BigInteger.valueOf(EthTx.MAINNET_CHAIN_ID));
		u32(buf, plan.purpose().code);
		optional(buf, plan.swapFingerprint());
		optional(buf, plan.replaces());
		BigInteger serves = plan.approvalServes();
		if (serves == null) {
			u32(buf, 0);
		} else {
			u32(buf, 1);
			uint(buf, serves);
		}
		uint(buf, plan.feeCap());
		u32(buf, steps.size());
		for (int i = 0; i < steps.size(); i++) {
			EthSendPlan.Step s = steps.get(i);
			EthTx tx = s.tx;
			u32(buf, s.kind.ordinal() + 1);
			optional(buf, s.token == null ? null : s.token.contract.bytes());
			bytes(buf, tx.to().bytes());
			bytes(buf, s.counterparty.bytes());
			uint(buf, s.amount);
			u32(buf, s.contractDestination ? 1 : 0);
			uint(buf, BigInteger.valueOf(tx.chainId()));
			uint(buf, tx.nonce());
			uint(buf, tx.gasLimit());
			uint(buf, tx.maxPriorityFeePerGas());
			uint(buf, tx.maxFeePerGas());
			uint(buf, tx.value());
			bytes(buf, tx.data());
			optional(buf, txHashes == null ? null : txHashes.get(i));
		}
		return sha256(buf.toByteArray());
	}

	public static boolean equal(byte[] a, byte[] b) {
		return MessageDigest.isEqual(a, b);
	}

	private static void optional(ByteArrayOutputStream buf,
			@Nullable byte[] value) {
		if (value == null) {
			u32(buf, 0);
		} else {
			u32(buf, 1);
			bytes(buf, value);
		}
	}

	private static void uint(ByteArrayOutputStream buf, BigInteger v) {
		bytes(buf, Rlp.uintBytes(v));
	}

	private static void bytes(ByteArrayOutputStream buf, byte[] value) {
		u32(buf, value.length);
		buf.write(value, 0, value.length);
	}

	private static void u32(ByteArrayOutputStream buf, int value) {
		buf.write((value >>> 24) & 0xff);
		buf.write((value >>> 16) & 0xff);
		buf.write((value >>> 8) & 0xff);
		buf.write(value & 0xff);
	}

	private static byte[] sha256(byte[] data) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(data);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256");
		}
	}
}
