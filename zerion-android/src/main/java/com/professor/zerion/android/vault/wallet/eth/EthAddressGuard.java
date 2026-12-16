package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthAddressGuard {

	public static final String ROUTER_V4_1 =
			"0xD37BbE5744D730a1d98d8DC97c42F0Ca46aD7146";
	public static final String ROUTER_V6_1 =
			"0x00dc6100103BC402d490aEE3F9a5560cBd91f1d4";

	private static final List<EthAddress> ROUTERS =
			Collections.unmodifiableList(Arrays.asList(
					pinned(ROUTER_V4_1), pinned(ROUTER_V6_1)));
	private static final List<EthAddress> DEPOSIT_ROUTERS =
			Collections.singletonList(pinned(ROUTER_V4_1));

	public enum Verdict {
		OK,
		MALFORMED,
		BAD_CHECKSUM,
		CONFIRM_NO_CHECKSUM,
		ZERO_ADDRESS,
		OWN_ADDRESS,
		TOKEN_CONTRACT,
		ROUTER,
		CONFIRM_CONTRACT,
		UNAVAILABLE
	}

	public static final class Result {

		public final Verdict verdict;
		@Nullable
		public final EthAddress address;
		public final boolean checksummed;
		public final boolean contract;

		Result(Verdict verdict, @Nullable EthAddress address,
				boolean checksummed, boolean contract) {
			this.verdict = verdict;
			this.address = address;
			this.checksummed = checksummed;
			this.contract = contract;
		}

		public boolean ok() {
			return verdict == Verdict.OK && address != null;
		}
	}

	private EthAddressGuard() {
	}

	private static EthAddress pinned(String text) {
		if (EthAddress.form(text) != EthAddress.Form.CHECKSUMMED) {
			throw new IllegalStateException("router constant");
		}
		return EthAddress.parse(text);
	}

	public static List<EthAddress> routers() {
		return ROUTERS;
	}

	public static List<EthAddress> depositRouters() {
		return DEPOSIT_ROUTERS;
	}

	public static Result checkInput(String text, EthAddress own,
			boolean allowOwn, boolean noChecksumConfirmed) {
		String t = text.trim();
		EthAddress.Form form = EthAddress.form(t);
		if (form == EthAddress.Form.MALFORMED) {
			return new Result(Verdict.MALFORMED, null, false, false);
		}
		if (form == EthAddress.Form.BAD_CHECKSUM) {
			return new Result(Verdict.BAD_CHECKSUM, null, false, false);
		}
		boolean checksummed = form == EthAddress.Form.CHECKSUMMED;
		EthAddress a = EthAddress.parse(t);
		Verdict forbidden = forbidden(a, own, allowOwn);
		if (forbidden != null) return new Result(forbidden, a, checksummed,
				false);
		if (!checksummed && !noChecksumConfirmed) {
			return new Result(Verdict.CONFIRM_NO_CHECKSUM, a, false, false);
		}
		return new Result(Verdict.OK, a, checksummed, false);
	}

	@Nullable
	public static Verdict forbidden(EthAddress a, EthAddress own,
			boolean allowOwn) {
		if (a.isZero()) return Verdict.ZERO_ADDRESS;
		if (a.equals(own) && !allowOwn) return Verdict.OWN_ADDRESS;
		if (EthTokens.isPinnedContract(a)) return Verdict.TOKEN_CONTRACT;
		if (ROUTERS.contains(a)) return Verdict.ROUTER;
		return null;
	}

	public static Result checkCode(Result input, EthChainSource source,
			boolean contractConfirmed) {
		EthAddress a = input.address;
		if (!input.ok() || a == null) return input;
		byte[] code;
		try {
			code = source.code(a);
		} catch (EthSourceException e) {
			return new Result(Verdict.UNAVAILABLE, a, input.checksummed,
					false);
		}
		boolean contract = code.length > 0;
		if (contract && !contractConfirmed) {
			return new Result(Verdict.CONFIRM_CONTRACT, a, input.checksummed,
					true);
		}
		return new Result(Verdict.OK, a, input.checksummed, contract);
	}

	public static EthWalletException.Reason reasonFor(Verdict v) {
		switch (v) {
			case MALFORMED:
				return EthWalletException.Reason.MALFORMED_ADDRESS;
			case BAD_CHECKSUM:
				return EthWalletException.Reason.BAD_CHECKSUM;
			case CONFIRM_NO_CHECKSUM:
				return EthWalletException.Reason.CONFIRM_NO_CHECKSUM;
			case ZERO_ADDRESS:
				return EthWalletException.Reason.ZERO_ADDRESS;
			case OWN_ADDRESS:
				return EthWalletException.Reason.OWN_ADDRESS;
			case TOKEN_CONTRACT:
				return EthWalletException.Reason.TOKEN_CONTRACT;
			case ROUTER:
				return EthWalletException.Reason.ROUTER_ADDRESS;
			case CONFIRM_CONTRACT:
				return EthWalletException.Reason.CONFIRM_CONTRACT;
			case UNAVAILABLE:
				return EthWalletException.Reason.SOURCES_UNAVAILABLE;
			default:
				return EthWalletException.Reason.INVALID_PLAN;
		}
	}

	public static List<String> reviewGroups(EthAddress a) {
		String body = a.toChecksumString().substring(2);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < body.length(); i += 4) {
			out.add(body.substring(i, i + 4));
		}
		return Collections.unmodifiableList(out);
	}

	public static String head(EthAddress a) {
		return a.toChecksumString().substring(2, 8);
	}

	public static String tail(EthAddress a) {
		String s = a.toChecksumString();
		return s.substring(s.length() - 6);
	}
}
