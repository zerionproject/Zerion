package com.professor.zerion.android.conversation;

import com.professor.zerion.android.conversation.voice.VoiceMessageChunkFormat;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.sync.MessageId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
final class VoicePartIndex {

	private final Map<String, MessageId> firstParts = new HashMap<>();
	private final Map<MessageId, String> memoOfFirst = new HashMap<>();
	private final Map<String, Set<MessageId>> laterParts = new HashMap<>();
	private final Map<MessageId, String> memoOfLater = new HashMap<>();

	synchronized void note(MessageId m, boolean local, @Nullable String text) {
		VoiceMessageChunkFormat.Part p = VoiceMessageChunkFormat.parse(text);
		if (p == null) return;
		String key = VoiceMemoParts.key(local, p.memoId);
		if (p.seq == 0) {
			firstParts.put(key, m);
			memoOfFirst.put(m, key);
		} else {
			Set<MessageId> later = laterParts.get(key);
			if (later == null) {
				later = new LinkedHashSet<>();
				laterParts.put(key, later);
			}
			later.add(m);
			memoOfLater.put(m, key);
		}
	}

	synchronized boolean isLaterPart(MessageId m) {
		return memoOfLater.containsKey(m);
	}

	synchronized List<MessageId> laterPartsOf(MessageId first) {
		String key = memoOfFirst.get(first);
		if (key == null) return new ArrayList<>();
		Set<MessageId> later = laterParts.get(key);
		return later == null ? new ArrayList<>() : new ArrayList<>(later);
	}

	@Nullable
	synchronized MessageId firstPart(boolean local, String memoId) {
		return firstParts.get(VoiceMemoParts.key(local, memoId));
	}

	synchronized boolean firstPartRead(MessageId later,
			Collection<MessageId> unread) {
		String key = memoOfLater.get(later);
		if (key == null) return false;
		MessageId first = firstParts.get(key);
		return first != null && !unread.contains(first);
	}
}
