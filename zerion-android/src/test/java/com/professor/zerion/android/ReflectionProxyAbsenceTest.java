package com.professor.zerion.android;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.Assert.assertTrue;

public class ReflectionProxyAbsenceTest {

	private static final String[] SOURCE_ROOTS = {
			"src/main",
			"../zerion-core/src/main",
			"../zerion-core-android/src/main",
			"../zerion-core-api/src/main",
			"../zerion-app/src/main",
			"../zerion-app-api/src/main",
			"../zerion-wire/src/main"
	};

	@Test
	public void noShippedCodeBuildsAReflectionProxy() throws IOException {
		List<String> offenders = new ArrayList<>();
		int scanned = 0;
		for (String root : SOURCE_ROOTS) {
			Path dir = Paths.get(root);
			if (!Files.isDirectory(dir)) continue;
			try (Stream<Path> files = Files.walk(dir)) {
				for (Path p : (Iterable<Path>) files::iterator) {
					String n = p.toString();
					if (!n.endsWith(".java") && !n.endsWith(".kt")) continue;
					scanned++;
					String s = new String(Files.readAllBytes(p),
							StandardCharsets.UTF_8);
					if (s.contains("Proxy.newProxyInstance")
							|| s.contains("java.lang.reflect.Proxy")
							|| s.contains("java.lang.reflect.InvocationHandler")) {
						offenders.add(n);
					}
				}
			}
		}
		assertTrue("no sources scanned", scanned > 1000);
		assertTrue("reflection proxy in: " + offenders, offenders.isEmpty());
	}
}
