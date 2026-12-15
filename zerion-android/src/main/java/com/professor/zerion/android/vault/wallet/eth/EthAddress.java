package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthAddress {

	public static final int LENGTH = 20;

	public enum Form {
		MALFORMED,
		BAD_CHECKSUM,
		NO_CHECKSUM,
		CHECKSUMMED
	}

	private static final Pattern STRICT =
			Pattern.compile("^0x[0-9a-fA-F]{40}$");
	private static final char[] HEX = "0123456789abcdef".toCharArray();

	private final byte[] bytes;

	private EthAddress(byte[] bytes) {
		this.bytes = bytes;
	}

	public static EthAddress fromBytes(byte[] address) {
		if (address.length != LENGTH) {
			throw new IllegalArgumentException("address length");
		}
		return new EthAddress(address.clone());
	}

	public static EthAddress fromPublicKey(byte[] publicKey) {
		int offset;
		if (publicKey.length == 65 && publicKey[0] == 0x04) offset = 1;
		else if (publicKey.length == 64) offset = 0;
		else throw new IllegalArgumentException("public key form");
		byte[] hash = Keccak.hash(publicKey, offset, 64);
		return new EthAddress(Arrays.copyOfRange(hash, 12, 32));
	}

	public static Form form(String text) {
		if (!STRICT.matcher(text).matches()) return Form.MALFORMED;
		String body = text.substring(2);
		String checksummed = checksumBody(body.toLowerCase(Locale.ROOT));
		if (checksummed.equals(body)) return Form.CHECKSUMMED;
		boolean hasLower = false;
		boolean hasUpper = false;
		for (int i = 0; i < body.length(); i++) {
			char c = body.charAt(i);
			if (c >= 'a' && c <= 'f') hasLower = true;
			else if (c >= 'A' && c <= 'F') hasUpper = true;
		}
		if (hasLower && hasUpper) return Form.BAD_CHECKSUM;
		return Form.NO_CHECKSUM;
	}

	public static EthAddress parse(String text) {
		Form f = form(text);
		if (f != Form.CHECKSUMMED && f != Form.NO_CHECKSUM) {
			throw new IllegalArgumentException("not an address");
		}
		byte[] out = new byte[LENGTH];
		for (int i = 0; i < LENGTH; i++) {
			int hi = Character.digit(text.charAt(2 + 2 * i), 16);
			int lo = Character.digit(text.charAt(3 + 2 * i), 16);
			out[i] = (byte) ((hi << 4) | lo);
		}
		return new EthAddress(out);
	}

	@Nullable
	public static EthAddress tryParse(String text) {
		try {
			return parse(text);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	public byte[] bytes() {
		return bytes.clone();
	}

	public boolean isZero() {
		for (byte b : bytes) if (b != 0) return false;
		return true;
	}

	public String toLowerHex() {
		return "0x" + lowerBody();
	}

	public String toChecksumString() {
		return "0x" + checksumBody(lowerBody());
	}

	private String lowerBody() {
		char[] out = new char[LENGTH * 2];
		for (int i = 0; i < LENGTH; i++) {
			out[2 * i] = HEX[(bytes[i] >> 4) & 0xF];
			out[2 * i + 1] = HEX[bytes[i] & 0xF];
		}
		return new String(out);
	}

	private static String checksumBody(String lower) {
		byte[] hash = Keccak.hash(lower.getBytes(StandardCharsets.US_ASCII));
		char[] out = lower.toCharArray();
		for (int i = 0; i < out.length; i++) {
			char c = out[i];
			if (c < 'a' || c > 'f') continue;
			int nibble = (i % 2 == 0) ? (hash[i / 2] >> 4) & 0xF
					: hash[i / 2] & 0xF;
			if (nibble > 7) out[i] = (char) (c - 'a' + 'A');
		}
		return new String(out);
	}

	@Override
	public boolean equals(@Nullable Object o) {
		return o instanceof EthAddress
				&& Arrays.equals(bytes, ((EthAddress) o).bytes);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(bytes);
	}

	@Override
	public String toString() {
		return toChecksumString();
	}
}
