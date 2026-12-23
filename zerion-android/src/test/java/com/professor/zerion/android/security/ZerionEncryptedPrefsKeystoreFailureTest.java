package com.professor.zerion.android.security;

import android.content.Context;
import android.content.SharedPreferences;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.Provider;
import java.security.ProviderException;
import java.security.Security;
import java.security.spec.AlgorithmParameterSpec;

import javax.crypto.Mac;
import javax.crypto.MacSpi;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ZerionEncryptedPrefsKeystoreFailureTest {

	private static final String FILE = "keystore_failure";
	private static final String PROVIDER = "ZerionFailingMacForTests";

	private static volatile boolean failing;

	static {
		TestAndroidKeyStore.register();
	}

	public static final class FailingProvider extends Provider {
		public FailingProvider() {
			super(PROVIDER, 1.0, "HMAC that fails on request");
			put("Mac.HmacSHA256", FailingMac.class.getName());
		}
	}

	public static final class FailingMac extends MacSpi {

		private final Mac real;

		public FailingMac() throws Exception {
			Mac found = null;
			for (Provider p : Security.getProviders("Mac.HmacSHA256")) {
				if (!PROVIDER.equals(p.getName())) {
					found = Mac.getInstance("HmacSHA256", p);
					break;
				}
			}
			if (found == null) throw new IllegalStateException();
			real = found;
		}

		@Override
		protected int engineGetMacLength() {
			return real.getMacLength();
		}

		@Override
		protected void engineInit(Key key, AlgorithmParameterSpec params)
				throws InvalidKeyException,
				InvalidAlgorithmParameterException {
			real.init(key, params);
		}

		@Override
		protected void engineUpdate(byte input) {
			real.update(input);
		}

		@Override
		protected void engineUpdate(byte[] input, int offset, int len) {
			real.update(input, offset, len);
		}

		@Override
		protected byte[] engineDoFinal() {
			if (failing) {
				throw new ProviderException("keystore operation failed");
			}
			return real.doFinal();
		}

		@Override
		protected void engineReset() {
			real.reset();
		}
	}

	private static final class UnusableKey implements javax.crypto.SecretKey {

		@Override
		public String getAlgorithm() {
			return "HmacSHA256";
		}

		@Override
		public String getFormat() {
			return "RAW";
		}

		@Override
		public byte[] getEncoded() {
			throw new ProviderException("keystore operation failed");
		}
	}

	private final Context app = RuntimeEnvironment.getApplication();
	private ZerionEncryptedPrefs prefs;

	@Before
	public void setUp() {
		failing = false;
		ZerionEncryptedPrefs.resetForTests();
		prefs = ZerionEncryptedPrefs.create(app, FILE);
		assertTrue(prefs.edit().putBoolean("armed", true)
				.putString("name", "kept").commit());
	}

	@After
	public void tearDown() {
		failing = false;
		Security.removeProvider(PROVIDER);
		ZerionEncryptedPrefs.resetForTests();
		app.getSharedPreferences(FILE + "_v2", Context.MODE_PRIVATE)
				.edit().clear().commit();
	}

	@Test
	public void aKeystoreErrorWhenTheHmacFinishesIsAnUnreadableStore() {
		Provider provider = new FailingProvider();
		Security.insertProviderAt(provider, 1);
		TestAndroidKeyStore.trust(provider);
		assertTrue(prefs.getBoolean("armed", false));

		failing = true;
		assertFalse("the default is returned", prefs.getBoolean("armed",
				false));
		assertNull(prefs.getString("name", null));
		assertFalse(prefs.contains("armed"));
		SharedPreferences.Editor edit = prefs.edit()
				.putBoolean("armed", false).putString("name", "lost")
				.remove("name");
		assertFalse("the save is reported as failed", edit.commit());

		failing = false;
		assertFalse("the mark clears once the keystore answers again",
				ZerionEncryptedPrefs.isStorageFailed());
		assertTrue("nothing was written and the key was kept",
				prefs.getBoolean("armed", false));
		assertEquals("kept", prefs.getString("name", null));
		assertTrue(prefs.contains("armed"));
	}

	@Test
	public void aKeystoreErrorWhenTheHmacStartsTakesTheKeyFromTheKeystoreAgain()
			throws Exception {
		Field held = ZerionEncryptedPrefs.class.getDeclaredField("hmacKey");
		held.setAccessible(true);
		held.set(prefs, new UnusableKey());

		assertTrue("the value is read with the key the keystore still holds",
				prefs.getBoolean("armed", false));
		assertEquals("kept", prefs.getString("name", null));
		assertTrue(prefs.contains("armed"));
		assertTrue(prefs.edit().putBoolean("armed", false).commit());
		assertFalse(prefs.getBoolean("armed", true));
		assertFalse(ZerionEncryptedPrefs.isStorageFailed());
	}
}
