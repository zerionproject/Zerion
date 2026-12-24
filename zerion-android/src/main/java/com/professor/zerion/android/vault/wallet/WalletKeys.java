package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

@NotNullByDefault
public final class WalletKeys {

	public enum Kind {
		ETH_PRIVATE_KEY(true),
		ETH_ADDRESS(false),
		BTC_ACCOUNT_KEY(true),
		BTC_PATH(false),
		BTC_FIRST_ADDRESS(false),
		XMR_SPEND_KEY(true),
		XMR_VIEW_KEY(true),
		XMR_ADDRESS(false);

		public final boolean secret;

		Kind(boolean secret) {
			this.secret = secret;
		}
	}

	public static final class Value {

		public final Kind kind;
		public final char[] text;

		Value(Kind kind, char[] text) {
			this.kind = kind;
			this.text = text;
		}
	}

	public static final class UnavailableException extends Exception {

		public UnavailableException() {
			super("not available");
		}
	}

	public static final class Builder {

		private final WalletCoin coin;
		private final List<Value> values = new ArrayList<>();

		public Builder(WalletCoin coin) {
			this.coin = coin;
		}

		public Builder add(Kind kind, char[] text) {
			values.add(new Value(kind, text));
			return this;
		}

		public WalletKeys build() {
			return new WalletKeys(coin, values);
		}

		public void wipe() {
			for (Value v : values) Arrays.fill(v.text, '\0');
			values.clear();
		}
	}

	public final WalletCoin coin;
	private final List<Value> values;
	private volatile boolean wiped;

	private WalletKeys(WalletCoin coin, List<Value> values) {
		this.coin = coin;
		this.values = Collections.unmodifiableList(new ArrayList<>(values));
	}

	public List<Value> values() {
		return values;
	}

	public boolean wiped() {
		return wiped;
	}

	public void wipe() {
		wiped = true;
		for (Value v : values) Arrays.fill(v.text, '\0');
	}
}
