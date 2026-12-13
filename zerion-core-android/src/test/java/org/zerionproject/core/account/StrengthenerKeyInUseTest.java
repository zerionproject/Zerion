package org.zerionproject.core.account;

import org.jmock.imposters.ByteBuddyClassImposteriser;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.test.BrambleMockTestCase;

import java.io.File;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.crypto.DecryptionResult.KEY_STRENGTHENER_ERROR;
import static org.zerionproject.core.test.TestUtils.deleteTestDirectory;
import static org.zerionproject.core.test.TestUtils.getTestDirectory;

public class StrengthenerKeyInUseTest extends BrambleMockTestCase {

	private static final String DECOY = "decoy password";
	private static final String HIDDEN = "hidden password";
	private static final String FRESH = "fresh password";

	private final File testDir = getTestDirectory();
	private final ProfileTestDevice device;
	private String alice;
	private String second;

	public StrengthenerKeyInUseTest() {
		context.setImposteriser(ByteBuddyClassImposteriser.INSTANCE);
		device = new ProfileTestDevice(context, testDir);
	}

	@Before
	public void setUp() throws Exception {
		device.strengthener = new ProfileTestDevice.GenerationKeys();
		AndroidAccountManager first = device.newAccountManager();
		assertTrue(first.createAccount("Alice", DECOY.toCharArray()));
		alice = first.getActiveProfileId();
		second = first.scheduleProfileCreation("Second",
				HIDDEN.toCharArray());
		assertNotNull(second);
		device.queuedTopUps.clear();
		assertEquals(Integer.valueOf(2), device.generationOf(alice));
		assertEquals(Integer.valueOf(3), device.generationOf(second));
		assertEquals(new TreeSet<>(Arrays.asList(2, 3)),
				device.strengthener.liveGenerations());
	}

	@After
	public void tearDown() {
		deleteTestDirectory(testDir);
	}

	private AndroidAccountManager process() {
		device.queuedTopUps.clear();
		AndroidAccountManager m = device.newAccountManager();
		device.queuedTopUps.clear();
		return m;
	}

	private Map<Integer, Integer> strengthenerKeys() {
		Map<Integer, Integer> out = new LinkedHashMap<>();
		for (int generation : device.strengthener.liveGenerations()) {
			out.put(generation, device.strengthener.keyOf(generation));
		}
		return out;
	}

	private String opens(String password) {
		device.strengthener.current = 0;
		AndroidAccountManager m = process();
		try {
			m.signIn(password.toCharArray());
			return m.getActiveProfileId();
		} catch (DecryptionException e) {
			return e.getDecryptionResult().name();
		}
	}

	@Test
	public void aPasswordChangeAfterAnEmptyFirstListingKeepsEveryKeyInUse()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithoutAnAliasListing();
		device.strengthener.replacesExistingKeys = true;
		AndroidAccountManager m = process();
		m.signIn(HIDDEN.toCharArray());
		assertEquals(second, m.getActiveProfileId());
		assertEquals(1, device.strengthener.currentGeneration());

		m.changePassword(HIDDEN.toCharArray(), FRESH.toCharArray());

		assertEquals(keys.get(2), device.strengthener.keyOf(2));
		assertEquals(keys.get(3), device.strengthener.keyOf(3));
		assertEquals(Integer.valueOf(1), device.generationOf(second));
		assertEquals(alice, opens(DECOY));
		assertEquals(second, opens(FRESH));
	}

	@Test
	public void aNewProfileAfterAShortFirstListingKeepsEveryKeyInUse()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithAListingUpTo(2);
		device.strengthener.replacesExistingKeys = true;
		AndroidAccountManager m = process();
		m.signIn(DECOY.toCharArray());
		assertEquals(alice, m.getActiveProfileId());
		assertEquals(2, device.strengthener.currentGeneration());

		String third = m.scheduleProfileCreation("Third",
				FRESH.toCharArray());

		assertNotNull(third);
		assertEquals(keys, strengthenerKeys());
		assertEquals(Integer.valueOf(2), device.generationOf(third));
		assertEquals(second, opens(HIDDEN));
		assertEquals(alice, opens(DECOY));
		assertEquals(third, opens(FRESH));
	}

	@Test
	public void aFirstAccountAfterAShortFirstListingKeepsEveryKeyInUse()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		deleteTestDirectory(device.profileDir(alice));
		device.strengthener.startAgainWithAListingUpTo(2);
		device.strengthener.replacesExistingKeys = true;
		AndroidAccountManager m = process();
		assertTrue(m.accountExists());
		assertEquals(2, device.strengthener.currentGeneration());

		assertTrue(m.createAccount("Again", FRESH.toCharArray()));

		String again = m.getActiveProfileId();
		assertEquals(keys, strengthenerKeys());
		assertEquals(Integer.valueOf(2), device.generationOf(again));
		assertEquals(second, opens(HIDDEN));
		assertEquals(again, opens(FRESH));
	}

	@Test
	public void withAWholeListingAPasswordChangeStartsANewGeneration()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithAWholeListing();
		AndroidAccountManager m = process();
		m.signIn(DECOY.toCharArray());
		assertEquals(3, device.strengthener.currentGeneration());

		m.changePassword(DECOY.toCharArray(), FRESH.toCharArray());

		assertEquals(Integer.valueOf(4), device.generationOf(alice));
		assertEquals(new TreeSet<>(Arrays.asList(3, 4)),
				device.strengthener.liveGenerations());
		assertEquals(keys.get(3), device.strengthener.keyOf(3));
		assertEquals(second, opens(HIDDEN));
		assertEquals(alice, opens(FRESH));
	}

	@Test
	public void withAWholeListingANewProfileStartsANewGeneration()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithAWholeListing();
		AndroidAccountManager m = process();
		m.signIn(DECOY.toCharArray());

		String third = m.scheduleProfileCreation("Third",
				FRESH.toCharArray());

		assertNotNull(third);
		assertEquals(Integer.valueOf(4), device.generationOf(third));
		assertEquals(keys.get(2), device.strengthener.keyOf(2));
		assertEquals(keys.get(3), device.strengthener.keyOf(3));
	}

	@Test
	public void nothingIsSealedUnderAKeyInUseThatCannotBeLoaded()
			throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		deleteTestDirectory(device.profileDir(alice));
		device.strengthener.startAgainWithAWholeListing();
		device.strengthener.refuseNew = true;
		device.strengthener.absentToLookups.add(3);
		AndroidAccountManager m = process();
		assertEquals(3, device.strengthener.currentGeneration());

		assertFalse(m.createAccount("Again", FRESH.toCharArray()));

		assertEquals(keys.get(3), device.strengthener.keyOf(3));
		assertEquals(KEY_STRENGTHENER_ERROR.name(), opens(HIDDEN));
		device.strengthener.absentToLookups.clear();
		device.strengthener.refuseNew = false;
		assertEquals(second, opens(HIDDEN));
		assertEquals(Integer.valueOf(3), device.generationOf(second));
	}

	@Test
	public void aDeletionNeverMakesAKeyInUseAgain() throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithAWholeListing();
		AndroidAccountManager m = process();
		m.signIn(DECOY.toCharArray());
		assertEquals(alice, m.getActiveProfileId());
		assertEquals(3, device.strengthener.currentGeneration());
		device.strengthener.absentToLookups.add(3);

		assertTrue(m.deleteActiveProfile(alice));

		assertEquals(keys.get(3), device.strengthener.keyOf(3));
		device.strengthener.absentToLookups.clear();
		assertEquals(second, opens(HIDDEN));
		assertEquals(Integer.valueOf(3), device.generationOf(second));
	}

	@Test
	public void aLaterWholeListingIsUsedInTheSameProcess() throws Exception {
		Map<Integer, Integer> keys = strengthenerKeys();
		device.strengthener.startAgainWithoutAnAliasListing();
		AndroidAccountManager m = process();
		m.signIn(HIDDEN.toCharArray());
		assertEquals(1, device.strengthener.currentGeneration());
		m.changePassword(HIDDEN.toCharArray(), FRESH.toCharArray());
		assertEquals(Integer.valueOf(1), device.generationOf(second));

		device.strengthener.listEveryAliasAgainInTheSameProcess();
		m.changePassword(FRESH.toCharArray(), HIDDEN.toCharArray());

		assertEquals(Integer.valueOf(4), device.generationOf(second));
		assertEquals(keys.get(2), device.strengthener.keyOf(2));
		assertEquals(new TreeSet<>(Arrays.asList(2, 4)),
				device.strengthener.liveGenerations());
		assertEquals(alice, opens(DECOY));
		assertEquals(second, opens(HIDDEN));
	}

	@Test
	public void aKeyThatNoKeyFileNamesMayStillBeMadeUnderTheCurrentNumber()
			throws Exception {
		deleteTestDirectory(device.profileDir(alice));
		device.strengthener.startAgainWithoutAnAliasListing();
		device.strengthener.refuseNew = true;
		AndroidAccountManager m = process();
		assertEquals(1, device.strengthener.currentGeneration());
		Integer third = device.strengthener.keyOf(3);

		assertTrue(m.createAccount("Again", FRESH.toCharArray()));

		assertEquals(Integer.valueOf(1),
				device.generationOf(m.getActiveProfileId()));
		assertEquals(third, device.strengthener.keyOf(3));
		assertEquals(second, opens(HIDDEN));
	}
}
