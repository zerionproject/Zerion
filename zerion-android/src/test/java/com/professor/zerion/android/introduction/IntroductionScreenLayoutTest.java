package com.professor.zerion.android.introduction;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import com.professor.zerion.R;
import com.professor.zerion.android.view.TextInputView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import androidx.appcompat.app.AppCompatActivity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class IntroductionScreenLayoutTest {

	public static class Host extends AppCompatActivity {

		@Override
		protected void onCreate(Bundle savedInstanceState) {
			setTheme(R.style.ZerionTheme_NoActionBar);
			super.onCreate(savedInstanceState);
		}
	}

	private Host host;

	@Before
	public void setUp() {
		host = Robolectric.buildActivity(Host.class).setup().get();
	}

	private String text(int id) {
		TextView v = host.findViewById(id);
		assertNotNull(v);
		return v.getText().toString();
	}

	@Test
	public void theMessageStepShowsBothContactsAndOneButton() {
		host.setContentView(R.layout.introduction_message);
		assertNotNull(host.findViewById(R.id.avatarContact1));
		assertNotNull(host.findViewById(R.id.avatarContact2));
		assertNotNull(host.findViewById(R.id.nameContact1));
		assertNotNull(host.findViewById(R.id.nameContact2));
		assertNotNull(host.findViewById(R.id.progressBar));
		assertNotNull(host.findViewById(R.id.introductionNotPossibleView));
		assertEquals("Change", text(R.id.introductionChange));
		TextInputView input =
				host.findViewById(R.id.introductionMessageView);
		assertTrue(input instanceof IntroductionInputView);
		assertEquals(View.GONE, input.getVisibility());
		assertEquals("Make introduction", text(R.id.compositeSendButton));
		assertEquals("Add a message (optional)",
				text(R.id.introductionMessageCaption));
		assertNotNull(host.findViewById(R.id.emojiTextInput));
	}

	@Test
	public void theNoteSaysBothNeedToAccept() {
		host.setContentView(R.layout.introduction_message);
		String note = text(R.id.introductionBothAcceptNote);
		assertTrue(note, note.startsWith("Both need to accept"));
	}

	@Test
	public void theChangeLinkIsLargeEnoughToTap() {
		host.setContentView(R.layout.introduction_message);
		View change = host.findViewById(R.id.introductionChange);
		float density = host.getResources().getDisplayMetrics().density;
		assertTrue(change.getMinimumHeight() >= Math.round(48 * density));
	}

	@Test
	public void theFirstStepAsksWhichContactToIntroduce() {
		host.setContentView(R.layout.cl_fragment_introduction_chooser);
		assertNotNull(host.findViewById(R.id.list));
		String all = text(R.id.introductionChooserTitle) + "\n"
				+ text(R.id.introductionChooserSubtitle);
		assertEquals("Introduce your contacts\nChoose the contact you want"
				+ " to introduce.", all);
	}
}
