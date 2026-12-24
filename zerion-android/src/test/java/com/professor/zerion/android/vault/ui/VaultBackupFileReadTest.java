package com.professor.zerion.android.vault.ui;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.VaultManager.ImportRefusedException;
import com.professor.zerion.android.vault.VaultManager.ImportRefusedException.Reason;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class VaultBackupFileReadTest {

	private static byte[] pattern(int length) {
		byte[] out = new byte[length];
		for (int i = 0; i < length; i++) out[i] = (byte) (i * 7 + 3);
		return out;
	}

	private static final class Counting extends InputStream {

		private final InputStream source;
		int served;

		Counting(byte[] content) {
			source = new ByteArrayInputStream(content);
		}

		@Override
		public int read() throws IOException {
			int b = source.read();
			if (b >= 0) served++;
			return b;
		}

		@Override
		public int read(byte[] target, int offset, int length)
				throws IOException {
			int n = source.read(target, offset, Math.min(length, 1000));
			if (n > 0) served += n;
			return n;
		}
	}

	@Test
	public void aFileUpToTheLimitIsReadWhole() throws Exception {
		byte[] content = pattern(200_000);
		for (long declared : new long[] {-1, 0, 200_000, 150_000, 1}) {
			assertArrayEquals("declared " + declared, content,
					VaultViewModel.readBackupFile(new Counting(content),
							declared, 200_000));
		}
		assertArrayEquals(new byte[0], VaultViewModel.readBackupFile(
				new Counting(new byte[0]), -1, 10));
		assertArrayEquals(new byte[0], VaultViewModel.readBackupFile(
				new Counting(new byte[0]), 5, 10));
	}

	@Test
	public void aFileOverTheDeclaredLimitIsRefusedBeforeItIsRead() {
		Counting source = new Counting(pattern(5000));
		ImportRefusedException e = assertThrows(ImportRefusedException.class,
				() -> VaultViewModel.readBackupFile(source, 5000, 4999));
		assertEquals(Reason.TOO_LARGE, e.reason);
		assertEquals(0, source.served);
	}

	@Test
	public void aFileThatIsLongerThanItSaysStopsAtTheLimit() {
		for (long declared : new long[] {-1, 0, 100, 199_999}) {
			Counting source = new Counting(pattern(900_000));
			ImportRefusedException e = assertThrows(
					ImportRefusedException.class,
					() -> VaultViewModel.readBackupFile(source, declared,
							200_000));
			assertEquals(Reason.TOO_LARGE, e.reason);
			assertTrue("served " + source.served,
					source.served <= 200_001);
		}
	}

	@Test
	public void everyRefusalReasonHasATextOfItsOwn() {
		Set<Integer> texts = new HashSet<>();
		for (Reason reason : Reason.values()) {
			if (reason == Reason.CANCELLED) continue;
			int text = VaultViewModel.importRefusalText(reason);
			assertTrue(reason.name(), texts.add(text));
			assertTrue(text != R.string.imp13_fail_other);
		}
	}
}
