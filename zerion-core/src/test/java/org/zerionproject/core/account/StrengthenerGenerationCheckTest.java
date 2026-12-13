package org.zerionproject.core.account;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.KeyStrengthener;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.db.DatabaseConfig;

import java.io.File;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nullable;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class StrengthenerGenerationCheckTest extends PasswordChangeFixture {

	private static final class Generations implements KeyStrengthener {

		final Map<Integer, byte[]> keys = new TreeMap<>();
		final List<Integer> replaced = new ArrayList<>();
		private final SecureRandom random = new SecureRandom();
		int current = 1;
		int started = 0;

		private byte[] fresh() {
			byte[] key = new byte[SecretKey.LENGTH];
			random.nextBytes(key);
			return key;
		}

		private static SecretKey mix(SecretKey k, byte[] with) {
			byte[] out = k.getBytes().clone();
			for (int i = 0; i < out.length; i++) out[i] ^= with[i];
			return new SecretKey(out);
		}

		@Override
		public boolean isInitialised() {
			return keys.containsKey(LEGACY_GENERATION);
		}

		@Override
		public SecretKey strengthenKey(SecretKey k) {
			return strengthenKey(k, LEGACY_GENERATION);
		}

		@Override
		public void discardKeyBeforeFirstAccount() {
			keys.clear();
			current = 1;
		}

		@Override
		public int currentGeneration() {
			return current;
		}

		@Override
		public boolean isInitialised(int generation) {
			return keys.containsKey(generation);
		}

		@Override
		public SecretKey strengthenKey(SecretKey k, int generation) {
			byte[] key = keys.get(generation);
			if (key == null) {
				key = fresh();
				keys.put(generation, key);
			}
			return mix(k, key);
		}

		@Override
		public boolean startNewGeneration() {
			int next = current + 1;
			if (keys.containsKey(next)) replaced.add(next);
			keys.put(next, fresh());
			current = next;
			started++;
			return true;
		}
	}

	private final Generations strengthener = new Generations();
	private DatabaseConfig strengthened;
	private byte[] keyInUse;

	@Before
	public void sealTheKeyFileUnderTheSecondGeneration() throws Exception {
		File dir = new File(testDir, "strengthened");
		strengthened = new DatabaseConfig() {
			@Override
			public File getDatabaseDirectory() {
				return new File(dir, "db");
			}

			@Override
			public File getDatabaseKeyDirectory() {
				return new File(dir, "key");
			}

			@Nullable
			@Override
			public KeyStrengthener getKeyStrengthener() {
				return strengthener;
			}
		};
		assertTrue(strengthened.getDatabaseKeyDirectory().mkdirs());
		strengthener.current = 2;
		String hex = toHexString(crypto.encryptWithPassword(keyBytes.clone(),
				OLD.toCharArray(), strengthener));
		writeRaw(file("db.key"), hex);
		writeRaw(file("db.key.bak"), hex);
		keyInUse = strengthener.keys.get(2).clone();
		assertEquals(2, namedIn("db.key"));
	}

	private File file(String name) {
		return new File(strengthened.getDatabaseKeyDirectory(), name);
	}

	private int namedIn(String name) throws Exception {
		return crypto.strengtheningGeneration(
				fromHexString(readRaw(file(name))));
	}

	private AccountManagerImpl process() {
		return new AccountManagerImpl(strengthened, crypto, null);
	}

	private String opens(String password) {
		AccountManagerImpl m = process();
		try {
			m.signIn(password.toCharArray());
		} catch (DecryptionException e) {
			return e.getDecryptionResult().name();
		}
		SecretKey key = m.getDatabaseKey();
		return key != null && Arrays.equals(keyBytes, key.getBytes())
				? "opens" : "opens another key";
	}

	@Test
	public void aCurrentGenerationBelowTheKeyFileStartsNoNewGeneration()
			throws Exception {
		strengthener.current = 1;

		expect("SUCCESS", change(process()));

		assertEquals(0, strengthener.started);
		assertTrue(strengthener.replaced.isEmpty());
		assertArrayEquals(keyInUse, strengthener.keys.get(2));
		assertEquals(1, namedIn("db.key"));
		assertEquals(1, namedIn("db.key.bak"));
		expect("opens", opens(NEW));
	}

	@Test
	public void aCurrentGenerationAtTheKeyFileStartsANewGeneration()
			throws Exception {
		expect("SUCCESS", change(process()));

		assertEquals(1, strengthener.started);
		assertTrue(strengthener.replaced.isEmpty());
		assertEquals(3, namedIn("db.key"));
		assertEquals(3, namedIn("db.key.bak"));
		expect("opens", opens(NEW));
	}

	@Test
	public void anUnreadableKeyFileStartsNoNewGeneration() throws Exception {
		writeRaw(file("db.key.bak"), "not a key file");

		expect("SUCCESS", change(process()));

		assertEquals(0, strengthener.started);
		assertArrayEquals(keyInUse, strengthener.keys.get(2));
		assertEquals(2, namedIn("db.key"));
		expect("opens", opens(NEW));
	}

	@Test
	public void anUnreadableKeyFileAndACurrentKeyThatDoesNotLoadSealNothing()
			throws Exception {
		String primary = readRaw(file("db.key"));
		writeRaw(file("db.key.bak"), "not a key file");
		strengthener.current = 5;

		expect("KEY_STRENGTHENER_ERROR", change(process()));

		assertEquals(0, strengthener.started);
		assertFalse(strengthener.keys.containsKey(5));
		assertArrayEquals(keyInUse, strengthener.keys.get(2));
		assertEquals(primary, readRaw(file("db.key")));
		assertEquals("not a key file", readRaw(file("db.key.bak")));
		expect("opens", opens(OLD));
	}
}
