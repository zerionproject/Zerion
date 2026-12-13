package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class ProfileFillerSignInTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String HIDDEN = "hidden password";
	private static final String WRONG = "not a password";
	private static final String TWO_FORMS = "not a\u200b password";
	private static final String FRESH = "fresh password";

	private final File testDir = getTestDirectory();
	private final File otherDir = getTestDirectory();
	private final ProfileTestDevice device;
	private final ProfileTestDevice withoutFillers;

	public ProfileFillerSignInTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
		withoutFillers = new ProfileTestDevice(context, otherDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
		deleteTestDirectory(otherDir);
	}

	private void twoProfilesOnBoth() throws Exception {
		for (ProfileTestDevice d : new ProfileTestDevice[] {device,
				withoutFillers}) {
			d.addProfile("default", DECOY);
			d.addProfile("b7c1", HIDDEN);
		}
		device.restart();
		assertEquals(8, device.folderIds().size());
		assertEquals(2, withoutFillers.folderIds().size());
	}

	private static String signIn(ProfileTestDevice d,
			AndroidAccountManager m, String password) {
		int before = d.derivations.get();
		String outcome;
		try {
			m.signIn(password.toCharArray());
			outcome = "opens " + m.getActiveProfileId();
		} catch (DecryptionException e) {
			outcome = e.getDecryptionResult().name();
		}
		return outcome + " after " + (d.derivations.get() - before)
				+ " derivations, " + m.failedSignInAttempts()
				+ " failures";
	}

	@Test
	public void signInDoesTheSameWorkWithAndWithoutFillers()
			throws Exception {
		twoProfilesOnBoth();
		for (String password : new String[] {WRONG, TWO_FORMS, HIDDEN,
				DECOY}) {
			String plain = signIn(withoutFillers,
					withoutFillers.newAccountManager(), password);
			String filled = signIn(device, device.newAccountManager(),
					password);
			assertEquals(password, plain, filled);
		}
		assertEquals("INVALID_CIPHERTEXT after 2 derivations, 1 failures",
				signIn(device, device.newAccountManager(), WRONG));
		assertEquals("INVALID_CIPHERTEXT after 4 derivations, 2 failures",
				signIn(device, device.newAccountManager(), TWO_FORMS));
	}

	@Test
	public void theCollisionCheckDoesTheSameWorkWithAndWithoutFillers()
			throws Exception {
		twoProfilesOnBoth();
		AndroidAccountManager plain = withoutFillers.newAccountManager();
		AndroidAccountManager filled = device.newAccountManager();
		plain.signIn(DECOY.toCharArray());
		filled.signIn(DECOY.toCharArray());
		int plainBefore = withoutFillers.derivations.get();
		int filledBefore = device.derivations.get();

		assertEquals(null, plain.scheduleProfileCreation("Third",
				HIDDEN.toCharArray()));
		assertEquals(null, filled.scheduleProfileCreation("Third",
				HIDDEN.toCharArray()));
		assertNotNull(plain.scheduleProfileCreation("Third",
				FRESH.toCharArray()));
		assertNotNull(filled.scheduleProfileCreation("Third",
				FRESH.toCharArray()));

		assertEquals(withoutFillers.derivations.get() - plainBefore,
				device.derivations.get() - filledBefore);
	}

	@Test
	public void aWrongPasswordStillCountsTowardTheErase() throws Exception {
		twoProfilesOnBoth();
		AndroidAccountManager m = device.newAccountManager();
		m.setErasePolicy(failures -> failures >= 3);

		signIn(device, m, WRONG);
		signIn(device, m, WRONG);
		assertFalse(m.isEraseRequested());
		assertEquals(2, m.failedSignInAttempts());
		signIn(device, m, WRONG);

		assertTrue(m.isEraseRequested());
		assertFalse(device.keyFile("default").exists());
		assertFalse(device.keyFile("b7c1").exists());
	}

	@Test
	public void deletingAProfileAndStartingAgainRestoresTheCount()
			throws Exception {
		twoProfilesOnBoth();
		AndroidAccountManager m = device.newAccountManager();
		m.signIn(DECOY.toCharArray());
		SortedMap<String, String> hidden = device.contentsOf("b7c1");

		assertTrue(m.deleteActiveProfile("default"));
		assertEquals(8, device.folderIds().size());
		device.restart();

		assertFalse(device.profileDir("default").exists());
		assertEquals(8, device.folderIds().size());
		assertEquals(java.util.Collections.singletonList("b7c1"),
				device.profileIds());
		assertEquals(7, device.fillerIds().size());
		assertEquals(hidden, device.contentsOf("b7c1"));
	}

	@Test
	public void deletingTheOnlyProfileStillLeavesAPlaceholder()
			throws Exception {
		device.addProfile("default", DECOY);
		AndroidAccountManager m = device.restart();
		m.signIn(DECOY.toCharArray());
		int before = device.derivations.get();

		assertTrue(m.deleteActiveProfile("default"));

		assertEquals("a placeholder key was sealed", 1,
				device.derivations.get() - before);
		AndroidAccountManager restarted = device.restart();
		assertTrue(restarted.accountExists());
		assertEquals(8, device.folderIds().size());
		assertEquals(1, device.profileIds().size());
		assertFalse(device.profileIds().contains("default"));
	}

	@Test
	public void whenTheMarkKeyIsLostNothingIsRemovedAndSignInStillWorks()
			throws Exception {
		twoProfilesOnBoth();
		List<String> all = device.folderIds();
		List<String> fillers = device.fillerIds();
		Map<String, SortedMap<String, String>> before =
				new LinkedHashMap<>();
		for (String id : fillers) before.put(id, device.contentsOf(id));

		device.metadataKeys.lose();
		AndroidAccountManager m = device.restart();

		assertEquals(all, device.folderIds());
		assertEquals(all, device.profileIds());
		assertEquals(0, device.fillerIds().size());
		assertEquals("INVALID_CIPHERTEXT after 8 derivations, 1 failures",
				signIn(device, m, WRONG));
		assertEquals("opens b7c1 after 8 derivations, 0 failures",
				signIn(device, m, HIDDEN));
		assertFalse(m.isEraseRequested());
		for (String id : fillers) {
			assertEquals(id, before.get(id), device.contentsOf(id));
		}
		assertEquals(all, device.folderIds());
	}

	@Test
	public void aLostMarkKeyAndAHalfWrittenFillerDoNotStopASignIn()
			throws Exception {
		twoProfilesOnBoth();
		List<String> fillers = device.fillerIds();
		String withoutPrimary = fillers.get(0);
		String namesOnly = fillers.get(1);
		assertTrue(device.keyFile(withoutPrimary).delete());
		File keyDir = new File(device.profileDir(namesOnly), "key");
		for (String name : new String[] {"db.key", "db.key.bak",
				"db.key.state"}) {
			assertTrue(new File(keyDir, name).delete());
		}
		SortedMap<String, String> before =
				device.contentsOf(withoutPrimary);

		device.metadataKeys.lose();
		AndroidAccountManager m = device.restart();

		assertTrue(device.profileDir(withoutPrimary).isDirectory());
		assertEquals(before, device.contentsOf(withoutPrimary));
		assertEquals(8, device.folderIds().size());
		assertEquals(1, device.fillerIds().size());
		assertTrue(device.profileIds().containsAll(
				java.util.Arrays.asList("default", "b7c1",
						withoutPrimary)));
		assertEquals("INVALID_CIPHERTEXT after 7 derivations, 1 failures",
				signIn(device, m, WRONG));
		assertEquals("opens b7c1 after 7 derivations, 0 failures",
				signIn(device, m, HIDDEN));
		assertEquals("opens default after 7 derivations, 0 failures",
				signIn(device, device.restart(), DECOY));
		assertFalse(m.isEraseRequested());
		assertEquals(before, device.contentsOf(withoutPrimary));
	}

	@Test
	public void whileTheKeystoreIsUnusableNothingIsAddedOrRemoved()
			throws Exception {
		twoProfilesOnBoth();
		String dropped = device.fillerIds().get(0);
		deleteTestDirectory(device.profileDir(dropped));
		List<String> all = device.folderIds();
		assertEquals(7, all.size());
		int built = device.fillersBuilt.get();

		device.metadataKeys.unusable = true;
		AndroidAccountManager m = device.restart();

		assertEquals(all, device.folderIds());
		assertEquals(built, device.fillersBuilt.get());
		assertEquals("opens default after 7 derivations, 0 failures",
				signIn(device, m, DECOY));

		device.metadataKeys.unusable = false;
		device.restart();
		assertEquals(8, device.folderIds().size());
		assertEquals(6, device.fillerIds().size());
		assertTrue(device.folderIds().containsAll(all));
	}

	@Test
	public void whenNoStrengthenerKeyCanBeMadeNoFolderIsLeftBehind()
			throws Exception {
		device.addProfile("default", DECOY);
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		device.strengthener.refuseNew = true;

		device.restart();

		assertEquals(java.util.Collections.singletonList("default"),
				device.folderIds());
		assertEquals(0, device.fillersBuilt.get());

		device.strengthener.refuseNew = false;
		device.restart();
		assertEquals(8, device.folderIds().size());
	}
}
