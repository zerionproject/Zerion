package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.net.TorSocksGate;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletRecord;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcKeys;
import com.professor.zerion.android.vault.wallet.btc.TorHttp;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthJournalStore;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthTorIsolation;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;
import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.bouncycastle.util.encoders.Hex;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.IOException;
import java.math.BigInteger;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public final class ThorSwapService {

	static final int PAID_OUT_SPAN = 1;
	public static final List<Integer> TOLERANCES = Collections.unmodifiableList(
			Arrays.asList(50, 100, 200, 300));
	public static final int DEFAULT_TOLERANCE = 100;
	public static final long FRESH_MS = 60_000L;
	public static final long MOVING_MS = 12_000L;
	public static final int NAME_LIMIT_MS = 15_000;
	private static final java.util.regex.Pattern BITCOIN_TXID =
			java.util.regex.Pattern.compile("^[0-9a-f]{64}$");

	public interface Wallets {
		boolean sectionOpen();

		EthAddress storedAddress(String walletId) throws Exception;

		EthAddress receiveAddress(String walletId) throws Exception;

		EthAddress checkedAddress(String walletId, @Nullable char[] password)
				throws Exception;

		@Nullable
		EthEndpoint sendEndpoint(String walletId) throws EthWalletException;

		byte[] code(String walletId, EthAddress address)
				throws EthWalletException;

		EthSendPlan prepareRouterDeposit(String walletId,
				EthWallet.RouterDeposit deposit) throws EthWalletException;

		EthSendGate.Authorization authorize(EthSendPlan plan,
				char[] credential, @Nullable char[] walletPassword)
				throws EthWalletException;

		EthWallet.SendResult send(EthSendGate.Authorization auth,
				EthSendPlan plan) throws EthWalletException;

		void dropAuthorization();

		default Set<WalletBalanceCache.Asset> hiddenTokens(String walletId)
				throws Exception {
			return Collections.emptySet();
		}

		default void addSectionClosedListener(Runnable listener) {
		}

		default void removeSectionClosedListener(Runnable listener) {
		}
	}

	public static final class CheckedWallet {

		public final String walletId;
		final long unlock;
		final long lockGeneration;
		@Nullable
		private volatile EthAddress address;

		private CheckedWallet(String walletId, EthAddress address, long unlock,
				long lockGeneration) {
			this.walletId = walletId;
			this.address = address;
			this.unlock = unlock;
			this.lockGeneration = lockGeneration;
		}

		@Nullable
		EthAddress address() {
			return address;
		}

		public boolean dropped() {
			return address == null;
		}

		void forget() {
			address = null;
		}
	}

	public static final class Request {

		public final String fromWalletId;
		public final ThorAsset from;
		public final BigInteger amountNative;
		public final String toWalletId;
		public final SwapAsset to;
		public final int toleranceBps;
		@Nullable
		public final String destination;
		public final boolean outside;
		@Nullable
		public final CheckedWallet checked;

		public Request(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, ThorAsset to,
				int toleranceBps) {
			this(fromWalletId, from, amountNative, toWalletId, to, toleranceBps,
					null);
		}

		public Request(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, ThorAsset to,
				int toleranceBps, @Nullable String destination) {
			this(fromWalletId, from, amountNative, toWalletId, SwapAsset.of(to),
					toleranceBps, destination, false, null);
		}

		private Request(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, SwapAsset to,
				int toleranceBps, @Nullable String destination,
				boolean outside, @Nullable CheckedWallet checked) {
			this.fromWalletId = fromWalletId;
			this.from = from;
			this.amountNative = amountNative;
			this.toWalletId = toWalletId;
			this.to = to;
			this.toleranceBps = toleranceBps;
			this.destination = destination;
			this.outside = outside;
			this.checked = checked;
		}

		public Request withDestination(String address) {
			return new Request(fromWalletId, from, amountNative, toWalletId, to,
					toleranceBps, address, outside, checked);
		}

		public Request withChecked(@Nullable CheckedWallet wallet) {
			return new Request(fromWalletId, from, amountNative, toWalletId, to,
					toleranceBps, destination, outside, wallet);
		}

		public static Request own(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, SwapAsset to,
				int toleranceBps) {
			return own(fromWalletId, from, amountNative, toWalletId, to,
					toleranceBps, null);
		}

		public static Request own(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, SwapAsset to,
				int toleranceBps, @Nullable CheckedWallet checked) {
			return new Request(fromWalletId, from, amountNative, toWalletId, to,
					toleranceBps, null, false, checked);
		}

		public static Request outside(String fromWalletId, ThorAsset from,
				BigInteger amountNative, SwapAsset to, int toleranceBps,
				String address) {
			return new Request(fromWalletId, from, amountNative, "", to,
					toleranceBps, address, true, null);
		}
	}

	public static final class BitcoinRequest {

		public final String fromWalletId;
		public final long amountSat;
		public final String toWalletId;
		public final SwapAsset to;
		public final int toleranceBps;
		@Nullable
		public final String outsideAddress;
		@Nullable
		public final CheckedWallet checked;

		public BitcoinRequest(String fromWalletId, long amountSat,
				String toWalletId, ThorAsset to, int toleranceBps) {
			this(fromWalletId, amountSat, toWalletId, SwapAsset.of(to),
					toleranceBps, null);
		}

		public BitcoinRequest(String fromWalletId, long amountSat,
				String ethWalletId, SwapAsset to, int toleranceBps,
				@Nullable String outsideAddress) {
			this(fromWalletId, amountSat, ethWalletId, to, toleranceBps,
					outsideAddress, null);
		}

		public BitcoinRequest(String fromWalletId, long amountSat,
				String ethWalletId, SwapAsset to, int toleranceBps,
				@Nullable String outsideAddress,
				@Nullable CheckedWallet checked) {
			this.fromWalletId = fromWalletId;
			this.amountSat = amountSat;
			this.toWalletId = ethWalletId;
			this.to = to;
			this.toleranceBps = toleranceBps;
			this.outsideAddress = outsideAddress;
			this.checked = checked;
		}

		public BitcoinRequest withChecked(@Nullable CheckedWallet wallet) {
			return new BitcoinRequest(fromWalletId, amountSat, toWalletId, to,
					toleranceBps, outsideAddress, wallet);
		}
	}

	public static final class BitcoinReview {

		public final SwapPlan swap;
		public final ThorCrossCheck.Checked checked;
		public final String journalWalletId;
		final long checkedAtMs;
		final long lockGeneration;
		@Nullable
		final CheckedWallet own;

		BitcoinReview(SwapPlan swap, ThorCrossCheck.Checked checked,
				String journalWalletId, long checkedAtMs, long lockGeneration,
				@Nullable CheckedWallet own) {
			this.swap = swap;
			this.checked = checked;
			this.journalWalletId = journalWalletId;
			this.checkedAtMs = checkedAtMs;
			this.lockGeneration = lockGeneration;
			this.own = own;
		}

		public long requiredFeeRate() {
			return checked.bitcoinFeeRate;
		}

		public byte[] memoBytes() {
			return swap.memo.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		}

		public BigInteger liquidityFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeLiquidity);
		}

		public BigInteger outboundFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeOutbound);
		}

		public BigInteger affiliateFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeAffiliate);
		}

		public int totalBps() {
			return Math.max(checked.quoteA.totalBps, checked.quoteB.totalBps);
		}

		public long totalSwapSeconds() {
			return checked.quoteA.totalSwapSeconds;
		}

		public long closesAtSec() {
			return swap.expiry - ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS;
		}

		public long freshUntilElapsedMs() {
			return checkedAtMs + FRESH_MS;
		}
	}

	public static final class Review {

		public final SwapPlan swap;
		public final EthSendPlan plan;
		public final ThorCrossCheck.Checked checked;
		final long checkedAtMs;
		final long lockGeneration;
		@Nullable
		final CheckedWallet own;

		Review(SwapPlan swap, EthSendPlan plan, ThorCrossCheck.Checked checked,
				long checkedAtMs, long lockGeneration,
				@Nullable CheckedWallet own) {
			this.swap = swap;
			this.plan = plan;
			this.checked = checked;
			this.checkedAtMs = checkedAtMs;
			this.lockGeneration = lockGeneration;
			this.own = own;
		}

		public BigInteger liquidityFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeLiquidity);
		}

		public BigInteger outboundFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeOutbound);
		}

		public BigInteger affiliateFee() {
			return swap.to.fromThorFloor(checked.quoteA.feeAffiliate);
		}

		public int totalBps() {
			return Math.max(checked.quoteA.totalBps, checked.quoteB.totalBps);
		}

		public long totalSwapSeconds() {
			return checked.quoteA.totalSwapSeconds;
		}

		public long closesAtSec() {
			return swap.expiry - ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS;
		}

		public long freshUntilElapsedMs() {
			return checkedAtMs + FRESH_MS;
		}
	}

	public static final class PreviewRequest {

		public final String walletId;
		public final ThorAsset from;
		public final BigInteger amountNative;
		public final SwapAsset to;

		public PreviewRequest(String walletId, ThorAsset from,
				BigInteger amountNative, SwapAsset to) {
			this.walletId = walletId;
			this.from = from;
			this.amountNative = amountNative;
			this.to = to;
		}
	}

	public static final class Preview {

		public final ThorAsset from;
		public final SwapAsset to;
		public final BigInteger amountNative;
		public final BigInteger amount1e8;
		public final BigInteger expectedOut1e8;
		public final BigInteger feeTotal1e8;
		public final long totalSwapSeconds;
		public final BigInteger recommendedMin1e8;
		public final boolean tooSmall;

		public Preview(ThorAsset from, SwapAsset to, BigInteger amountNative,
				BigInteger amount1e8, BigInteger expectedOut1e8,
				BigInteger feeTotal1e8, long totalSwapSeconds,
				BigInteger recommendedMin1e8) {
			this(from, to, amountNative, amount1e8, expectedOut1e8,
					feeTotal1e8, totalSwapSeconds, recommendedMin1e8, false);
		}

		private Preview(ThorAsset from, SwapAsset to, BigInteger amountNative,
				BigInteger amount1e8, BigInteger expectedOut1e8,
				BigInteger feeTotal1e8, long totalSwapSeconds,
				BigInteger recommendedMin1e8, boolean tooSmall) {
			this.from = from;
			this.to = to;
			this.amountNative = amountNative;
			this.amount1e8 = amount1e8;
			this.expectedOut1e8 = expectedOut1e8;
			this.feeTotal1e8 = feeTotal1e8;
			this.totalSwapSeconds = totalSwapSeconds;
			this.recommendedMin1e8 = recommendedMin1e8;
			this.tooSmall = tooSmall;
		}

		public static Preview tooSmall(ThorAsset from, SwapAsset to,
				BigInteger amountNative, BigInteger amount1e8,
				BigInteger minimum1e8) {
			return new Preview(from, to, amountNative, amount1e8,
					BigInteger.ZERO, BigInteger.ZERO, 0L,
					minimum1e8.compareTo(amount1e8) > 0 ? minimum1e8
							: BigInteger.ZERO, true);
		}

		public BigInteger expectedOut() {
			return to.fromThorFloor(expectedOut1e8);
		}

		public boolean belowMinimum() {
			return tooSmall || amount1e8.compareTo(recommendedMin1e8) < 0;
		}

		public boolean minimumKnown() {
			return recommendedMin1e8.signum() > 0;
		}
	}

	public static final class Sent {

		public final SwapJournal.Record record;
		public final EthWallet.SendResult result;

		Sent(SwapJournal.Record record, EthWallet.SendResult result) {
			this.record = record;
			this.result = result;
		}
	}

	private final Wallets wallets;
	private final XmrStore store;
	private final EthJournalStore journals;
	private final VaultGate vault;
	private final ThorClient.Reader reader;
	private final LongSupplier wallMs;
	private final LongSupplier monoMs;
	private final ThorClient.Sleeper sleeper;
	@Nullable
	private final byte[] routerCodeHash;
	private final boolean pinnedRouterHash;
	private final AtomicReference<Review> pending = new AtomicReference<>();
	private final AtomicReference<BitcoinReview> pendingBitcoin =
			new AtomicReference<>();
	private final AtomicReference<String> plainConfirmed =
			new AtomicReference<>();
	private final AtomicLong unlocks = new AtomicLong();
	private final Set<CheckedWallet> issued =
			Collections.newSetFromMap(new IdentityHashMap<>());
	private final Runnable lockListener = this::onLocked;

	@Inject
	public ThorSwapService(EthWalletManager manager, WalletStore store,
			VaultManager vault, TorSocksGate gate) {
		this(managerWallets(manager), store, vault, torReader(gate),
				System::currentTimeMillis,
				android.os.SystemClock::elapsedRealtime, Thread::sleep, null,
				true);
	}

	static ThorClient.Reader torReader(TorSocksGate gate) {
		return torReader(gate, NAME_LIMIT_MS);
	}

	static ThorClient.Reader torReader(TorSocksGate gate, int briefLimitMs) {
		return new ThorClient.Reader() {
			@Nullable
			@Override
			public ThorClient.Answer read(String url, String tag) {
				return answer(TorHttp.getAnswer(url, gate.port(), tag));
			}

			@Nullable
			@Override
			public ThorClient.Answer readBriefly(String url, String tag) {
				return answer(TorHttp.getAnswerWithin(url, gate.port(), tag,
						briefLimitMs));
			}
		};
	}

	@Nullable
	private static ThorClient.Answer answer(@Nullable TorHttp.Answer a) {
		return a == null ? null : new ThorClient.Answer(a.status, a.body);
	}

	ThorSwapService(Wallets wallets, XmrStore store, VaultGate vault,
			ThorClient.Reader reader, LongSupplier wallMs,
			LongSupplier monoMs, ThorClient.Sleeper sleeper,
			@Nullable byte[] routerCodeHash, boolean pinnedRouterHash) {
		this.wallets = wallets;
		this.store = store;
		this.journals = new EthJournalStore(store);
		this.vault = vault;
		this.reader = reader;
		this.wallMs = wallMs;
		this.monoMs = monoMs;
		this.sleeper = sleeper;
		this.routerCodeHash = routerCodeHash == null ? null
				: routerCodeHash.clone();
		this.pinnedRouterHash = pinnedRouterHash;
		vault.addLockListener(lockListener);
		wallets.addSectionClosedListener(lockListener);
	}

	static Wallets managerWallets(EthWalletManager m) {
		return new Wallets() {
			@Override
			public boolean sectionOpen() {
				return m.sectionUnlocked();
			}

			@Override
			public EthAddress storedAddress(String walletId) throws Exception {
				return m.storedAddress(walletId);
			}

			@Override
			public EthAddress receiveAddress(String walletId) throws Exception {
				return m.receiveAddress(walletId);
			}

			@Override
			public EthAddress checkedAddress(String walletId,
					@Nullable char[] password) throws Exception {
				return m.checkedAddress(walletId, password);
			}

			@Nullable
			@Override
			public EthEndpoint sendEndpoint(String walletId)
					throws EthWalletException {
				return m.sendEndpoint(walletId);
			}

			@Override
			public byte[] code(String walletId, EthAddress address)
					throws EthWalletException {
				return m.code(walletId, address);
			}

			@Override
			public EthSendPlan prepareRouterDeposit(String walletId,
					EthWallet.RouterDeposit deposit) throws EthWalletException {
				return m.prepareRouterDeposit(walletId, deposit);
			}

			@Override
			public EthSendGate.Authorization authorize(EthSendPlan plan,
					char[] credential, @Nullable char[] walletPassword)
					throws EthWalletException {
				return m.authorize(plan, credential, walletPassword);
			}

			@Override
			public EthWallet.SendResult send(EthSendGate.Authorization auth,
					EthSendPlan plan) throws EthWalletException {
				return m.send(auth, plan);
			}

			@Override
			public void dropAuthorization() {
				m.dropAuthorization();
			}

			@Override
			public Set<WalletBalanceCache.Asset> hiddenTokens(String walletId)
					throws Exception {
				return m.hiddenTokens(walletId);
			}

			@Override
			public void addSectionClosedListener(Runnable listener) {
				m.addSectionClosedListener(listener);
			}

			@Override
			public void removeSectionClosedListener(Runnable listener) {
				m.removeSectionClosedListener(listener);
			}
		};
	}

	public static Set<WalletBalanceCache.Asset> openSwapAssets(XmrStore store,
			String walletId) {
		Set<WalletBalanceCache.Asset> out =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		EthJournalStore swaps = new EthJournalStore(store);
		try {
			EthAddress held = new EthSettings(store).address(walletId);
			String own = held == null ? null : held.toLowerHex();
			for (WalletRecord w : store.listWallets()) {
				byte[] raw = swaps.readSwaps(w.id);
				if (raw == null) continue;
				SwapJournal journal;
				try {
					journal = SwapJournal.fromBytes(raw);
				} finally {
					Arrays.fill(raw, (byte) 0);
				}
				for (SwapJournal.Record r : journal.records()) {
					if (!r.stage.open) continue;
					if (r.fromWalletId.equals(walletId) && r.from.ethAsset != null) {
						out.add(r.from.ethAsset);
					}
					ThorAsset to = r.to.own;
					if (to == null || to.ethAsset == null) continue;
					if (r.toWalletId.equals(walletId) || (r.outside()
							&& (own == null || r.destination.equals(own)))) {
						out.add(to.ethAsset);
					}
				}
			}
		} catch (Exception e) {
			out.addAll(EnumSet.allOf(WalletBalanceCache.Asset.class));
		}
		out.remove(WalletBalanceCache.Asset.ETH);
		return out;
	}

	private void requireShown(String walletId, ThorAsset asset)
			throws Exception {
		WalletBalanceCache.Asset a = asset.ethAsset;
		if (a != null && wallets.hiddenTokens(walletId).contains(a)) {
			throw new EthWalletException(
					EthWalletException.Reason.TOKEN_UNAVAILABLE);
		}
	}

	private void requireShown(SwapPlan swap) throws Exception {
		if (swap.from.onEthereum()) requireShown(swap.fromWalletId, swap.from);
		ThorAsset to = swap.to.own;
		if (to == null || !to.onEthereum()) return;
		if (swap.outside()) requireShownAt(swap.destination, to);
		else requireShown(swap.toWalletId, to);
	}

	private void requireShownAt(String lowerHex, ThorAsset asset)
			throws Exception {
		if (asset.ethAsset == null || !asset.isToken()) return;
		for (WalletRecord w : store.listWallets()) {
			if (w.coin != WalletCoin.ETH) continue;
			EthAddress held;
			try {
				held = wallets.storedAddress(w.id);
			} catch (EthWalletException e) {
				if (e.reason() != EthWalletException.Reason.ADDRESS_MISMATCH) {
					throw e;
				}
				continue;
			}
			if (held.toLowerHex().equals(lowerHex)) requireShown(w.id, asset);
		}
	}

	public List<SwapAsset> destinations(String walletId) throws Exception {
		requireSection();
		long generation = vault.getLockGeneration();
		ThorEndpoints cfg = usableSettings();
		ThorAffiliate.Route route = ThorAffiliate.Route.THORCHAIN;
		if (!route.enabled) throw fail(SwapException.Reason.ROUTE_DISABLED);
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorClient.Snapshot a = client(ea, EthTorIsolation.THOR_A, walletId,
				route).state(null, true);
		ThorClient.Snapshot b = client(eb, EthTorIsolation.THOR_B, walletId,
				route).state(null, true);
		List<SwapAsset> out = ThorCrossCheck.offered(a, b);
		if (vault.getLockGeneration() != generation || !wallets.sectionOpen()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
		return out;
	}

	public Preview preview(PreviewRequest r) throws Exception {
		requireSection();
		long generation = vault.getLockGeneration();
		ThorEndpoints cfg = usableSettings();
		ThorAffiliate.Route route = ThorAffiliate.Route.THORCHAIN;
		if (!route.enabled) throw fail(SwapException.Reason.ROUTE_DISABLED);
		if (r.to.own == r.from || r.to.chainInfo() == null
				|| !r.to.supported() || r.walletId.isEmpty()) {
			throw fail(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		BigInteger amount;
		BigInteger amount1e8;
		try {
			amount = r.from.roundDown(r.amountNative);
			amount1e8 = r.from.to1e8(amount);
		} catch (IllegalArgumentException e) {
			throw fail(SwapException.Reason.INVALID_AMOUNT);
		}
		if (amount1e8.signum() <= 0) throw fail(SwapException.Reason.INVALID_AMOUNT);
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(route, r.from,
				!r.from.onEthereum());
		ThorClient ca = client(ea, EthTorIsolation.THOR_A, r.walletId, route);
		ThorClient cb = client(eb, EthTorIsolation.THOR_B, r.walletId, route);
		ThorPreview a;
		ThorPreview b;
		try {
			a = ca.preview(r.from, r.to, amount1e8, fee);
			b = cb.preview(r.from, r.to, amount1e8, fee);
		} catch (SwapException refused) {
			if (refused.reason() != SwapException.Reason.REFUSED
					|| !ThorAffiliate.byName(fee)) {
				throw refused;
			}
			a = ca.preview(r.from, r.to, amount1e8, null);
			b = cb.preview(r.from, r.to, amount1e8, null);
		}
		ThorPreview both = ThorPreview.agreed(a, b);
		if (vault.getLockGeneration() != generation || !wallets.sectionOpen()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
		if (both.tooSmall) {
			return Preview.tooSmall(r.from, r.to, amount, amount1e8,
					both.recommendedMin);
		}
		return new Preview(r.from, r.to, amount, amount1e8, both.expectedOut,
				both.feeTotal, both.totalSwapSeconds, both.recommendedMin);
	}

	private void onLocked() {
		unlocks.incrementAndGet();
		forgetChecked();
		pending.set(null);
		pendingBitcoin.set(null);
		plainConfirmed.set(null);
	}

	public void close() {
		vault.removeLockListener(lockListener);
		wallets.removeSectionClosedListener(lockListener);
		unlocks.incrementAndGet();
		forgetChecked();
		pending.set(null);
		pendingBitcoin.set(null);
		plainConfirmed.set(null);
	}

	private void forgetChecked() {
		synchronized (issued) {
			for (CheckedWallet c : issued) c.forget();
			issued.clear();
		}
	}

	public CheckedWallet checkWallet(String walletId, @Nullable char[] password)
			throws Exception {
		try {
			long unlock = unlocks.get();
			long generation = vault.getLockGeneration();
			requireSection();
			EthAddress address = wallets.checkedAddress(walletId, password);
			return issue(walletId, address, unlock, generation);
		} finally {
			if (password != null) Arrays.fill(password, '\0');
		}
	}

	private CheckedWallet issue(String walletId, EthAddress address,
			long unlock, long generation) throws EthWalletException {
		CheckedWallet c = new CheckedWallet(walletId, address, unlock,
				generation);
		synchronized (issued) {
			if (unlocks.get() != unlock
					|| vault.getLockGeneration() != generation
					|| !wallets.sectionOpen()) {
				c.forget();
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}
			issued.add(c);
		}
		return c;
	}

	public void dropChecked(@Nullable CheckedWallet c) {
		if (c == null) return;
		synchronized (issued) {
			issued.remove(c);
		}
		c.forget();
	}

	private EthAddress requireChecked(@Nullable CheckedWallet c,
			String walletId) throws Exception {
		EthAddress address = c == null ? null : c.address();
		if (c == null || address == null || !c.walletId.equals(walletId)
				|| c.unlock != unlocks.get()
				|| c.lockGeneration != vault.getLockGeneration()
				|| !wallets.sectionOpen()) {
			throw new EthWalletException(EthWalletException.Reason.OPEN_AGAIN);
		}
		if (!address.equals(wallets.storedAddress(walletId))) {
			throw new EthWalletException(
					EthWalletException.Reason.ADDRESS_MISMATCH);
		}
		return address;
	}

	private CheckedWallet checkedCopy(@Nullable CheckedWallet c,
			String walletId) throws Exception {
		EthAddress address = requireChecked(c, walletId);
		return new CheckedWallet(walletId, address, c.unlock, c.lockGeneration);
	}

	private CheckedWallet ownDestination(Request r, long unlock,
			long generation) throws Exception {
		if (r.checked != null) return checkedCopy(r.checked, r.toWalletId);
		if (!r.toWalletId.equals(r.fromWalletId)) {
			throw new EthWalletException(EthWalletException.Reason.OPEN_AGAIN);
		}
		CheckedWallet self = new CheckedWallet(r.toWalletId,
				wallets.receiveAddress(r.toWalletId), unlock, generation);
		requireChecked(self, r.toWalletId);
		return self;
	}

	private void requireOwnStill(@Nullable CheckedWallet own, String walletId)
			throws Exception {
		if (own != null) requireChecked(own, walletId);
	}

	public static boolean needsCaseCheck(SwapChain chain, String entered) {
		return chain.evm() && EthAddress.form(entered.trim())
				== EthAddress.Form.NO_CHECKSUM;
	}

	private static String caseKey(SwapChain chain, String entered) {
		return chain.id() + ":" + entered.trim().toLowerCase(Locale.ROOT);
	}

	public void confirmCaseChecked(SwapChain chain, String entered) {
		plainConfirmed.set(needsCaseCheck(chain, entered)
				? caseKey(chain, entered) : null);
	}

	private static void requireCaseChecked(SwapChain chain, String entered,
			@Nullable String confirmed) throws EthWalletException {
		if (!needsCaseCheck(chain, entered)) return;
		if (!caseKey(chain, entered).equals(confirmed)) {
			throw new EthWalletException(
					EthWalletException.Reason.CONFIRM_NO_CHECKSUM);
		}
	}

	private static ThorName[] names(ThorClient a, ThorClient b) {
		ThorName first = a.nameOrNull(ThorAffiliate.NAME);
		ThorName second = first == null ? null
				: b.nameOrNull(ThorAffiliate.NAME);
		return new ThorName[] {first, second};
	}

	private void requireNoCode(SwapPlan swap) throws Exception {
		if (!swap.outside() || swap.to.chainInfo() != SwapChain.ETH) return;
		if (wallets.code(swap.fromWalletId,
				EthAddress.parse(swap.destination)).length != 0) {
			throw fail(SwapException.Reason.DESTINATION_CONTRACT);
		}
	}

	private static ThorQuote[] quotes(ThorClient a, ThorClient b,
			ThorClient.QuoteRequest q) throws SwapException {
		ThorQuote[] out = new ThorQuote[2];
		int refused = 0;
		ThorClient[] clients = {a, b};
		for (int i = 0; i < clients.length; i++) {
			try {
				out[i] = clients[i].quote(q);
			} catch (SwapException e) {
				if (e.reason() != SwapException.Reason.REFUSED) throw e;
				refused++;
			}
		}
		if (refused == clients.length) throw fail(SwapException.Reason.REFUSED);
		if (refused != 0) throw fail(SwapException.Reason.PRICES_DISAGREE);
		return out;
	}

	@Nullable
	BitcoinReview pendingBitcoinReview() {
		return pendingBitcoin.get();
	}

	public void discardBitcoin() {
		pendingBitcoin.set(null);
	}

	@Nullable
	Review pendingReview() {
		return pending.get();
	}

	public void discard() {
		pending.set(null);
	}

	public ThorEndpoints settings() throws EthWalletException {
		requireSection();
		return ThorEndpoints.load(store);
	}

	public void saveSettings(ThorEndpoints next) throws Exception {
		requireSection();
		next.save(store);
		pending.set(null);
		pendingBitcoin.set(null);
	}

	public Review quote(Request r) throws Exception {
		String confirmed = plainConfirmed.getAndSet(null);
		long unlock = unlocks.get();
		requireSection();
		pending.set(null);
		long generation = vault.getLockGeneration();
		ThorEndpoints cfg = usableSettings();
		ThorAffiliate.Route route = ThorAffiliate.Route.THORCHAIN;
		if (!route.enabled) throw fail(SwapException.Reason.ROUTE_DISABLED);
		ThorAsset own = r.to.own;
		SwapChain chain = r.to.chainInfo();
		boolean toBitcoin = own == ThorAsset.BTC;
		if (own == r.from || !r.from.onEthereum() || chain == null
				|| !r.to.supported() || (!r.outside && own == null)) {
			throw fail(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		if (!TOLERANCES.contains(r.toleranceBps)) {
			throw fail(SwapException.Reason.INVALID_TOLERANCE);
		}
		BigInteger amount;
		BigInteger amount1e8;
		try {
			amount = r.from.roundDown(r.amountNative);
			amount1e8 = r.from.to1e8(amount);
		} catch (IllegalArgumentException e) {
			throw fail(SwapException.Reason.INVALID_AMOUNT);
		}
		if (amount1e8.signum() <= 0) throw fail(SwapException.Reason.INVALID_AMOUNT);
		requireShown(r.fromWalletId, r.from);
		EthAddress sender = wallets.storedAddress(r.fromWalletId);
		SwapAddress.Checked target;
		String entered = r.destination;
		CheckedWallet ownWallet = null;
		if (r.outside) {
			target = outsideTarget(chain, entered);
			if (own != null && own.onEthereum()) {
				requireShownAt(target.memo, own);
			}
		} else if (own == null || r.toWalletId.isEmpty()) {
			throw fail(SwapException.Reason.MALFORMED);
		} else if (toBitcoin) {
			target = ThorMemo.ownTarget(own, bitcoinDestination(r.destination));
		} else {
			requireShown(r.toWalletId, own);
			ownWallet = ownDestination(r, unlock, generation);
			target = ThorMemo.ownTarget(own,
					requireChecked(ownWallet, r.toWalletId).toLowerHex());
		}
		String destination = target.memo;
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		requireDistinctSend(r.fromWalletId, ea, eb);
		if (r.outside && entered != null) {
			requireCaseChecked(chain, entered, confirmed);
			if (chain == SwapChain.ETH && wallets.code(r.fromWalletId,
					EthAddress.parse(target.memo)).length != 0) {
				throw fail(SwapException.Reason.DESTINATION_CONTRACT);
			}
		}
		ThorClient ca = client(ea, EthTorIsolation.THOR_A, r.fromWalletId,
				route);
		ThorClient cb = client(eb, EthTorIsolation.THOR_B, r.fromWalletId,
				route);
		ThorName[] names = names(ca, cb);
		ThorClient.Snapshot a = ca.state(null, true).withName(names[0]);
		long readAt = monoMs.getAsLong();
		ThorClient.Snapshot b = cb.state(null, true).withName(names[1]);
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(route, r.from,
				ThorCrossCheck.named(a, b));
		ThorClient.QuoteRequest q = new ThorClient.QuoteRequest(r.from, r.to,
				amount1e8, target, r.toleranceBps, fee);
		ThorCrossCheck.ready(q, a, b);
		ThorQuote[] quoted = quotes(ca, cb, q);
		a = a.withQuote(quoted[0]);
		b = b.withQuote(quoted[1]);
		ThorCrossCheck.Checked c = ThorCrossCheck.check(q, a, b, wallSec());
		EthAddress router = c.router;
		EthAddress vaultAddress = EthAddress.tryParse(c.vault);
		if (router == null || vaultAddress == null) {
			throw fail(SwapException.Reason.VAULT_UNCONFIRMED);
		}
		ThorRouter.checkVaultCode(wallets.code(r.fromWalletId, vaultAddress));
		ThorRouter.checkCode(router, wallets.code(r.fromWalletId, router),
				pinnedRouterHash ? ThorRouter.pinnedCodeHash(router)
						: routerCodeHash);
		SwapPlan swap;
		try {
			swap = new SwapPlan(route, r.fromWalletId,
				r.outside ? "" : r.toWalletId,
				sender, r.from, r.to, amount, amount1e8, destination,
				c.memo.text, c.vault, router, c.expiry, c.memo.limit,
				c.lowerOut, c.outboundFee, ea.id(), eb.id(), fee, wallSec());
		} catch (IllegalArgumentException e) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		EthSendPlan plan = wallets.prepareRouterDeposit(r.fromWalletId,
				new EthWallet.RouterDeposit(r.from.token(), amount, router,
						vaultAddress, c.memo.text, BigInteger.valueOf(c.expiry),
						swap.fingerprint()));
		ThorRouter.checkPlan(plan, swap);
		if (vault.getLockGeneration() != generation || unlocks.get() != unlock
				|| !wallets.sectionOpen()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
		requireOwnStill(ownWallet, r.toWalletId);
		Review review = new Review(swap, plan, c, readAt, generation,
				ownWallet);
		pending.set(review);
		return review;
	}

	public Sent confirm(Review review, char[] credential,
			@Nullable char[] walletPassword) throws Exception {
		try {
			requireLive(review);
			requireShownOrDrop(review);
			long now = monoMs.getAsLong();
			if (now - review.checkedAtMs > FRESH_MS) {
				pending.compareAndSet(review, null);
				throw fail(SwapException.Reason.PRICE_OUT_OF_DATE);
			}
			if (review.swap.expiry - wallSec()
					< ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS) {
				pending.compareAndSet(review, null);
				throw fail(SwapException.Reason.EXPIRED);
			}
			long wait = review.checkedAtMs + MOVING_MS - now;
			if (wait > 0) sleeper.sleep(wait);
			ThorEndpoints cfg = usableSettings();
			EthEndpoint ea = endpoint(cfg.endpointA());
			EthEndpoint eb = endpoint(cfg.endpointB());
			if (!ea.id().equals(review.swap.endpointA)
					|| !eb.id().equals(review.swap.endpointB)) {
				pending.compareAndSet(review, null);
				throw fail(SwapException.Reason.REVIEW_AGAIN);
			}
			requireDistinctSend(review.swap.fromWalletId, ea, eb);
			ThorClient ca = client(ea, EthTorIsolation.THOR_A,
					review.swap.fromWalletId, review.swap.route);
			ThorClient cb = client(eb, EthTorIsolation.THOR_B,
					review.swap.fromWalletId, review.swap.route);
			ThorName[] names = names(ca, cb);
			ThorClient.Snapshot a = ca.state(null, true).withName(names[0]);
			ThorClient.Snapshot b = cb.state(null, true).withName(names[1]);
			try {
				ThorCrossCheck.recheck(review.checked, a, b, wallSec());
			} catch (SwapException e) {
				if (e.reason() == SwapException.Reason.REVIEW_AGAIN) {
					pending.compareAndSet(review, null);
				}
				throw e;
			}
			try {
				requireNoCode(review.swap);
			} catch (SwapException e) {
				pending.compareAndSet(review, null);
				throw e;
			}
			requireLive(review);
			requireShownOrDrop(review);
			requireOwnOrDrop(review);
			String walletId = review.swap.fromWalletId;
			if (!readJournal(walletId).canAdd()) {
				throw fail(SwapException.Reason.JOURNAL_FULL);
			}
			EthSendGate.Authorization auth = wallets.authorize(review.plan,
					credential, walletPassword);
			SwapJournal.Record record = newRecord(review.swap,
					hex(auth.txHashes()));
			try {
				update(walletId, j -> {
					if (j.find(record.id) == null && !j.canAdd()) {
						throw fail(SwapException.Reason.JOURNAL_FULL);
					}
					return j.put(record);
				});
			} catch (SwapException e) {
				wallets.dropAuthorization();
				throw e;
			}
			pending.compareAndSet(review, null);
			EthWallet.SendResult result;
			try {
				result = wallets.send(auth, review.plan);
			} catch (EthWalletException e) {
				settle(walletId, record.with(SwapJournal.Stage.NOT_SENT,
						record.depositHashes, ""));
				throw e;
			}
			List<String> hashes = hex(result.txHashes());
			SwapJournal.Record after = record.with(stageFor(result),
					hashes.isEmpty() ? record.depositHashes : hashes, "");
			settle(walletId, after);
			return new Sent(after, result);
		} finally {
			Arrays.fill(credential, '\0');
			if (walletPassword != null) Arrays.fill(walletPassword, '\0');
		}
	}

	public BitcoinReview quoteBitcoin(BitcoinRequest r) throws Exception {
		String confirmed = plainConfirmed.getAndSet(null);
		long unlock = unlocks.get();
		requireSection();
		pendingBitcoin.set(null);
		long generation = vault.getLockGeneration();
		ThorEndpoints cfg = usableSettings();
		ThorAffiliate.Route route = ThorAffiliate.Route.THORCHAIN;
		if (!route.enabled) throw fail(SwapException.Reason.ROUTE_DISABLED);
		ThorAsset own = r.to.own;
		SwapChain chain = r.to.chainInfo();
		String outsideAddress = r.outsideAddress;
		if (own == ThorAsset.BTC || r.fromWalletId.isEmpty() || chain == null
				|| !r.to.supported() || (outsideAddress == null
				&& (own == null || !own.onEthereum()))) {
			throw fail(SwapException.Reason.UNSUPPORTED_PAIR);
		}
		if (!TOLERANCES.contains(r.toleranceBps)) {
			throw fail(SwapException.Reason.INVALID_TOLERANCE);
		}
		if (r.amountSat <= 0) throw fail(SwapException.Reason.INVALID_AMOUNT);
		wallets.storedAddress(r.toWalletId);
		SwapAddress.Checked target;
		CheckedWallet ownWallet = null;
		if (outsideAddress != null) {
			target = outsideTarget(chain, outsideAddress);
			if (own != null && own.onEthereum()) {
				requireShownAt(target.memo, own);
			}
			requireCaseChecked(chain, outsideAddress, confirmed);
		} else if (own == null) {
			throw fail(SwapException.Reason.MALFORMED);
		} else {
			requireShown(r.toWalletId, own);
			ownWallet = checkedCopy(r.checked, r.toWalletId);
			target = ThorMemo.ownTarget(own,
					requireChecked(ownWallet, r.toWalletId).toLowerHex());
		}
		BigInteger amount = BigInteger.valueOf(r.amountSat);
		String destination = target.memo;
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorClient ca = client(ea, EthTorIsolation.THOR_A, r.fromWalletId,
				route);
		ThorClient cb = client(eb, EthTorIsolation.THOR_B, r.fromWalletId,
				route);
		ThorName[] names = names(ca, cb);
		ThorClient.Snapshot a = ca.state(null, true).withName(names[0]);
		long readAt = monoMs.getAsLong();
		ThorClient.Snapshot b = cb.state(null, true).withName(names[1]);
		ThorPools listed = a.pools;
		if (listed == null) throw fail(SwapException.Reason.MALFORMED);
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(route, ThorAsset.BTC,
				ThorCrossCheck.named(a, b));
		if (fee != null && !ThorMemo.carries(ThorAsset.BTC, r.to, target, fee,
				listed.names())) {
			fee = null;
		}
		ThorClient.QuoteRequest q = new ThorClient.QuoteRequest(ThorAsset.BTC,
				r.to, amount, target, r.toleranceBps, fee);
		ThorCrossCheck.ready(q, a, b);
		ThorQuote[] quoted = quotes(ca, cb, q);
		a = a.withQuote(quoted[0]);
		b = b.withQuote(quoted[1]);
		ThorCrossCheck.Checked c = ThorCrossCheck.check(q, a, b, wallSec());
		if (c.router != null || c.bitcoinFeeRate <= 0
				|| c.memo.text.length() > ThorMemo.MAX_BITCOIN_BYTES) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		SwapPlan swap;
		try {
			swap = new SwapPlan(route, r.fromWalletId,
					outsideAddress != null ? "" : r.toWalletId, null,
					ThorAsset.BTC, r.to, amount, amount, destination,
					c.memo.text, c.vault, null, c.expiry, c.memo.limit,
					c.lowerOut, c.outboundFee, ea.id(), eb.id(), fee, wallSec());
		} catch (IllegalArgumentException e) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		if (vault.getLockGeneration() != generation || unlocks.get() != unlock
				|| !wallets.sectionOpen()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
		requireOwnStill(ownWallet, r.toWalletId);
		BitcoinReview review = new BitcoinReview(swap, c, r.toWalletId, readAt,
				generation, ownWallet);
		pendingBitcoin.set(review);
		return review;
	}

	private void requireShownOrDrop(Review review) throws Exception {
		try {
			requireShown(review.swap);
		} catch (EthWalletException e) {
			pending.compareAndSet(review, null);
			throw e;
		}
	}

	private void requireShownOrDrop(BitcoinReview review) throws Exception {
		try {
			requireShown(review.swap);
		} catch (EthWalletException e) {
			pendingBitcoin.compareAndSet(review, null);
			throw e;
		}
	}

	private void requireOwnOrDrop(Review review) throws Exception {
		try {
			requireOwnStill(review.own, review.swap.toWalletId);
		} catch (Exception e) {
			pending.compareAndSet(review, null);
			throw e;
		}
	}

	private void requireOwnOrDrop(BitcoinReview review) throws Exception {
		try {
			requireOwnStill(review.own, review.swap.toWalletId);
		} catch (Exception e) {
			pendingBitcoin.compareAndSet(review, null);
			throw e;
		}
	}

	public void recheckBitcoin(BitcoinReview review, double payingRate)
			throws Exception {
		requireLiveBitcoin(review);
		requireShownOrDrop(review);
		long now = monoMs.getAsLong();
		if (now - review.checkedAtMs > FRESH_MS) {
			pendingBitcoin.compareAndSet(review, null);
			throw fail(SwapException.Reason.PRICE_OUT_OF_DATE);
		}
		if (review.swap.expiry - wallSec()
				< ThorCrossCheck.CLOSE_BEFORE_EXPIRY_SECONDS) {
			pendingBitcoin.compareAndSet(review, null);
			throw fail(SwapException.Reason.EXPIRED);
		}
		long wait = review.checkedAtMs + MOVING_MS - now;
		if (wait > 0) sleeper.sleep(wait);
		ThorEndpoints cfg = usableSettings();
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		if (!ea.id().equals(review.swap.endpointA)
				|| !eb.id().equals(review.swap.endpointB)) {
			pendingBitcoin.compareAndSet(review, null);
			throw fail(SwapException.Reason.REVIEW_AGAIN);
		}
		ThorClient ca = client(ea, EthTorIsolation.THOR_A,
				review.swap.fromWalletId, review.swap.route);
		ThorClient cb = client(eb, EthTorIsolation.THOR_B,
				review.swap.fromWalletId, review.swap.route);
		ThorName[] names = names(ca, cb);
		ThorClient.Snapshot a = ca.state(null, true).withName(names[0]);
		ThorClient.Snapshot b = cb.state(null, true).withName(names[1]);
		try {
			ThorCrossCheck.recheckBitcoin(review.checked, a, b, wallSec(),
					payingRate);
		} catch (SwapException e) {
			pendingBitcoin.compareAndSet(review, null);
			throw e;
		}
		requireLiveBitcoin(review);
		requireShownOrDrop(review);
		requireOwnOrDrop(review);
	}

	public SwapJournal.Record recordBitcoinDeposit(BitcoinReview review,
			String txid) throws Exception {
		requireLiveBitcoin(review);
		requireShownOrDrop(review);
		requireOwnOrDrop(review);
		if (!BITCOIN_TXID.matcher(txid).matches()) {
			throw fail(SwapException.Reason.MALFORMED);
		}
		String walletId = review.journalWalletId;
		wallets.storedAddress(walletId);
		SwapJournal.Record record = newRecord(review.swap,
				Collections.singletonList(txid));
		update(walletId, j -> {
			if (j.find(record.id) == null && !j.canAdd()) {
				throw fail(SwapException.Reason.JOURNAL_FULL);
			}
			return j.put(record);
		});
		pendingBitcoin.compareAndSet(review, null);
		return record;
	}

	public boolean settleBitcoinDeposit(SwapJournal.Record record,
			SwapJournal.Stage stage) {
		try {
			SwapJournal.Record after = record.with(stage, record.depositHashes,
					"");
			String walletId = journalWallet(record);
			if (walletId == null) return false;
			update(walletId, j -> {
				SwapJournal.Record cur = j.find(record.id);
				if (cur != null && cur.stage != SwapJournal.Stage.PREPARED) {
					return j;
				}
				return j.put(after);
			});
			return true;
		} catch (Throwable notStored) {
			return false;
		}
	}

	private static final java.util.Set<SwapJournal.Stage> GONE_FROM =
			java.util.EnumSet.of(SwapJournal.Stage.PREPARED,
					SwapJournal.Stage.SENT, SwapJournal.Stage.UNCLEAR,
					SwapJournal.Stage.CHECKING);
	private static final java.util.Set<SwapJournal.Stage> RELEASED_FROM =
			java.util.EnumSet.of(SwapJournal.Stage.PREPARED,
					SwapJournal.Stage.SENT);
	private static final java.util.Set<SwapJournal.Stage> CONFIRMED_FROM =
			java.util.EnumSet.of(SwapJournal.Stage.PREPARED,
					SwapJournal.Stage.NOT_SENT, SwapJournal.Stage.UNCLEAR);

	public int markBitcoinDepositsGone(String walletId,
			java.util.Collection<String> txids) throws Exception {
		return moveBitcoinDeposits(walletId, txids, GONE_FROM,
				SwapJournal.Stage.NOT_SENT);
	}

	public int markBitcoinDepositsReleased(String walletId,
			java.util.Collection<String> txids) throws Exception {
		return moveBitcoinDeposits(walletId, txids, RELEASED_FROM,
				SwapJournal.Stage.UNCLEAR);
	}

	public int markBitcoinDepositsConfirmed(String walletId,
			java.util.Collection<String> txids) throws Exception {
		return moveBitcoinDeposits(walletId, txids, CONFIRMED_FROM,
				SwapJournal.Stage.SENT);
	}

	private int moveBitcoinDeposits(String walletId,
			java.util.Collection<String> txids,
			java.util.Set<SwapJournal.Stage> from, SwapJournal.Stage to)
			throws Exception {
		requireSection();
		wallets.storedAddress(walletId);
		java.util.Set<String> wanted = new java.util.HashSet<>();
		for (String t : txids) wanted.add(t.toLowerCase(Locale.ROOT));
		if (wanted.isEmpty()
				|| matching(readJournal(walletId), wanted, from).isEmpty()) {
			return 0;
		}
		int[] changed = {0};
		update(walletId, j -> {
			SwapJournal next = j;
			for (SwapJournal.Record r : matching(j, wanted, from)) {
				next = next.put(r.with(to, r.depositHashes, r.outHash));
				changed[0]++;
			}
			return next;
		});
		return changed[0];
	}

	private static List<SwapJournal.Record> matching(SwapJournal j,
			java.util.Set<String> wanted, java.util.Set<SwapJournal.Stage> from) {
		List<SwapJournal.Record> out = new ArrayList<>();
		for (SwapJournal.Record r : j.records()) {
			if (r.from != ThorAsset.BTC || !from.contains(r.stage)) continue;
			for (String h : r.depositHashes) {
				if (wanted.contains(h.toLowerCase(Locale.ROOT))) {
					out.add(r);
					break;
				}
			}
		}
		return out;
	}

	@Nullable
	private String journalWallet(SwapJournal.Record record) throws Exception {
		if (!record.outside()) return record.toWalletId;
		for (WalletRecord w : store.listWallets()) {
			if (w.coin != WalletCoin.ETH) continue;
			try {
				if (readJournal(w.id).find(record.id) != null) return w.id;
			} catch (SwapException unreadable) {
				continue;
			}
		}
		return null;
	}

	static SwapAddress.Checked outsideTarget(SwapChain chain,
			@Nullable String address) throws SwapException {
		if (address == null) throw fail(SwapException.Reason.DESTINATION_INVALID);
		return SwapAddress.check(chain, address);
	}

	static String bitcoinDestination(@Nullable String address)
			throws SwapException {
		if (address == null || !BtcKeys.isValidAddress(address)) {
			throw fail(SwapException.Reason.DESTINATION_INVALID);
		}
		return ThorMemo.destinationField(ThorAsset.BTC, address);
	}

	private void requireLiveBitcoin(BitcoinReview review) throws Exception {
		if (pendingBitcoin.get() != review
				|| vault.getLockGeneration() != review.lockGeneration
				|| !wallets.sectionOpen()) {
			pendingBitcoin.compareAndSet(review, null);
			throw fail(SwapException.Reason.REVIEW_AGAIN);
		}
	}

	static SwapJournal.Stage stageFor(EthWallet.SendResult result) {
		List<EthJournal.State> states = result.states;
		if (states.isEmpty()) return SwapJournal.Stage.NOT_SENT;
		EthJournal.State last = states.get(states.size() - 1);
		if (last == EthJournal.State.SENT) return SwapJournal.Stage.SENT;
		if (last == EthJournal.State.NOT_SENT) return SwapJournal.Stage.NOT_SENT;
		return SwapJournal.Stage.UNCLEAR;
	}

	public List<SwapJournal.Record> records(String walletId) throws Exception {
		requireSection();
		wallets.storedAddress(walletId);
		List<SwapJournal.Record> out =
				new ArrayList<>(readJournal(walletId).records());
		Collections.reverse(out);
		return Collections.unmodifiableList(out);
	}

	public interface DepositJournal {
		boolean knows(String txid) throws Exception;
	}

	private static boolean neverSent(SwapJournal.Record r, List<String> hashes,
			@Nullable EthJournal eth, @Nullable String bitcoinWalletId,
			@Nullable DepositJournal bitcoin) {
		if (hashes.isEmpty()) return false;
		try {
			if (r.from == ThorAsset.BTC) {
				if (bitcoin == null
						|| !r.fromWalletId.equals(bitcoinWalletId)) {
					return false;
				}
				for (String h : hashes) {
					if (bitcoin.knows(h)) return false;
				}
			} else if (eth == null) {
				return false;
			}
			if (eth != null) {
				for (String h : hashes) {
					if (eth.find(Hex.decode(h)) != null) return false;
				}
			}
			return true;
		} catch (Exception unknown) {
			return false;
		}
	}

	public List<SwapJournal.Record> refreshStatus(String walletId)
			throws Exception {
		return refreshStatus(walletId, null, null);
	}

	private List<SwapJournal.Record> refreshStatus(String walletId,
			@Nullable String bitcoinWalletId, @Nullable DepositJournal bitcoin)
			throws Exception {
		requireSection();
		wallets.storedAddress(walletId);
		ThorEndpoints cfg = usableSettings();
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorClient ca = statusClient(ea, walletId);
		ThorClient cb = statusClient(eb, walletId);
		SwapJournal snapshot = readJournal(walletId);
		EthJournalStore.Status status = journals.read(walletId);
		EthJournal eth = status.usable() ? status.journal : null;
		List<SwapJournal.Record> changed = new ArrayList<>();
		List<SwapJournal.Record> bases = new ArrayList<>();
		for (SwapJournal.Record r : snapshot.records()) {
			if (!r.stage.open || r.depositHash() == null) continue;
			List<String> hashes = followed(r, eth);
			SwapJournal.Stage next = localOutcome(r, eth);
			String out = r.outHash;
			BigInteger paid = null;
			if (next == null) {
				ThorStatus[] found;
				try {
					found = lookUp(ca, cb, hashes);
				} catch (SwapException e) {
					continue;
				}
				next = stageFor(r, found[0], found[1]);
				if (r.stage == SwapJournal.Stage.PREPARED
						&& next == SwapJournal.Stage.PREPARED
						&& found[0].stage == ThorStatus.Stage.NOT_SEEN
						&& found[1].stage == ThorStatus.Stage.NOT_SEEN
						&& wallSec() > r.expiry
						&& neverSent(r, hashes, eth, bitcoinWalletId,
								bitcoin)) {
					next = SwapJournal.Stage.NOT_SENT;
				}
				String id = payoutId(r, next, found[0]);
				if (id != null) out = id;
				if (next == SwapJournal.Stage.COMPLETED
						|| next == SwapJournal.Stage.REFUNDED) {
					paid = paidOut(r, found[0], found[1]);
				}
			}
			if (next != r.stage || !out.equals(r.outHash)
					|| !hashes.equals(r.depositHashes)) {
				bases.add(r);
				changed.add(r.with(next, hashes, out, paid));
			}
		}
		requireSection();
		if (!changed.isEmpty()) {
			update(walletId, j -> {
				SwapJournal next = j;
				for (int i = 0; i < changed.size(); i++) {
					SwapJournal.Record base = bases.get(i);
					SwapJournal.Record cur = next.find(base.id);
					if (cur == null || cur.stage != base.stage
							|| !cur.depositHashes.equals(base.depositHashes)
							|| !cur.outHash.equals(base.outHash)) {
						continue;
					}
					next = next.put(changed.get(i));
				}
				return next;
			});
		}
		return records(walletId);
	}

	public List<SwapJournal.Record> bitcoinRecords(String bitcoinWalletId)
			throws Exception {
		requireSection();
		List<SwapJournal.Record> out = new ArrayList<>();
		for (String holder : ethereumWallets()) {
			SwapJournal journal;
			try {
				journal = readJournal(holder);
			} catch (SwapException unreadable) {
				continue;
			}
			for (SwapJournal.Record r : journal.records()) {
				if (fromBitcoin(r, bitcoinWalletId)) out.add(r);
			}
		}
		Collections.sort(out, (x, y) -> Long.compare(y.createdAt, x.createdAt));
		requireSection();
		return Collections.unmodifiableList(out);
	}

	public List<SwapJournal.Record> refreshBitcoinStatus(
			String bitcoinWalletId) throws Exception {
		return refreshBitcoinStatus(bitcoinWalletId, null);
	}

	public List<SwapJournal.Record> refreshBitcoinStatus(
			String bitcoinWalletId, @Nullable DepositJournal bitcoin)
			throws Exception {
		requireSection();
		for (String holder : ethereumWallets()) {
			SwapJournal journal;
			try {
				journal = readJournal(holder);
			} catch (SwapException unreadable) {
				continue;
			}
			boolean open = false;
			for (SwapJournal.Record r : journal.records()) {
				open |= r.stage.open && fromBitcoin(r, bitcoinWalletId);
			}
			if (!open) continue;
			usableSettings();
			try {
				refreshStatus(holder, bitcoinWalletId, bitcoin);
			} catch (Exception skipped) {
				continue;
			}
		}
		return bitcoinRecords(bitcoinWalletId);
	}

	private static boolean fromBitcoin(SwapJournal.Record r,
			String bitcoinWalletId) {
		return r.from == ThorAsset.BTC
				&& r.fromWalletId.equals(bitcoinWalletId);
	}

	private List<String> ethereumWallets() throws Exception {
		List<String> out = new ArrayList<>();
		for (WalletRecord w : store.listWallets()) {
			if (w.coin == WalletCoin.ETH) out.add(w.id);
		}
		return out;
	}

	private static ThorStatus[] lookUp(ThorClient ca, ThorClient cb,
			List<String> hashes) throws SwapException {
		ThorStatus sa = null;
		ThorStatus sb = null;
		for (int i = hashes.size() - 1; i >= 0; i--) {
			String id = hashes.get(i).toUpperCase(Locale.ROOT);
			sa = ca.status(id);
			sb = cb.status(id);
			if (sa.stage != ThorStatus.Stage.NOT_SEEN
					|| sb.stage != ThorStatus.Stage.NOT_SEEN) {
				break;
			}
		}
		if (sa == null || sb == null) throw fail(SwapException.Reason.MALFORMED);
		return new ThorStatus[] {sa, sb};
	}

	static List<String> followed(SwapJournal.Record r, @Nullable EthJournal eth) {
		List<String> out = new ArrayList<>(r.depositHashes);
		EthJournal.Record dep = depositRecord(r, eth);
		if (dep == null || eth == null) return out;
		for (EthJournal.Record o : eth.withNonce(dep.nonce)) {
			if (o.kind != EthJournal.Kind.ROUTER_DEPOSIT) continue;
			String h = Hex.toHexString(o.txHash);
			if (out.contains(h)) continue;
			if (out.size() >= SwapJournal.MAX_HASHES) break;
			out.add(h);
		}
		return out;
	}

	@Nullable
	static SwapJournal.Stage localOutcome(SwapJournal.Record r,
			@Nullable EthJournal eth) {
		EthJournal.Record dep = depositRecord(r, eth);
		if (dep == null || eth == null) return null;
		for (EthJournal.Record o : eth.withNonce(dep.nonce)) {
			boolean mined = o.state == EthJournal.State.INCLUDED
					|| o.state == EthJournal.State.CONFIRMED
					|| o.state == EthJournal.State.FINAL;
			if ((o.kind == EthJournal.Kind.CANCEL && mined)
					|| (o.kind == EthJournal.Kind.ROUTER_DEPOSIT
					&& o.state == EthJournal.State.FAILED_ONCHAIN)) {
				return SwapJournal.Stage.NOT_SENT;
			}
		}
		return null;
	}

	@Nullable
	private static EthJournal.Record depositRecord(SwapJournal.Record r,
			@Nullable EthJournal eth) {
		if (eth == null) return null;
		for (String h : r.depositHashes) {
			EthJournal.Record found;
			try {
				found = eth.find(Hex.decode(h));
			} catch (RuntimeException e) {
				continue;
			}
			if (found != null && found.kind == EthJournal.Kind.ROUTER_DEPOSIT) {
				return found;
			}
		}
		return null;
	}

	static List<Integer> payouts(SwapJournal.Record r, ThorStatus s) {
		List<Integer> found = new ArrayList<>();
		SwapChain chain = r.to.chainInfo();
		if (chain == null || (s.stage != ThorStatus.Stage.COMPLETED
				&& s.stage != ThorStatus.Stage.REFUNDED)) {
			return found;
		}
		SwapAddress.Checked wanted;
		try {
			wanted = SwapAddress.check(chain, r.destination);
		} catch (SwapException unread) {
			return found;
		}
		for (int i = 0; i < s.outs.size(); i++) {
			ThorStatus.Out o = s.outs.get(i);
			String name = o.asset;
			String to = o.address;
			if (name == null || to == null || o.refund) continue;
			SwapAsset asset = SwapAsset.parse(name);
			if (asset != null && asset.equals(r.to) && wanted.sameAs(to)) {
				found.add(i);
			}
		}
		return found;
	}

	@Nullable
	static String payoutId(SwapJournal.Record r, SwapJournal.Stage next,
			ThorStatus agreed) {
		String id;
		if (next == SwapJournal.Stage.REFUNDED) {
			id = agreed.refundHash();
		} else if (next == SwapJournal.Stage.COMPLETED) {
			List<Integer> at = payouts(r, agreed);
			id = at.size() == 1 ? agreed.outs.get(at.get(0)).shownId() : null;
		} else {
			return null;
		}
		return id == null ? "" : id;
	}

	@Nullable
	static BigInteger paidOut(SwapJournal.Record r, ThorStatus a,
			ThorStatus b) {
		List<Integer> at = payouts(r, a);
		if (!a.sameAs(b) || at.size() != 1 || !at.equals(payouts(r, b))) {
			return null;
		}
		BigInteger given = a.outs.get(at.get(0)).amount;
		if (given == null || !given.equals(b.outs.get(at.get(0)).amount)) {
			return null;
		}
		BigInteger paid;
		try {
			paid = r.to.fromThorFloor(given);
		} catch (IllegalArgumentException unread) {
			return null;
		}
		boolean part = a.stage == ThorStatus.Stage.REFUNDED;
		if (paid.signum() <= 0 || r.expectedOut.signum() <= 0
				|| paid.compareTo(r.expectedOut.shiftLeft(PAID_OUT_SPAN)) > 0
				|| (!part && paid.shiftLeft(PAID_OUT_SPAN)
				.compareTo(r.expectedOut) < 0)) {
			return null;
		}
		return paid;
	}

	static SwapJournal.Stage stageFor(SwapJournal.Record r, ThorStatus a,
			ThorStatus b) {
		if (!a.sameAs(b)) return SwapJournal.Stage.CHECKING;
		switch (a.stage) {
			case OBSERVED:
				return SwapJournal.Stage.OBSERVED;
			case SWAPPING:
				return SwapJournal.Stage.SWAPPING;
			case OUTBOUND:
				return SwapJournal.Stage.OUTBOUND;
			case COMPLETED:
				List<Integer> at = payouts(r, a);
				if (!at.equals(payouts(r, b))) {
					return SwapJournal.Stage.CHECKING;
				}
				return at.isEmpty() ? SwapJournal.Stage.OUTBOUND
						: SwapJournal.Stage.COMPLETED;
			case REFUNDED:
				return SwapJournal.Stage.REFUNDED;
			default:
				return r.stage == SwapJournal.Stage.CHECKING
						? SwapJournal.Stage.UNCLEAR : r.stage;
		}
	}

	private void settle(String walletId, SwapJournal.Record record) {
		try {
			update(walletId, j -> {
				SwapJournal.Record cur = j.find(record.id);
				if (cur != null && cur.stage != SwapJournal.Stage.PREPARED) {
					return j;
				}
				return j.put(record);
			});
		} catch (SwapException ignored) {
		}
	}

	private interface Change {
		SwapJournal apply(SwapJournal journal) throws SwapException;
	}

	private void update(String walletId, Change change) throws SwapException {
		synchronized (journals.swapLock(walletId)) {
			writeJournal(walletId, change.apply(readJournal(walletId)));
		}
	}

	private static List<String> hex(List<byte[]> hashes) {
		List<String> out = new ArrayList<>();
		for (byte[] h : hashes) {
			if (out.size() >= SwapJournal.MAX_HASHES) break;
			out.add(Hex.toHexString(h));
		}
		return out;
	}

	private SwapJournal.Record newRecord(SwapPlan s, List<String> hashes) {
		byte[] id = new byte[12];
		new SecureRandom().nextBytes(id);
		return new SwapJournal.Record(Hex.toHexString(id), wallMs.getAsLong(),
				s.fromWalletId, s.toWalletId, s.from, s.to, s.amountNative,
				s.expectedOut(), s.minimumOut(), s.destination, s.memo, s.vault,
				s.expiry, hashes, SwapJournal.Stage.PREPARED, "");
	}

	SwapJournal readJournal(String walletId) throws SwapException {
		byte[] raw;
		try {
			raw = journals.readSwaps(walletId);
		} catch (EthWalletException e) {
			throw fail(SwapException.Reason.STORAGE_FAILED);
		}
		if (raw == null) return SwapJournal.empty();
		try {
			return SwapJournal.fromBytes(raw);
		} catch (IOException e) {
			throw fail(SwapException.Reason.STORAGE_FAILED);
		} finally {
			Arrays.fill(raw, (byte) 0);
		}
	}

	void writeJournal(String walletId, SwapJournal journal)
			throws SwapException {
		byte[] value = journal.toBytes();
		try {
			journals.writeSwapsDurably(walletId, value);
		} catch (EthWalletException e) {
			throw fail(SwapException.Reason.STORAGE_FAILED);
		} finally {
			Arrays.fill(value, (byte) 0);
		}
	}

	private void requireLive(Review review) throws Exception {
		if (pending.get() != review
				|| vault.getLockGeneration() != review.lockGeneration
				|| !wallets.sectionOpen()) {
			pending.compareAndSet(review, null);
			throw fail(SwapException.Reason.REVIEW_AGAIN);
		}
	}

	private void requireSection() throws EthWalletException {
		if (!wallets.sectionOpen()) {
			plainConfirmed.set(null);
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
	}

	private ThorEndpoints usableSettings() throws SwapException {
		ThorEndpoints cfg = ThorEndpoints.load(store);
		if (!cfg.enabled || cfg.blocked) throw fail(SwapException.Reason.SWAPS_OFF);
		if (!cfg.independent()) throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		return cfg;
	}

	private void requireDistinctSend(String walletId, EthEndpoint a,
			EthEndpoint b) throws EthWalletException {
		EthEndpoint send = wallets.sendEndpoint(walletId);
		if (send == null || send.sameOperator(a) || send.sameOperator(b)) {
			throw new EthWalletException(
					EthWalletException.Reason.SEND_OPERATOR_NOT_DISTINCT);
		}
	}

	private static EthEndpoint endpoint(@Nullable EthEndpoint e)
			throws SwapException {
		if (e == null) throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		return e;
	}

	private ThorClient client(EthEndpoint e, String purpose, String walletId,
			ThorAffiliate.Route route) {
		return new ThorClient(e, reader, EthTorIsolation.tag(walletId, purpose,
				e.id()), route, sleeper);
	}

	private ThorClient statusClient(EthEndpoint e, String walletId) {
		return new ThorClient(e, reader, EthTorIsolation.tag(walletId,
				EthTorIsolation.THOR_STATUS, e.id()),
				ThorAffiliate.Route.THORCHAIN, sleeper);
	}

	private long wallSec() {
		return wallMs.getAsLong() / 1000L;
	}

	private static SwapException fail(SwapException.Reason r) {
		return new SwapException(r);
	}
}
