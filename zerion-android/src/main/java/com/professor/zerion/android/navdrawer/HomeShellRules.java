package com.professor.zerion.android.navdrawer;

final class HomeShellRules {

	private HomeShellRules() {
	}

	static boolean hidesBottomBar(boolean vaultScreen, boolean vaultHome) {
		return vaultScreen && !vaultHome;
	}

	static int contentBottomInset(boolean homeList, boolean barVisible,
			int barSpace) {
		return barVisible && !homeList ? barSpace : 0;
	}

	@androidx.annotation.StringRes
	static int vaultSectionTitle(String screen) {
		switch (screen) {
			case "VaultListFragment":
			case "SecureNoteFragment":
				return com.professor.zerion.R.string.vault_card_notes_title;
			case "VaultGalleryFragment":
				return com.professor.zerion.R.string.vault_card_gallery_title;
			case "VaultDocumentsFragment":
				return com.professor.zerion.R.string.vault_card_documents_title;
			case "VaultPasswordsFragment":
				return com.professor.zerion.R.string.vault_card_passwords_title;
			case "VaultBookmarksFragment":
				return com.professor.zerion.R.string.vault_card_bookmarks_title;
			case "VaultSettingsFragment":
				return com.professor.zerion.R.string.vault_settings_title;
			default:
				return 0;
		}
	}

	static boolean bringsOwnHeader(String screen) {
		switch (screen) {
			case "VaultWalletFragment":
			case "XmrWalletFragment":
			case "XmrWalletDetailFragment":
			case "EthWalletFragment":
			case "EthWalletDetailFragment":
			case "XmrRecoveryPhraseFragment":
			case "TextEditorFragment":
			case "VaultDocumentViewerFragment":
				return true;
			default:
				return false;
		}
	}

	static boolean leavesWhenVaultLocks(boolean vaultTab, boolean lockedNow,
			boolean signingOut, String screen) {
		if (!vaultTab || !lockedNow || signingOut) return false;
		switch (screen) {
			case "VaultUnlockFragment":
			case "VaultOnboardingFragment":
			case "VaultSetupFragment":
			case "VaultDashboardFragment":
				return false;
			default:
				return true;
		}
	}

	static boolean showsVaultSettings(boolean vaultScreen,
			boolean vaultUnlocked, boolean settingsScreen) {
		return vaultScreen && vaultUnlocked && !settingsScreen;
	}
}
