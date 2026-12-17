package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthTokens;

import org.bitcoinj.core.Address;
import org.bitcoinj.core.Bech32;
import org.bitcoinj.core.LegacyAddress;
import org.bitcoinj.core.SegwitAddress;
import org.bitcoinj.script.Script;
import org.bouncycastle.math.ec.rfc8032.Ed25519;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapAddress {

	public static final int MAX_LENGTH = 110;
	public static final String CASH_PREFIX = "bitcoincash:";
	private static final String CASH_HRP = "bitcoincash";
	private static final String BASE58 =
			"123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
	private static final String RIPPLE58 =
			"rpshnaf39wBUDNEGHJKLM4PQRST7VWXYZ2bcdeCg65jkm8oFqi1tuvAxyz";
	private static final String BASE32 = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";
	private static final long[] CASH_GENERATOR = {0x98f2bc8e61L, 0x79b76d99e2L,
			0xf33e5fb3c4L, 0xae2eabe2a8L, 0x1e4f43e470L};
	private static final int CASH_BODY_LENGTH = 42;
	private static final int CASH_PAYLOAD_GROUPS = 34;
	private static final int SOLANA_KEY_BYTES = 32;
	private static final int ACCOUNT_BYTES = 20;
	private static final String THOR_HRP = "thor";
	private static final String[] THOR_MODULES = {"asgard", "bond", "reserve",
			"thorchain", "affiliate_collector", "treasury", "lending",
			"rune_pool", "tcy_claim", "tcy_stake", "trade", "secured",
			"fee_collector", "distribution", "gov", "mint", "transfer", "wasm"};
	private static final Set<String> THOR_MODULE_ACCOUNTS = moduleAccounts();
	private static final String[] SOLANA_PROGRAMS = {
			"11111111111111111111111111111111",
			"TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA",
			"TokenzQdBNbLqP5VEhdkAS6EPFLC1PHnBqCXEpPxuEb",
			"ATokenGPvbdGVxr1b2hvZbsiqW5xWH25efTNsLJA8knL",
			"Stake11111111111111111111111111111111111111",
			"Vote111111111111111111111111111111111111111",
			"So11111111111111111111111111111111111111112",
			"EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
			"Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"};
	private static final List<byte[]> SOLANA_NOT_WALLETS = solanaPrograms();

	public static final class Checked {

		public final SwapChain chain;
		public final String memo;
		public final boolean caseSensitive;

		Checked(SwapChain chain, String memo, boolean caseSensitive) {
			this.chain = chain;
			this.memo = memo;
			this.caseSensitive = caseSensitive;
		}

		public boolean sameAs(String other) {
			if (caseSensitive) return memo.equals(other);
			return memo.equals(normal(other));
		}
	}

	private SwapAddress() {
	}

	static String moduleAccount(String hrp, String module) {
		byte[] hash;
		try {
			hash = MessageDigest.getInstance("SHA-256").digest(
					module.getBytes(StandardCharsets.US_ASCII));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256");
		}
		return Bech32.encode(Bech32.Encoding.BECH32, hrp,
				groups(Arrays.copyOf(hash, ACCOUNT_BYTES)));
	}

	static List<String> thorModules() {
		return Collections.unmodifiableList(Arrays.asList(THOR_MODULES));
	}

	private static Set<String> moduleAccounts() {
		Set<String> out = new HashSet<>();
		for (String module : THOR_MODULES) {
			out.add(moduleAccount(THOR_HRP, module));
		}
		return Collections.unmodifiableSet(out);
	}

	private static List<byte[]> solanaPrograms() {
		List<byte[]> out = new ArrayList<>();
		for (String id : SOLANA_PROGRAMS) {
			byte[] raw = decode58(id, BASE58);
			if (raw != null && raw.length == SOLANA_KEY_BYTES) out.add(raw);
		}
		return Collections.unmodifiableList(out);
	}

	private static byte[] groups(byte[] bytes) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int acc = 0;
		int bits = 0;
		for (byte b : bytes) {
			acc = (acc << 8) | (b & 0xff);
			bits += 8;
			while (bits >= 5) {
				bits -= 5;
				out.write((acc >>> bits) & 0x1f);
			}
			acc &= (1 << bits) - 1;
		}
		if (bits > 0) out.write((acc << (5 - bits)) & 0x1f);
		return out.toByteArray();
	}

	public static String normal(String address) {
		String t = address.trim().toLowerCase(Locale.ROOT);
		return t.startsWith(CASH_PREFIX) ? t.substring(CASH_PREFIX.length()) : t;
	}

	public static boolean valid(SwapChain chain, String text) {
		try {
			check(chain, text);
			return true;
		} catch (SwapException e) {
			return false;
		}
	}

	public static Checked check(SwapChain chain, String input)
			throws SwapException {
		String t = input.trim();
		if (t.isEmpty() || t.length() > MAX_LENGTH) throw invalid();
		if (chain == SwapChain.BCH) return cash(t);
		if (!alphanumeric(t)) throw invalid();
		switch (chain) {
			case BTC:
				return bitcoin(t);
			case ETH:
			case BSC:
			case AVAX:
			case BASE:
				return evm(chain, t);
			case LTC:
				return litecoin(t);
			case DOGE:
				return versioned(chain, t, 21, new int[][] {{0x1e}, {0x16}});
			case ZEC:
				return versioned(chain, t, 22,
						new int[][] {{0x1c, 0xb8}, {0x1c, 0xbd}});
			case TRON:
				return versioned(chain, t, 21, new int[][] {{0x41}});
			case GAIA:
				return account(chain, t, "cosmos");
			case THOR:
				return thor(t);
			case XRP:
				return ripple(t);
			case SOL:
				return solana(t);
			default:
				throw invalid();
		}
	}

	private static Checked bitcoin(String t) throws SwapException {
		String lower = t.toLowerCase(Locale.ROOT);
		if (lower.startsWith("bc1")) {
			if (mixedCase(t)) throw invalid();
			Script.ScriptType type;
			try {
				Address a = Address.fromString(BtcKeys.PARAMS, lower);
				if (!(a instanceof SegwitAddress)) throw invalid();
				type = a.getOutputScriptType();
			} catch (RuntimeException e) {
				throw invalid();
			}
			if (type != Script.ScriptType.P2WPKH
					&& type != Script.ScriptType.P2WSH
					&& type != Script.ScriptType.P2TR) {
				throw invalid();
			}
			return new Checked(SwapChain.BTC, lower, false);
		}
		Checked own = versioned(SwapChain.BTC, t, 21,
				new int[][] {{0x00}, {0x05}});
		Script.ScriptType type;
		try {
			Address a = Address.fromString(BtcKeys.PARAMS, t);
			if (!(a instanceof LegacyAddress)) throw invalid();
			type = a.getOutputScriptType();
		} catch (RuntimeException e) {
			throw invalid();
		}
		if (type != Script.ScriptType.P2PKH && type != Script.ScriptType.P2SH) {
			throw invalid();
		}
		return own;
	}

	private static Checked evm(SwapChain chain, String t) throws SwapException {
		EthAddress.Form form = EthAddress.form(t);
		if (form != EthAddress.Form.CHECKSUMMED
				&& form != EthAddress.Form.NO_CHECKSUM) {
			throw invalid();
		}
		EthAddress a = EthAddress.parse(t);
		if (a.isZero() || EthAddressGuard.routers().contains(a)
				|| EthTokens.isPinnedContract(a)) {
			throw invalid();
		}
		return new Checked(chain, a.toLowerHex(), false);
	}

	private static Checked litecoin(String t) throws SwapException {
		String lower = t.toLowerCase(Locale.ROOT);
		if (lower.startsWith("ltc1") && !mixedCase(t)) {
			byte[] data = null;
			try {
				data = bech32(lower, "ltc");
			} catch (SwapException notBech32) {
				data = null;
			}
			if (data != null) {
				if (data.length < 1 || data[0] != 0) throw invalid();
				byte[] program = regroup(data, 1, data.length);
				if (program == null
						|| (program.length != 20 && program.length != 32)) {
					throw invalid();
				}
				return new Checked(SwapChain.LTC, lower, false);
			}
		}
		return versioned(SwapChain.LTC, t, 21, new int[][] {{0x30}, {0x32}});
	}

	private static Checked thor(String t) throws SwapException {
		Checked c = account(SwapChain.THOR, t, THOR_HRP);
		if (THOR_MODULE_ACCOUNTS.contains(c.memo)) {
			throw new SwapException(SwapException.Reason.DESTINATION_NETWORK);
		}
		return c;
	}

	private static Checked account(SwapChain chain, String t, String hrp)
			throws SwapException {
		if (mixedCase(t)) throw invalid();
		String lower = t.toLowerCase(Locale.ROOT);
		if (!lower.startsWith(hrp + "1")) throw invalid();
		byte[] data = bech32(lower, hrp);
		byte[] bytes = regroup(data, 0, data.length);
		if (bytes == null || bytes.length != 20) throw invalid();
		return new Checked(chain, lower, false);
	}

	private static byte[] bech32(String lower, String hrp) throws SwapException {
		Bech32.Bech32Data d;
		try {
			d = Bech32.decode(lower);
		} catch (RuntimeException e) {
			throw invalid();
		}
		if (d.encoding != Bech32.Encoding.BECH32 || !d.hrp.equals(hrp)) {
			throw invalid();
		}
		return d.data;
	}

	private static Checked cash(String t) throws SwapException {
		if (mixedCase(t) || !alphanumeric(t.replace(":", ""))) throw invalid();
		String lower = t.toLowerCase(Locale.ROOT);
		String body = lower.startsWith(CASH_PREFIX)
				? lower.substring(CASH_PREFIX.length()) : lower;
		if (body.length() != CASH_BODY_LENGTH || !alphanumeric(body)) {
			throw invalid();
		}
		byte[] values = new byte[CASH_BODY_LENGTH];
		for (int i = 0; i < CASH_BODY_LENGTH; i++) {
			int v = BASE32.indexOf(body.charAt(i));
			if (v < 0) throw invalid();
			values[i] = (byte) v;
		}
		long c = 1L;
		for (int i = 0; i < CASH_HRP.length(); i++) {
			c = cashStep(c, CASH_HRP.charAt(i) & 0x1f);
		}
		c = cashStep(c, 0);
		for (byte v : values) c = cashStep(c, v);
		if ((c ^ 1L) != 0L) throw invalid();
		byte[] payload = regroup(values, 0, CASH_PAYLOAD_GROUPS);
		if (payload == null || payload.length != 21) throw invalid();
		int version = payload[0] & 0xff;
		if (version != 0x00 && version != 0x08) throw invalid();
		return new Checked(SwapChain.BCH, body, false);
	}

	private static long cashStep(long c, int d) {
		long top = c >>> 35;
		long next = ((c & 0x07ffffffffL) << 5) ^ (d & 0x1fL);
		for (int i = 0; i < CASH_GENERATOR.length; i++) {
			if (((top >>> i) & 1L) != 0L) next ^= CASH_GENERATOR[i];
		}
		return next;
	}

	private static Checked ripple(String t) throws SwapException {
		byte[] payload = checked58(t, RIPPLE58);
		if (payload == null || payload.length != 21 || payload[0] != 0) {
			throw invalid();
		}
		return new Checked(SwapChain.XRP, t, true);
	}

	private static Checked solana(String t) throws SwapException {
		byte[] raw = decode58(t, BASE58);
		if (raw == null || raw.length != SOLANA_KEY_BYTES) throw invalid();
		if (otherFormat(t)) throw invalid();
		for (byte[] program : SOLANA_NOT_WALLETS) {
			if (Arrays.equals(program, raw)) throw invalid();
		}
		if (!Ed25519.validatePublicKeyPartial(raw, 0)) throw invalid();
		return new Checked(SwapChain.SOL, t, true);
	}

	private static boolean otherFormat(String t) {
		if (checked58(t, BASE58) != null || checked58(t, RIPPLE58) != null) {
			return true;
		}
		try {
			Bech32.decode(t);
			return true;
		} catch (RuntimeException notBech32) {
			for (SwapChain c : SwapChain.values()) {
				if (c != SwapChain.SOL && valid(c, t)) return true;
			}
			return false;
		}
	}

	private static Checked versioned(SwapChain chain, String t, int length,
			int[][] versions) throws SwapException {
		byte[] payload = checked58(t, BASE58);
		if (payload == null || payload.length != length) throw invalid();
		for (int[] version : versions) {
			boolean same = true;
			for (int i = 0; i < version.length; i++) {
				if ((payload[i] & 0xff) != version[i]) same = false;
			}
			if (same) return new Checked(chain, t, true);
		}
		throw invalid();
	}

	@Nullable
	private static byte[] checked58(String text, String alphabet) {
		byte[] raw = decode58(text, alphabet);
		if (raw == null || raw.length < 5) return null;
		byte[] payload = Arrays.copyOfRange(raw, 0, raw.length - 4);
		byte[] sum = doubleSha(payload);
		for (int i = 0; i < 4; i++) {
			if (sum[i] != raw[raw.length - 4 + i]) return null;
		}
		return payload;
	}

	@Nullable
	private static byte[] decode58(String text, String alphabet) {
		BigInteger value = BigInteger.ZERO;
		BigInteger base = BigInteger.valueOf(58L);
		int zeros = 0;
		boolean leading = true;
		for (int i = 0; i < text.length(); i++) {
			int digit = alphabet.indexOf(text.charAt(i));
			if (digit < 0) return null;
			if (leading && digit == 0) zeros++;
			else leading = false;
			value = value.multiply(base).add(BigInteger.valueOf(digit));
		}
		byte[] body = value.signum() == 0 ? new byte[0] : value.toByteArray();
		int skip = body.length > 1 && body[0] == 0 ? 1 : 0;
		byte[] out = new byte[zeros + body.length - skip];
		System.arraycopy(body, skip, out, zeros, body.length - skip);
		return out;
	}

	private static byte[] doubleSha(byte[] data) {
		try {
			MessageDigest d = MessageDigest.getInstance("SHA-256");
			return d.digest(d.digest(data));
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256");
		}
	}

	@Nullable
	private static byte[] regroup(byte[] groups, int from, int to) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		int acc = 0;
		int bits = 0;
		for (int i = from; i < to; i++) {
			int v = groups[i];
			if (v < 0 || v > 31) return null;
			acc = (acc << 5) | v;
			bits += 5;
			if (bits >= 8) {
				bits -= 8;
				out.write((acc >>> bits) & 0xff);
			}
			acc &= (1 << bits) - 1;
		}
		if (bits >= 5 || acc != 0) return null;
		return out.toByteArray();
	}

	private static boolean alphanumeric(String t) {
		for (int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z')
					|| (c >= 'A' && c <= 'Z');
			if (!ok) return false;
		}
		return true;
	}

	private static boolean mixedCase(String t) {
		boolean lower = false;
		boolean upper = false;
		for (int i = 0; i < t.length(); i++) {
			char c = t.charAt(i);
			if (c >= 'a' && c <= 'z') lower = true;
			else if (c >= 'A' && c <= 'Z') upper = true;
		}
		return lower && upper;
	}

	private static SwapException invalid() {
		return new SwapException(SwapException.Reason.DESTINATION_INVALID);
	}
}
