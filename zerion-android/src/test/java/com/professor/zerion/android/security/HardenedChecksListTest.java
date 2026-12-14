package com.professor.zerion.android.security;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static com.professor.zerion.android.security.SecureBootGuard.RESULT_BOOTLOADER_UNLOCKED;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_DEBUGGER_ATTACHED;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_FRIDA_FOUND;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_MAGISK_FOUND;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_OK;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_ROOT_BINARY_FOUND;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_SIGNATURE_MISMATCH;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_VERIFIED_BOOT_NOT_GREEN;
import static com.professor.zerion.android.security.SecureBootGuard.RESULT_XPOSED_FOUND;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class HardenedChecksListTest {

	private static final File JAVA =
			new File("src/main/java/com/professor/zerion/android");

	private static String source(String path) throws Exception {
		return new String(Files.readAllBytes(new File(JAVA, path).toPath()),
				StandardCharsets.UTF_8);
	}

	@Test
	public void aHealthyBootListsNothing() {
		assertEquals(Collections.emptyList(),
				SecureBootGuard.bootFailures("green", "1", null));
		assertEquals(Collections.emptyList(),
				SecureBootGuard.bootFailures("GREEN", null, "enforcing"));
	}

	@Test
	public void everyFailingBootCheckIsListedOnce() {
		assertEquals(Collections.singletonList(
				RESULT_VERIFIED_BOOT_NOT_GREEN),
				SecureBootGuard.bootFailures(null, null, null));
		assertEquals(Collections.singletonList(RESULT_BOOTLOADER_UNLOCKED),
				SecureBootGuard.bootFailures("green", "0", null));
		assertEquals(Collections.singletonList(
				RESULT_VERIFIED_BOOT_NOT_GREEN),
				SecureBootGuard.bootFailures("green", "1", "disabled"));
		assertEquals(Arrays.asList(RESULT_VERIFIED_BOOT_NOT_GREEN,
				RESULT_BOOTLOADER_UNLOCKED),
				SecureBootGuard.bootFailures("orange", "0", "disabled"));
	}

	@Test
	public void everyFailingTamperCheckIsListedInTheOrderTheGuardUses() {
		assertEquals(Collections.emptyList(),
				SecureBootGuard.tamperFailures(false, false, false, false,
						false, RESULT_OK));
		assertEquals(Arrays.asList(RESULT_DEBUGGER_ATTACHED,
				RESULT_ROOT_BINARY_FOUND, RESULT_MAGISK_FOUND,
				RESULT_FRIDA_FOUND, RESULT_XPOSED_FOUND,
				RESULT_SIGNATURE_MISMATCH),
				SecureBootGuard.tamperFailures(true, true, true, true, true,
						RESULT_SIGNATURE_MISMATCH));
		assertEquals(Arrays.asList(RESULT_MAGISK_FOUND, RESULT_XPOSED_FOUND),
				SecureBootGuard.tamperFailures(false, false, true, false,
						true, RESULT_OK));
	}

	@Test
	public void theScreenShowsTheBlockingReasonFirstAndNothingTwice() {
		assertEquals(Collections.singletonList(RESULT_BOOTLOADER_UNLOCKED),
				HardenedBlockActivity.shown(RESULT_BOOTLOADER_UNLOCKED,
						Collections.emptyList()));
		assertEquals(Arrays.asList(RESULT_BOOTLOADER_UNLOCKED,
				RESULT_VERIFIED_BOOT_NOT_GREEN, RESULT_MAGISK_FOUND),
				HardenedBlockActivity.shown(RESULT_BOOTLOADER_UNLOCKED,
						Arrays.asList(RESULT_VERIFIED_BOOT_NOT_GREEN,
								RESULT_BOOTLOADER_UNLOCKED,
								RESULT_MAGISK_FOUND, RESULT_OK)));
	}

	@Test
	public void theListIsOnlyReadByTheBlockScreen() throws Exception {
		List<String> deciders = Arrays.asList(
				"security/HardenedModeEvaluator.java",
				"activity/BaseActivity.java");
		for (String path : deciders) {
			assertFalse(path, source(path).contains("failingChecks"));
		}
		String guard = source("security/SecureBootGuard.java");
		int start = guard.indexOf("public static int evaluateStrictBoot()");
		int end = guard.indexOf("public static boolean adbEnabled");
		assertTrue(start > 0 && end > start);
		String decision = guard.substring(start, end);
		assertFalse(decision.contains("bootFailures"));
		assertFalse(decision.contains("tamperFailures"));
		String evaluator = source("security/HardenedModeEvaluator.java");
		assertTrue(evaluator.contains("SecureBootGuard.evaluateStrictBoot()"));
		assertTrue(evaluator.contains("SecureBootGuard.evaluateAntiTamper()"));
		assertTrue(evaluator.contains(
				"SecureBootGuard.verifyAppSignature(ctx)"));
	}
}
