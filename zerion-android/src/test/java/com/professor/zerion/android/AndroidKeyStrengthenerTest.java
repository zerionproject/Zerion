package com.professor.zerion.android;

import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.zerionproject.core.api.crypto.KeyStrengthenerException;
import org.zerionproject.core.api.crypto.SecretKey;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.security.KeyStore;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class AndroidKeyStrengthenerTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Before
	public void setUp() throws Exception {
		tearDown();
	}

	@After
	public void tearDown() throws Exception {
		TestAndroidKeyStore.failKeyLookups = 0;
		TestAndroidKeyStore.aliasListingComesBackEmpty = false;
		TestAndroidKeyStore.aliasChecksSayNo = false;
		TestAndroidKeyStore.keyLookupsComeBackEmpty = false;
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		for (String alias : java.util.Collections.list(ks.aliases())) {
			if (alias.equals("db") || alias.startsWith("db_g")) {
				ks.deleteEntry(alias);
			}
		}
	}

	private static byte[] material(String alias) throws Exception {
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		java.security.Key key = ks.getKey(alias, null);
		return key == null ? null : key.getEncoded();
	}

	private static AndroidKeyStrengthener withThreeGenerations() {
		AndroidKeyStrengthener first = new AndroidKeyStrengthener();
		assertEquals(1, first.currentGeneration());
		assertTrue(first.startNewGeneration());
		assertTrue(first.startNewGeneration());
		assertEquals(3, first.currentGeneration());
		return first;
	}

	@Test
	public void anEmptyAliasListingNeverReplacesAnExistingGeneration()
			throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		AndroidKeyStrengthener first = withThreeGenerations();
		byte[] second = material("db_g2");
		byte[] third = material("db_g3");
		byte[] underSecond = first.strengthenKey(k, 2).getBytes();
		assertNotNull(second);
		assertNotNull(third);

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();

		assertEquals(1, later.currentGeneration());
		assertFalse(later.startNewGeneration());
		assertEquals(1, later.currentGeneration());
		assertArrayEquals(second, material("db_g2"));
		assertArrayEquals(third, material("db_g3"));
		TestAndroidKeyStore.aliasListingComesBackEmpty = false;
		assertArrayEquals(underSecond, new AndroidKeyStrengthener()
				.strengthenKey(k, 2).getBytes());
	}

	@Test
	public void aKeyStoreThatAnswersNothingNeverReplacesAnExistingGeneration()
			throws Exception {
		AndroidKeyStrengthener first = withThreeGenerations();
		byte[] second = material("db_g2");
		assertNotNull(second);
		assertTrue(first.isInitialised(3));

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		TestAndroidKeyStore.aliasChecksSayNo = true;
		TestAndroidKeyStore.failKeyLookups = 1;
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();

		assertFalse(later.startNewGeneration());
		assertEquals(0, TestAndroidKeyStore.failKeyLookups);
		TestAndroidKeyStore.aliasChecksSayNo = false;
		assertArrayEquals(second, material("db_g2"));
	}

	@Test
	public void aKeyThatOnlyTheKeyLookupFindsIsNeverReplaced()
			throws Exception {
		withThreeGenerations();
		byte[] second = material("db_g2");
		assertNotNull(second);

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		TestAndroidKeyStore.aliasChecksSayNo = true;
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();

		assertEquals(1, later.currentGeneration());
		assertFalse(later.startNewGeneration());
		assertEquals(1, later.currentGeneration());
		assertArrayEquals(second, material("db_g2"));
	}

	@Test
	public void aKeyStoreBlindToEveryLookupIsOnlyCaughtByTheKeyFileCheck()
			throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		withThreeGenerations();
		byte[] second = material("db_g2");
		byte[] third = material("db_g3");
		assertNotNull(second);
		assertNotNull(third);

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		TestAndroidKeyStore.aliasChecksSayNo = true;
		TestAndroidKeyStore.keyLookupsComeBackEmpty = true;
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();

		assertEquals(1, later.currentGeneration());
		assertFalse(later.isInitialised(1));
		assertFalse(later.isInitialised(2));
		assertFalse(later.isInitialised(3));
		try {
			later.strengthenKey(k, 3);
			fail();
		} catch (KeyStrengthenerException expected) {
		}
		TestAndroidKeyStore.keyLookupsComeBackEmpty = false;
		assertArrayEquals(second, material("db_g2"));
		assertArrayEquals(third, material("db_g3"));

		TestAndroidKeyStore.keyLookupsComeBackEmpty = true;
		assertTrue(later.startNewGeneration());
		assertEquals(2, later.currentGeneration());
		TestAndroidKeyStore.keyLookupsComeBackEmpty = false;
		assertFalse(java.util.Arrays.equals(second, material("db_g2")));
		assertArrayEquals(third, material("db_g3"));
	}

	@Test
	public void aLaterWholeListingRaisesTheCurrentGeneration()
			throws Exception {
		withThreeGenerations();
		byte[] third = material("db_g3");

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();
		assertEquals(1, later.currentGeneration());
		later.rereadCurrentGeneration();
		assertEquals(1, later.currentGeneration());

		TestAndroidKeyStore.aliasListingComesBackEmpty = false;
		assertEquals(1, later.currentGeneration());
		later.rereadCurrentGeneration();

		assertEquals(3, later.currentGeneration());
		assertTrue(later.startNewGeneration());
		assertEquals(4, later.currentGeneration());
		assertArrayEquals(third, material("db_g3"));
	}

	@Test
	public void anEmptyListingNeverLowersTheCurrentGeneration()
			throws Exception {
		AndroidKeyStrengthener first = withThreeGenerations();

		TestAndroidKeyStore.aliasListingComesBackEmpty = true;
		first.rereadCurrentGeneration();

		assertEquals(3, first.currentGeneration());
	}

	@Test
	public void aNewGenerationTakesTheNextFreeNumber() throws Exception {
		AndroidKeyStrengthener first = withThreeGenerations();
		byte[] third = material("db_g3");

		AndroidKeyStrengthener later = new AndroidKeyStrengthener();
		assertEquals(3, later.currentGeneration());
		assertTrue(later.startNewGeneration());

		assertEquals(4, later.currentGeneration());
		assertNotNull(material("db_g4"));
		assertArrayEquals(third, material("db_g3"));
		assertTrue(first.isInitialised(4));
	}

	@Test
	public void aTransientLookupFailureNeverReplacesTheKey() throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		AndroidKeyStrengthener first = new AndroidKeyStrengthener();
		byte[] expected = first.strengthenKey(k).getBytes();
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		byte[] material = ks.getKey("db", null).getEncoded();
		assertNotNull(material);

		AndroidKeyStrengthener fresh = new AndroidKeyStrengthener();
		TestAndroidKeyStore.failKeyLookups = 1;
		try {
			fresh.strengthenKey(k);
			fail("an unreadable keystore must not generate a key");
		} catch (KeyStrengthenerException expectedFailure) {
		}
		assertArrayEquals("the stored key is untouched", material,
				ks.getKey("db", null).getEncoded());
		assertArrayEquals("the same key is used once the keystore answers",
				expected, fresh.strengthenKey(k).getBytes());
	}

	@Test
	public void aFreshInstallGeneratesAKeyEvenWhenLookupsFail()
			throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		TestAndroidKeyStore.failKeyLookups = 5;
		AndroidKeyStrengthener s = new AndroidKeyStrengthener();
		s.discardKeyBeforeFirstAccount();
		byte[] out = s.strengthenKey(k).getBytes();
		assertNotNull(out);
		TestAndroidKeyStore.failKeyLookups = 0;
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		assertNotNull(ks.getKey("db", null));
		assertArrayEquals("the generated key is the one in the store", out,
				new AndroidKeyStrengthener().strengthenKey(k).getBytes());
	}

	@Test
	public void discardingBeforeTheFirstAccountReplacesAStaleAlias()
			throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		byte[] stale = new AndroidKeyStrengthener().strengthenKey(k).getBytes();
		AndroidKeyStrengthener fresh = new AndroidKeyStrengthener();
		fresh.discardKeyBeforeFirstAccount();
		byte[] replaced = fresh.strengthenKey(k).getBytes();
		assertFalse("a new key was generated",
				java.util.Arrays.equals(stale, replaced));
	}

	@Test
	public void theGuardAppliesAgainOnceTheFirstKeyExists() throws Exception {
		SecretKey k = new SecretKey(new byte[32]);
		AndroidKeyStrengthener s = new AndroidKeyStrengthener();
		s.discardKeyBeforeFirstAccount();
		byte[] expected = s.strengthenKey(k).getBytes();
		KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
		ks.load(null);
		byte[] material = ks.getKey("db", null).getEncoded();
		AndroidKeyStrengthener later = new AndroidKeyStrengthener();
		TestAndroidKeyStore.failKeyLookups = 1;
		try {
			later.strengthenKey(k);
			fail("after the first account a lookup failure must not generate");
		} catch (KeyStrengthenerException expectedFailure) {
		}
		assertArrayEquals(material, ks.getKey("db", null).getEncoded());
		assertArrayEquals(expected, later.strengthenKey(k).getBytes());
	}
}
