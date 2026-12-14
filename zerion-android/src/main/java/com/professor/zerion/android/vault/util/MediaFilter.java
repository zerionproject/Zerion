package com.professor.zerion.android.vault.util;

import com.professor.zerion.android.vault.model.VaultItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MediaFilter {

	public static final int ALL = 0;
	public static final int PHOTOS = 1;
	public static final int VIDEOS = 2;

	private MediaFilter() {
	}

	public static List<VaultItem> apply(List<VaultItem> items, int filter) {
		List<VaultItem> out = new ArrayList<>();
		for (VaultItem item : items) {
			if (item == null) continue;
			boolean photo = item.type == VaultItem.ItemType.IMAGE;
			boolean video = item.type == VaultItem.ItemType.VIDEO;
			if (!photo && !video) continue;
			if (filter == PHOTOS && !photo) continue;
			if (filter == VIDEOS && !video) continue;
			out.add(item);
		}
		return out;
	}

	public static String documentType(String fileName) {
		if (fileName == null) return "";
		int dot = fileName.lastIndexOf('.');
		if (dot <= 0 || dot == fileName.length() - 1) return "";
		String ext = fileName.substring(dot + 1);
		if (ext.length() > 5) return "";
		for (int i = 0; i < ext.length(); i++) {
			if (!Character.isLetterOrDigit(ext.charAt(i))) return "";
		}
		return ext.toUpperCase(Locale.US);
	}
}
