package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorClient {

	public static final int ATTEMPTS = 3;
	public static final long BACKOFF_MS = 1_000L;
	public static final int STATUS_OK = 200;
	public static final int MAX_REFUSAL_TEXT = 8 * 1024;
	private static final Pattern HASH = Pattern.compile("^[0-9A-F]{64}$");

	public interface Sleeper {
		void sleep(long ms) throws InterruptedException;
	}

	public interface Reader {
		@Nullable
		Answer read(String url, String isolationTag);

		@Nullable
		default Answer readBriefly(String url, String isolationTag) {
			return read(url, isolationTag);
		}
	}

	public static final class Answer {

		public final int status;
		public final String body;

		public Answer(int status, String body) {
			this.status = status;
			this.body = body;
		}
	}

	public static final class QuoteRequest {

		public final ThorAsset from;
		public final SwapAsset to;
		public final BigInteger amount1e8;
		public final String destination;
		public final SwapAddress.Checked target;
		public final int toleranceBps;
		@Nullable
		public final ThorAffiliate.Fee affiliate;

		public QuoteRequest(ThorAsset from, ThorAsset to, BigInteger amount1e8,
				String destination, int toleranceBps,
				@Nullable ThorAffiliate.Fee affiliate) {
			this(from, SwapAsset.of(to), amount1e8, new SwapAddress.Checked(
					SwapChain.valueOf(to.chain), destination, false),
					toleranceBps, affiliate);
		}

		public QuoteRequest(ThorAsset from, SwapAsset to, BigInteger amount1e8,
				SwapAddress.Checked target, int toleranceBps,
				@Nullable ThorAffiliate.Fee affiliate) {
			this.from = from;
			this.to = to;
			this.amount1e8 = amount1e8;
			this.destination = target.memo;
			this.target = target;
			this.toleranceBps = toleranceBps;
			this.affiliate = affiliate;
		}
	}

	public static final class Snapshot {

		public final EthEndpoint endpoint;
		public final ThorInbound inbound;
		public final ThorMimir mimir;
		public final long height;
		public final ThorVaults vaults;
		@Nullable
		public final ThorPools pools;
		@Nullable
		public final ThorQuote quote;
		@Nullable
		public final ThorName name;

		public Snapshot(EthEndpoint endpoint, ThorInbound inbound,
				ThorMimir mimir, long height, ThorVaults vaults,
				@Nullable ThorPools pools, @Nullable ThorQuote quote) {
			this(endpoint, inbound, mimir, height, vaults, pools, quote, null);
		}

		private Snapshot(EthEndpoint endpoint, ThorInbound inbound,
				ThorMimir mimir, long height, ThorVaults vaults,
				@Nullable ThorPools pools, @Nullable ThorQuote quote,
				@Nullable ThorName name) {
			this.endpoint = endpoint;
			this.inbound = inbound;
			this.mimir = mimir;
			this.height = height;
			this.vaults = vaults;
			this.pools = pools;
			this.quote = quote;
			this.name = name;
		}

		public Snapshot withQuote(@Nullable ThorQuote next) {
			return new Snapshot(endpoint, inbound, mimir, height, vaults, pools,
					next, name);
		}

		public Snapshot withName(@Nullable ThorName next) {
			return new Snapshot(endpoint, inbound, mimir, height, vaults, pools,
					quote, next);
		}
	}

	private final EthEndpoint endpoint;
	private final Reader reader;
	private final String tag;
	private final ThorAffiliate.Route route;
	private final Sleeper sleeper;

	public ThorClient(EthEndpoint endpoint, Reader reader, String tag,
			ThorAffiliate.Route route, Sleeper sleeper) {
		if (!route.enabled) throw new IllegalArgumentException("route");
		this.endpoint = endpoint;
		this.reader = reader;
		this.tag = tag;
		this.route = route;
		this.sleeper = sleeper;
	}

	private String base() {
		String u = endpoint.url;
		while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
		return u + route.apiPrefix;
	}

	@Nullable
	private String fetch(String path) throws SwapException {
		return fetch(path, false);
	}

	static boolean refusal(Answer a) {
		if (a.status < 400 || a.status > 599
				|| a.body.length() > MAX_REFUSAL_TEXT) {
			return false;
		}
		try {
			Map<String, Object> m = ThorJson.obj(ThorJson.root(a.body));
			return m.get("code") instanceof BigDecimal
					&& m.get("message") instanceof String;
		} catch (SwapException e) {
			return false;
		}
	}

	@Nullable
	private String fetch(String path, boolean mayBeRefused)
			throws SwapException {
		String url = base() + path;
		for (int i = 0; i < ATTEMPTS; i++) {
			Answer answer = reader.read(url, tag);
			if (answer != null) {
				if (answer.status == STATUS_OK) return answer.body;
				if (mayBeRefused && refusal(answer)) {
					throw new SwapException(SwapException.Reason.REFUSED);
				}
			}
			if (i + 1 < ATTEMPTS) {
				try {
					sleeper.sleep(BACKOFF_MS << i);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					throw new SwapException(SwapException.Reason.UNREACHABLE);
				}
			}
		}
		return null;
	}

	public ThorInbound inbound() throws SwapException {
		return ThorInbound.parse(fetch("/inbound_addresses"));
	}

	public ThorMimir mimir() throws SwapException {
		return ThorMimir.parse(fetch("/mimir"));
	}

	public ThorVaults vaults() throws SwapException {
		return ThorVaults.parse(fetch("/vaults/asgard"));
	}

	public ThorPools pools() throws SwapException {
		return ThorPools.parse(fetch("/pools"));
	}

	public long lastBlock() throws SwapException {
		long best = -1;
		for (Object o : ThorJson.arr(ThorJson.root(fetch("/lastblock")))) {
			Map<String, Object> m = ThorJson.obj(o);
			best = Math.max(best, ThorJson.uintLong(m, "thorchain"));
		}
		if (best <= 0) throw ThorJson.malformed();
		return best;
	}

	public ThorQuote quote(QuoteRequest r) throws SwapException {
		StringBuilder q = new StringBuilder("/quote/swap?from_asset=");
		q.append(r.from.pool()).append("&to_asset=").append(safe(r.to.pool()))
				.append("&amount=").append(r.amount1e8.toString())
				.append("&destination=").append(safe(r.destination))
				.append("&streaming_interval=")
				.append(ThorMemo.STREAMING_INTERVAL)
				.append("&streaming_quantity=")
				.append(ThorMemo.STREAMING_QUANTITY)
				.append("&liquidity_tolerance_bps=").append(r.toleranceBps);
		ThorAffiliate.Fee fee = r.affiliate;
		if (fee != null) {
			q.append("&affiliate=").append(safe(fee.name))
					.append("&affiliate_bps=").append(fee.bps);
		}
		return ThorQuote.parse(fetch(q.toString(), true),
				r.from.onEthereum());
	}

	public ThorPreview preview(ThorAsset from, SwapAsset to,
			BigInteger amount1e8, @Nullable ThorAffiliate.Fee fee)
			throws SwapException {
		StringBuilder q = new StringBuilder("/quote/swap?from_asset=");
		q.append(from.pool()).append("&to_asset=").append(safe(to.pool()))
				.append("&amount=").append(amount1e8.toString())
				.append("&streaming_interval=")
				.append(ThorMemo.STREAMING_INTERVAL)
				.append("&streaming_quantity=")
				.append(ThorMemo.STREAMING_QUANTITY);
		if (fee != null) {
			q.append("&affiliate=").append(safe(fee.name))
					.append("&affiliate_bps=").append(fee.bps);
		}
		Answer answer = reader.readBriefly(base() + q, tag);
		if (answer == null) {
			throw new SwapException(SwapException.Reason.UNREACHABLE);
		}
		if (answer.status == STATUS_OK) return ThorPreview.parse(answer.body);
		if (refusal(answer)) {
			ThorPreview small = ThorPreview.refusedAsTooSmall(answer.body,
					amount1e8);
			if (small != null) return small;
			throw new SwapException(SwapException.Reason.REFUSED);
		}
		throw new SwapException(SwapException.Reason.UNREACHABLE);
	}

	@Nullable
	public ThorName nameOrNull(String name) {
		try {
			if (!ThorName.valid(name)) return null;
			Answer answer = reader.readBriefly(
					base() + "/thorname/" + safe(name), tag);
			if (answer == null || answer.status != STATUS_OK) return null;
			return ThorName.parse(answer.body);
		} catch (SwapException e) {
			return null;
		}
	}

	public ThorStatus status(String txHash) throws SwapException {
		if (!HASH.matcher(txHash).matches()) throw ThorJson.malformed();
		return ThorStatus.parse(fetch("/tx/status/" + txHash));
	}

	public Snapshot state(@Nullable QuoteRequest request, boolean withPools)
			throws SwapException {
		ThorInbound inbound = inbound();
		ThorMimir mimir = mimir();
		long height = lastBlock();
		ThorVaults vaults = vaults();
		ThorPools pools = withPools ? pools() : null;
		ThorQuote quote = request == null ? null : quote(request);
		return new Snapshot(endpoint, inbound, mimir, height, vaults, pools,
				quote);
	}

	static String safe(String value) throws SwapException {
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
					|| (c >= '0' && c <= '9') || c == '.' || c == '-'
					|| c == '_';
			if (!ok) throw new SwapException(SwapException.Reason.MALFORMED);
		}
		if (value.isEmpty()) throw new SwapException(SwapException.Reason.MALFORMED);
		return value;
	}
}
