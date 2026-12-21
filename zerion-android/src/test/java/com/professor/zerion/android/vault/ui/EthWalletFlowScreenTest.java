package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import com.google.android.material.button.MaterialButton;
import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthBalances;
import com.professor.zerion.android.vault.wallet.eth.EthUiProbe;
import com.professor.zerion.android.vault.wallet.eth.EthWalletManager;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowToast;

import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import androidx.fragment.app.Fragment;
import androidx.lifecycle.MutableLiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthWalletFlowScreenTest {

	private static final String WORDS = "abandon abandon abandon abandon "
			+ "abandon abandon abandon abandon abandon abandon abandon about";
	private static final String DEST =
			"0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed";
	private static final String SECTION = "section-pass";
	private static final String WALLET = "wallet-pass";

	private VaultViewModelRig rig;
	private EthWalletManager manager;
	private EthViewModel vm;
	private final Deque<Runnable> waiting = new ArrayDeque<>();
	private final EthFlowLanesTest.Asked asked = new EthFlowLanesTest.Asked();
	private final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	private final AtomicLong elapsed = new AtomicLong(50_000L);
	private ActivityController<WalletScreensRig.Host> controller;
	private WalletScreensRig.Host host;
	private String walletId;

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		manager = EthUiProbe.manager(rig.vault.manager, rig.store,
				new EthUiProbe.Net(), new EthUiProbe.Polls(), wall::get);
		manager.setupCredential(EthViewModel.CREDENTIAL_PASSWORD,
				SECTION.toCharArray());
		assertTrue(manager.unlockSection(SECTION.toCharArray()));
		walletId = manager.restore("Savings", WORDS.toCharArray(),
				WALLET.toCharArray(), null);
		ThorSwapTestKit kit = new ThorSwapTestKit();
		WalletScreensRig.reset();
		WalletScreensRig.model(EthViewModel.class, () -> {
			vm = new EthViewModel(rig.app, manager, rig.store,
					rig.vault.manager, Runnable::run, waiting::add, asked,
					elapsed::get);
			return vm;
		});
		WalletScreensRig.model(EthSwapViewModel.class,
				() -> new EthSwapViewModel(rig.app, kit.service,
						kit.rig.vault(), Runnable::run));
		WalletScreensRig.model(VaultViewModel.class, rig::newModel);
		controller = WalletScreensRig.start();
		host = controller.get();
		host.showNextFragment(EthWalletFragment.newInstance());
		WalletScreensRig.settle();
		ViewGroup rows = ((EthWalletFragment) host.shown()).requireView()
				.findViewById(R.id.eth_wallets_container);
		assertEquals(1, rows.getChildCount());
		rows.getChildAt(0).performClick();
		WalletScreensRig.settle();
		WalletPasswordScreen prompt =
				((EthWalletFragment) host.shown()).openScreen();
		assertNotNull(prompt);
		WalletScreensRig.type(prompt, WALLET);
		WalletScreensRig.settle();
		assertEquals(walletId, vm.openWalletId());
	}

	@After
	public void tearDown() {
		WalletScreensRig.reset();
	}

	private EthWalletDetailFragment detail() {
		Fragment f = host.shown();
		assertTrue(String.valueOf(f), f instanceof EthWalletDetailFragment);
		return (EthWalletDetailFragment) f;
	}

	private View card() {
		return detail().requireView();
	}

	private static String text(View root, int id) {
		return ((TextView) root.findViewById(id)).getText().toString();
	}

	private static boolean shown(View root, int id) {
		View v = root.findViewById(id);
		while (v != null) {
			if (v.getVisibility() != View.VISIBLE) return false;
			if (v == root || !(v.getParent() instanceof View)) return true;
			v = (View) v.getParent();
		}
		return false;
	}

	@SuppressWarnings("unchecked")
	private void put(String liveData, Object value) throws Exception {
		((MutableLiveData<Object>) VaultViewModelRig.field(vm, liveData))
				.setValue(value);
		WalletScreensRig.settle();
	}

	private static EthBalances holding(long wei, boolean confirmed, long at) {
		Map<WalletBalanceCache.Asset, BigInteger> m =
				new EnumMap<>(WalletBalanceCache.Asset.class);
		for (WalletBalanceCache.Asset a : EthViewModel.allAssets()) {
			m.put(a, BigInteger.valueOf(wei));
		}
		return confirmed ? EthUiProbe.balances(m)
				: new EthBalances(m, m.keySet(), BigInteger.ONE, at);
	}

	private Dialog sendForm() throws Exception {
		put("senderChecked", new Event<>(true));
		Dialog form = ShadowDialog.getLatestDialog();
		assertNotNull(form);
		assertTrue(form.isShowing());
		assertNotNull(form.findViewById(R.id.eth_send_address));
		return form;
	}

	@Test
	public void aRefreshShowsInTheStatusLineAndNeverAsADialog() {
		long now = System.currentTimeMillis();
		detail().clock = () -> now;
		View card = card();
		MaterialButton refresh = card.findViewById(R.id.eth_btn_refresh);
		CharSequence label = refresh.getText();
		CharSequence spoken = refresh.getContentDescription();
		assertEquals(1, asked.starts);
		assertFalse(shown(card, R.id.eth_ux10_status_spinner));
		assertFalse(shown(card, R.id.eth_ux10_status_retry));
		Dialog before = ShadowDialog.getLatestDialog();

		refresh.performClick();
		WalletScreensRig.settle();
		assertEquals(1, asked.now);
		assertTrue(shown(card, R.id.eth_ux10_status_spinner));
		assertEquals(rig.app.getString(R.string.eth_wux_not_read_updating),
				text(card, R.id.eth_balance_status));
		assertTrue(refresh.isEnabled());
		assertEquals(label, refresh.getText());
		assertEquals(rig.app.getString(R.string.eth_ux10_refresh_running),
				String.valueOf(refresh.getContentDescription()));
		assertTrue(card.findViewById(R.id.eth_btn_receive).isEnabled());
		assertSame(before, ShadowDialog.getLatestDialog());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());

		refresh.performClick();
		refresh.performClick();
		WalletScreensRig.settle();
		assertEquals(1, asked.now);

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, EthBalances.none());
		asked.listener.onRefreshing(walletId, false);
		WalletScreensRig.settle();
		assertFalse(shown(card, R.id.eth_ux10_status_spinner));
		assertTrue(shown(card, R.id.eth_ux10_status_retry));
		assertEquals(rig.app.getString(
				R.string.eth_ux10_status_unread_failed),
				text(card, R.id.eth_balance_status));
		assertEquals(spoken, refresh.getContentDescription());
		assertSame(before, ShadowDialog.getLatestDialog());
		assertNull(ShadowToast.getLatestToast());

		card.findViewById(R.id.eth_ux10_status_retry).performClick();
		WalletScreensRig.settle();
		assertEquals(2, asked.now);
		assertTrue(shown(card, R.id.eth_ux10_status_spinner));
		assertFalse(shown(card, R.id.eth_ux10_status_retry));

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId, holding(5, true, 0));
		asked.listener.onRefreshing(walletId, false);
		WalletScreensRig.settle();
		assertFalse(shown(card, R.id.eth_ux10_status_spinner));
		assertFalse(shown(card, R.id.eth_ux10_status_retry));
		assertEquals(rig.app.getString(R.string.eth_balance_confirmed),
				text(card, R.id.eth_balance_status));
		int rows = vm.getShownAssets().getValue().size();
		assertTrue(rows >= 1);
		assertEquals(rows, ((ViewGroup) card.findViewById(
				R.id.eth_balance_rows)).getChildCount());

		asked.listener.onRefreshing(walletId, true);
		asked.listener.onPolled(walletId,
				holding(5, false, now - 5 * 60_000L));
		WalletScreensRig.settle();
		String five = rig.app.getResources().getQuantityString(
				R.plurals.vh_seen_minutes, 5, 5);
		assertEquals(rig.app.getString(R.string.eth_wux_last_known_updating,
				five), text(card, R.id.eth_balance_status));
		assertEquals(rows, ((ViewGroup) card.findViewById(
				R.id.eth_balance_rows)).getChildCount());
		asked.listener.onRefreshing(walletId, false);
		WalletScreensRig.settle();
		assertEquals(rig.app.getString(R.string.eth_ux10_status_failed, five),
				text(card, R.id.eth_balance_status));
		assertTrue(shown(card, R.id.eth_ux10_status_retry));
		assertEquals(rows, ((ViewGroup) card.findViewById(
				R.id.eth_balance_rows)).getChildCount());

		detail().clock = () -> now + 2 * 60_000L;
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(
				EthWalletDetailFragment.STATUS_TICK_MS));
		assertEquals(rig.app.getString(R.string.eth_ux10_status_failed,
				rig.app.getResources().getQuantityString(
						R.plurals.vh_seen_minutes, 7, 7)),
				text(card, R.id.eth_balance_status));
		assertSame(before, ShadowDialog.getLatestDialog());
		assertEquals(0, waiting.size());
	}

	@Test
	public void theReviewButtonShowsItsProgressAndAFailureStaysUnderIt()
			throws Exception {
		Dialog form = sendForm();
		MaterialButton primary = form.findViewById(R.id.vt_frame_primary);
		CharSequence label = primary.getText();
		View inline = form.findViewById(R.id.eth_ux10_inline);
		assertNotNull(inline);
		assertEquals(View.GONE, inline.getVisibility());
		((EditText) form.findViewById(R.id.eth_send_address)).setText(DEST);
		((EditText) form.findViewById(R.id.eth_send_amount)).setText("0.5");
		primary.performClick();
		WalletScreensRig.settle();
		assertEquals(1, waiting.size());
		assertFalse(primary.isEnabled());
		assertEquals(rig.app.getString(R.string.eth_ux10_checking_network),
				primary.getText().toString());
		assertNotNull(primary.getIcon());
		assertTrue(form.isShowing());
		assertSame(form, ShadowDialog.getLatestDialog());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		EthViewModel.Review pending = vm.getReview().getValue();
		assertNotNull(pending);
		assertTrue(pending.pending);

		put("review", new EthViewModel.Review(pending.request, walletId,
				EthViewModel.Review.Kind.SEND, false,
				R.string.eth_ux10_unreachable));
		assertTrue(primary.isEnabled());
		assertEquals(label, primary.getText());
		assertNull(primary.getIcon());
		assertEquals(View.VISIBLE, inline.getVisibility());
		assertEquals(rig.app.getString(R.string.eth_ux10_unreachable),
				text(inline, R.id.eth_ux10_inline_text));
		assertTrue(shown(inline, R.id.eth_ux10_inline_retry));
		assertTrue(shown(inline, R.id.eth_ux10_inline_link));
		assertEquals(rig.app.getString(R.string.eth_nodes_title),
				text(inline, R.id.eth_ux10_inline_link));
		assertSame(form, ShadowDialog.getLatestDialog());
		assertNull(ShadowToast.getLatestToast());
		assertNull(vm.getError().getValue());

		inline.findViewById(R.id.eth_ux10_inline_retry).performClick();
		WalletScreensRig.settle();
		assertEquals(2, waiting.size());
		assertFalse(primary.isEnabled());
		assertEquals(View.GONE, inline.getVisibility());
		EthViewModel.Review again = vm.getReview().getValue();
		assertNotNull(again);
		assertTrue(again.pending);
		assertTrue(again.request != pending.request);

		((EditText) form.findViewById(R.id.eth_send_amount)).setText("0.6");
		WalletScreensRig.settle();
		assertNull(vm.getReview().getValue());
		assertTrue(primary.isEnabled());
		assertEquals(label, primary.getText());
		while (!waiting.isEmpty()) waiting.poll().run();
		WalletScreensRig.settle();
		assertNull(vm.getReview().getValue());
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getConfirm().getValue());
		assertSame(form, ShadowDialog.getLatestDialog());

		primary.performClick();
		WalletScreensRig.settle();
		assertEquals(1, waiting.size());
		form.dismiss();
		WalletScreensRig.settle();
		assertNull(vm.getReview().getValue());
		while (!waiting.isEmpty()) waiting.poll().run();
		WalletScreensRig.settle();
		assertNull(vm.getPlan().getValue());
		assertNull(vm.getConfirm().getValue());
		assertSame(form, ShadowDialog.getLatestDialog());
	}

	@Test
	public void theSenderCheckShowsOnTheSendButtonAndFailsInTheCard()
			throws Exception {
		View card = card();
		MaterialButton send = card.findViewById(R.id.eth_btn_send);
		CharSequence label = send.getText();
		Dialog before = ShadowDialog.getLatestDialog();
		send.performClick();
		WalletScreensRig.settle();
		assertEquals(1, waiting.size());
		assertFalse(send.isEnabled());
		assertEquals(rig.app.getString(R.string.eth_ux10_checking_nodes),
				send.getText().toString());
		assertSame(before, ShadowDialog.getLatestDialog());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		EthViewModel.Work w = vm.getSender().getValue();
		assertNotNull(w);

		put("sender", new EthViewModel.Work(w.request, walletId, false,
				R.string.eth_error_send_node));
		assertTrue(send.isEnabled());
		assertEquals(label, send.getText());
		assertTrue(shown(card, R.id.eth_ux10_inline));
		assertEquals(rig.app.getString(R.string.eth_error_send_node),
				text(card, R.id.eth_ux10_inline_text));
		assertFalse(shown(card, R.id.eth_ux10_inline_retry));
		assertEquals(rig.app.getString(R.string.eth_nodes_title),
				text(card, R.id.eth_ux10_inline_link));
		assertSame(before, ShadowDialog.getLatestDialog());

		put("sender", new EthViewModel.Work(w.request, walletId, false,
				R.string.eth_ux10_unreachable));
		assertTrue(shown(card, R.id.eth_ux10_inline_retry));
		card.findViewById(R.id.eth_ux10_inline_retry).performClick();
		WalletScreensRig.settle();
		assertEquals(2, waiting.size());
		assertFalse(send.isEnabled());
		assertFalse(shown(card, R.id.eth_ux10_inline));

		put("sender", null);
		assertTrue(send.isEnabled());
		assertEquals(label, send.getText());
	}

	@Test
	public void aNodeErrorIsShownInTheCardWithTheWayToTheNodeSettings()
			throws Exception {
		View card = card();
		Dialog before = ShadowDialog.getLatestDialog();
		put("error", new Event<>(R.string.eth_error_send_node));
		assertSame(before, ShadowDialog.getLatestDialog());
		assertTrue(shown(card, R.id.eth_ux10_inline));
		assertEquals(rig.app.getString(R.string.eth_error_send_node),
				text(card, R.id.eth_ux10_inline_text));
		assertEquals(rig.app.getString(R.string.eth_nodes_title),
				text(card, R.id.eth_ux10_inline_link));
		card.findViewById(R.id.eth_ux10_inline_link).performClick();
		WalletScreensRig.settle();
		Dialog nodes = ShadowDialog.getLatestDialog();
		assertNotSame(before, nodes);
		assertTrue(nodes.isShowing());
		nodes.dismiss();

		put("review", new EthViewModel.Review(9L, walletId,
				EthViewModel.Review.Kind.SPEED_UP, true, 0));
		assertEquals(rig.app.getString(R.string.eth_ux10_checking_network),
				text(card, R.id.eth_ux10_inline_text));
		assertTrue(shown(card, R.id.eth_ux10_inline_spinner));
		put("review", new EthViewModel.Review(9L, walletId,
				EthViewModel.Review.Kind.SPEED_UP, false,
				R.string.eth_error_generic));
		assertEquals(rig.app.getString(R.string.eth_error_generic),
				text(card, R.id.eth_ux10_inline_text));
		assertFalse(shown(card, R.id.eth_ux10_inline_spinner));
		put("review", null);
		assertFalse(shown(card, R.id.eth_ux10_inline));
	}

	@Test
	public void aReviewNobodyWaitsForIsNotShown() throws Exception {
		Dialog before = ShadowDialog.getLatestDialog();
		put("plan", new Event<>(EthFlowLanesTest.planOf(walletId)));
		assertSame(before, ShadowDialog.getLatestDialog());

		Dialog form = sendForm();
		MaterialButton primary = form.findViewById(R.id.vt_frame_primary);
		((EditText) form.findViewById(R.id.eth_send_address)).setText(DEST);
		((EditText) form.findViewById(R.id.eth_send_amount)).setText("0.5");
		primary.performClick();
		WalletScreensRig.settle();
		((EditText) form.findViewById(R.id.eth_send_amount)).setText("0.6");
		WalletScreensRig.settle();
		put("plan", new Event<>(EthFlowLanesTest.planOf(walletId)));
		assertSame(form, ShadowDialog.getLatestDialog());

		primary.performClick();
		WalletScreensRig.settle();
		put("review", null);
		put("plan", new Event<>(EthFlowLanesTest.planOf(walletId)));
		Dialog review = ShadowDialog.getLatestDialog();
		assertNotSame(form, review);
		assertTrue(review.isShowing());
		assertTrue(form.isShowing());
		assertTrue(primary.isEnabled());
	}

	@Test
	public void sendingIsAScreenStateThatCannotBeLeft() throws Exception {
		Dialog before = ShadowDialog.getLatestDialog();
		put("sending", true);
		Dialog sending = ShadowDialog.getLatestDialog();
		assertNotSame(before, sending);
		assertTrue(sending.isShowing());
		assertFalse(shadowOf(sending).isCancelable());
		assertTrue(SecureDialogs.isProtected(sending.getWindow()));
		assertEquals(rig.app.getString(R.string.uw_btc_signing),
				((TextView) sending.findViewById(R.id.vt_progress_label))
						.getText().toString());
		assertEquals(Boolean.FALSE, vm.getBusy().getValue());
		put("sending", true);
		assertSame(sending, ShadowDialog.getLatestDialog());
		put("sending", false);
		assertFalse(sending.isShowing());
	}
}
