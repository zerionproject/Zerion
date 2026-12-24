package com.professor.zerion.android.vault.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.WindowManager;

import com.professor.zerion.android.security.SecureDialogs;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.WalletKeys;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import androidx.fragment.app.Fragment;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletKeyWiringTest {

	static {
		TestAndroidKeyStore.register();
	}

	private static final String UI =
			"src/main/java/com/professor/zerion/android/vault/ui/";

	private static String read(String path) throws IOException {
		return new String(Files.readAllBytes(Paths.get(path)),
				StandardCharsets.UTF_8);
	}

	private static String flat(String path) throws IOException {
		return read(path).replaceAll("\\s+", " ");
	}

	private static WalletKeys keys() {
		return new WalletKeys.Builder(WalletCoin.ETH)
				.add(WalletKeys.Kind.ETH_PRIVATE_KEY, "0xabc".toCharArray())
				.add(WalletKeys.Kind.ETH_ADDRESS, "0xdef".toCharArray())
				.build();
	}

	@Test
	public void theScreensThatShowKeysAreWalletScreens() {
		assertTrue(VaultScreenProtection.isWalletScreen(
				VaultWalletFragment.newInstance()));
		assertTrue(VaultScreenProtection.isWalletScreen(
				EthWalletDetailFragment.newInstance("id", "name", true)));
		assertTrue(VaultScreenProtection.isWalletScreen(
				XmrWalletDetailFragment.newInstance("id", "name")));
	}

	@Test
	public void onlyTheThreeWalletScreensOpenTheKeyScreen() throws Exception {
		List<String> users;
		try (Stream<Path> files = Files.walk(Paths.get(
				"src/main/java/com/professor/zerion"))) {
			users = files.filter(p -> p.toString().endsWith(".java"))
					.filter(p -> {
						try {
							return new String(Files.readAllBytes(p),
									StandardCharsets.UTF_8)
									.contains("WalletKeyScreen.open");
						} catch (IOException e) {
							throw new IllegalStateException(e);
						}
					})
					.map(p -> p.getFileName().toString())
					.sorted().collect(Collectors.toList());
		}
		List<String> expected = new ArrayList<>();
		expected.add("EthWalletDetailFragment.java");
		expected.add("VaultWalletFragment.java");
		expected.add("XmrWalletDetailFragment.java");
		assertEquals(expected, users);
		for (String name : expected) {
			String s = flat(UI + name);
			assertTrue(name, s.contains("WalletKeyScreen.openOver(this, "));
			assertFalse(name, s.contains("WalletKeyScreen.open("));
		}
	}

	@Test
	public void theKeyScreenOpensOnlyAboveAWalletScreen() {
		WalletKeys refused = keys();
		int[] closed = {0};
		try {
			WalletKeyScreen.openOver(new Fragment(), "w", refused, () -> true,
					() -> closed[0]++);
			fail("opened above a screen that is not a wallet screen");
		} catch (IllegalStateException expected) {
			assertTrue(refused.wiped());
			assertEquals(1, closed[0]);
		}
	}

	@Test
	public void aboveAWalletScreenBothWindowsBlockScreenshots() {
		Context ctx = ApplicationProvider.getApplicationContext();
		SharedPreferences prefs = ctx.getSharedPreferences(
				"wallet_key_wiring_test", Context.MODE_PRIVATE);
		prefs.edit().clear().putBoolean(
				VaultScreenProtection.PREF_HIDE_CONTENT, false).commit();
		VaultProbeScreens.ProbeHost host = Robolectric
				.buildActivity(VaultProbeScreens.ProbeHost.class).setup()
				.get();
		host.setTheme(com.professor.zerion.R.style.ZerionTheme_NoActionBar);
		VaultScreenProtection.install(host, prefs, () -> {
		});
		VaultProbeScreens.ProbeSeedScreen wallet =
				new VaultProbeScreens.ProbeSeedScreen();
		host.getSupportFragmentManager().beginTransaction()
				.replace(android.R.id.content, wallet).commitNow();
		shadowOf(Looper.getMainLooper()).idle();
		WalletKeys keys = keys();
		WalletKeyScreen screen = WalletKeyScreen.openOver(wallet, "w", keys,
				() -> true, () -> {
				});
		screen.dialog.show();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue("screenshots are blocked even with the vault setting off",
				(host.getWindow().getAttributes().flags
						& WindowManager.LayoutParams.FLAG_SECURE) != 0);
		assertTrue(SecureDialogs.isProtected(screen.dialog.getWindow()));
		screen.dialog.dismiss();
		assertTrue(keys.wiped());
	}

	@Test
	public void theMoneroScreenShowsOnlyTheKeysItAskedFor() throws Exception {
		String s = flat(UI + "XmrWalletDetailFragment.java");
		assertTrue(s.contains(
				"com.professor.zerion.android.vault.wallet.WalletKeys keys "
				+ "= r.keys; "
				+ "if (revealKind != REVEAL_KEYS) { "
				+ "viewModel.releaseKeys(keys); return; } "
				+ "WalletPasswordScreen asking = revealScreen; "
				+ "boolean shows = r.walletId.equals(walletId) "
				+ "&& revealAsked && asking != null "
				+ "&& asking.isShowing() && viewModel.walletOpen(walletId); "
				+ "revealAsked = false; "
				+ "dismissRevealScreen(); "
				+ "if (!shows) { viewModel.releaseKeys(keys); return; } "
				+ "if (keys == null) { "
				+ "track(WalletKeyScreen.unavailable(requireContext(), "
				+ "WalletCoin.XMR)).show(); return; } "
				+ "if (!viewModel.claimKeys(walletId, keys)) return;"));
		assertTrue(s.contains("revealAsked = true; "
				+ "viewModel.revealKeys(walletId, entry.password); }); "
				+ "revealScreen = screen; revealKind = REVEAL_KEYS;"));
		assertTrue(s.contains("revealAsked = true; "
				+ "viewModel.revealSeed(walletId, entry.password); }); "
				+ "revealScreen = screen; revealKind = REVEAL_PHRASE;"));
		assertTrue(s.contains("private void onSeedReveal(String id) { "
				+ "if (revealKind != REVEAL_PHRASE) { "
				+ "viewModel.discardRecoverySeed(id); return; }"));
		assertTrue(s.contains("private void dismissRevealScreen() { "
				+ "WalletPasswordScreen s = revealScreen; "
				+ "revealScreen = null; revealKind = REVEAL_NONE;"));
		assertEquals(2, s.split("if \\(revealScreen == screen\\) \\{ "
				+ "revealScreen = null; revealAsked = false; "
				+ "revealKind = REVEAL_NONE; \\}", -1).length - 1);
		assertTrue("a wallet without its own password gets a plain answer "
				+ "for its phrase", s.contains("case NO_WALLET_PASSWORD: "
				+ "return getString(R.string.key13_phrase_unavailable);"));
		assertTrue(s.contains("() -> viewModel.walletOpen(walletId), () -> { "
				+ "viewModel.releaseKeys(keys);"));
		assertTrue("the row sits directly under the recovery phrase row",
				s.contains(".action(R.drawable.ic_key, "
						+ "R.string.wallet_show_recovery, this::showRecovery) "
						+ ".action(R.drawable.ic_key, R.string.key13_row_keys, "
						+ "this::showPrivateKeys)"));
		String vm = flat(UI + "XmrViewModel.java");
		assertTrue(vm.contains("public void revealKeys(String walletId, "
				+ "char[] password) { if (!sectionOpen(password)) return; "
				+ "manager.revealKeys(walletId, password); }"));
	}

	@Test
	public void theKeyLeavesTheScreenOnlyThroughTheClipboard()
			throws Exception {
		String s = read(UI + "WalletKeyScreen.java");
		for (String banned : new String[] {"Intent", "java.io", "File",
				"Bitmap", "Qr", "QR", "Uri", "SharedPreferences", "Parcel",
				"Bundle", "setTextIsSelectable", "Snackbar"}) {
			assertFalse(banned, s.contains(banned));
		}
		assertEquals(1, s.split("SecureClipboard\\.", -1).length - 1);
		assertTrue(s.contains("SecureClipboard.copySensitive(appContext, \"\","));
		assertEquals("the only message shown outside the screen is a fixed "
				+ "text", 1, s.split("Toast\\.makeText\\(", -1).length - 1);
		assertTrue(s.replaceAll("\\s+", " ").contains(
				"Toast.makeText(appContext, R.string.key13_copied_brief, "
						+ "Toast.LENGTH_LONG)"));
		String item = read("src/main/res/layout/key13_item_value.xml");
		assertTrue(item.contains("android:textIsSelectable=\"false\""));
		assertTrue(item.contains("android:saveEnabled=\"false\""));
	}

	@Test
	public void theNewTextsFollowTheTextRules() throws Exception {
		String xml = read("src/main/res/values/strings.xml");
		Matcher m = Pattern.compile(
				"<string name=\"(key13_[a-z0-9_]+)\">([^<]*)</string>")
				.matcher(xml);
		List<String> names = new ArrayList<>();
		int lastEnd = -1;
		int firstStart = -1;
		while (m.find()) {
			names.add(m.group(1));
			if (firstStart < 0) firstStart = m.start();
			lastEnd = m.end();
			String text = m.group(2);
			assertFalse(m.group(1), text.isEmpty());
			for (String banned : new String[] {"\u2014", "\u2013", "&",
					"real", "actually", "simply", "server", "relay", "\\",
					"  "}) {
				assertFalse(m.group(1) + " " + banned,
						text.toLowerCase(java.util.Locale.ROOT)
								.contains(banned));
			}
			assertTrue(m.group(1), Character.isUpperCase(text.charAt(0)));
			for (int i = 0; i < text.length(); i++) {
				assertTrue(m.group(1), text.charAt(i) < 0x7F
						&& text.charAt(i) >= 0x20);
			}
		}
		assertEquals(26, names.size());
		assertEquals("the block is kept together at the end of the file",
				"</resources>", xml.substring(lastEnd).trim());
		String block = xml.substring(firstStart, lastEnd);
		assertEquals(26, block.split("<string name=\"", -1).length - 1);
		assertEquals(26, block.split("<string name=\"key13_", -1).length - 1);
	}
}
