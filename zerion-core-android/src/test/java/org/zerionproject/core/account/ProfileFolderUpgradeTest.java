package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFolderUpgradeTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String HIDDEN = "hidden password";
	private static final String WRONG = "not a password";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;

	public ProfileFolderUpgradeTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	private void addProfileWithData(String id, String password, String name)
			throws Exception {
		device.addProfile(id, password);
		File root = device.profileDir(id);
		write(new File(root, "db/db.sqlite"), "database of " + id);
		write(new File(root, "key/display_name"), name);
		write(new File(root, "settings/profile.prefs"), "settings " + id);
		write(new File(root, "vault/items.bin"), "vault " + id);
	}

	private static void write(File f, String content) throws Exception {
		File parent = f.getParentFile();
		assertTrue(parent.isDirectory() || parent.mkdirs());
		Files.write(f.toPath(), content.getBytes(StandardCharsets.UTF_8));
	}

	private Map<String, SortedMap<String, String>> snapshot(
			List<String> ids) throws Exception {
		Map<String, SortedMap<String, String>> out = new LinkedHashMap<>();
		for (String id : ids) out.put(id, device.contentsOf(id));
		return out;
	}

	private void assertEveryFillerIsWhole() {
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		for (String id : device.fillerIds()) {
			assertTrue(id, reader.fillerIsWhole(id));
		}
	}

	@Test
	public void everyExistingFolderIsByteForByteTheSameAfterTheTopUp()
			throws Exception {
		addProfileWithData("default", DECOY, "Decoy");
		addProfileWithData("b7c1", HIDDEN, "Hidden");
		List<String> existing = device.folderIds();
		Map<String, SortedMap<String, String>> before = snapshot(existing);

		device.restart();

		assertEquals(8, device.folderIds().size());
		assertEquals(existing, device.profileIds());
		assertEquals(before, snapshot(existing));
		assertEveryFillerIsWhole();
	}

	@Test
	public void moreThanEightProfilesAreAllKeptUntouched() throws Exception {
		for (int i = 0; i < 9; i++) {
			addProfileWithData(i == 0 ? "default" : "profile-" + i,
					"password number " + i, "Name " + i);
		}
		List<String> existing = device.folderIds();
		Map<String, SortedMap<String, String>> before = snapshot(existing);

		device.restart();

		assertEquals(12, device.folderIds().size());
		assertEquals(existing, device.profileIds());
		assertEquals(3, device.fillerIds().size());
		assertEquals(before, snapshot(existing));
	}

	@Test
	public void aTopUpInterruptedAtAnyWriteIsFinishedAtTheNextStart()
			throws Exception {
		addProfileWithData("default", DECOY, "Decoy");
		addProfileWithData("b7c1", HIDDEN, "Hidden");
		List<String> existing = device.folderIds();
		Map<String, SortedMap<String, String>> before = snapshot(existing);
		String[][] leftBehind = {
				{},
				{"pending_identity_name"},
				{"pending_identity_name", "display_name"},
				{"pending_identity_name", "display_name", "db.key.bak"},
				{"pending_identity_name", "display_name", "db.key.bak",
						"db.key.state"},
		};
		for (String[] written : leftBehind) {
			device.restart();
			String interrupted = device.fillerIds().get(0);
			List<String> others = new ArrayList<>(device.fillerIds());
			others.remove(interrupted);
			List<String> keep = java.util.Arrays.asList(written);
			File keyDir = new File(device.profileDir(interrupted), "key");
			for (File f : keyDir.listFiles()) {
				if (!keep.contains(f.getName())) assertTrue(f.delete());
			}
			assertEquals(written.length, keyDir.list().length);

			device.restart();

			String step = "after " + keep;
			assertFalse(step, device.profileDir(interrupted).exists());
			assertEquals(step, 8, device.folderIds().size());
			assertEquals(step, existing, device.profileIds());
			assertTrue(step, device.fillerIds().containsAll(others));
			assertEquals(step, before, snapshot(existing));
			assertEveryFillerIsWhole();
		}
	}

	@Test
	public void aWholeFillerIsLeftAloneByTheNextStart() throws Exception {
		addProfileWithData("default", DECOY, "Decoy");
		device.restart();
		List<String> fillers = device.fillerIds();
		Map<String, SortedMap<String, String>> before = snapshot(fillers);

		device.restart();

		assertEquals(fillers, device.fillerIds());
		assertEquals(before, snapshot(fillers));
	}

	@Test
	public void fillersDoNotMakeTheCleanupRemoveAProfileWhoseKeysAreLost()
			throws Exception {
		addProfileWithData("default", DECOY, "Decoy");
		device.restart();
		assertEquals(8, device.folderIds().size());
		File keyDir = new File(device.profileDir("default"), "key");
		assertTrue(new File(keyDir, "db.key").delete());
		assertTrue(new File(keyDir, "db.key.bak").delete());
		assertTrue(new File(keyDir, "db.key.state").delete());

		device.restart();

		assertTrue(new File(device.profileDir("default"), "db/db.sqlite")
				.isFile());
		assertTrue(new File(device.profileDir("default"),
				"vault/items.bin").isFile());
	}

	@Test
	public void aPlaceholderLeftByAnEarlierDeletionCountsAsAProfile()
			throws Exception {
		device.addProfile("default", DECOY);
		AndroidAccountManager accountManager = device.newAccountManager();
		accountManager.signIn(DECOY.toCharArray());
		assertTrue(accountManager.deleteActiveProfile("default"));
		List<String> left = device.newProfileManager().listProfileIds();
		assertEquals(1, left.size());
		String placeholder = left.get(0);
		SortedMap<String, String> before = device.contentsOf(placeholder);

		AndroidAccountManager restarted = device.restart();

		assertEquals(8, device.folderIds().size());
		assertEquals(left, device.profileIds());
		assertEquals(before, device.contentsOf(placeholder));
		assertTrue(restarted.accountExists());
		int derivations = device.derivations.get();
		try {
			restarted.signIn(WRONG.toCharArray());
			fail();
		} catch (DecryptionException expected) {
		}
		assertEquals(AndroidAccountManager.MIN_TIMED_ATTEMPTS,
				device.derivations.get() - derivations);
		assertEquals(before, device.contentsOf(placeholder));
	}
}
