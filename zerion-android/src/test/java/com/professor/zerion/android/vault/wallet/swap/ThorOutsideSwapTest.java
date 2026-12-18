package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthAddressGuard;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ThorOutsideSwapTest {

	private static final String TARGET = "target";
	private static final String BTC_WALLET = "btc-wallet";
	private static final char[] CREDENTIAL = {'2', '4', '6', '8'};
	private static final long SAT = 1_000_000L;
	private static final BigInteger TENTH = new BigInteger("100000000000000000");
	private static final byte[] ROUTER_CODE = {0x60, (byte) 0x80, 0x60, 0x40};
	private static final String TXID =
			"9f2c45a12db0144909b5db269415f7319179105982ac70ed80d76ea79d923ebf";
	private static final String LIMIT = ":29502e6/1/0";
	private static final String COMPLETED = "{\"stages\":{"
			+ "\"inbound_observed\":{\"completed\":true},"
			+ "\"inbound_finalised\":{\"completed\":true},"
			+ "\"swap_finalised\":{\"completed\":true},"
			+ "\"outbound_signed\":{\"completed\":true}},"
			+ "\"out_txs\":[{\"id\":\"ABCD\",\"memo\":\"OUT:1234\"}]}";

	private final EthSwapRig rig = new EthSwapRig();
	private final ThorFake net = new ThorFake().wide();
	private final AtomicLong wall = new AtomicLong(ThorFake.NOW * 1000L);
	private final AtomicLong mono = new AtomicLong(50_000L);
	private final List<Long> sleeps = new ArrayList<>();
	private final Set<WalletBalanceCache.Asset> hidden =
			EnumSet.noneOf(WalletBalanceCache.Asset.class);
	private int authorizations;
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

	private static void hiddenRefused(Call c) throws Exception {
		try {
			c.run();
			fail("expected a refusal");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.TOKEN_UNAVAILABLE, e.reason());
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
		return new ThorSwapService.BitcoinRequest(BTC_WALLET, SAT,
				rig.walletId(), asset(pool), 100, address);
	}

	private static void text(DataOutputStream out, String s) throws IOException {
		byte[] b = s.getBytes(StandardCharsets.UTF_8);
		out.writeShort(b.length);
		out.write(b);
	}

	private static byte[] firstFormat(List<SwapJournal.Record> records)
			throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		out.writeByte(1);
		out.writeInt(records.size());
		for (SwapJournal.Record r : records) {
			ThorAsset to = r.to.own;
			assertNotNull(to);
			text(out, r.id);
			out.writeLong(r.createdAt);
			text(out, r.fromWalletId);
			text(out, r.toWalletId);
			text(out, r.from.name());
			text(out, to.name());
			text(out, r.amountNative.toString());
			text(out, r.expectedOut.toString());
			text(out, r.minimumOut.toString());
			text(out, r.destination);
			text(out, r.memo);
			text(out, r.vault);
			out.writeLong(r.expiry);
			out.writeByte(r.depositHashes.size());
			for (String h : r.depositHashes) text(out, h);
			text(out, r.stage.name());
			text(out, r.outHash);
		}
		return bytes.toByteArray();
	}

	private static void field(ByteArrayOutputStream buf, byte[] value) {
		byte[] length = {(byte) (value.length >>> 24),
				(byte) (value.length >>> 16), (byte) (value.length >>> 8),
				(byte) value.length};
		buf.write(length, 0, 4);
		buf.write(value, 0, value.length);
	}

	private static void word(ByteArrayOutputStream buf, String s) {
		field(buf, s.getBytes(StandardCharsets.UTF_8));
	}

	private static byte[] fingerprintOf(SwapPlan s, String toPool)
			throws Exception {
		ByteArrayOutputStream buf = new ByteArrayOutputStream();
		field(buf, "ZERION:SWAP:THOR:v1".getBytes(StandardCharsets.US_ASCII));
		buf.write(new byte[] {0, 0, 0, 2}, 0, 4);
		word(buf, "THORCHAIN");
		word(buf, s.fromWalletId);
		word(buf, s.toWalletId);
		EthAddress sender = s.sender;
		field(buf, sender == null ? new byte[0] : sender.bytes());
		word(buf, s.from.pool());
		word(buf, toPool);
		word(buf, s.amountNative.toString());
		word(buf, s.amount1e8.toString());
		word(buf, s.destination);
		field(buf, s.memo.getBytes(StandardCharsets.US_ASCII));
		word(buf, s.vault);
		EthAddress router = s.router;
		field(buf, router == null ? new byte[0] : router.bytes());
		word(buf, Long.toString(s.expiry));
		word(buf, s.limit.toString());
		word(buf, s.lowerExpectedOut.toString());
		word(buf, s.outboundFee.toString());
		word(buf, s.endpointA);
		word(buf, s.endpointB);
		ThorAffiliate.Fee fee = s.affiliate;
		word(buf, fee == null ? "" : fee.name);
		int bps = fee == null ? 0 : fee.bps;
		buf.write(new byte[] {(byte) (bps >>> 24), (byte) (bps >>> 16),
				(byte) (bps >>> 8), (byte) bps}, 0, 4);
		return MessageDigest.getInstance("SHA-256").digest(buf.toByteArray());
	}

	@Test
	public void etherToAnOutsideAddressIsReviewedSentAndJournaled()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		ThorSwapService.Review r = service.quote(etherTo("LTC.LTC",
				"  " + ltc + "\n"));
		assertSame(r, service.pendingReview());
		SwapPlan s = r.swap;
		assertTrue(s.outside());
		assertEquals("", s.toWalletId);
		assertEquals(ltc, s.destination);
		assertEquals("LTC.LTC", s.to.pool());
		assertNull(s.to.own);
		assertEquals("=:LTC.LTC:" + ltc + LIMIT + ":"
				+ ThorAffiliate.NAME + ":50", s.memo);
		assertEquals(new BigInteger("29800000000"), s.expectedOut());
		assertArrayEquals(s.fingerprint(), r.plan.swapFingerprint());
		assertArrayEquals(fingerprintOf(s, "LTC.LTC"), s.fingerprint());
		for (String url : net.urls) {
			if (!url.contains("/quote/swap?")) continue;
			assertTrue(url, url.contains("to_asset=LTC.LTC&"));
			assertTrue(url, url.contains("destination=" + ltc + "&"));
		}
		moveOn();
		ThorSwapService.Sent sent = service.confirm(r, CREDENTIAL.clone(), null);
		assertEquals(1, rig.broadcasts());
		assertEquals(1, authorizations);
		assertEquals(SwapJournal.Stage.SENT, sent.record.stage);
		assertTrue(sent.record.outside());
		List<SwapJournal.Record> records = service.records(rig.walletId());
		assertEquals(1, records.size());
		SwapJournal.Record read = records.get(0);
		assertTrue(read.outside());
		assertEquals("LTC.LTC", read.to.pool());
		assertEquals(ltc, read.destination);
		assertEquals(s.memo, read.memo);
		assertEquals(SwapJournal.FORMAT_ANY_ASSET,
				service.readJournal(rig.walletId()).toBytes()[0]);
		assertTrue(ThorSwapService.openSwapAssets(rig.store(), rig.walletId())
				.isEmpty());
		net.a.status = COMPLETED;
		net.b.status = COMPLETED;
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertEquals("ABCD", done.outHash);
		assertTrue(done.outside());
	}

	@Test
	public void everyChainCanBeReviewedFromEther() throws Exception {
		for (SwapChain chain : SwapChain.values()) {
			if (chain == SwapChain.ETH) continue;
			String pool = ThorFake.nativePool(chain);
			String address = sample(chain);
			if (chain.evm()) {
				try {
					service.quote(etherTo(pool, address));
					fail(pool);
				} catch (EthWalletException e) {
					assertEquals(EthWalletException.Reason.CONFIRM_NO_CHECKSUM,
							e.reason());
				}
				service.confirmCaseChecked(chain, address);
			}
			ThorSwapService.Review r = service.quote(etherTo(pool, address));
			assertEquals(pool, r.swap.to.pool());
			assertEquals(address, r.swap.destination);
			assertTrue(r.swap.outside());
			assertEquals("=:" + pool + ":" + address + LIMIT + ":"
					+ ThorAffiliate.NAME + ":50", r.swap.memo);
			ThorMemoParser.Parsed p = ThorMemoParser.parse(r.swap.memo);
			assertEquals(address, p.destination);
			assertEquals(pool, p.assetField);
		}
		ThorSwapService.Review own = service.quote(etherTo("BTC.BTC",
				ThorFake.BTC_OTHER));
		assertEquals(ThorAsset.BTC, own.swap.to.own);
		assertTrue(own.swap.outside());
		ThorSwapService.Review token = service.quote(etherTo(
				ThorAsset.USDT.pool(), EthSwapRig.DEST.toChecksumString()));
		assertEquals(EthSwapRig.DEST.toLowerHex(), token.swap.destination);
		assertTrue(token.swap.outside());
	}

	@Test
	public void anInAppPairKeepsItsMemoFingerprintAndJournalBytes()
			throws Exception {
		ThorSwapService.Review r = service.quote(new ThorSwapService.Request(
				rig.walletId(), ThorAsset.ETH, TENTH, TARGET, ThorAsset.USDT,
				100).withChecked(service.checkWallet(TARGET,
				ThorTestWallets.password())));
		SwapPlan s = r.swap;
		assertFalse(s.outside());
		assertEquals(TARGET, s.toWalletId);
		assertEquals("=:" + ThorAsset.USDT.pool() + ":"
				+ EthSwapRig.DEST.toLowerHex() + LIMIT + ":"
				+ ThorAffiliate.NAME + ":50", s.memo);
		assertArrayEquals(fingerprintOf(s, ThorAsset.USDT.pool()),
				s.fingerprint());
		ThorSwapService.Review general = service.quote(
				ThorSwapService.Request.own(rig.walletId(), ThorAsset.ETH, TENTH,
						TARGET, SwapAsset.of(ThorAsset.USDT), 100,
						service.checkWallet(TARGET, ThorTestWallets.password())));
		assertEquals(s.memo, general.swap.memo);
		assertArrayEquals(s.fingerprint(), general.swap.fingerprint());
		moveOn();
		service.confirm(general, CREDENTIAL.clone(), null);
		SwapJournal journal = service.readJournal(rig.walletId());
		byte[] stored = journal.toBytes();
		assertEquals(SwapJournal.FORMAT, stored[0]);
		assertArrayEquals(firstFormat(journal.records()), stored);
		assertEquals(EnumSet.of(WalletBalanceCache.Asset.USDT),
				ThorSwapService.openSwapAssets(rig.store(), TARGET));
	}

	@Test
	public void theFingerprintOfAFixedInAppPlanIsUnchanged() throws Exception {
		String dest = "0xfb6916095ca1df60bb79ce92ce3ea74c37c5d359";
		String memo = "=:" + ThorAsset.USDT.pool() + ":" + dest + LIMIT;
		EthAddress sender = EthAddress.parse(
				"0x5aaeb6053f3e94c9b9a09f33669435e7ef1beaed");
		EthAddress router = EthAddress.parse(EthAddressGuard.ROUTER_V4_1);
		SwapPlan legacy = new SwapPlan(ThorAffiliate.Route.THORCHAIN, "w-from",
				"w-to", sender, ThorAsset.ETH, ThorAsset.USDT, TENTH,
				BigInteger.valueOf(10_000_000L), dest, memo, ThorFake.VAULT,
				router, 1_765_800_900L, new BigInteger("29502000000"),
				new BigInteger("29800000000"), BigInteger.valueOf(50_000_000L),
				"a-id", "b-id", null, 1_765_800_000L);
		SwapPlan general = new SwapPlan(ThorAffiliate.Route.THORCHAIN, "w-from",
				"w-to", sender, ThorAsset.ETH, SwapAsset.of(ThorAsset.USDT),
				TENTH, BigInteger.valueOf(10_000_000L), dest, memo,
				ThorFake.VAULT, router, 1_765_800_900L,
				new BigInteger("29502000000"), new BigInteger("29800000000"),
				BigInteger.valueOf(50_000_000L), "a-id", "b-id", null,
				1_765_800_000L);
		String expected = "618c67d4fd5f8c1cc5d8f24867821eb0"
				+ "521f9c0be4c6f130ea36ce70556d0df9";
		assertEquals(expected, Hex.toHexString(legacy.fingerprint()));
		assertEquals(expected, Hex.toHexString(general.fingerprint()));
		assertArrayEquals(fingerprintOf(legacy, ThorAsset.USDT.pool()),
				legacy.fingerprint());
		SwapPlan outside = new SwapPlan(ThorAffiliate.Route.THORCHAIN, "w-from",
				"", sender, ThorAsset.ETH, SwapAsset.of(ThorAsset.USDT), TENTH,
				BigInteger.valueOf(10_000_000L), dest, memo, ThorFake.VAULT,
				router, 1_765_800_900L, new BigInteger("29502000000"),
				new BigInteger("29800000000"), BigInteger.valueOf(50_000_000L),
				"a-id", "b-id", null, 1_765_800_000L);
		assertTrue(outside.outside());
		assertFalse(expected.equals(Hex.toHexString(outside.fingerprint())));
		try {
			new SwapPlan(ThorAffiliate.Route.THORCHAIN, "w-from", "", sender,
					ThorAsset.ETH, ThorAsset.USDT, TENTH,
					BigInteger.valueOf(10_000_000L), dest, memo, ThorFake.VAULT,
					router, 1_765_800_900L, new BigInteger("29502000000"),
					new BigInteger("29800000000"),
					BigInteger.valueOf(50_000_000L), "a-id", "b-id", null,
					1_765_800_000L);
			fail("an in-app plan needs a wallet");
		} catch (IllegalArgumentException expectedRefusal) {
			assertEquals("swap plan", expectedRefusal.getMessage());
		}
	}

	@Test
	public void recordsWrittenBeforeStillReadAndKeepTheirBytes()
			throws Exception {
		SwapJournal.Record tokens = new SwapJournal.Record("a1", 5L, "w1", "w2",
				ThorAsset.ETH, ThorAsset.USDT, BigInteger.TEN, BigInteger.ONE,
				BigInteger.ONE, EthSwapRig.DEST.toLowerHex(), "=:memo",
				ThorFake.VAULT, 99L, Collections.singletonList("ab"),
				SwapJournal.Stage.SENT, "");
		SwapJournal.Record bitcoin = new SwapJournal.Record("b2", 6L, "btc",
				"w1", ThorAsset.BTC, ThorAsset.ETH, BigInteger.TEN,
				BigInteger.ONE, BigInteger.ONE, EthSwapRig.OWN.toLowerHex(),
				"=:other", ThorFake.BTC_VAULT, 77L, Arrays.asList(TXID, "cd"),
				SwapJournal.Stage.COMPLETED, "EF");
		byte[] old = firstFormat(Arrays.asList(tokens, bitcoin));
		SwapJournal read = SwapJournal.fromBytes(old);
		assertEquals(2, read.records().size());
		SwapJournal.Record a = read.find("a1");
		assertNotNull(a);
		assertEquals(ThorAsset.USDT, a.to.own);
		assertEquals(ThorAsset.USDT.pool(), a.to.pool());
		assertEquals("w2", a.toWalletId);
		assertFalse(a.outside());
		assertEquals(SwapJournal.Stage.SENT, a.stage);
		SwapJournal.Record b = read.find("b2");
		assertNotNull(b);
		assertEquals(ThorAsset.BTC, b.from);
		assertEquals(ThorAsset.ETH, b.to.own);
		assertEquals(Arrays.asList(TXID, "cd"), b.depositHashes);
		assertEquals("EF", b.outHash);
		assertArrayEquals(old, read.toBytes());
		String doge = sample(SwapChain.DOGE);
		SwapJournal.Record out = new SwapJournal.Record("c3", 7L, "w1", "",
				ThorAsset.ETH, asset("DOGE.DOGE"), BigInteger.TEN, BigInteger.ONE,
				BigInteger.ONE, doge, "=:DOGE.DOGE:" + doge + ":1/1/0",
				ThorFake.VAULT, 55L, Collections.singletonList("ab"),
				SwapJournal.Stage.OUTBOUND, "");
		byte[] wider = read.put(out).toBytes();
		assertEquals(SwapJournal.FORMAT_ANY_ASSET, wider[0]);
		SwapJournal again = SwapJournal.fromBytes(wider);
		assertEquals(3, again.records().size());
		assertEquals(ThorAsset.USDT, again.find("a1").to.own);
		assertEquals("w2", again.find("a1").toWalletId);
		SwapJournal.Record c = again.find("c3");
		assertNotNull(c);
		assertTrue(c.outside());
		assertNull(c.to.own);
		assertEquals("DOGE.DOGE", c.to.pool());
		assertEquals(doge, c.destination);
		assertArrayEquals(wider, again.toBytes());
		SwapJournal.Record ownOutside = new SwapJournal.Record("d4", 8L, "w1",
				"", ThorAsset.ETH, ThorAsset.BTC, BigInteger.TEN, BigInteger.ONE,
				BigInteger.ONE, ThorFake.BTC_OTHER, "=:b", ThorFake.VAULT, 55L,
				Collections.singletonList("ab"), SwapJournal.Stage.SENT, "");
		byte[] mixed = SwapJournal.empty().put(ownOutside).toBytes();
		assertEquals(SwapJournal.FORMAT_ANY_ASSET, mixed[0]);
		SwapJournal.Record d = SwapJournal.fromBytes(mixed).find("d4");
		assertNotNull(d);
		assertEquals(ThorAsset.BTC, d.to.own);
		assertTrue(d.outside());
		byte[] unknown = wider.clone();
		unknown[0] = 3;
		for (byte[] bad : new byte[][] {unknown,
				new String(wider, StandardCharsets.ISO_8859_1).replace(
						"DOGE.DOGE", "doge.doge").getBytes(
						StandardCharsets.ISO_8859_1),
				new String(old, StandardCharsets.ISO_8859_1).replace(
						"USDT", "USDX").getBytes(StandardCharsets.ISO_8859_1)}) {
			try {
				SwapJournal.fromBytes(bad);
				fail("unreadable bytes were accepted");
			} catch (IOException expected) {
				assertNotNull(expected.getMessage());
			}
		}
	}

	@Test
	public void aBadOutsideAddressIsRefusedBeforeAnyRequest() throws Exception {
		String doge = sample(SwapChain.DOGE);
		String ltc = sample(SwapChain.LTC);
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quote(etherTo("LTC.LTC", doge)));
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quote(etherTo("LTC.LTC", "")));
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quote(etherTo("LTC.LTC",
						ltc.substring(0, ltc.length() - 1))));
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quote(etherTo("BSC.BNB",
						EthAddressGuard.ROUTER_V4_1)));
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quote(etherTo("BSC.BNB",
						"0x0000000000000000000000000000000000000000")));
		reason(SwapException.Reason.DESTINATION_INVALID,
				() -> service.quoteBitcoin(bitcoinTo("LTC.LTC", doge)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> service.quote(etherTo("ETH.ETH",
						EthSwapRig.DEST.toLowerHex())));
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> service.quote(etherTo("MAYA.CACAO", ltc)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> service.quoteBitcoin(bitcoinTo("BTC.BTC",
						ThorFake.BTC_OTHER)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> service.quote(ThorSwapService.Request.own(rig.walletId(),
						ThorAsset.ETH, TENTH, TARGET, asset("LTC.LTC"), 100)));
		reason(SwapException.Reason.UNSUPPORTED_PAIR,
				() -> service.quoteBitcoin(new ThorSwapService.BitcoinRequest(
						BTC_WALLET, SAT, rig.walletId(), asset("LTC.LTC"), 100,
						null)));
		assertTrue(net.urls.isEmpty());
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
	}

	@Test
	public void aPoolOrChainThatChangedAfterTheReviewStopsTheConfirm()
			throws Exception {
		String ltc = sample(SwapChain.LTC);
		ThorSwapService.Review staged = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		net.b.poolStatus.put("LTC.LTC", "Staged");
		reason(SwapException.Reason.POOL_UNAVAILABLE,
				() -> service.confirm(staged, CREDENTIAL.clone(), null));
		net.b.poolStatus.clear();
		ThorSwapService.Review halted = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		net.a.stoppedChains.add("LTC");
		reason(SwapException.Reason.HALTED,
				() -> service.confirm(halted, CREDENTIAL.clone(), null));
		net.a.stoppedChains.clear();
		ThorSwapService.Review mimir = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		net.b.mimir.put("HALTLTCCHAIN", 1L);
		reason(SwapException.Reason.HALTED,
				() -> service.confirm(mimir, CREDENTIAL.clone(), null));
		net.b.mimir.put("HALTLTCCHAIN", 0L);
		ThorSwapService.Review gone = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		net.a.morePools.removeIf(p -> p[0].equals("LTC.LTC"));
		reason(SwapException.Reason.POOL_UNAVAILABLE,
				() -> service.confirm(gone, CREDENTIAL.clone(), null));
		net.a.morePools.add(new String[] {"LTC.LTC", "900000000000000",
				"100000000"});
		ThorSwapService.Review theirs = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		net.b.moreVaults.add(new String[] {ThorVaults.ACTIVE, "LTC", ltc});
		reason(SwapException.Reason.DESTINATION_NETWORK,
				() -> service.confirm(theirs, CREDENTIAL.clone(), null));
		net.b.moreVaults.clear();
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		assertTrue(service.records(rig.walletId()).isEmpty());
		ThorSwapService.Review fine = service.quote(etherTo("LTC.LTC", ltc));
		moveOn();
		service.confirm(fine, CREDENTIAL.clone(), null);
		assertEquals(1, rig.broadcasts());
	}

	@Test
	public void lockOrSignOutAfterTheReviewStopsTheConfirm() throws Exception {
		ThorSwapService.Review r = service.quote(etherTo("DOGE.DOGE",
				sample(SwapChain.DOGE)));
		ThorSwapService.BitcoinReview b = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", sample(SwapChain.DOGE)));
		moveOn();
		rig.lock();
		assertNull(service.pendingReview());
		assertNull(service.pendingBitcoinReview());
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.confirm(r, CREDENTIAL.clone(), null));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recheckBitcoin(b, 12));
		reason(SwapException.Reason.REVIEW_AGAIN,
				() -> service.recordBitcoinDeposit(b, TXID));
		assertEquals(0, rig.broadcasts());
		assertEquals(0, authorizations);
		try {
			service.destinations(rig.walletId());
			fail("a closed section listed assets");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SESSION_INVALIDATED,
					e.reason());
		}
	}

	@Test
	public void aTokenHiddenInTheWalletTheOutsideAddressBelongsToIsRefused()
			throws Exception {
		String ownAddress = EthSwapRig.OWN.toChecksumString();
		hidden.add(WalletBalanceCache.Asset.USDT);
		hiddenRefused(() -> service.quoteBitcoin(bitcoinTo(
				ThorAsset.USDT.pool(), ownAddress)));
		assertTrue(net.urls.isEmpty());
		ThorSwapService.BitcoinReview dai = service.quoteBitcoin(bitcoinTo(
				ThorAsset.DAI.pool(), ownAddress));
		assertTrue(dai.swap.outside());
		moveOn();
		hidden.add(WalletBalanceCache.Asset.DAI);
		hiddenRefused(() -> service.recheckBitcoin(dai, 12));
		assertNull(service.pendingBitcoinReview());
		hidden.clear();
		service.confirmCaseChecked(SwapChain.ETH, EthSwapRig.DEST.toLowerHex());
		ThorSwapService.BitcoinReview elsewhere = service.quoteBitcoin(bitcoinTo(
				ThorAsset.USDT.pool(), EthSwapRig.DEST.toLowerHex()));
		hidden.add(WalletBalanceCache.Asset.USDT);
		moveOn();
		service.recheckBitcoin(elsewhere, 12);
	}

	@Test
	public void bitcoinToAnOutsideAddressIsKeptInTheChosenEthereumWallet()
			throws Exception {
		String doge = sample(SwapChain.DOGE);
		ThorSwapService.BitcoinReview r = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		SwapPlan s = r.swap;
		assertTrue(s.outside());
		assertEquals("", s.toWalletId);
		assertEquals(rig.walletId(), r.journalWalletId);
		assertEquals(BTC_WALLET, s.fromWalletId);
		assertEquals("=:DOGE.DOGE:" + doge + LIMIT + ":" + ThorAffiliate.NAME
				+ ":50", s.memo);
		assertTrue(r.memoBytes().length <= ThorMemo.MAX_BITCOIN_BYTES);
		assertNotNull(s.affiliate);
		assertTrue(ThorAffiliate.byName(s.affiliate));
		assertTrue(r.checked.named);
		assertArrayEquals(fingerprintOf(s, "DOGE.DOGE"), s.fingerprint());
		moveOn();
		service.recheckBitcoin(r, 12);
		SwapJournal.Record record = service.recordBitcoinDeposit(r, TXID);
		assertTrue(record.outside());
		assertEquals(SwapJournal.Stage.PREPARED, record.stage);
		List<SwapJournal.Record> stored = service.records(rig.walletId());
		assertEquals(1, stored.size());
		assertEquals("DOGE.DOGE", stored.get(0).to.pool());
		assertEquals(doge, stored.get(0).destination);
		assertEquals(ThorAsset.BTC, stored.get(0).from);
		assertTrue(service.settleBitcoinDeposit(record, SwapJournal.Stage.SENT));
		assertEquals(SwapJournal.Stage.SENT,
				service.records(rig.walletId()).get(0).stage);
		assertEquals(1, service.markBitcoinDepositsReleased(rig.walletId(),
				Collections.singletonList(TXID)));
		assertEquals(SwapJournal.Stage.UNCLEAR,
				service.records(rig.walletId()).get(0).stage);
		assertEquals(1, service.markBitcoinDepositsConfirmed(rig.walletId(),
				Collections.singletonList(TXID)));
		net.a.status = COMPLETED;
		net.b.status = COMPLETED;
		SwapJournal.Record done = service.refreshStatus(rig.walletId()).get(0);
		assertEquals(SwapJournal.Stage.COMPLETED, done.stage);
		assertTrue(done.outside());
		SwapJournal.Record stray = new SwapJournal.Record("feed", 1L, BTC_WALLET,
				"", ThorAsset.BTC, asset("DOGE.DOGE"), BigInteger.TEN,
				BigInteger.ONE, BigInteger.ONE, doge, "=:m", ThorFake.BTC_VAULT,
				9L, Collections.singletonList(TXID), SwapJournal.Stage.PREPARED,
				"");
		assertFalse(service.settleBitcoinDeposit(stray, SwapJournal.Stage.SENT));
		assertEquals(1, service.records(rig.walletId()).size());
	}

	@Test
	public void aBitcoinSwapThatChangedAfterTheReviewIsRefused() throws Exception {
		String doge = sample(SwapChain.DOGE);
		ThorSwapService.BitcoinReview staged = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		net.a.poolStatus.put("DOGE.DOGE", "Staged");
		reason(SwapException.Reason.POOL_UNAVAILABLE,
				() -> service.recheckBitcoin(staged, 12));
		assertNull(service.pendingBitcoinReview());
		net.a.poolStatus.clear();
		ThorSwapService.BitcoinReview halted = service.quoteBitcoin(bitcoinTo(
				"DOGE.DOGE", doge));
		moveOn();
		net.b.stoppedChains.add("DOGE");
		reason(SwapException.Reason.HALTED,
				() -> service.recheckBitcoin(halted, 12));
		assertNull(service.pendingBitcoinReview());
		net.b.stoppedChains.clear();
		reason(SwapException.Reason.MEMO_TOO_LONG, () -> service.quoteBitcoin(
				bitcoinTo("LTC.LTC", SwapAddressKit.witness("ltc", 0,
						SwapAddressKit.bytes(32, 0x31)))));
		try {
			service.quoteBitcoin(new ThorSwapService.BitcoinRequest(BTC_WALLET,
					SAT, "no-such-wallet", asset("DOGE.DOGE"), 100, doge));
			fail("a swap with no wallet to keep its record was reviewed");
		} catch (EthWalletException e) {
			assertEquals(EthWalletException.Reason.SESSION_INVALIDATED,
					e.reason());
		}
		assertTrue(service.records(rig.walletId()).isEmpty());
	}

	@Test
	public void theOfferedListIsReadFromBothSourcesEachOnItsOwnCircuit()
			throws Exception {
		List<SwapAsset> list = service.destinations(rig.walletId());
		assertEquals(19, list.size());
		assertEquals(ThorAsset.BTC, list.get(0).own);
		Set<String> tagsA = new HashSet<>();
		Set<String> tagsB = new HashSet<>();
		for (int i = 0; i < net.urls.size(); i++) {
			String url = net.urls.get(i);
			assertFalse(url, url.contains("/quote/"));
			if (url.startsWith(ThorFake.A)) tagsA.add(net.tags.get(i));
			else tagsB.add(net.tags.get(i));
		}
		assertEquals(1, tagsA.size());
		assertEquals(1, tagsB.size());
		assertFalse(tagsA.equals(tagsB));
		assertNull(service.pendingReview());
		net.b.poolStatus.put("LTC.LTC", "Staged");
		assertEquals(18, service.destinations(rig.walletId()).size());
		new ThorEndpoints(false, ThorFake.A, ThorFake.B).save(rig.store());
		reason(SwapException.Reason.SWAPS_OFF,
				() -> service.destinations(rig.walletId()));
	}
}
