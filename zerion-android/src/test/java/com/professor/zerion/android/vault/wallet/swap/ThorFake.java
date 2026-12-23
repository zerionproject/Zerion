package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;

import java.math.BigInteger;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

final class ThorFake implements ThorClient.Reader {

	static final String A = "https://thornode.alpha-example.org";
	static final String B = "https://api.beta-example.net/thor";
	static final String VAULT = "0x2c3d4e5f60718293a4b5c6d7e8f9012345678901";
	static final String ROUTER = EthAddressGuard.ROUTER_V4_1.toLowerCase(Locale.ROOT);
	static final String BTC_VAULT = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu";
	static final String BTC_OTHER = "bc1qnjg0jd8228aq7egyzacy8cys3knf9xvrerkf9g";
	static final String VAULT_KEY = "thorpub1addwnpepq0vaultkeyofthefakenode"
			+ "0000000000000000000000000000001";
	static final String OTHER_KEY = "thorpub1addwnpepq0vaultkeyofthefakenode"
			+ "0000000000000000000000000000002";
	static final long NOW = 1_765_800_000L;
	static final String REFUSAL = "{\"code\":3,\"message\":\"failed to "
			+ "simulate swap: invalid request\",\"details\":[]}";
	static final String NO_NAME = "{\"code\":5,\"message\":\"THORName "
			+ "does not exist: not found\",\"details\":[]}";
	static final String LIVE_WARNING = "Do not cache this response. Do not "
			+ "send funds after the expiry. Rapid streaming time is a "
			+ "best-case estimate. Actual execution may take longer due to "
			+ "direction skipping, swap failures, or queue budget limits.";

	static final String NO_ID =
			"0000000000000000000000000000000000000000000000000000000000000000";
	static final String PAID_ID =
			"7B31C0A95D2E4F6681A7C3D05E9F214B6A8D0C37E52F9B146D80A3C7E15F2B94";
	static final String PAID_AGAIN_ID =
			"C4E82A17F5093D6BB8E1A46C2D7F905E3A1B68D4F27C09E5B3A6D18F4C720E9A";
	static final String INBOUND_ID =
			"2D94E7A1B60C3F58D7A2E9146B0C5F83A7D1E4926C0B5F38D2A7E1946B3C0F5D";
	static final String FEE_TO = SwapAddressKit.account("thor",
			SwapAddressKit.bytes(20, 0x51));
	static final String FEE_ALSO_TO = SwapAddressKit.account("thor",
			SwapAddressKit.bytes(20, 0x52));
	static final String MODULE = SwapAddressKit.account("thor",
			SwapAddressKit.bytes(20, 0x61));

	static final class Answer {

		private final List<String> planned = new ArrayList<>();
		private final List<String> sent = new ArrayList<>();
		private boolean signed = true;
		private boolean plannedBack;

		Answer plannedAsRefund() {
			plannedBack = true;
			return this;
		}

		Answer fee(String to, long rune) {
			return add(NO_ID, SwapAsset.rune(), to, BigInteger.valueOf(rune),
					false);
		}

		Answer pay(String id, SwapAsset asset, String to, BigInteger thor) {
			return add(id, asset, to, thor, false);
		}

		Answer refund(String id, SwapAsset asset, String to, BigInteger thor) {
			return add(id, asset, to, thor, true);
		}

		Answer unsigned() {
			signed = false;
			return this;
		}

		private Answer add(String id, SwapAsset asset, String to,
				BigInteger thor, boolean refund) {
			String coin = "{\"asset\":\"" + asset.pool() + "\",\"amount\":\""
					+ thor + "\"}";
			planned.add("{\"chain\":\"" + asset.chain + "\",\"to_address\":\""
					+ to + "\",\"coin\":" + coin + ",\"refund\":"
					+ (refund || plannedBack) + "}");
			sent.add("{\"id\":\"" + id + "\",\"chain\":\"" + asset.chain
					+ "\",\"from_address\":\"" + MODULE
					+ "\",\"to_address\":\"" + to + "\",\"coins\":[" + coin
					+ "],\"gas\":[{\"asset\":\"" + asset.pool()
					+ "\",\"amount\":\"1000\"}],\"memo\":\""
					+ (refund ? "REFUND:" : "OUT:") + INBOUND_ID + "\"}");
			return this;
		}

		String json() {
			return "{\"tx\":{\"id\":\"" + INBOUND_ID + "\"},"
					+ "\"planned_out_txs\":[" + String.join(",", planned)
					+ "],\"out_txs\":[" + String.join(",", sent)
					+ "],\"stages\":{\"inbound_observed\":{"
					+ "\"pre_confirmation_count\":93,\"final_count\":93,"
					+ "\"completed\":true},"
					+ "\"inbound_confirmation_counted\":{"
					+ "\"remaining_confirmation_seconds\":0,"
					+ "\"completed\":true},"
					+ "\"inbound_finalised\":{\"completed\":true},"
					+ "\"swap_status\":{\"pending\":false},"
					+ "\"swap_finalised\":{\"completed\":true},"
					+ "\"outbound_signed\":{\"completed\":" + signed + "}}}";
		}
	}

	static BigInteger units(SwapJournal.Record r) {
		int more = r.to.decimals - ThorAsset.THOR_DECIMALS;
		if (more == 0) return r.expectedOut;
		return more > 0 ? r.expectedOut.divide(BigInteger.TEN.pow(more))
				: r.expectedOut.multiply(BigInteger.TEN.pow(-more));
	}

	static String completed(SwapJournal.Record r) {
		return new Answer().fee(FEE_TO, 2_872_204L)
				.pay(PAID_ID, r.to, r.destination, units(r)).json();
	}

	static final class Node {

		boolean halted;
		boolean globalPaused;
		boolean chainPaused;
		final Map<String, Long> mimir = new LinkedHashMap<>();

		Node() {
			mimir.put("HALTTRADING", 0L);
		}
		long height = 1_000;
		String vault = VAULT;
		String quoteVault = VAULT;
		String router = ROUTER;
		String quoteRouter = ROUTER;
		boolean retiring;
		String btcVault = BTC_VAULT;
		String btcQuoteVault = BTC_VAULT;
		boolean btcRetiring;
		boolean btcHalted;
		boolean btcPaused;
		String btcGasRate = "10";
		@Nullable
		String btcGasUnits = "satsperbyte";
		String quoteGasRate = "12";
		@Nullable
		String quoteGasUnits = "satsperbyte";
		BigInteger expectedOut = new BigInteger("29800000000");
		long expiry = NOW + 900;
		int totalBps = 77;
		int slippageBps = 10;
		BigInteger feeAffiliate = BigInteger.valueOf(150_000_000L);
		BigInteger feeOutbound = BigInteger.valueOf(50_000_000L);
		BigInteger feeLiquidity = BigInteger.valueOf(30_000_000L);
		BigInteger recommendedMin = BigInteger.valueOf(1_000_000L);
		BigInteger dust = BigInteger.ONE;
		@Nullable
		String feeAssetOverride;
		@Nullable
		String memoOverride;
		@Nullable
		String warning = LIVE_WARNING;
		boolean withPrices = true;
		boolean dropAffiliateInMemo;
		@Nullable
		String status;
		final Map<String, String> statusByHash = new LinkedHashMap<>();
		final Map<String, String> chains = new LinkedHashMap<>();
		final Set<String> stoppedChains = new HashSet<>();
		final List<String[]> morePools = new ArrayList<>();
		final Map<String, String> poolStatus = new HashMap<>();
		final Set<String> poolsHalted = new HashSet<>();
		final List<String[]> moreVaults = new ArrayList<>();
		final Map<String, String> poolBalance = new HashMap<>();
		final Map<String, String> poolPrice = new HashMap<>();
		final Map<String, String> chainRouters = new HashMap<>();
		final Map<String, Integer> poolDecimals = new HashMap<>();
		final Set<String> refusedDestinations = new HashSet<>();
		boolean refuseQuotes;
		boolean refuseNamedQuotes;
		int refusalStatus = 400;
		String refusalBody = REFUSAL;
		boolean quotesDown;
		String nameText = ThorAffiliate.NAME;
		@Nullable
		String nameOwner = ThorAffiliate.NAME_OWNER;
		long nameExpiry = 5_000_000L;
		boolean nameDown;
		@Nullable
		String vaultKey = VAULT_KEY;

		BigInteger feeTotal() {
			return feeAffiliate.add(feeOutbound).add(feeLiquidity);
		}
	}

	final Node a = new Node();
	final Node b = new Node();
	final List<String> urls = new ArrayList<>();
	final List<String> tags = new ArrayList<>();
	boolean offline;
	@Nullable
	Runnable onStatus;

	ThorFake() {
		b.expectedOut = new BigInteger("29810000000");
	}

	void chain(SwapChain chain, String address) {
		a.chains.put(chain.id(), address);
		b.chains.put(chain.id(), address);
	}

	void pool(String asset, String balance, String price) {
		a.morePools.add(new String[] {asset, balance, price});
		b.morePools.add(new String[] {asset, balance, price});
	}

	static String vaultOf(SwapChain chain) {
		if (chain == SwapChain.BTC) return BTC_VAULT;
		if (chain == SwapChain.ETH) return VAULT;
		try {
			return SwapAddressKit.sample(chain, 0x51);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	static final String BSC_USDT =
			"BSC.USDT-0X55D398326F99059FF775485246999027B3197955";
	static final String BASE_USDC =
			"BASE.USDC-0X833589FCD6EDB6E08F4C7C32D4F71B54BDA02913";
	static final String TRON_USDT =
			"TRON.USDT-TR7NHQJEKQXGTCI8Q8ZY4PL8OTSZGJLJ6T";

	static String nativePool(SwapChain chain) {
		switch (chain) {
			case BSC:
				return "BSC.BNB";
			case AVAX:
				return "AVAX.AVAX";
			case BASE:
				return "BASE.ETH";
			case GAIA:
				return "GAIA.ATOM";
			case TRON:
				return "TRON.TRX";
			case THOR:
				return SwapAsset.RUNE_POOL;
			default:
				return chain.id() + "." + chain.id();
		}
	}

	ThorFake wide() {
		for (SwapChain c : SwapChain.values()) {
			if (c == SwapChain.BTC || c == SwapChain.ETH || c == SwapChain.THOR) {
				continue;
			}
			chain(c, vaultOf(c));
			pool(nativePool(c), "900000000000000", "100000000");
		}
		pool(BSC_USDT, "800000000000000", "100000000");
		pool(BASE_USDC, "800000000000000", "100000000");
		pool(TRON_USDT, "800000000000000", "100000000");
		return this;
	}

	static EthEndpoint endpoint(String url) {
		EthEndpoint e = ThorEndpoints.parse(url);
		if (e == null) throw new IllegalStateException(url);
		return e;
	}

	@Nullable
	@Override
	public ThorClient.Answer read(String url, String isolationTag) {
		urls.add(url);
		tags.add(isolationTag);
		if (offline) return null;
		Node n = url.startsWith(A + "/thorchain") ? a
				: url.startsWith(B + "/thorchain") ? b : null;
		if (n == null) return null;
		String rest = url.substring(url.indexOf("/thorchain")
				+ "/thorchain".length());
		if (rest.startsWith("/thorname/")) {
			if (n.nameDown) return null;
			String owner = n.nameOwner;
			if (owner == null || !rest.equals("/thorname/" + n.nameText)) {
				return new ThorClient.Answer(404, NO_NAME);
			}
			return new ThorClient.Answer(200, "{\"name\":\"" + n.nameText
					+ "\",\"expire_block_height\":" + n.nameExpiry
					+ ",\"owner\":\"" + owner + "\",\"preferred_asset\":"
					+ "\"ETH.DAI-0X6B175474E89094C44DA98B954EEDEAC495271D0F\","
					+ "\"affiliate_collector_rune\":\"0\",\"aliases\":[]}");
		}
		if (rest.startsWith("/quote/swap?")) {
			if (n.quotesDown) return null;
			Map<String, String> q = query(rest.substring(
					"/quote/swap?".length()));
			if (n.refuseQuotes || (n.refuseNamedQuotes
					&& ThorAffiliate.NAME.equals(q.get("affiliate")))
					|| n.refusedDestinations.contains(q.get("destination"))) {
				return new ThorClient.Answer(n.refusalStatus, n.refusalBody);
			}
		}
		String body = body(n, rest);
		return body == null ? null : new ThorClient.Answer(200, body);
	}

	long count(String part) {
		long n = 0;
		for (String u : urls) if (u.contains(part)) n++;
		return n;
	}

	@Nullable
	String get(String url, String isolationTag) {
		ThorClient.Answer answer = read(url, isolationTag);
		return answer == null || answer.status != 200 ? null : answer.body;
	}

	@Nullable
	private String body(Node n, String rest) {
		if (rest.equals("/inbound_addresses")) return inbound(n);
		if (rest.equals("/mimir")) return mimir(n);
		if (rest.equals("/lastblock")) return lastBlock(n);
		if (rest.equals("/vaults/asgard")) return vaults(n);
		if (rest.equals("/pools")) return pools(n);
		if (rest.startsWith("/quote/swap?")) {
			return quote(n, query(rest.substring("/quote/swap?".length())));
		}
		if (rest.startsWith("/tx/status/")) {
			Runnable hook = onStatus;
			onStatus = null;
			if (hook != null) hook.run();
			String id = rest.substring("/tx/status/".length());
			String byHash = n.statusByHash.get(id);
			return byHash != null ? byHash : n.status;
		}
		return null;
	}

	private static Map<String, String> query(String q) {
		Map<String, String> out = new LinkedHashMap<>();
		for (String p : q.split("&")) {
			int eq = p.indexOf('=');
			try {
				out.put(p.substring(0, eq), URLDecoder.decode(p.substring(eq + 1),
						StandardCharsets.UTF_8.name()));
			} catch (java.io.UnsupportedEncodingException e) {
				throw new IllegalStateException(e);
			}
		}
		return out;
	}

	static String inbound(Node n) {
		return "[{\"chain\":\"BTC\",\"address\":\"" + n.btcVault
				+ "\",\"halted\":" + n.btcHalted
				+ ",\"global_trading_paused\":false,"
				+ "\"chain_trading_paused\":" + n.btcPaused
				+ ",\"gas_rate\":\"" + n.btcGasRate + "\""
				+ (n.btcGasUnits == null ? ""
				: ",\"gas_rate_units\":\"" + n.btcGasUnits + "\"") + "},"
				+ "{\"chain\":\"ETH\",\"address\":\"" + n.vault
				+ "\",\"router\":\"" + n.router + "\",\"halted\":" + n.halted
				+ ",\"global_trading_paused\":" + n.globalPaused
				+ ",\"chain_trading_paused\":" + n.chainPaused
				+ ",\"gas_rate\":\"3\"}" + moreInbound(n) + "]";
	}

	private static String moreInbound(Node n) {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, String> e : n.chains.entrySet()) {
			sb.append(",{\"chain\":\"").append(e.getKey())
					.append("\",\"address\":\"").append(e.getValue())
					.append('"');
			String router = n.chainRouters.get(e.getKey());
			if (router != null) {
				sb.append(",\"router\":\"").append(router).append('"');
			}
			sb.append(",\"halted\":")
					.append(n.stoppedChains.contains(e.getKey()))
					.append(",\"global_trading_paused\":").append(n.globalPaused)
					.append(",\"chain_trading_paused\":false,")
					.append("\"gas_rate\":\"3\"}");
		}
		return sb.toString();
	}

	static String mimir(Node n) {
		StringBuilder sb = new StringBuilder("{");
		for (Map.Entry<String, Long> e : n.mimir.entrySet()) {
			if (sb.length() > 1) sb.append(',');
			sb.append('"').append(e.getKey()).append("\":").append(e.getValue());
		}
		return sb.append('}').toString();
	}

	static String lastBlock(Node n) {
		return "[{\"chain\":\"BTC\",\"thorchain\":" + n.height
				+ "},{\"chain\":\"ETH\",\"thorchain\":" + n.height + "}]";
	}

	static String vaults(Node n) {
		String key = n.vaultKey == null ? ""
				: "\"pub_key\":\"" + n.vaultKey + "\",";
		return "[{" + key + "\"status\":\"" + (n.retiring ? ThorVaults.RETIRING
				: ThorVaults.ACTIVE) + "\",\"addresses\":[{\"chain\":\"ETH\","
				+ "\"address\":\"" + VAULT + "\"}]},"
				+ "{" + key + "\"status\":\"" + (n.btcRetiring
				? ThorVaults.RETIRING
				: ThorVaults.ACTIVE) + "\",\"addresses\":[{\"chain\":\"BTC\","
				+ "\"address\":\"" + n.btcVault + "\"}]},"
				+ "{\"pub_key\":\"" + OTHER_KEY + "\",\"status\":\""
				+ ThorVaults.ACTIVE + "\",\"addresses\":"
				+ "[{\"chain\":\"ETH\",\"address\":"
				+ "\"0x0000000000000000000000000000000000000abc\"}]}"
				+ moreVaults(n) + "]";
	}

	private static String moreVaults(Node n) {
		StringBuilder sb = new StringBuilder();
		for (String[] v : n.moreVaults) {
			sb.append(",{");
			if (v.length < 4 || v[3] != null) {
				sb.append("\"pub_key\":\"").append(v.length < 4 ? OTHER_KEY
						: v[3]).append("\",");
			}
			sb.append("\"status\":\"").append(v[0])
					.append("\",\"addresses\":[{\"chain\":\"").append(v[1])
					.append("\",\"address\":\"").append(v[2]).append("\"}]}");
		}
		return sb.toString();
	}

	static String pools(Node n) {
		StringBuilder sb = new StringBuilder("[");
		pool(sb, ThorAsset.BTC.pool(), "500000000000", "10000000000000", n);
		sb.append(',');
		pool(sb, ThorAsset.ETH.pool(), "1000000000000", "300000000000", n);
		sb.append(',');
		pool(sb, ThorAsset.DAI.pool(), "100000000000000", "100000000", n);
		sb.append(',');
		pool(sb, ThorAsset.USDT.pool(), "100000000000000", "100000000", n);
		for (String[] p : n.morePools) {
			sb.append(',');
			pool(sb, p[0], p[1], p[2], n);
		}
		return sb.append(']').toString();
	}

	private static void pool(StringBuilder sb, String asset, String balance,
			String price, Node n) {
		String status = n.poolStatus.get(asset);
		String changed = n.poolBalance.get(asset);
		if (changed != null) balance = changed;
		String priced = n.poolPrice.get(asset);
		if (priced != null) price = priced;
		sb.append("{\"asset\":\"").append(asset).append("\",\"status\":\"")
				.append(status == null ? ThorPools.AVAILABLE : status)
				.append("\",\"balance_asset\":\"")
				.append(balance).append('"');
		if (n.poolsHalted.contains(asset)) {
			sb.append(",\"trading_halted\":true");
		}
		Integer decimals = n.poolDecimals.get(asset);
		if (decimals != null) sb.append(",\"decimals\":").append(decimals);
		if (n.withPrices) {
			sb.append(",\"asset_tor_price\":\"").append(price).append('"');
		}
		sb.append('}');
	}

	private static final String[][] NODE_CODES = {
			{"THOR.RUNE", "r"}, {"GAIA.ATOM", "g"}, {"DOGE.DOGE", "d"},
			{"LTC.LTC", "l"}, {"BCH.BCH", "c"}, {"AVAX.AVAX", "a"},
			{"BSC.BNB", "s"}, {"BASE.ETH", "f"}, {"XRP.XRP", "x"},
			{"TRON.TRX", "tr"}, {"SOL.SOL", "o"}, {"ZEC.ZEC", "z"}};

	static String nodeAsset(String pool) {
		if (pool.equals(ThorAsset.ETH.pool())) return "e";
		for (String[] code : NODE_CODES) {
			if (code[0].equals(pool)) return code[1];
		}
		int dash = pool.indexOf('-');
		return dash < 0 ? pool : pool.substring(0, dash);
	}

	static String quote(Node n, Map<String, String> q) {
		String to = q.get("to_asset");
		String dest = q.get("destination");
		String aff = q.get("affiliate");
		String bps = q.get("affiliate_bps");
		String memo = n.memoOverride;
		if (memo == null) {
			String liq = q.get("liquidity_tolerance_bps");
			BigInteger limit = liq == null ? BigInteger.ZERO
					: n.expectedOut.multiply(BigInteger.valueOf(
					10_000L - Long.parseLong(liq))).divide(
					BigInteger.valueOf(10_000L));
			memo = "=:" + nodeAsset(to) + ":" + dest + ":" + limit + "/1/0";
			if (aff != null && !n.dropAffiliateInMemo) {
				memo += ":" + aff + ":" + bps;
			}
		}
		BigInteger affiliate = aff == null ? BigInteger.ZERO : n.feeAffiliate;
		BigInteger total = n.feeOutbound.add(n.feeLiquidity).add(affiliate);
		boolean eth = q.get("from_asset").startsWith("ETH.");
		StringBuilder sb = new StringBuilder("{");
		if (dest != null) {
			sb.append("\"inbound_address\":\"").append(eth ? n.quoteVault
					: n.btcQuoteVault).append("\",");
		}
		if (eth && dest != null) {
			sb.append("\"router\":\"").append(n.quoteRouter).append("\",");
		}
		if (!eth) {
			sb.append("\"recommended_gas_rate\":\"").append(n.quoteGasRate)
					.append("\",");
			if (n.quoteGasUnits != null) {
				sb.append("\"gas_rate_units\":\"").append(n.quoteGasUnits)
						.append("\",");
			}
		}
		sb.append("\"expiry\":").append(n.expiry).append(',')
				.append("\"expected_amount_out\":\"").append(n.expectedOut)
				.append("\",")
				.append("\"fees\":{\"asset\":\"")
				.append(n.feeAssetOverride == null ? to : n.feeAssetOverride)
				.append("\",\"affiliate\":\"").append(affiliate)
				.append("\",\"outbound\":\"").append(n.feeOutbound)
				.append("\",\"liquidity\":\"").append(n.feeLiquidity)
				.append("\",\"total\":\"").append(total)
				.append("\",\"slippage_bps\":").append(n.slippageBps)
				.append(",\"total_bps\":").append(n.totalBps).append("},")
				.append("\"recommended_min_amount_in\":\"")
				.append(n.recommendedMin).append("\",")
				.append("\"dust_threshold\":\"").append(n.dust).append("\",")
				.append("\"total_swap_seconds\":24");
		if (dest != null) {
			sb.append(",\"memo\":\"").append(memo).append('"');
		}
		if (n.warning != null) {
			sb.append(",\"warning\":\"").append(n.warning).append('"');
		}
		return sb.append('}').toString();
	}

	ThorClient client(String url, String tag) {
		return new ThorClient(endpoint(url), this, tag,
				ThorAffiliate.Route.THORCHAIN, ms -> {
				});
	}

	ThorClient.Snapshot snapshot(String url, @Nullable ThorClient.QuoteRequest r,
			boolean withPools) throws SwapException {
		return client(url, "t").state(r, withPools);
	}
}
