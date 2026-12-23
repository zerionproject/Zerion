package com.professor.zerion.android.vault.ui;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.xmr.XmrTxInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class XmrLockedPaymentViewTest {

	private static final String TXID =
			"4a5e1e4baab89f3a32518a88c31bc87f618f76673e2cc77ab2127b7afdeda33b";
	private static final long NOW = 1_765_800_000L;

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private static XmrTxInfo incoming(long confirmations, String unlock) {
		XmrTxInfo tx = XmrTxInfo.parse(TXID + ",0,1500000000000,0,3200000,"
				+ "1700000000," + confirmations + "," + unlock + ",0,0");
		if (tx == null) throw new AssertionError();
		return tx;
	}

	@Test
	public void aPaymentLockedBySenderIsNotLabelledConfirmed() {
		WalletTxView v = XmrTxViews.of(ctx, incoming(12, "3200100"), NOW);
		String locked = ctx.getString(R.string.rem12_xmr_tx_locked);
		String confirmed =
				ctx.getString(R.string.wallet_xmr_tx_state_confirmed);
		assertEquals(locked, v.status);
		assertEquals(locked, v.pill);
		assertEquals(locked, v.listStatus);
		assertNotEquals(confirmed, v.status);
		assertEquals(WalletTxView.Tone.WARN, v.statusTone);
		assertEquals(WalletTxView.Tone.WARN, v.pillTone);
		assertTrue(v.notes.contains(
				ctx.getString(R.string.rem12_xmr_tx_locked_note)));
		assertEquals("12", v.confirmations);
		assertEquals("3200000", v.block);
		assertEquals("+1.5000 XMR", v.headline);
	}

	@Test
	public void aClockLockAheadShowsLockedAndAPassedOneShowsConfirmed() {
		WalletTxView ahead = XmrTxViews.of(ctx,
				incoming(12, String.valueOf(NOW + 86_400)), NOW);
		assertEquals(ctx.getString(R.string.rem12_xmr_tx_locked),
				ahead.status);
		WalletTxView passed = XmrTxViews.of(ctx,
				incoming(12, String.valueOf(NOW + 86_400)), NOW + 86_400);
		assertEquals(ctx.getString(R.string.wallet_xmr_tx_state_confirmed),
				passed.status);
		assertEquals(WalletTxView.Tone.GOOD, passed.statusTone);
		assertFalse(passed.notes.contains(
				ctx.getString(R.string.rem12_xmr_tx_locked_note)));
	}

	@Test
	public void anUnlockedPaymentKeepsItsConfirmedLabel() {
		WalletTxView v = XmrTxViews.of(ctx, incoming(100, "3200100"), NOW);
		assertEquals(ctx.getString(R.string.wallet_xmr_tx_state_confirmed),
				v.status);
		assertEquals(ctx.getString(R.string.wallet_confirmations, 100L),
				v.listStatus);
		WalletTxView plain = XmrTxViews.of(ctx, incoming(12, "0"), NOW);
		assertEquals(ctx.getString(R.string.wallet_xmr_tx_state_confirmed),
				plain.status);
	}
}
