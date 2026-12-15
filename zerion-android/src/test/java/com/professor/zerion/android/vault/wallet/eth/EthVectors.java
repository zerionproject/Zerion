package com.professor.zerion.android.vault.wallet.eth;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.Assert.assertNotNull;

final class EthVectors {

	private EthVectors() {
	}

	static byte[] bytes(String name) throws IOException {
		try (InputStream in = EthVectors.class.getResourceAsStream(
				"/eth/" + name)) {
			assertNotNull(name, in);
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			int n;
			while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
			return out.toByteArray();
		}
	}

	static String text(String name) throws IOException {
		return new String(bytes(name), StandardCharsets.UTF_8);
	}

	static Map<String, String> properties(String name) throws IOException {
		Map<String, String> out = new LinkedHashMap<>();
		for (String line : text(name).split("\n")) {
			if (line.isEmpty()) continue;
			int eq = line.indexOf('=');
			out.put(line.substring(0, eq), line.substring(eq + 1));
		}
		return out;
	}

	static byte[] hex(String s) {
		String h = s.startsWith("0x") || s.startsWith("0X") ? s.substring(2)
				: s;
		if (h.length() % 2 != 0) throw new IllegalArgumentException(s);
		byte[] out = new byte[h.length() / 2];
		for (int i = 0; i < out.length; i++) {
			int hi = Character.digit(h.charAt(2 * i), 16);
			int lo = Character.digit(h.charAt(2 * i + 1), 16);
			if (hi < 0 || lo < 0) throw new IllegalArgumentException(s);
			out[i] = (byte) ((hi << 4) | lo);
		}
		return out;
	}

	static String toHex(byte[] b) {
		StringBuilder sb = new StringBuilder(b.length * 2);
		for (byte x : b) {
			sb.append(Character.forDigit((x >> 4) & 0xF, 16));
			sb.append(Character.forDigit(x & 0xF, 16));
		}
		return sb.toString();
	}

	static byte[] concat(byte[]... parts) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		for (byte[] p : parts) out.write(p, 0, p.length);
		return out.toByteArray();
	}
}
