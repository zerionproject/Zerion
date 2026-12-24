package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class EthSameReviewTest {

	private static final EthSourceException.Reason UNREACHABLE =
			EthSourceException.Reason.UNREACHABLE;
	private static final EthSourceException.Reason DISAGREE =
			EthSourceException.Reason.DISAGREE;
	private static final EthSourceException.Reason REVERTED =
			EthSourceException.Reason.REVERTED;
	private static final BigInteger GWEI = FakeChainSource.GWEI;
	private static final EthAddress ROUTER =
			EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
	private static final String MEMO =
			"=:ETH.ETH:0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed:1e6/1/0"
					+ ":thor1d4nqvdxlxp4altn8z7gcckt8mt3nqg4s445stw:50";
	private static final byte[] FINGERPRINT = EthNetFake.filled(32, 7);
	private static final BigInteger HELD = BigInteger.TEN.pow(24);
	private static final BigInteger TOKENS = BigInteger.valueOf(5_000_000L);
	private static final EthTogether.Runner ONE_BY_ONE = tasks -> {
		for (Runnable r : tasks) r.run();
	};

	private enum Mode {
		OLD,
		AHEAD,
		THREADS
	}

	private static final class World {

		final EthFixture f = new EthFixture();
		final EthGatedSource gated = new EthGatedSource(f.source);
		final EthWallet wallet;
		boolean confirmed;
		@Nullable
		byte[] pending;

		World(Mode mode) {
			EthTogether.Runner runner = mode == Mode.OLD ? EthTogether.INLINE
					: mode == Mode.AHEAD ? ONE_BY_ONE : EthTogether.threads();
			wallet = new EthWallet(f.walletId, OWN, gated, f.journals, null,
					BigInteger.valueOf(500), f.wall::get, () -> true, runner);
			for (EthTokens.Token t : EthTokens.enabled()) {
				f.source.tokenBalance(t, OWN, HELD);
				f.source.answer(t.contract, Erc20Calls.allowance(OWN, ROUTER),
						FakeChainSource.word(0));
			}
		}
	}

	private interface Fault {
		void apply(World w);
	}

	private interface Review {
		Object run(World w) throws EthWalletException;
	}

	private static final Map<String, Fault> FAULTS = new LinkedHashMap<>();

	private static void fees(World w, long base, long normal, long fast,
			boolean disagree) {
		w.f.source.fees = new EthChainSource.Fees(
				GWEI.multiply(BigInteger.valueOf(base)),
				GWEI.multiply(BigInteger.valueOf(normal)),
				GWEI.multiply(BigInteger.valueOf(fast)), disagree);
	}

	private static void one(World w, EthAddress contract, byte[] call) {
		w.f.source.answer(contract, call, FakeChainSource.word(1));
	}

	static {
		FAULTS.put("code unreachable",
				w -> w.gated.fail.put("code", UNREACHABLE));
		FAULTS.put("code disputed", w -> w.gated.fail.put("code", DISAGREE));
		FAULTS.put("destination is a contract",
				w -> w.f.source.codes.put(DEST, new byte[] {1}));
		FAULTS.put("contract confirmed", w -> {
			w.f.source.codes.put(DEST, new byte[] {1});
			w.confirmed = true;
		});
		FAULTS.put("nonces disputed",
				w -> w.gated.fail.put("nonces", DISAGREE));
		FAULTS.put("nonces ahead", w -> w.f.source.nonces =
				new EthChainSource.Nonces(BigInteger.valueOf(5),
						BigInteger.valueOf(5), BigInteger.valueOf(5)));
		FAULTS.put("fees unreachable",
				w -> w.gated.fail.put("fees", UNREACHABLE));
		FAULTS.put("fees disagree", w -> fees(w, 10, 1, 2, true));
		FAULTS.put("tip too high", w -> fees(w, 10, 60, 60, false));
		FAULTS.put("base fee too high", w -> fees(w, 300, 1, 2, false));
		FAULTS.put("simulate reverts",
				w -> w.gated.fail.put("simulate", REVERTED));
		FAULTS.put("simulate unreachable",
				w -> w.gated.fail.put("simulate", UNREACHABLE));
		FAULTS.put("gas estimate too high",
				w -> w.f.source.estimate = BigInteger.valueOf(10_000_000L));
		FAULTS.put("gas estimate above plain",
				w -> w.f.source.estimate = BigInteger.valueOf(30_000L));
		FAULTS.put("head disputed", w -> w.gated.fail.put("head", DISAGREE));
		FAULTS.put("balance unreachable",
				w -> w.gated.fail.put("balance", UNREACHABLE));
		FAULTS.put("no ether",
				w -> w.f.source.balances.put(OWN, BigInteger.ZERO));
		FAULTS.put("little ether",
				w -> w.f.source.balances.put(OWN, BigInteger.valueOf(1000)));
		FAULTS.put("no tokens", w -> {
			for (EthTokens.Token t : EthTokens.enabled()) {
				w.f.source.tokenBalance(t, OWN, BigInteger.ZERO);
			}
		});
		FAULTS.put("wrong chain",
				w -> w.f.source.chainId = BigInteger.valueOf(5));
		FAULTS.put("chain unreachable",
				w -> w.gated.fail.put("chainId", UNREACHABLE));
		FAULTS.put("held read unreachable", w -> w.gated.fail.put(
				EthGatedSource.selector(Erc20Calls.balanceOf(OWN)),
				UNREACHABLE));
		FAULTS.put("usdt deprecated",
				w -> w.f.source.usdt(true, false, 0, 0, false));
		FAULTS.put("usdt upgraded",
				w -> w.f.source.usdt(false, true, 0, 0, false));
		FAULTS.put("usdt fee", w -> w.f.source.usdt(false, false, 10, 5, false));
		FAULTS.put("usdt paused",
				w -> w.f.source.usdt(false, false, 0, 0, true));
		FAULTS.put("usdt own blocked", w -> one(w, EthTokens.USDT.contract,
				Erc20Calls.isBlackListed(OWN)));
		FAULTS.put("usdt destination blocked", w -> one(w,
				EthTokens.USDT.contract, Erc20Calls.isBlackListed(DEST)));
		FAULTS.put("usdt router blocked", w -> one(w,
				EthTokens.USDT.contract, Erc20Calls.isBlackListed(ROUTER)));
		FAULTS.put("usdc paused", w -> w.f.source.usdc(true));
		FAULTS.put("usdc own blocked", w -> one(w, EthTokens.USDC.contract,
				Erc20Calls.isBlacklisted(OWN)));
		FAULTS.put("usdc destination blocked", w -> one(w,
				EthTokens.USDC.contract, Erc20Calls.isBlacklisted(DEST)));
		FAULTS.put("usdc router blocked", w -> one(w,
				EthTokens.USDC.contract, Erc20Calls.isBlacklisted(ROUTER)));
		FAULTS.put("paused read disputed", w -> w.gated.fail.put(
				EthGatedSource.selector(Erc20Calls.paused()), DISAGREE));
		FAULTS.put("blocked read unreachable", w -> {
			w.gated.fail.put(EthGatedSource.selector(
					Erc20Calls.isBlackListed(OWN)), UNREACHABLE);
			w.gated.fail.put(EthGatedSource.selector(
					Erc20Calls.isBlacklisted(OWN)), UNREACHABLE);
		});
		FAULTS.put("deprecated read reverts", w -> w.gated.fail.put(
				EthGatedSource.selector(Erc20Calls.deprecated()), REVERTED));
		FAULTS.put("allowance left", w -> {
			for (EthTokens.Token t : EthTokens.enabled()) {
				w.f.source.answer(t.contract,
						Erc20Calls.allowance(OWN, ROUTER),
						FakeChainSource.word(5));
			}
		});
		FAULTS.put("allowance exact", w -> {
			for (EthTokens.Token t : EthTokens.enabled()) {
				w.f.source.answer(t.contract,
						Erc20Calls.allowance(OWN, ROUTER),
						FakeChainSource.word(TOKENS));
			}
		});
		FAULTS.put("allowance read disputed", w -> w.gated.fail.put(
				EthGatedSource.selector(Erc20Calls.allowance(OWN, ROUTER)),
				DISAGREE));
		FAULTS.put("receipt disputed",
				w -> w.gated.fail.put("receipt", DISAGREE));
		FAULTS.put("already mined", w -> {
			byte[] hash = w.pending;
			if (hash != null) {
				w.f.source.receipt(hash, 1, 995, (byte) 2,
						Collections.emptyList());
			}
		});
	}

	private static String describe(@Nullable Object o) {
		if (!(o instanceof EthSendPlan)) return String.valueOf(o);
		EthSendPlan p = (EthSendPlan) o;
		byte[] replaces = p.replaces();
		byte[] swap = p.swapFingerprint();
		StringBuilder sb = new StringBuilder();
		sb.append(p.purpose()).append(' ').append(p.warnings()).append(' ')
				.append(p.firstNonce()).append(' ').append(p.expectedFee())
				.append(' ').append(p.feeCap()).append(' ')
				.append(replaces == null ? "-" : Hex.toHexString(replaces))
				.append(' ').append(swap == null ? "-" : Hex.toHexString(swap))
				.append(' ').append(p.approvalServes());
		for (EthSendPlan.Step s : p.steps()) {
			sb.append(" [").append(s.kind).append(' ')
					.append(Hex.toHexString(s.tx.unsignedPayload()))
					.append(' ').append(s.token == null ? "-" : s.token.asset)
					.append(' ').append(s.counterparty.toLowerHex())
					.append(' ').append(s.amount).append(' ')
					.append(s.contractDestination).append(']');
		}
		return sb.toString();
	}

	private static String brief(String outcome) {
		return outcome.length() > 60 ? outcome.substring(0, 60) : outcome;
	}

	private static String outcome(Mode mode, boolean withPending,
			List<String> faults, Review review) {
		World w = new World(mode);
		try {
			if (withPending) {
				EthSendPlan plan = w.wallet.prepare(new EthWallet.SendRequest(
						WalletBalanceCache.Asset.USDT, DEST.toChecksumString(),
						TOKENS, false, false, null, false), null, "USD");
				w.pending = w.wallet.send(w.f.gate,
						w.f.gate.authorize(plan, null), plan).txHashes().get(0);
			}
			for (String name : faults) FAULTS.get(name).apply(w);
			return describe(review.run(w));
		} catch (EthWalletException e) {
			return "refused " + e.reason();
		}
	}

	private static String detail(String fault) {
		StringBuilder sb = new StringBuilder();
		sb.append(" || vm ").append(System.getProperty("java.vm.version"))
				.append(' ').append(Locale.getDefault());
		World w = new World(Mode.AHEAD);
		FAULTS.get(fault).apply(w);
		for (EthTokens.Token t : EthTokens.enabled()) {
			sb.append(" | guard ").append(t.symbol).append(' ')
					.append(EthTokenGuard.check(w.f.source, t, OWN, DEST))
					.append(' ')
					.append(EthTokenGuard.check(w.gated, t, OWN, DEST))
					.append(' ').append(t.contract.toLowerHex());
		}
		String usdt = EthTokens.USDT.contract.toLowerHex();
		for (Map.Entry<String, byte[]> e
				: new TreeMap<>(w.f.source.calls).entrySet()) {
			if (e.getKey().startsWith(usdt)) {
				sb.append(" | ").append(e.getKey()).append('=')
						.append(Hex.toHexString(e.getValue()));
			}
		}
		try {
			byte[] raw = w.f.source.call(EthTokens.USDT.contract,
					Erc20Calls.upgradedAddress(), null);
			EthAddress decoded = Abi.decodeAddress(raw);
			sb.append(" | upgraded ").append(Hex.toHexString(raw)).append(' ')
					.append(decoded.toLowerHex()).append(' ')
					.append(decoded.isZero());
		} catch (EthSourceException | EthDecodeException
				| RuntimeException e) {
			sb.append(" | upgraded ").append(e);
		}
		w.f.source.asked.clear();
		String sent;
		try {
			sent = describe(send(WalletBalanceCache.Asset.USDT).run(w));
		} catch (EthWalletException e) {
			sent = "refused " + e.reason();
		}
		sb.append(" | send USDT again: ").append(sent).append(" | asked ")
				.append(w.f.source.asked).append(" | failing ")
				.append(w.gated.fail);
		return sb.toString();
	}

	private static List<List<String>> combinations(boolean pairs) {
		List<String> names = new ArrayList<>(FAULTS.keySet());
		List<List<String>> out = new ArrayList<>();
		out.add(Collections.emptyList());
		for (String a : names) out.add(Collections.singletonList(a));
		if (pairs) {
			for (int i = 0; i < names.size(); i++) {
				for (int j = i + 1; j < names.size(); j++) {
					out.add(Arrays.asList(names.get(i), names.get(j)));
				}
			}
		}
		return out;
	}

	private static Set<String> compare(Map<String, Review> reviews,
			boolean withPending) {
		List<String> different = new ArrayList<>();
		Set<String> seen = new LinkedHashSet<>();
		for (Map.Entry<String, Review> r : reviews.entrySet()) {
			String calm = outcome(Mode.OLD, withPending,
					Collections.emptyList(), r.getValue());
			assertTrue(r.getKey() + ": " + calm, !calm.startsWith("refused"));
			for (List<String> faults : combinations(true)) {
				String old = outcome(Mode.OLD, withPending, faults,
						r.getValue());
				String ahead = outcome(Mode.AHEAD, withPending, faults,
						r.getValue());
				seen.add(old);
				if (!old.equals(ahead)) {
					different.add(r.getKey() + " " + faults + ": " + old
							+ " / " + ahead);
				}
				if (faults.size() < 2) {
					String threads = outcome(Mode.THREADS, withPending,
							faults, r.getValue());
					if (!old.equals(threads)) {
						different.add(r.getKey() + " " + faults + " threads: "
								+ old + " / " + threads);
					}
				}
			}
		}
		assertEquals(Collections.emptyList(), different);
		return seen;
	}

	private static Set<String> refusals(Set<String> outcomes) {
		Set<String> out = new LinkedHashSet<>();
		for (String o : outcomes) if (o.startsWith("refused")) out.add(o);
		return out;
	}

	private static Review send(WalletBalanceCache.Asset asset) {
		BigInteger amount = asset == WalletBalanceCache.Asset.ETH
				? ETH.divide(BigInteger.TEN) : TOKENS;
		return w -> w.wallet.prepare(new EthWallet.SendRequest(asset,
				DEST.toChecksumString(), amount, false, w.confirmed, null,
				false), null, "USD");
	}

	private static Review deposit(@Nullable EthTokens.Token token) {
		BigInteger amount = token == null ? ETH.divide(BigInteger.TEN)
				: TOKENS;
		return w -> w.wallet.prepareRouterDeposit(new EthWallet.RouterDeposit(
				token, amount, ROUTER, OTHER, MEMO,
				BigInteger.valueOf(1_765_801_000L), FINGERPRINT));
	}

	@Test
	public void aSendReviewEndsTheSameWhenItsQuestionsAreAskedTogether() {
		Map<String, Review> reviews = new LinkedHashMap<>();
		for (WalletBalanceCache.Asset a : Arrays.asList(
				WalletBalanceCache.Asset.ETH, WalletBalanceCache.Asset.DAI,
				WalletBalanceCache.Asset.USDT, WalletBalanceCache.Asset.USDC)) {
			reviews.put("send " + a, send(a));
		}
		Set<String> seen = compare(reviews, false);
		assertTrue(refusals(seen).toString(), refusals(seen).size() >= 10);
		assertTrue(seen.size() > refusals(seen).size() + 8);
	}

	@Test
	public void aSwapDepositReviewEndsTheSameWhenAskedTogether() {
		Map<String, Review> reviews = new LinkedHashMap<>();
		reviews.put("deposit ETH", deposit(null));
		reviews.put("deposit DAI", deposit(EthTokens.DAI));
		reviews.put("deposit USDT", deposit(EthTokens.USDT));
		reviews.put("deposit USDC", deposit(EthTokens.USDC));
		Set<String> seen = compare(reviews, false);
		assertTrue(refusals(seen).toString(), refusals(seen).size() >= 8);
		assertTrue(seen.size() > refusals(seen).size() + 4);
	}

	@Test
	public void aSpeedUpOrCancelReviewEndsTheSameWhenAskedTogether() {
		Map<String, Review> reviews = new LinkedHashMap<>();
		reviews.put("speed up", w -> w.wallet.prepareSpeedUp(w.pending));
		reviews.put("cancel", w -> w.wallet.prepareCancel(w.pending));
		Set<String> seen = compare(reviews, true);
		assertTrue(refusals(seen).toString(), refusals(seen).size() >= 5);
		assertTrue(seen.size() > refusals(seen).size() + 2);
	}

	@Test
	public void theLargestAmountEndsTheSameWhenAskedTogether() {
		Map<String, Review> reviews = new LinkedHashMap<>();
		reviews.put("max", w -> w.wallet.maxEth(DEST.toChecksumString(),
				false, false));
		reviews.put("max fast", w -> w.wallet.maxEth(null, true, false));
		reviews.put("max swap", w -> w.wallet.maxEth(null, false, true));
		Set<String> seen = compare(reviews, false);
		assertTrue(refusals(seen).toString(), refusals(seen).size() >= 4);
		assertTrue(seen.size() > refusals(seen).size() + 2);
	}

	@Test
	public void everyFaultInTheTableChangesSomeReview() {
		Map<String, Review> reviews = new LinkedHashMap<>();
		reviews.put("send ETH", send(WalletBalanceCache.Asset.ETH));
		reviews.put("send USDT", send(WalletBalanceCache.Asset.USDT));
		reviews.put("send USDC", send(WalletBalanceCache.Asset.USDC));
		reviews.put("deposit USDT", deposit(EthTokens.USDT));
		reviews.put("deposit USDC", deposit(EthTokens.USDC));
		for (String fault : FAULTS.keySet()) {
			boolean changed = false;
			StringBuilder seen = new StringBuilder(fault);
			for (Map.Entry<String, Review> r : reviews.entrySet()) {
				String calm = outcome(Mode.AHEAD, false,
						Collections.emptyList(), r.getValue());
				String faulty = outcome(Mode.AHEAD, false,
						Collections.singletonList(fault), r.getValue());
				changed |= !calm.equals(faulty);
				seen.append(" | ").append(r.getKey()).append(": ")
						.append(brief(calm)).append(" / ").append(brief(faulty));
			}
			Review speedUp = w -> w.wallet.prepareSpeedUp(w.pending);
			String calm = outcome(Mode.AHEAD, true, Collections.emptyList(),
					speedUp);
			String faulty = outcome(Mode.AHEAD, true,
					Collections.singletonList(fault), speedUp);
			changed |= !calm.equals(faulty);
			seen.append(" | speed up: ").append(brief(calm)).append(" / ")
					.append(brief(faulty));
			if (!changed) seen.append(detail(fault));
			assertTrue(seen.toString(), changed);
		}
	}

	@Test
	public void theTokenGuardAsksExactlyTheCallsItNames() {
		for (EthTokens.Token t : EthTokens.enabled()) {
			for (EthAddress other : Arrays.asList(DEST, null)) {
				FakeChainSource source = new FakeChainSource();
				source.tokensOk();
				EthTokenGuard.Verdict v = EthTokenGuard.check(source, t, OWN,
						other);
				List<String> named = new ArrayList<>();
				for (byte[] call : EthTokenGuard.calls(t, OWN, other)) {
					named.add(FakeChainSource.key(t.contract, call));
				}
				assertEquals(t.symbol, named, source.asked);
				if (t != EthTokens.DAI) {
					assertEquals(EthTokenGuard.Verdict.OK, v);
					assertNotEquals(0, named.size());
				}
			}
		}
	}

	@Test
	public void theTrackerReadsExactlyTheReceiptsItNames() throws Exception {
		World w = new World(Mode.OLD);
		EthSendPlan plan = w.wallet.prepare(w.f.eth(ETH.divide(BigInteger.TEN)),
				null, "USD");
		byte[] first = w.wallet.send(w.f.gate, w.f.gate.authorize(plan, null),
				plan).txHashes().get(0);
		EthSendPlan faster = w.wallet.prepareSpeedUp(first);
		w.wallet.send(w.f.gate, w.f.gate.authorize(faster, null), faster);
		EthJournal journal = w.f.journal();
		assertEquals(2, journal.records().size());
		List<String> named = new ArrayList<>();
		for (byte[] hash : EthPendingTracker.receiptsRead(journal)) {
			named.add(Hex.toHexString(hash));
		}
		assertEquals(2, named.size());
		w.gated.receiptsAsked.clear();
		EthPendingTracker.poll(journal, w.gated, OWN, w.f.wall.get());
		assertEquals(named, w.gated.receiptsAsked);
	}
}
