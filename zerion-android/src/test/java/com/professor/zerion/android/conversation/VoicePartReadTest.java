package com.professor.zerion.android.conversation;

import org.junit.Test;
import org.zerionproject.core.api.sync.MessageId;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class VoicePartReadTest {

	private static final String MEMO = "0123456789abcdef";

	@Test
	public void laterPartsAreKnownAndFollowTheirFirstPart() {
		VoicePartIndex index = new VoicePartIndex();
		MessageId first = id(1);
		MessageId second = id(2);
		MessageId third = id(3);
		MessageId sentSecond = id(4);
		index.note(second, false, part(1));
		index.note(first, false, part(0));
		index.note(third, false, part(2));
		index.note(sentSecond, true, part(1));
		index.note(id(5), false, "plain words");

		assertFalse(index.isLaterPart(first));
		assertTrue(index.isLaterPart(second));
		assertTrue(index.isLaterPart(third));
		assertFalse(index.isLaterPart(id(5)));
		assertEquals(Arrays.asList(second, third), index.laterPartsOf(first));
		assertTrue(index.laterPartsOf(second).isEmpty());
		assertEquals(first, index.firstPart(false, MEMO));
		assertNull(index.firstPart(true, MEMO));
	}

	@Test
	public void aLaterPartIsReadOnlyOnceItsFirstPartIsRead() {
		VoicePartIndex index = new VoicePartIndex();
		MessageId first = id(1);
		MessageId second = id(2);
		MessageId orphan = id(3);
		index.note(first, false, part(0));
		index.note(second, false, part(1));
		index.note(orphan, false, "[VMP:1:fedcba9876543210:1:4:1200:AAAA]");

		assertFalse(index.firstPartRead(second,
				new HashSet<>(Arrays.asList(first, second))));
		assertTrue(index.firstPartRead(second,
				Collections.singleton(second)));
		assertFalse(index.firstPartRead(orphan,
				Collections.singleton(orphan)));
		assertFalse(index.firstPartRead(first, Collections.emptySet()));
	}

	@Test
	public void theScreenNeverMarksALaterPartReadOnItsOwn() throws Exception {
		String vm = source("ConversationViewModel.java");
		int at = vm.indexOf("void markMessageRead(GroupId g, MessageId m) {");
		String mark = vm.substring(at, vm.indexOf("void markVoicePartRead(",
				at));
		assertTrue(mark.contains("if (voiceParts.isLaterPart(m)) return;"));
		assertTrue(mark.contains("voiceParts.laterPartsOf(m)"));
		assertFalse(vm.contains("p.seq > 0) || hiddenRow(t)"));
		String activity = source("ConversationActivity.java");
		int shown = activity.indexOf("if (part.seq > 0) {");
		String later = activity.substring(shown,
				activity.indexOf("getReassembledVoiceMessage", shown));
		assertTrue(later.contains("firstItem.getSecond().isRead()"));
		assertTrue(later.contains("viewModel.markVoicePartRead("));
		assertFalse(later.contains("viewModel.markMessageRead("));
	}

	private static String source(String name) throws Exception {
		return new String(Files.readAllBytes(Paths.get(
				"src/main/java/com/professor/zerion/android/conversation/"
						+ name)), StandardCharsets.UTF_8);
	}

	private static String part(int seq) {
		return "[VMP:1:" + MEMO + ":" + seq + ":4:1200:AAAA]";
	}

	private static MessageId id(int fill) {
		byte[] b = new byte[32];
		Arrays.fill(b, (byte) fill);
		return new MessageId(b);
	}
}
