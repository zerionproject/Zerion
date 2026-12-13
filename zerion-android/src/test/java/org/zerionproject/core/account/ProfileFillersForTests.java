package org.zerionproject.core.account;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;

import static org.zerionproject.core.util.StringUtils.toHexString;

public final class ProfileFillersForTests {

	private ProfileFillersForTests() {
	}

	public static String addFiller(Context app) throws IOException {
		ProfileManager profiles = new ProfileManager(app, false);
		String id = profiles.generateProfileId();
		if (!profiles.createProfileDir(id) || !profiles.markNewFiller(id)) {
			throw new IOException("mark");
		}
		byte[] ciphertext = new byte[113];
		new SecureRandom().nextBytes(ciphertext);
		String hex = toHexString(ciphertext);
		File keyDir = profiles.getKeyDir(id);
		byte[] bytes = hex.getBytes(StandardCharsets.UTF_8);
		Files.write(new File(keyDir, "db.key.bak").toPath(), bytes);
		Files.write(new File(keyDir, "db.key.state").toPath(),
				AccountManagerImpl.keyState(hex)
						.getBytes(StandardCharsets.UTF_8));
		Files.write(new File(keyDir, "db.key").toPath(), bytes);
		if (!profiles.fillerIsWhole(id) || !profiles.isFiller(id)) {
			throw new IOException("filler");
		}
		return id;
	}

	public static boolean isFiller(Context app, String id) {
		return new ProfileManager(app, false).isFiller(id);
	}

	public static File markFile(Context app, String id) {
		return new ProfileManager(app, false).getDisplayNameFile(id);
	}
}
