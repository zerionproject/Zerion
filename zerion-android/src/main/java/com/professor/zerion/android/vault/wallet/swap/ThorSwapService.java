package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.VaultManager;
import com.professor.zerion.android.vault.net.TorSocksGate;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthJournalStore;
import com.professor.zerion.android.vault.wallet.eth.EthNetworkSource;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

@Singleton
@NotNullByDefault
public final class ThorSwapService {

	public static final List<Integer> TOLERANCES = Collections.unmodifiableList(
			Arrays.asList(50, 100, 200, 300));
	public static final int DEFAULT_TOLERANCE = 100;
	public static final long FRESH_MS = 60_000L;
	public static final long MOVING_MS = 12_000L;

	public interface Wallets {
		boolean sectionOpen();

		EthAddress storedAddress(String walletId) throws Exception;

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
	}

	public static final class Request {

		public final String fromWalletId;
		public final ThorAsset from;
		public final BigInteger amountNative;
		public final String toWalletId;
		public final ThorAsset to;
		public final int toleranceBps;

		public Request(String fromWalletId, ThorAsset from,
				BigInteger amountNative, String toWalletId, ThorAsset to,
				int toleranceBps) {
			this.fromWalletId = fromWalletId;
			this.from = from;
			this.amountNative = amountNative;
			this.toWalletId = toWalletId;
			this.to = to;
			this.toleranceBps = toleranceBps;
		}
	}

	public static final class Review {

		public final SwapPlan swap;
		public final EthSendPlan plan;
		public final ThorCrossCheck.Checked checked;
		final long checkedAtMs;
		final long lockGeneration;

		Review(SwapPlan swap, EthSendPlan plan, ThorCrossCheck.Checked checked,
				long checkedAtMs, long lockGeneration) {
			this.swap = swap;
			this.plan = plan;
			this.checked = checked;
			this.checkedAtMs = checkedAtMs;
			this.lockGeneration = lockGeneration;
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
	private final EthNetworkSource.HttpGet get;
	private final LongSupplier wallMs;
	private final LongSupplier monoMs;
	private final ThorClient.Sleeper sleeper;
	@Nullable
	private final byte[] routerCodeHash;
	private final boolean pinnedRouterHash;
	private final AtomicReference<Review> pending = new AtomicReference<>();
	private final Runnable lockListener = this::onLocked;

	@Inject
	public ThorSwapService(EthWalletManager manager, WalletStore store,
			VaultManager vault, TorSocksGate gate) {
		this(managerWallets(manager), store, vault,
				EthNetworkSource.torGet(gate::port), System::currentTimeMillis,
				android.os.SystemClock::elapsedRealtime, Thread::sleep, null,
				true);
	}

	ThorSwapService(Wallets wallets, XmrStore store, VaultGate vault,
			EthNetworkSource.HttpGet get, LongSupplier wallMs,
			LongSupplier monoMs, ThorClient.Sleeper sleeper,
			@Nullable byte[] routerCodeHash, boolean pinnedRouterHash) {
		this.wallets = wallets;
		this.store = store;
		this.journals = new EthJournalStore(store);
		this.vault = vault;
		this.get = get;
		this.wallMs = wallMs;
		this.monoMs = monoMs;
		this.sleeper = sleeper;
		this.routerCodeHash = routerCodeHash == null ? null
				: routerCodeHash.clone();
		this.pinnedRouterHash = pinnedRouterHash;
		vault.addLockListener(lockListener);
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
		};
	}

	private void onLocked() {
		pending.set(null);
	}

	public void close() {
		vault.removeLockListener(lockListener);
		pending.set(null);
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
	}

	public Review quote(Request r) throws Exception {
		requireSection();
		pending.set(null);
		long generation = vault.getLockGeneration();
		ThorEndpoints cfg = usableSettings();
		ThorAffiliate.Route route = ThorAffiliate.Route.THORCHAIN;
		if (!route.enabled) throw fail(SwapException.Reason.ROUTE_DISABLED);
		if (r.from == r.to || !r.from.onEthereum() || !r.to.onEthereum()) {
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
		EthAddress sender = wallets.storedAddress(r.fromWalletId);
		String destination = ThorMemo.destinationField(r.to,
				wallets.storedAddress(r.toWalletId).toLowerHex());
		ThorAffiliate.Fee fee = ThorAffiliate.forSwap(route, r.from);
		ThorClient.QuoteRequest q = new ThorClient.QuoteRequest(r.from, r.to,
				amount1e8, destination, r.toleranceBps, fee);
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorClient.Snapshot a = client(ea, EthTorIsolation.THOR_A,
				r.fromWalletId, route).state(q, true);
		long readAt = monoMs.getAsLong();
		ThorClient.Snapshot b = client(eb, EthTorIsolation.THOR_B,
				r.fromWalletId, route).state(q, true);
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
		SwapPlan swap = new SwapPlan(route, r.fromWalletId, r.toWalletId,
				sender, r.from, r.to, amount, amount1e8, destination,
				c.memo.text, c.vault, router, c.expiry, c.memo.limit,
				c.lowerOut, ea.id(), eb.id(), fee);
		EthSendPlan plan = wallets.prepareRouterDeposit(r.fromWalletId,
				new EthWallet.RouterDeposit(r.from.token(), amount, router,
						vaultAddress, c.memo.text, BigInteger.valueOf(c.expiry),
						swap.fingerprint()));
		ThorRouter.checkPlan(plan, swap);
		if (vault.getLockGeneration() != generation || !wallets.sectionOpen()) {
			throw new EthWalletException(
					EthWalletException.Reason.SESSION_INVALIDATED);
		}
		Review review = new Review(swap, plan, c, readAt, generation);
		pending.set(review);
		return review;
	}

	public Sent confirm(Review review, char[] credential,
			@Nullable char[] walletPassword) throws Exception {
		try {
			requireLive(review);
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
			ThorClient.Snapshot a = client(ea, EthTorIsolation.THOR_A,
					review.swap.fromWalletId, review.swap.route)
					.state(null, false);
			ThorClient.Snapshot b = client(eb, EthTorIsolation.THOR_B,
					review.swap.fromWalletId, review.swap.route)
					.state(null, false);
			ThorCrossCheck.recheck(review.checked, a, b, wallSec());
			requireLive(review);
			SwapJournal journal = readJournal(review.swap.fromWalletId);
			SwapJournal.Record record = newRecord(review);
			EthSendGate.Authorization auth = wallets.authorize(review.plan,
					credential, walletPassword);
			try {
				writeJournal(review.swap.fromWalletId, journal.put(record));
			} catch (SwapException e) {
				wallets.dropAuthorization();
				throw e;
			}
			pending.compareAndSet(review, null);
			EthWallet.SendResult result;
			try {
				result = wallets.send(auth, review.plan);
			} catch (EthWalletException e) {
				settle(review.swap.fromWalletId, record.with(
						SwapJournal.Stage.NOT_SENT, record.depositHashes, ""));
				throw e;
			}
			List<String> hashes = new ArrayList<>();
			for (byte[] h : result.txHashes()) hashes.add(Hex.toHexString(h));
			SwapJournal.Record after = record.with(stageFor(result), hashes, "");
			settle(review.swap.fromWalletId, after);
			return new Sent(after, result);
		} finally {
			Arrays.fill(credential, '\0');
			if (walletPassword != null) Arrays.fill(walletPassword, '\0');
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

	public List<SwapJournal.Record> refreshStatus(String walletId)
			throws Exception {
		requireSection();
		wallets.storedAddress(walletId);
		ThorEndpoints cfg = usableSettings();
		EthEndpoint ea = endpoint(cfg.endpointA());
		EthEndpoint eb = endpoint(cfg.endpointB());
		ThorClient ca = statusClient(ea, walletId);
		ThorClient cb = statusClient(eb, walletId);
		SwapJournal journal = readJournal(walletId);
		for (SwapJournal.Record r : journal.records()) {
			String hash = r.depositHash();
			if (!r.stage.open || r.stage == SwapJournal.Stage.PREPARED
					|| hash == null) {
				continue;
			}
			String id = hash.toUpperCase(Locale.ROOT);
			ThorStatus sa;
			ThorStatus sb;
			try {
				sa = ca.status(id);
				sb = cb.status(id);
			} catch (SwapException e) {
				continue;
			}
			SwapJournal.Record next = r.with(stageFor(r, sa, sb), r.depositHashes,
					sa.sameAs(sb) && sa.outHash != null ? sa.outHash : r.outHash);
			if (next.stage != r.stage || !next.outHash.equals(r.outHash)) {
				journal = journal.put(next);
			}
		}
		requireSection();
		writeJournal(walletId, journal);
		List<SwapJournal.Record> out = new ArrayList<>(journal.records());
		Collections.reverse(out);
		return Collections.unmodifiableList(out);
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
				return SwapJournal.Stage.COMPLETED;
			case REFUNDED:
				return SwapJournal.Stage.REFUNDED;
			default:
				return r.stage == SwapJournal.Stage.CHECKING
						? SwapJournal.Stage.UNCLEAR : r.stage;
		}
	}

	private void settle(String walletId, SwapJournal.Record record) {
		try {
			writeJournal(walletId, readJournal(walletId).put(record));
		} catch (SwapException ignored) {
		}
	}

	private SwapJournal.Record newRecord(Review review) {
		SwapPlan s = review.swap;
		byte[] id = new byte[12];
		new SecureRandom().nextBytes(id);
		return new SwapJournal.Record(Hex.toHexString(id), wallMs.getAsLong(),
				s.fromWalletId, s.toWalletId, s.from, s.to, s.amountNative,
				s.expectedOut(), s.minimumOut(), s.destination, s.memo, s.vault,
				s.expiry, Collections.emptyList(), SwapJournal.Stage.PREPARED, "");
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

	private void writeJournal(String walletId, SwapJournal journal)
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

	private static EthEndpoint endpoint(@Nullable EthEndpoint e)
			throws SwapException {
		if (e == null) throw fail(SwapException.Reason.NEED_TWO_SOURCES);
		return e;
	}

	private ThorClient client(EthEndpoint e, String purpose, String walletId,
			ThorAffiliate.Route route) {
		return new ThorClient(e, get, EthTorIsolation.tag(walletId, purpose,
				e.id()), route, sleeper);
	}

	private ThorClient statusClient(EthEndpoint e, String walletId) {
		return new ThorClient(e, get, EthTorIsolation.tag(walletId,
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
