package org.zerionproject.app.grouptr;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.util.StringUtils.fromHexString;

public class GroupAdminRequestSignedInputTest {

	private static final String GROUP =
			"000102030405060708090a0b0c0d0e0f"
					+ "101112131415161718191a1b1c1d1e1f";
	private static final String ADMIN =
			"202122232425262728292a2b2c2d2e2f"
					+ "303132333435363738393a3b3c3d3e3f";
	private static final String TARGET =
			"404142434445464748494a4b4c4d4e4f"
					+ "505152535455565758595a5b5c5d5e5f";

	@Test
	public void theLabelActionsAndDomainByteAreFixed() {
		assertEquals("org.zerionproject/GROUP_ADMIN_REQUEST",
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST);
		assertEquals(1L, GroupTrMemberInvites.ADMIN_ACTION_REMOVE);
		assertEquals(2L, GroupTrMemberInvites.ADMIN_ACTION_TIMER);
		assertEquals((byte) 0x0F, GroupTrMemberInvites.ADMIN_REQUEST_DOMAIN);
	}

	@Test
	public void theRemovalRequestInputIsByteExact() throws Exception {
		byte[] input = GroupTrMemberInvites.removalRequestSignedInput(
				fromHexString(GROUP), fromHexString(ADMIN),
				fromHexString(TARGET), 0x01020304L, 0x0102030405060708L);

		assertEquals(110, input.length);
		assertArrayEquals(fromHexString(GROUP + ADMIN + "01" + TARGET
				+ "01020304" + "0102030405060708" + "0f"), input);
	}

	@Test
	public void theRemovalRequestInputCarriesTheFullEpochRange()
			throws Exception {
		assertArrayEquals(fromHexString(GROUP + ADMIN + "01" + TARGET
				+ "00000000" + "0000018bcfe74a40" + "0f"),
				GroupTrMemberInvites.removalRequestSignedInput(
						fromHexString(GROUP), fromHexString(ADMIN),
						fromHexString(TARGET), 0L, 1_700_000_123_456L));
		assertArrayEquals(fromHexString(GROUP + ADMIN + "01" + TARGET
				+ "ffffffff" + "0000018bcfe74a40" + "0f"),
				GroupTrMemberInvites.removalRequestSignedInput(
						fromHexString(GROUP), fromHexString(ADMIN),
						fromHexString(TARGET), 0xFFFFFFFFL,
						1_700_000_123_456L));
	}

	@Test
	public void theTimerRequestInputIsByteExact() throws Exception {
		byte[] input = GroupTrMemberInvites.timerRequestSignedInput(
				fromHexString(GROUP), fromHexString(ADMIN), 3_600_000L,
				1_700_000_000_000L, 1_700_000_123_456L);

		assertEquals(90, input.length);
		assertArrayEquals(fromHexString(GROUP + ADMIN + "02"
				+ "000000000036ee80" + "0000018bcfe56800"
				+ "0000018bcfe74a40" + "0f"), input);
	}

	@Test
	public void theTimerRequestInputForOffAndForTheLongestTimer()
			throws Exception {
		assertArrayEquals(fromHexString(GROUP + ADMIN + "02"
				+ "0000000000000000" + "0000000000000000"
				+ "0000018bcfe74a40" + "0f"),
				GroupTrMemberInvites.timerRequestSignedInput(
						fromHexString(GROUP), fromHexString(ADMIN), 0L, 0L,
						1_700_000_123_456L));
		assertArrayEquals(fromHexString(GROUP + ADMIN + "02"
				+ "0000000757b12c00" + "0000018bcfe56800"
				+ "0000018bcfe74a40" + "0f"),
				GroupTrMemberInvites.timerRequestSignedInput(
						fromHexString(GROUP), fromHexString(ADMIN),
						31_536_000_000L, 1_700_000_000_000L,
						1_700_000_123_456L));
	}

	@Test
	public void theTwoActionsNeverShareAnInput() throws Exception {
		byte[] removal = GroupTrMemberInvites.removalRequestSignedInput(
				fromHexString(GROUP), fromHexString(ADMIN),
				fromHexString(TARGET), 1L, 2L);
		byte[] timer = GroupTrMemberInvites.timerRequestSignedInput(
				fromHexString(GROUP), fromHexString(ADMIN), 60_000L, 1L, 2L);

		assertFalse(Arrays.equals(removal, timer));
		assertEquals(1, removal[64]);
		assertEquals(2, timer[64]);
		assertEquals(0x0F, removal[removal.length - 1]);
		assertEquals(0x0F, timer[timer.length - 1]);
	}

	@Test
	public void noOtherGroupRecordEndsItsInputWithTheSameByte()
			throws Exception {
		byte[] group = fromHexString(GROUP);
		byte[] member = fromHexString(ADMIN);
		byte[] grant = GroupTrMemberInvites.grantSignedInput(group, member,
				7L, 2L);
		byte[] settings = GroupTrManagerImpl.groupSettingsSignedInput(group,
				60_000L, 2L);

		assertTrue(grant[grant.length - 1] != 0x0F);
		assertTrue(settings[settings.length - 1] != 0x0F);
	}

	@Test
	public void theWindowAndLimitsAreTheDocumentedOnes() {
		assertEquals(7L * 24L * 60L * 60L * 1000L,
				GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS);
		assertEquals(6L * 24L * 60L * 60L * 1000L,
				GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS);
		assertEquals(50, GroupTrMemberInvites.MAX_ADMIN_LOG_ENTRIES);
		assertEquals(10, GroupTrMemberInvites.MAX_REMOVALS_PER_ADMIN_PER_DAY);
		assertEquals(6,
				GroupTrMemberInvites.MAX_TIMER_CHANGES_PER_ADMIN_PER_DAY);
		assertEquals(64, GroupTrMemberInvites.MAX_OPEN_REMOVAL_REQUESTS);
		long now = 1_700_000_000_000L;
		assertTrue(GroupTrMemberInvites.adminRequestTimely(now, now));
		assertTrue(GroupTrMemberInvites.adminRequestTimely(now,
				now - GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS));
		assertFalse(GroupTrMemberInvites.adminRequestTimely(now,
				now - GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS - 1L));
		assertFalse(GroupTrMemberInvites.adminRequestTimely(now,
				now - GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS));
		assertTrue(GroupTrMemberInvites.adminRequestOpen(now,
				now - GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS));
		assertFalse(GroupTrMemberInvites.adminRequestOpen(now,
				now - GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS - 1L));
		assertTrue(GroupTrMemberInvites.adminRequestTimely(now,
				now + 24L * 60L * 60L * 1000L));
		assertFalse(GroupTrMemberInvites.adminRequestTimely(now,
				now + 24L * 60L * 60L * 1000L + 1L));
		assertFalse(GroupTrMemberInvites.adminRequestTimely(now, -1L));
	}
}
