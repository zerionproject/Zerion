package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

@NotNullByDefault
public final class EthTorIsolation {

	public static final String READ = "eth-read";
	public static final String READ_A = "eth-read-a";
	public static final String READ_B = "eth-read-b";
	public static final String SEND = "eth-send";
	public static final String PRICE = "eth-price";
	public static final String THOR_A = "thor-a";
	public static final String THOR_B = "thor-b";
	public static final String THOR_STATUS = "thor-status";

	public static final List<String> PURPOSES = Collections.unmodifiableList(
			Arrays.asList(READ, READ_A, READ_B, SEND, PRICE, THOR_A, THOR_B,
					THOR_STATUS));

	static final String TAG_PREFIX = "ze-";
	static final String EPHEMERAL_PREFIX = "zh-";
	static final int TAG_HEX_CHARS = 32;
	private static final int SECRET_BYTES = 32;

	private static final byte[] PROCESS_SECRET = randomBytes(SECRET_BYTES);
	private static final AtomicLong GENERATIONS = new AtomicLong();

	private EthTorIsolation() {
	}

	public static String readA(String walletId) {
		return tag(walletId, READ_A);
	}

	public static String readB(String walletId) {
		return tag(walletId, READ_B);
	}

	public static String send(String walletId) {
		return tag(walletId, SEND);
	}

	public static String price(String walletId) {
		return tag(walletId, PRICE);
	}

	public static String thorA(String walletId) {
		return tag(walletId, THOR_A);
	}

	public static String thorB(String walletId) {
		return tag(walletId, THOR_B);
	}

	public static String thorStatus(String walletId) {
		return tag(walletId, THOR_STATUS);
	}

	public static String read(String walletId, EthEndpoint endpoint) {
		return tag(walletId, READ, endpoint.id());
	}

	public static String send(String walletId, EthEndpoint endpoint) {
		return tag(walletId, SEND, endpoint.id());
	}

	public static String read(String walletId, EthEndpoint endpoint,
			long generation) {
		return tag(walletId, READ, endpoint.id(), generation);
	}

	public static String send(String walletId, EthEndpoint endpoint,
			long generation) {
		return tag(walletId, SEND, endpoint.id(), generation);
	}

	public static long nextGeneration() {
		return GENERATIONS.incrementAndGet();
	}

	public static String tag(String walletId, String purpose) {
		return tagWithSecret(walletId, purpose, "", PROCESS_SECRET);
	}

	public static String tag(String walletId, String purpose,
			String endpointId) {
		if (endpointId.isEmpty()) throw new IllegalArgumentException("endpoint");
		return tagWithSecret(walletId, purpose, endpointId, PROCESS_SECRET);
	}

	public static String tag(String walletId, String purpose,
			String endpointId, long generation) {
		if (endpointId.isEmpty()) throw new IllegalArgumentException("endpoint");
		return tagWithSecret(walletId, purpose, endpointId, generation,
				PROCESS_SECRET);
	}

	public static String ephemeral() {
		return EPHEMERAL_PREFIX + hex(randomBytes(TAG_HEX_CHARS / 2));
	}

	static String tagWithSecret(String walletId, String purpose,
			String endpointId, byte[] secret) {
		return tagWithSecret(walletId, purpose, endpointId, 0, secret);
	}

	static String tagWithSecret(String walletId, String purpose,
			String endpointId, long generation, byte[] secret) {
		if (generation < 0) throw new IllegalArgumentException("generation");
		if (walletId.isEmpty()) throw new IllegalArgumentException("wallet");
		if (!PURPOSES.contains(purpose)) {
			throw new IllegalArgumentException("purpose");
		}
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(new SecretKeySpec(secret, "HmacSHA256"));
			mac.update(walletId.getBytes(StandardCharsets.UTF_8));
			mac.update((byte) 0);
			mac.update(purpose.getBytes(StandardCharsets.UTF_8));
			if (!endpointId.isEmpty()) {
				mac.update((byte) 0);
				mac.update(endpointId.getBytes(StandardCharsets.UTF_8));
			}
			if (generation > 0) {
				mac.update((byte) 0);
				for (int shift = 56; shift >= 0; shift -= 8) {
					mac.update((byte) (generation >>> shift));
				}
			}
			return TAG_PREFIX + hex(mac.doFinal()).substring(0, TAG_HEX_CHARS);
		} catch (GeneralSecurityException e) {
			throw new IllegalStateException(e);
		}
	}

	private static byte[] randomBytes(int n) {
		byte[] b = new byte[n];
		new SecureRandom().nextBytes(b);
		return b;
	}

	private static String hex(byte[] b) {
		StringBuilder sb = new StringBuilder(b.length * 2);
		for (byte x : b) {
			sb.append(Character.forDigit((x >> 4) & 0xF, 16));
			sb.append(Character.forDigit(x & 0xF, 16));
		}
		return sb.toString();
	}
}
