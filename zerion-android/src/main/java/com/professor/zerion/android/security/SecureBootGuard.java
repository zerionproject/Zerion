package com.professor.zerion.android.security;

import android.content.Context;
import android.os.Debug;

import com.professor.zerion.R;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;

@NotNullByDefault
public final class SecureBootGuard {

	public static final int RESULT_OK = 0;
	public static final int RESULT_VERIFIED_BOOT_NOT_GREEN = 1;
	public static final int RESULT_BOOTLOADER_UNLOCKED = 2;
	public static final int RESULT_ROOT_BINARY_FOUND = 3;
	public static final int RESULT_MAGISK_FOUND = 4;
	public static final int RESULT_DEBUGGER_ATTACHED = 5;
	public static final int RESULT_FRIDA_FOUND = 6;
	public static final int RESULT_XPOSED_FOUND = 7;
	public static final int RESULT_ADB_DAEMON_LISTENING = 8;
	public static final int RESULT_SIGNATURE_MISMATCH = 9;

	static final String RELEASE_CERT_SHA256 =
			"d7fdb11125890d133ae89d8ba4f4331d9045e21ef01d9899a7cdee6888f704c8";
	static final String PLAY_APP_SIGNING_CERT_SHA256 =
			"b12ddf964ac59e3914984ec93e068768756bb0b917cb45c3fb2b65dc6c7940c6";
	private static final String[] ACCEPTED_CERT_SHA256 = {
			RELEASE_CERT_SHA256, PLAY_APP_SIGNING_CERT_SHA256
	};

	private SecureBootGuard() {
	}

	public static int verifyAppSignature(Context ctx) {
		if (com.professor.zerion.BuildConfig.DEBUG) return RESULT_OK;
		try {
			android.content.pm.PackageInfo pi = ctx.getPackageManager()
					.getPackageInfo(ctx.getPackageName(),
							android.content.pm.PackageManager
									.GET_SIGNING_CERTIFICATES);
			android.content.pm.SigningInfo si = pi.signingInfo;
			if (si == null) return RESULT_SIGNATURE_MISMATCH;
			return classifySigners(si.getApkContentsSigners());
		} catch (Exception e) {
			return RESULT_SIGNATURE_MISMATCH;
		}
	}

	static int classifySigners(
			@androidx.annotation.Nullable android.content.pm.Signature[] sigs) {
		if (sigs == null || sigs.length == 0) return RESULT_SIGNATURE_MISMATCH;
		java.util.List<String> digests = new java.util.ArrayList<>();
		try {
			java.security.MessageDigest md =
					java.security.MessageDigest.getInstance("SHA-256");
			for (android.content.pm.Signature s : sigs) {
				if (s == null) continue;
				digests.add(org.zerionproject.core.util.StringUtils
						.toHexString(md.digest(s.toByteArray())));
			}
		} catch (Exception e) {
			return RESULT_SIGNATURE_MISMATCH;
		}
		return classifyDigests(digests);
	}

	static int classifyDigests(
			@androidx.annotation.Nullable java.util.List<String> digests) {
		if (digests == null || digests.isEmpty()) {
			return RESULT_SIGNATURE_MISMATCH;
		}
		for (String hex : digests) {
			if (hex == null || !isAccepted(hex)) {
				return RESULT_SIGNATURE_MISMATCH;
			}
		}
		return RESULT_OK;
	}

	private static boolean isAccepted(String hex) {
		for (String accepted : ACCEPTED_CERT_SHA256) {
			if (accepted.equalsIgnoreCase(hex)) return true;
		}
		return false;
	}

	public static int evaluateStrictBoot() {
		String state = readSystemProperty("ro.boot.verifiedbootstate");
		if (state == null || !"green".equalsIgnoreCase(state)) {
			return RESULT_VERIFIED_BOOT_NOT_GREEN;
		}
		String locked = readSystemProperty("ro.boot.flash.locked");
		if (locked != null && !"1".equals(locked)) {
			return RESULT_BOOTLOADER_UNLOCKED;
		}
		String vbm = readSystemProperty("ro.boot.veritymode");
		if (vbm != null && "disabled".equalsIgnoreCase(vbm)) {
			return RESULT_VERIFIED_BOOT_NOT_GREEN;
		}
		return RESULT_OK;
	}

	public static int evaluateAntiTamper() {
		if (debuggerAttached()) return RESULT_DEBUGGER_ATTACHED;
		if (rootBinariesPresent()) return RESULT_ROOT_BINARY_FOUND;
		if (magiskArtifactsPresent()) return RESULT_MAGISK_FOUND;
		if (fridaArtifactsPresent()) return RESULT_FRIDA_FOUND;
		if (xposedArtifactsPresent()) return RESULT_XPOSED_FOUND;
		return RESULT_OK;
	}

	public static boolean adbEnabled(Context ctx) {
		try {
			android.content.ContentResolver cr = ctx.getContentResolver();
			if (android.provider.Settings.Global.getInt(cr,
					android.provider.Settings.Global.ADB_ENABLED, 0) == 1) {
				return true;
			}
			return android.provider.Settings.Global.getInt(cr,
					"adb_wifi_enabled", 0) == 1;
		} catch (Exception e) {
			return false;
		}
	}

	private static boolean debuggerAttached() {
		if (Debug.isDebuggerConnected()) return true;
		if (Debug.waitingForDebugger()) return true;
		try (BufferedReader br = new BufferedReader(new InputStreamReader(
				new FileInputStream("/proc/self/status"),
				StandardCharsets.UTF_8))) {
			String line;
			while ((line = br.readLine()) != null) {
				if (line.startsWith("TracerPid:")) {
					String pid = line.substring(10).trim();
					if (!"0".equals(pid)) return true;
					break;
				}
			}
		} catch (Exception ignored) {
		}
		return false;
	}

	private static boolean rootBinariesPresent() {
		String[] paths = {
				"/system/bin/su",
				"/system/xbin/su",
				"/system/sbin/su",
				"/sbin/su",
				"/vendor/bin/su",
				"/su/bin/su",
				"/data/local/su",
				"/data/local/bin/su",
				"/data/local/xbin/su",
				"/system/app/Superuser.apk",
				"/system/etc/init.d/99SuperSUDaemon",
				"/dev/com.koushikdutta.superuser.daemon/",
				"/system/xbin/daemonsu"
		};
		for (String p : paths) {
			try {
				if (new File(p).exists()) return true;
			} catch (Exception ignored) {
			}
		}
		return false;
	}

	private static boolean magiskArtifactsPresent() {
		String[] paths = {
				"/sbin/.magisk",
				"/cache/.disable_magisk",
				"/dev/.magisk.unblock",
				"/system/etc/init/magisk.rc",
				"/data/adb/magisk",
				"/data/adb/magisk.db",
				"/data/adb/modules"
		};
		for (String p : paths) {
			try {
				if (new File(p).exists()) return true;
			} catch (Exception ignored) {
			}
		}
		if (procMapsContainsAny(new String[]{"magisk", "/data/adb/modules"})) {
			return true;
		}
		return procMountsContainsAny(new String[]{"magisk", "/data/adb"});
	}

	private static boolean fridaArtifactsPresent() {
		String[] paths = {
				"/data/local/tmp/re.frida.server",
				"/data/local/tmp/frida-server"
		};
		for (String p : paths) {
			try {
				if (new File(p).exists()) return true;
			} catch (Exception ignored) {
			}
		}
		return procMapsContainsAny(new String[]{
				"frida-agent", "frida-gadget", "libfrida", "gum-js-loop",
				"gmain", "linjector"});
	}

	private static boolean xposedArtifactsPresent() {
		String[] paths = {
				"/system/framework/XposedBridge.jar",
				"/system/lib/libxposed_art.so",
				"/system/lib64/libxposed_art.so",
				"/system/bin/app_process32_xposed",
				"/system/bin/app_process64_xposed",
				"/data/data/de.robv.android.xposed.installer",
				"/data/data/org.meowcat.edxposed.manager",
				"/data/data/io.va.exposed",
				"/data/data/org.lsposed.manager"
		};
		for (String p : paths) {
			try {
				if (new File(p).exists()) return true;
			} catch (Exception ignored) {
			}
		}
		return procMapsContainsAny(new String[]{
				"XposedBridge", "libxposed", "LSPosed", "EdXposed"});
	}

	private static boolean procMapsContainsAny(String[] needles) {
		try (BufferedReader br = new BufferedReader(new InputStreamReader(
				new FileInputStream("/proc/self/maps"),
				StandardCharsets.UTF_8))) {
			String line;
			while ((line = br.readLine()) != null) {
				for (String needle : needles) {
					if (line.contains(needle)) return true;
				}
			}
		} catch (Exception ignored) {
		}
		return false;
	}

	private static boolean procMountsContainsAny(String[] needles) {
		try (BufferedReader br = new BufferedReader(new InputStreamReader(
				new FileInputStream("/proc/self/mounts"),
				StandardCharsets.UTF_8))) {
			String line;
			while ((line = br.readLine()) != null) {
				for (String needle : needles) {
					if (line.contains(needle)) return true;
				}
			}
		} catch (Exception ignored) {
		}
		return false;
	}

	@SuppressWarnings("PrivateApi")
	private static String readSystemProperty(String key) {
		try {
			Class<?> clazz = Class.forName("android.os.SystemProperties");
			Method get = clazz.getMethod("get", String.class);
			Object out = get.invoke(null, key);
			return out == null ? null : out.toString();
		} catch (Throwable ignored) {
		}
		Process p = null;
		try {
			p = new ProcessBuilder("/system/bin/getprop", key)
					.redirectErrorStream(true).start();
			try (BufferedReader br = new BufferedReader(new InputStreamReader(
					p.getInputStream(), StandardCharsets.UTF_8))) {
				String line = br.readLine();
				return line == null ? null : line.trim();
			}
		} catch (Exception ignored) {
		} finally {
			if (p != null) p.destroyForcibly();
		}
		return null;
	}

	public static java.util.List<Integer> failingChecks(boolean strictBoot,
			boolean antiTamper, Context ctx) {
		java.util.List<Integer> found = new java.util.ArrayList<>();
		if (strictBoot) {
			found.addAll(bootFailures(
					readSystemProperty("ro.boot.verifiedbootstate"),
					readSystemProperty("ro.boot.flash.locked"),
					readSystemProperty("ro.boot.veritymode")));
		}
		if (antiTamper) {
			found.addAll(tamperFailures(debuggerAttached(),
					rootBinariesPresent(), magiskArtifactsPresent(),
					fridaArtifactsPresent(), xposedArtifactsPresent(),
					verifyAppSignature(ctx)));
		}
		return found;
	}

	static java.util.List<Integer> bootFailures(
			@androidx.annotation.Nullable String state,
			@androidx.annotation.Nullable String locked,
			@androidx.annotation.Nullable String verity) {
		java.util.List<Integer> found = new java.util.ArrayList<>();
		boolean green = state != null && "green".equalsIgnoreCase(state);
		boolean verityOff = verity != null
				&& "disabled".equalsIgnoreCase(verity);
		if (!green || verityOff) found.add(RESULT_VERIFIED_BOOT_NOT_GREEN);
		if (locked != null && !"1".equals(locked)) {
			found.add(RESULT_BOOTLOADER_UNLOCKED);
		}
		return found;
	}

	static java.util.List<Integer> tamperFailures(boolean debugger,
			boolean root, boolean magisk, boolean frida, boolean xposed,
			int signature) {
		java.util.List<Integer> found = new java.util.ArrayList<>();
		if (debugger) found.add(RESULT_DEBUGGER_ATTACHED);
		if (root) found.add(RESULT_ROOT_BINARY_FOUND);
		if (magisk) found.add(RESULT_MAGISK_FOUND);
		if (frida) found.add(RESULT_FRIDA_FOUND);
		if (xposed) found.add(RESULT_XPOSED_FOUND);
		if (signature != RESULT_OK) found.add(signature);
		return found;
	}

	public static String describe(int result, Context ctx) {
		switch (result) {
			case RESULT_OK:
				return "OK";
			case RESULT_VERIFIED_BOOT_NOT_GREEN:
				return ctx.getString(R.string.hardened_reason_verified_boot);
			case RESULT_BOOTLOADER_UNLOCKED:
				return ctx.getString(R.string.hardened_reason_bootloader);
			case RESULT_ROOT_BINARY_FOUND:
				return ctx.getString(R.string.hardened_reason_root);
			case RESULT_MAGISK_FOUND:
				return ctx.getString(R.string.hardened_reason_magisk);
			case RESULT_DEBUGGER_ATTACHED:
				return ctx.getString(R.string.hardened_reason_debugger);
			case RESULT_FRIDA_FOUND:
				return ctx.getString(R.string.hardened_reason_frida);
			case RESULT_XPOSED_FOUND:
				return ctx.getString(R.string.hardened_reason_xposed);
			case RESULT_ADB_DAEMON_LISTENING:
				return ctx.getString(R.string.hardened_reason_adb);
			default:
				return ctx.getString(R.string.hardened_reason_unknown, result);
		}
	}
}
