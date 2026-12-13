package org.zerionproject.core.account;

import org.junit.Before;
import org.junit.Test;
import org.zerionproject.core.api.crypto.DecryptionException;
import org.zerionproject.core.api.crypto.SecretKey;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class KeylessKeyFileTest extends PasswordChangeFixture {

	private static final String PRIMARY = "db.key";
	private static final String BACKUP = "db.key.bak";
	private static final String STATE = "db.key.state";

	private String keylessHex;

	@Before
	public void replaceTheKeyWithOneNoPasswordOpens() throws Exception {
		keylessHex = toHexString(crypto.passwordCiphertextWithoutKey(
				SecretKey.LENGTH, null, fromHexString(oldHex)));
		writeRaw(keyFile(PRIMARY), keylessHex);
		writeRaw(keyFile(BACKUP), keylessHex);
		writeRaw(keyFile(STATE), AccountManagerImpl.keyState(keylessHex));
	}

	private String attempt(String password) {
		AccountManagerImpl m = manager();
		String outcome;
		try {
			m.signIn(password.toCharArray());
			outcome = "unlocks";
		} catch (DecryptionException e) {
			outcome = e.getDecryptionResult().name();
		}
		assertNull(m.getDatabaseKey());
		return outcome + " (failed attempts " + m.failedSignInAttempts()
				+ ")";
	}

	private void assertFilesUntouched() {
		assertEquals(keylessHex, readRaw(keyFile(PRIMARY)));
		assertEquals(keylessHex, readRaw(keyFile(BACKUP)));
		assertEquals(AccountManagerImpl.keyState(keylessHex),
				readRaw(keyFile(STATE)));
	}

	@Test
	public void itHasTheLengthOfAKeyFileWrittenForAnAccount() {
		assertEquals(oldHex.length(), keylessHex.length());
		assertEquals(oldHex.substring(0, 2), keylessHex.substring(0, 2));
		assertNotEquals(oldHex, keylessHex);
	}

	@Test
	public void everyPasswordIsAWrongPasswordAndNeverADamagedKeyFile() {
		expect("INVALID_PASSWORD (failed attempts 1)", attempt(OLD));
		assertFilesUntouched();
		expect("INVALID_PASSWORD (failed attempts 2)", attempt(NEW));
		assertFilesUntouched();
	}

	@Test
	public void aTryLeavesTheThreeFilesAsTheyWereEvenWithoutAPrimary() {
		assertTrue(keyFile(PRIMARY).delete());

		expect("INVALID_PASSWORD (failed attempts 1)", attempt(OLD));

		assertNull(readRaw(keyFile(PRIMARY)));
		assertEquals(keylessHex, readRaw(keyFile(BACKUP)));
		assertEquals(AccountManagerImpl.keyState(keylessHex),
				readRaw(keyFile(STATE)));
	}

	@Test
	public void onlyAHalfWrittenOneReadsAsDamaged() {
		assertTrue(keyFile(PRIMARY).delete());
		assertTrue(keyFile(STATE).delete());

		expect("KEY_FILES_DAMAGED (failed attempts 0)", attempt(OLD));
	}
}
