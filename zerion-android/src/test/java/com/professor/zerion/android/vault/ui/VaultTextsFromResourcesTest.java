package com.professor.zerion.android.vault.ui;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VaultTextsFromResourcesTest {

	private static final File RES = new File("src/main/res");
	private static final String ANDROID =
			"http://schemas.android.com/apk/res/android";

	@Test
	public void theNoteEditorTakesEveryHintFromTheTranslations()
			throws Exception {
		NodeList all = parse(new File(RES, "layout/fragment_secure_note.xml"))
				.getElementsByTagName("*");
		int hints = 0;
		for (int i = 0; i < all.getLength(); i++) {
			String hint = ((Element) all.item(i))
					.getAttributeNS(ANDROID, "hint");
			if (hint.isEmpty()) continue;
			hints++;
			assertTrue(hint, hint.startsWith("@string/"));
		}
		assertTrue(hints >= 3);
	}

	@Test
	public void theMoneroWalletScreenTakesItsLabelsFromTheTranslations()
			throws Exception {
		String code = new String(Files.readAllBytes(new File(
				"src/main/java/com/professor/zerion/android/vault/ui/"
						+ "XmrWalletDetailFragment.java").toPath()),
				StandardCharsets.UTF_8);
		assertFalse(code.contains("\" XMR available\""));
		assertFalse(code.contains("\" conf\""));
		assertFalse(code.contains("\" XMR pending\""));
		assertTrue(code.contains("R.string.vt_xmr_pending"));
		String rows = new String(Files.readAllBytes(new File(
				"src/main/java/com/professor/zerion/android/vault/ui/"
						+ "XmrTxViews.java").toPath()),
				StandardCharsets.UTF_8);
		assertFalse(rows.contains("\" conf\""));
		assertTrue(rows.contains("R.string.wallet_confirmations"));
	}

	@Test
	public void theHideContentSwitchSaysWhatItDoes() throws Exception {
		String summary = string(new File(RES, "values/strings.xml"),
				"vault_settings_hide_content_summary");
		assertNotNull(summary);
		String lower = summary.toLowerCase(Locale.ROOT);
		assertFalse(summary, lower.contains("blur"));
		assertTrue(summary, lower.contains("screenshots"));
		assertTrue(summary, lower.contains("screen recordings"));
	}

	@Test
	public void aRequiredNotePasswordIsNotCalledOptionalInAnyLanguage()
			throws Exception {
		File[] folders = RES.listFiles();
		assertNotNull(folders);
		List<String> wrong = new ArrayList<>();
		int seen = 0;
		for (File folder : folders) {
			File strings = new File(folder, "strings.xml");
			if (!folder.getName().startsWith("values")
					|| !strings.isFile()) {
				continue;
			}
			String hint = string(strings, "vault_note_password_hint");
			if (hint == null) continue;
			seen++;
			String trimmed = hint.trim();
			if (trimmed.endsWith(")") || trimmed.endsWith("\uFF09")) {
				wrong.add(folder.getName());
			}
		}
		assertTrue(seen > 40);
		assertEquals(wrong.toString(), 0, wrong.size());
	}

	private static Document parse(File file) throws Exception {
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setNamespaceAware(true);
		return factory.newDocumentBuilder().parse(file);
	}

	private static String string(File strings, String name) throws Exception {
		NodeList nodes = parse(strings).getElementsByTagName("string");
		for (int i = 0; i < nodes.getLength(); i++) {
			Element e = (Element) nodes.item(i);
			if (name.equals(e.getAttribute("name"))) return e.getTextContent();
		}
		return null;
	}
}
