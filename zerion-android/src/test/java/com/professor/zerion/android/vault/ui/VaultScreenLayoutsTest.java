package com.professor.zerion.android.vault.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.xmr.XmrNodeConfig;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.fragment.app.FragmentActivity;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class VaultScreenLayoutsTest {

	private static FragmentActivity host() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	private static View inflate(FragmentActivity a, int layout) {
		return LayoutInflater.from(a).inflate(layout, new FrameLayout(a),
				false);
	}

	private static int indexIn(ViewGroup parent, View child) {
		View direct = child;
		while (direct.getParent() != parent) {
			direct = (View) direct.getParent();
		}
		return parent.indexOfChild(direct);
	}

	@Test
	public void theVaultHomeHasTilesWalletRowsAndAnAddButton() {
		View v = inflate(host(), R.layout.fragment_vault_dashboard);
		int[] ids = {R.id.vt_home_autolock, R.id.vt_home_add,
				R.id.notes_card, R.id.gallery_card, R.id.documents_card,
				R.id.passwords_card, R.id.bookmarks_card, R.id.notes_count,
				R.id.images_count, R.id.docs_count, R.id.vt_passwords_count,
				R.id.bookmarks_count, R.id.vh_wallet_rows,
				R.id.vh_wallets_add};
		for (int id : ids) assertNotNull(v.findViewById(id));
		assertNotNull(v.findViewById(R.id.vt_home_add)
				.getContentDescription());
		assertNotNull(v.findViewById(R.id.vh_wallets_add)
				.getContentDescription());
		FragmentActivity a = host();
		for (VaultHomeWallets.Row row : VaultHomeWallets.closed()) {
			View r = inflate(a, R.layout.vh_row_wallet);
			VaultDashboardFragment.bindWalletRow(r, row, 0);
			assertTrue(r.isClickable());
			assertEquals(View.GONE,
					r.findViewById(R.id.vh_wallet_balance).getVisibility());
			assertEquals(View.GONE,
					r.findViewById(R.id.vh_wallet_fiat).getVisibility());
			assertEquals(a.getString(R.string.uw_home_wallet_locked),
					((TextView) r.findViewById(R.id.vh_wallet_line)).getText()
							.toString());
		}
	}

	@Test
	public void theBitcoinPageKeepsEveryActionAndOffersTheBackup() {
		View v = inflate(host(), R.layout.fragment_vault_wallet);
		int[] ids = {R.id.wallet_back, R.id.wallet_settings, R.id.btn_receive,
				R.id.btn_send, R.id.btn_scan, R.id.btn_refresh,
				R.id.balance_value, R.id.balance_fiat,
				R.id.wallet_sync_status, R.id.wallet_status_row,
				R.id.history_container, R.id.history_empty, R.id.fab_add,
				R.id.vt_wallet_network, R.id.vt_wallet_backup_card};
		for (int id : ids) assertNotNull(v.findViewById(id));
		assertTrue(v.findViewById(R.id.btn_receive) instanceof Button);
		assertTrue(v.findViewById(R.id.btn_send) instanceof Button);
		assertTrue(v.findViewById(R.id.vt_wallet_backup_card).isClickable());
	}

	@Test
	public void theMoneroPageKeepsEveryActionAndTheBackupBanner() {
		View v = inflate(host(), R.layout.fragment_xmr_detail);
		int[] ids = {R.id.xmr_back, R.id.xmr_settings, R.id.xmr_btn_receive,
				R.id.xmr_btn_send, R.id.xmr_btn_refresh,
				R.id.xmr_balance_value, R.id.xmr_unlocked_value,
				R.id.xmr_sync_status, R.id.xmr_backup_notice,
				R.id.xmr_history_container, R.id.xmr_history_empty,
				R.id.vt_xmr_network};
		for (int id : ids) assertNotNull(v.findViewById(id));
		assertEquals(View.GONE,
				v.findViewById(R.id.xmr_backup_notice).getVisibility());
		assertEquals(View.GONE,
				v.findViewById(R.id.xmr_unlocked_value).getVisibility());
	}

	@Test
	public void theNetworkLineSaysTorOnlyForTorRouting() {
		assertEquals(R.string.vt_network_btc_tor,
				VaultWalletFragment.networkLineFor(VaultViewModel.ROUTING_TOR));
		assertEquals(R.string.vt_network_btc_tor,
				VaultWalletFragment.networkLineFor(null));
		assertEquals(R.string.vt_network_btc_direct,
				VaultWalletFragment.networkLineFor(
						VaultViewModel.ROUTING_DIRECT));
		assertEquals(R.string.vt_network_btc_local,
				VaultWalletFragment.networkLineFor(
						VaultViewModel.ROUTING_LOCAL));
		assertEquals(R.string.vt_network_xmr_direct,
				XmrWalletDetailFragment.networkLineFor(
						XmrNodeConfig.Mode.DIRECT));
		assertEquals(R.string.vt_network_xmr_tor,
				XmrWalletDetailFragment.networkLineFor(
						XmrNodeConfig.Mode.VETTED));
		assertEquals(R.string.vt_network_xmr_tor,
				XmrWalletDetailFragment.networkLineFor(XmrNodeConfig.Mode.OWN));
		assertEquals(R.string.vt_network_xmr_tor,
				XmrWalletDetailFragment.networkLineFor(
						XmrNodeConfig.Mode.CUSTOM));
		assertEquals(R.string.wallet_asset_monero,
				XmrWalletDetailFragment.networkLineFor(null));
		FragmentActivity a = host();
		assertFalse(a.getString(R.string.vt_network_btc_direct)
				.contains("Tor"));
		assertFalse(a.getString(R.string.vt_network_btc_local)
				.contains("Tor"));
	}

	@Test
	public void pendingIsWhatIsNotYetAvailable() {
		assertEquals(250L, XmrWalletDetailFragment.pendingAtomic(1000L, 750L));
		assertEquals(0L, XmrWalletDetailFragment.pendingAtomic(750L, 750L));
		assertEquals(0L, XmrWalletDetailFragment.pendingAtomic(10L, 750L));
	}

	@Test
	public void theReceiveScreenNamesTheAddressNumberAndItsLabel() {
		FragmentActivity a = host();
		assertEquals("Address #3", XmrWalletDetailFragment.receiveNumber(
				a.getResources(), 3, null));
		assertEquals("Address #3", XmrWalletDetailFragment.receiveNumber(
				a.getResources(), 3, "  "));
		assertEquals("Address #4, Shop", XmrWalletDetailFragment
				.receiveNumber(a.getResources(), 4, "Shop"));
		View v = inflate(a, R.layout.vt_screen_xmr_receive);
		int[] ids = {R.id.vt_receive_back, R.id.vt_receive_qr,
				R.id.vt_receive_number, R.id.vt_receive_address,
				R.id.vt_receive_copy, R.id.vt_receive_share,
				R.id.vt_receive_new, R.id.vt_receive_previous,
				R.id.xr_receive_pill, R.id.xr_receive_label,
				R.id.xr_receive_label_layout};
		for (int id : ids) assertNotNull(v.findViewById(id));
	}

	@Test
	public void theSendScreensKeepTheirViews() {
		FragmentActivity a = host();
		ViewGroup frame = (ViewGroup) inflate(a, R.layout.vt_screen_send_frame);
		ViewGroup content = frame.findViewById(R.id.vt_frame_content);
		View form = LayoutInflater.from(a).inflate(R.layout.dialog_xmr_send,
				content, false);
		content.addView(form);
		int[] formIds = {R.id.xr_frame_pill, R.id.xmr_til_address,
				R.id.xmr_send_address, R.id.xmr_til_amount,
				R.id.xmr_send_amount, R.id.xmr_send_equiv,
				R.id.xmr_send_unit_toggle, R.id.xmr_send_paste,
				R.id.xmr_pct_10, R.id.xmr_pct_25, R.id.xmr_pct_50,
				R.id.xr_send_max, R.id.xr_send_type,
				R.id.xmr_priority_toggle, R.id.xmr_prio_low,
				R.id.xmr_prio_normal, R.id.xmr_prio_high,
				R.id.vt_frame_back, R.id.vt_frame_primary,
				R.id.vt_frame_secondary};
		for (int id : formIds) assertNotNull(frame.findViewById(id));

		View review = inflate(a, R.layout.dialog_xmr_send_review);
		int[] reviewIds = {R.id.review_amount, R.id.review_to,
				R.id.review_type, R.id.review_fee, R.id.review_total,
				R.id.review_from, R.id.review_multi, R.id.review_password,
				R.id.review_til_password, R.id.review_authorize_hint,
				R.id.xr_review_priority, R.id.xr_review_priority_row,
				R.id.xr_review_total_row, R.id.xr_review_password_card,
				R.id.xr_review_all_note, R.id.xr_review_build_note};
		for (int id : reviewIds) assertNotNull(review.findViewById(id));
		assertEquals(View.VISIBLE, review.findViewById(
				R.id.review_til_password).getVisibility());
		assertTrue(((TextView) review.findViewById(R.id.review_password))
				.getInputType() != 0);

		View result = inflate(a, R.layout.wtx_sent);
		int[] resultIds = {R.id.wtx_sent_badge, R.id.wtx_sent_headline,
				R.id.wtx_sent_amount, R.id.wtx_sent_next,
				R.id.wtx_sent_notes, R.id.wtx_sent_card, R.id.wtx_sent_rows,
				R.id.wtx_sent_secondary};
		for (int id : resultIds) assertNotNull(result.findViewById(id));
		assertEquals(View.GONE, result.findViewById(
				R.id.wtx_sent_secondary).getVisibility());
		assertNotNull(inflate(a, R.layout.vt_row_send_status)
				.findViewById(R.id.vt_status_value));
		View txid = inflate(a, R.layout.wtx_row_copy);
		assertNotNull(txid.findViewById(R.id.wtx_row_value));
		assertFalse(txid.findViewById(R.id.wtx_row_copy)
				.getContentDescription().toString().isEmpty());
		assertNotNull(inflate(a, R.layout.vt_screen_send_progress)
				.findViewById(R.id.vt_progress_label));
	}

	@Test
	public void theNoteEditorPutsThePasswordCardAfterTheText() {
		View v = inflate(host(), R.layout.fragment_secure_note);
		View title = v.findViewById(R.id.note_title_layout);
		View text = v.findViewById(R.id.note_content_input);
		View card = v.findViewById(R.id.lock_note_card);
		View password = v.findViewById(R.id.note_password_layout);
		View confirm = v.findViewById(R.id.note_password_confirm_layout);
		ViewGroup column = (ViewGroup) title.getParent();
		assertTrue(indexIn(column, title) < indexIn(column, text));
		assertTrue(indexIn(column, text) < indexIn(column, card));
		assertTrue(indexIn(column, card) < indexIn(column, password));
		assertTrue(indexIn(column, password) < indexIn(column, confirm));
		assertNotNull(v.findViewById(R.id.save_note_fab));
	}

	@Test
	public void theListsHaveTheirChipsAndCountLines() {
		FragmentActivity a = host();
		View notes = inflate(a, R.layout.fragment_vault_list);
		int[] noteIds = {R.id.vault_search_input, R.id.vt_notes_count,
				R.id.vt_sort_recent, R.id.vt_sort_name, R.id.vault_list,
				R.id.vault_fab};
		for (int id : noteIds) assertNotNull(notes.findViewById(id));
		View row = inflate(a, R.layout.item_vault_entry);
		assertEquals(View.GONE,
				row.findViewById(R.id.lock_icon).getVisibility());
		assertNotNull(row.findViewById(R.id.item_subtitle));
		View gallery = inflate(a, R.layout.fragment_vault_gallery);
		int[] galleryIds = {R.id.vt_gallery_all, R.id.vt_gallery_photos,
				R.id.vt_gallery_videos, R.id.vt_gallery_count,
				R.id.gallery_grid, R.id.fab_add};
		for (int id : galleryIds) assertNotNull(gallery.findViewById(id));
		View doc = inflate(a, R.layout.item_vault_document);
		int[] docIds = {R.id.document_card, R.id.document_icon,
				R.id.document_title, R.id.document_size, R.id.document_date};
		for (int id : docIds) assertNotNull(doc.findViewById(id));
		assertEquals("PDF, 240 KB",
				a.getString(R.string.vt_doc_type_size, "PDF", "240 KB"));
	}
}
