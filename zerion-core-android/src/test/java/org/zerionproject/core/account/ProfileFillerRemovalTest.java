package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFillerRemovalTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String HIDDEN = "hidden password";
	private static final String FRESH = "fresh password";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;

	public ProfileFillerRemovalTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@Before
	public void setUp() throws Exception {
		device.addProfile("default", DECOY);
		device.addProfile("b7c1", HIDDEN);
		Files.write(new File(device.profileDir("b7c1"),
				"key/display_name").toPath(),
				"Hidden".getBytes(StandardCharsets.UTF_8));
		device.restart();
		assertEquals(6, device.fillerIds().size());
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	private File markOf(String id) {
		return new File(device.profileDir(id), "key/display_name");
	}

	@Test
	public void aFolderWithoutAnAuthenticatedMarkIsNeverRemoved()
			throws Exception {
		ProfileManager profiles = device.newProfileManager();
		String forged = device.fillerIds().get(0);
		String copied = device.fillerIds().get(1);
		byte[] sealedMark = Files.readAllBytes(markOf(copied).toPath());
		Files.write(markOf(forged).toPath(), (FillerMark.LEAD + "abcdefgh")
				.getBytes(StandardCharsets.UTF_8));
		byte[] damaged = sealedMark.clone();
		damaged[damaged.length - 1] ^= 1;
		Files.write(markOf(copied).toPath(), damaged);

		for (String id : new String[] {"default", "b7c1", forged, copied}) {
			assertFalse(id, profiles.isFiller(id));
			assertFalse(id, profiles.removeFiller(id));
			assertTrue(id, device.keyFile(id).isFile());
		}
		assertEquals(4, device.profileIds().size());
		assertEquals(4, device.fillerIds().size());
	}

	@Test
	public void aFolderWhoseMarkIsGoneCountsAsAProfileFromThenOn()
			throws Exception {
		String unmarked = device.fillerIds().get(0);
		assertTrue(markOf(unmarked).delete());
		SortedMap<String, String> before = device.contentsOf(unmarked);

		AndroidAccountManager accountManager = device.restart();
		accountManager.signIn(DECOY.toCharArray());
		assertNotNull(accountManager.scheduleProfileCreation("Third",
				FRESH.toCharArray()));
		device.restart();

		assertEquals(before, device.contentsOf(unmarked));
		assertTrue(device.profileIds().contains(unmarked));
		assertEquals(8, device.folderIds().size());
		assertEquals(4, device.profileIds().size());
	}

	@Test
	public void makingRoomRemovesOneFillerAndNoProfile() throws Exception {
		AndroidAccountManager accountManager = device.newAccountManager();
		accountManager.signIn(DECOY.toCharArray());
		SortedMap<String, String> hidden = device.contentsOf("b7c1");
		List<String> fillers = device.fillerIds();

		String id = accountManager.scheduleProfileCreation("Third",
				FRESH.toCharArray());

		assertNotNull(id);
		List<String> gone = new ArrayList<>(fillers);
		gone.removeAll(device.fillerIds());
		assertEquals(1, gone.size());
		assertFalse(device.profileDir(gone.get(0)).exists());
		assertEquals(java.util.Arrays.asList("b7c1", "default", id).size(),
				device.profileIds().size());
		assertTrue(device.profileIds().contains("b7c1"));
		assertTrue(device.profileIds().contains("default"));
		assertEquals(hidden, device.contentsOf("b7c1"));
	}

	@Test
	public void aFillerThatIsNotWholeIsReplacedAndAProfileNeverIs()
			throws Exception {
		String broken = device.fillerIds().get(0);
		assertTrue(device.keyFile(broken).delete());
		assertTrue(device.keyFile("b7c1").delete());
		SortedMap<String, String> hidden = device.contentsOf("b7c1");

		device.restart();

		assertFalse(device.profileDir(broken).exists());
		assertEquals(hidden, device.contentsOf("b7c1"));
		assertEquals(8, device.folderIds().size());
		assertEquals(6, device.fillerIds().size());
	}

	@Test
	public void theKeystoreKeyOfARemovedFillerIsDropped() throws Exception {
		deleteTestDirectory(testDir);
		ProfileTestDevice fresh = new ProfileTestDevice(context,
				getTestDirectory());
		try {
			fresh.strengthener = new ProfileTestDevice.GenerationKeys();
			AndroidAccountManager accountManager = fresh.newAccountManager();
			assertTrue(accountManager.createAccount("Alice",
					DECOY.toCharArray()));
			fresh.runQueuedTopUps();
			List<String> fillers = fresh.fillerIds();
			java.util.Map<String, Integer> generations =
					new java.util.HashMap<>();
			for (String id : fillers) {
				generations.put(id, fresh.generationOf(id));
			}

			assertNotNull(accountManager.scheduleProfileCreation("Second",
					FRESH.toCharArray()));

			List<String> gone = new ArrayList<>(fillers);
			gone.removeAll(fresh.fillerIds());
			assertEquals(1, gone.size());
			assertFalse(fresh.strengthener.liveGenerations()
					.contains(generations.get(gone.get(0))));
			for (String id : fresh.fillerIds()) {
				assertTrue(fresh.strengthener.liveGenerations()
						.contains(generations.get(id)));
			}
		} finally {
			deleteTestDirectory(fresh.testDir);
		}
	}
}
