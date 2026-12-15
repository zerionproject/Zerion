package com.professor.zerion.android.conversation;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.homelist.HomePreview;
import com.professor.zerion.android.util.DisplayNames;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.grouptr.GroupTrInvitationHeader;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import java.util.Collections;

import androidx.lifecycle.MutableLiveData;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.getRandomBytes;
import static org.zerionproject.core.test.TestUtils.getRandomId;
import static org.zerionproject.core.test.TestUtils.getSignaturePublicKey;
import static org.zerionproject.core.api.identity.Author.FORMAT_VERSION;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SenderMetadataDisplayTest {

	private static final String RLO = "\u202E";
	private static final String CALL_TEXT = "VOICE_CALL:CALL_END:abc:3600000";

	private final Context ctx = ApplicationProvider.getApplicationContext();
	private final GroupId group = new GroupId(getRandomId());

	private ConversationVisitor visitor(String text) {
		return new ConversationVisitor(ctx, m -> text,
				h -> Collections.emptyList(), new MutableLiveData<>("Mia"),
				null);
	}

	private PrivateMessageHeader header(boolean local) {
		return new PrivateMessageHeader(new MessageId(getRandomId()), group,
				1_000L, local, true, true, true, true,
				Collections.emptyList(), -1L);
	}

	@Test
	public void aContactCannotWriteAnEntryIntoTheCallLog() {
		assertNull(visitor(CALL_TEXT).visitPrivateMessageHeader(
				header(false)));
	}

	@Test
	public void callEntriesStoredByThisPhoneStillShow() {
		ConversationItem item = visitor(CALL_TEXT)
				.visitPrivateMessageHeader(header(true));
		assertTrue(item instanceof ConversationCallEventItem);
	}

	@Test
	public void anOrdinaryMessageStillShowsItsText() {
		ConversationItem item = visitor("hello")
				.visitPrivateMessageHeader(header(false));
		assertEquals("hello", item.getText());
	}

	@Test
	public void anInvitationCardLosesHiddenCharactersInNames() {
		GroupTrInvitationHeader h = new GroupTrInvitationHeader(
				new MessageId(getRandomId()), new GroupId(getRandomId()),
				1_000L, false, false, false, false,
				new GroupId(getRandomId()), "Cl" + RLO + "ub\u0007",
				getRandomBytes(32), RLO + "Ca\u200Brol", getRandomBytes(32),
				1_000L, getRandomBytes(32));
		ConversationItem item = h.accept(visitor(null));
		assertEquals(ctx.getString(R.string.grouptr_member_invitation_received,
				"Mia", "Club", "Carol"), item.getText());
	}

	@Test
	public void aPinnedMessageShowsCleanText() {
		ConversationMessageItem item = new ConversationMessageItem(
				R.layout.list_item_conversation_msg_in, header(false),
				new MutableLiveData<>("Bob"));
		item.setText("pay" + RLO + "lap\u200B.com\nsecond line");
		assertEquals("paylap.com", PinnedPreview.of(ctx, item, null));
	}

	@Test
	public void hiddenCallRowsAreMarkedReadWhenTheChatOpens() {
		assertTrue(ConversationViewModel.hiddenRow(CALL_TEXT));
		assertTrue(ConversationViewModel.hiddenRow("\0ZSIG\1\0{}"));
		assertFalse(ConversationViewModel.hiddenRow("hello"));
		assertFalse(ConversationViewModel.hiddenRow(null));
	}

	@Test
	public void anIntroducedNameIsCleanedAndKeepsItsIsolation() {
		String hebrew = new String(new int[] {0x05D0, 0x05D1, 0x05D2}, 0, 3);
		Author author = new Author(new AuthorId(getRandomId()), FORMAT_VERSION,
				RLO + hebrew + "\u0007", getSignaturePublicKey());
		String shown = ConversationVisitor.introducedName(author, null, true);
		assertEquals(DisplayNames.isolate(hebrew), shown);
		assertFalse(shown.contains(RLO));
		assertEquals(hebrew,
				ConversationVisitor.introducedName(author, null, false));
		String aliased = ConversationVisitor.introducedName(author,
				"Dan" + RLO, true);
		assertFalse(aliased.contains(RLO));
		assertTrue(aliased.contains("Dan"));
	}

	@Test
	public void aHomeListPreviewIsNotCutInsideAnEmoji() {
		String family = new String(new int[] {0x1F468, 0x200D, 0x1F469}, 0, 3);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < HomePreview.MAX_CHARS - 1; i++) sb.append('a');
		String before = sb.toString();
		assertEquals(before + new String(new int[] {0x2026}, 0, 1),
				HomePreview.oneLine(before + family));
	}

	@Test
	public void aHomeListPreviewShowsCleanText() {
		assertEquals("a b c", HomePreview.oneLine("a\n" + RLO + "b\r\nc"));
		String shown = HomePreview.oneLine("\u2066x\u2069");
		assertEquals("x", shown);
		assertFalse(HomePreview.oneLine("abc\u0007").contains("\u0007"));
	}
}
