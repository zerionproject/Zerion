package com.professor.zerion.android.vault.util;

import com.professor.zerion.android.vault.model.VaultItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class MediaFilterTest {

	private static VaultItem item(VaultItem.ItemType type, String name) {
		return VaultItem.createNew(type, name, 10, new byte[0], new byte[0]);
	}

	private static List<String> names(List<VaultItem> items) {
		List<String> out = new ArrayList<>();
		for (VaultItem item : items) out.add(item.name);
		return out;
	}

	private static List<VaultItem> mixed() {
		return Arrays.asList(item(VaultItem.ItemType.IMAGE, "a.jpg"),
				item(VaultItem.ItemType.VIDEO, "b.mp4"),
				item(VaultItem.ItemType.NOTE, "note"),
				item(VaultItem.ItemType.IMAGE, "c.png"),
				item(VaultItem.ItemType.DOCUMENT, "d.pdf"));
	}

	@Test
	public void allKeepsPhotosAndVideosInTheirOrder() {
		assertEquals(Arrays.asList("a.jpg", "b.mp4", "c.png"),
				names(MediaFilter.apply(mixed(), MediaFilter.ALL)));
	}

	@Test
	public void photosLeavesVideosOut() {
		assertEquals(Arrays.asList("a.jpg", "c.png"),
				names(MediaFilter.apply(mixed(), MediaFilter.PHOTOS)));
	}

	@Test
	public void videosLeavesPhotosOut() {
		assertEquals(Arrays.asList("b.mp4"),
				names(MediaFilter.apply(mixed(), MediaFilter.VIDEOS)));
	}

	@Test
	public void aDocumentTypeIsItsShortExtensionInCapitals() {
		assertEquals("PDF", MediaFilter.documentType("report.pdf"));
		assertEquals("DOCX", MediaFilter.documentType("a.b.docx"));
		assertEquals("", MediaFilter.documentType("README"));
		assertEquals("", MediaFilter.documentType(".hidden"));
		assertEquals("", MediaFilter.documentType("name."));
		assertEquals("", MediaFilter.documentType("odd.name with space"));
		assertEquals("", MediaFilter.documentType("x.toolongext"));
	}
}
