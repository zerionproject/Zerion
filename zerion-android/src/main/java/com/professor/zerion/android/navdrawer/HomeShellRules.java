package com.professor.zerion.android.navdrawer;

final class HomeShellRules {

	private HomeShellRules() {
	}

	static boolean hidesBottomBar(boolean vaultScreen, boolean vaultHome) {
		return vaultScreen && !vaultHome;
	}

	static boolean showsVaultSettings(boolean vaultScreen,
			boolean vaultUnlocked, boolean settingsScreen) {
		return vaultScreen && vaultUnlocked && !settingsScreen;
	}
}
