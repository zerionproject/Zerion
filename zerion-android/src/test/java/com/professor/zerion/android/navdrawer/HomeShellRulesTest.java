package com.professor.zerion.android.navdrawer;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HomeShellRulesTest {

	private static String read(String path) throws Exception {
		return new String(Files.readAllBytes(new File(path).toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void theBottomBarStaysOnEveryTopLevelScreen() {
		assertFalse(HomeShellRules.hidesBottomBar(false, false));
		assertFalse(HomeShellRules.hidesBottomBar(false, true));
		assertFalse(HomeShellRules.hidesBottomBar(true, true));
	}

	@Test
	public void theVaultListsAreNamedInTheHeader() {
		assertEquals(com.professor.zerion.R.string.vault_card_notes_title,
				HomeShellRules.vaultSectionTitle("VaultListFragment"));
		assertEquals(com.professor.zerion.R.string.vault_card_notes_title,
				HomeShellRules.vaultSectionTitle("SecureNoteFragment"));
		assertEquals(com.professor.zerion.R.string.vault_card_gallery_title,
				HomeShellRules.vaultSectionTitle("VaultGalleryFragment"));
		assertEquals(com.professor.zerion.R.string.vault_card_documents_title,
				HomeShellRules.vaultSectionTitle("VaultDocumentsFragment"));
		assertEquals(com.professor.zerion.R.string.vault_card_passwords_title,
				HomeShellRules.vaultSectionTitle("VaultPasswordsFragment"));
		assertEquals(com.professor.zerion.R.string.vault_card_bookmarks_title,
				HomeShellRules.vaultSectionTitle("VaultBookmarksFragment"));
		assertEquals(com.professor.zerion.R.string.vault_settings_title,
				HomeShellRules.vaultSectionTitle("VaultSettingsFragment"));
	}

	@Test
	public void screensWithTheirOwnHeaderKeepTheVaultTitle() {
		assertEquals(0, HomeShellRules.vaultSectionTitle(
				"VaultWalletFragment"));
		assertEquals(0, HomeShellRules.vaultSectionTitle(
				"XmrWalletDetailFragment"));
		assertEquals(0, HomeShellRules.vaultSectionTitle(
				"TextEditorFragment"));
		assertEquals(0, HomeShellRules.vaultSectionTitle(
				"VaultDashboardFragment"));
	}

	@Test
	public void walletAndEditorScreensShowOnlyTheirOwnHeader() {
		assertTrue(HomeShellRules.bringsOwnHeader("VaultWalletFragment"));
		assertTrue(HomeShellRules.bringsOwnHeader("XmrWalletFragment"));
		assertTrue(HomeShellRules.bringsOwnHeader("XmrWalletDetailFragment"));
		assertTrue(HomeShellRules.bringsOwnHeader(
				"XmrRecoveryPhraseFragment"));
		assertTrue(HomeShellRules.bringsOwnHeader("TextEditorFragment"));
		assertTrue(HomeShellRules.bringsOwnHeader(
				"VaultDocumentViewerFragment"));
		assertFalse(HomeShellRules.bringsOwnHeader("VaultListFragment"));
		assertFalse(HomeShellRules.bringsOwnHeader("VaultDashboardFragment"));
		assertFalse(HomeShellRules.bringsOwnHeader("ChatsFragment"));
	}

	@Test
	public void theBottomBarLeavesTheInnerVaultScreens() {
		assertTrue(HomeShellRules.hidesBottomBar(true, false));
	}

	@Test
	public void onlyTheHomeListsRunUnderTheBar() {
		assertEquals(0, HomeShellRules.contentBottomInset(true, true, 90));
		assertEquals(90, HomeShellRules.contentBottomInset(false, true, 90));
		assertEquals(0, HomeShellRules.contentBottomInset(false, false, 90));
	}

	@Test
	public void vaultSettingsShowOnlyInsideTheOpenVault() {
		assertTrue(HomeShellRules.showsVaultSettings(true, true, false));
		assertFalse(HomeShellRules.showsVaultSettings(true, false, false));
		assertFalse(HomeShellRules.showsVaultSettings(false, true, false));
		assertFalse(HomeShellRules.showsVaultSettings(true, true, true));
	}

	@Test
	public void theBarHoldsChatsGroupsChannelsAndVaultInThatOrder()
			throws Exception {
		String home = read("src/main/res/layout/activity_nav_drawer.xml");
		int chats = home.indexOf("android:id=\"@+id/tabContacts\"");
		int groups = home.indexOf("android:id=\"@+id/tabGroupChats\"");
		int channels = home.indexOf("android:id=\"@+id/tabChannels\"");
		int vault = home.indexOf("android:id=\"@+id/tabVault\"");
		assertTrue(chats > 0);
		assertTrue(chats < groups);
		assertTrue(groups < channels);
		assertTrue(channels < vault);
	}

	@Test
	public void theHomeBarHasNoOverflowMenu() throws Exception {
		String home = read("src/main/res/layout/activity_nav_drawer.xml");
		assertFalse(home.contains("ic_more_vert"));
		assertFalse(new File("src/main/res/menu/nav_drawer_menu.xml")
				.exists());
		String activity = read("src/main/java/com/professor/zerion/android/"
				+ "navdrawer/NavDrawerActivity.java");
		assertFalse(activity.contains("showOverflowMenu"));
	}

	@Test
	public void signOutAndCleanAFileLiveInSettings() throws Exception {
		String settings = read(
				"src/main/res/layout/fragment_settings_main.xml");
		assertEquals(1, count(settings, "android:id=\"@+id/sign_out_card\""));
		assertEquals(1,
				count(settings, "android:id=\"@+id/clean_file_card\""));
		assertTrue(settings.contains("@string/sign_out_button"));
		assertTrue(settings.contains("@string/clean_file_title"));
	}

	@Test
	public void leavingTheVaultStandsTheDashboardDownBeforeItLocks()
			throws Exception {
		String activity = read("src/main/java/com/professor/zerion/android/"
				+ "navdrawer/NavDrawerActivity.java");
		int leave = activity.indexOf(
				"if (currentTab == TAB_VAULT && tab != TAB_VAULT) {");
		assertTrue(leave > 0);
		int standDown = activity.indexOf(".standDown();", leave);
		int lock = activity.indexOf("vaultManager.requestLock();", leave);
		assertTrue(standDown > leave);
		assertTrue(standDown < lock);
		String dashboard = read("src/main/java/com/professor/zerion/android/"
				+ "vault/ui/VaultDashboardFragment.java");
		int gate = dashboard.indexOf("private void leaveIfGated(");
		assertTrue(gate > 0);
		assertTrue(dashboard.indexOf("if (gateCommitted", gate) > gate);
		assertTrue(dashboard.contains("public void standDown() {"));
	}

	@Test
	public void innerVaultScreensCloseWhenTheVaultLocks() {
		for (String screen : new String[] {"VaultListFragment",
				"SecureNoteFragment", "VaultPasswordsFragment",
				"VaultWalletFragment", "XmrWalletDetailFragment",
				"TextEditorFragment", "VaultSettingsFragment"}) {
			assertTrue(screen, HomeShellRules.leavesWhenVaultLocks(true,
					true, false, screen));
		}
	}

	@Test
	public void gateScreensStayWhenTheVaultLocks() {
		for (String screen : new String[] {"VaultUnlockFragment",
				"VaultOnboardingFragment", "VaultSetupFragment",
				"VaultDashboardFragment"}) {
			assertFalse(screen, HomeShellRules.leavesWhenVaultLocks(true,
					true, false, screen));
		}
	}

	@Test
	public void aLockOutsideTheVaultTabChangesNothing() {
		assertFalse(HomeShellRules.leavesWhenVaultLocks(false, true, false,
				"VaultListFragment"));
		assertFalse(HomeShellRules.leavesWhenVaultLocks(true, false, false,
				"VaultListFragment"));
		assertFalse(HomeShellRules.leavesWhenVaultLocks(true, true, true,
				"VaultListFragment"));
	}

	private static int count(String text, String part) {
		int n = 0;
		for (int i = text.indexOf(part); i >= 0;
				i = text.indexOf(part, i + part.length())) {
			n++;
		}
		return n;
	}
}
