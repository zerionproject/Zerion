package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public enum SwapChain {

	BTC("Bitcoin", 0L, "bitcoin"),
	ETH("Ethereum", 1L, "ethereum"),
	BSC("BNB Smart Chain", 56L, "ethereum"),
	AVAX("Avalanche", 43114L, "ethereum"),
	BASE("Base", 8453L, "ethereum"),
	LTC("Litecoin", 0L, "litecoin"),
	BCH("Bitcoin Cash", 0L, "bitcoincash"),
	DOGE("Dogecoin", 0L, "dogecoin"),
	ZEC("Zcash", 0L, "zcash"),
	GAIA("Cosmos Hub", 0L, "cosmos"),
	THOR("THORChain", 0L, "thorchain"),
	XRP("XRP Ledger", 0L, "ripple", "xrpl"),
	SOL("Solana", 0L, "solana"),
	TRON("Tron", 0L, "tron");

	public final String display;
	public final long evmChainId;
	private final List<String> schemes;

	SwapChain(String display, long evmChainId, String... schemes) {
		this.display = display;
		this.evmChainId = evmChainId;
		this.schemes = Collections.unmodifiableList(Arrays.asList(schemes));
	}

	public String id() {
		return name();
	}

	public boolean evm() {
		return evmChainId != 0L;
	}

	public boolean hasInbound() {
		return this != THOR;
	}

	public List<String> schemes() {
		return schemes;
	}

	@Nullable
	public static SwapChain of(String id) {
		for (SwapChain c : values()) if (c.name().equals(id)) return c;
		return null;
	}
}
