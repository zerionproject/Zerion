package com.professor.zerion.android.util;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.stream.Stream;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SecureClipboardPasteTest {

	private final Context ctx = ApplicationProvider.getApplicationContext();

	private String pasted(ClipData clip) {
		ClipboardManager cm = (ClipboardManager) ctx.getSystemService(
				Context.CLIPBOARD_SERVICE);
		cm.setPrimaryClip(clip);
		return SecureClipboard.pastePlainText(ctx);
	}

	private static String ofLength(int length) {
		char[] c = new char[length];
		Arrays.fill(c, 'a');
		return new String(c);
	}

	@Test
	public void onlyThePlainTextOfAClipIsRead() {
		assertEquals(" bc1qexampleaddress ",
				pasted(ClipData.newPlainText("", " bc1qexampleaddress ")));
		assertNull(pasted(ClipData.newRawUri("",
				Uri.parse("content://com.example.other/secret"))));
		assertNull(pasted(ClipData.newIntent("",
				new Intent(Intent.ACTION_VIEW))));
	}

	@Test
	public void aClipLongerThanAnAddressOrPaymentLinkIsNotRead() {
		assertEquals(ofLength(SecureClipboard.MAX_PASTE_CHARS),
				pasted(ClipData.newPlainText("",
						ofLength(SecureClipboard.MAX_PASTE_CHARS))));
		assertNull(pasted(ClipData.newPlainText("",
				ofLength(SecureClipboard.MAX_PASTE_CHARS + 1))));
	}

	@Test
	public void noVaultScreenLetsAClipOpenAnotherApp() throws Exception {
		try (Stream<Path> files = Files.walk(Paths.get(
				"src/main/java/com/professor/zerion/android/vault"))) {
			for (Path p : (Iterable<Path>) files::iterator) {
				if (!p.toString().endsWith(".java")) continue;
				String s = new String(Files.readAllBytes(p),
						StandardCharsets.UTF_8);
				assertFalse(p.toString(), s.contains("coerceToText"));
				assertFalse(p.toString(), s.contains("coerceToStyledText"));
				assertFalse(p.toString(), s.contains("coerceToHtmlText"));
			}
		}
	}
}
