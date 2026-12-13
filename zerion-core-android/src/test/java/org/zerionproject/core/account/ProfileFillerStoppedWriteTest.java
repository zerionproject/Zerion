package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.account.ProfileManager.FolderKind;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFillerStoppedWriteTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String WRONG = "wrong password";
	private static final List<String> WRITE_ORDER = Arrays.asList(
			"pending_identity_name", "display_name", "db.key.bak",
			"db.key.state", "db.key");

	private final List<File> dirs = new ArrayList<>();
	private ProfileTestDevice device;

	public ProfileFillerStoppedWriteTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
	}

	@After
	public void tearDown() {
		for (File dir : dirs) deleteTestDirectory(dir);
	}

	private void startOnAnotherDevice() {
		File dir = getTestDirectory();
		dirs.add(dir);
		device = new ProfileTestDevice(context, dir);
	}

	private String counts() {
		return device.folderIds().size() + " folders, "
				+ device.profileIds().size() + " profiles, "
				+ device.fillerIds().size() + " fillers";
	}

	private File keyDirOf(String id) {
		return new File(device.profileDir(id), "key");
	}

	private List<String> keyFilesOf(String id) {
		String[] names = keyDirOf(id).list();
		List<String> out = new ArrayList<>();
		if (names != null) out.addAll(Arrays.asList(names));
		Collections.sort(out);
		return out;
	}

	private void assertEveryFillerIsWhole(String step) {
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		for (String id : device.fillerIds()) {
			assertTrue(step + " " + id, reader.fillerIsWhole(id));
		}
	}

	private void assertNoOtherFolderIsAKeyedProfile(String step) {
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		for (String id : device.folderIds()) {
			if (id.equals("default")) continue;
			assertFalse(step + " " + id, reader.hasKeyFiles(id)
					&& reader.kindOf(id) != FolderKind.FILLER);
		}
	}

	private void stopAtTheWrite(String id, int write) throws Exception {
		File keyDir = keyDirOf(id);
		for (int i = write; i < WRITE_ORDER.size(); i++) {
			File f = new File(keyDir, WRITE_ORDER.get(i));
			byte[] bytes = Files.readAllBytes(f.toPath());
			assertTrue(f.delete());
			if (i == write) {
				Files.write(new File(keyDir, f.getName() + ".tmp").toPath(),
						bytes);
			}
		}
		List<String> left = new ArrayList<>(WRITE_ORDER.subList(0, write));
		left.add(WRITE_ORDER.get(write) + ".tmp");
		Collections.sort(left);
		assertEquals(left, keyFilesOf(id));
	}

	private static String signIn(AndroidAccountManager m, String password) {
		String outcome;
		try {
			m.signIn(password.toCharArray());
			outcome = "opens " + m.getActiveProfileId();
		} catch (DecryptionException e) {
			outcome = e.getDecryptionResult().name();
		}
		return outcome + ", " + m.failedSignInAttempts() + " failures";
	}

	@Test
	public void aTopUpStoppedAtAnyWriteIsFinishedAtTheNextStart()
			throws Exception {
		for (int write = 0; write < WRITE_ORDER.size(); write++) {
			String step = "stopped at the write of " + WRITE_ORDER.get(write);
			startOnAnotherDevice();
			device.addProfile("default", DECOY);
			device.restart();
			assertEquals(step, "8 folders, 1 profiles, 7 fillers", counts());
			String stopped = device.fillerIds().get(write);
			stopAtTheWrite(stopped, write);
			assertNoOtherFolderIsAKeyedProfile(step);

			device.queuedTopUps.clear();
			AndroidAccountManager m = device.newAccountManager();
			assertEquals(step, 1, device.queuedTopUps.size());
			assertTrue(step, m.accountExists());
			assertEquals(step, "INVALID_CIPHERTEXT, 1 failures",
					signIn(m, WRONG));
			assertEquals(step, Collections.singletonList("default"),
					device.profileIds());
			assertNoOtherFolderIsAKeyedProfile(step);

			device.runQueuedTopUps();

			assertFalse(step, device.profileDir(stopped).exists());
			assertEquals(step, "8 folders, 1 profiles, 7 fillers", counts());
			assertEveryFillerIsWhole(step);
			m.setErasePolicy(failures -> failures >= 2);
			assertEquals(step, "INVALID_CIPHERTEXT, 2 failures",
					signIn(m, WRONG));
			assertTrue(step, m.isEraseRequested());
			assertFalse(step, device.keyFile("default").exists());
		}
	}

	@Test
	public void aStoppedTopUpDoesNotStopTheProfileFromOpening()
			throws Exception {
		for (int write = 0; write < WRITE_ORDER.size(); write++) {
			String step = "stopped at the write of " + WRITE_ORDER.get(write);
			startOnAnotherDevice();
			device.addProfile("default", DECOY);
			SortedMap<String, String> profile = device.contentsOf("default");
			device.restart();
			String stopped = device.fillerIds().get(6 - write);
			stopAtTheWrite(stopped, write);

			AndroidAccountManager m = device.restart();

			assertFalse(step, device.profileDir(stopped).exists());
			assertEquals(step, "8 folders, 1 profiles, 7 fillers", counts());
			assertEveryFillerIsWhole(step);
			assertEquals(step, profile, device.contentsOf("default"));
			assertEquals(step, "opens default, 0 failures", signIn(m, DECOY));
		}
	}

	@Test
	public void aWriteErrorThatLeavesATempFileLeavesNoFolderBehind()
			throws Exception {
		for (String failing : WRITE_ORDER) {
			startOnAnotherDevice();
			device.addProfile("default", DECOY);
			device.failingWrite = failing;
			AndroidAccountManager m = device.newAccountManager(
					device.newProfileManagerWithFailingWrites());

			device.runQueuedTopUps();

			assertEquals(failing, 1, device.failedWrites.get());
			assertEquals(failing, Collections.singletonList("default"),
					device.folderIds());

			device.failingWrite = null;
			m.topUpFillers();

			assertEquals(failing, "8 folders, 1 profiles, 7 fillers",
					counts());
			assertEveryFillerIsWhole(failing);
			assertEquals(failing, "opens default, 0 failures",
					signIn(m, DECOY));
		}
	}

	@Test
	public void aFillerWithATempFileIsBuiltAgain() throws Exception {
		startOnAnotherDevice();
		device.addProfile("default", DECOY);
		device.restart();
		String withTemp = device.fillerIds().get(2);
		Files.write(new File(keyDirOf(withTemp), "db.key.state.tmp").toPath(),
				new byte[] {1});
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		assertEquals(FolderKind.FILLER, reader.kindOf(withTemp));
		assertFalse(reader.fillerIsWhole(withTemp));

		device.restart();

		assertFalse(device.profileDir(withTemp).exists());
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEveryFillerIsWhole("");
	}

	@Test
	public void onlyATempFileOfOneOfTheFiveNamesBelongsToAFiller()
			throws Exception {
		startOnAnotherDevice();
		device.addProfile("default", DECOY);
		device.restart();
		String other = device.fillerIds().get(4);
		Files.write(new File(keyDirOf(other), "lockout.tmp").toPath(),
				new byte[] {1});
		SortedMap<String, String> before = device.contentsOf(other);

		ProfileManager profiles = device.newProfileManager();

		assertEquals(FolderKind.PROFILE, profiles.kindOf(other));
		assertFalse(profiles.removeFiller(other));
		device.restart();
		assertEquals(before, device.contentsOf(other));
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
	}
}
