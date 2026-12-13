package org.zerionproject.app.grouptr;

import org.zerionproject.app.api.grouptr.AdminRequestAvailability;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrPermissions;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.settings.Settings;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.grouptr.GroupAdminRemoveRequestTest.assertReason;
import static org.zerionproject.app.grouptr.GroupAdminRemoveRequestTest.sentOfType;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class GroupAdminTimerRequestTest {

	private static final long HOUR = 3_600_000L;
	private static final long DAY = 24L * HOUR;

	private final InviteTestNet net = new InviteTestNet();
	private final InviteTestNet.Node owner = net.node("Carol", 1);
	private final InviteTestNet.Node admin = net.node("Mia", 2);
	private final InviteTestNet.Node other = net.node("Olga", 3);
	private byte[] groupId;

	@Before
	public void setUp() throws Exception {
		net.deliverSettings = true;
		net.connect(owner, admin);
		net.connect(owner, other);
		net.connect(admin, other);
		groupId = owner.manager.createLegacyGroup("Club", null).getGroupId();
		join(admin);
		join(other);
	}

	@Test
	public void anAdminAsksAndTheOwnersPhoneSetsTheTimer() throws Exception {
		makeAdmin(admin);
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getTimerRequestAvailability(groupId));
		assertNull(admin.manager.getPendingTimerRequest(groupId));

		admin.manager.requestGroupTimer(groupId, HOUR);

		assertEquals(Long.valueOf(HOUR),
				admin.manager.getPendingTimerRequest(groupId));
		assertEquals("the admin's own timer does not change before the owner"
				+ " signs", 0L, timer(admin));
		List<InviteTestNet.Packet> requests =
				sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(1, requests.size());
		assertEquals(owner, requests.get(0).to);
		BdfList body = requests.get(0).body;
		assertEquals(7, body.size());
		assertArrayEquals(groupId, body.getRaw(1));
		assertEquals(2L, body.getLong(2).longValue());
		assertEquals(HOUR, body.getLong(3).longValue());
		assertEquals(0L, body.getLong(4).longValue());
		assertEquals(net.now, body.getLong(5).longValue());
		assertArrayEquals(InviteTestNet.sign(admin,
				"org.zerionproject/GROUP_ADMIN_REQUEST",
				GroupTrMemberInvites.timerRequestSignedInput(groupId,
						admin.pub, HOUR, 0L, net.now)), body.getRaw(6));
		net.pump();

		assertEquals(HOUR, timer(owner));
		assertEquals(HOUR, timer(admin));
		assertEquals(HOUR, timer(other));
		List<InviteTestNet.Packet> settings =
				sentOfType(owner, MessageTypes.GROUP_SETTINGS);
		assertFalse(settings.isEmpty());
		settings.addAll(sentOfType(admin, MessageTypes.GROUP_SETTINGS));
		settings.addAll(sentOfType(other, MessageTypes.GROUP_SETTINGS));
		for (InviteTestNet.Packet p : settings) {
			assertEquals(HOUR, p.body.getLong(2).longValue());
			assertArrayEquals(InviteTestNet.sign(owner,
					"org.zerionproject/GROUP_SETTINGS",
					GroupTrManagerImpl.groupSettingsSignedInput(groupId, HOUR,
							p.body.getLong(3))), p.body.getRaw(4));
		}
		assertNull(admin.manager.getPendingTimerRequest(groupId));
		assertTrue(sentOfType(owner, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
	}

	@Test
	public void anAdminTurnsTheTimerOff() throws Exception {
		makeAdmin(admin);
		owner.manager.setGroupAutoDeleteTimer(groupId, DAY);
		net.pump();
		assertEquals(DAY, timer(admin));

		admin.manager.requestGroupTimer(groupId, 0L);
		assertEquals(Long.valueOf(0L),
				admin.manager.getPendingTimerRequest(groupId));
		net.pump();

		assertEquals(0L, timer(owner));
		assertEquals(0L, timer(other));
		assertNull(admin.manager.getPendingTimerRequest(groupId));
	}

	@Test
	public void theChangeIsDatedByTheOwnersClock() throws Exception {
		makeAdmin(admin);
		admin.clockOverride = net.now + 23L * HOUR;

		admin.manager.requestGroupTimer(groupId, HOUR);
		long asked = sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.get(0).body.getLong(5);
		assertEquals(net.now + 23L * HOUR, asked);
		net.pump();

		assertEquals(HOUR, timer(owner));
		for (InviteTestNet.Packet p
				: sentOfType(owner, MessageTypes.GROUP_SETTINGS)) {
			assertEquals(net.now, p.body.getLong(3).longValue());
		}
		assertEquals(net.now, heldSettingsTimestamp(owner));
	}

	@Test
	public void aSecondRequestWhileOneIsOpenIsRefused() throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, HOUR);

		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_PENDING,
				() -> admin.manager.requestGroupTimer(groupId, DAY));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_PENDING,
				() -> admin.manager.requestGroupTimer(groupId, HOUR));

		assertEquals(1, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
		assertEquals(Long.valueOf(HOUR),
				admin.manager.getPendingTimerRequest(groupId));
	}

	@Test
	public void askingForTheTimerThatIsSetSendsNothing() throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, 0L);
		assertTrue(sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
		assertNull(admin.manager.getPendingTimerRequest(groupId));

		int sent = sentOfType(owner, MessageTypes.GROUP_SETTINGS).size();
		owner.receive(request(admin, admin, 0L, 0L, net.now));
		net.pump();
		assertEquals(sent, sentOfType(owner, MessageTypes.GROUP_SETTINGS)
				.size());
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void aRequestBuiltOnOlderSettingsIsDropped() throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		InviteTestNet.Packet request = net.heldPackets().get(0);

		net.now += 1000L;
		owner.manager.setGroupAutoDeleteTimer(groupId, DAY);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(DAY, timer(admin));
		assertNull("the owner's newer choice clears the note",
				admin.manager.getPendingTimerRequest(groupId));
		owner.receive(request);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		assertEquals(DAY, timer(owner));
		assertEquals(DAY, timer(other));

		admin.manager.requestGroupTimer(groupId, HOUR);
		BdfList body = sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.get(1).body;
		assertEquals(heldSettingsTimestamp(owner),
				body.getLong(4).longValue());
		net.release();
		assertEquals(HOUR, timer(owner));
	}

	@Test
	public void aRequestThatNamesAFutureOrWrongBaseIsDropped()
			throws Exception {
		makeAdmin(admin);
		owner.manager.setGroupAutoDeleteTimer(groupId, DAY);
		net.pump();
		long base = heldSettingsTimestamp(owner);

		owner.receive(request(admin, admin, HOUR, base + 1L, net.now));
		owner.receive(request(admin, admin, HOUR, base - 1L, net.now));
		owner.receive(request(admin, admin, HOUR, 0L, net.now));
		net.pump();
		assertEquals(DAY, timer(owner));

		owner.receive(request(admin, admin, HOUR, base, net.now));
		net.pump();
		assertEquals(HOUR, timer(owner));
	}

	@Test
	public void anEarlierGrantThatOnlyAddsCannotAsk() throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS);

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getTimerRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestGroupTimer(groupId, HOUR));
		owner.receive(request(admin, admin, HOUR, 0L, net.now));
		net.pump();

		assertEquals(0L, timer(owner));
	}

	@Test
	public void aGrantWithOnlyTheRemovalRightCannotSetTheTimer()
			throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS
				| GroupTrPermissions.GRANT_MAY_REMOVE_MEMBERS);

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getTimerRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getRemovalRequestAvailability(groupId));
		owner.receive(request(admin, admin, HOUR, 0L, net.now));
		net.pump();

		assertEquals(0L, timer(owner));
	}

	@Test
	public void aMemberWithoutAGrantCannotAsk() throws Exception {
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> other.manager.requestGroupTimer(groupId, HOUR));
		owner.receive(request(other, other, HOUR, 0L, net.now));
		net.pump();

		assertEquals(0L, timer(owner));
		assertReason(GroupTrAuthException.Reason.NOT_CREATOR,
				() -> other.manager.setGroupAutoDeleteTimer(groupId, HOUR));
	}

	@Test
	public void anAdminCannotSetTheTimerDirectly() throws Exception {
		makeAdmin(admin);

		assertReason(GroupTrAuthException.Reason.NOT_CREATOR,
				() -> admin.manager.setGroupAutoDeleteTimer(groupId, HOUR));
		long ts = net.now;
		byte[] sig = InviteTestNet.sign(admin,
				"org.zerionproject/GROUP_SETTINGS",
				GroupTrManagerImpl.groupSettingsSignedInput(groupId, HOUR,
						ts));
		BdfList forged = BdfList.of((long) MessageTypes.GROUP_SETTINGS,
				groupId, HOUR, ts, sig);
		owner.receive(net.packet(admin, owner, forged));
		other.receive(net.packet(admin, other, forged));
		net.pump();

		assertEquals(0L, timer(owner));
		assertEquals(0L, timer(other));
	}

	@Test
	public void aTimerOutsideTheAllowedRangeIsRefused() throws Exception {
		makeAdmin(admin);

		assertReason(GroupTrAuthException.Reason.INVALID_TIMER,
				() -> admin.manager.requestGroupTimer(groupId, 59_999L));
		assertReason(GroupTrAuthException.Reason.INVALID_TIMER,
				() -> admin.manager.requestGroupTimer(groupId, -1L));
		assertReason(GroupTrAuthException.Reason.INVALID_TIMER,
				() -> admin.manager.requestGroupTimer(groupId,
						31_536_000_001L));
		assertTrue(sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
		owner.receive(request(admin, admin, 59_999L, 0L, net.now));
		owner.receive(request(admin, admin, 31_536_000_001L, 0L, net.now));
		net.pump();

		assertEquals(0L, timer(owner));
		assertNull("a refused request spends no part of the daily count",
				owner.namespace(GroupTrMemberInvites.nsOf(groupId))
						.get(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void aRequestNotSignedByItsSenderIsDropped() throws Exception {
		makeAdmin(admin);

		owner.receive(request(admin, other, HOUR, 0L, net.now));
		owner.receive(request(admin, owner, HOUR, 0L, net.now));
		InviteTestNet.Packet broken =
				request(admin, admin, HOUR, 0L, net.now);
		byte[] sig = broken.body.getRaw(6);
		sig[sig.length - 1] ^= 1;
		owner.receive(broken);
		byte[] adminSigned = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.timerRequestSignedInput(groupId,
						admin.pub, HOUR, 0L, net.now));
		owner.receive(net.packet(other, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 2L, HOUR,
				0L, net.now, adminSigned)));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 2L, DAY, 0L,
				net.now, adminSigned)));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 2L, HOUR,
				0L, net.now - 1L, adminSigned)));
		net.pump();

		assertEquals(0L, timer(owner));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void aStaleOrFutureDatedRequestIsDropped() throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_ADMIN);

		owner.receive(request(admin, admin, HOUR, 0L, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS));
		owner.receive(request(admin, admin, HOUR, 0L, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS - 1L));
		owner.receive(request(admin, admin, HOUR, 0L, net.now
				+ GroupTrManagerImpl.INVITE_OFFER_FUTURE_SKEW_MS + 1L));
		net.pump();
		assertEquals(0L, timer(owner));

		owner.receive(request(admin, admin, HOUR, 0L, net.now
				+ GroupTrManagerImpl.INVITE_OFFER_FUTURE_SKEW_MS));
		net.pump();
		assertEquals(HOUR, timer(owner));

		owner.receive(request(admin, admin, 2L * HOUR,
				heldSettingsTimestamp(owner), net.now
						- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS));
		net.pump();
		assertEquals(2L * HOUR, timer(owner));
	}

	@Test
	public void aRequestCannotBeUsedTwice() throws Exception {
		makeAdmin(admin);
		InviteTestNet.Packet first = request(admin, admin, HOUR, 0L, net.now);
		owner.receive(first);
		net.pump();
		assertEquals(HOUR, timer(owner));
		net.now += 1000L;
		owner.manager.setGroupAutoDeleteTimer(groupId, 0L);
		net.pump();

		owner.receive(first);
		net.pump();

		assertEquals(0L, timer(owner));
	}

	@Test
	public void theOwnersPhoneChecksTheRightWhenTheRequestArrives()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		InviteTestNet.Packet request = net.heldPackets().get(0);

		owner.manager.setInviterGrant(groupId, admin.pub, false);
		owner.receive(request);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		assertEquals(0L, timer(owner));
		assertNull("the note is dropped with the right",
				admin.manager.getPendingTimerRequest(groupId));
	}

	@Test
	public void theOwnerActsOnAtMostSixTimerChangesPerAdminPerDay()
			throws Exception {
		makeAdmin(admin);
		makeAdmin(other);
		long start = net.now;
		for (int i = 1; i <= 6; i++) {
			net.now += 1000L;
			owner.receive(request(admin, admin, i * HOUR,
					heldSettingsTimestamp(owner), net.now));
			net.pump();
			assertEquals(i * HOUR, timer(owner));
		}

		net.now += 1000L;
		owner.receive(request(admin, admin, 7L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals(6L * HOUR, timer(owner));

		owner.receive(request(other, other, 8L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals("each admin has its own count", 8L * HOUR,
				timer(owner));

		owner.manager.setInviterGrant(groupId, other.pub, false);
		net.pump();
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertFalse("removals are counted on their own",
				owner.manager.isMember(groupId, other.pub));

		net.now = start + 1000L + GroupTrMemberInvites.DAY_MS - 1L;
		owner.receive(request(admin, admin, 9L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals(8L * HOUR, timer(owner));

		net.now += 1L;
		owner.receive(request(admin, admin, 9L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals(9L * HOUR, timer(owner));
	}

	@Test
	public void anUnansweredNoteExpiresAfterSevenDays() throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		net.now += GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS;
		assertEquals(Long.valueOf(HOUR),
				admin.manager.getPendingTimerRequest(groupId));
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));
		net.now += 1L;

		assertNull(admin.manager.getPendingTimerRequest(groupId));
		assertEquals(1, admin.manager.clearExpiredAdminRequests(groupId));
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));
		assertNull(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_REQ_TIMER));
	}

	@Test
	public void anExpiredNoteDoesNotBlockANewRequest() throws Exception {
		makeAdmin(admin);
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		net.now += GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS + 1L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		admin.manager.requestGroupTimer(groupId, DAY);

		assertEquals(Long.valueOf(DAY),
				admin.manager.getPendingTimerRequest(groupId));
		assertEquals(2, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
	}

	@Test
	public void onlyTheOwnersPhoneActsOnARequest() throws Exception {
		makeAdmin(admin);

		other.receive(request(admin, admin, HOUR, 0L, net.now));
		net.pump();

		assertEquals(0L, timer(other));
		assertEquals(0L, timer(owner));
		assertTrue(sentOfType(other, MessageTypes.GROUP_SETTINGS).isEmpty());
	}

	@Test
	public void itWorksInAGroupWithItsOwnMemberKeys() throws Exception {
		byte[] keyed = owner.manager.createGroup("Keyed").getGroupId();
		for (InviteTestNet.Node n : Arrays.asList(admin, other)) {
			owner.manager.inviteContactToGroup(keyed, owner.contactIdOf(n),
					n.pub, n.name);
			net.pump();
			n.manager.acceptInvite(keyed);
			net.pump();
		}
		byte[] adminKey = admin.manager.getLocalMemberKey(keyed);
		owner.manager.setInviterGrant(keyed, adminKey, true);
		net.pump();
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getTimerRequestAvailability(keyed));

		admin.manager.requestGroupTimer(keyed, HOUR);
		net.pump();

		assertEquals(HOUR, owner.manager.getGroup(keyed)
				.getDefaultAutoDeleteTimerMs());
		assertEquals(HOUR, other.manager.getGroup(keyed)
				.getDefaultAutoDeleteTimerMs());
		assertEquals(HOUR, admin.manager.getGroup(keyed)
				.getDefaultAutoDeleteTimerMs());
		assertNull(admin.manager.getPendingTimerRequest(keyed));
	}

	@Test
	public void theDailyCountSlidesWithTheOwnersClock() throws Exception {
		makeAdmin(admin);
		long start = net.now;
		owner.receive(request(admin, admin, HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals(HOUR, timer(owner));
		net.now = start + GroupTrMemberInvites.DAY_MS - 60_000L;
		for (int i = 2; i <= 6; i++) {
			net.now += 1L;
			owner.receive(request(admin, admin, i * HOUR,
					heldSettingsTimestamp(owner), net.now));
			net.pump();
			assertEquals(i * HOUR, timer(owner));
		}

		net.now = start + GroupTrMemberInvites.DAY_MS;
		owner.receive(request(admin, admin, 7L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals("the request of a day ago no longer counts", 7L * HOUR,
				timer(owner));
		net.now += 1L;
		owner.receive(request(admin, admin, 8L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals("six fall within the last 24 hours", 7L * HOUR,
				timer(owner));
	}

	@Test
	public void theAdminsPhoneStopsAtSixTimerRequestsInADay()
			throws Exception {
		makeAdmin(admin);
		long start = net.now;
		for (int i = 1; i <= 6; i++) {
			net.now += 1000L;
			admin.manager.requestGroupTimer(groupId, i * HOUR);
			net.pump();
			assertEquals(i * HOUR, timer(owner));
			assertEquals(i * HOUR, timer(admin));
		}

		net.now += 1000L;
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestGroupTimer(groupId, 7L * HOUR));
		assertNull("no note is left for a request that was not sent",
				admin.manager.getPendingTimerRequest(groupId));
		assertEquals(6, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());

		net.now = start + 1000L + GroupTrMemberInvites.DAY_MS - 1L;
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestGroupTimer(groupId, 7L * HOUR));
		net.now += 1L;
		admin.manager.requestGroupTimer(groupId, 7L * HOUR);
		net.pump();
		assertEquals(7L * HOUR, timer(owner));
	}

	@Test
	public void switchingAnAdminOffAndOnDoesNotBringBackAnOldRequest()
			throws Exception {
		makeAdmin(admin);
		net.now += 1000L;
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, false);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertNull(admin.manager.getPendingTimerRequest(groupId));

		net.release();
		assertEquals(0L, timer(owner));

		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump();
		assertEquals(HOUR, timer(owner));
	}

	@Test
	public void switchingAnAdminOffAndOnGivesNoNewDailyCount()
			throws Exception {
		makeAdmin(admin);
		long start = net.now;
		for (int i = 1; i <= 6; i++) {
			net.now += 1000L;
			admin.manager.requestGroupTimer(groupId, i * HOUR);
			net.pump();
			assertEquals(i * HOUR, timer(owner));
		}

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, false);
		net.pump();
		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump();
		assertEquals(GroupTrPermissions.GRANT_ADMIN,
				admin.manager.getInviterGrantFlags(groupId, admin.pub));

		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestGroupTimer(groupId, 7L * HOUR));
		assertNull(admin.manager.getPendingTimerRequest(groupId));
		assertEquals(6, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
		owner.receive(request(admin, admin, 7L * HOUR,
				heldSettingsTimestamp(owner), net.now));
		net.pump();
		assertEquals("the owner's count also went on through off and on",
				6L * HOUR, timer(owner));

		net.now = start + 1000L + GroupTrMemberInvites.DAY_MS;
		admin.manager.requestGroupTimer(groupId, 7L * HOUR);
		net.pump();
		assertEquals(7L * HOUR, timer(owner));
	}

	private long timer(InviteTestNet.Node n) throws Exception {
		return Math.max(0L, n.manager.getGroup(groupId)
				.getDefaultAutoDeleteTimerMs());
	}

	private long heldSettingsTimestamp(InviteTestNet.Node n) {
		return n.namespace(GroupTrConstants.SETTINGS_NS_PREFIX
				+ toHexString(groupId)).getLong(
				GroupTrConstants.S_SETTINGS_TIMESTAMP, 0L);
	}

	private void makeAdmin(InviteTestNet.Node n) throws Exception {
		assertEquals(0, owner.manager.setInviterGrant(groupId, n.pub, true));
		net.pump();
		assertEquals(GroupTrPermissions.GRANT_ADMIN,
				n.manager.getInviterGrantFlags(groupId, n.pub));
	}

	private void giveGrant(InviteTestNet.Node n, long flags)
			throws Exception {
		long ts = net.now;
		byte[] sig = InviteTestNet.sign(owner,
				GroupTrMemberInvites.LABEL_INVITER_GRANT,
				GroupTrMemberInvites.grantSignedInput(groupId, n.pub, flags,
						ts));
		Settings stored = new Settings();
		stored.put(GroupTrMemberInvites.K_GRANT_PREFIX + toHexString(n.pub),
				toHexString(InviteTestNet.encode(BdfList.of(flags, ts,
						sig))));
		owner.settings.computeIfAbsent(GroupTrMemberInvites.nsOf(groupId),
				k -> new Settings()).putAll(stored);
		n.receive(net.packet(owner, n, BdfList.of(
				(long) MessageTypes.GROUP_INVITER_GRANT, groupId, n.pub,
				flags, ts, sig)));
		net.pump();
		assertEquals(flags, n.manager.getInviterGrantFlags(groupId, n.pub));
	}

	private InviteTestNet.Packet request(InviteTestNet.Node sender,
			InviteTestNet.Node signer, long timerMs, long base, long ts) {
		byte[] sig = InviteTestNet.sign(signer,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.timerRequestSignedInput(groupId,
						sender.pub, timerMs, base, ts));
		return net.packet(sender, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 2L, timerMs,
				base, ts, sig));
	}

	private void join(InviteTestNet.Node n) throws Exception {
		owner.manager.inviteContactToGroup(groupId, owner.contactIdOf(n),
				n.pub, n.name);
		net.pump();
		n.manager.acceptInvite(groupId);
		net.pump();
		assertTrue(owner.manager.isMember(groupId, n.pub));
	}
}
