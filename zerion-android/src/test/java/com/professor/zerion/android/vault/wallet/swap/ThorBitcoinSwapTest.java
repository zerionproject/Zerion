package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.junit.Before;
import org.junit.Test;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorBitcoinSwapTest {

	private static final String TARGET = "target";
	private static final String BTC_WALLET = "btc-wallet";
	private static final long SAT = 1_000_000L;
	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final byte[] ROUTER_CODE = {0x60, (byte) 0x80, 0x60, 0x40};
	private static final String TXID =
			"9f2c45a12db0144909b5db269415f7319179105982ac70ed80d76ea79d923ebf";
	private static final String BARE = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true},"
			+ "\"inbound_finalised\":{\"completed\":true},"
			+ "\"swap_finalised\":{\"completed\":true},"
			+ "\"outbound_signed\":{\"completed\":true}},"
			+ "\"out_txs\":[{\"id\":\"ABCD\",\"memo\":\"OUT:1234\"}]}";

	private final EthSwapRig rig = new EthSwapRig();
	private final ThorFake net = new ThorFake();
	private final AtomicLong wall = new AtomicLong(ThorFake.NOW * 1000L);
	private final AtomicLong mono = new AtomicLong(50_000L);
	private final List<Long> sleeps = new ArrayList<>();
	private final Set<WalletBalanceCache.Asset> hidden =
			EnumSet.noneOf(WalletBalanceCache.Asset.class);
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

	private ThorSwapService.Wallets wallets() {
		EthEndpoint send = EthEndpoint.tryParse(EthEndpointConfig.DEFAULT_SEND,
				EthEndpoint.Role.SEND, EthEndpoint.Source.DEFAULT, 0);
		return new ThorSwapService.Wallets() {
			@Override
			public boolean sectionOpen() {
				return rig.vault().isUnlocked();
			}

			@Override
			public EthAddress storedAddress(String walletId)
					throws EthWalletException {
				if (walletId.equals(rig.walletId())) return EthSwapRig.OWN;
				if (walletId.equals(TARGET)) return EthSwapRig.DEST;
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
				return walletId.equals(rig.walletId()) ? hidden
						: EnumSet.noneOf(WalletBalanceCache.Asset.class);
			}
		};
	}

	@Before
	public void setUp() throws Exception {
		rig.setCode(EthSwapRig.ROUTER, ROUTER_CODE);
		service = new ThorSwapService(wallets(), rig.store(), rig.vault(), net,
				wall::get, mono::get, sleeps::add, Keccak.hash(ROUTER_CODE),
				false);
		new ThorEndpoints(true, ThorFake.A, ThorFake.B).save(rig.store());
	}

	private ThorSwapService.BitcoinRequest btcToEth() throws Exception {
		return new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT, rig.walletId(),
				ThorAsset.ETH, 100).withChecked(checked());
	}

	private ThorSwapService.CheckedWallet checked() throws Exception {
		return service.checkWallet(rig.walletId(), ThorTestWallets.password());
	}

	private ThorSwapService.BitcoinReview quote() throws Exception {
		return service.quoteBitcoin(btcToEth());
	}

	private void moveOn() {
		net.a.height++;
		net.b.height++;
		mono.addAndGet(1_000L);
		wall.addAndGet(1_000L);
	}

	@Test
	public void bitcoinOriginCarriesNoAffiliateAndFitsAnOpReturn()
			throws Exception {
		assertNull(ThorAffiliate.forSwap(ThorAffiliate.Route.THORCHAIN,
				ThorAsset.BTC));
		ThorSwapService.BitcoinReview r = quote();
		assertTrue(r.checked.named);
		assertSame(r, service.pendingBitcoinReview());
		SwapPlan s = r.swap;
		assertNull(s.affiliate);
		assertNull(s.sender);
		assertNull(s.router);
		assertEquals(ThorAsset.BTC, s.from);
		assertEquals(BTC_WALLET, s.fromWalletId);
		assertEquals(rig.walletId(), s.toWalletId);
		assertEquals(BigInteger.valueOf(SAT), s.amountNative);
		assertEquals(EthSwapRig.OWN.toLowerHex(), s.destination);
		assertEquals(ThorFake.BTC_VAULT, s.vault);
		assertFalse(s.memo.contains(ThorAffiliate.THOR_ADDRESS));
		assertFalse(s.memo.contains(ThorAffiliate.NAME));
		assertTrue(s.memo.contains(EthSwapRig.OWN.toLowerHex()));
		assertTrue(r.memoBytes().length <= ThorMemo.MAX_BITCOIN_BYTES);
		assertTrue(r.memoBytes().length <= 80);
		assertEquals(s.memo, new String(r.memoBytes(), StandardCharsets.US_ASCII));
		assertEquals(BigInteger.ZERO, r.affiliateFee());
		assertEquals(12L, r.requiredFeeRate());
		assertEquals(32, s.fingerprint().length);
		for (String url : net.urls) {
			if (url.contains("/quote/swap?")) {
				assertFalse(url, url.contains("affiliate"));
				assertTrue(url, url.contains("from_asset=BTC.BTC"));
			}
		}
	}

	@Test
	public void bitcoinOriginNeedsAnEthereumTarget() throws Exception {
		reason(SwapException.Reason.UNSUPPORTED_PAIR, () -> service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT, TARGET,
						ThorAsset.BTC, 100)));
		reason(SwapException.Reason.INVALID_TOLERANCE, () -> service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT, TARGET,
						ThorAsset.ETH, 1000)));
		reason(SwapException.Reason.INVALID_AMOUNT, () -> service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(BTC_WALLET, 0, TARGET,
						ThorAsset.ETH, 100)));
		assertTrue(net.urls.isEmpty());
	}

	@Test
	public void vaultsThatDisagreeAreRefused() throws Exception {
		net.b.btcQuoteVault = ThorFake.BTC_OTHER;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
		net.b.btcQuoteVault = ThorFake.BTC_VAULT;
		net.b.btcVault = ThorFake.BTC_OTHER;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
		net.b.btcVault = ThorFake.BTC_VAULT;
		net.a.btcQuoteVault = ThorFake.BTC_OTHER;
		net.b.btcQuoteVault = ThorFake.BTC_OTHER;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
		String broken = "bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyv";
		for (ThorFake.Node n : new ThorFake.Node[] {net.a, net.b}) {
			n.btcVault = broken;
			n.btcQuoteVault = broken;
		}
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
		assertNull(service.pendingBitcoinReview());
	}

	@Test
	public void retiringVaultIsRefused() throws Exception {
		net.a.btcRetiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
		net.a.btcRetiring = false;
		net.b.btcRetiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED, this::quote);
	}

	@Test
	public void haltedBitcoinIsRefused() throws Exception {
		net.a.btcHalted = true;
		reason(SwapException.Reason.HALTED, this::quote);
		net.a.btcHalted = false;
		net.b.btcPaused = true;
		reason(SwapException.Reason.HALTED, this::quote);
		net.b.btcPaused = false;
		String[] keys = {"HALTBTCTRADING", "HALTSIGNINGBTC", "HALTBTCCHAIN",
				"HALTBTCHAIN", "SOLVENCYHALTBTCCHAIN",
				"SOLVENCYHALTVAULT-0123abcd-BTC"};
		for (String k : keys) {
			net.b.mimir.put(k, 1L);
			reason(SwapException.Reason.HALTED, this::quote);
			net.b.mimir.put(k, 0L);
		}
		assertNotNull(quote());
	}

	@Test
	public void widenedHaltKeysStayOnTheirOwnChain() throws Exception {
		net.a.mimir.put("HALTETHSIGNING", 1L);
		reason(SwapException.Reason.HALTED, this::quote);
		net.a.mimir.put("HALTETHSIGNING", 0L);
		net.a.mimir.put("SOLVENCYHALTVAULT-0123abcd-ETH", 1L);
		reason(SwapException.Reason.HALTED, this::quote);
		net.a.mimir.put("SOLVENCYHALTVAULT-0123abcd-ETH", 0L);
		net.a.mimir.put("HALTDOGETRADING", 1L);
		assertNotNull(quote());
	}

	@Test
	public void staleOrExpiringReviewIsRefused() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		mono.addAndGet(ThorSwapService.FRESH_MS + 1);
		reason(SwapException.Reason.PRICE_OUT_OF_DATE,
				() -> service.recheckBitcoin(r, 12));
		assertNull(service.pendingBitcoinReview());
		ThorSwapService.BitcoinReview again = quote();
		wall.set((again.swap.expiry - ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS
				+ 1) * 1000L);
		reason(SwapException.Reason.EXPIRED,
				() -> service.recheckBitcoin(again, 12));
		wall.set(ThorFake.NOW * 1000L);
		ThorSwapService.BitcoinReview frozen = quote();
		mono.addAndGet(1_000L);
		reason(SwapException.Reason.CHAIN_STALLED,
				() -> service.recheckBitcoin(frozen, 12));
	}

	@Test
	public void pricesThatDisagreeAreRefused() throws Exception {
		net.b.expectedOut = new BigInteger("31000000000");
		reason(SwapException.Reason.PRICES_DISAGREE, this::quote);
	}

	@Test
	public void feeRateUsesTheHighestAskAndIsBounded() throws Exception {
		net.b.btcGasRate = "15";
		assertEquals(15L, quote().requiredFeeRate());
		net.b.btcGasRate = "10";
		net.a.quoteGasRate = "20";
		assertEquals(20L, quote().requiredFeeRate());
		net.a.quoteGasRate = "12";
		net.a.quoteGasUnits = null;
		net.b.btcGasUnits = null;
		assertEquals(12L, quote().requiredFeeRate());
		net.a.quoteGasUnits = "gwei";
		reason(SwapException.Reason.MALFORMED, this::quote);
		net.a.quoteGasUnits = "satsperbyte";
		net.b.btcGasUnits = "gwei";
		reason(SwapException.Reason.MALFORMED, this::quote);
		net.b.btcGasUnits = "satsperbyte";
		for (ThorFake.Node n : new ThorFake.Node[] {net.a, net.b}) {
			n.btcGasRate = "0";
			n.quoteGasRate = "0";
		}
		reason(SwapException.Reason.MALFORMED, this::quote);
		net.a.btcGasRate = "101";
		reason(SwapException.Reason.FEES_TOO_HIGH, this::quote);
	}

	@Test
	public void recheckRefusesADepositPayingBelowTheAsk() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		reason(SwapException.Reason.FEE_RATE_TOO_LOW,
				() -> service.recheckBitcoin(r, 11.9));
		ThorSwapService.BitcoinReview again = quote();
		moveOn();
		net.a.btcGasRate = "30";
		reason(SwapException.Reason.FEE_RATE_TOO_LOW,
				() -> service.recheckBitcoin(again, 20));
		net.a.btcGasRate = "10";
		ThorSwapService.BitcoinReview fine = quote();
		moveOn();
		service.recheckBitcoin(fine, 12);
		assertSame(fine, service.pendingBitcoinReview());
	}

	@Test
	public void recheckRefusesAVaultThatChangedOrRetired() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		net.b.btcVault = ThorFake.BTC_OTHER;
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.recheckBitcoin(r, 12));
		net.b.btcVault = ThorFake.BTC_VAULT;
		ThorSwapService.BitcoinReview again = quote();
		moveOn();
		net.a.btcRetiring = true;
		reason(SwapException.Reason.VAULT_UNCONFIRMED,
				() -> service.recheckBitcoin(again, 12));
		net.a.btcRetiring = false;
		ThorSwapService.BitcoinReview third = quote();
		moveOn();
		net.a.mimir.put("HALTSIGNINGBTC", 1L);
		reason(SwapException.Reason.HALTED,
				() -> service.recheckBitcoin(third, 12));
	}

	@Test
	public void journalRoundTripForABitcoinDeposit() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		reason(SwapException.Reason.MALFORMED,
				() -> service.recordBitcoinDeposit(r, "ABCD"));
		reason(SwapException.Reason.MALFORMED,
				() -> service.recordBitcoinDeposit(r, TXID.toUpperCase()));
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertNull(service.pendingBitcoinReview());
		assertEquals(SwapJournal.Stage.PREPARED, record.stage);
		List<SwapJournal.Record> stored = service.records(rig.walletId());
		assertEquals(1, stored.size());
		SwapJournal.Record read = stored.get(0);
		assertEquals(record.id, read.id);
		assertEquals(ThorAsset.BTC, read.from);
		assertEquals(ThorAsset.ETH, read.to.own);
		assertEquals(BTC_WALLET, read.fromWalletId);
		assertEquals(rig.walletId(), read.toWalletId);
		assertEquals(r.swap.memo, read.memo);
		assertEquals(ThorFake.BTC_VAULT, read.vault);
		assertEquals(Collections.singletonList(TXID), read.depositHashes);
		assertEquals(BigInteger.valueOf(SAT), read.amountNative);
		service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT);
		assertEquals(SwapJournal.Stage.SENT,
				service.records(rig.walletId()).get(0).stage);
		net.a.status = ThorFake.completed(read);
		net.b.status = "{\"stages\":{\"inbound_observed\":{\"completed\":true}}}";
		assertEquals(SwapJournal.Stage.CHECKING,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.b.status = BARE;
		assertEquals(SwapJournal.Stage.CHECKING,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.a.status = BARE;
		assertEquals(SwapJournal.Stage.OUTBOUND,
				service.refreshStatus(rig.walletId()).get(0).stage);
		net.a.status = ThorFake.completed(read);
		net.b.status = ThorFake.completed(read);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(ThorFake.PAID_ID, done.outHash);
		assertEquals(read.expectedOut, done.paidOut);
		boolean asked = false;
		for (String url : net.urls) {
			if (url.contains("/tx/status/") && url.toLowerCase().contains(TXID)) {
				asked = true;
			}
		}
		assertTrue(asked);
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(r, TXID));
	}

	@Test
	public void aSettledOutcomeOnlyMovesAPreparedRecord() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		service.settleBitcoinDeposit(record, SwapJournal.Stage.UNCLEAR);
		assertEquals(SwapJournal.Stage.UNCLEAR,
				service.records(rig.walletId()).get(0).stage);
		service.settleBitcoinDeposit(record, SwapJournal.Stage.NOT_SENT);
		assertEquals(SwapJournal.Stage.UNCLEAR,
				service.records(rig.walletId()).get(0).stage);
	}

	@Test
	public void aGoneDepositMovesItsSwapToNotSent() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertTrue(service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT));
		SwapJournal j = service.readJournal(rig.walletId());
		j = j.put(new SwapJournal.Record("seen", 1L, BTC_WALLET, rig.walletId(),
				ThorAsset.BTC, ThorAsset.ETH, BigInteger.ONE, BigInteger.ONE,
				BigInteger.ONE, EthSwapRig.OWN.toLowerHex(), "=:e:x",
				ThorFake.BTC_VAULT, ThorFake.NOW + 900,
				Collections.singletonList(TXID), SwapJournal.Stage.OBSERVED, ""));
		j = j.put(new SwapJournal.Record("eth", 1L, rig.walletId(), TARGET,
				ThorAsset.ETH, ThorAsset.USDT, TENTH, BigInteger.ONE,
				BigInteger.ONE, EthSwapRig.DEST.toLowerHex(), "=:x",
				ThorFake.VAULT, ThorFake.NOW + 900,
				Collections.singletonList(TXID), SwapJournal.Stage.SENT, ""));
		service.writeJournal(rig.walletId(), j);
		String other = TXID.replace('9', '8');
		assertEquals(0, service.markBitcoinDepositsGone(rig.walletId(),
				Collections.singletonList(other)));
		assertEquals(1, service.markBitcoinDepositsGone(rig.walletId(),
				Collections.singletonList(TXID.toUpperCase())));
		SwapJournal after = service.readJournal(rig.walletId());
		assertEquals(SwapJournal.Stage.NOT_SENT, after.find(record.id).stage);
		assertEquals(SwapJournal.Stage.OBSERVED, after.find("seen").stage);
		assertEquals(SwapJournal.Stage.SENT, after.find("eth").stage);
		assertEquals(0, service.markBitcoinDepositsGone(rig.walletId(),
				Collections.singletonList(TXID)));
	}

	@Test
	public void aReleasedDepositKeepsItsSwapOpenAndChecked() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertTrue(service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT));
		assertEquals(1, service.markBitcoinDepositsReleased(rig.walletId(),
				Collections.singletonList(TXID)));
		SwapJournal.Record released =
				service.readJournal(rig.walletId()).find(record.id);
		assertEquals(SwapJournal.Stage.UNCLEAR, released.stage);
		assertTrue(released.stage.open);
		assertEquals(0, service.markBitcoinDepositsReleased(rig.walletId(),
				Collections.singletonList(TXID)));
		net.a.status = ThorFake.completed(released);
		net.b.status = ThorFake.completed(released);
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals(0, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(SwapJournal.Stage.COMPLETED,
				service.readJournal(rig.walletId()).find(record.id).stage);
	}

	@Test
	public void aRefusedDepositIsUnclearUntilTheChainDecides() throws Exception {
		for (boolean conflict : new boolean[] {false, true}) {
			ThorSwapService.BitcoinReview r = quote();
			moveOn();
			service.recheckBitcoin(r, 12);
			String txid = conflict ? TXID.replace('9', '7') : TXID;
			SwapJournal.Record record = service.recordBitcoinDeposit(r, txid);
			assertTrue(service.settleBitcoinDeposit(record,
					SwapJournal.Stage.UNCLEAR));
			SwapJournal.Record open =
					service.readJournal(rig.walletId()).find(record.id);
			assertEquals(SwapJournal.Stage.UNCLEAR, open.stage);
			assertTrue(open.stage.open);
			if (conflict) {
				assertEquals(1, service.markBitcoinDepositsGone(rig.walletId(),
						Collections.singletonList(txid)));
				assertEquals(SwapJournal.Stage.NOT_SENT,
						service.readJournal(rig.walletId()).find(record.id).stage);
			} else {
				assertEquals(1, service.markBitcoinDepositsConfirmed(
						rig.walletId(), Collections.singletonList(txid)));
				assertEquals(SwapJournal.Stage.SENT,
						service.readJournal(rig.walletId()).find(record.id).stage);
			}
		}
	}

	@Test
	public void aLateConfirmationReopensTheSwapWhateverItsLocalState()
			throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertTrue(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.NOT_SENT));
		assertEquals(1, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(SwapJournal.Stage.SENT,
				service.readJournal(rig.walletId()).find(record.id).stage);
		assertEquals(1, service.markBitcoinDepositsReleased(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(1, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(SwapJournal.Stage.SENT,
				service.readJournal(rig.walletId()).find(record.id).stage);
		assertEquals(1, service.markBitcoinDepositsGone(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(1, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(SwapJournal.Stage.SENT,
				service.readJournal(rig.walletId()).find(record.id).stage);
		assertEquals(0, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
	}

	@Test
	public void aSettleThatCannotBeStoredReportsInsteadOfThrowing()
			throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		SwapJournal.Record unstorable = new SwapJournal.Record(record.id,
				record.createdAt, record.fromWalletId, TARGET, record.from,
				record.to, record.amountNative, record.expectedOut,
				record.minimumOut, record.destination, record.memo,
				record.vault, record.expiry, record.depositHashes,
				record.stage, record.outHash);
		assertFalse(service.settleBitcoinDeposit(unstorable,
				SwapJournal.Stage.SENT));
		assertTrue(service.settleBitcoinDeposit(record,
				SwapJournal.Stage.SENT));
	}

	@Test
	public void fullJournalRefusesTheDepositRecord() throws Exception {
		SwapJournal j = SwapJournal.empty();
		for (int i = 0; i < SwapJournal.MAX_RECORDS; i++) {
			j = j.put(new SwapJournal.Record("s" + i, 1L, rig.walletId(), TARGET,
					ThorAsset.ETH, ThorAsset.USDT, TENTH, BigInteger.ONE,
					BigInteger.ONE, EthSwapRig.DEST.toLowerHex(), "=:x",
					ThorFake.VAULT, ThorFake.NOW + 900,
					Collections.singletonList("ab"), SwapJournal.Stage.SENT, ""));
		}
		service.writeJournal(rig.walletId(), j);
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		reason(SwapException.Reason.JOURNAL_FULL,
				() -> service.recordBitcoinDeposit(r, TXID));
		assertEquals(SwapJournal.MAX_RECORDS, service.records(rig.walletId()).size());
	}

	@Test
	public void lockWipesThePendingBitcoinReview() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		assertNotNull(service.pendingBitcoinReview());
		rig.lock();
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(r, 12));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(r, TXID));
	}

	@Test
	public void discardAndSettingsChangesDropThePendingReview() throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		service.discardBitcoin();
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(r, 12));
		ThorSwapService.BitcoinReview again = quote();
		new ThorEndpoints(true, ThorFake.A, "https://thornode.gamma-example.com")
				.save(rig.store());
		moveOn();
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(again, 12));
	}

	@Test
	public void ethereumToBitcoinNeedsAValidOwnNetworkAddress() throws Exception {
		String[] refused = {null, "", "BC1QCR8TE4KR609GCAWUTMRZA0J4XV80JY8Z306FYU",
				"tb1qw508d6qejxtdg4y5r3zarvary0c5xw7kxpjzsx",
				"bc1p5cyxnuxmeuwuvkwfem96lqzszd02n6xdcjrs20cac6yqjjwudpxqkedrcr",
				"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyv",
				"1BvBMSEYstWetqTFn5Au4m4GFg7xJaNVN2",
				"bc1qcr8te4kr609gcawutmrza0j4xv80jy8z306fyu:x"};
		for (String d : refused) {
			reason(SwapException.Reason.DESTINATION_INVALID, () -> service.quote(
					new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH,
							TENTH, BTC_WALLET, ThorAsset.BTC, 100, d)));
		}
		assertTrue(net.urls.isEmpty());
		ThorSwapService.Review r = service.quote(new ThorSwapService.Request(
				rig.walletId(), ThorAsset.ETH, TENTH, BTC_WALLET, ThorAsset.BTC,
				100, ThorFake.BTC_OTHER));
		SwapPlan s = r.swap;
		assertEquals(ThorAsset.BTC, s.to.own);
		assertEquals(BTC_WALLET, s.toWalletId);
		assertEquals(ThorFake.BTC_OTHER, s.destination);
		assertTrue(s.memo.contains(":" + ThorFake.BTC_OTHER + ":"));
		assertTrue(s.memo.endsWith(":" + ThorAffiliate.NAME + ":50"));
		assertNotNull(s.affiliate);
		assertEquals(50, s.affiliate.bps);
		assertEquals(EthSwapRig.OWN, s.sender);
		assertEquals(EthSendPlan.Purpose.ROUTER_DEPOSIT, r.plan.purpose());
		assertEquals(ThorFake.VAULT, s.vault);
	}

	private static void hiddenRefused(Call c) throws Exception {
		try {
			c.run();
			fail();
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.TOKEN_UNAVAILABLE, e.reason());
		}
	}

	@Test
	public void aBitcoinReviewIntoATokenHiddenSinceIsRefused() throws Exception {
		ThorSwapService.BitcoinRequest toUsdt = new ThorSwapService.BitcoinRequest(
				BTC_WALLET, SAT, rig.walletId(), ThorAsset.USDT, 100)
				.withChecked(checked());
		ThorSwapService.BitcoinReview r = service.quoteBitcoin(toUsdt);
		moveOn();
		hidden.add(WalletBalanceCache.Asset.USDT);
		hiddenRefused(() -> service.recheckBitcoin(r, 12));
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(r, TXID));
		assertTrue(service.records(rig.walletId()).isEmpty());

		hidden.clear();
		ThorSwapService.BitcoinReview again = service.quoteBitcoin(toUsdt);
		moveOn();
		service.recheckBitcoin(again, 12);
		hidden.add(WalletBalanceCache.Asset.USDT);
		hiddenRefused(() -> service.recordBitcoinDeposit(again, TXID));
		assertNull(service.pendingBitcoinReview());
		assertTrue(service.records(rig.walletId()).isEmpty());
	}

	@Test
	public void aPreparedBitcoinDepositTheWalletNeverHeldIsClosedAfterItsExpiry()
			throws Exception {
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertEquals(SwapJournal.Stage.PREPARED, record.stage);
		net.a.status = "{}";
		net.b.status = "{}";
		List<String> asked = new ArrayList<>();
		ThorSwapService.DepositJournal unknown = txid -> {
			asked.add(txid);
			return false;
		};
		assertEquals("not before its expiry", SwapJournal.Stage.PREPARED,
				service.refreshBitcoinStatus(BTC_WALLET, unknown).get(0).stage);
		wall.set((record.expiry + 1) * 1000L);
		assertEquals("not without the journal of the paying wallet",
				SwapJournal.Stage.PREPARED,
				service.refreshBitcoinStatus(BTC_WALLET).get(0).stage);
		assertEquals(SwapJournal.Stage.PREPARED,
				service.refreshStatus(rig.walletId()).get(0).stage);
		assertEquals("not when the wallet holds the transaction",
				SwapJournal.Stage.PREPARED, service.refreshBitcoinStatus(
						BTC_WALLET, txid -> true).get(0).stage);
		assertEquals("not when the wallet journal cannot be read",
				SwapJournal.Stage.PREPARED, service.refreshBitcoinStatus(
						BTC_WALLET, txid -> {
							throw new java.io.IOException("unreadable");
						}).get(0).stage);
		net.a.status = null;
		assertEquals("not while a source does not answer",
				SwapJournal.Stage.PREPARED,
				service.refreshBitcoinStatus(BTC_WALLET, unknown).get(0).stage);
		net.a.status = "{}";
		asked.clear();
		SwapJournal.Record closed =
				service.refreshBitcoinStatus(BTC_WALLET, unknown).get(0);
		assertEquals(SwapJournal.Stage.NOT_SENT, closed.stage);
		assertEquals(Collections.singletonList(TXID), asked);
		assertEquals(Collections.singletonList(TXID), closed.depositHashes);
	}

	@Test
	public void swapsFromBitcoinAreListedForTheWalletThatPaid()
			throws Exception {
		assertTrue(service.bitcoinRecords(BTC_WALLET).isEmpty());
		ThorSwapService.BitcoinReview r = quote();
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT);
		List<SwapJournal.Record> mine = service.bitcoinRecords(BTC_WALLET);
		assertEquals(1, mine.size());
		assertEquals(record.id, mine.get(0).id);
		assertEquals(SwapJournal.Stage.SENT, mine.get(0).stage);
		assertTrue(service.bitcoinRecords("another-wallet").isEmpty());
		int before = net.urls.size();
		assertTrue(service.refreshBitcoinStatus("another-wallet").isEmpty());
		assertEquals(before, net.urls.size());
		net.a.status = ThorFake.completed(mine.get(0));
		net.b.status = ThorFake.completed(mine.get(0));
		List<SwapJournal.Record> after =
				service.refreshBitcoinStatus(BTC_WALLET);
		assertEquals(1, after.size());
		assertEquals(SwapJournal.Stage.COMPLETED, after.get(0).stage);
		assertEquals(ThorFake.PAID_ID, after.get(0).outHash);
		assertTrue(net.urls.size() > before);
		int settled = net.urls.size();
		service.refreshBitcoinStatus(BTC_WALLET);
		assertEquals(settled, net.urls.size());
	}

	@Test
	public void swapsFromBitcoinAreNotListedOnceTheVaultIsLocked()
			throws Exception {
		rig.lock();
		try {
			service.bitcoinRecords(BTC_WALLET);
			fail("expected a refusal");
		} catch (Exception refused) {
			assertTrue(net.urls.isEmpty());
		}
	}
}
