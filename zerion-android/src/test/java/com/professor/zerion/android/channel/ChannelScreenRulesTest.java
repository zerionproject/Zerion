package com.professor.zerion.android.channel;

import android.app.Dialog;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.RadioButton;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.professor.zerion.R;
import com.professor.zerion.android.selection.SelectionBarTest;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(AndroidJUnit4.class)
@Config(sdk = 29)
public class ChannelScreenRulesTest {

	private final List<String> created = new ArrayList<>();

	private Dialog open() {
		SelectionBarTest.Probe activity = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		Dialog dialog = ChannelCreateDialog.show(activity,
				(name, description, open, approval) -> created.add(name + "|"
						+ description + "|" + open + "|" + approval));
		shadowOf(Looper.getMainLooper()).idle();
		return dialog;
	}

	@Test
	public void theCreateScreenBlocksScreenshots() {
		Dialog dialog = open();
		assertTrue(dialog.isShowing());
		assertNotNull(dialog.getWindow());
		assertTrue((dialog.getWindow().getAttributes().flags
				& WindowManager.LayoutParams.FLAG_SECURE) != 0);
	}

	@Test
	public void aChannelWithoutANameIsNotCreated() {
		Dialog dialog = open();
		dialog.findViewById(R.id.channelCreateButton).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue("the screen stays open", dialog.isShowing());
		assertEquals(0, created.size());
		TextInputLayout name = dialog.findViewById(
				R.id.channelCreateNameLayout);
		assertEquals(dialog.getContext().getString(
				R.string.channels_create_error_name),
				String.valueOf(name.getError()));
	}

	@Test
	public void aPrivateChannelWithApprovalIsHandedOverAsChosen() {
		Dialog dialog = open();
		((TextInputEditText) dialog.findViewById(
				R.id.channelCreateNameInput)).setText("  News ");
		((TextInputEditText) dialog.findViewById(
				R.id.channelCreateDescriptionInput)).setText("Daily");
		RadioButton closed = dialog.findViewById(
				R.id.channelCreateClosedRadio);
		CheckBox approval = dialog.findViewById(
				R.id.channelCreateRequireApprovalCheckbox);
		assertFalse(approval.isEnabled());
		closed.performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertTrue(approval.isEnabled());
		approval.performClick();
		dialog.findViewById(R.id.channelCreateButton).performClick();
		shadowOf(Looper.getMainLooper()).idle();
		assertFalse(dialog.isShowing());
		assertEquals(1, created.size());
		assertEquals("News|Daily|false|true", created.get(0));
	}

	@Test
	public void theQuotedPostNamesTheRoleOfItsAuthor() {
		assertEquals(R.string.channels_delegations_role_owner,
				CommentedPost.role(false, false));
		assertEquals(R.string.channels_post_signer_editor,
				CommentedPost.role(false, true));
		assertEquals(R.string.channels_member_role_subscriber,
				CommentedPost.role(true, false));
		assertEquals(R.string.channels_member_role_subscriber,
				CommentedPost.role(true, true));
	}

	@Test
	public void theCommentFooterSaysWhoSeesTheName() {
		SelectionBarTest.Probe activity = Robolectric.buildActivity(
				SelectionBarTest.Probe.class).setup().get();
		String named = CommentedPost.commentingAs(activity, " Ash ");
		assertTrue(named, named.startsWith("Commenting as Ash."));
		assertTrue(named, named.contains("Everyone reading this discussion"));
		String unnamed = CommentedPost.commentingAs(activity, "  ");
		assertFalse(unnamed, unnamed.contains("Commenting as"));
		assertTrue(unnamed, unnamed.contains(
				"Everyone reading this discussion"));
	}

	@Test
	public void avatarKeysMatchTheChannelListAndThePostCards() {
		byte[] id = new byte[] {(byte) 0xAB, 0x01};
		assertEquals("channel:" + org.zerionproject.core.util.StringUtils
				.toHexString(id), ChannelAvatars.key(id));
		assertEquals("ab01", ChannelAvatars.person(id));
	}
}
