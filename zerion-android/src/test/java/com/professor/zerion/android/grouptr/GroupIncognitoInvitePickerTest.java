package com.professor.zerion.android.grouptr;

import org.junit.Test;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.MemberRole;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.util.StringUtils;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class GroupIncognitoInvitePickerTest {

	private static byte[] key(int fill) {
		byte[] k = new byte[32];
		Arrays.fill(k, (byte) fill);
		return k;
	}

	@Test
	public void aContactLinkedOnlyToAnIncognitoMemberIsNotMarkedAsJoined() {
		byte[] dana = key(4);
		byte[] sam = key(5);
		List<GroupTrMember> members = Arrays.asList(
				new GroupTrMember(dana, "Amber Falcon 27", 0L, 0L,
						MemberRole.MEMBER),
				new GroupTrMember(sam, "Sam", 0L, 0L, MemberRole.MEMBER));
		Map<String, ContactId> bound = new HashMap<>();
		bound.put(StringUtils.toHexString(dana), new ContactId(1));
		bound.put(StringUtils.toHexString(sam), new ContactId(2));

		Set<ContactId> joined = GroupTrSenderLabel.joinedByName(bound,
				members);

		assertEquals(Collections.singleton(new ContactId(2)), joined);
		assertFalse(joined.contains(new ContactId(1)));
	}

	@Test
	public void anIncognitoCreatorIsNotLinkedToAContactEither() {
		byte[] owner = key(6);
		List<GroupTrMember> members = Collections.singletonList(
				new GroupTrMember(owner, "Quiet Otter 42", 0L, 0L,
						MemberRole.CREATOR));
		Map<String, ContactId> bound = new HashMap<>();
		bound.put(StringUtils.toHexString(owner), new ContactId(3));

		assertTrue(GroupTrSenderLabel.joinedByName(bound, members).isEmpty());
	}

	@Test
	public void membersKnownByNameStayMarkedAsJoined() {
		byte[] sam = key(5);
		List<GroupTrMember> members = Collections.singletonList(
				new GroupTrMember(sam, "Sam", 0L, 0L, MemberRole.MEMBER));
		Map<String, ContactId> bound = new HashMap<>();
		bound.put(StringUtils.toHexString(sam), new ContactId(2));

		assertEquals(Collections.singleton(new ContactId(2)),
				GroupTrSenderLabel.joinedByName(bound, members));
		assertTrue(GroupTrSenderLabel.joinedByName(null, members).isEmpty());
	}

	@Test
	public void theInvitePickerOnlyHidesMembersKnownByName() throws Exception {
		String body = between(source("GroupTrInviteMembersActivity.java"),
				"private void loadContacts()", "private void renderList(");
		assertTrue(body.contains("GroupTrSenderLabel.joinedByName("));
		assertFalse(body.contains("bound.values()"));
	}

	@Test
	public void theAddMemberSheetOnlyHidesMembersKnownByName()
			throws Exception {
		String src = source("GroupTrAdminActivity.java");
		assertTrue(src.contains("GroupTrSenderLabel.joinedByName("));
		assertFalse(src.contains("known.values()"));
	}

	@Test
	public void theGroupListNeverPutsAContactNameOnAnIncognitoMember()
			throws Exception {
		String body = between(source("GroupTrListFragment.java"),
				"private Map<String, String> memberNames(",
				"static String groupName(");
		assertTrue(body.contains("GroupTrSenderLabel.joinedIncognito("));
		assertTrue(body.contains("GroupTrSenderLabel.putContactName("));
		assertFalse(body.contains("names.put(e.getKey(), name);"));
	}

	@Test
	public void noOtherScreenReadsTheContactsBehindGroupMembers()
			throws Exception {
		File dir = new File("src/main/java/com/professor/zerion/android");
		List<String> allowed = Arrays.asList("GroupTrInviteMembersActivity.java",
				"GroupTrAdminActivity.java", "GroupTrListFragment.java",
				"GroupTrConversationActivity.java");
		assertTrue(dir.isDirectory());
		scan(dir, allowed);
	}

	private static void scan(File dir, List<String> allowed) throws Exception {
		File[] files = dir.listFiles();
		if (files == null) return;
		for (File f : files) {
			if (f.isDirectory()) {
				scan(f, allowed);
			} else if (f.getName().endsWith(".java")
					&& !allowed.contains(f.getName())) {
				String src = new String(Files.readAllBytes(f.toPath()),
						StandardCharsets.UTF_8);
				assertFalse(f.getName(), src.contains("getMemberContacts("));
			}
		}
	}

	private static String source(String name) throws Exception {
		return new String(Files.readAllBytes(new File(
				"src/main/java/com/professor/zerion/android/grouptr/"
						+ name).toPath()), StandardCharsets.UTF_8);
	}

	private static String between(String src, String from, String to) {
		int at = src.indexOf(from);
		assertTrue(from, at >= 0);
		int end = src.indexOf(to, at);
		assertTrue(to, end > at);
		return src.substring(at, end);
	}
}
