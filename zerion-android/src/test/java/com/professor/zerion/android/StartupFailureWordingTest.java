package com.professor.zerion.android;

import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class StartupFailureWordingTest {

	private static final File RES = new File("src/main/res");
	private static final String BUTTON = "forgotten_password";
	private static final List<String> MESSAGES = Arrays.asList(
			"startup_failed_db_error",
			"startup_failed_database_corrupt",
			"startup_failed_data_too_old_error");

	@Test
	public void everyStartupFailureTextNamesTheButtonTheScreenShows()
			throws Exception {
		Map<String, Map<String, String>> all = new HashMap<>();
		File[] folders = RES.listFiles();
		assertNotNull(folders);
		for (File folder : folders) {
			File strings = new File(folder, "strings.xml");
			if (!folder.getName().startsWith("values")
					|| !strings.isFile()) {
				continue;
			}
			all.put(folder.getName(), read(strings));
		}
		assertTrue(all.containsKey("values"));
		assertTrue(all.size() > 40);

		List<String> wrong = new ArrayList<>();
		for (String folder : all.keySet()) {
			String button = resolve(all, folder, BUTTON);
			assertNotNull(button);
			assertEquals(folder, button.trim(), button);
			for (String key : MESSAGES) {
				String message = resolve(all, folder, key);
				assertNotNull(message);
				if (!message.contains(button)) {
					wrong.add(folder + "/" + key);
				}
			}
		}
		assertEquals(wrong.toString(), 0, wrong.size());
	}

	private static String resolve(Map<String, Map<String, String>> all,
			String folder, String key) {
		String own = all.get(folder).get(key);
		if (own != null) return own;
		int region = folder.indexOf("-r");
		if (region > 0) {
			Map<String, String> language =
					all.get(folder.substring(0, region));
			if (language != null && language.get(key) != null) {
				return language.get(key);
			}
		}
		return all.get("values").get(key);
	}

	private static Map<String, String> read(File strings) throws Exception {
		Map<String, String> out = new HashMap<>();
		NodeList nodes = DocumentBuilderFactory.newInstance()
				.newDocumentBuilder().parse(strings)
				.getElementsByTagName("string");
		for (int i = 0; i < nodes.getLength(); i++) {
			Element e = (Element) nodes.item(i);
			String name = e.getAttribute("name");
			if (BUTTON.equals(name) || MESSAGES.contains(name)) {
				out.put(name, e.getTextContent());
			}
		}
		return out;
	}
}
