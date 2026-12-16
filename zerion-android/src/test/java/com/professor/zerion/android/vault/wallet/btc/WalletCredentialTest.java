package com.professor.zerion.android.vault.wallet.btc;

import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.vault.InMemoryVault;
import com.professor.zerion.android.vault.wallet.WalletStore;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.util.concurrent.atomic.AtomicLong;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.when;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class WalletCredentialTest {

	static {
		TestAndroidKeyStore.register();
	}

	private final AtomicLong clock = new AtomicLong(10_000);
	private final BtcWalletSettings settings;

	public WalletCredentialTest() throws Exception {
		settings = new BtcWalletSettings(
				new WalletStore(new InMemoryVault().manager));
	}

	private WalletCredential credential() {
		return new WalletCredential(settings, clock::get);
	}

	@Test
	public void setupWritesTheRecordAndMatchesOnlyTheRightCredential()
			throws Exception {
		WalletCredential c = credential();
		assertFalse(c.exists());
		try {
			c.isPin();
			throw new AssertionError("a missing record has no type");
		} catch (IllegalStateException expected) {
		}
		c.setup("PIN", "2468".toCharArray());
		assertTrue(c.exists());
		assertTrue(c.isPin());
		JSONObject o = settings.read();
		assertEquals(120_000, o.getInt("authIter"));
		char[] wrong = "1357".toCharArray();
		assertFalse(c.matches(wrong));
		assertArrayEquals("the credential is wiped after use",
				new char[4], wrong);
		char[] right = "2468".toCharArray();
		assertTrue(c.matches(right));
		assertArrayEquals(new char[4], right);
	}

	@Test
	public void setupIfAbsentNeverReplacesARecordAndFailsClosed()
			throws Exception {
		WalletCredential c = credential();
		assertTrue(c.setupIfAbsent("PIN", "2468".toCharArray()));
		assertFalse(c.setupIfAbsent("PASSWORD", "other-secret".toCharArray()));
		assertTrue(c.isPin());
		assertTrue(c.matches("2468".toCharArray()));
		InMemoryVault broken = new InMemoryVault();
		BtcWalletSettings unreadable = new BtcWalletSettings(
				new WalletStore(broken.manager));
		when(broken.manager.listItems()).thenThrow(
				new IllegalStateException("read"));
		WalletCredential d = WalletCredential.forSection(unreadable,
				clock::get, "eth");
		try {
			d.setupIfAbsent("PIN", "1357".toCharArray());
			fail();
		} catch (Exception expected) {
		}
		try {
			d.exists();
			fail();
		} catch (Exception expected) {
		}
	}

	@Test
	public void aMissingOrBrokenRecordNeverMatches() throws Exception {
		WalletCredential c = credential();
		assertUnreadable(c, "anything".toCharArray());
		settings.write(new JSONObject().put("authSalt", "!!").put("authIter",
				1).put("authHash", "AA=="));
		assertUnreadable(c, "anything".toCharArray());
	}

	private static void assertUnreadable(WalletCredential c, char[] entry) {
		try {
			c.matches(entry);
			throw new AssertionError("an unreadable record gave an answer");
		} catch (WalletCredential.UnreadableException expected) {
		}
		assertArrayEquals(new char[entry.length], entry);
	}

	@Test
	public void aFailureNeverWritesACountBelowTheStoredOne()
			throws Exception {
		WalletCredential c = credential();
		c.setup("PIN", "2468".toCharArray());
		WalletCredential other = credential();
		c.restoreFailures();
		other.restoreFailures();
		settings.writeQuiet(settings.readQuiet().put("authFailures", 2));
		assertTrue("the stored count reaches the relock",
				c.recordFailure());
		assertEquals(3, settings.readQuiet().getInt("authFailures"));
		assertTrue(c.isThrottled());
		assertTrue(other.recordFailure());
		assertEquals(4, settings.readQuiet().getInt("authFailures"));
		c.recordSuccess();
		assertEquals(0, settings.readQuiet().getInt("authFailures"));
	}

	@Test
	public void aReadErrorIsNotAWrongEntryAndRestoresNothing()
			throws Exception {
		InMemoryVault vault = new InMemoryVault();
		BtcWalletSettings own = new BtcWalletSettings(
				new WalletStore(vault.manager));
		WalletCredential c = new WalletCredential(own, clock::get);
		c.setup("PIN", "2468".toCharArray());
		own.writeQuiet(own.readQuiet().put("authFailures", 4));
		org.mockito.Mockito.doThrow(new RuntimeException("disk"))
				.when(vault.manager).listItems();
		try {
			c.restoreFailures();
			throw new AssertionError("a read error restored a count");
		} catch (WalletCredential.UnreadableException expected) {
		}
		assertFalse(c.isThrottled());
		try {
			c.isPin();
			throw new AssertionError("a read error became a type");
		} catch (RuntimeException expected) {
		}
		assertUnreadable(c, "2468".toCharArray());
		org.mockito.Mockito.doAnswer(a -> vault.list())
				.when(vault.manager).listItems();
		c.restoreFailures();
		assertTrue("failures are restored once the read works",
				c.isThrottled());
		assertTrue(c.isPin());
	}

	@Test
	public void failuresArePersistedAndThrottleAfterTheFreeOnes()
			throws Exception {
		WalletCredential c = credential();
		c.setup("PASSWORD", "pw".toCharArray());
		c.restoreFailures();
		assertFalse(c.recordFailure());
		assertFalse(c.recordFailure());
		assertFalse(c.isThrottled());
		assertTrue("the third failure relocks", c.recordFailure());
		assertTrue(c.isThrottled());
		assertEquals(3, settings.readQuiet().getInt("authFailures"));
		clock.addAndGet(1_000);
		assertFalse(c.isThrottled());
		c.recordSuccess();
		assertEquals(0, settings.readQuiet().getInt("authFailures"));
	}

	@Test
	public void restoredFailuresThrottleANewInstanceOnce() throws Exception {
		WalletCredential first = credential();
		first.setup("PASSWORD", "pw".toCharArray());
		first.restoreFailures();
		for (int i = 0; i < 4; i++) first.recordFailure();
		WalletCredential second = credential();
		assertFalse("nothing is restored until asked", second.isThrottled());
		second.restoreFailures();
		assertTrue(second.isThrottled());
		clock.addAndGet(WalletCredentialThrottle.delayFor(4));
		assertFalse(second.isThrottled());
		settings.writeQuiet(settings.readQuiet().put("authFailures", 9));
		second.restoreFailures();
		assertFalse("failures are restored only once", second.isThrottled());
	}
}
