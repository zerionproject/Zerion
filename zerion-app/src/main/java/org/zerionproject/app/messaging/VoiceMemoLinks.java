package org.zerionproject.app.messaging;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.client.ClientHelper;
import org.zerionproject.core.api.data.BdfDictionary;
import org.zerionproject.core.api.data.BdfEntry;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.db.DatabaseComponent;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.db.NoSuchMessageException;
import org.zerionproject.core.api.db.Transaction;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.Message;
import org.zerionproject.core.api.sync.MessageId;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;

import javax.annotation.Nullable;

import static org.zerionproject.app.messaging.MessagingConstants.MSG_KEY_LOCAL;

@NotNullByDefault
final class VoiceMemoLinks {

	static final String MSG_KEY_VOICE_MEMO = "voiceMemo";
	static final String MSG_KEY_VOICE_PART = "voicePart";
	static final String GROUP_KEY_GONE_VOICE_MEMOS = "goneVoiceMemos";
	static final int MAX_GONE_MEMOS = 256;
	static final long ORPHAN_PART_KEPT_MS = 1000L;

	private final ClientHelper clientHelper;
	private final DatabaseComponent db;

	VoiceMemoLinks(ClientHelper clientHelper, DatabaseComponent db) {
		this.clientHelper = clientHelper;
		this.db = db;
	}

	static void note(BdfDictionary meta,
			@Nullable VoiceMemoFormatCheck.Part part) {
		if (part == null) return;
		meta.put(MSG_KEY_VOICE_MEMO, part.memoId);
		meta.put(MSG_KEY_VOICE_PART, (long) part.seq);
	}

	static boolean isLaterPart(@Nullable VoiceMemoFormatCheck.Part part) {
		return part != null && part.seq > 0;
	}

	@Nullable
	VoiceMemoFormatCheck.Part partOf(Transaction txn, Message m,
			BdfDictionary meta) throws DbException, FormatException {
		String memoId = meta.getOptionalString(MSG_KEY_VOICE_MEMO);
		Long seq = meta.getOptionalLong(MSG_KEY_VOICE_PART);
		if (memoId != null && seq != null) {
			return new VoiceMemoFormatCheck.Part(memoId, seq.intValue());
		}
		VoiceMemoFormatCheck.Part part = partOf(m);
		if (part != null) {
			BdfDictionary noted = new BdfDictionary();
			note(noted, part);
			clientHelper.mergeMessageMetadata(txn, m.getId(), noted);
		}
		return part;
	}

	@Nullable
	VoiceMemoFormatCheck.Part partOf(Message m) {
		try {
			BdfList body = clientHelper.toList(m);
			String text = body.size() == 1 ? body.getOptionalString(0)
					: body.getOptionalString(1);
			return VoiceMemoFormatCheck.part(text);
		} catch (FormatException e) {
			return null;
		}
	}

	boolean isGone(Transaction txn, GroupId g, boolean local, String memoId)
			throws DbException, FormatException {
		BdfList gone = clientHelper.getGroupMetadataAsDictionary(txn, g)
				.getOptionalList(GROUP_KEY_GONE_VOICE_MEMOS);
		if (gone == null) return false;
		String key = key(local, memoId);
		for (int i = 0; i < gone.size(); i++) {
			if (key.equals(gone.getOptionalString(i))) return true;
		}
		return false;
	}

	void removeSoon(Transaction txn, MessageId m) throws DbException {
		db.setCleanupTimerDuration(txn, m, ORPHAN_PART_KEPT_MS);
		db.startCleanupTimer(txn, m);
	}

	Collection<MessageId> withParts(Transaction txn, GroupId g,
			Collection<MessageId> ids) throws DbException {
		Set<MessageId> all = new LinkedHashSet<>(ids);
		for (MessageId id : ids) {
			try {
				BdfDictionary meta =
						clientHelper.getMessageMetadataAsDictionary(txn, id);
				Long part = meta.getOptionalLong(MSG_KEY_VOICE_PART);
				String memoId = meta.getOptionalString(MSG_KEY_VOICE_MEMO);
				if (part == null || part != 0L || memoId == null) continue;
				boolean local = meta.getBoolean(MSG_KEY_LOCAL, false);
				markGone(txn, g, local, memoId);
				all.addAll(clientHelper.getMessageIds(txn, g, BdfDictionary.of(
						new BdfEntry(MSG_KEY_VOICE_MEMO, memoId),
						new BdfEntry(MSG_KEY_LOCAL, local))));
			} catch (NoSuchMessageException | FormatException e) {
			}
		}
		return all;
	}

	private void markGone(Transaction txn, GroupId g, boolean local,
			String memoId) throws DbException, FormatException {
		BdfList gone = clientHelper.getGroupMetadataAsDictionary(txn, g)
				.getOptionalList(GROUP_KEY_GONE_VOICE_MEMOS);
		BdfList kept = new BdfList();
		String key = key(local, memoId);
		if (gone != null) {
			for (int i = 0; i < gone.size(); i++) {
				String k = gone.getOptionalString(i);
				if (k != null && !k.equals(key)) kept.add(k);
			}
		}
		kept.add(key);
		while (kept.size() > MAX_GONE_MEMOS) kept.remove(0);
		clientHelper.mergeGroupMetadata(txn, g, BdfDictionary.of(
				new BdfEntry(GROUP_KEY_GONE_VOICE_MEMOS, kept)));
	}

	private static String key(boolean local, String memoId) {
		return (local ? "L" : "R") + memoId;
	}
}
