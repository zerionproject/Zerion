package com.professor.zerion.android.vault.ui;

import android.os.Looper;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.xmr.XmrWalletManager;

import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import androidx.annotation.NonNull;
import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class MoneroSectionRefusalTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Rule
	public final InstantTaskExecutorRule instant =
			new InstantTaskExecutorRule();

	@Test
	public void everyMoneroCallIsRefusedWhileTheSectionIsClosed() {
		XmrWalletManager m = mock(XmrWalletManager.class);
		when(m.sectionOpen()).thenReturn(false);
		XmrViewModel x = new XmrViewModel(
				androidx.test.core.app.ApplicationProvider
						.getApplicationContext(), m);
		char[] seed = "abandon about".toCharArray();
		when(m.takeCreatedSeed("id")).thenReturn(seed);
		assertNull(x.takeRecoverySeed("id", true));
		assertArrayEquals(new char[seed.length], seed);
		char[] revealed = "abandon about".toCharArray();
		when(m.takeRevealedSeed("id")).thenReturn(revealed);
		assertNull(x.takeRecoverySeed("id", false));
		assertArrayEquals(new char[revealed.length], revealed);

		x.revealSeed("id", "pw".toCharArray());
		x.renameWallet("id", "new", "pw".toCharArray());
		x.deleteWallet("id", "pw".toCharArray());
		x.deleteWalletAcknowledgingUnresolvedSend("id", "pw".toCharArray());
		x.openWallet("id", "pw".toCharArray());
		x.openWalletForView("id");
		x.createWallet("w", "pw".toCharArray());
		x.importWallet("w", "abandon".toCharArray(), 0, "pw".toCharArray());
		x.releaseUnresolvedSend("id", "pw".toCharArray());
		x.rescan("id", "pw".toCharArray(), 0);
		x.newReceiveAddress("id");
		x.showReceiveAddress("id");
		x.loadReceiveList("id");
		boolean[] saved = {true};
		x.setReceiveLabel("id", 1, "label", ok -> saved[0] = ok);
		x.loadHistory("id");
		x.refreshNow();
		x.retrySync();
		x.saveNodeConfig(null);
		x.setBackupVerified("id", true);
		char[] send = "pw".toCharArray();
		x.confirmSend(send);
		x.prepareSend("id", "w", "addr", 1, 0, "other".toCharArray());
		x.loadWallets();
		x.loadBackupState("id");
		x.saveShowFiat(true);
		assertNull(x.getNodeConfig());
		assertTrue(x.needsPasswordToOpen("id"));
		boolean[] answered = {false};
		x.whenSpendQuarantined("id", q -> answered[0] = true);
		x.whenNeedsPassword("id", n -> answered[0] = true);

		verify(m, never()).revealSeed(anyString(), any());
		verify(m, never()).renameWallet(anyString(), anyString(), any());
		verify(m, never()).deleteWallet(anyString(), any());
		verify(m, never()).deleteWallet(anyString(), any(), anyBoolean());
		verify(m, never()).openWallet(anyString(), any());
		verify(m, never()).openWalletForView(anyString());
		verify(m, never()).createWallet(anyString(), any());
		verify(m, never()).importWallet(anyString(), any(), anyLong(), any());
		verify(m, never()).releaseUnresolvedSend(anyString(), any());
		verify(m, never()).rescan(anyString(), any(), anyLong());
		verify(m, never()).newReceiveAddress(anyString());
		verify(m, never()).showReceiveAddress(anyString());
		verify(m, never()).loadReceiveList(anyString());
		verify(m, never()).saveReceiveLabel(anyString(), anyInt(), any(),
				any());
		verify(m, never()).loadHistory(anyString());
		verify(m, never()).refreshNow();
		verify(m, never()).retrySync();
		verify(m, never()).saveNodeConfig(any());
		verify(m, never()).setBackupVerified(anyString(), anyBoolean());
		verify(m, never()).confirmSend(any());
		verify(m, never()).cancelSend();
		verify(m, never()).prepareSend(anyString(), anyString(), anyString(),
				anyLong(), anyInt(), any());
		verify(m).refuseClosedSectionSend(send);
		assertEquals(false, saved[0]);
		verify(m, never()).loadWallets();
		verify(m, never()).reloadNodeConfig();
		verify(m, never()).loadBackupState(anyString());
		verify(m, never()).saveShowFiat(anyBoolean());
		verify(m, never()).cachedNodeConfig();
		verify(m, never()).currentNodeConfig();
		verify(m, never()).isSpendQuarantined(anyString());
		verify(m, never()).needsPasswordToOpen(anyString());
		verify(m, never()).whenSpendQuarantined(anyString(), any());
		verify(m, never()).whenNeedsPassword(anyString(), any());
		assertEquals(false, answered[0]);
	}

	private static ViewModelProvider.Factory factoryFor(VaultViewModel vm) {
		return new ViewModelProvider.Factory() {
			@NonNull
			@Override
			public <T extends ViewModel> T create(@NonNull Class<T> c) {
				return c.cast(vm);
			}
		};
	}

	private static VaultProbeScreens.ProbeHost show(VaultViewModel vm) {
		VaultProbeScreens.ProbeHost host = Robolectric
				.buildActivity(VaultProbeScreens.ProbeHost.class).setup().get();
		VaultProbeScreens.GuardedSeedScreen f =
				new VaultProbeScreens.GuardedSeedScreen();
		f.viewModelFactory = factoryFor(vm);
		host.getSupportFragmentManager().beginTransaction()
				.replace(android.R.id.content, f).commitNow();
		shadowOf(Looper.getMainLooper()).idle();
		return host;
	}

	@Test
	public void theRecoveryPhraseScreenLeavesAClosedSection() throws Exception {
		VaultViewModelRig rig = new VaultViewModelRig();
		VaultViewModel vm = rig.newModel();
		VaultProbeScreens.ProbeHost closed = show(vm);
		assertTrue("a closed section sends the screen back to the vault",
				closed.shown instanceof VaultDashboardFragment);

		rig.unlockMoneroSection(vm, "monero-pass");
		VaultProbeScreens.ProbeHost open = show(vm);
		assertNull("an open section keeps the screen", open.shown);
	}
}
