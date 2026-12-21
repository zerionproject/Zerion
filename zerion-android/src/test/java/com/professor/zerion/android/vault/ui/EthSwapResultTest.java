package com.professor.zerion.android.vault.ui;

import android.content.ClipboardManager;
import android.content.Context;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.btc.BtcDepositPlans;
import com.professor.zerion.android.vault.wallet.swap.SwapAddressKit;
import com.professor.zerion.android.vault.wallet.swap.SwapChain;
import com.professor.zerion.android.vault.wallet.swap.SwapJournal;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapTestKit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class EthSwapResultTest {

	private static final String UI = "src/main/java/com/professor/zerion/"
			+ "android/vault/ui/";

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}

	private static String allText(View v) {
		StringBuilder sb = new StringBuilder();
		collect(v, sb);
		return sb.toString();
	}

	private static void collect(View v, StringBuilder sb) {
		if (v.getVisibility() != View.VISIBLE) return;
		if (v instanceof TextView) {
			sb.append(((TextView) v).getText()).append('\n');
		}
		if (v instanceof ViewGroup) {
			ViewGroup g = (ViewGroup) v;
			for (int i = 0; i < g.getChildCount(); i++) {
				collect(g.getChildAt(i), sb);
			}
		}
	}

	private static VaultViewModel.BtcSwapReview bitcoinReview()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		ThorSwapService.BitcoinReview b = kit.service.quoteBitcoin(
				kit.bitcoinToOutside("DOGE.DOGE",
						SwapAddressKit.sample(SwapChain.DOGE)));
		return new VaultViewModel.BtcSwapReview(b, BtcDepositPlans.plan(
				b.swap.vault, 1_000_000L, 2_000L, b.memoBytes(),
				b.swap.fingerprint()));
	}

	@Test
	public void aSentSwapFromEthereumShowsWhatWasPaidAndWhereItPaysOut()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit();
		ThorSwapService.Review r = kit.service.quote(kit.ethToUsdt());
		kit.moveOn();
		ThorSwapService.Sent s = kit.service.confirm(r,
				ThorSwapTestKit.CREDENTIAL.clone(), null);
		FragmentActivity a = host();
		EthSwapScreens.Outcome o = EthSwapScreens.outcome(a, s, r);
		assertEquals(a.getString(R.string.eth_result_sent), o.title);
		assertEquals(Collections.singletonList(a.getString(
				R.string.eth_result_sent_body)), o.lines);
		assertTrue(o.payment);
		assertEquals(s.record.createdAt, o.at);
		assertEquals("Amount paid", o.amountLabel);
		assertEquals("0.1 ETH", o.amount);
		assertEquals(a.getString(R.string.eth_swap_review_network_total),
				o.feeLabel);
		assertEquals(EthText.amount(WalletBalanceCache.Asset.ETH,
				r.plan.feeCap()), o.fee);
		assertEquals(s.result.txHashes().size(), o.ids.size());
		assertFalse(o.ids.isEmpty());
		assertEquals(EthText.hash(s.result.txHashes().get(0)), o.ids.get(0));
		assertEquals(66, o.ids.get(0).length());
		assertEquals(a.getString(R.string.eth_swap_asset_on_chain, "USDT",
				"Ethereum"), o.asset);
		assertEquals(r.swap.destination, o.address);
		assertEquals(r.swap.to, o.to);
		assertEquals(EthSwapScreens.ABOUT + EthSwapScreens.amount(
				s.record.to, s.record.expectedOut), o.receive);
		assertTrue(o.receive, o.receive.endsWith(" USDT"));

		VaultSecureScreen screen = EthSwapScreens.openResult(a, o);
		screen.dialog.show();
		idle();
		View root = screen.root;
		assertTrue(SecureDialogs.isProtected(screen.dialog.getWindow()));
		assertEquals(o.title, ((TextView) root.findViewById(
				R.id.vt_frame_title)).getText().toString());
		assertEquals(a.getString(R.string.eth_asset_name), ((TextView)
				root.findViewById(R.id.xr_frame_pill)).getText().toString());
		String text = allText(root);
		for (String line : o.lines) assertTrue(text, text.contains(line));
		assertTrue(text, text.contains(a.getString(
				R.string.wallet_xmr_tx_date)));
		assertTrue(text, text.contains("Amount paid\n0.1 ETH"));
		assertTrue(text, text.contains(o.feeLabel + "\n" + o.fee));
		assertTrue(text, text.contains(a.getString(R.string.wallet_tx_id_label)));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_receive_about) + "\nUSDT\nUSDT\nEthereum"
				+ EthSwapNames.GAP + "ERC-20\n" + o.receive + "\n"));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_recipient) + "\n" + o.address));
		assertEquals(EthSwapNames.spoken(a, r.swap.to), root.findViewById(
				R.id.eth_swap_result_asset).getContentDescription()
				.toString());
		ViewGroup ids = root.findViewById(R.id.eth_swap_result_ids);
		assertEquals(o.ids.size(), ids.getChildCount());
		TextView id = ids.getChildAt(0).findViewById(R.id.wtx_row_value);
		assertEquals(o.ids.get(0), id.getText().toString());
		assertEquals(android.text.TextUtils.TruncateAt.MIDDLE,
				id.getEllipsize());
		View copy = ids.getChildAt(0).findViewById(R.id.wtx_row_copy);
		assertNotNull(copy.getContentDescription());
		float density = a.getResources().getDisplayMetrics().density;
		assertEquals((int) (48 * density), copy.getLayoutParams().width);
		assertEquals((int) (48 * density), copy.getLayoutParams().height);
		copy.performClick();
		idle();
		ClipboardManager cm = (ClipboardManager) a.getSystemService(
				Context.CLIPBOARD_SERVICE);
		assertEquals(o.ids.get(0), cm.getPrimaryClip().getItemAt(0).getText()
				.toString());
		assertEquals(a.getString(R.string.wallet_tx_id_copied),
				ShadowToast.getTextOfLatestToast());
		assertEquals(View.GONE, root.findViewById(R.id.vt_frame_secondary)
				.getVisibility());
		TextView done = root.findViewById(R.id.vt_frame_primary);
		assertEquals("Done", done.getText().toString());
		done.performClick();
		idle();
		assertFalse(screen.dialog.isShowing());

		int[] asked = {0};
		VaultSecureScreen linked = EthSwapScreens.openResult(a, o,
				() -> asked[0]++);
		linked.dialog.show();
		idle();
		TextView history = linked.root.findViewById(R.id.vt_frame_secondary);
		assertEquals(View.VISIBLE, history.getVisibility());
		assertEquals(a.getString(R.string.eth_sw9_history),
				history.getText().toString());
		history.performClick();
		idle();
		assertEquals(1, asked[0]);
		assertFalse(linked.dialog.isShowing());

		EthSwapScreens.Outcome bare = EthSwapScreens.outcome(a, s, null);
		assertNull(bare.feeLabel);
		assertNull(bare.fee);
		SwapJournal.Record rec = s.record;
		assertTrue(EthSwapScreens.reviewed(r, rec));
		assertFalse(EthSwapScreens.reviewed(r, new SwapJournal.Record(rec.id,
				rec.createdAt, rec.fromWalletId, rec.toWalletId, rec.from,
				rec.to, rec.amountNative.add(BigInteger.ONE), rec.expectedOut,
				rec.minimumOut, rec.destination, rec.memo, rec.vault,
				rec.expiry, rec.depositHashes, rec.stage, rec.outHash)));
		assertFalse(EthSwapScreens.reviewed(r, new SwapJournal.Record(rec.id,
				rec.createdAt, rec.fromWalletId, rec.toWalletId, rec.from,
				rec.to, rec.amountNative, rec.expectedOut, rec.minimumOut,
				rec.destination + "0", rec.memo, rec.vault, rec.expiry,
				rec.depositHashes, rec.stage, rec.outHash)));
	}

	@Test
	public void aSwapFromBitcoinShowsItsResultPerOutcome() throws Exception {
		VaultViewModel.BtcSwapReview r = bitcoinReview();
		FragmentActivity a = host();
		String paid = EthSwapScreens.amount(ThorAsset.BTC,
				BigInteger.valueOf(1_000_000L));
		String fee = EthSwapScreens.amount(ThorAsset.BTC,
				BigInteger.valueOf(2_000L));

		EthSwapScreens.Outcome sent = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.SENT, "abcd", null), r,
				"Holiday", 1_700_000_000_000L);
		assertEquals(a.getString(R.string.eth_swap_stage_sent), sent.title);
		assertEquals(Collections.singletonList(a.getString(
				R.string.eth_sw9_deposit_sent_kept, "Holiday")), sent.lines);
		assertTrue(sent.payment);
		assertEquals(1_700_000_000_000L, sent.at);
		assertEquals("Amount paid", sent.amountLabel);
		assertEquals(paid, sent.amount);
		assertEquals(a.getString(R.string.wallet_send_fee_label),
				sent.feeLabel);
		assertEquals(fee, sent.fee);
		assertEquals(Collections.singletonList("abcd"), sent.ids);
		assertEquals(EthSwapScreens.assetLabel(a, r.swap.swap.to), sent.asset);
		assertTrue(sent.asset, sent.asset.startsWith("DOGE "));
		assertEquals(r.swap.swap.destination, sent.address);
		assertEquals(r.swap.swap.to, sent.to);
		assertEquals(EthSwapScreens.ABOUT + EthSwapScreens.amount(
				r.swap.swap.to, r.swap.swap.expectedOut(),
				r.swap.checked.shownDecimals), sent.receive);
		VaultSecureScreen screen = EthSwapScreens.openResult(a, sent);
		screen.dialog.show();
		idle();
		String text = allText(screen.root);
		assertTrue(text, text.contains(sent.lines.get(0)));
		assertTrue(text, text.contains("Amount paid\n" + paid));
		assertTrue(text, text.contains(sent.feeLabel + "\n" + fee));
		assertTrue(text, text.contains("abcd"));
		assertTrue(text, text.contains(sent.address));
		assertTrue(text, text.contains(a.getString(
				R.string.eth_sw9_receive_about) + "\nDOGE\nDOGE\nDogecoin\n"
				+ sent.receive + "\n"));
		assertEquals(a.getString(R.string.wallet_asset_bitcoin), ((TextView)
				screen.root.findViewById(R.id.xr_frame_pill)).getText()
				.toString());
		screen.dialog.dismiss();

		EthSwapScreens.Outcome noted = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.SENT, "abcd", "Note."), r,
				null, 1L);
		assertEquals(Arrays.asList(a.getString(R.string.eth_sw9_deposit_sent),
				"Note."), noted.lines);

		EthSwapScreens.Outcome unsure = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.UNCERTAIN, null, null), r,
				null, 1L);
		assertEquals(a.getString(R.string.uw_btc_send_uncertain_title),
				unsure.title);
		assertEquals(Collections.singletonList(a.getString(
				R.string.wallet_send_uncertain)), unsure.lines);
		assertTrue(unsure.payment);
		assertEquals("Amount", unsure.amountLabel);
		assertEquals(Collections.singletonList(r.txid), unsure.ids);
		EthSwapScreens.Outcome refusedLater = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.UNCERTAIN, null, "Told."),
				r, null, 1L);
		assertEquals(Collections.singletonList("Told."), refusedLater.lines);

		EthSwapScreens.Outcome failed = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.FAILED, null, null), r,
				null, 1L);
		assertEquals(a.getString(R.string.uw_btc_send_failed_title),
				failed.title);
		assertEquals(Collections.singletonList(a.getString(
				R.string.wallet_send_failed)), failed.lines);
		assertFalse(failed.payment);
		assertTrue(failed.ids.isEmpty());
		VaultSecureScreen none = EthSwapScreens.openResult(a, failed);
		none.dialog.show();
		idle();
		assertEquals(View.GONE, none.root.findViewById(
				R.id.eth_swap_result_card).getVisibility());
		assertTrue(allText(none.root).contains(failed.lines.get(0)));
		assertFalse(allText(none.root).contains(paid));
		none.dialog.dismiss();
		VaultSecureScreen unlinked = EthSwapScreens.openResult(a, failed,
				() -> {
				});
		assertEquals(View.GONE, unlinked.root.findViewById(
				R.id.vt_frame_secondary).getVisibility());
		assertEquals(Collections.singletonList("Why."), EthSwapScreens.outcome(
				a, new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.FAILED, null, "Why."), r,
				null, 1L).lines);

		EthSwapScreens.Outcome lost = EthSwapScreens.outcome(a,
				new VaultViewModel.BtcSendOutcome(
						VaultViewModel.BtcSendOutcome.SENT, "abcd", null), null,
				null, 1L);
		assertFalse(lost.payment);
		assertEquals(Collections.singletonList("abcd"), lost.ids);

		assertTrue(EthSwapScreens.showsResult(new VaultViewModel.BtcSendOutcome(
				VaultViewModel.BtcSendOutcome.SENT, null, null)));
		assertTrue(EthSwapScreens.showsResult(new VaultViewModel.BtcSendOutcome(
				VaultViewModel.BtcSendOutcome.UNCERTAIN, null, null)));
		assertTrue(EthSwapScreens.showsResult(new VaultViewModel.BtcSendOutcome(
				VaultViewModel.BtcSendOutcome.FAILED, null, null)));
		assertFalse(EthSwapScreens.showsResult(new VaultViewModel.BtcSendOutcome(
				VaultViewModel.BtcSendOutcome.DENIED, null, null)));
		assertFalse(EthSwapScreens.showsResult(new VaultViewModel.BtcSendOutcome(
				VaultViewModel.BtcSendOutcome.BUSY, null, null)));
	}

	private static String body(String s, String signature) {
		int i = s.indexOf(signature);
		assertTrue(signature, i >= 0);
		int open = s.indexOf('{', s.indexOf(')', i));
		int depth = 0;
		for (int k = open; k < s.length(); k++) {
			char c = s.charAt(k);
			if (c == '{') depth++;
			if (c == '}' && --depth == 0) return s.substring(open, k + 1);
		}
		throw new AssertionError("unbalanced");
	}

	private static VaultViewModel.BtcSwapReview reviewOf(
			ThorSwapService.BitcoinReview b) throws Exception {
		return new VaultViewModel.BtcSwapReview(b, BtcDepositPlans.plan(
				b.swap.vault, 1_000_000L, 2_000L, b.memoBytes(),
				b.swap.fingerprint()));
	}

	@Test
	public void aBitcoinReviewNamesItsOwnRecipientAndTheWalletThatKeepsIt()
			throws Exception {
		ThorSwapTestKit kit = new ThorSwapTestKit().wide();
		String own = kit.rig.walletId();
		VaultViewModel.SwapTarget other =
				new VaultViewModel.SwapTarget("other", "Other", false);
		List<VaultViewModel.SwapTarget> targets = Arrays.asList(other,
				new VaultViewModel.SwapTarget(own, "Savings", false));
		assertEquals("Other", EthSwapScreens.targetName("other", targets));
		assertEquals("Savings", EthSwapScreens.targetName(own, targets));
		assertNull(EthSwapScreens.targetName(null, targets));
		assertNull(EthSwapScreens.targetName("gone", targets));

		VaultViewModel.BtcSwapReview kept = reviewOf(kit.service.quoteBitcoin(
				kit.bitcoinToOutside("DOGE.DOGE",
						SwapAddressKit.sample(SwapChain.DOGE))));
		assertTrue(kept.swap.swap.outside());
		assertEquals(own, kept.swap.journalWalletId);
		assertNull(EthSwapScreens.recipientName(kept, targets));
		assertEquals("Savings", EthSwapScreens.keptIn(kept, targets));
		assertNull(EthSwapScreens.keptIn(kept,
				Collections.singletonList(other)));
		assertNull(EthSwapScreens.keptIn(null, targets));

		kit.moveOn();
		VaultViewModel.BtcSwapReview held = reviewOf(kit.service.quoteBitcoin(
				new ThorSwapService.BitcoinRequest(ThorSwapTestKit.BTC_WALLET,
						1_000_000L, own, ThorAsset.ETH, 100).withChecked(
						kit.checked(own))));
		assertFalse(held.swap.swap.outside());
		assertEquals(own, held.swap.swap.toWalletId);
		assertEquals("Savings", EthSwapScreens.recipientName(held, targets));
		assertNull(EthSwapScreens.recipientName(held,
				Collections.singletonList(other)));
		assertNull(EthSwapScreens.keptIn(held, targets));

		String btc = new String(Files.readAllBytes(Paths.get(UI
				+ "VaultWalletFragment.java")), StandardCharsets.UTF_8);
		assertFalse(btc.contains("swapRecipient"));
		assertFalse(btc.contains("swapKeptIn"));
		assertTrue(body(btc, "private void showSwapReview(").contains(
				"EthSwapScreens.recipientName(r, swapTargets),"));
		assertTrue(body(btc, "private void onSwapOutcome(").contains(
				"EthSwapScreens.keptIn(confirmed, swapTargets),"));
		assertTrue(body(btc, "private void openSwapForm(").contains(
				"swapTargets = targets;"));
	}

	@Test
	public void bothWalletScreensOpenTheResultScreenAndNoPlainDialog()
			throws Exception {
		String eth = body(new String(Files.readAllBytes(Paths.get(UI
				+ "EthWalletDetailFragment.java")), StandardCharsets.UTF_8),
				"private void showSwapResult(");
		String btc = body(new String(Files.readAllBytes(Paths.get(UI
				+ "VaultWalletFragment.java")), StandardCharsets.UTF_8),
				"private void onSwapOutcome(");
		for (String shown : new String[] {eth, btc}) {
			assertTrue(shown.contains("track(EthSwapScreens.openResult("));
			assertFalse(shown.contains("SecureAlertDialogBuilder"));
		}
		assertTrue(eth.contains("viewModel.refresh(walletId)"));
		assertTrue(eth.contains("EthSwapScreens.outcome(requireContext(), s, "
				+ "confirmed)"));
		assertTrue(btc.contains("EthSwapScreens.outcome(requireContext(), o, "
				+ "confirmed,"));
		assertTrue(body(new String(Files.readAllBytes(Paths.get(UI
				+ "EthWalletDetailFragment.java")), StandardCharsets.UTF_8),
				"private void showSwapReview(").contains("swapConfirmed = r;"));
		assertTrue(body(new String(Files.readAllBytes(Paths.get(UI
				+ "VaultWalletFragment.java")), StandardCharsets.UTF_8),
				"private void showSwapReview(").contains("swapConfirmed = r;"));
		assertTrue(btc.contains("swapSending = false"));
		assertTrue(btc.contains("if (!viewModel.walletSessionValid()) "
				+ "leaveSection();"));
	}
}
