package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Test;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class AccountExistsKeystoreUseTest extends BrambleMockTestCase {

	private static final String PASSWORD = "decoy password";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;

	public AccountExistsKeystoreUseTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	@Test
	public void aProfileThatCannotBeAFillerIsFoundWithoutTheKeystore()
			throws Exception {
		device.addProfile("default", PASSWORD);
		device.restart();
		assertEquals(7, device.fillerIds().size());
		for (int round = 0; round < 3; round++) {
			ProfileManager fresh = device.newProfileManager();
			int before = device.metadataKeys.uses.get();
			assertTrue(fresh.aProfileHoldsAKey());
			assertEquals(before, device.metadataKeys.uses.get());
		}
	}

	@Test
	public void aProfileWithADatabaseIsFoundWithoutTheKeystore()
			throws Exception {
		device.addProfile("default", PASSWORD);
		device.restart();
		assertTrue(device.newProfileManager().writeDisplayName("default",
				"Ash"));
		File db = new File(device.profileDir("default"), "db");
		assertTrue(new File(db, "db.mv.db").createNewFile());
		ProfileManager fresh = device.newProfileManager();
		int before = device.metadataKeys.uses.get();
		assertTrue(fresh.aProfileHoldsAKey());
		assertEquals(before, device.metadataKeys.uses.get());
	}

	@Test
	public void fillersAloneAreStillReadAndMakeNoAccount() throws Exception {
		device.addProfile("default", PASSWORD);
		device.restart();
		deleteTestDirectory(device.profileDir("default"));
		ProfileManager fresh = device.newProfileManager();
		int before = device.metadataKeys.uses.get();
		assertFalse(fresh.aProfileHoldsAKey());
		assertTrue(device.metadataKeys.uses.get() > before);
	}
}
