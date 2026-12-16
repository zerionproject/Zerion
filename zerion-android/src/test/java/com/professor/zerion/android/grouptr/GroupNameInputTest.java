package com.professor.zerion.android.grouptr;

import android.content.Intent;
import android.os.Looper;
import android.widget.EditText;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.security.TestAndroidKeyStore;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrLimits;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrState;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.robolectric.Shadows.shadowOf;
import static org.zerionproject.core.test.TestUtils.getRandomId;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class GroupNameInputTest {

	static {
		TestAndroidKeyStore.register();
	}

	@Test
	public void theLimitsAreTheBytesEveryReceiverChecks() {
		assertEquals(0, GroupNameInput.groupNameProblem(repeat("\u00e9", 50)));
		assertEquals(R.string.name_too_long,
				GroupNameInput.groupNameProblem(repeat("\u00e9", 50) + "a"));
		assertEquals(0, GroupNameInput.aliasProblem(repeat("\u00e9", 128)));
		assertEquals(R.string.name_too_long,
				GroupNameInput.aliasProblem(repeat("\u00e9", 128) + "a"));
		assertEquals(0, GroupNameInput.aliasProblem(""));
		assertEquals(0, GroupNameInput.aliasProblem("Captain"));
	}

	@Test
	public void anAliasThatLooksGeneratedIsRefused() {
		assertEquals(R.string.grouptr_alias_looks_incognito,
				GroupNameInput.aliasProblem("Amber Falcon 27"));
		assertEquals(R.string.grouptr_alias_looks_incognito,
				GroupNameInput.aliasProblem(" Silver Fox 33 "));
		assertEquals(0, GroupNameInput.aliasProblem("amber falcon 27"));
	}

	@Test
	public void aRefusalFromTheGroupNamesTheReason() {
		assertEquals(R.string.name_too_long, GroupNameInput.refusal(
				new GroupTrAuthException(
						GroupTrAuthException.Reason.NAME_TOO_LONG),
				R.string.grouptr_error_save));
		assertEquals(R.string.grouptr_alias_looks_incognito,
				GroupNameInput.refusal(new GroupTrAuthException(
								GroupTrAuthException.Reason.NAME_LOOKS_INCOGNITO),
						R.string.grouptr_error_save));
		assertEquals(R.string.grouptr_error_save, GroupNameInput.refusal(
				new GroupTrAuthException(
						GroupTrAuthException.Reason.NOT_CREATOR),
				R.string.grouptr_error_save));
	}

	@Test
	public void theInputsStopAtTheByteLimit() {
		EditText name = new EditText(
				ApplicationProvider.getApplicationContext());
		GroupNameInput.limitGroupName(name);
		name.setText(repeat("\u00e9", 80));
		assertEquals(GroupTrLimits.MAX_GROUP_NAME_LENGTH,
				bytes(name.getText().toString()));
		EditText alias = new EditText(
				ApplicationProvider.getApplicationContext());
		GroupNameInput.limitAlias(alias);
		alias.setText(repeat("\u00e9", 200));
		assertEquals(GroupTrLimits.MAX_MEMBER_NAME_LENGTH,
				bytes(alias.getText().toString()));
		alias.setText(repeat("a", 300));
		assertEquals(GroupTrLimits.MAX_MEMBER_NAME_LENGTH,
				alias.getText().length());
	}

	@Test
	public void theCreateScreenTakesAGroupNameLongerThanSixtyFourChars()
			throws Exception {
		GroupTrManager m = manager();
		GroupIncognitoChoiceTest.ProbeCreate a = openCreate(m);
		String longName = repeat("a", 100);
		TextInputEditText name = a.findViewById(R.id.groupNameInput);
		name.setText(longName + "b");
		assertEquals(longName, name.getText().toString());
		a.findViewById(R.id.createButton).performClick();
		idle();
		verify(m).createGroup(eq(longName), isNull());
	}

	@Test
	public void theCreateScreenRefusesAGeneratedLookingAlias()
			throws Exception {
		GroupTrManager m = manager();
		GroupIncognitoChoiceTest.ProbeCreate a = openCreate(m);
		TextInputEditText name = a.findViewById(R.id.groupNameInput);
		name.setText("Club");
		TextInputEditText nickname = a.findViewById(R.id.nicknameInput);
		nickname.setText("Amber Falcon 27");
		a.findViewById(R.id.createButton).performClick();
		idle();
		verify(m, never()).createGroup(anyString(), any());
		TextInputLayout layout = a.findViewById(R.id.nicknameLayout);
		assertEquals(a.getString(R.string.grouptr_alias_looks_incognito),
				String.valueOf(layout.getError()));

		nickname.setText("Captain");
		a.findViewById(R.id.createButton).performClick();
		idle();
		assertNull(layout.getError());
		verify(m).createGroup(eq("Club"), isNull());
		verify(m).setStealthName(any(), eq("Captain"));
	}

	@Test
	public void everyAliasDialogUsesTheSharedChecks() throws Exception {
		for (String screen : new String[] {"GroupTrAdminActivity",
				"GroupTrConversationActivity"}) {
			String src = source(screen);
			assertTrue(screen, src.contains("GroupNameInput.limitAlias(editor)"));
			assertTrue(screen, src.contains(".aliasProblem(v)"));
			assertTrue(screen, src.contains("GroupNameInput.refusal(ex,"));
		}
		String layout = new String(Files.readAllBytes(new File(
				"src/main/res/layout/activity_grouptr_create.xml").toPath()),
				StandardCharsets.UTF_8);
		assertFalse(layout.contains("maxLength"));
	}

	@Test
	public void theInviteAndCreateScreensSayWhenTheNameIsTooLong()
			throws Exception {
		String invite = source("GroupTrInviteMembersActivity");
		assertTrue(invite.contains("GroupTrAuthException.Reason.NAME_TOO_LONG"));
		assertTrue(invite.contains("getString(R.string.name_too_long)"));
		String admin = source("GroupTrAdminActivity");
		assertTrue(admin.contains("toast(GroupNameInput.refusal(ex,\n"
				+ "\t\t\t\t\t\t\t\tR.string.grouptr_error_add));"));
		String create = source("GroupTrCreateActivity");
		assertTrue(create.contains("GroupNameInput.refusal(e,\n"
				+ "\t\t\t\t\t\t\tR.string.grouptr_error_create)"));
	}

	private static String source(String name) throws Exception {
		return new String(Files.readAllBytes(new File(
				"src/main/java/com/professor/zerion/android/grouptr/" + name
						+ ".java").toPath()), StandardCharsets.UTF_8);
	}

	private GroupTrManager manager() throws Exception {
		GroupTrManager m = mock(GroupTrManager.class);
		GroupTrState s = new GroupTrState(getRandomId(), "Club",
				new byte[32], new byte[32], "Carol", 0L, 0L, false,
				new ArrayList<>());
		when(m.createGroup(anyString(), any())).thenReturn(s);
		return m;
	}

	private GroupIncognitoChoiceTest.ProbeCreate openCreate(GroupTrManager m) {
		GroupIncognitoChoiceTest.ProbeCreate.manager = m;
		Intent i = new Intent(ApplicationProvider.getApplicationContext(),
				GroupIncognitoChoiceTest.ProbeCreate.class);
		GroupIncognitoChoiceTest.ProbeCreate a = Robolectric.buildActivity(
				GroupIncognitoChoiceTest.ProbeCreate.class, i).setup().get();
		idle();
		return a;
	}

	private static int bytes(String s) {
		return s.getBytes(StandardCharsets.UTF_8).length;
	}

	private static String repeat(String s, int times) {
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < times; i++) b.append(s);
		return b.toString();
	}

	private static void idle() {
		shadowOf(Looper.getMainLooper()).idle();
	}
}
