package com.professor.zerion.android.conversation;

import android.content.Context;
import android.view.ContextThemeWrapper;

import com.professor.zerion.R;
import com.professor.zerion.android.conversation.ConversationCallEventItem.CallEventType;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.messaging.PrivateMessageHeader;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import java.util.Collections;

import javax.annotation.Nullable;

import androidx.lifecycle.MutableLiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class CallEventDirectionTest {

	private static Context ctx() {
		return new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
				R.style.ZerionTheme_NoActionBar);
	}

	private static ConversationCallEventItem event(CallEventType type,
			boolean outgoing, @Nullable Long durationMs) {
		PrivateMessageHeader h = new PrivateMessageHeader(
				new MessageId(getRandomId()), new GroupId(getRandomId()),
				1_000L, outgoing, true, true, true, true,
				Collections.emptyList(), -1L);
		return new ConversationCallEventItem(
				R.layout.list_item_conversation_call_event, h,
				new MutableLiveData<>("Bob"), type, "call", durationMs);
	}

	@Test
	public void anOutgoingCallShowsTheOutgoingArrow() {
		for (CallEventType type : new CallEventType[] {
				CallEventType.CALL_OFFER, CallEventType.CALL_ANSWER}) {
			ConversationCallEventItem out = event(type, true, null);
			assertFalse(out.isIncoming());
			assertEquals(R.drawable.ic_call_made, out.getDirectionIcon());
			assertEquals(ctx().getString(R.string.call_event_outgoing),
					out.getCallEventTitle(ctx()));
			assertFalse(out.isMissed());
		}
	}

	@Test
	public void anIncomingCallShowsTheIncomingArrow() {
		ConversationCallEventItem in =
				event(CallEventType.CALL_OFFER, false, null);
		assertTrue(in.isIncoming());
		assertEquals(R.drawable.ic_call_received, in.getDirectionIcon());
		assertEquals(ctx().getString(R.string.call_event_incoming),
				in.getCallEventTitle(ctx()));
		assertFalse(in.isMissed());
	}

	@Test
	public void onlyACallTheContactGaveUpOnIsMissed() {
		ConversationCallEventItem missed =
				event(CallEventType.CALL_REJECT, false, null);
		assertTrue(missed.isMissed());
		assertEquals(ctx().getString(R.string.call_event_missed),
				missed.getCallEventTitle(ctx()));

		ConversationCallEventItem declined =
				event(CallEventType.CALL_REJECT, true, null);
		assertFalse(declined.isMissed());
		assertEquals(ctx().getString(R.string.call_event_declined),
				declined.getCallEventTitle(ctx()));
		assertEquals(R.drawable.ic_call_end, declined.getDirectionIcon());
	}

	@Test
	public void anEndedCallKeepsItsLengthNextToTheTime() {
		ConversationCallEventItem ended =
				event(CallEventType.CALL_END, true, 65_000L);
		assertEquals(ctx().getString(R.string.call_event_generic),
				ended.getCallEventTitle(ctx()));
		String detail = ended.getCallEventDetail(ctx(), "08:41");
		assertTrue(detail, detail.contains(ended.getFormattedDuration(ctx())));
		assertTrue(detail, detail.endsWith("08:41"));

		assertEquals("08:41", event(CallEventType.CALL_END, true, null)
				.getCallEventDetail(ctx(), "08:41"));
		assertEquals("08:41", event(CallEventType.CALL_OFFER, true, 5_000L)
				.getCallEventDetail(ctx(), "08:41"));
	}

	@Test
	public void theOldOneLineTextStillSaysTheSame() {
		ConversationCallEventItem ended =
				event(CallEventType.CALL_END, false, 5_000L);
		assertTrue(ended.getCallEventText(ctx()).startsWith(
				ctx().getString(R.string.call_event_generic)));
		assertTrue(ended.getCallEventText(ctx()).contains(
				ended.getFormattedDuration(ctx())));
	}
}
