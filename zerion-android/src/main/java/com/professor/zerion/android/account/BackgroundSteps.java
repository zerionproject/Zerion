package com.professor.zerion.android.account;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@NotNullByDefault
final class BackgroundSteps {

	enum Page {
		ANDROID, HUAWEI_PROTECTED, HUAWEI_APP_LAUNCH, XIAOMI_RECENT,
		XIAOMI_LOCK
	}

	private static final Pattern NUMBER =
			Pattern.compile("^\\s*\\d+\\s*[.):]\\s*");

	private static final Pattern SENTENCE =
			Pattern.compile("(?<=[.!?])\\s+");

	private BackgroundSteps() {
	}

	static List<Page> pages(boolean android, boolean huaweiProtected,
			boolean huaweiAppLaunch, boolean xiaomiRecent,
			boolean xiaomiLock) {
		List<Page> pages = new ArrayList<>();
		if (android) pages.add(Page.ANDROID);
		if (huaweiProtected) pages.add(Page.HUAWEI_PROTECTED);
		if (huaweiAppLaunch) pages.add(Page.HUAWEI_APP_LAUNCH);
		if (xiaomiRecent) pages.add(Page.XIAOMI_RECENT);
		if (xiaomiLock) pages.add(Page.XIAOMI_LOCK);
		return pages;
	}

	static boolean hasVendorPageAfter(List<Page> pages, int index) {
		for (int i = index + 1; i < pages.size(); i++) {
			if (pages.get(i) != Page.ANDROID) return true;
		}
		return false;
	}

	static List<String> numbered(String text) {
		List<String> steps = new ArrayList<>();
		for (String line : text.split("\n")) {
			String step = NUMBER.matcher(line).replaceFirst("").trim();
			if (!step.isEmpty()) steps.add(step);
		}
		if (steps.size() > 1) return steps;
		steps.clear();
		for (String sentence : SENTENCE.split(text.trim())) {
			String step = sentence.trim();
			if (!step.isEmpty()) steps.add(step);
		}
		if (steps.isEmpty()) steps.add(text.trim());
		return steps;
	}
}
