package com.professor.zerion.android.vault.ui;

import android.app.Dialog;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletWrongEntryTest {

	static {
		TestAndroidKeyStore.register();
	}

	private VaultViewModelRig rig;
	private VaultViewModel vm;
	private WalletSectionGate gate;
	private final List<WalletCoin> granted = new ArrayList<>();

	@Before
	public void setUp() throws Exception {
		rig = new VaultViewModelRig();
		vm = rig.newModel();
		WalletScreensRig.reset();
		WalletScreensRig.Host host = WalletScreensRig.start().get();
		Fragment base = host.shown();
		assertNotNull(base);
		gate = new WalletSectionGate(base, vm, granted::add);
		gate.observe(base.getViewLifecycleOwner());
	}

	@After
	public void tearDown() {
		gate.dismiss();
		WalletScreensRig.reset();
	}

	private static void settle() throws Exception {
		VaultViewModelRig.settle();
		WalletScreensRig.settle();
	}

	private static Dialog prompt() {
		Dialog d = ShadowDialog.getLatestDialog();
		assertNotNull(d);
		assertTrue(d.isShowing());
		return d;
	}

	private static void fill(Dialog d, int id, String text) {
		((EditText) d.findViewById(id)).setText(text);
	}

	private static void submit(Dialog d) throws Exception {
		d.findViewById(R.id.uw_pw_primary).performClick();
		settle();
	}

	@Nullable
	private static String error(Dialog d) {
		for (int id : new int[] {R.id.uw_pw_current_layout,
				R.id.uw_pw_field_layout, R.id.uw_pw_confirm_layout}) {
			CharSequence e = ((TextInputLayout) d.findViewById(id)).getError();
			if (e != null && e.length() > 0) return e.toString();
		}
		return null;
	}

	private String tooMany() {
		return rig.app.getString(R.string.wallet_auth_too_many);
	}

	@Test
	public void aWrongBitcoinWalletsPasswordIsNamedAndTheAttemptLimitIsNot()
			throws Exception {
		rig.unlockWalletSection(vm, "section-pass");
		vm.resetWalletSession();
		settle();
		gate.open(WalletCoin.BTC);
		settle();
		Dialog d = prompt();
		List<String> seen = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			fill(d, R.id.uw_pw_field, "not-the-one");
			submit(d);
			String shown = error(d);
			seen.add(shown);
			if (tooMany().equals(shown)) break;
			assertEquals("Wrong Bitcoin wallets password.", shown);
		}
		assertEquals("Wrong Bitcoin wallets password.", seen.get(0));
		assertEquals("the attempt limit is reported as such and not as a "
				+ "wrong entry", tooMany(), seen.get(seen.size() - 1));
		assertTrue(granted.isEmpty());
		assertFalse(vm.walletSessionValid());
	}

	@Test
	public void aWrongMoneroWalletsPinIsNamed() throws Exception {
		vm.setupMoneroAuth("PIN", "4321".toCharArray());
		settle();
		assertTrue(vm.moneroSessionValid());
		assertTrue(vm.sectionUsesPin(WalletCoin.XMR));
		vm.resetMoneroSession();
		settle();
		gate.open(WalletCoin.XMR);
		settle();
		Dialog d = prompt();
		fill(d, R.id.uw_pw_field, "1111");
		submit(d);
		assertEquals("Wrong Monero wallets PIN.", error(d));
		assertTrue(granted.isEmpty());
		fill(d, R.id.uw_pw_field, "4321");
		submit(d);
		assertEquals(1, granted.size());
		assertEquals(WalletCoin.XMR, granted.get(0));
	}

	@Test
	public void aWrongCurrentEntryOnTheChangeScreenIsNamed() throws Exception {
		rig.unlockWalletSection(vm, "section-pass");
		gate.change(WalletCoin.BTC);
		settle();
		Dialog d = prompt();
		fill(d, R.id.uw_pw_current, "not-the-one");
		fill(d, R.id.uw_pw_field, "next-pass");
		fill(d, R.id.uw_pw_confirm, "next-pass");
		submit(d);
		assertEquals("Wrong Bitcoin wallets password.", error(d));
		assertTrue(vm.walletSessionValid());
	}
}
