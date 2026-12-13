package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SortedMap;
import java.util.UUID;
import java.util.concurrent.Executor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFolderCountTest extends BrambleMockTestCase {

	private static final String FIRST = "first password 2@Hj";
	private static final String SECOND = "second password 4!Kd";
	private static final String THIRD = "third password 6#Mn";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;

	public ProfileFolderCountTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	private String counts() {
		return device.folderIds().size() + " folders, "
				+ device.profileIds().size() + " profiles, "
				+ device.fillerIds().size() + " fillers";
	}

	private void assertEveryFillerIsWhole() {
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		for (String id : device.fillerIds()) {
			assertTrue(id, reader.fillerIsWhole(id));
			assertEquals(id, UUID.fromString(id).toString());
		}
	}

	@Test
	public void beforeAnAccountExistsThereAreNoFolders() {
		AndroidAccountManager accountManager = device.restart();

		assertFalse(accountManager.accountExists());
		assertEquals("0 folders, 0 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
	}

	@Test
	public void theFirstAccountLeavesEightFolders() {
		AndroidAccountManager accountManager = device.newAccountManager();

		assertTrue(accountManager.createAccount("Alice",
				FIRST.toCharArray()));

		assertEquals("1 folders, 1 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
		device.runQueuedTopUps();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEquals(java.util.Collections.singletonList("default"),
				device.profileIds());
		assertFalse(device.fillerIds().contains("default"));
		assertEveryFillerIsWhole();
		assertTrue(accountManager.accountExists());
	}

	@Test
	public void creatingAProfileTakesTheFolderOfAFiller() throws Exception {
		device.addProfile("default", FIRST);
		AndroidAccountManager accountManager = device.restart();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		Set<String> fillersBefore = new HashSet<>(device.fillerIds());
		accountManager.signIn(FIRST.toCharArray());

		int built = device.fillersBuilt.get();

		String id = accountManager.scheduleProfileCreation("Second",
				SECOND.toCharArray());

		assertNotNull(id);
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		device.runQueuedTopUps();
		assertEquals(built, device.fillersBuilt.get());
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		assertTrue(device.profileIds().contains(id));
		assertTrue(fillersBefore.containsAll(device.fillerIds()));
		assertEveryFillerIsWhole();
	}

	@Test
	public void importingAProfileTakesTheFolderOfAFiller() throws Exception {
		device.addProfile("default", FIRST);
		AndroidAccountManager accountManager = device.restart();

		String id = accountManager.importProfile("Imported",
				SECOND.toCharArray(), new byte[10],
				new byte[SecretKey.LENGTH]);

		assertNotNull(id);
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		assertTrue(new File(device.profileDir(id), "db/db.sqlite").isFile());
		assertEveryFillerIsWhole();
	}

	@Test
	public void aFirstImportOnAnEmptyDeviceLeavesEightFolders() {
		AndroidAccountManager accountManager = device.newAccountManager();

		String id = accountManager.importProfile("Imported",
				FIRST.toCharArray(), new byte[10],
				new byte[SecretKey.LENGTH]);

		assertNotNull(id);
		assertEquals("1 folders, 1 profiles, 0 fillers", counts());
		device.runQueuedTopUps();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
	}

	@Test
	public void aNinthProfileIsCreatedAndTheCountGoesUpByFour()
			throws Exception {
		for (int i = 0; i < 8; i++) {
			device.addProfile(i == 0 ? "default" : "profile-" + i,
					"password number " + i);
		}
		AndroidAccountManager accountManager = device.restart();
		assertEquals("8 folders, 8 profiles, 0 fillers", counts());
		accountManager.signIn("password number 0".toCharArray());

		String ninth = accountManager.scheduleProfileCreation("Ninth",
				FIRST.toCharArray());

		assertNotNull(ninth);
		assertEquals("9 folders, 9 profiles, 0 fillers", counts());
		device.runQueuedTopUps();
		assertEquals("12 folders, 9 profiles, 3 fillers", counts());

		String tenth = accountManager.scheduleProfileCreation("Tenth",
				SECOND.toCharArray());

		assertNotNull(tenth);
		assertEquals("12 folders, 10 profiles, 2 fillers", counts());
		device.addProfile("profile-11", "password number 11");
		device.addProfile("profile-12", "password number 12");
		device.addProfile("profile-13", "password number 13");
		device.restart();
		assertEquals("16 folders, 13 profiles, 3 fillers", counts());
		assertEveryFillerIsWhole();
	}

	@Test
	public void aRefusedCreationLeavesTheCountAsItWas() throws Exception {
		device.addProfile("default", FIRST);
		device.addProfile("b7c1", SECOND);
		AndroidAccountManager accountManager = device.restart();
		accountManager.signIn(FIRST.toCharArray());
		List<String> before = device.folderIds();

		assertEquals(null, accountManager.scheduleProfileCreation("Third",
				SECOND.toCharArray()));
		assertEquals(null, accountManager.scheduleProfileCreation("Third",
				new char[0]));

		assertEquals(before, device.folderIds());
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
	}

	@Test
	public void aCreationThatFailsOnDiskIsToppedUpAgainAtTheNextStart() throws Exception {
		device.addProfile("default", FIRST);
		device.restart();
		AndroidAccountManager accountManager = device.newAccountManager(
				device.newProfileManagerThatCannotAddProfiles());
		accountManager.signIn(FIRST.toCharArray());

		assertEquals(null, accountManager.scheduleProfileCreation("Second",
				SECOND.toCharArray()));

		assertEquals("7 folders, 1 profiles, 6 fillers", counts());
		device.runQueuedTopUps();
		assertEquals("7 folders, 1 profiles, 6 fillers", counts());
		device.restart();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
	}

	@Test
	public void noFileListsTheFillers() throws Exception {
		device.addProfile("default", FIRST);
		AndroidAccountManager accountManager = device.restart();
		accountManager.signIn(FIRST.toCharArray());
		assertNotNull(accountManager.scheduleProfileCreation("Second",
				SECOND.toCharArray()));
		List<String> fillers = device.fillerIds();
		File profilesRoot = new File(device.filesDir, "profiles");

		for (File f : profilesRoot.listFiles()) {
			assertTrue(f.getName(), f.isDirectory());
		}
		List<File> outside = new ArrayList<>();
		collectFilesOutside(testDir, profilesRoot, outside);
		for (File f : outside) {
			String text = f.getName() + "\n" + new String(
					Files.readAllBytes(f.toPath()),
					StandardCharsets.ISO_8859_1);
			for (String id : fillers) {
				assertFalse(f + " names " + id, text.contains(id));
			}
		}
	}

	private static void collectFilesOutside(File dir, File skip,
			List<File> out) {
		File[] children = dir.listFiles();
		if (children == null) return;
		for (File c : children) {
			if (c.equals(skip)) continue;
			if (c.isDirectory()) collectFilesOutside(c, skip, out);
			else out.add(c);
		}
	}

	@Test
	public void aFillerHasTheFilesOfAProfileThatWasNeverOpened()
			throws Exception {
		device.addProfile("default", FIRST);
		AndroidAccountManager accountManager = device.newAccountManager(
				device.newSealingProfileManager());
		accountManager.signIn(FIRST.toCharArray());
		String name = "Zoë K";

		String id = accountManager.scheduleProfileCreation(name,
				SECOND.toCharArray());
		device.runQueuedTopUps();

		assertNotNull(id);
		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		SortedMap<String, Long> profile = device.shapeOf(id);
		assertEquals("[, db, key, key/db.key, key/db.key.bak,"
				+ " key/db.key.state, key/display_name,"
				+ " key/pending_identity_name]",
				profile.keySet().toString());
		long sealedName = 12 + name.getBytes(StandardCharsets.UTF_8).length
				+ 16;
		assertEquals(sealedName, (long) profile.get("key/display_name"));
		assertEquals(sealedName,
				(long) profile.get("key/pending_identity_name"));
		for (String filler : device.fillerIds()) {
			SortedMap<String, Long> shape = device.shapeOf(filler);
			assertEquals(profile.keySet(), shape.keySet());
			for (String keyFile : new String[] {"key/db.key",
					"key/db.key.bak", "key/db.key.state"}) {
				assertEquals(keyFile, profile.get(keyFile),
						shape.get(keyFile));
			}
			long sealed = shape.get("key/display_name");
			assertEquals(sealed,
					(long) shape.get("key/pending_identity_name"));
			assertTrue("" + sealed, sealed >= 12 + 3 + 16
					&& sealed <= 12 + 18 + 16);
		}
	}

	@Test
	public void everyKeyFileHasAStrengthenerKeyOfItsOwn() throws Exception {
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		AndroidAccountManager accountManager = device.newAccountManager();
		assertTrue(accountManager.createAccount("Alice",
				FIRST.toCharArray()));
		device.runQueuedTopUps();

		assertEquals(generationsInKeyFiles(),
				device.strengthener.liveGenerations());
		assertEquals(8, generationsInKeyFiles().size());

		assertNotNull(accountManager.scheduleProfileCreation("Second",
				SECOND.toCharArray()));

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		assertEquals(generationsInKeyFiles(),
				device.strengthener.liveGenerations());
		assertEquals(8, generationsInKeyFiles().size());
	}

	private Set<Integer> generationsInKeyFiles() throws Exception {
		Set<Integer> out = new java.util.TreeSet<>();
		for (String id : device.folderIds()) {
			Integer generation = device.generationOf(id);
			assertNotNull(id, generation);
			assertTrue("shared with another folder", out.add(generation));
		}
		return out;
	}

	@Test
	public void buildingFillersDerivesNoKey() throws Exception {
		device.addProfile("default", FIRST);
		int before = device.derivations.get();

		device.restart();

		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEquals(before, device.derivations.get());
		assertEquals(7, device.fillersBuilt.get());
	}

	@Test
	public void aSecondStartChangesNothing() throws Exception {
		device.addProfile("default", FIRST);
		device.restart();
		List<String> ids = device.folderIds();
		List<SortedMap<String, String>> before = new ArrayList<>();
		for (String id : ids) before.add(device.contentsOf(id));

		device.restart();

		assertEquals(ids, device.folderIds());
		for (int i = 0; i < ids.size(); i++) {
			assertEquals(before.get(i), device.contentsOf(ids.get(i)));
		}
		assertEquals(7, device.fillersBuilt.get());
	}

	@Test
	public void onlyTheProcessThatMaintainsStorageAddsFillers()
			throws Exception {
		device.addProfile("default", FIRST);
		List<Runnable> queued = new ArrayList<>();
		Executor executor = queued::add;
		AndroidAccountManager other = device.newAccountManager(
				device.newProfileManagerOutsideTheMainProcess());

		other.scheduleFillerTopUp(executor);
		other.topUpFillers();

		assertTrue(queued.isEmpty());
		assertTrue(device.queuedTopUps.isEmpty());
		assertEquals("1 folders, 1 profiles, 0 fillers", counts());

		device.newAccountManager().scheduleFillerTopUp(executor);

		assertEquals(1, queued.size());
		assertEquals("1 folders, 1 profiles, 0 fillers", counts());
		queued.get(0).run();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
	}

	@Test
	public void anEraseRequestShredsEveryKeyAndStopsTheTopUp()
			throws Exception {
		device.addProfile("default", FIRST);
		device.addProfile("b7c1", SECOND);
		AndroidAccountManager accountManager = device.restart();
		accountManager.setErasePolicy(failures -> failures >= 1);
		List<String> all = device.folderIds();
		assertEquals(8, all.size());

		try {
			accountManager.signIn(THIRD.toCharArray());
			fail();
		} catch (DecryptionException expected) {
		}

		assertTrue(accountManager.isEraseRequested());
		for (String id : all) {
			assertFalse(id, device.keyFile(id).exists());
		}
		int built = device.fillersBuilt.get();
		accountManager.topUpFillers();
		assertEquals(built, device.fillersBuilt.get());
	}
}
