package com.professor.zerion.android.conversation;

import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;

import com.professor.zerion.R;
import com.professor.zerion.android.attachment.AttachmentItemsForTests;
import com.professor.zerion.android.attachment.AttachmentItemResult;
import com.professor.zerion.android.attachment.AttachmentManager;
import com.professor.zerion.android.attachment.AttachmentResult;
import com.professor.zerion.android.security.TestAndroidKeyStore;
import com.professor.zerion.android.view.ImagePreview;
import com.professor.zerion.android.view.TextAttachmentController;
import com.professor.zerion.android.view.TextAttachmentController.AttachmentListener;
import com.professor.zerion.android.view.TextInputView;
import com.professor.zerion.android.view.TextSendController.SendState;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.attachment.AttachmentHeader;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class SecretNoteComposerTest {

	static {
		TestAndroidKeyStore.register();
	}

	private AppCompatActivity activity;
	private TextInputView input;
	private TextAttachmentController controller;
	private FakeAttachments attachments;
	private FakeListener listener;
	private View panel;
	private ImageButton shield;
	private SecretNoteComposer composer;
	private final List<String> notes = new ArrayList<>();
	private final List<Integer> countdowns = new ArrayList<>();

	@Before
	public void setUp() {
		activity = Robolectric.buildActivity(AppCompatActivity.class)
				.setup().get();
		activity.setTheme(R.style.ZerionTheme_NoActionBar);
		View screen = activity.getLayoutInflater().inflate(
				R.layout.activity_conversation, new FrameLayout(activity),
				false);
		panel = screen.findViewById(R.id.chSecretPanel);
		input = screen.findViewById(R.id.text_input_container);
		shield = input.findViewById(R.id.secretNoteButton);
		attachments = new FakeAttachments();
		listener = new FakeListener();
		controller = new TextAttachmentController(input,
				new ImagePreview(activity), listener, attachments);
		input.setSendController(controller);
		composer = new SecretNoteComposer(panel, shield, input, controller,
				(text, seconds) -> {
					notes.add(text);
					countdowns.add(seconds);
				});
	}

	private EditText edit() {
		return input.findViewById(R.id.input_text);
	}

	private ViewGroup chips() {
		return panel.findViewById(R.id.chSecretChips);
	}

	private View send() {
		return input.findViewById(R.id.sendButton);
	}

	private void stagePhoto() {
		Uri uri = Uri.parse("content://picked/0");
		AttachmentHeader h = new AttachmentHeader(new GroupId(getRandomId()),
				new MessageId(getRandomId()), "image/jpeg");
		attachments.headers.add(h);
		List<AttachmentItemResult> results = new ArrayList<>();
		results.add(AttachmentItemsForTests.result(uri,
				AttachmentItemsForTests.available(h, "jpg")));
		controller.onImageReceived(Collections.singletonList(uri));
		attachments.result.setValue(new AttachmentResult(results, true));
	}

	@Test
	public void thePanelIsHiddenUntilTheShieldIsTapped() {
		assertEquals(View.GONE, panel.getVisibility());
		assertFalse(composer.isOn());
		assertFalse(controller.isSecretNoteMode());
		assertEquals(activity.getString(R.string.ch_secret_note_enter),
				String.valueOf(shield.getContentDescription()));

		shield.performClick();

		assertEquals(View.VISIBLE, panel.getVisibility());
		assertTrue(composer.isOn());
		assertTrue(controller.isSecretNoteMode());
		assertTrue(shield.isSelected());
		assertEquals(activity.getString(R.string.secret_note_label),
				String.valueOf(edit().getHint()));
		assertEquals(activity.getString(R.string.ch_secret_note_leave),
				String.valueOf(shield.getContentDescription()));
	}

	@Test
	public void theChipsAreTheSelfDestructTimesInOrder() {
		assertEquals(SecretNoteComposer.COUNTDOWNS.length,
				SecretNoteComposer.LABELS.length);
		assertEquals(SecretNoteComposer.COUNTDOWNS.length,
				chips().getChildCount());
		int last = 0;
		for (int seconds : SecretNoteComposer.COUNTDOWNS) {
			assertTrue(seconds > last);
			last = seconds;
		}
		assertTrue(chips().getChildAt(0).isSelected());
		assertEquals(10, composer.countdownSeconds());
	}

	@Test
	public void sendInSecretModeHandsTheTextAndTheChosenTimeToTheNoteSender() {
		shield.performClick();
		chips().getChildAt(3).performClick();
		assertEquals(600, composer.countdownSeconds());
		edit().setText("  the plan  ");

		send().performClick();

		assertEquals(Collections.singletonList("the plan"), notes);
		assertEquals(Collections.singletonList(600), countdowns);
		assertNull("the note went out as an ordinary message",
				listener.text);
		assertEquals(0, listener.sends);
		assertEquals("", edit().getText().toString());
		assertTrue("secret mode ended by itself", composer.isOn());
	}

	@Test
	public void anEmptyNoteIsNotSent() {
		shield.performClick();
		edit().setText("   ");

		controller.onSendEvent();

		assertTrue(notes.isEmpty());
		assertEquals(0, listener.sends);
	}

	@Test
	public void aNoteThatIsTooLongIsNotSent() {
		shield.performClick();
		StringBuilder longText = new StringBuilder();
		while (!ConversationActivity.secretNoteTooLong(longText.toString())) {
			longText.append("0123456789abcdef0123456789abcdef");
		}
		edit().setText(longText);

		controller.onSendEvent();

		assertTrue(notes.isEmpty());
		assertEquals(0, listener.sends);
	}

	@Test
	public void leavingPutsTheComposerBackToOrdinaryMessages() {
		CharSequence hint = edit().getHint();
		shield.performClick();

		panel.findViewById(R.id.chSecretClose).performClick();

		assertEquals(View.GONE, panel.getVisibility());
		assertFalse(controller.isSecretNoteMode());
		assertFalse(shield.isSelected());
		assertEquals(String.valueOf(hint), String.valueOf(edit().getHint()));
		edit().setText("hello");
		send().performClick();
		assertTrue(notes.isEmpty());
		assertEquals("hello", listener.text);
		assertEquals(1, listener.sends);
	}

	@Test
	public void theShieldAlsoLeavesSecretMode() {
		shield.performClick();
		shield.performClick();
		assertFalse(composer.isOn());
		assertEquals(View.GONE, panel.getVisibility());
	}

	@Test
	public void secretModeIsRefusedWhileAnAttachmentIsStaged() {
		stagePhoto();
		assertTrue(controller.hasAttachments());

		shield.performClick();

		assertFalse(composer.isOn());
		assertFalse(controller.isSecretNoteMode());
		assertEquals(View.GONE, panel.getVisibility());
	}

	@Test
	public void theSendButtonSaysItSendsASecretNote() {
		View button = send();
		shield.performClick();
		assertEquals(activity.getString(R.string.secret_note_button_desc),
				String.valueOf(button.getContentDescription()));
		composer.leave();
		assertEquals(activity.getString(R.string.send),
				String.valueOf(button.getContentDescription()));
	}

	private static class FakeAttachments implements AttachmentManager {

		final List<AttachmentHeader> headers = new ArrayList<>();
		MutableLiveData<AttachmentResult> result = new MutableLiveData<>();

		@Override
		public LiveData<AttachmentResult> storeAttachments(Collection<Uri> uri,
				boolean restart) {
			result = new MutableLiveData<>();
			return result;
		}

		@Override
		public List<AttachmentHeader> getAttachmentHeadersForSending() {
			return new ArrayList<>(headers);
		}

		@Override
		public boolean hasValidAttachments() {
			return !headers.isEmpty();
		}

		@Override
		public void cancel() {
			headers.clear();
		}
	}

	private class FakeListener implements AttachmentListener {

		final MutableLiveData<SendState> state = new MutableLiveData<>();
		@Nullable
		String text;
		int sends;

		@Override
		public LiveData<SendState> onSendClick(@Nullable String text,
				List<AttachmentHeader> headers, long timer) {
			this.text = text;
			sends++;
			return state;
		}

		@Override
		public void onAttachImageClicked() {
		}

		@Override
		public void onTooManyAttachments() {
		}

		@Override
		public void onDisappearingMessagesTimerChanged(long timer) {
		}

		@Override
		public Lifecycle getLifecycle() {
			return activity.getLifecycle();
		}
	}
}
