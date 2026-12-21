package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthJournal;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSettings;
import com.professor.zerion.android.vault.wallet.eth.EthTx;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

import androidx.lifecycle.LiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthFlowLanesTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final String OWN =
			"0x9858EfFD232B4033E47d90003D41EC34EcaEda94";
	private static final String DEST =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	static final class Asked implements EthRefresh.Poller {

		int now;
		int stale;
		int starts;
		int stops;
		boolean running;
		EthWalletManager.Listener listener;

		@Override
		public boolean refreshNow(String walletId) {
			now++;
			return running;
		}

		@Override
		public boolean refreshIfStale(String walletId) {
			stale++;
			return false;
		}

		@Override
		public void start(String walletId, EthWalletManager.Listener l) {
			starts++;
			running = true;
			listener = l;
		}

		@Override
		public void stop() {
			stops++;
			running = false;
		}
	}

	private VaultViewModelRig rig;
	private EthUiProbe.Polls polls;
	private EthUiProbe.Net net;
	private EthWalletManager manager;
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final AtomicLong elapsed = new AtomicLong(50_000L);
	private final Deque<Runnable> waiting = new ArrayDeque<>();
	private final Asked asked = new Asked();
	private final Runnable[] hook = new Runnable[1];
	private EthViewModel vm;
	private String walletId;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		when(rig.vault.manager.isUnlocked()).thenAnswer(a -> {
			Runnable h = hook[0];
			hook[0] = null;
			if (h != null) h.run();
			return rig.vault.unlocked;
		});
		polls = new EthUiProbe.Polls();
		net = new EthUiProbe.Net();
		manager = EthUiProbe.manager(rig.vault.manager, rig.store, net, polls,
				wall::get);
		manager.setupCredential(EthViewModel.CREDENTIAL_PASSWORD,
				SECTION.toCharArray());
		assertTrue(manager.unlockSection(SECTION.toCharArray()));
		walletId = manager.restore("Savings", WORDS.toCharArray(),
				WALLET.toCharArray(), null);
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static <T> T taken(LiveData<Event<T>> live) {
		Event<T> e = live.getValue();
		return e == null ? null : e.getIfNotHandled();
	}

	private void lanes() {
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run, waiting::add);
		opened();
	}

	private void watched() {
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				Runnable::run, waiting::add, asked, elapsed::get);
		opened();
	}

	private void opened() {
		vm.refreshSection();
		idle();
		assertEquals(EthViewModel.Section.OPEN, vm.getSection().getValue());
		vm.open(walletId, WALLET.toCharArray());
		idle();
		assertEquals(walletId, vm.openWalletId());
		assertNull(taken(vm.getError()));
	}

	private void runWaiting() {
		while (!waiting.isEmpty()) waiting.poll().run();
		idle();
	}

	private void lockVault() {
		rig.vault.unlocked = false;
		rig.vault.lockGeneration++;
		rig.vault.runLockListeners();
	}

	private static EthWallet.SendRequest request(String destination) {
		return new EthWallet.SendRequest(WalletBalanceCache.Asset.ETH,
				destination, BigInteger.ONE, false, false, null, false);
	}

	private static EthBalances holding(long wei) {
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		m.put(WalletBalanceCache.Asset.ETH, BigInteger.valueOf(wei));
		return EthUiProbe.balances(m);
	}

	private static EthBalances lastKnown(long wei, long at) {
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		m.put(WalletBalanceCache.Asset.ETH, BigInteger.valueOf(wei));
		return new EthBalances(m, m.keySet(), BigInteger.ONE, at);
	}

	static EthSendPlan planOf(String id) throws Exception {
		EthAddress own = EthAddress.parse(OWN);
		EthAddress dest = EthAddress.parse(DEST);
		BigInteger half = new BigInteger("500000000000000000");
		BigInteger gwei = EthSendPlan.GWEI;
		return EthSendPlan.create(id, own, EthSendPlan.Purpose.ETH_TRANSFER,
				Collections.singletonList(new EthSendPlan.Step(
						EthJournal.Kind.ETH_TRANSFER, EthTx.mainnet(
						BigInteger.valueOf(3), gwei,
						gwei.multiply(BigInteger.valueOf(30)),
						EthSendPlan.GAS_PLAIN, dest, half, new byte[0]), null,
						dest, half, false)), null, null, null,
				EnumSet.noneOf(EthSendPlan.Warning.class), gwei);
	}

	@Test
	public void storedStateIsShownWhileNetworkWorkWaits() {
		lanes();
		long ticket = vm.prepare(walletId, request(DEST),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.max(walletId, null, false, false);
		vm.checkSender(walletId);
		vm.prepareDelete(walletId);
		idle();
		assertEquals(4, waiting.size());
		EthViewModel.Review r = vm.getReview().getValue();
		assertNotNull(r);
		assertTrue(r.pending);
		assertEquals(ticket, r.request);
		assertEquals(EthViewModel.Review.Kind.SEND, r.kind);
		assertTrue(vm.getSender().getValue().pending);
		assertTrue(vm.getDeleteChecking().getValue().pending);
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());

		int requests = net.requests();
		vm.showReceive(walletId);
		vm.loadTokens(walletId);
		vm.loadWallets();
		vm.showCached(walletId);
		vm.rename(walletId, "Renamed");
		idle();
		EthViewModel.Receive shown = taken(vm.getReceive());
		assertNotNull(shown);
		assertEquals(walletId, shown.walletId);
		assertNotNull(taken(vm.getTokens()));
		assertEquals("Renamed", taken(vm.getRenamed()));
		assertEquals("Renamed", vm.getWallets().getValue().get(0).name);
		assertNotNull(vm.getBalances().getValue());
		assertNotNull(vm.getHistory().getValue());
		assertEquals(4, waiting.size());
		assertEquals(requests, net.requests());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		assertNull(taken(vm.getError()));
		assertTrue(vm.getReview().getValue().pending);
	}

	@Test
	public void onlyWorkThatMustNotBeInterruptedRaisesTheBlockingState() {
		Deque<Runnable> local = new ArrayDeque<>();
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				local::add, waiting::add);
		vm.refreshSection();
		vm.loadWallets();
		vm.open(walletId, null);
		vm.showCached(walletId);
		vm.showReceive(walletId);
		vm.loadTokens(walletId);
		vm.rename(walletId, "Other");
		vm.refresh(walletId);
		vm.startPolling(walletId);
		vm.refreshIfStale(walletId);
		vm.setTokenShown(walletId, WalletBalanceCache.Asset.DAI, false);
		vm.prepare(walletId, request(DEST),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.prepareSpeedUp(walletId, new byte[32]);
		vm.prepareCancel(walletId, new byte[32]);
		vm.max(walletId, null, false, false);
		vm.checkSender(walletId);
		vm.prepareDelete(walletId);
		vm.saveNodeConfig(
				com.professor.zerion.android.vault.wallet.eth
						.EthEndpointConfig.defaults());
		idle();
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		assertEquals(Boolean.TRUE, vm.getOpening().getValue());

		vm.changePassword(walletId, "a".toCharArray(), "b".toCharArray());
		idle();
		assertEquals(Boolean.TRUE, vm.getBusy().getValue());
		while (!local.isEmpty()) local.poll().run();
		idle();
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		assertEquals(Boolean.FALSE, vm.getOpening().getValue());

		vm.revealPhrase(walletId, true, "x".toCharArray());
		idle();
		assertEquals(Boolean.TRUE, vm.getBusy().getValue());
		vm.delete(walletId, "x".toCharArray(), null, false);
		while (!local.isEmpty()) {
			idle();
			assertEquals(Boolean.TRUE, vm.getBusy().getValue());
			local.poll().run();
		}
		idle();
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
	}

	@Test
	public void refreshPressedTwiceAsksThePollerOnce() {
		watched();
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		vm.refresh(walletId);
		idle();
		assertEquals(1, asked.starts);
		assertEquals(2, asked.now);
		assertEquals(new EthRefresh.Status(true, false),
				vm.getRefreshStatus().getValue());
		assertEquals(Boolean.TRUE, vm.getUpdating().getValue());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());

		vm.refresh(walletId);
		vm.refresh(walletId);
		idle();
		assertEquals(1, asked.starts);
		assertEquals(2, asked.now);

		asked.listener.onRefreshing(walletId, true);
		vm.refresh(walletId);
		idle();
		assertEquals(2, asked.now);
		assertTrue(vm.getRefreshStatus().getValue().updating);

		asked.listener.onPolled(walletId, holding(7));
		vm.refresh(walletId);
		asked.listener.onRefreshing(walletId, false);
		idle();
		assertEquals(2, asked.now);
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		assertEquals(BigInteger.valueOf(7), vm.getBalances().getValue()
				.get(WalletBalanceCache.Asset.ETH));

		vm.refresh(walletId);
		idle();
		assertEquals(3, asked.now);
		assertEquals(1, asked.starts);
		vm.refresh("another-wallet");
		idle();
		assertEquals(3, asked.now);
		assertEquals(0, waiting.size());
	}

	@Test
	public void aRefreshThatNeverStartsStopsShowingAndCanBeAskedAgain() {
		watched();
		asked.running = true;
		vm.refresh(walletId);
		idle();
		assertEquals(1, asked.now);
		assertEquals(0, asked.starts);
		assertTrue(vm.getRefreshStatus().getValue().updating);
		elapsed.addAndGet(EthRefresh.ASK_AGAIN_MS - 1);
		vm.refresh(walletId);
		idle();
		assertEquals(1, asked.now);
		elapsed.addAndGet(1);
		shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(EthRefresh.ASK_AGAIN_MS));
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		vm.refresh(walletId);
		idle();
		assertEquals(2, asked.now);
	}

	@Test
	public void aRefreshWithoutAPollerStartsOneAsTheScreenStartDoes()
			throws Exception {
		lanes();
		assertEquals(0, polls.size());
		int requests = net.requests();
		vm.refresh(walletId);
		vm.refresh(walletId);
		idle();
		int scheduled = polls.size();
		assertTrue(scheduled >= 1);
		assertEquals(0L, polls.delay(scheduled - 1));
		assertEquals(requests, net.requests());
		assertTrue(vm.getRefreshStatus().getValue().updating);
		assertEquals(0, waiting.size());
		net.balance(BigInteger.valueOf(4_000));
		polls.run(scheduled - 1);
		idle();
		assertTrue(net.requests() > requests);
		EthBalances b = vm.getBalances().getValue();
		assertNotNull(b);
		assertTrue(b.isConfirmed(WalletBalanceCache.Asset.ETH));
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		assertNull(taken(vm.getError()));
	}

	@Test
	public void theStatusLineSaysWhatTheLastAttemptDid() {
		watched();
		long now = System.currentTimeMillis();
		vm.refresh(walletId);
		idle();
		EthRefresh.Status s = vm.getRefreshStatus().getValue();
		assertEquals(rig.app.getString(R.string.eth_wux_not_read_updating),
				EthWalletDetailFragment.statusText(rig.app,
						vm.getBalances().getValue(), true, s.updating, s.failed,
						now));

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, EthBalances.none());
		asked.listener.onRefreshing(walletId, false);
		idle();
		s = vm.getRefreshStatus().getValue();
		assertEquals(new EthRefresh.Status(false, true), s);
		assertEquals(rig.app.getString(
				R.string.eth_ux10_status_unread_failed),
				EthWalletDetailFragment.statusText(rig.app,
						vm.getBalances().getValue(), true, s.updating, s.failed,
						now));
		assertNull(taken(vm.getError()));

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, holding(9));
		asked.listener.onRefreshing(walletId, false);
		idle();
		s = vm.getRefreshStatus().getValue();
		assertEquals(EthRefresh.Status.IDLE, s);
		assertEquals(rig.app.getString(R.string.eth_balance_confirmed),
				EthWalletDetailFragment.statusText(rig.app,
						vm.getBalances().getValue(), false, s.updating,
						s.failed, now));

		EthBalances earlier = lastKnown(9, now - 5 * 60_000L);
		String seen = rig.app.getResources().getQuantityString(
				R.plurals.vh_seen_minutes, 5, 5);
		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, earlier);
		idle();
		s = vm.getRefreshStatus().getValue();
		assertEquals(new EthRefresh.Status(true, false), s);
		assertEquals(rig.app.getString(R.string.eth_wux_last_known_updating,
				seen), EthWalletDetailFragment.statusText(rig.app,
				vm.getBalances().getValue(), true, s.updating, s.failed, now));

		asked.listener.onRefreshing(walletId, false);
		idle();
		s = vm.getRefreshStatus().getValue();
		assertEquals(new EthRefresh.Status(false, true), s);
		String failed = EthWalletDetailFragment.statusText(rig.app,
				vm.getBalances().getValue(), true, s.updating, s.failed, now);
		assertEquals(rig.app.getString(R.string.eth_ux10_status_failed, seen),
				failed);
		assertEquals("Last known balances. " + seen
				+ ". Could not update just now.", failed);
		assertEquals(BigInteger.valueOf(9), vm.getBalances().getValue()
				.get(WalletBalanceCache.Asset.ETH));
		String later = EthWalletDetailFragment.statusText(rig.app,
				vm.getBalances().getValue(), true, s.updating, s.failed,
				now + 2 * 60_000L);
		assertEquals(rig.app.getString(R.string.eth_ux10_status_failed,
				rig.app.getResources().getQuantityString(
						R.plurals.vh_seen_minutes, 7, 7)), later);

		assertEquals(rig.app.getString(R.string.eth_wux_last_known_idle, seen),
				EthWalletDetailFragment.statusText(rig.app, earlier, true,
						false, false, now));
		assertEquals(rig.app.getString(R.string.eth_balance_unknown),
				EthWalletDetailFragment.statusText(rig.app, null, true, false,
						false, now));
		assertEquals(rig.app.getString(R.string.eth_wux_not_read_updating),
				EthWalletDetailFragment.statusText(rig.app, null, true, true,
						true, now));
		assertEquals(0, waiting.size());
	}

	@Test
	public void aCycleThatGaveWayIsNotShownAsFailed() {
		watched();
		vm.refresh(walletId);
		idle();
		long now = System.currentTimeMillis();
		EthBalances earlier = lastKnown(9, now - 5 * 60_000L);
		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, earlier);
		asked.listener.onRefreshing(walletId, false);
		asked.listener.onCycleEnded(walletId,
				EthWalletManager.Outcome.POSTPONED, 0L);
		idle();
		assertEquals(new EthRefresh.Status(true, false),
				vm.getRefreshStatus().getValue());

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, earlier);
		asked.listener.onRefreshing(walletId, false);
		asked.listener.onCycleEnded(walletId,
				EthWalletManager.Outcome.FAILED, 0L);
		idle();
		assertEquals(new EthRefresh.Status(false, true),
				vm.getRefreshStatus().getValue());

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, holding(9));
		asked.listener.onRefreshing(walletId, false);
		asked.listener.onCycleEnded(walletId,
				EthWalletManager.Outcome.VERIFIED, now);
		idle();
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onRefreshing(walletId, false);
		asked.listener.onCycleEnded(walletId,
				EthWalletManager.Outcome.POSTPONED, now);
		idle();
		assertTrue(vm.getRefreshStatus().getValue().updating);
		elapsed.addAndGet(EthRefresh.ASK_AGAIN_MS);
		shadowOf(Looper.getMainLooper()).idleFor(
				Duration.ofMillis(EthRefresh.ASK_AGAIN_MS));
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		assertNull(taken(vm.getError()));
	}

	@Test
	public void aReviewAnswerAfterTheFormChangedOrClosedIsDropped() {
		lanes();
		String lower = DEST.toLowerCase(java.util.Locale.ROOT);
		int requests = net.requests();
		vm.prepare(walletId, request(lower),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.dropReview();
		runWaiting();
		assertNull(vm.getReview().getValue());
		assertNull(taken(vm.getConfirm()));
		assertNull(taken(vm.getPlan()));
		assertNull(taken(vm.getError()));
		assertEquals(requests, net.requests());

		vm.prepare(walletId, request(lower),
				EthWalletDetailFragment.RATIO_CURRENCY);
		assertEquals(1, waiting.size());
		boolean[] fired = new boolean[1];
		hook[0] = () -> {
			fired[0] = true;
			vm.dropReview();
		};
		runWaiting();
		assertTrue(fired[0]);
		assertNull(vm.getReview().getValue());
		assertNull(taken(vm.getConfirm()));
		assertNull(taken(vm.getPlan()));
		assertNull(taken(vm.getError()));

		long first = vm.prepare(walletId, request(lower),
				EthWalletDetailFragment.RATIO_CURRENCY);
		long second = vm.prepare(walletId, request(DEST),
				EthWalletDetailFragment.RATIO_CURRENCY);
		assertTrue(second != first);
		waiting.poll().run();
		idle();
		assertNull(taken(vm.getConfirm()));
		EthViewModel.Review pending = vm.getReview().getValue();
		assertNotNull(pending);
		assertTrue(pending.pending);
		assertEquals(second, pending.request);

		vm.close();
		runWaiting();
		assertNull(vm.getReview().getValue());
		assertNull(taken(vm.getConfirm()));
		assertNull(taken(vm.getPlan()));
		assertNull(taken(vm.getError()));
	}

	@Test
	public void aReviewThatFailsIsShownInTheFormAndAQuestionStaysAQuestion() {
		lanes();
		vm.prepare(walletId, request(DEST),
				EthWalletDetailFragment.RATIO_CURRENCY);
		runWaiting();
		EthViewModel.Confirm contract = taken(vm.getConfirm());
		assertNotNull(contract);
		assertEquals(EthWalletException.Reason.CONFIRM_CONTRACT,
				contract.reason);
		assertNull(vm.getReview().getValue());
		assertNull(taken(vm.getError()));
		long ticket = vm.prepare(walletId, new EthWallet.SendRequest(
				WalletBalanceCache.Asset.ETH, DEST, BigInteger.ONE, false,
				true, null, false), EthWalletDetailFragment.RATIO_CURRENCY);
		runWaiting();
		EthViewModel.Review failed = vm.getReview().getValue();
		assertNotNull(failed);
		assertFalse(failed.pending);
		assertEquals(ticket, failed.request);
		assertEquals(walletId, failed.walletId);
		assertEquals(EthViewModel.Review.Kind.SEND, failed.kind);
		assertTrue(failed.error != 0);
		assertFalse(rig.app.getString(failed.error).isEmpty());
		assertNull(taken(vm.getError()));
		assertNull(taken(vm.getPlan()));
		assertNull(taken(vm.getConfirm()));
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());

		long again = vm.prepareSpeedUp(walletId, new byte[32]);
		runWaiting();
		EthViewModel.Review replace = vm.getReview().getValue();
		assertNotNull(replace);
		assertEquals(again, replace.request);
		assertEquals(EthViewModel.Review.Kind.SPEED_UP, replace.kind);
		assertFalse(replace.pending);
		assertTrue(replace.error != 0);
		assertNull(taken(vm.getError()));

		vm.prepare(walletId, request(DEST.toLowerCase(java.util.Locale.ROOT)),
				EthWalletDetailFragment.RATIO_CURRENCY);
		runWaiting();
		EthViewModel.Confirm c = taken(vm.getConfirm());
		assertNotNull(c);
		assertEquals(EthWalletException.Reason.CONFIRM_NO_CHECKSUM, c.reason);
		assertNull(vm.getReview().getValue());
		assertNull(taken(vm.getError()));
		assertNull(taken(vm.getPlan()));
	}

	@Test
	public void theSenderCheckAndTheDeleteCheckAnswerInTheirOwnState() {
		lanes();
		long ticket = vm.checkSender(walletId);
		idle();
		EthViewModel.Work w = vm.getSender().getValue();
		assertNotNull(w);
		assertTrue(w.pending);
		assertEquals(ticket, w.request);
		runWaiting();
		Boolean distinct = taken(vm.getSenderChecked());
		w = vm.getSender().getValue();
		assertTrue(distinct != null || (w != null && w.error != 0));
		if (distinct != null) {
			assertTrue(distinct);
			assertNull(w);
		} else {
			assertFalse(w.pending);
		}
		assertNull(taken(vm.getError()));

		vm.checkSender(walletId);
		vm.dropSender();
		runWaiting();
		assertNull(vm.getSender().getValue());
		assertNull(taken(vm.getSenderChecked()));

		vm.prepareDelete(walletId);
		idle();
		assertTrue(vm.getDeleteChecking().getValue().pending);
		runWaiting();
		assertNull(vm.getDeleteChecking().getValue());
		EthViewModel.DeleteCheck check = taken(vm.getDeleteCheck());
		assertNotNull(check);
		assertEquals(walletId, check.walletId);
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
	}

	@Test
	public void nothingOfTheNetworkLaneIsPublishedAfterALock()
			throws Exception {
		lanes();
		char[] credential = SECTION.toCharArray();
		char[] password = WALLET.toCharArray();
		vm.prepare(walletId, request(DEST.toLowerCase(java.util.Locale.ROOT)),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.max(walletId, null, false, false);
		vm.checkSender(walletId);
		vm.prepareDelete(walletId);
		assertTrue(vm.authorizeAndSend(planOf(walletId), credential,
				password));
		vm.refresh(walletId);
		idle();
		assertEquals(5, waiting.size());
		assertEquals(Boolean.TRUE, vm.getSending().getValue());
		int requests = net.requests();
		int failures = failures();

		lockVault();
		assertArrayEquals(new char[credential.length], credential);
		assertArrayEquals(new char[password.length], password);
		idle();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSender().getValue());
		assertNull(vm.getDeleteChecking().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());

		rig.vault.unlocked = true;
		assertTrue(manager.unlockSection(SECTION.toCharArray()));
		runWaiting();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSender().getValue());
		assertNull(vm.getDeleteChecking().getValue());
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getConfirm().getValue());
		assertNull(vm.getMax().getValue());
		assertNull(vm.getSent().getValue());
		assertNull(vm.getSenderChecked().getValue());
		assertNull(vm.getDeleteCheck().getValue());
		assertNull(vm.getBalances().getValue());
		assertNull(vm.getHistory().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertEquals(Boolean.FALSE, vm.getUpdating().getValue());
		assertEquals(EthRefresh.Status.IDLE, vm.getRefreshStatus().getValue());
		assertEquals(requests, net.requests());
		assertEquals(failures, failures());
		assertNull(vm.openWalletId());
	}

	@Test
	public void aSendThatWaitedThroughALockIsNotTriedOnceTheWalletIsOpenAgain()
			throws Exception {
		lanes();
		char[] credential = SECTION.toCharArray();
		char[] password = WALLET.toCharArray();
		assertTrue(vm.authorizeAndSend(planOf(walletId), credential,
				password));
		lockVault();
		idle();
		assertArrayEquals(new char[credential.length], credential);
		rig.vault.unlocked = true;
		assertTrue(manager.unlockSection(SECTION.toCharArray()));
		opened();
		int failures = failures();
		runWaiting();
		assertEquals(failures, failures());
		assertNull(vm.getSent().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertEquals(walletId, vm.openWalletId());
	}

	@Test
	public void aDeleteCheckThatWasReplacedAsksTheNetworkNothing() {
		lanes();
		vm.setTokenShown(walletId, WalletBalanceCache.Asset.DAI, false);
		idle();
		vm.prepareDelete(walletId);
		vm.prepareDelete(walletId);
		idle();
		assertEquals(2, waiting.size());
		int requests = net.requests();
		waiting.poll().run();
		idle();
		assertEquals(requests, net.requests());
		assertNull(taken(vm.getDeleteCheck()));
		assertTrue(vm.getDeleteChecking().getValue().pending);
		runWaiting();
		assertTrue(net.requests() > requests);
		assertNotNull(taken(vm.getDeleteCheck()));
		assertNull(vm.getDeleteChecking().getValue());
	}

	@Test
	public void answersForAWalletThatWasClosedAndOpenedAgainAreDropped() {
		lanes();
		vm.prepare(walletId, request(DEST.toLowerCase(java.util.Locale.ROOT)),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.max(walletId, null, false, false);
		vm.checkSender(walletId);
		vm.prepareDelete(walletId);
		idle();
		assertEquals(4, waiting.size());
		vm.close();
		idle();
		assertNull(vm.openWalletId());
		assertNull(vm.getReview().getValue());
		opened();
		runWaiting();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSender().getValue());
		assertNull(vm.getDeleteChecking().getValue());
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getConfirm().getValue());
		assertNull(vm.getMax().getValue());
		assertNull(vm.getSenderChecked().getValue());
		assertNull(vm.getDeleteCheck().getValue());
		assertEquals(walletId, vm.openWalletId());
	}

	private int failures() throws Exception {
		return new BtcWalletSettings(rig.store).read()
				.getJSONObject(EthSettings.SECTION).getJSONObject("_auth")
				.optInt("authFailures", 0);
	}

	@Test
	public void lockingTheSectionDropsWaitingNetworkAnswers() {
		lanes();
		vm.prepare(walletId, request(DEST.toLowerCase(java.util.Locale.ROOT)),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.checkSender(walletId);
		vm.max(walletId, null, false, false);
		vm.lockSection();
		idle();
		runWaiting();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSender().getValue());
		assertNull(vm.getConfirm().getValue());
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getMax().getValue());
		assertNull(vm.getSenderChecked().getValue());
		assertEquals(EthViewModel.Section.LOCKED, vm.getSection().getValue());
	}

	@Test
	public void aSendCannotBeStartedTwiceAndBothSetsOfSecretsAreWiped()
			throws Exception {
		lanes();
		char[] first = "first-credential".toCharArray();
		char[] firstPassword = "first-password".toCharArray();
		char[] second = "second-credential".toCharArray();
		char[] secondPassword = "second-password".toCharArray();
		assertTrue(vm.authorizeAndSend(planOf(walletId), first,
				firstPassword));
		assertFalse(vm.authorizeAndSend(planOf(walletId), second,
				secondPassword));
		assertArrayEquals(new char[second.length], second);
		assertArrayEquals(new char[secondPassword.length], secondPassword);
		assertEquals('f', first[0]);
		assertEquals(1, waiting.size());
		idle();
		assertEquals(Boolean.TRUE, vm.getSending().getValue());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		runWaiting();
		assertArrayEquals(new char[first.length], first);
		assertArrayEquals(new char[firstPassword.length], firstPassword);
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertNull(taken(vm.getSent()));
		assertNotNull(taken(vm.getError()));

		char[] third = "third-credential".toCharArray();
		assertTrue(vm.authorizeAndSend(planOf(walletId), third, null));
		runWaiting();
		assertArrayEquals(new char[third.length], third);
	}

	@Test
	public void secretsAreWipedWhenALaneRefusesTheWork() throws Exception {
		Executor refusing = task -> {
			throw new RejectedExecutionException();
		};
		vm = new EthViewModel(rig.app, manager, rig.store, rig.vault.manager,
				refusing, refusing);
		char[][] all = new char[16][];
		for (int i = 0; i < all.length; i++) {
			all[i] = ("secret-" + i).toCharArray();
		}
		vm.setupSection(false, all[0]);
		vm.unlockSection(all[1]);
		vm.changeSection(all[2], true, all[3]);
		vm.createNew("New", all[4]);
		vm.restore("Old", all[5], all[6], null);
		vm.reuseBitcoin("btc", all[7], all[8], "Reused", all[9], null);
		vm.open(walletId, all[10]);
		vm.changePassword(walletId, all[11], all[12]);
		vm.delete(walletId, all[13], all[14], false);
		vm.revealPhrase(walletId, true, all[15]);
		for (char[] secret : all) {
			assertArrayEquals(new char[secret.length], secret);
		}
		char[] credential = "send-credential".toCharArray();
		char[] password = "send-password".toCharArray();
		assertFalse(vm.authorizeAndSend(planOf(walletId), credential,
				password));
		assertArrayEquals(new char[credential.length], credential);
		assertArrayEquals(new char[password.length], password);
		idle();
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		assertEquals(Boolean.FALSE, vm.getSending().getValue());
		assertEquals(Boolean.FALSE, vm.getOpening().getValue());

		vm.prepare(walletId, request(DEST),
				EthWalletDetailFragment.RATIO_CURRENCY);
		vm.checkSender(walletId);
		vm.prepareDelete(walletId);
		vm.refresh(walletId);
		idle();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getSender().getValue());
		assertNull(vm.getDeleteChecking().getValue());
		assertFalse(vm.getRefreshStatus().getValue().updating);
	}

	@Test
	public void secretsAreWipedAfterTheWorkOnEveryLane() throws Exception {
		lanes();
		char[] wrongWallet = "not-the-wallet-password".toCharArray();
		vm.open(walletId, wrongWallet);
		idle();
		assertArrayEquals(new char[wrongWallet.length], wrongWallet);
		assertEquals(Integer.valueOf(R.string.wallet_wrong_password),
				taken(vm.getError()));

		char[] old = "not-the-old-one".toCharArray();
		char[] next = "the-new-password".toCharArray();
		vm.changePassword(walletId, old, next);
		idle();
		assertArrayEquals(new char[old.length], old);
		assertArrayEquals(new char[next.length], next);
		assertNotNull(taken(vm.getError()));

		char[] reveal = "not-the-password".toCharArray();
		vm.revealPhrase(walletId, true, reveal);
		idle();
		assertArrayEquals(new char[reveal.length], reveal);
		assertNull(taken(vm.getPhrase()));

		char[] credential = "not-the-credential".toCharArray();
		char[] password = "not-the-password".toCharArray();
		vm.delete(walletId, credential, password, false);
		idle();
		assertArrayEquals(new char[credential.length], credential);
		assertArrayEquals(new char[password.length], password);
		assertNull(taken(vm.getDeleted()));
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
	}
}
