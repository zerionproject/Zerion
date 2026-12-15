package com.professor.zerion.android.untrusted;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Looper;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.widget.TextView;

import com.professor.zerion.R;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.net.IDN;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import androidx.fragment.app.FragmentActivity;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class UntrustedTest {

	private static final byte[] PLAIN =
			"some words that are only words".getBytes(StandardCharsets.UTF_8);
	private static final byte[] HTML =
			"<html><script>x()</script></html>".getBytes(StandardCharsets.UTF_8);

	@After
	public void restoreTheDecoder() {
		ReceivedImageGate.useDecoder(SafeImageDecoder::decode);
	}

	private static byte[] jpeg(int width, int height) {
		byte[] j = Arrays.copyOf(new byte[] {(byte) 0xFF, (byte) 0xD8,
				(byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F', 0, 1, 1,
				0, 0, 1, 0, 1, 0, 0}, 64);
		j[20] = (byte) 0xFF;
		j[21] = (byte) 0xC0;
		j[23] = 0x11;
		j[24] = 8;
		j[25] = (byte) (height >> 8);
		j[26] = (byte) height;
		j[27] = (byte) (width >> 8);
		j[28] = (byte) width;
		j[29] = 3;
		j[39] = (byte) 0xFF;
		j[40] = (byte) 0xDA;
		j[42] = 0x0C;
		j[43] = 3;
		return j;
	}

	private static byte[] apk() throws Exception {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		try (java.util.zip.ZipOutputStream z =
				new java.util.zip.ZipOutputStream(out)) {
			for (String name : new String[] {"AndroidManifest.xml",
					"classes.dex"}) {
				z.putNextEntry(new java.util.zip.ZipEntry(name));
				z.write(name.getBytes(StandardCharsets.UTF_8));
				z.closeEntry();
			}
		}
		return out.toByteArray();
	}

	private static FragmentActivity screen() {
		FragmentActivity a = Robolectric.buildActivity(FragmentActivity.class)
				.setup().get();
		a.setTheme(R.style.ZerionTheme_NoActionBar);
		return a;
	}

	@Test
	public void typesOutsideTheListAreHandedOverAsOpaqueOrRefused() {
		assertEquals("image/x-rare-viewer", ExternalViewerTypes
				.typeForContent("image/x-rare-viewer", jpeg(80, 60)));
		for (String t : new String[] {"application/x-unknown-tool",
				"font/ttf", "image/x-rare-viewer", "video/mpeg", "video/avi",
				"application/gzip", "application/x-gzip", "application/msword",
				"application/vnd.ms-excel", "application/vnd.ms-powerpoint",
				"application/vnd.ms-word.document.macroenabled.12",
				"application/vnd.openxmlformats-officedocument.presentationml"
						+ ".slideshow",
				"application/vnd.openxmlformats-officedocument.wordprocessingml"
						+ ".template",
				"application/vnd.oasis.opendocument.text-template",
				"application/vnd.oasis.opendocument.database",
				"application/vnd.oasis.opendocument.base"}) {
			assertEquals(t, ExternalViewerTypes.OPAQUE,
					ExternalViewerTypes.handedOver(t));
		}
		assertEquals("application/zip", ExternalViewerTypes.handedOver(
				"application/x-zip-compressed"));
		assertEquals("application/zip",
				ExternalViewerTypes.handedOver("application/x-zip"));
		assertNull(ExternalViewerTypes.typeForContent(
				"application/vnd.android.package-archive", PLAIN));
		assertNull(ExternalViewerTypes.typeForContent(
				"application/x-pkcs12", PLAIN));
		assertNull(ExternalViewerTypes.typeForContent(
				"x-scheme-handler/http", PLAIN));
		for (String t : new String[] {"application/pdf", "application/zip",
				"image/jpeg", "video/mp4", "audio/mpeg",
				"application/vnd.oasis.opendocument.spreadsheet",
				"application/vnd.openxmlformats-officedocument.wordprocessingml"
						+ ".document"}) {
			assertEquals(t, t, ExternalViewerTypes.handedOver(t));
		}
		assertEquals("application/pdf",
				ExternalViewerTypes.typeForContent("application/pdf", PLAIN));
		assertEquals("image/jpeg",
				ExternalViewerTypes.typeForContent("image/jpeg", jpeg(80, 60)));
	}

	@Test
	public void aTypeOffTheListCannotBeStaged() throws Exception {
		Context ctx = ApplicationProvider.getApplicationContext();
		for (String t : new String[] {"application/gzip", "font/ttf",
				"application/msword"}) {
			try {
				UntrustedTestAccess.stage(ctx, PLAIN.clone(), t);
				fail(t);
			} catch (IOException expected) {
				assertNull(UntrustedTestAccess.staged());
			}
		}
		assertNotNull(UntrustedTestAccess.stage(ctx, PLAIN.clone(),
				ExternalViewerTypes.OPAQUE));
		ExternalHandoff.end(ctx);
		assertNull(UntrustedTestAccess.staged());
	}

	@Test
	public void everyHandedOverTypeIsOnTheList() {
		String[] declared = {"application/x-anything", "image/x-anything",
				"video/x-anything", "audio/x-anything", "model/x-anything",
				"application/pdf", "image/png", "text/html",
				"application/octet-stream", null};
		for (String t : declared) {
			String out = ExternalViewerTypes.handedOver(
					ExternalViewerTypes.effectiveType(t));
			assertTrue(String.valueOf(t), out.equals(ExternalViewerTypes.TEXT)
					|| out.equals(ExternalViewerTypes.OPAQUE)
					|| out.equals("application/pdf")
					|| out.equals("image/png"));
		}
	}

	@Test
	public void theContentDecidesNotTheDeclaredType() throws Exception {
		assertNull(ExternalViewerTypes.typeForContent("image/png", HTML));
		assertNull(ExternalViewerTypes.typeForContent("video/mp4", HTML));
		assertNull(ExternalViewerTypes.typeForContent(
				"application/octet-stream", HTML));
		assertNull(ExternalViewerTypes.typeForContent("application/pdf",
				apk()));
		assertNull(ExternalViewerTypes.typeForContent("image/jpeg", apk()));
		assertNull(ExternalViewerTypes.typeForContent("audio/mpeg", PLAIN));
		assertEquals(ExternalViewerTypes.TEXT,
				ExternalViewerTypes.typeForContent("text/html", jpeg(80, 60)));
	}

	@Test
	public void aRefusedFileNeverLeavesTheApp() {
		FragmentActivity a = screen();
		List<String> calls = new ArrayList<>();
		Untrusted.openFile(a, Runnable::run, HTML.clone(), "image/png",
				() -> calls.add("refused"), () -> calls.add("no app"));
		shadowOf(Looper.getMainLooper()).idle();
		assertEquals(Arrays.asList("refused"), calls);
		assertNull(shadowOf(a).getNextStartedActivity());
		assertNull(UntrustedTestAccess.staged());
	}

	@Test
	public void onlyWebAddressesOpen() {
		for (String link : new String[] {"javascript:alert(1)",
				"file:///sdcard/secret.txt", "content://media/external/1",
				"intent://scan/#Intent;scheme=zxing;end", "tel:123",
				"market://details?id=x", "data:text/html,<b>x</b>",
				"ftp://example.org/", "https:example.org", "http://",
				"https://exa%6Dple.org/"}) {
			assertNull(link, Untrusted.linkTarget(link));
			assertNull(link, Untrusted.host(link));
		}
		assertEquals("https://example.org/a",
				Untrusted.linkTarget("HTTPS://Example.ORG/a"));
		assertEquals("http://example.org",
				Untrusted.linkTarget("http://example.org"));
	}

	@Test
	public void aHostInAnotherAlphabetIsShownInPunycodeWithANote() {
		String written = "\u0430\u0440\u0440\u0435.com";
		String host = Untrusted.host("https://" + written + "/login");
		assertEquals(IDN.toASCII(written).toLowerCase(Locale.ROOT), host);
		assertNotNull(host);
		assertTrue(host.startsWith("xn--"));
		assertTrue(Untrusted.hostNeedsNote("https://" + written + "/login"));
		assertFalse(Untrusted.shownLink("https://" + written + "/login")
				.contains(written));
		assertEquals("example.org", Untrusted.host("https://example.org/x"));
		assertFalse(Untrusted.hostNeedsNote("https://example.org/x"));
	}

	@Test
	public void directionAndControlCharactersAreStripped() {
		String hidden = "invoice\u202Efdp.exe\u0007\u200F";
		assertEquals("invoicefdp.exe", Untrusted.text(hidden));
		String name = Untrusted.fileName(hidden, "file");
		assertFalse(name.contains("\u202E"));
		assertFalse(name.contains("\u0007"));
		assertFalse(name.contains("\u200F"));
		assertEquals("file", Untrusted.fileName("\u202E\u2066", "file"));
		assertEquals("passwd", Untrusted.fileName("../../etc/passwd", "file"));
		String shown = Untrusted.shownLink("https://example.org/a\u202Eb");
		assertFalse(shown.contains("\u202E"));
		assertTrue(shown.contains("%E2%80%AE"));
	}

	@Test
	public void aDecoderThatFailsShowsNothing() {
		byte[] image = jpeg(80, 60);
		int[] asked = {0};
		ReceivedImageGate.useDecoder((checked, side) -> {
			asked[0]++;
			return Bitmap.createBitmap(8, 6, Bitmap.Config.ARGB_8888);
		});
		assertNotNull(Untrusted.image(image, 100));
		assertEquals(1, asked[0]);
		assertNull(Untrusted.image(null, 100));
		assertNull(Untrusted.image(HTML, 100));
		assertNull(Untrusted.image(new byte[64], 100));
		assertNull(Untrusted.image(jpeg(20000, 10), 100));
		assertEquals("only the accepted image reached the decoder", 1,
				asked[0]);
		ReceivedImageGate.useDecoder((checked, side) -> {
			throw new IllegalStateException("decoder broke");
		});
		assertNull(Untrusted.image(image, 100));
		ReceivedImageGate.useDecoder((checked, side) -> {
			throw new OutOfMemoryError();
		});
		assertNull(Untrusted.image(image, 100));
		ReceivedImageGate.useDecoder((checked, side) -> null);
		assertNull(Untrusted.image(image, 100));
	}

	@Test
	public void onlyVideoReachesTheFrameReader() {
		assertNull(Untrusted.videoFrame(null));
		assertNull(Untrusted.videoFrame(jpeg(80, 60)));
		assertNull(Untrusted.videoFrame(HTML));
		assertNull(Untrusted.firstVideoFrame(new byte[0]));
		byte[] broken = Arrays.copyOf(new byte[] {0, 0, 0, 0x18, 'f', 't',
				'y', 'p', 'i', 's', 'o', 'm'}, 40);
		assertNull(Untrusted.videoFrame(broken));
	}

	@Test
	public void linksInTextOpenOnlyThroughTheGivenAction() {
		TextView v = new TextView(screen());
		v.setText("see https://example.org/a and example.net or "
				+ "javascript:alert(1)");
		List<String> opened = new ArrayList<>();
		Untrusted.linkify(v, opened::add);
		Spanned text = (Spanned) v.getText();
		assertEquals(0, text.getSpans(0, text.length(), URLSpan.class).length);
		ClickableSpan[] links =
				text.getSpans(0, text.length(), ClickableSpan.class);
		assertEquals(2, links.length);
		for (ClickableSpan link : links) link.onClick(v);
		assertTrue(opened.contains("https://example.org/a"));
		for (String url : opened) {
			assertTrue(url, url.startsWith("http://")
					|| url.startsWith("https://"));
		}
	}

	@Test
	public void aLinkSpanFromElsewhereIsReplaced() {
		TextView v = new TextView(screen());
		SpannableString s = new SpannableString("tap here");
		s.setSpan(new URLSpan("intent://x#Intent;end"), 0, s.length(),
				Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
		v.setText(s);
		List<String> opened = new ArrayList<>();
		Untrusted.linksStayInApp(v, opened::add);
		Spanned text = (Spanned) v.getText();
		assertEquals(0, text.getSpans(0, text.length(), URLSpan.class).length);
		text.getSpans(0, text.length(), ClickableSpan.class)[0].onClick(v);
		assertEquals(Arrays.asList("intent://x#Intent;end"), opened);
		assertNull(Untrusted.linkTarget(opened.get(0)));
	}
}
