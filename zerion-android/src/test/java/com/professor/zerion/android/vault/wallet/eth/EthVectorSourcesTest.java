package com.professor.zerion.android.vault.wallet.eth;

import org.junit.Test;

import java.io.File;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static com.professor.zerion.android.vault.wallet.eth.EthVectors.toHex;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class EthVectorSourcesTest {

	private static List<Map<String, String>> entries() throws Exception {
		List<Map<String, String>> out = new ArrayList<>();
		Map<String, String> cur = new HashMap<>();
		for (String line : EthVectors.text("SOURCES.txt").split("\n")) {
			if (line.isEmpty()) {
				if (!cur.isEmpty()) out.add(cur);
				cur = new HashMap<>();
				continue;
			}
			int colon = line.indexOf(": ");
			assertTrue(line, colon > 0);
			cur.put(line.substring(0, colon), line.substring(colon + 2));
		}
		if (!cur.isEmpty()) out.add(cur);
		return out;
	}

	private static void collect(File dir, String prefix, TreeSet<String> out) {
		File[] files = dir.listFiles();
		assertNotNull(files);
		for (File f : files) {
			if (f.isDirectory()) collect(f, prefix + f.getName() + "/", out);
			else out.add(prefix + f.getName());
		}
	}

	@Test
	public void everyVectorFileHasItsSourceDateAndHash() throws Exception {
		TreeSet<String> listed = new TreeSet<>();
		for (Map<String, String> e : entries()) {
			String file = e.get("file");
			assertNotNull(e.toString(), file);
			assertTrue(file, e.get("url").startsWith("https:"));
			assertTrue(file, e.get("fetched").matches("20[0-9]{2}-[0-9]{2}-[0-9]{2}"));
			assertTrue(file, e.get("sha256").matches("[0-9a-f]{64}"));
			assertNotNull(file, e.get("copy"));
			if (e.get("copy").equals("verbatim")) {
				byte[] content = EthVectors.bytes(file);
				String sha = toHex(MessageDigest.getInstance("SHA-256")
						.digest(content));
				assertEquals(file, e.get("sha256"), sha);
			} else {
				assertTrue(file, e.get("copy").startsWith("extract"));
				EthVectors.bytes(file);
			}
			listed.add(file);
		}
		URL root = EthVectorSourcesTest.class.getResource("/eth");
		assertNotNull(root);
		TreeSet<String> present = new TreeSet<>();
		collect(new File(root.toURI()), "", present);
		present.remove("SOURCES.txt");
		assertEquals(present, listed);
	}
}
