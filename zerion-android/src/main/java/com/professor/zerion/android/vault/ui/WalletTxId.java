package com.professor.zerion.android.vault.ui;

import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.regex.Pattern;

@NotNullByDefault
final class WalletTxId {

	static final int LEAD = 8;
	static final int TAIL = 6;
	static final String GAP = "…";

	private static final Pattern PREFIXED =
			Pattern.compile("^0x[0-9a-f]{64}$");
	private static final Pattern BARE = Pattern.compile("^[0-9a-f]{64}$");

	private WalletTxId() {
	}

	static boolean valid(WalletCoin coin, String id) {
		Pattern form = coin == WalletCoin.ETH ? PREFIXED : BARE;
		return form.matcher(id).matches();
	}

	static String shorten(String id) {
		if (id.length() <= LEAD + TAIL + GAP.length()) return id;
		return id.substring(0, LEAD) + GAP
				+ id.substring(id.length() - TAIL);
	}
}
