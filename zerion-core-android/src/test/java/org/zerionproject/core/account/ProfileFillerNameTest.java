package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFillerNameTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String FRESH = "fresh password";
	private static final String OTHER = "other password";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;

	public ProfileFillerNameTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	@Test
	public void aMarkVariesInLengthLikeANameAndIsNeverAUsableName() {
		SecureRandom random = new SecureRandom();
		Set<Integer> lengths = new HashSet<>();
		for (int i = 0; i < 2000; i++) {
			String mark = FillerMark.create(random);
			int bytes = mark.getBytes(StandardCharsets.UTF_8).length;
			assertTrue("" + bytes, bytes >= 3 && bytes <= 18);
			lengths.add(bytes);
			assertTrue(FillerMark.isMark(mark));
			assertFalse(ProfileManager.isUsableProfileName(mark));
		}
		assertEquals(16, lengths.size());
		assertFalse(ProfileManager.isUsableProfileName(FillerMark.LEAD));
		for (String name : new String[] {"Alice", "", "a", "\u0001",
				"\u0001\u0002", " \u0001\u0002\u0001", "Zo\u00eb K",
				"\u0002\u0001\u0002"}) {
			assertTrue(name, ProfileManager.isUsableProfileName(name));
			assertFalse(name, FillerMark.isMark(name));
			assertEquals(name, ProfileManager.usableProfileName(name));
		}
		assertTrue(ProfileManager.isUsableProfileName(null));
	}

	@Test
	public void onlyTheExactShapeIsAMark() {
		String lead = FillerMark.LEAD;
		assertTrue(FillerMark.isMark(lead));
		assertTrue(FillerMark.isMark(lead + "a"));
		assertTrue(FillerMark.isMark(lead + "abcdefghijklmno"));
		for (String other : new String[] {lead + "abcdefghijklmnop",
				lead + "A", lead + "a b", lead + "1", lead + "\u00e9",
				lead + "abc\n", lead + lead, "a" + lead, "abc", ""}) {
			assertFalse(other, FillerMark.isMark(other));
		}
		assertFalse(FillerMark.isMark(null));
	}

	@Test
	public void aNameThatStartsLikeAMarkLosesItsLeadingControlCharacters() {
		String lead = FillerMark.LEAD;
		assertEquals("abc", ProfileManager.usableProfileName(lead + "abc"));
		assertEquals("Work phone",
				ProfileManager.usableProfileName(lead + "\u0007Work phone"));
		assertEquals("a\u0001b",
				ProfileManager.usableProfileName(lead + "a\u0001b"));
		assertNull(ProfileManager.usableProfileName(lead));
		assertNull(ProfileManager.usableProfileName(lead + "\u0003\u007f"));
		assertEquals("\tTabbed", ProfileManager.usableProfileName("\tTabbed"));
	}

	@Test
	public void aProfileCreatedOrImportedUnderAMarkNameGetsTheRestOfTheName()
			throws Exception {
		device.addProfile("default", DECOY);
		AndroidAccountManager accountManager = device.restart();
		accountManager.signIn(DECOY.toCharArray());
		String mark = FillerMark.LEAD + "abc";

		String created = accountManager.scheduleProfileCreation(mark,
				FRESH.toCharArray());
		String imported = accountManager.importProfile(
				FillerMark.LEAD + "restored", OTHER.toCharArray(),
				new byte[10], new byte[SecretKey.LENGTH]);
		device.runQueuedTopUps();

		assertNotNull(created);
		assertNotNull(imported);
		ProfileManager reader = device.newProfileManager();
		assertEquals("abc", reader.readDisplayName(created));
		assertEquals("restored", reader.readDisplayName(imported));
		assertEquals(java.util.Arrays.asList(created, "default", imported)
				.size(), device.profileIds().size());
		assertTrue(device.profileIds().contains(created));
		assertTrue(device.profileIds().contains(imported));
		assertEquals(8, device.folderIds().size());
		assertEquals(5, device.fillerIds().size());
	}

	@Test
	public void theNameOfTheFirstAccountLosesTheSameCharacters() {
		AndroidAccountManager accountManager = device.newAccountManager();
		assertTrue(accountManager.createAccount("Alice",
				DECOY.toCharArray()));

		accountManager.ensureActiveDisplayName(FillerMark.LEAD);
		assertNull(accountManager.readActiveDisplayName());
		accountManager.ensureActiveDisplayName(FillerMark.LEAD + "Alice");

		assertEquals("Alice", accountManager.readActiveDisplayName());
		device.runQueuedTopUps();
		assertEquals(1, device.profileIds().size());
		assertEquals(7, device.fillerIds().size());
	}

	@Test
	public void aNameMadeOnlyOfControlCharactersIsRefused()
			throws Exception {
		device.addProfile("default", DECOY);
		AndroidAccountManager accountManager = device.restart();
		accountManager.signIn(DECOY.toCharArray());
		List<String> folders = device.folderIds();
		int derivations = device.derivations.get();

		assertNull(accountManager.scheduleProfileCreation(FillerMark.LEAD,
				FRESH.toCharArray()));
		assertEquals(AndroidAccountManager.ProfileCreationRefusal.FAILED,
				accountManager.getLastProfileCreationRefusal());
		assertNull(accountManager.importProfile(FillerMark.LEAD + "\u0004",
				FRESH.toCharArray(), new byte[10],
				new byte[SecretKey.LENGTH]));
		assertEquals(AndroidAccountManager.ProfileCreationRefusal.FAILED,
				accountManager.getLastProfileCreationRefusal());
		device.runQueuedTopUps();

		assertEquals(folders, device.folderIds());
		assertEquals(7, device.fillerIds().size());
		assertEquals(derivations, device.derivations.get());
	}

	@Test
	public void noNameFileOfAProfileCanBeWrittenWithAMark()
			throws Exception {
		device.addProfile("default", DECOY);
		ProfileManager profiles = device.newSealingProfileManager();
		String mark = FillerMark.create(new SecureRandom());
		assertTrue(profiles.writeDisplayName("default", "Alice"));
		File nameFile = new File(device.profileDir("default"),
				"key/display_name");
		byte[] before = Files.readAllBytes(nameFile.toPath());

		assertFalse(profiles.writeDisplayName("default", mark));
		try {
			profiles.writeEncryptedMetaFile("default", "display_name",
					mark);
			fail();
		} catch (IOException expected) {
		}
		try {
			profiles.writeEncryptedMetaFile("default",
					"pending_identity_name", mark);
			fail();
		} catch (IOException expected) {
		}

		assertArrayEquals(before, Files.readAllBytes(nameFile.toPath()));
		assertEquals("Alice", profiles.readDisplayName("default"));
		assertFalse(profiles.isFiller("default"));
		assertFalse(new File(device.profileDir("default"),
				"key/pending_identity_name").exists());
	}

	@Test
	public void aProfileNamedLikeAnOrdinaryNameIsNeverTakenForAFiller()
			throws Exception {
		device.addProfile("default", DECOY);
		ProfileManager profiles = device.newSealingProfileManager();
		assertTrue(profiles.writeDisplayName("default", "abc"));
		AndroidAccountManager accountManager =
				device.newAccountManager(profiles);

		accountManager.topUpFillers();

		assertEquals(8, device.folderIds().size());
		assertEquals(java.util.Collections.singletonList("default"),
				device.profileIds());
		assertFalse(profiles.removeFiller("default"));
		assertTrue(device.keyFile("default").isFile());
	}
}
