package com.professor.zerion.android.security;

import android.view.WindowManager;
import android.widget.TextView;

import com.professor.zerion.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class KeystoreUnavailableScreenTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theScreenSaysWhatHappenedAndWhatToDo() {
		ActivityController<KeystoreUnavailableActivity> c =
				Robolectric.buildActivity(KeystoreUnavailableActivity.class);
		c.create().start().resume();
		KeystoreUnavailableActivity a = c.get();
		assertEquals(a.getString(R.string.keystore_unavailable_title),
				((TextView) a.findViewById(R.id.hmKeystoreTitle)).getText()
						.toString());
		assertEquals(a.getString(R.string.hm_keystore_body),
				((TextView) a.findViewById(R.id.hmKeystoreBody)).getText()
						.toString());
		assertEquals(a.getString(R.string.hm_keystore_todo),
				((TextView) a.findViewById(R.id.hmKeystoreTodo)).getText()
						.toString());
		assertTrue((a.getWindow().getAttributes().flags
				& WindowManager.LayoutParams.FLAG_SECURE) != 0);
		assertFalse(a.isFinishing());
		a.findViewById(R.id.hmKeystoreClose).performClick();
		assertTrue(a.isFinishing());
		c.pause().stop().destroy();
	}

	@Test
	public void backClosesTheApp() {
		ActivityController<KeystoreUnavailableActivity> c =
				Robolectric.buildActivity(KeystoreUnavailableActivity.class);
		c.create().start().resume();
		c.get().onBackPressed();
		assertTrue(c.get().isFinishing());
		c.pause().stop().destroy();
	}

	@Test
	public void theScreenNeedsNoServiceAndNoStoredSetting() throws Exception {
		String source = new String(Files.readAllBytes(new File(
				"src/main/java/com/professor/zerion/android/security/"
						+ "KeystoreUnavailableActivity.java").toPath()),
				StandardCharsets.UTF_8);
		for (String word : new String[] {"Inject", "AppModule",
				"Preferences", "Prefs", "Component", "BaseActivity",
				"getSystemService"}) {
			assertFalse(word, source.contains(word));
		}
		assertTrue(source.contains("extends Activity"));
	}
}
