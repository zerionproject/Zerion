package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.Collection;
import java.util.Locale;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthPoisonGuard {

	public static final int PREFIX = 4;
	public static final int SUFFIX = 4;
	public static final int RETYPE = 8;

	public enum Row {
		SHOWN,
		SMALL_INCOMING,
		HIDDEN
	}

	private EthPoisonGuard() {
	}

	@Nullable
	public static EthAddress lookalike(EthAddress destination,
			Collection<EthAddress> known) {
		String d = body(destination);
		for (EthAddress k : known) {
			if (k.equals(destination)) continue;
			String b = body(k);
			if (b.regionMatches(0, d, 0, PREFIX)
					&& b.regionMatches(b.length() - SUFFIX, d,
					d.length() - SUFFIX, SUFFIX)) {
				return k;
			}
		}
		return null;
	}

	public static boolean retypeMatches(EthAddress destination,
			@Nullable String typed) {
		if (typed == null) return false;
		String t = typed.trim().toLowerCase(Locale.ROOT);
		if (t.length() != RETYPE) return false;
		String d = body(destination);
		return d.substring(d.length() - RETYPE).equals(t);
	}

	public static boolean passes(EthAddress destination,
			Collection<EthAddress> known, @Nullable String typed) {
		return lookalike(destination, known) == null
				|| retypeMatches(destination, typed);
	}

	public static boolean clipboardChanged(String pasted,
			@Nullable String clipboardNow) {
		return clipboardNow == null
				|| !pasted.trim().equals(clipboardNow.trim());
	}

	public static Row rowFor(boolean incoming,
			@Nullable EthTokens.Token token, BigInteger amount) {
		if (token == null) return Row.SHOWN;
		if (amount.signum() == 0) return Row.HIDDEN;
		if (incoming && amount.compareTo(token.dustFloor()) < 0) {
			return Row.SMALL_INCOMING;
		}
		return Row.SHOWN;
	}

	private static String body(EthAddress a) {
		return a.toLowerHex().substring(2);
	}
}
