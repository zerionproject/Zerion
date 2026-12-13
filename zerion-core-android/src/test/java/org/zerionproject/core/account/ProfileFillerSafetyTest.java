package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.account.ProfileManager.FolderKind;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFillerSafetyTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String HIDDEN = "hidden password";
	private static final String FRESH = "fresh password";
	private static final String WRONG = "wrong password";
	private static final List<String> REMOVAL_ORDER = Arrays.asList(
			"db.key", "db.key.bak", "db.key.state", "pending_identity_name",
			"display_name");
	private static final long LONG_AGO = 1_600_000_000_000L;

	private final File testDir = getTestDirectory();
	private final List<File> otherDirs = new ArrayList<>();
	private ProfileTestDevice device;

	public ProfileFillerSafetyTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
		for (File dir : otherDirs) deleteTestDirectory(dir);
	}

	private void startOnAnotherDevice() {
		File dir = getTestDirectory();
		otherDirs.add(dir);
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

	private static List<String> sorted(List<String> names) {
		List<String> out = new ArrayList<>(names);
		Collections.sort(out);
		return out;
	}

	private void assertEveryFillerIsWhole() {
		ProfileManager reader =
				device.newProfileManagerOutsideTheMainProcess();
		for (String id : device.fillerIds()) {
			assertTrue(id, reader.fillerIsWhole(id));
		}
	}

	private void seal(File target, String value) throws Exception {
		new ProfileMetadataCrypto(device.metadataKeys).writeEncrypted(target,
				value);
	}

	private boolean opens(AndroidAccountManager m, String password) {
		try {
			m.signIn(password.toCharArray());
			return true;
		} catch (DecryptionException e) {
			return false;
		}
	}

	@Test
	public void aRemovalStoppedAfterAnyStepLeavesAFillerOrNothing()
			throws Exception {
		for (int deleted = 0; deleted <= 4; deleted++) {
			String step = "stopped after " + deleted + " files";
			startOnAnotherDevice();
			device.addProfile("default", DECOY);
			SortedMap<String, String> profile = device.contentsOf("default");
			device.restart();
			assertEquals(step, "8 folders, 1 profiles, 7 fillers", counts());
			List<String> fillers = device.fillerIds();
			AndroidAccountManager m = device.newAccountManager(
					device.newProfileManagerThatStopsARemovalAfter(deleted));
			device.queuedTopUps.clear();
			m.signIn(DECOY.toCharArray());

			try {
				m.scheduleProfileCreation("Second", FRESH.toCharArray());
				fail(step);
			} catch (ProfileTestDevice.SimulatedStop expected) {
			}

			List<String> touched = new ArrayList<>();
			for (String id : fillers) {
				if (keyFilesOf(id).size() != 5) touched.add(id);
			}
			assertEquals(step, deleted == 0 ? 0 : 1, touched.size());
			for (String id : touched) {
				assertEquals(step, sorted(REMOVAL_ORDER.subList(deleted, 5)),
						keyFilesOf(id));
			}
			assertEquals(step, Collections.singletonList("default"),
					device.profileIds());
			assertEquals(step, fillers, device.fillerIds());

			AndroidAccountManager restarted = device.restart();

			for (String id : touched) {
				assertFalse(step, device.profileDir(id).exists());
			}
			assertEquals(step, "8 folders, 1 profiles, 7 fillers", counts());
			assertEveryFillerIsWhole();
			assertEquals(step, profile, device.contentsOf("default"));
			assertTrue(step, opens(restarted, DECOY));
		}
	}

	@Test
	public void aRemovalStoppedBetweenTheFoldersIsFinishedAtTheNextStart()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		List<String> fillers = device.fillerIds();
		String filesGone = fillers.get(0);
		String keyFolderGone = fillers.get(1);
		String onlyTheFolder = fillers.get(2);
		for (File f : keyDirOf(filesGone).listFiles()) assertTrue(f.delete());
		deleteTestDirectory(keyDirOf(keyFolderGone));
		deleteTestDirectory(keyDirOf(onlyTheFolder));
		deleteTestDirectory(new File(device.profileDir(onlyTheFolder), "db"));

		device.restart();

		for (String id : new String[] {filesGone, keyFolderGone,
				onlyTheFolder}) {
			assertFalse(id, device.profileDir(id).exists());
		}
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEveryFillerIsWhole();
	}

	@Test
	public void aStoppedCleanupOfAFailedFillerIsFinishedAtTheNextStart()
			throws Exception {
		device.addProfile("default", DECOY);
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		device.strengthener.refuseNew = true;
		device.newAccountManager(
				device.newProfileManagerThatStopsARemovalAfter(1));

		try {
			device.runQueuedTopUps();
			fail();
		} catch (ProfileTestDevice.SimulatedStop expected) {
		}

		List<String> left = device.folderIds();
		left.remove("default");
		assertEquals(1, left.size());
		assertEquals(Collections.singletonList("display_name"),
				keyFilesOf(left.get(0)));
		assertEquals(left, device.fillerIds());
		assertEquals(Collections.singletonList("default"),
				device.profileIds());

		device.strengthener.refuseNew = false;
		device.restart();

		assertFalse(device.profileDir(left.get(0)).exists());
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEveryFillerIsWhole();
	}

	private AndroidAccountManager twoProfilesWithoutFillers()
			throws Exception {
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		AndroidAccountManager first = device.newAccountManager();
		assertTrue(first.createAccount("Alice", DECOY.toCharArray()));
		assertNotNull(first.scheduleProfileCreation("Second",
				HIDDEN.toCharArray()));
		device.queuedTopUps.clear();
		assertEquals("2 folders, 2 profiles, 0 fillers", counts());
		return first;
	}

	private Map<Integer, Integer> strengthenerKeys() {
		Map<Integer, Integer> out = new LinkedHashMap<>();
		for (int generation : device.strengthener.liveGenerations()) {
			out.put(generation, device.strengthener.keyOf(generation));
		}
		return out;
	}

	@Test
	public void aLostAliasListingNeverLetsAFillerTakeTheKeyOfAProfile()
			throws Exception {
		twoProfilesWithoutFillers();
		Map<Integer, Integer> keys = strengthenerKeys();
		assertEquals(new TreeSet<>(Arrays.asList(2, 3)), keys.keySet());
		int built = device.fillersBuilt.get();

		device.strengthener.startAgainWithoutAnAliasListing();
		device.strengthener.replacesExistingKeys = true;
		AndroidAccountManager m = device.restart();

		assertEquals(1, device.strengthener.currentGeneration());
		assertEquals("2 folders, 2 profiles, 0 fillers", counts());
		assertEquals(built, device.fillersBuilt.get());
		assertEquals(keys, strengthenerKeys());
		assertTrue(opens(m, DECOY));
		assertTrue(opens(device.restart(), HIDDEN));
		assertEquals("2 folders, 2 profiles, 0 fillers", counts());

		device.strengthener.aliasListingLost = false;
		device.strengthener.current = 0;
		device.restart();

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		Set<Integer> named = new HashSet<>();
		for (String id : device.folderIds()) {
			assertTrue(id, named.add(device.generationOf(id)));
		}
		for (String id : device.fillerIds()) {
			assertTrue(id, device.generationOf(id) > 3);
		}
		assertEquals(keys.get(2), device.strengthener.keyOf(2));
		assertEquals(keys.get(3), device.strengthener.keyOf(3));
		assertTrue(opens(device.restart(), DECOY));
	}

	@Test
	public void aLaterWholeListingLetsTheSameProcessBuildFillers()
			throws Exception {
		twoProfilesWithoutFillers();
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithoutAnAliasListing();
		AndroidAccountManager m = device.restart();
		assertEquals(1, device.strengthener.currentGeneration());
		assertEquals("2 folders, 2 profiles, 0 fillers", counts());

		device.strengthener.listEveryAliasAgainInTheSameProcess();
		m.topUpFillers();

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		for (String id : device.fillerIds()) {
			assertTrue(id, device.generationOf(id) > 3);
		}
		assertEquals(keys.get(2), device.strengthener.keyOf(2));
		assertEquals(keys.get(3), device.strengthener.keyOf(3));
	}

	@Test
	public void aKeylessFolderWithDataStaysWhileNoMarkCanBeRead()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		File data = new File(device.profileDir("default"), "db/db.sqlite");
		Files.write(data.toPath(), new byte[] {1});
		for (String name : new String[] {"db.key", "db.key.bak"}) {
			assertTrue(new File(keyDirOf("default"), name).delete());
		}
		List<String> all = device.folderIds();

		device.metadataKeys.unusable = true;
		ProfileManager locked = device.newProfileManager();

		for (String id : all) {
			if (!id.equals("default")) {
				assertEquals(id, FolderKind.UNKNOWN, locked.kindOf(id));
			}
		}
		assertTrue(data.isFile());
		assertEquals(all, device.folderIds());
		device.metadataKeys.unusable = false;
		device.newProfileManager();
		assertTrue(data.isFile());
	}

	@Test
	public void theFolderOfTheSessionIsNeverRemovedAsAFiller()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		String filler = device.fillerIds().get(0);
		SortedMap<String, String> before = device.contentsOf(filler);
		ProfileManager inSession = device.newProfileManager();
		assertEquals(FolderKind.FILLER, inSession.kindOf(filler));
		inSession.startSession(filler);

		assertFalse(inSession.removeFiller(filler));

		assertEquals(before, device.contentsOf(filler));
		assertTrue(device.newProfileManager().removeFiller(filler));
		assertFalse(device.profileDir(filler).exists());
	}

	@Test
	public void noFillerIsBuiltWhileAKeyFileCannotBeRead() throws Exception {
		twoProfilesWithoutFillers();
		Map<Integer, Integer> keys = strengthenerKeys();
		String any = device.folderIds().get(0);
		File backup = new File(keyDirOf(any), "db.key.bak");
		byte[] whole = Files.readAllBytes(backup.toPath());
		Files.write(backup.toPath(),
				"not a key file".getBytes(StandardCharsets.UTF_8));

		device.restart();

		assertEquals("2 folders, 2 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
		assertEquals(keys, strengthenerKeys());

		Files.write(backup.toPath(), whole);
		device.restart();

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
	}

	@Test
	public void aFillerIsOnlyBuiltUnderANumberAboveEveryKeyFile()
			throws Exception {
		twoProfilesWithoutFillers();
		Map<Integer, Integer> keys = strengthenerKeys();

		device.strengthener.givesNoHigherNumber = true;
		device.restart();

		assertEquals("2 folders, 2 profiles, 0 fillers", counts());
		assertEquals(keys, strengthenerKeys());

		device.strengthener.givesNoHigherNumber = false;
		device.restart();

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		for (String id : device.fillerIds()) {
			assertTrue(id, device.generationOf(id) > 3);
		}
	}

	@Test
	public void aNameSealedUnderTheOlderKeyIsNotRewrittenByAnyScan()
			throws Exception {
		device.addProfile("default", DECOY);
		device.addProfile("b7c1", HIDDEN);
		device.metadataKeys.unusableAliases.add(
				ProfileMetadataCrypto.KEY_ALIAS);
		seal(new File(keyDirOf("b7c1"), "display_name"), "Hidden");
		seal(new File(keyDirOf("b7c1"), "pending_identity_name"), "Hidden");
		device.metadataKeys.unusableAliases.clear();
		for (File f : keyDirOf("b7c1").listFiles()) {
			assertTrue(f.setLastModified(LONG_AGO));
		}
		assertTrue(keyDirOf("b7c1").setLastModified(LONG_AGO));
		SortedMap<String, String> before = device.contentsOf("b7c1");

		AndroidAccountManager m = device.newAccountManager(
				device.newSealingProfileManager());
		device.runQueuedTopUps();

		assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		assertEquals(before, device.contentsOf("b7c1"));
		assertFalse(opens(m, WRONG));
		assertEquals(before, device.contentsOf("b7c1"));
		assertTrue(opens(m, DECOY));
		assertEquals("default", m.getActiveProfileId());
		assertEquals(before, device.contentsOf("b7c1"));
		assertNotNull(m.scheduleProfileCreation("Third",
				FRESH.toCharArray()));
		device.runQueuedTopUps();
		assertEquals("8 folders, 3 profiles, 5 fillers", counts());
		assertEquals(before, device.contentsOf("b7c1"));
		ProfileManager scanning = device.newSealingProfileManager();
		assertEquals(FolderKind.PROFILE, scanning.kindOf("b7c1"));
		assertFalse(scanning.removeFiller("b7c1"));
		assertEquals(before, device.contentsOf("b7c1"));

		assertEquals("Hidden", scanning.readDisplayName("b7c1"));
		assertNotEquals(before, device.contentsOf("b7c1"));
	}

	@Test
	public void aMarkSealedUnderTheOlderKeyIsReadWithoutRewritingIt()
			throws Exception {
		device.addProfile("default", DECOY);
		device.metadataKeys.unusableAliases.add(
				ProfileMetadataCrypto.KEY_ALIAS);
		device.restart();
		List<String> fillers = device.fillerIds();
		assertEquals(7, fillers.size());
		Map<String, SortedMap<String, String>> before =
				new LinkedHashMap<>();
		for (String id : fillers) {
			for (File f : keyDirOf(id).listFiles()) {
				assertTrue(f.setLastModified(LONG_AGO));
			}
			assertTrue(keyDirOf(id).setLastModified(LONG_AGO));
			before.put(id, device.contentsOf(id));
		}
		device.metadataKeys.unusableAliases.clear();
		seal(new File(testDir, "makes-the-newer-key"), "x");

		AndroidAccountManager m = device.restart();
		assertFalse(opens(m, WRONG));
		assertTrue(opens(m, DECOY));

		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		for (String id : before.keySet()) {
			assertEquals(id, before.get(id), device.contentsOf(id));
		}
	}

	@Test
	public void whileThePhoneIsLockedNothingIsAddedAndNoKeyedFolderRemoved()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		List<String> fillers = device.fillerIds();
		deleteTestDirectory(device.profileDir(fillers.get(0)));
		deleteTestDirectory(device.profileDir(fillers.get(1)));
		String half = fillers.get(2);
		assertTrue(device.keyFile(half).delete());
		List<String> all = device.folderIds();
		assertEquals(6, all.size());
		int built = device.fillersBuilt.get();
		Map<String, SortedMap<String, String>> before =
				new LinkedHashMap<>();
		for (String id : all) before.put(id, device.contentsOf(id));

		device.metadataKeys.unusableAliases.add(
				ProfileMetadataCrypto.KEY_ALIAS);
		ProfileManager locked = device.newProfileManager();
		AndroidAccountManager m = device.newAccountManager(locked);
		device.runQueuedTopUps();

		assertEquals(FolderKind.UNKNOWN, locked.kindOf(half));
		assertEquals(FolderKind.UNKNOWN, locked.kindOf(fillers.get(3)));
		assertEquals(FolderKind.PROFILE, locked.kindOf("default"));
		assertFalse(locked.removeFiller(fillers.get(3)));
		assertEquals(all, device.folderIds());
		assertEquals(all, device.profileIds());
		assertEquals(built, device.fillersBuilt.get());
		assertTrue(m.accountExists());
		assertFalse(opens(m, WRONG));
		assertTrue(opens(m, DECOY));
		assertEquals("default", m.getActiveProfileId());
		for (String id : all) {
			assertEquals(id, before.get(id), device.contentsOf(id));
		}

		device.metadataKeys.unusableAliases.clear();
		assertEquals(FolderKind.FILLER, locked.kindOf(fillers.get(3)));
		device.restart();

		assertFalse(device.profileDir(half).exists());
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEveryFillerIsWhole();
	}

	@Test
	public void fillersBuiltWhileThePhoneIsLockedAreKnownLockedAndUnlocked()
			throws Exception {
		device.addProfile("default", DECOY);
		device.metadataKeys.unusableAliases.add(
				ProfileMetadataCrypto.KEY_ALIAS);

		device.restart();

		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		List<String> fillers = device.fillerIds();
		device.restart();
		assertEquals(fillers, device.fillerIds());
		assertEquals(7, device.fillersBuilt.get());

		device.metadataKeys.unusableAliases.clear();
		device.restart();

		assertEquals(fillers, device.fillerIds());
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		assertEquals(7, device.fillersBuilt.get());
	}

	@Test
	public void oneProfileManagerFollowsACreationAndARemoval()
			throws Exception {
		device.addProfile("default", DECOY);
		ProfileManager profiles = device.newProfileManager();
		AndroidAccountManager m = device.newAccountManager(profiles);
		device.runQueuedTopUps();
		List<String> fillers = profiles.listFillerIds();
		assertEquals(7, fillers.size());
		assertEquals(fillers, profiles.listFillerIds());
		m.signIn(DECOY.toCharArray());

		String created = m.scheduleProfileCreation("Second",
				FRESH.toCharArray());

		assertNotNull(created);
		List<String> gone = new ArrayList<>(fillers);
		gone.removeAll(profiles.listFillerIds());
		assertEquals(1, gone.size());
		assertFalse(profiles.isFiller(gone.get(0)));
		assertFalse(profiles.listProfileIds().contains(gone.get(0)));
		assertEquals(FolderKind.PROFILE, profiles.kindOf(created));
		assertEquals(Arrays.asList(created, "default").size(),
				profiles.listProfileIdsWithoutFillers().size());
		assertTrue(profiles.listProfileIdsWithoutFillers()
				.contains(created));
		device.runQueuedTopUps();
		assertEquals(6, profiles.listFillerIds().size());
		assertEquals(8, profiles.listProfileIds().size());

		String changed = profiles.listFillerIds().get(0);
		File mark = new File(keyDirOf(changed), "display_name");
		byte[] sealed = Files.readAllBytes(mark.toPath());
		byte[] damaged = sealed.clone();
		damaged[damaged.length - 1] ^= 1;
		Files.write(mark.toPath(), damaged);
		assertTrue(mark.setLastModified(LONG_AGO));
		assertEquals(FolderKind.PROFILE, profiles.kindOf(changed));
		assertFalse(profiles.removeFiller(changed));
		Files.write(mark.toPath(), sealed);
		assertEquals(FolderKind.FILLER, profiles.kindOf(changed));

		device.metadataKeys.unusable = true;
		assertEquals(FolderKind.FILLER, profiles.kindOf(changed));
		assertFalse(profiles.removeFiller(changed));
		assertTrue(device.profileDir(changed).isDirectory());
		device.metadataKeys.unusable = false;
		assertTrue(profiles.removeFiller(changed));
		assertFalse(profiles.isFiller(changed));
		assertEquals(5, profiles.listFillerIds().size());
	}

	@Test
	public void whenOneFillerCannotBeRemovedAnotherIsTaken()
			throws Exception {
		for (int round = 0; round < 4; round++) {
			startOnAnotherDevice();
			device.addProfile("default", DECOY);
			device.restart();
			List<String> fillers = device.fillerIds();
			String removable = fillers.get(round + 2);
			Set<String> stuck = new HashSet<>(fillers);
			stuck.remove(removable);
			AndroidAccountManager m = device.newAccountManager(
					device.newProfileManagerThatCannotRemove(stuck));
			device.queuedTopUps.clear();
			m.signIn(DECOY.toCharArray());

			assertNotNull(m.scheduleProfileCreation("Second",
					FRESH.toCharArray()));

			assertFalse(device.profileDir(removable).exists());
			assertEquals("8 folders, 2 profiles, 6 fillers", counts());
			device.runQueuedTopUps();
			assertEquals("8 folders, 2 profiles, 6 fillers", counts());
		}
	}

	@Test
	public void whenNoFillerCanBeRemovedTheProfileIsStillCreated()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		int built = device.fillersBuilt.get();
		AndroidAccountManager m = device.newAccountManager(
				device.newProfileManagerThatCannotRemove(
						new HashSet<>(device.fillerIds())));
		device.queuedTopUps.clear();
		m.signIn(DECOY.toCharArray());

		assertNotNull(m.scheduleProfileCreation("Second",
				FRESH.toCharArray()));

		assertEquals("9 folders, 2 profiles, 7 fillers", counts());
		assertEquals(built, device.fillersBuilt.get());
		assertEquals(1, device.queuedTopUps.size());
		device.runQueuedTopUps();
		assertEquals("12 folders, 2 profiles, 10 fillers", counts());
	}

	@Test
	public void theTopUpAfterACreationOrAnImportIsHandedOver()
			throws Exception {
		AndroidAccountManager m = device.newAccountManager();
		device.queuedTopUps.clear();

		assertTrue(m.createAccount("Alice", DECOY.toCharArray()));

		assertEquals("1 folders, 1 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
		assertEquals(1, device.queuedTopUps.size());
		device.queuedTopUps.clear();

		assertNotNull(m.scheduleProfileCreation("Second",
				FRESH.toCharArray()));

		assertEquals("2 folders, 2 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
		assertEquals(1, device.queuedTopUps.size());
		device.queuedTopUps.clear();

		assertNotNull(m.importProfile("Restored", HIDDEN.toCharArray(),
				new byte[10], new byte[SecretKey.LENGTH]));

		assertEquals("3 folders, 3 profiles, 0 fillers", counts());
		assertEquals(0, device.fillersBuilt.get());
		assertEquals(1, device.queuedTopUps.size());
		device.runQueuedTopUps();
		assertEquals("8 folders, 3 profiles, 5 fillers", counts());
		assertEquals(5, device.fillersBuilt.get());
	}

	@Test
	public void aHandedOverTopUpDoesNothingOnceAnEraseIsRequested()
			throws Exception {
		device.addProfile("default", DECOY);
		AndroidAccountManager m = device.newAccountManager();
		assertEquals(1, device.queuedTopUps.size());
		m.setErasePolicy(failures -> failures >= 1);
		assertFalse(opens(m, WRONG));
		assertTrue(m.isEraseRequested());

		device.runQueuedTopUps();

		assertEquals(0, device.fillersBuilt.get());
		assertTrue(device.fillerIds().isEmpty());
		assertTrue(device.folderIds().size() <= 1);
	}

	@Test
	public void onlyAFolderWithTheWholeShapeOfAFillerIsOne()
			throws Exception {
		device.addProfile("default", DECOY);
		device.restart();
		List<String> fillers = device.fillerIds();
		String extraKeyFile = fillers.get(0);
		String databaseFile = fillers.get(1);
		String extraFolder = fillers.get(2);
		String otherPendingName = fillers.get(3);
		String noPendingName = fillers.get(4);
		String otherLetters = fillers.get(5);
		String untouched = fillers.get(6);
		Files.write(new File(keyDirOf(extraKeyFile), "lockout").toPath(),
				new byte[] {1});
		Files.write(new File(device.profileDir(databaseFile),
				"db/db.sqlite").toPath(), new byte[] {1});
		assertTrue(new File(device.profileDir(extraFolder), "settings")
				.mkdir());
		seal(new File(keyDirOf(otherPendingName), "display_name"),
				FillerMark.LEAD + "a");
		seal(new File(keyDirOf(otherPendingName), "pending_identity_name"),
				FillerMark.LEAD + "zzzzzzzzzzzzzzz");
		assertTrue(new File(keyDirOf(noPendingName),
				"pending_identity_name").delete());
		seal(new File(keyDirOf(otherLetters), "display_name"),
				FillerMark.LEAD + "Abc");
		seal(new File(keyDirOf(otherLetters), "pending_identity_name"),
				FillerMark.LEAD + "Abc");
		List<String> changed = fillers.subList(0, 6);
		Map<String, SortedMap<String, String>> before =
				new LinkedHashMap<>();
		for (String id : changed) before.put(id, device.contentsOf(id));

		ProfileManager profiles = device.newProfileManager();
		for (String id : changed) {
			assertEquals(id, FolderKind.PROFILE, profiles.kindOf(id));
			assertFalse(id, profiles.removeFiller(id));
		}
		assertEquals(FolderKind.FILLER, profiles.kindOf(untouched));
		AndroidAccountManager m = device.restart();

		assertEquals("8 folders, 7 profiles, 1 fillers", counts());
		int derivations = device.derivations.get();
		assertFalse(opens(m, WRONG));
		assertEquals(Math.max(7, AndroidAccountManager.MIN_TIMED_ATTEMPTS),
				device.derivations.get() - derivations);
		assertTrue(opens(m, DECOY));
		assertNotNull(m.scheduleProfileCreation("Second",
				FRESH.toCharArray()));
		device.runQueuedTopUps();

		assertFalse(device.profileDir(untouched).exists());
		assertEquals("8 folders, 8 profiles, 0 fillers", counts());
		for (String id : changed) {
			assertEquals(id, before.get(id), device.contentsOf(id));
		}
	}

	@Test
	public void onlyAProfileWithAKeyFileMakesAnAccount() throws Exception {
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		AndroidAccountManager first = device.newAccountManager();
		assertFalse(first.accountExists());
		assertTrue(first.createAccount("Alice", DECOY.toCharArray()));
		device.runQueuedTopUps();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
		String profile = device.profileIds().get(0);
		File database = new File(device.profileDir(profile), "db");
		assertTrue(database.isDirectory() || database.mkdirs());
		Files.write(new File(database, "db.sqlite").toPath(),
				new byte[] {1});
		assertTrue(device.restart().accountExists());
		Set<Integer> fillerGenerations = new TreeSet<>();
		for (String id : device.fillerIds()) {
			fillerGenerations.add(device.generationOf(id));
		}
		int built = device.fillersBuilt.get();

		for (String name : new String[] {"db.key", "db.key.bak"}) {
			assertTrue(new File(keyDirOf(profile), name).delete());
		}
		deleteTestDirectory(device.profileDir(device.fillerIds().get(0)));
		List<String> left = device.folderIds();
		assertEquals(7, left.size());
		AndroidAccountManager withoutKeys = device.restart();

		assertFalse(withoutKeys.accountExists());
		assertEquals(left, device.folderIds());
		assertEquals(built, device.fillersBuilt.get());
		assertTrue(new File(device.profileDir(profile), "db/db.sqlite")
				.isFile());

		deleteTestDirectory(device.profileDir(profile));
		AndroidAccountManager fillersOnly = device.restart();

		assertFalse(fillersOnly.accountExists());
		assertEquals("6 folders, 0 profiles, 6 fillers", counts());
		assertEquals(built, device.fillersBuilt.get());

		assertTrue(fillersOnly.createAccount("Again", FRESH.toCharArray()));
		assertTrue(fillersOnly.accountExists());
		assertTrue(device.strengthener.liveGenerations().containsAll(
				remainingGenerations(fillerGenerations)));
		device.runQueuedTopUps();
		assertEquals("8 folders, 1 profiles, 7 fillers", counts());
	}

	private Set<Integer> remainingGenerations(Set<Integer> known)
			throws Exception {
		Set<Integer> out = new TreeSet<>();
		for (String id : device.fillerIds()) {
			Integer generation = device.generationOf(id);
			if (known.contains(generation)) out.add(generation);
		}
		assertTrue(out.size() >= 6);
		return out;
	}
}
