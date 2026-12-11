package com.professor.zerion.android.contact.identity;

import javax.annotation.Nullable;

public final class IdentityDisplay {

	public static final int VERSION_CLASSICAL = 1;
	public static final int VERSION_HYBRID = 2;

	private IdentityDisplay() {
	}

	public static boolean hasHybrid(@Nullable byte[] mlDsaPub) {
		return mlDsaPub != null && mlDsaPub.length > 0;
	}

	@Nullable
	public static String hybridFingerprint(byte[] signingPub,
			@Nullable byte[] mlDsaPub) {
		if (!hasHybrid(mlDsaPub)) return null;
		return IdentityFingerprint.forIdentity(signingPub, mlDsaPub);
	}

	public static String classicalFingerprint(byte[] signingPub) {
		return IdentityFingerprint.forSigningPub(signingPub);
	}

	public static final class Own {

		@Nullable
		public final String hybrid;
		public final String classical;

		Own(@Nullable String hybrid, String classical) {
			this.hybrid = hybrid;
			this.classical = classical;
		}
	}

	public static Own own(byte[] signingPub, @Nullable byte[] mlDsaPub) {
		return new Own(hybridFingerprint(signingPub, mlDsaPub),
				classicalFingerprint(signingPub));
	}

	public static String label(String format) {
		String s = String.format(format, "").trim();
		while (!s.isEmpty() && (s.endsWith(":") || s.endsWith("\uFF1A"))) {
			s = s.substring(0, s.length() - 1).trim();
		}
		return s;
	}

	public static String wrapped(String fingerprint) {
		String[] groups = fingerprint.trim().split(" +");
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < groups.length; i++) {
			if (i > 0) sb.append(i % 2 == 0 ? '\n' : ' ');
			sb.append(groups[i]);
		}
		return sb.toString();
	}

	public static String lines(byte[] signingPub, @Nullable byte[] mlDsaPub,
			String hybridFormat, String classicalFormat) {
		String classical = String.format(classicalFormat,
				classicalFingerprint(signingPub));
		String hybrid = hybridFingerprint(signingPub, mlDsaPub);
		if (hybrid == null) return classical;
		return String.format(hybridFormat, hybrid) + "\n" + classical;
	}
}
