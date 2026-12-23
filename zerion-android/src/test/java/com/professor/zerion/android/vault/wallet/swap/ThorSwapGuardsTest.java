package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthJournalStore;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import org.junit.Before;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorSwapGuardsTest {

	private static final String TARGET = "target";
	private static final String BTC_WALLET = "btc-wallet";
	private static final char[] CREDENTIAL = {'2', '4', '6', '8'};
	private static final long SAT = 1_000_000L;
	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final byte[] ROUTER_CODE = {0x60, (byte) 0x80, 0x60, 0x40};
	private static final String TXID =
			"9f2c45a12db0144909b5db269415f7319179105982ac70ed80d76ea79d923ebf";
	private static final String LIMIT = ":29502e6/1/0";
	private static final String NODE_LIMIT = ":29502000000/1/0";
	private static final String VAULT_KEY = "thorpub1addwnpepqvpnhwzqkd2zqkxsj"
			+ "272faf4ezsngwh773wjdfkus8m4f860u3g5ka22v28";
	private static final String INACTIVE = "InactiveVault";
	private static final String BY_NAME = ":" + ThorAffiliate.NAME + ":50";
	private static final String OTHER_OWNER =
			"thor1kwm6mqsuwk4zhhhxups3uf8wcjdf8nd5ndhdny";
	private static final String BY_ADDRESS = ":" + ThorAffiliate.THOR_ADDRESS
			+ ":50";

	private static final class Gate implements VaultGate {

		boolean unlocked = true;
		long generation = 3;
		final List<Runnable> listeners = new ArrayList<>();

		@Override
		public boolean isUnlocked() {
			return unlocked;
		}

		@Override
		public boolean isLockedNow() {
			return !unlocked;
		}

		@Override
		public long getLockGeneration() {
			return generation;
		}

		@Override
		public void addLockListener(Runnable listener) {
			listeners.add(listener);
		}

		@Override
		public void removeLockListener(Runnable listener) {
			listeners.remove(listener);
		}

		void lockAndReopen() {
			unlocked = false;
			generation++;
			for (Runnable r : new ArrayList<>(listeners)) r.run();
			unlocked = true;
		}
	}

	private final EthSwapRig rig = new EthSwapRig();
	private final ThorFake net = new ThorFake().wide();
	private final Gate gate = new Gate();
	private final AtomicLong wall = new AtomicLong(ThorFake.NOW * 1000L);
	private final AtomicLong mono = new AtomicLong(50_000L);
	private final List<Long> sleeps = new ArrayList<>();
	private final Map<String, Set<WalletBalanceCache.Asset>> hidden =
			new HashMap<>();
	private final Map<String, EthAddress> others = new HashMap<>();
	private final List<String> brief = new ArrayList<>();
	private final Map<String, ThorClient.Answer> canned = new HashMap<>();
	private final List<Runnable> sectionListeners = new ArrayList<>();
	@Nullable
	private ThorClient.Reader live;
	private boolean signedOut;
	private boolean codeFails;
	private int authorizations;
	@Nullable
	private String hookPart;
	@Nullable
	private Runnable hook;
	private ThorSwapService service;

	private interface Call {
		void run() throws Exception;
	}

	private static void reason(SwapException.Reason r, Call c) throws Exception {
		try {
			c.run();
			fail("expected " + r);
		} catch (SwapException e) {
			assertEquals(r, e.reason());
		}
	}

	private static void wallet(EthWalletException.Reason r, Call c)
			throws Exception {
		try {
			c.run();
			fail("expected " + r);
		} catch (EthWalletException e) {
			assertEquals(r, e.reason());
		}
	}

	private ThorSwapService.Wallets wallets() {
		EthEndpoint send = EthEndpoint.tryParse(EthEndpointConfig.DEFAULT_SEND,
				EthEndpoint.Role.SEND, EthEndpoint.Source.DEFAULT, 0);
		return new ThorSwapService.Wallets() {
			@Override
			public boolean sectionOpen() {
				return gate.isUnlocked() && !signedOut;
			}

			@Override
			public EthAddress storedAddress(String walletId)
					throws EthWalletException {
				if (walletId.equals(rig.walletId())) return EthSwapRig.OWN;
				if (walletId.equals(TARGET)) return EthSwapRig.DEST;
				EthAddress other = others.get(walletId);
				if (other != null) return other;
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}

			@Override
			public EthAddress receiveAddress(String walletId)
					throws EthWalletException {
				return ThorTestWallets.receive(walletId, rig.walletId());
			}

			@Override
			public EthAddress checkedAddress(String walletId,
					@Nullable char[] password) throws EthWalletException {
				return ThorTestWallets.checked(storedAddress(walletId), password);
			}

			@Nullable
			@Override
			public EthEndpoint sendEndpoint(String walletId) {
				return send;
			}

			@Override
			public byte[] code(String walletId, EthAddress address)
					throws EthWalletException {
				if (codeFails) {
					throw new EthWalletException(
							EthWalletException.Reason.SOURCES_DISAGREE);
				}
				return rig.code(address);
			}

			@Override
			public EthSendPlan prepareRouterDeposit(String walletId,
					EthWallet.RouterDeposit deposit) throws EthWalletException {
				return rig.prepareRouterDeposit(deposit);
			}

			@Override
			public EthSendGate.Authorization authorize(EthSendPlan plan,
					char[] credential, @Nullable char[] walletPassword)
					throws EthWalletException {
				if (!Arrays.equals(credential, CREDENTIAL)) {
					throw new EthWalletException(
							EthWalletException.Reason.WRONG_PASSWORD);
				}
				authorizations++;
				return rig.authorize(plan);
			}

			@Override
			public EthWallet.SendResult send(EthSendGate.Authorization auth,
					EthSendPlan plan) throws EthWalletException {
				return rig.send(auth, plan);
			}

			@Override
			public void dropAuthorization() {
				rig.dropAuthorization();
			}

			@Override
			public Set<WalletBalanceCache.Asset> hiddenTokens(String walletId) {
				Set<WalletBalanceCache.Asset> h = hidden.get(walletId);
				return h == null ? EnumSet.noneOf(WalletBalanceCache.Asset.class)
						: h;
			}

			@Override
			public void addSectionClosedListener(Runnable listener) {
				sectionListeners.add(listener);
			}

			@Override
			public void removeSectionClosedListener(Runnable listener) {
				sectionListeners.remove(listener);
			}
		};
	}

	private void signOut() {
		signedOut = true;
		for (Runnable r : new ArrayList<>(sectionListeners)) r.run();
	}

	@Nullable
	private ThorClient.Answer read(String url, String tag) {
		Runnable h = hook;
		String part = hookPart;
		if (h != null && part != null && url.contains(part)) {
			hook = null;
			h.run();
		}
		ThorClient.Reader saved = live;
		if (saved != null) return saved.read(url, tag);
		for (Map.Entry<String, ThorClient.Answer> e : canned.entrySet()) {
			if (!url.contains(e.getKey())) continue;
			net.urls.add(url);
			net.tags.add(tag);
			return e.getValue();
		}
		return net.read(url, tag);
	}

	private ThorClient.Reader reader() {
		return new ThorClient.Reader() {
			@Nullable
			@Override
			public ThorClient.Answer read(String url, String tag) {
				return ThorSwapGuardsTest.this.read(url, tag);
			}

			@Nullable
			@Override
			public ThorClient.Answer readBriefly(String url, String tag) {
				brief.add(url);
				return ThorSwapGuardsTest.this.read(url, tag);
			}
		};
	}

	@Before
	public void setUp() throws Exception {
		rig.setCode(EthSwapRig.ROUTER, ROUTER_CODE);
		service = new ThorSwapService(wallets(), rig.store(), gate, reader(),
				wall::get, mono::get, sleeps::add, Keccak.hash(ROUTER_CODE),
				false);
		new ThorEndpoints(true, ThorFake.A, ThorFake.B).save(rig.store());
	}

	private void moveOn() {
		net.a.height++;
		net.b.height++;
		mono.addAndGet(1_000L);
		wall.addAndGet(1_000L);
	}

	private static SwapAsset asset(String pool) {
		SwapAsset a = SwapAsset.parse(pool);
		assertNotNull(pool, a);
		return a;
	}

	private static String sample(SwapChain chain) throws Exception {
		return SwapAddressKit.sample(chain, 0x23);
	}

	private ThorSwapService.Request etherTo(String pool, String address) {
		return ThorSwapService.Request.outside(rig.walletId(), ThorAsset.ETH,
				TENTH, asset(pool), 100, address);
	}

	private ThorSwapService.BitcoinRequest bitcoinTo(String pool,
			String address) {
		return bitcoinTo(pool, address, rig.walletId());
	}

	private ThorSwapService.BitcoinRequest bitcoinTo(String pool,
			String address, String keeper) {
		return new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT, keeper,
				asset(pool), 100, address);
	}

	private String secondWallet(EthAddress address) throws Exception {
		String id = rig.store().createWallet(WalletCoin.ETH, "second",
				"none".toCharArray(), null);
		others.put(id, address);
		return id;
	}

	private List<String> quoteUrls() {
		List<String> out = new ArrayList<>();
		for (String url : net.urls) if (url.contains("/quote/")) out.add(url);
		return out;
	}

	private void nothingWasAsked() {
		assertEquals(0, net.count("/quote/"));
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
	}

	@Test
	public void aStoppedChainOrClosedPoolIsAnsweredWithoutAnyQuoteRequest()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		Call ether = () -> service.quote(etherTo("LTC.LTC", ltc));
		Call bitcoin = () -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));

		net.a.stoppedChains.add("LTC");
		reason(SwapException.Reason.HALTED, ether);
		net.a.stoppedChains.clear();

		net.b.mimir.put("HALTLTCTRADING", 1L);
		reason(SwapException.Reason.HALTED, ether);
		net.b.mimir.put("HALTLTCTRADING", 0L);

		String solvency = "SOLVENCYHALTVAULT-" + VAULT_KEY.toUpperCase(
				Locale.ROOT) + "-LTC";
		assertTrue(solvency.length() > 64);
		net.a.mimir.put(solvency, 1L);
		reason(SwapException.Reason.HALTED, ether);
		net.a.mimir.put(solvency, 0L);
		service.quote(etherTo("LTC.LTC", ltc));
		assertEquals(2, net.count("/quote/"));
		net.urls.clear();
		service.discard();

		net.a.halted = true;
		reason(SwapException.Reason.HALTED, ether);
		net.a.halted = false;

		net.b.chainPaused = true;
		reason(SwapException.Reason.HALTED, ether);
		net.b.chainPaused = false;

		net.a.globalPaused = true;
		reason(SwapException.Reason.HALTED, ether);
		reason(SwapException.Reason.HALTED, bitcoin);
		net.a.globalPaused = false;

		net.b.btcHalted = true;
		reason(SwapException.Reason.HALTED, bitcoin);
		net.b.btcHalted = false;

		net.a.btcPaused = true;
		reason(SwapException.Reason.HALTED, bitcoin);
		net.a.btcPaused = false;

		net.a.mimir.put("HALTSIGNINGBTC", 1L);
		reason(SwapException.Reason.HALTED, bitcoin);
		net.a.mimir.put("HALTSIGNINGBTC", 0L);

		net.b.stoppedChains.add("DOGE");
		reason(SwapException.Reason.HALTED, bitcoin);
		net.b.stoppedChains.clear();

		net.b.poolsHalted.add("LTC.LTC");
		reason(SwapException.Reason.POOL_UNAVAILABLE, ether);
		net.b.poolsHalted.clear();

		net.a.poolStatus.put("LTC.LTC", "Staged");
		reason(SwapException.Reason.POOL_UNAVAILABLE, ether);
		net.a.poolStatus.clear();

		net.a.poolsHalted.add(ThorAsset.ETH.pool());
		reason(SwapException.Reason.POOL_UNAVAILABLE, ether);
		net.a.poolsHalted.clear();

		net.b.poolsHalted.add(ThorAsset.BTC.pool());
		reason(SwapException.Reason.POOL_UNAVAILABLE, bitcoin);
		net.b.poolsHalted.clear();

		reason(SwapException.Reason.MEMO_TOO_LONG, () -> service.quoteBitcoin(
				bitcoinTo("LTC.LTC", SwapAddressKit.witness("ltc", 0,
						SwapAddressKit.bytes(32, 0x31)))));

		nothingWasAsked();
		assertTrue(sleeps.isEmpty());
		assertFalse(net.urls.isEmpty());
		service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));
		assertEquals(2, net.count("/quote/"));
	}

	private void stateComesFirst(String wallet) {
		int first = -1;
		for (int i = 0; i < net.urls.size(); i++) {
			if (net.urls.get(i).contains("/quote/")) {
				first = i;
				break;
			}
		}
		assertEquals(12, first);
		assertEquals(14, net.urls.size());
		String name = "/thorchain/thorname/" + ThorAffiliate.NAME;
		assertEquals(Arrays.asList(ThorFake.A + name, ThorFake.B + name),
				net.urls.subList(0, 2));
		assertEquals(net.urls.subList(0, 2), brief);
		for (int i = 2; i < 7; i++) {
			assertTrue(net.urls.get(i), net.urls.get(i).startsWith(ThorFake.A));
			assertTrue(net.urls.get(i + 5),
					net.urls.get(i + 5).startsWith(ThorFake.B));
		}
		Set<String> before = new HashSet<>(net.urls.subList(0, first));
		for (String source : new String[] {ThorFake.A, ThorFake.B}) {
			for (String path : new String[] {"/inbound_addresses", "/mimir",
					"/lastblock", "/vaults/asgard", "/pools",
					"/thorname/" + ThorAffiliate.NAME}) {
				assertTrue(source + path,
						before.contains(source + "/thorchain" + path));
			}
		}
		assertTrue(net.urls.get(12).startsWith(ThorFake.A));
		assertTrue(net.urls.get(13).startsWith(ThorFake.B));
		Set<String> tagsA = new HashSet<>();
		Set<String> tagsB = new HashSet<>();
		for (int i = 0; i < net.urls.size(); i++) {
			(net.urls.get(i).startsWith(ThorFake.A) ? tagsA : tagsB)
					.add(net.tags.get(i));
		}
		assertEquals(wallet, 1, tagsA.size());
		assertEquals(wallet, 1, tagsB.size());
		assertFalse(tagsA.equals(tagsB));
	}

	@Test
	public void theStateAndTheNameAreReadOnTheQuotesCircuitsBeforeAnyQuote()
			throws Exception {
		service.quote(etherTo("LTC.LTC", sample(SwapChain.LTC)));
		stateComesFirst(rig.walletId());
		Set<String> ether = new HashSet<>(net.tags);
		net.urls.clear();
		net.tags.clear();
		brief.clear();
		service.quoteBitcoin(bitcoinTo("DOGE.DOGE", sample(SwapChain.DOGE)));
		stateComesFirst(BTC_WALLET);
		for (String tag : net.tags) assertFalse(tag, ether.contains(tag));
	}

	@Test
	public void aRefusalByBothSourcesIsSaidPlainlyAndIsNotRetried()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		net.a.refuseQuotes = true;
		net.b.refuseQuotes = true;
		reason(SwapException.Reason.REFUSED,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(2, net.count("/quote/"));
		net.b.refusalStatus = 500;
		reason(SwapException.Reason.REFUSED,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(4, net.count("/quote/"));
		net.a.refusalStatus = 404;
		net.a.refusalBody = "{\"code\":2,\"message\":\"\"}";
		reason(SwapException.Reason.REFUSED,
				() -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)));
		assertEquals(6, net.count("/quote/"));
		assertTrue(sleeps.isEmpty());
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());

		net.a.refuseQuotes = false;
		net.b.refuseQuotes = false;
		net.a.refusedDestinations.add(ltc);
		net.b.refusedDestinations.add(ltc);
		reason(SwapException.Reason.REFUSED,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		reason(SwapException.Reason.REFUSED,
				() -> service.quoteBitcoin(bitcoinTo("LTC.LTC", ltc)));
		assertTrue(sleeps.isEmpty());
		assertEquals(0, rig.broadcasts());
		String other = SwapAddressKit.sample(SwapChain.LTC, 0x41);
		assertEquals(other, service.quote(etherTo("LTC.LTC", other))
				.swap.destination);
	}

	@Test
	public void aRefusalByOneSourceOnlyIsADisagreement() throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		net.a.refuseQuotes = true;
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(2, net.count("/quote/"));
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)));
		assertEquals(4, net.count("/quote/"));
		net.a.refuseQuotes = false;
		net.b.refusedDestinations.add(ltc);
		reason(SwapException.Reason.PRICES_DISAGREE,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(6, net.count("/quote/"));
		assertTrue(sleeps.isEmpty());
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
	}

	@Test
	public void anAnswerThatIsNoWellFormedRefusalStaysUnreachableWithRetries()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		List<Long> backoff = Arrays.asList(ThorClient.BACKOFF_MS,
				ThorClient.BACKOFF_MS << 1);
		net.a.refuseQuotes = true;
		net.a.refusalStatus = 502;
		net.a.refusalBody = "<html>Bad Gateway</html>";
		reason(SwapException.Reason.UNREACHABLE,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(3, net.count("/quote/"));
		assertEquals(backoff, sleeps);

		sleeps.clear();
		net.urls.clear();
		net.a.refusalStatus = 400;
		net.a.refusalBody = "{\"code\":3}";
		reason(SwapException.Reason.UNREACHABLE,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(3, net.count("/quote/"));
		assertEquals(backoff, sleeps);

		sleeps.clear();
		net.urls.clear();
		net.a.refusalStatus = 302;
		net.a.refusalBody = ThorFake.REFUSAL;
		reason(SwapException.Reason.UNREACHABLE,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(3, net.count("/quote/"));
		assertEquals(backoff, sleeps);

		sleeps.clear();
		net.urls.clear();
		net.a.refuseQuotes = false;
		net.b.quotesDown = true;
		reason(SwapException.Reason.UNREACHABLE,
				() -> service.quoteBitcoin(bitcoinTo("LTC.LTC", ltc)));
		assertEquals(4, net.count("/quote/"));
		assertEquals(backoff, sleeps);

		sleeps.clear();
		net.urls.clear();
		net.b.quotesDown = false;
		net.b.refuseQuotes = true;
		net.b.refusalStatus = 200;
		reason(SwapException.Reason.MALFORMED,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		assertEquals(2, net.count("/quote/"));
		assertTrue(sleeps.isEmpty());
		assertNull(service.pendingReview());
	}

	@Test
	public void aQuotedBitcoinVaultIsTakenWhenBothSourcesListItActiveOnly()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		String[] active = {ThorVaults.ACTIVE, "BTC", ThorFake.BTC_OTHER};
		Call quote = () -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));
		net.a.btcQuoteVault = ThorFake.BTC_OTHER;
		net.b.btcQuoteVault = ThorFake.BTC_OTHER;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.a.moreVaults.add(active);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.b.moreVaults.add(new String[] {ThorVaults.RETIRING, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.b.moreVaults.clear();
		net.b.moreVaults.add(new String[] {INACTIVE, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.b.moreVaults.clear();
		net.b.moreVaults.add(active);
		net.b.moreVaults.add(new String[] {ThorVaults.RETIRING, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.b.moreVaults.clear();
		net.b.moreVaults.add(new String[] {ThorVaults.ACTIVE, "LTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		assertNull(service.pendingBitcoinReview());
		net.b.moreVaults.clear();
		net.b.moreVaults.add(active);

		ThorSwapService.BitcoinReview other = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		assertEquals(ThorFake.BTC_OTHER, other.swap.vault);
		assertFalse(ThorFake.BTC_OTHER.equals(net.a.btcVault));
		moveOn();
		service.recheckBitcoin(other, 12);

		net.b.btcQuoteVault = ThorFake.BTC_VAULT;
		assertEquals(ThorFake.BTC_OTHER, service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge)).swap.vault);
		net.a.btcQuoteVault = ThorFake.BTC_VAULT;
		net.b.btcQuoteVault = ThorFake.BTC_OTHER;
		assertEquals(ThorFake.BTC_VAULT, service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge)).swap.vault);

		net.b.moreVaults.clear();
		reason(SwapException.Reason.VAULT_UNCONFIRMED, quote);
		net.b.moreVaults.add(active);
		net.a.btcQuoteVault = ThorFake.BTC_OTHER;
		ThorSwapService.BitcoinReview retired = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		net.b.moreVaults.clear();
		net.b.moreVaults.add(new String[] {ThorVaults.RETIRING, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.recheckBitcoin(retired, 12));
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(retired, TXID));
		assertTrue(service.records(rig.walletId()).isEmpty());
	}

	@Test
	public void anActiveVaultOfTheNetworkIsNeverADestination() throws Exception {
		net.a.moreVaults.add(new String[] {ThorVaults.ACTIVE, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> service.quote(
				etherTo(ThorAsset.BTC.pool(), ThorFake.BTC_OTHER)));
		net.a.moreVaults.clear();
		net.b.moreVaults.add(new String[] {INACTIVE, "BTC",
				ThorFake.BTC_OTHER});
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> service.quote(
				etherTo(ThorAsset.BTC.pool(), ThorFake.BTC_OTHER)));
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> service.quote(
				etherTo(ThorAsset.BTC.pool(), ThorFake.BTC_VAULT)));
		nothingWasAsked();
		net.b.moreVaults.clear();
		assertEquals(ThorFake.BTC_OTHER, service.quote(etherTo(
				ThorAsset.BTC.pool(), ThorFake.BTC_OTHER)).swap.destination);
	}

	@Test
	public void aVaultTheNetworkMarksAsCompromisedIsNotPaid() throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		String mark = "COMPROMISEDVAULT-" + VAULT_KEY.toUpperCase(Locale.ROOT);
		net.a.vaultKey = VAULT_KEY;
		net.b.vaultKey = VAULT_KEY;
		ThorSwapService.Review ether = service.quote(etherTo("LTC.LTC", ltc));
		ThorSwapService.BitcoinReview bitcoin = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		net.b.mimir.put(mark, 1L);
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.confirm(ether, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.recheckBitcoin(bitcoin, 12));
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		net.urls.clear();
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)));
		net.b.mimir.put(mark, 0L);
		net.a.mimir.put(mark.substring(0, mark.length() - 1), 1L);
		service.quote(etherTo("LTC.LTC", ltc));
		service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));
	}

	@Test
	public void anAddressWithoutAChecksumNeedsItsOwnConfirmationEveryTime()
			throws Exception {
		String lower = EthSwapRig.DEST.toLowerHex();
		String upper = "0x" + lower.substring(2).toUpperCase(Locale.ROOT);
		String mixed = EthSwapRig.DEST.toChecksumString();
		assertTrue(ThorSwapService.needsCaseCheck(SwapChain.BSC, lower));
		assertTrue(ThorSwapService.needsCaseCheck(SwapChain.ETH, " " + upper));
		assertFalse(ThorSwapService.needsCaseCheck(SwapChain.BSC, mixed));
		assertFalse(ThorSwapService.needsCaseCheck(SwapChain.LTC, lower));
		Call ether = () -> service.quote(etherTo("BSC.BNB", lower));
		Call bitcoin = () -> service.quoteBitcoin(bitcoinTo("BSC.BNB", lower));

		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, bitcoin);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM,
				() -> service.quote(etherTo("BSC.BNB", upper)));
		assertTrue(net.urls.isEmpty());

		service.confirmCaseChecked(SwapChain.BSC, lower);
		assertEquals(lower, service.quote(etherTo("BSC.BNB", lower))
				.swap.destination);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, " " + upper + "\n");
		assertEquals(lower, service.quoteBitcoin(bitcoinTo("BSC.BNB", upper))
				.swap.destination);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, bitcoin);

		service.confirmCaseChecked(SwapChain.AVAX, lower);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);
		service.confirmCaseChecked(SwapChain.BSC, EthSwapRig.OWN.toLowerHex());
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		service.confirmCaseChecked(SwapChain.BSC, mixed);
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		gate.lockAndReopen();
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		net.offline = true;
		reason(SwapException.Reason.UNREACHABLE, ether);
		net.offline = false;
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		assertEquals(lower, service.quote(etherTo("BSC.BNB", mixed))
				.swap.destination);
		assertEquals(lower, service.quoteBitcoin(bitcoinTo("BSC.BNB", mixed))
				.swap.destination);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		signOut();
		signedOut = false;
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		signedOut = true;
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.records(rig.walletId()));
		signedOut = false;
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		reason(SwapException.Reason.INVALID_TOLERANCE, () -> service.quote(
				ThorSwapService.Request.outside(rig.walletId(), ThorAsset.ETH,
						TENTH, asset("BSC.BNB"), 7, lower)));
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);
		service.confirmCaseChecked(SwapChain.BSC, lower);
		reason(SwapException.Reason.INVALID_AMOUNT, () -> service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(BTC_WALLET, 0L,
						rig.walletId(), asset("BSC.BNB"), 100, lower)));
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, bitcoin);

		service.confirmCaseChecked(SwapChain.BSC, lower);
		assertEquals(lower, service.quote(etherTo("BSC.BNB", lower))
				.swap.destination);

		assertEquals(1, sectionListeners.size());
		service.confirmCaseChecked(SwapChain.BSC, lower);
		service.close();
		assertTrue(sectionListeners.isEmpty());
		wallet(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, ether);
	}

	@Test
	public void anEnteredEthereumAddressWithCodeIsRefusedWhereCodeCanBeRead()
			throws Exception {
		String mixed = EthSwapRig.DEST.toChecksumString();
		String lower = EthSwapRig.DEST.toLowerHex();
		service.quote(etherTo(ThorAsset.USDT.pool(), mixed));
		service.discard();
		net.urls.clear();
		rig.setCode(EthSwapRig.DEST, new byte[] {0x60});
		reason(SwapException.Reason.DESTINATION_CONTRACT,
				() -> service.quote(etherTo(ThorAsset.USDT.pool(), mixed)));
		reason(SwapException.Reason.DESTINATION_CONTRACT,
				() -> service.quote(etherTo(ThorAsset.DAI.pool(), mixed)));
		service.confirmCaseChecked(SwapChain.ETH, lower);
		reason(SwapException.Reason.DESTINATION_CONTRACT,
				() -> service.quote(etherTo(ThorAsset.USDT.pool(), lower)));
		assertTrue(net.urls.isEmpty());
		assertNull(service.pendingReview());

		assertEquals(lower, service.quote(etherTo("BSC.BNB", mixed))
				.swap.destination);
		assertEquals(lower, service.quoteBitcoin(bitcoinTo(
				ThorAsset.USDT.pool(), mixed)).swap.destination);

		rig.setCode(EthSwapRig.DEST, new byte[0]);
		net.urls.clear();
		codeFails = true;
		wallet(EthWalletException.Reason.SOURCES_DISAGREE,
				() -> service.quote(etherTo(ThorAsset.USDT.pool(), mixed)));
		assertTrue(net.urls.isEmpty());
		assertNull(service.pendingReview());
	}

	@Test
	public void aSwapToAnEnteredAddressOfAWalletHereKeepsItsTokenListed()
			throws Exception {
		Set<WalletBalanceCache.Asset> none =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		new EthSettings(rig.store()).saveWallet(rig.walletId(), "first",
				EthSwapRig.OWN, null);
		ThorSwapService.BitcoinReview elsewhere = service.quoteBitcoin(bitcoinTo(
				ThorAsset.DAI.pool(), EthSwapRig.DEST.toChecksumString()));
		moveOn();
		service.recheckBitcoin(elsewhere, 12);
		service.recordBitcoinDeposit(elsewhere, TXID);
		assertEquals(none, ThorSwapService.openSwapAssets(rig.store(),
				rig.walletId()));
		assertNull(new EthSettings(rig.store()).address("another"));
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.DAI),
				ThorSwapService.openSwapAssets(rig.store(), "another"));

		ThorSwapService.BitcoinReview own = service.quoteBitcoin(bitcoinTo(
				ThorAsset.USDT.pool(), EthSwapRig.OWN.toChecksumString()));
		assertTrue(own.swap.outside());
		assertEquals("", own.swap.toWalletId);
		moveOn();
		service.recheckBitcoin(own, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(own,
				TXID.replace('9', '8'));
		assertEquals(EthSwapRig.OWN.toLowerHex(), record.destination);
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.USDT),
				ThorSwapService.openSwapAssets(rig.store(), rig.walletId()));
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.DAI,
				WalletBalanceCache.Asset.USDT),
				ThorSwapService.openSwapAssets(rig.store(), "another"));
		assertTrue(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.NOT_SENT));
		assertEquals(none, ThorSwapService.openSwapAssets(rig.store(),
				rig.walletId()));
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.DAI),
				ThorSwapService.openSwapAssets(rig.store(), "another"));
	}

	@Test
	public void anUnreadableJournalBeforeTheKeeperDoesNotHideTheRecord()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		String keeper = secondWallet(EthSwapRig.DEST);
		assertEquals(rig.walletId(), rig.store().listWallets().get(0).id);
		assertEquals(keeper, rig.store().listWallets().get(1).id);
		ThorSwapService.BitcoinReview r = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge, keeper));
		assertEquals(keeper, r.journalWalletId);
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertTrue(service.records(rig.walletId()).isEmpty());
		assertEquals(1, service.records(keeper).size());
		new EthJournalStore(rig.store()).writeSwapsDurably(rig.walletId(),
				new byte[] {9, 9, 9});
		reason(SwapException.Reason.STORAGE_FAILED,
				() -> service.records(rig.walletId()));
		assertTrue(service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT));
		assertEquals(SwapJournal.Stage.SENT,
				service.records(keeper).get(0).stage);
	}

	@Test
	public void aKeeperWalletThatIsGoneOrUnreadableRefusesTheRecord()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		String gone = secondWallet(EthSwapRig.DEST);
		ThorSwapService.BitcoinReview first = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge, gone));
		moveOn();
		service.recheckBitcoin(first, 12);
		rig.store().deleteWallet(gone);
		others.remove(gone);
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.recordBitcoinDeposit(first, TXID));
		assertTrue(service.records(rig.walletId()).isEmpty());

		String later = secondWallet(EthSwapRig.DEST);
		ThorSwapService.BitcoinReview second = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge, later));
		moveOn();
		service.recheckBitcoin(second, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(second, TXID);
		assertEquals(SwapJournal.Stage.PREPARED, record.stage);
		rig.store().deleteWallet(later);
		others.remove(later);
		assertFalse(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.SENT));
		assertTrue(service.records(rig.walletId()).isEmpty());

		String broken = secondWallet(EthSwapRig.DEST);
		ThorSwapService.BitcoinReview third = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge, broken));
		moveOn();
		service.recheckBitcoin(third, 12);
		new EthJournalStore(rig.store()).writeSwapsDurably(broken,
				new byte[] {9, 9, 9});
		reason(SwapException.Reason.STORAGE_FAILED,
				() -> service.recordBitcoinDeposit(third, TXID));
		assertFalse(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.SENT));
		try {
			service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge, gone));
			fail("a swap with no wallet to keep its record was reviewed");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SESSION_INVALIDATED,
					e.reason());
		}
	}

	@Test
	public void aTokenHiddenAtAnEnteredAddressOfAWalletHereIsRefusedFromEther()
			throws Exception {
		String second = secondWallet(EthSwapRig.DEST);
		String theirs = EthSwapRig.DEST.toChecksumString();
		String own = EthSwapRig.OWN.toChecksumString();
		hidden.put(second, EnumSet.of(WalletBalanceCache.Asset.USDT));
		hidden.put(rig.walletId(), EnumSet.of(WalletBalanceCache.Asset.DAI));
		wallet(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> service.quote(etherTo(ThorAsset.USDT.pool(), theirs)));
		wallet(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> service.quote(etherTo(ThorAsset.DAI.pool(), own)));
		assertTrue(net.urls.isEmpty());
		assertNull(service.pendingReview());

		ThorSwapService.Review dai = service.quote(etherTo(
				ThorAsset.DAI.pool(), theirs));
		assertTrue(dai.swap.outside());
		moveOn();
		int before = net.urls.size();
		hidden.put(second, EnumSet.of(WalletBalanceCache.Asset.USDT,
				WalletBalanceCache.Asset.DAI));
		wallet(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> service.confirm(dai, CREDENTIAL.clone(), null));
		assertEquals(before, net.urls.size());
		assertNull(service.pendingReview());

		hidden.put(second, EnumSet.of(WalletBalanceCache.Asset.USDT));
		ThorSwapService.Review late = service.quote(etherTo(
				ThorAsset.DAI.pool(), theirs));
		moveOn();
		hookPart = ThorFake.B + "/thorchain/pools";
		hook = () -> hidden.put(second, EnumSet.of(
				WalletBalanceCache.Asset.DAI));
		wallet(EthWalletException.Reason.TOKEN_UNAVAILABLE,
				() -> service.confirm(late, CREDENTIAL.clone(), null));
		assertNull(hook);
		assertNull(service.pendingReview());
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		assertTrue(service.records(rig.walletId()).isEmpty());

		hidden.clear();
		ThorSwapService.Review shown = service.quote(etherTo(
				ThorAsset.DAI.pool(), theirs));
		moveOn();
		service.confirm(shown, CREDENTIAL.clone(), null);
		assertEquals(1, rig.broadcasts());
	}

	@Test
	public void signingOutOfTheWalletsAfterTheReviewStopsEveryNextStep()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		ThorSwapService.Review r = service.quote(etherTo("DOGE.DOGE", doge));
		ThorSwapService.BitcoinReview b = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		long generation = gate.getLockGeneration();
		signedOut = true;
		int before = net.urls.size();
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(b, 12));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(b, TXID));
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.quote(etherTo("DOGE.DOGE", doge)));
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)));
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.destinations(rig.walletId()));
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.records(rig.walletId()));
		assertEquals(before, net.urls.size());
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());

		signedOut = false;
		assertEquals(generation, gate.getLockGeneration());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(b, 12));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(b, TXID));
		assertEquals(before, net.urls.size());

		ThorSwapService.Review during = service.quote(etherTo("DOGE.DOGE",
				doge));
		ThorSwapService.BitcoinReview bitcoinDuring = service.quoteBitcoin(
				bitcoinTo("DOGE.DOGE", doge));
		moveOn();
		hookPart = ThorFake.B + "/thorchain/thorname/";
		hook = () -> signedOut = true;
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(during, CREDENTIAL.clone(), null));
		assertNull(hook);
		signedOut = false;
		hookPart = ThorFake.B + "/thorchain/thorname/";
		hook = () -> signedOut = true;
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(bitcoinDuring, 12));
		assertNull(hook);
		signedOut = false;
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());

		ThorSwapService.Review kept = service.quote(etherTo("DOGE.DOGE", doge));
		ThorSwapService.BitcoinReview keptBitcoin = service.quoteBitcoin(
				bitcoinTo("DOGE.DOGE", doge));
		moveOn();
		signOut();
		signedOut = false;
		assertEquals(generation, gate.getLockGeneration());
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
		int asked = net.urls.size();
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(kept, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(keptBitcoin, 12));
		assertEquals(asked, net.urls.size());
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		assertTrue(service.records(rig.walletId()).isEmpty());
	}

	private void affiliateInQuotes(@Nullable String expected) {
		List<String> quotes = quoteUrls();
		assertEquals(2, quotes.size());
		for (String url : quotes) {
			if (expected == null) {
				assertFalse(url, url.contains("affiliate"));
			} else {
				assertTrue(url, url.endsWith("&affiliate=" + expected
						+ "&affiliate_bps=50"));
			}
		}
	}

	private void fallsBack(String why) throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		net.urls.clear();
		ThorSwapService.Review ether = service.quote(etherTo("LTC.LTC", ltc));
		assertEquals(why, "=:LTC.LTC:" + ltc + LIMIT + BY_ADDRESS,
				ether.swap.memo);
		ThorAffiliate.Fee fee = ether.swap.affiliate;
		assertNotNull(why, fee);
		assertEquals(why, ThorAffiliate.THOR_ADDRESS, fee.name);
		assertEquals(why, 50, fee.bps);
		assertFalse(why, ether.checked.named);
		assertArrayEquals(why, ether.swap.fingerprint(),
				ether.plan.swapFingerprint());
		affiliateInQuotes(ThorAffiliate.THOR_ADDRESS);
		assertTrue(why, ether.affiliateFee().signum() > 0);

		net.urls.clear();
		ThorSwapService.BitcoinReview bitcoin = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		assertEquals(why, "=:DOGE.DOGE:" + doge + LIMIT, bitcoin.swap.memo);
		assertNull(why, bitcoin.swap.affiliate);
		assertFalse(why, bitcoin.checked.named);
		affiliateInQuotes(null);
		assertEquals(why, BigInteger.ZERO, bitcoin.affiliateFee());
		service.discard();
		service.discardBitcoin();
	}

	@Test
	public void theNameIsCarriedOnlyWhileBothSourcesResolveItToThePinnedOwner()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		ThorSwapService.Review ether = service.quote(etherTo("LTC.LTC", ltc));
		assertEquals("=:LTC.LTC:" + ltc + LIMIT + BY_NAME, ether.swap.memo);
		assertTrue(ThorAffiliate.byName(ether.swap.affiliate));
		assertTrue(ether.checked.named);
		assertArrayEquals(ether.swap.fingerprint(),
				ether.plan.swapFingerprint());
		affiliateInQuotes(ThorAffiliate.NAME);
		byte[] named = ether.swap.fingerprint();
		net.urls.clear();
		ThorSwapService.BitcoinReview bitcoin = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		assertEquals("=:DOGE.DOGE:" + doge + LIMIT + BY_NAME, bitcoin.swap.memo);
		assertTrue(ThorAffiliate.byName(bitcoin.swap.affiliate));
		affiliateInQuotes(ThorAffiliate.NAME);
		assertTrue(bitcoin.affiliateFee().signum() > 0);

		net.a.nameDown = true;
		fallsBack("no answer at one source");
		assertTrue(sleeps.isEmpty());
		assertEquals(1, net.count(ThorFake.A + "/thorchain/thorname/"));
		assertEquals(0, net.count(ThorFake.B + "/thorchain/thorname/"));
		net.a.nameDown = false;
		net.b.nameDown = true;
		fallsBack("no answer at the other source");
		assertTrue(sleeps.isEmpty());
		assertEquals(1, net.count(ThorFake.A + "/thorchain/thorname/"));
		assertEquals(1, net.count(ThorFake.B + "/thorchain/thorname/"));
		net.b.nameDown = false;

		net.b.nameOwner = null;
		fallsBack("not found at one source");
		net.a.nameOwner = null;
		fallsBack("not found at both sources");
		net.a.nameOwner = ThorAffiliate.NAME_OWNER;
		net.b.nameOwner = ThorAffiliate.NAME_OWNER;

		net.a.nameOwner = OTHER_OWNER;
		fallsBack("another owner at one source");
		net.b.nameOwner = OTHER_OWNER;
		fallsBack("another owner at both sources");
		net.a.nameOwner = ThorAffiliate.NAME_OWNER;
		net.b.nameOwner = ThorAffiliate.NAME_OWNER;

		net.b.nameExpiry = net.a.nameExpiry + 1;
		fallsBack("the sources differ");
		net.b.nameExpiry = net.a.nameExpiry;

		long edge = net.a.height + ThorAffiliate.NAME_MIN_BLOCKS_LEFT;
		net.a.nameExpiry = edge - 1;
		net.b.nameExpiry = edge - 1;
		fallsBack("expiring");
		net.a.nameExpiry = net.a.height - 1;
		net.b.nameExpiry = net.a.height - 1;
		fallsBack("expired");
		net.a.nameExpiry = edge;
		net.b.nameExpiry = edge;

		ThorSwapService.Review again = service.quote(etherTo("LTC.LTC", ltc));
		assertEquals(ether.swap.memo, again.swap.memo);
		assertArrayEquals(named, again.swap.fingerprint());
		net.a.nameDown = true;
		ThorSwapService.Review plain = service.quote(etherTo("LTC.LTC", ltc));
		assertFalse(Arrays.equals(named, plain.swap.fingerprint()));
	}

	@Test
	public void fromBitcoinTheFeeIsLeftOutWhenTheNameDoesNotFit()
			throws Exception {
		String bnb = EthSwapRig.DEST.toChecksumString();
		ThorSwapService.BitcoinReview r = service.quoteBitcoin(bitcoinTo(
				"BSC.BNB", bnb));
		assertEquals("=:BSC.BNB:" + EthSwapRig.DEST.toLowerHex() + LIMIT,
				r.swap.memo);
		assertNull(r.swap.affiliate);
		assertTrue(r.checked.named);
		assertEquals(BigInteger.ZERO, r.affiliateFee());
		affiliateInQuotes(null);
		moveOn();
		net.a.nameOwner = null;
		service.recheckBitcoin(r, 12);
		net.a.nameOwner = ThorAffiliate.NAME_OWNER;
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertEquals(r.swap.memo, record.memo);

		net.urls.clear();
		ThorSwapService.BitcoinReview inApp = service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT,
						rig.walletId(), ThorAsset.USDT, 100).withChecked(
						service.checkWallet(rig.walletId(),
								ThorTestWallets.password())));
		assertNull(inApp.swap.affiliate);
		assertFalse(inApp.swap.memo.contains(ThorAffiliate.NAME));
		assertTrue(inApp.memoBytes().length <= ThorMemo.MAX_BITCOIN_BYTES);
		assertEquals(BigInteger.ZERO, inApp.affiliateFee());
		affiliateInQuotes(null);

		net.urls.clear();
		String ltc = sample(SwapChain.LTC);
		ThorSwapService.BitcoinReview legacy = service.quoteBitcoin(bitcoinTo(
				"LTC.LTC", ltc));
		assertEquals("=:LTC.LTC:" + ltc + LIMIT + BY_NAME, legacy.swap.memo);
		assertTrue(legacy.memoBytes().length <= ThorMemo.MAX_BITCOIN_BYTES);
		affiliateInQuotes(ThorAffiliate.NAME);
	}

	@Test
	public void aNameStateThatChangedAfterTheReviewAsksForANewReview()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		ThorSwapService.Review named = service.quote(etherTo("LTC.LTC", ltc));
		ThorSwapService.BitcoinReview bitcoinNamed = service.quoteBitcoin(
				bitcoinTo("DOGE.DOGE", doge));
		moveOn();
		net.b.nameOwner = null;
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(named, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(bitcoinNamed, 12));
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());

		ThorSwapService.Review plain = service.quote(etherTo("LTC.LTC", ltc));
		ThorSwapService.BitcoinReview bitcoinPlain = service.quoteBitcoin(
				bitcoinTo("DOGE.DOGE", doge));
		assertTrue(plain.swap.memo.endsWith(BY_ADDRESS));
		assertNull(bitcoinPlain.swap.affiliate);
		moveOn();
		net.b.nameOwner = ThorAffiliate.NAME_OWNER;
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(plain, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(bitcoinPlain, 12));
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(bitcoinPlain, TXID));
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		assertTrue(service.records(rig.walletId()).isEmpty());

		net.a.nameDown = true;
		ThorSwapService.Review still = service.quote(etherTo("LTC.LTC", ltc));
		ThorSwapService.BitcoinReview bitcoinStill = service.quoteBitcoin(
				bitcoinTo("DOGE.DOGE", doge));
		moveOn();
		service.recheckBitcoin(bitcoinStill, 12);
		ThorSwapService.Sent sent = service.confirm(still, CREDENTIAL.clone(),
				null);
		assertEquals(1, rig.broadcasts());
		assertTrue(sent.record.memo.endsWith(BY_ADDRESS));

		assertEquals(1, authorizations);
		net.a.nameDown = false;
		assertTrue(service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)).swap.memo
				.endsWith(BY_NAME));
	}

	@Test
	public void aNodeMemoWithAnotherReceiverOrShareIsRefused() throws Exception {
		String ltc = sample(SwapChain.LTC);
		String start = "=:l:" + ltc + NODE_LIMIT;
		net.a.memoOverride = start + BY_NAME;
		assertTrue(service.quote(etherTo("LTC.LTC", ltc)).swap.memo
				.endsWith(BY_NAME));
		for (String other : new String[] {":zerionprojecu:50",
				":" + ThorAffiliate.NAME + ":51", ":" + ThorAffiliate.NAME + ":5",
				BY_ADDRESS, ":" + OTHER_OWNER + ":50", ":t:50",
				":" + ThorAffiliate.NAME, ""}) {
			net.a.memoOverride = start + other;
			reason(SwapException.Reason.MEMO_MISMATCH,
					() -> service.quote(etherTo("LTC.LTC", ltc)));
			reason(SwapException.Reason.MEMO_MISMATCH,
					() -> service.quoteBitcoin(bitcoinTo("LTC.LTC", ltc)));
		}
		net.a.memoOverride = null;
		net.b.dropAffiliateInMemo = true;
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		net.b.dropAffiliateInMemo = false;

		net.b.nameDown = true;
		net.a.memoOverride = start + BY_NAME;
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> service.quote(etherTo("LTC.LTC", ltc)));
		reason(SwapException.Reason.MEMO_MISMATCH,
				() -> service.quoteBitcoin(bitcoinTo("LTC.LTC", ltc)));
		net.a.memoOverride = start + BY_ADDRESS;
		assertTrue(service.quote(etherTo("LTC.LTC", ltc)).swap.memo
				.endsWith(BY_ADDRESS));
		net.a.memoOverride = start;
		assertNull(service.quoteBitcoin(bitcoinTo("LTC.LTC", ltc))
				.swap.affiliate);
		assertNotNull(service.pendingReview());
		assertNotNull(service.pendingBitcoinReview());
	}

	@Test
	public void aNameLookupThatStallsOrAnswersAnErrorPageCostsOnlyTheFee()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		String nameAtA = ThorFake.A + "/thorchain/thorname/";
		String nameAtB = ThorFake.B + "/thorchain/thorname/";
		Runnable stall = () -> mono.addAndGet(100_000L);
		assertTrue(100_000L > ThorSwapService.FRESH_MS);
		assertEquals(15_000, ThorSwapService.NAME_LIMIT_MS);

		net.b.nameDown = true;
		hookPart = nameAtB;
		hook = stall;
		ThorSwapService.Review ether = service.quote(etherTo("LTC.LTC", ltc));
		assertNull(hook);
		assertEquals("=:LTC.LTC:" + ltc + LIMIT + BY_ADDRESS, ether.swap.memo);
		assertEquals(mono.get() + ThorSwapService.FRESH_MS,
				ether.freshUntilElapsedMs());
		assertEquals(Arrays.asList(nameAtA + ThorAffiliate.NAME,
				nameAtB + ThorAffiliate.NAME), brief);
		assertEquals(brief, net.urls.subList(0, 2));
		assertEquals(1, net.count(nameAtA));
		assertEquals(1, net.count(nameAtB));
		assertTrue(sleeps.isEmpty());
		moveOn();
		hookPart = nameAtB;
		hook = stall;
		int atConfirm = net.urls.size();
		ThorSwapService.Sent sent = service.confirm(ether, CREDENTIAL.clone(),
				null);
		assertNull(hook);
		assertEquals(1, rig.broadcasts());
		assertTrue(sent.record.memo.endsWith(BY_ADDRESS));
		assertEquals(Collections.singletonList(ThorSwapService.MOVING_MS
				- 1_000L), sleeps);
		assertEquals(2, net.count(nameAtA));
		assertEquals(2, net.count(nameAtB));
		assertEquals(4, brief.size());
		assertEquals(brief.subList(0, 2), brief.subList(2, 4));
		assertEquals(brief.subList(2, 4),
				net.urls.subList(atConfirm, atConfirm + 2));

		sleeps.clear();
		net.urls.clear();
		brief.clear();
		net.b.nameDown = false;
		canned.put(nameAtB, new ThorClient.Answer(502,
				"<html>Bad Gateway</html>"));
		hookPart = nameAtB;
		hook = stall;
		ThorSwapService.BitcoinReview bitcoin = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		assertNull(hook);
		assertEquals("=:DOGE.DOGE:" + doge + LIMIT, bitcoin.swap.memo);
		assertNull(bitcoin.swap.affiliate);
		assertEquals(mono.get() + ThorSwapService.FRESH_MS,
				bitcoin.freshUntilElapsedMs());
		assertEquals(1, net.count(nameAtA));
		assertEquals(1, net.count(nameAtB));
		assertEquals(2, brief.size());
		assertTrue(sleeps.isEmpty());
		moveOn();
		hookPart = nameAtB;
		hook = stall;
		int atRecheck = net.urls.size();
		service.recheckBitcoin(bitcoin, 12);
		assertNull(hook);
		assertEquals(2, net.count(nameAtB));
		assertEquals(4, brief.size());
		assertEquals(Arrays.asList(nameAtA + ThorAffiliate.NAME,
				nameAtB + ThorAffiliate.NAME),
				net.urls.subList(atRecheck, atRecheck + 2));
		assertEquals(brief.subList(2, 4),
				net.urls.subList(atRecheck, atRecheck + 2));
		assertEquals(Collections.singletonList(ThorSwapService.MOVING_MS
				- 1_000L), sleeps);
		SwapJournal.Record record = service.recordBitcoinDeposit(bitcoin, TXID);
		assertEquals(bitcoin.swap.memo, record.memo);

		sleeps.clear();
		ThorClient.Answer good = net.read(nameAtA + ThorAffiliate.NAME, "t");
		assertNotNull(good);
		assertEquals(200, good.status);
		assertNotNull(ThorName.parse(good.body));
		for (ThorClient.Answer page : new ThorClient.Answer[] {
				new ThorClient.Answer(200, "<html>ok</html>"),
				new ThorClient.Answer(200, "{}"),
				new ThorClient.Answer(500, ThorFake.REFUSAL),
				new ThorClient.Answer(404, ThorFake.NO_NAME),
				new ThorClient.Answer(302, ""),
				new ThorClient.Answer(201, good.body),
				new ThorClient.Answer(404, good.body),
				new ThorClient.Answer(500, good.body)}) {
			net.urls.clear();
			canned.put(nameAtB, page);
			assertNull(service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge))
					.swap.affiliate);
			assertEquals(1, net.count(nameAtB));
			canned.clear();
			canned.put(nameAtA, page);
			net.urls.clear();
			assertNull(service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge))
					.swap.affiliate);
			assertEquals(1, net.count(nameAtA));
			assertEquals(0, net.count(nameAtB));
			canned.clear();
		}
		assertTrue(sleeps.isEmpty());
		assertTrue(service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)).swap.memo
				.endsWith(BY_NAME));
	}

	@Test
	public void fromBitcoinAReportedFeeFromZeroUpToTheCapPasses()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		Call bitcoin = () -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));
		net.a.feeAffiliate = BigInteger.ZERO;
		net.b.feeAffiliate = BigInteger.ZERO;
		ThorSwapService.BitcoinReview zero = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		assertEquals("=:DOGE.DOGE:" + doge + LIMIT + BY_NAME, zero.swap.memo);
		assertTrue(ThorAffiliate.byName(zero.swap.affiliate));
		assertEquals(BigInteger.ZERO, zero.affiliateFee());
		affiliateInQuotes(ThorAffiliate.NAME);
		moveOn();
		service.recheckBitcoin(zero, 12);
		assertEquals(zero.swap.memo,
				service.recordBitcoinDeposit(zero, TXID).memo);

		net.a.feeAffiliate = BigInteger.valueOf(165_248_868L);
		assertTrue(service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge)).swap.memo
				.endsWith(BY_NAME));
		net.a.feeAffiliate = BigInteger.valueOf(165_248_869L);
		reason(SwapException.Reason.AFFILIATE_MISMATCH, bitcoin);
		net.a.feeAffiliate = BigInteger.ZERO;
		net.b.feeAffiliate = BigInteger.valueOf(300_000_000L);
		reason(SwapException.Reason.AFFILIATE_MISMATCH, bitcoin);
		assertNull(service.pendingBitcoinReview());

		net.b.feeAffiliate = BigInteger.ZERO;
		reason(SwapException.Reason.AFFILIATE_MISMATCH,
				() -> service.quote(etherTo("DOGE.DOGE", doge)));
		net.a.nameDown = true;
		reason(SwapException.Reason.AFFILIATE_MISMATCH,
				() -> service.quote(etherTo("DOGE.DOGE", doge)));
		assertNull(service.pendingReview());
		net.a.feeAffiliate = BigInteger.ONE;
		net.b.feeAffiliate = BigInteger.ONE;
		assertTrue(service.quote(etherTo("DOGE.DOGE", doge)).swap.memo
				.endsWith(BY_ADDRESS));
	}

	@Test
	public void fromBitcoinTheNameIsLeftOutWhereItWouldShortenTheAssetName()
			throws Exception {
		String pool = "XRP.A-ABCDEFGHIJKLMNOPQRST";
		net.pool(pool, "800000000000000", "100000000");
		byte[] account = new byte[20];
		account[17] = 1;
		account[18] = 2;
		account[19] = 3;
		String near = SwapAddressKit.xrp(account);
		assertTrue(near, near.length() <= 30);
		SwapAsset token = asset(pool);
		SwapAddress.Checked target = SwapAddress.check(SwapChain.XRP, near);
		ThorAffiliate.Fee named = ThorAffiliate.forSwap(
				ThorAffiliate.Route.THORCHAIN, ThorAsset.BTC, true);
		assertNotNull(named);
		List<String> names = Arrays.asList(ThorAsset.BTC.pool(), "XRP.XRP",
				pool);
		ThorMemo with = ThorMemo.build(ThorAsset.BTC, token, target,
				ThorMemo.LONGEST_LIMIT, named, names);
		ThorMemo without = ThorMemo.build(ThorAsset.BTC, token, target,
				ThorMemo.LONGEST_LIMIT, null, names);
		assertEquals(pool, without.assetField);
		assertTrue(with.assetField.startsWith("XRP.A-"));
		assertTrue(with.assetField.length() < pool.length());
		assertTrue(with.text.length() <= ThorMemo.MAX_BITCOIN_BYTES);
		assertTrue(ThorMemo.fits(ThorAsset.BTC, token, target, named, names));
		assertFalse(ThorMemo.carries(ThorAsset.BTC, token, target, named,
				names));

		ThorSwapService.BitcoinReview r = service.quoteBitcoin(bitcoinTo(pool,
				near));
		assertEquals("=:" + pool + ":" + near + LIMIT, r.swap.memo);
		assertNull(r.swap.affiliate);
		assertTrue(r.checked.named);
		assertEquals(BigInteger.ZERO, r.affiliateFee());
		affiliateInQuotes(null);
		moveOn();
		service.recheckBitcoin(r, 12);
		assertEquals(r.swap.memo, service.recordBitcoinDeposit(r, TXID).memo);

		net.urls.clear();
		ThorSwapService.BitcoinReview coin = service.quoteBitcoin(bitcoinTo(
				"XRP.XRP", near));
		assertEquals("=:XRP.XRP:" + near + LIMIT + BY_NAME, coin.swap.memo);
		affiliateInQuotes(ThorAffiliate.NAME);
		assertTrue(ThorMemo.carries(ThorAsset.BTC, asset("XRP.XRP"), target,
				named, names));
		SwapAddress.Checked far = SwapAddress.check(SwapChain.BSC,
				EthSwapRig.DEST.toLowerHex());
		assertFalse(ThorMemo.carries(ThorAsset.BTC, asset("BSC.BNB"), far, named,
				Arrays.asList("BSC.BNB")));
		assertFalse(ThorMemo.carries(ThorAsset.BTC, asset("LTC.LTC"),
				SwapAddress.check(SwapChain.LTC, SwapAddressKit.witness("ltc", 0,
						SwapAddressKit.bytes(32, 0x31))), named,
				Arrays.asList("LTC.LTC")));
	}

	@Test
	public void codeFoundAtAnEnteredAddressAtConfirmStopsTheSwap()
			throws Exception {
		String mixed = EthSwapRig.DEST.toChecksumString();
		ThorSwapService.Review first = service.quote(etherTo(
				ThorAsset.USDT.pool(), mixed));
		moveOn();
		codeFails = true;
		wallet(EthWalletException.Reason.SOURCES_DISAGREE,
				() -> service.confirm(first, CREDENTIAL.clone(), null));
		assertNotNull(service.pendingReview());
		assertEquals(0, authorizations);
		codeFails = false;
		rig.setCode(EthSwapRig.DEST, new byte[] {0x60});
		reason(SwapException.Reason.DESTINATION_CONTRACT,
				() -> service.confirm(first, CREDENTIAL.clone(), null));
		assertNull(service.pendingReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(first, CREDENTIAL.clone(), null));

		rig.setCode(EthSwapRig.DEST, new byte[0]);
		ThorSwapService.Review second = service.quote(etherTo(
				ThorAsset.DAI.pool(), mixed));
		moveOn();
		byte[] delegated = new byte[23];
		delegated[0] = (byte) 0xef;
		delegated[1] = 0x01;
		delegated[22] = 0x07;
		rig.setCode(EthSwapRig.DEST, delegated);
		reason(SwapException.Reason.DESTINATION_CONTRACT,
				() -> service.confirm(second, CREDENTIAL.clone(), null));
		assertNull(service.pendingReview());
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		assertTrue(service.records(rig.walletId()).isEmpty());

		ThorSwapService.Review elsewhere = service.quote(etherTo("BSC.BNB",
				mixed));
		moveOn();
		codeFails = true;
		service.confirm(elsewhere, CREDENTIAL.clone(), null);
		assertEquals(1, rig.broadcasts());
		assertEquals(1, authorizations);
	}

	@Test
	public void aVaultListedWithoutItsKeyAtOneSourceIsNotPaid() throws Exception {
		String ltc = sample(SwapChain.LTC);
		String doge = sample(SwapChain.DOGE);
		Call etherQuote = () -> service.quote(etherTo("LTC.LTC", ltc));
		Call bitcoinQuote = () -> service.quoteBitcoin(bitcoinTo("DOGE.DOGE",
				doge));
		ThorSwapService.Review ether = service.quote(etherTo("LTC.LTC", ltc));
		ThorSwapService.BitcoinReview bitcoin = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		net.b.vaultKey = null;
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.confirm(ether, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.recheckBitcoin(bitcoin, 12));
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, etherQuote);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, bitcoinQuote);
		net.b.vaultKey = "";
		reason(SwapException.Reason.VAULT_UNCONFIRMED, etherQuote);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, bitcoinQuote);
		net.b.vaultKey = ThorFake.VAULT_KEY;
		net.a.vaultKey = null;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, etherQuote);
		reason(SwapException.Reason.VAULT_UNCONFIRMED, bitcoinQuote);
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
		net.a.vaultKey = ThorFake.VAULT_KEY;
		service.quote(etherTo("LTC.LTC", ltc));
		service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));

		net.a.moreVaults.add(new String[] {ThorVaults.ACTIVE, "BTC",
				ThorFake.BTC_VAULT, null});
		reason(SwapException.Reason.VAULT_UNCONFIRMED, bitcoinQuote);
		service.quote(etherTo("LTC.LTC", ltc));
		net.a.moreVaults.clear();
		net.a.moreVaults.add(new String[] {INACTIVE, "BTC", ThorFake.BTC_OTHER,
				null});
		reason(SwapException.Reason.DESTINATION_NETWORK, () -> service.quote(
				etherTo(ThorAsset.BTC.pool(), ThorFake.BTC_OTHER)));
		service.quoteBitcoin(bitcoinTo("DOGE.DOGE", doge));
	}

	@Test
	public void theSavedStateSetsGiveTheOfferedListThroughTheService()
			throws Exception {
		for (String set : new String[] {"s1", "s2", "s3"}) {
			ThorLiveAnswersTest.Saved saved = new ThorLiveAnswersTest.Saved(set);
			live = saved;
			List<SwapAsset> offered = service.destinations(rig.walletId());
			assertEquals(set, 25, offered.size());
			assertEquals(set, ThorAsset.BTC, offered.get(0).own);
			assertEquals(set, 10, saved.urls.size());
			for (String url : saved.urls) {
				assertFalse(url, url.contains("/thorname/"));
				assertFalse(url, url.contains("/quote/"));
			}
		}
		live = null;
		assertTrue(sleeps.isEmpty());
		assertTrue(brief.isEmpty());
	}

	private SwapJournal.Record sentFromBitcoin(String keeper, String txid)
			throws Exception {
		ThorSwapService.BitcoinReview r = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", sample(SwapChain.DOGE), keeper));
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, txid);
		assertTrue(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.SENT));
		return record;
	}

	private static SwapJournal.Stage stageOf(List<SwapJournal.Record> list,
			String id) {
		for (SwapJournal.Record r : list) if (r.id.equals(id)) return r.stage;
		throw new AssertionError(id);
	}

	@Test
	public void aWalletThatCannotBeCheckedDoesNotStopTheBitcoinStatusCheck()
			throws Exception {
		String broken = secondWallet(EthSwapRig.DEST);
		String keeper = secondWallet(EthSwapRig.DEST);
		assertEquals(broken, rig.store().listWallets().get(1).id);
		assertEquals(keeper, rig.store().listWallets().get(2).id);
		SwapJournal.Record lost = sentFromBitcoin(broken, TXID);
		SwapJournal.Record kept = sentFromBitcoin(keeper,
				TXID.replace('9', '8'));
		others.remove(broken);
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.refreshStatus(broken));
		net.a.status = ThorFake.completed(kept);
		net.b.status = ThorFake.completed(kept);
		List<SwapJournal.Record> after =
				service.refreshBitcoinStatus(BTC_WALLET);
		assertEquals(2, after.size());
		assertEquals(SwapJournal.Stage.SENT, stageOf(after, lost.id));
		assertEquals(SwapJournal.Stage.COMPLETED, stageOf(after, kept.id));

		new ThorEndpoints(false, ThorFake.A, ThorFake.B).save(rig.store());
		reason(SwapException.Reason.SWAPS_OFF,
				() -> service.refreshBitcoinStatus(BTC_WALLET));
		new ThorEndpoints(true, ThorFake.A, ThorFake.B).save(rig.store());
		assertEquals(SwapJournal.Stage.SENT, stageOf(
				service.refreshBitcoinStatus(BTC_WALLET), lost.id));
		signedOut = true;
		wallet(EthWalletException.Reason.SESSION_INVALIDATED,
				() -> service.refreshBitcoinStatus(BTC_WALLET));
	}
}
