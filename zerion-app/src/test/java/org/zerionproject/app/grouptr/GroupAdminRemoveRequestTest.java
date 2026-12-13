package org.zerionproject.app.grouptr;

import org.zerionproject.app.api.grouptr.AdminRequestAvailability;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrPermissions;
import org.zerionproject.app.api.messaging.MessagingManager;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.settings.Settings;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class GroupAdminRemoveRequestTest {

	private final InviteTestNet net = new InviteTestNet();
	private final InviteTestNet.Node owner = net.node("Carol", 1);
	private final InviteTestNet.Node admin = net.node("Mia", 2);
	private final InviteTestNet.Node other = net.node("Olga", 3);
	private final InviteTestNet.Node second = net.node("Ana", 4);
	private byte[] groupId;

	@Before
	public void setUp() throws Exception {
		net.connect(owner, admin);
		net.connect(owner, other);
		net.connect(owner, second);
		net.connect(admin, other);
		net.connect(admin, second);
		net.connect(other, second);
		groupId = owner.manager.createLegacyGroup("Club", null).getGroupId();
		join(admin);
		join(other);
		join(second);
	}

	@Test
	public void theAppAnnouncesTheVersionThatCarriesAdminRequests() {
		assertEquals(18, MessagingManager.GROUP_ADMIN_REQUESTS_MIN_VERSION);
		assertTrue(MessagingManager.MINOR_VERSION
				>= MessagingManager.GROUP_ADMIN_REQUESTS_MIN_VERSION);
		assertTrue(MessagingManager.GROUP_ADMIN_REQUESTS_MIN_VERSION
				> MessagingManager.GROUP_INVITER_GRANTS_MIN_VERSION);
		assertEquals(62, MessageTypes.GROUP_ADMIN_REQUEST);
	}

	@Test
	public void anAdminAsksAndTheOwnersPhoneRemovesTheMember()
			throws Exception {
		makeAdmin(admin);
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getRemovalRequestAvailability(groupId));
		long epoch = owner.manager.getEpoch(groupId);

		admin.manager.requestMemberRemoval(groupId, other.pub);

		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.contains(toHexString(other.pub)));
		assertTrue("the admin's own list does not change before the owner"
				+ " signs", admin.manager.isMember(groupId, other.pub));
		List<InviteTestNet.Packet> requests =
				sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(1, requests.size());
		assertEquals(owner, requests.get(0).to);
		BdfList body = requests.get(0).body;
		assertEquals(7, body.size());
		assertArrayEquals(groupId, body.getRaw(1));
		assertEquals(1L, body.getLong(2).longValue());
		assertArrayEquals(other.pub, body.getRaw(3));
		assertEquals(epoch, body.getLong(4).longValue());
		assertEquals(net.now, body.getLong(5).longValue());
		assertArrayEquals(InviteTestNet.sign(admin,
				"org.zerionproject/GROUP_ADMIN_REQUEST",
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						admin.pub, other.pub, epoch, net.now)),
				body.getRaw(6));
		net.pump();

		assertFalse(owner.manager.isMember(groupId, other.pub));
		assertFalse(admin.manager.isMember(groupId, other.pub));
		assertFalse(second.manager.isMember(groupId, other.pub));
		assertNull(other.manager.getGroup(groupId));
		assertEquals(epoch + 1, owner.manager.getEpoch(groupId));
		assertEquals(epoch + 1, admin.manager.getEpoch(groupId));
		assertTrue("the admin signs no membership record", sentOfType(admin,
				MessageTypes.GROUP_MEMBER_REMOVED).isEmpty());
		assertTrue(sentOfType(admin, MessageTypes.GROUP_EPOCH_COMMIT)
				.isEmpty());
		List<InviteTestNet.Packet> removed =
				sentOfType(owner, MessageTypes.GROUP_MEMBER_REMOVED);
		assertFalse(removed.isEmpty());
		for (InviteTestNet.Packet p : removed) {
			long ts = p.body.getLong(5);
			assertArrayEquals(InviteTestNet.sign(owner,
					"org.zerionproject/GROUP_MEMBERSHIP",
					InviteTestNet.removedSignedInput(groupId, other.pub,
							(int) epoch, (int) epoch + 1, ts)),
					p.body.getRaw(6));
		}
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));
	}

	@Test
	public void theOwnerSendsNoAnswerRecord() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		assertTrue(sentOfType(owner, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
		for (InviteTestNet.Packet p : owner.sent()) {
			assertTrue(p.type() != MessageTypes.GROUP_ADMIN_REQUEST + 1);
		}
	}

	@Test
	public void askingTwiceSendsOneRequest() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		admin.manager.requestMemberRemoval(groupId, other.pub);

		assertEquals(1, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());
	}

	@Test
	public void aMemberWithoutAGrantCannotAsk() throws Exception {
		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				other.manager.getRemovalRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> other.manager.requestMemberRemoval(groupId, second.pub));
		assertTrue(sentOfType(other, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());

		owner.receive(removal(other, other, second.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, second.pub));
		assertTrue(sentOfType(owner, MessageTypes.GROUP_MEMBER_REMOVED)
				.isEmpty());
	}

	@Test
	public void anEarlierGrantThatOnlyAddsCannotAsk() throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS);
		assertTrue(admin.manager.hasInviterGrant(groupId, admin.pub));
		assertEquals(1L, admin.manager.getInviterGrantFlags(groupId,
				admin.pub));
		assertEquals(1L, owner.manager.getInviterGrantFlags(groupId,
				admin.pub));

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getRemovalRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestMemberRemoval(groupId, other.pub));
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue(sentOfType(owner, MessageTypes.GROUP_MEMBER_REMOVED)
				.isEmpty());
	}

	@Test
	public void aGrantWithOnlyTheTimerRightCannotRemove() throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS
				| GroupTrPermissions.GRANT_MAY_SET_TIMER);

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getRemovalRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getTimerRequestAvailability(groupId));
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void theGroupWideSwitchNeverGivesTheRight() throws Exception {
		owner.manager.setMembersMayInvite(groupId, true);
		net.pump();

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				other.manager.getRemovalRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				other.manager.getTimerRequestAvailability(groupId));
		owner.receive(removal(other, other, second.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, second.pub));
	}

	@Test
	public void anAdminCannotRemoveTheOwnerItselfOrAnotherAdmin()
			throws Exception {
		makeAdmin(admin);
		makeAdmin(second);

		assertReason(GroupTrAuthException.Reason.CANNOT_REMOVE_CREATOR,
				() -> admin.manager.requestMemberRemoval(groupId, owner.pub));
		assertReason(GroupTrAuthException.Reason.CONTACT_NOT_FOUND,
				() -> admin.manager.requestMemberRemoval(groupId, admin.pub));
		assertTrue(sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());

		owner.receive(removal(admin, admin, owner.pub, epoch(), net.now));
		owner.receive(removal(admin, admin, admin.pub, epoch(), net.now));
		owner.receive(removal(admin, admin, second.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, admin.pub));
		assertTrue(owner.manager.isMember(groupId, second.pub));
		assertFalse(owner.manager.getGroup(groupId).isDissolved());
		assertTrue(sentOfType(owner, MessageTypes.GROUP_MEMBER_REMOVED)
				.isEmpty());
	}

	@Test
	public void anAdminWithAnEarlierAddOnlyGrantIsAlsoProtected()
			throws Exception {
		makeAdmin(admin);
		giveGrant(second, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS);

		owner.receive(removal(admin, admin, second.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, second.pub));
	}

	@Test
	public void aMemberWhoseAdminRightWasTakenAwayCanBeRemoved()
			throws Exception {
		makeAdmin(admin);
		makeAdmin(second);
		owner.manager.setInviterGrant(groupId, second.pub, false);
		net.pump();

		admin.manager.requestMemberRemoval(groupId, second.pub);
		net.pump();

		assertFalse(owner.manager.isMember(groupId, second.pub));
	}

	@Test
	public void aTargetThatIsNotListedIsRefused() throws Exception {
		makeAdmin(admin);
		InviteTestNet.Node stranger = net.node("Xavi", 9);

		assertReason(GroupTrAuthException.Reason.CONTACT_NOT_FOUND,
				() -> admin.manager.requestMemberRemoval(groupId,
						stranger.pub));
		long before = owner.manager.getEpoch(groupId);
		owner.receive(removal(admin, admin, stranger.pub, epoch(), net.now));
		net.pump();

		assertEquals(before, owner.manager.getEpoch(groupId));
		assertTrue(sentOfType(owner, MessageTypes.GROUP_MEMBER_REMOVED)
				.isEmpty());
	}

	@Test
	public void aRequestNotSignedByItsSenderIsDropped() throws Exception {
		makeAdmin(admin);
		long epoch = epoch();

		owner.receive(removal(admin, other, other.pub, epoch, net.now));
		owner.receive(removal(admin, other, second.pub, epoch, net.now));
		owner.receive(removal(admin, owner, second.pub, epoch, net.now));
		InviteTestNet.Packet broken =
				removal(admin, admin, second.pub, epoch, net.now);
		byte[] sig = broken.body.getRaw(6);
		sig[sig.length - 1] ^= 1;
		owner.receive(broken);
		net.pump();
		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue(owner.manager.isMember(groupId, second.pub));

		byte[] adminSigned = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						admin.pub, second.pub, epoch, net.now));
		owner.receive(net.packet(other, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				second.pub, epoch, net.now, adminSigned)));
		net.pump();
		assertTrue("a request passed on by another member counts for nothing",
				owner.manager.isMember(groupId, second.pub));
	}

	@Test
	public void theSignatureCoversEveryField() throws Exception {
		makeAdmin(admin);
		long epoch = epoch();
		long ts = net.now;
		byte[] sig = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						admin.pub, other.pub, epoch, ts));

		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				second.pub, epoch, ts, sig)));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				other.pub, epoch - 1, ts, sig)));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				other.pub, epoch, ts - 1, sig)));
		byte[] timerSigned = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.timerRequestSignedInput(groupId,
						admin.pub, 3_600_000L, 0L, ts));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				other.pub, epoch, ts, timerSigned)));
		byte[] wrongLabel = InviteTestNet.sign(admin,
				"org.zerionproject/GROUP_MEMBERSHIP",
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						admin.pub, other.pub, epoch, ts));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				other.pub, epoch, ts, wrongLabel)));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue(owner.manager.isMember(groupId, second.pub));
	}

	@Test
	public void aRequestForAnotherGroupIsNotAccepted() throws Exception {
		makeAdmin(admin);
		byte[] otherGroup = owner.manager.createLegacyGroup("Second", null)
				.getGroupId();
		owner.manager.inviteContactToGroup(otherGroup,
				owner.contactIdOf(admin), admin.pub, admin.name);
		net.pump();
		admin.manager.acceptInvite(otherGroup);
		net.pump();
		owner.manager.inviteContactToGroup(otherGroup,
				owner.contactIdOf(other), other.pub, other.name);
		net.pump();
		other.manager.acceptInvite(otherGroup);
		net.pump();
		long ts = net.now;
		long epoch = owner.manager.getEpoch(otherGroup);
		byte[] sig = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						admin.pub, other.pub, epoch, ts));

		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, otherGroup, 1L,
				other.pub, epoch, ts, sig)));
		byte[] ownSig = InviteTestNet.sign(admin,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.removalRequestSignedInput(otherGroup,
						admin.pub, other.pub, epoch, ts));
		owner.receive(net.packet(admin, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, otherGroup, 1L,
				other.pub, epoch, ts, ownSig)));
		net.pump();

		assertTrue("a grant in one group gives nothing in another",
				owner.manager.isMember(otherGroup, other.pub));
	}

	@Test
	public void aStaleOrFutureDatedRequestIsDropped() throws Exception {
		giveGrant(admin, GroupTrPermissions.GRANT_ADMIN);
		long epoch = epoch();

		owner.receive(removal(admin, admin, other.pub, epoch, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS));
		owner.receive(removal(admin, admin, other.pub, epoch, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS - 1L));
		owner.receive(removal(admin, admin, other.pub, epoch, net.now
				+ GroupTrManagerImpl.INVITE_OFFER_FUTURE_SKEW_MS + 1L));
		owner.receive(removal(admin, admin, other.pub, epoch, -1L));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, other.pub));

		owner.receive(removal(admin, admin, other.pub, epoch, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void aRequestForAnEpochTheOwnerHasNotReachedIsDropped()
			throws Exception {
		makeAdmin(admin);

		owner.receive(removal(admin, admin, other.pub, epoch() + 1L,
				net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void anOldRequestDoesNotRemoveAMemberWhoWasAddedAgain()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		InviteTestNet.Packet request =
				sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST).get(0);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
		net.now += 60_000L;
		join(other);
		long epoch = owner.manager.getEpoch(groupId);

		owner.receive(request);
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertEquals(epoch, owner.manager.getEpoch(groupId));
		GroupTrMember again = null;
		for (GroupTrMember m : owner.manager.getGroup(groupId).getMembers()) {
			if (Arrays.equals(m.getPubKey(), other.pub)) again = m;
		}
		assertTrue(again != null && again.getJoinedAtEpoch()
				> request.body.getLong(4));
	}

	@Test
	public void theOwnersPhoneChecksTheRightWhenTheRequestArrives()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		InviteTestNet.Packet request = net.heldPackets().get(0);

		owner.manager.setInviterGrant(groupId, admin.pub, false);
		owner.receive(request);
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue("the note is dropped with the right",
				admin.manager.getPendingRemovalRequests(groupId).isEmpty());
		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getRemovalRequestAvailability(groupId));
	}

	@Test
	public void aRemovedAdminCannotAsk() throws Exception {
		makeAdmin(admin);
		InviteTestNet.Packet request =
				removal(admin, admin, other.pub, epoch(), net.now);
		owner.manager.removeMember(groupId, admin.pub);
		net.pump();

		owner.receive(request);
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void onlyTheOwnersPhoneActsOnARequest() throws Exception {
		makeAdmin(admin);
		long epoch = epoch();

		second.receive(removal(admin, admin, other.pub, epoch, net.now));
		other.receive(removal(admin, admin, other.pub, epoch, net.now));
		admin.receive(net.packet(owner, admin, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L,
				other.pub, epoch, net.now, InviteTestNet.sign(owner,
						GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
						GroupTrMemberInvites.removalRequestSignedInput(
								groupId, owner.pub, other.pub, epoch,
								net.now)))));
		net.pump();

		assertTrue(second.manager.isMember(groupId, other.pub));
		assertTrue(other.manager.isMember(groupId, other.pub));
		assertTrue(admin.manager.isMember(groupId, other.pub));
		assertTrue(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void theOwnerActsOnAtMostTenRemovalsPerAdminPerDay()
			throws Exception {
		List<InviteTestNet.Node> targets = new ArrayList<>();
		for (int i = 0; i < 11; i++) {
			InviteTestNet.Node n = net.node("Member" + i, 20 + i);
			net.connect(owner, n);
			join(n);
			targets.add(n);
		}
		makeAdmin(admin);
		makeAdmin(second);

		for (int i = 0; i < 10; i++) {
			admin.manager.requestMemberRemoval(groupId, targets.get(i).pub);
		}
		net.pump();

		for (int i = 0; i < 10; i++) {
			assertFalse(owner.manager.isMember(groupId, targets.get(i).pub));
		}
		InviteTestNet.Node last = targets.get(10);
		assertTrue(owner.manager.isMember(groupId, last.pub));
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());

		owner.receive(removal(admin, admin, last.pub, epoch(), net.now));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, last.pub));

		net.now += GroupTrMemberInvites.DAY_MS - 1L;
		owner.receive(removal(admin, admin, last.pub, epoch(), net.now));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, last.pub));

		second.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertFalse("each admin has its own count",
				owner.manager.isMember(groupId, other.pub));

		net.now += 1L;
		owner.receive(removal(admin, admin, last.pub, epoch(), net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, last.pub));
	}

	@Test
	public void aRequestThatFailsACheckIsNotCounted() throws Exception {
		makeAdmin(admin);
		long epoch = epoch();
		for (int i = 0; i < 40; i++) {
			InviteTestNet.Packet broken =
					removal(admin, admin, other.pub, epoch, net.now);
			byte[] sig = broken.body.getRaw(6);
			sig[0] ^= 1;
			owner.receive(broken);
			owner.receive(removal(admin, admin, owner.pub, epoch, net.now));
			owner.receive(removal(admin, other, other.pub, epoch, net.now));
		}
		net.pump();
		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));

		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void theAdminKeepsAtMostSixtyFourOpenRequests() throws Exception {
		makeAdmin(admin);
		Settings notes = new Settings();
		for (int i = 0; i < GroupTrMemberInvites.MAX_OPEN_REMOVAL_REQUESTS;
				i++) {
			byte[] key = new byte[32];
			Arrays.fill(key, (byte) (100 + i));
			notes.putLong(GroupTrMemberInvites.K_REQ_REMOVE_PREFIX
					+ toHexString(key), net.now);
		}
		admin.settings.get(GroupTrMemberInvites.nsOf(groupId)).putAll(notes);

		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestMemberRemoval(groupId, other.pub));
		assertTrue(sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());

		net.now += GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS + 1L;
		admin.manager.requestMemberRemoval(groupId, other.pub);
		assertEquals("notes past seven days no longer count", 1,
				sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST).size());
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());
	}

	@Test
	public void nothingIsSentToAnOwnerOnAnOlderVersion() throws Exception {
		makeAdmin(admin);
		admin.setVersion(owner,
				MessagingManager.GROUP_ADMIN_REQUESTS_MIN_VERSION - 1);

		assertEquals(AdminRequestAvailability.OWNER_ON_OLDER_VERSION,
				admin.manager.getRemovalRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.OWNER_ON_OLDER_VERSION,
				admin.manager.getTimerRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestMemberRemoval(groupId, other.pub));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestGroupTimer(groupId, 3_600_000L));
		assertTrue(sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());

		admin.setVersion(owner,
				MessagingManager.GROUP_ADMIN_REQUESTS_MIN_VERSION);
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getRemovalRequestAvailability(groupId));
	}

	@Test
	public void anAdminWithoutTheOwnerAsAContactCannotAsk() throws Exception {
		makeAdmin(admin);
		admin.forgetContact(owner);

		assertEquals(AdminRequestAvailability.OWNER_NOT_A_CONTACT,
				admin.manager.getRemovalRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestMemberRemoval(groupId, other.pub));
	}

	@Test
	public void theOwnerAndOrdinaryMembersSeeNoRequestOption()
			throws Exception {
		makeAdmin(admin);

		assertEquals(AdminRequestAvailability.UNAVAILABLE,
				owner.manager.getRemovalRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.UNAVAILABLE,
				owner.manager.getTimerRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				other.manager.getRemovalRequestAvailability(groupId));
		assertEquals(AdminRequestAvailability.UNAVAILABLE,
				admin.manager.getRemovalRequestAvailability(new byte[32]));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> owner.manager.requestMemberRemoval(groupId, other.pub));
	}

	@Test
	public void aStaleGrantIsNotUsed() throws Exception {
		makeAdmin(admin);
		net.now += GroupTrMemberInvites.PERMISSIONS_MAX_AGE_MS + 1L;

		assertEquals(AdminRequestAvailability.NOT_GRANTED,
				admin.manager.getRemovalRequestAvailability(groupId));
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_UNAVAILABLE,
				() -> admin.manager.requestMemberRemoval(groupId, other.pub));
	}

	@Test
	public void anUnansweredNoteExpiresAfterSevenDays() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));

		net.now += GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS;
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());
		net.now += 1L;

		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		assertEquals(1, admin.manager.clearExpiredAdminRequests(groupId));
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));
		assertNull(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_REQ_REMOVE_PREFIX
						+ toHexString(other.pub)));
	}

	@Test
	public void theNoteGoesWhenTheOwnerRemovesTheMemberAnyway()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());

		owner.manager.removeMember(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
	}

	@Test
	public void theNotesGoWithTheGroup() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		owner.manager.removeMember(groupId, admin.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		assertNull(admin.manager.getGroup(groupId));
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		assertTrue(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.isEmpty());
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
		byte[] otherKey = other.manager.getLocalMemberKey(keyed);
		assertFalse(Arrays.equals(adminKey, admin.pub));
		assertTrue(owner.manager.isMember(keyed, otherKey));
		owner.manager.setInviterGrant(keyed, adminKey, true);
		net.pump();
		assertEquals(AdminRequestAvailability.ALLOWED,
				admin.manager.getRemovalRequestAvailability(keyed));

		admin.manager.requestMemberRemoval(keyed, otherKey);
		assertTrue(admin.manager.getPendingRemovalRequests(keyed)
				.contains(toHexString(otherKey)));
		net.pump();

		assertFalse(owner.manager.isMember(keyed, otherKey));
		assertFalse(admin.manager.isMember(keyed, otherKey));
		assertNull(other.manager.getGroup(keyed));
		assertTrue(admin.manager.getPendingRemovalRequests(keyed).isEmpty());
	}

	@Test
	public void theDailyCountSlidesWithTheOwnersClock() throws Exception {
		List<InviteTestNet.Node> targets = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			InviteTestNet.Node n = net.node("Member" + i, 40 + i);
			net.connect(owner, n);
			join(n);
			targets.add(n);
		}
		makeAdmin(admin);
		long start = net.now;

		owner.receive(removal(admin, admin, targets.get(0).pub, epoch(),
				net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, targets.get(0).pub));
		net.now = start + GroupTrMemberInvites.DAY_MS - 60_000L;
		for (int i = 1; i < 10; i++) {
			owner.receive(removal(admin, admin, targets.get(i).pub, epoch(),
					net.now));
			net.pump();
			assertFalse(owner.manager.isMember(groupId, targets.get(i).pub));
		}

		net.now = start + GroupTrMemberInvites.DAY_MS;
		owner.receive(removal(admin, admin, targets.get(10).pub, epoch(),
				net.now));
		net.pump();
		assertFalse("the request of a day ago no longer counts",
				owner.manager.isMember(groupId, targets.get(10).pub));
		owner.receive(removal(admin, admin, targets.get(11).pub, epoch(),
				net.now));
		net.pump();
		assertTrue("ten fall within the last 24 hours",
				owner.manager.isMember(groupId, targets.get(11).pub));

		net.now = start + 2L * GroupTrMemberInvites.DAY_MS - 60_000L - 1L;
		owner.receive(removal(admin, admin, targets.get(11).pub, epoch(),
				net.now));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, targets.get(11).pub));
		net.now += 1L;
		owner.receive(removal(admin, admin, targets.get(11).pub, epoch(),
				net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, targets.get(11).pub));
	}

	@Test
	public void theOwnerKeepsAtMostTenTimesPerAdminAndAction()
			throws Exception {
		List<InviteTestNet.Node> targets = new ArrayList<>();
		for (int i = 0; i < 14; i++) {
			InviteTestNet.Node n = net.node("Member" + i, 60 + i);
			net.connect(owner, n);
			join(n);
			targets.add(n);
		}
		makeAdmin(admin);
		for (int i = 0; i < 14; i++) {
			net.now += GroupTrMemberInvites.DAY_MS / 5L;
			owner.receive(removal(admin, admin, targets.get(i).pub, epoch(),
					net.now));
			net.pump();
			assertFalse(owner.manager.isMember(groupId, targets.get(i).pub));
			BdfList rate = InviteTestNet.decode(fromHexString(
					owner.namespace(GroupTrMemberInvites.nsOf(groupId))
							.get(GroupTrMemberInvites.K_ADMIN_RATE)));
			assertEquals(1, rate.size());
			assertTrue(rate.getList(0).size() <= 2
					+ GroupTrMemberInvites.MAX_REMOVALS_PER_ADMIN_PER_DAY);
			assertEquals(2 + Math.min(i + 1, 5), rate.getList(0).size());
		}
	}

	@Test
	public void theCountStaysThroughOffAndOnAndGoesWithTheMember()
			throws Exception {
		makeAdmin(admin);
		makeAdmin(second);
		InviteTestNet.Node third = net.node("Ines", 5);
		net.connect(owner, third);
		join(third);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertEquals(1, rateOnOwner().size());

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, false);
		net.pump();
		second.manager.requestMemberRemoval(groupId, third.pub);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, third.pub));
		BdfList rate = rateOnOwner();
		assertEquals("the count of an admin who is switched off stays", 2,
				rate.size());
		assertArrayEquals(admin.pub, rate.getList(0).getRaw(0));
		assertArrayEquals(second.pub, rate.getList(1).getRaw(0));
		owner.restart();
		assertEquals(2, rateOnOwner().size());

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump();
		assertEquals(2, rateOnOwner().size());

		owner.manager.removeMember(groupId, admin.pub);
		net.pump();
		rate = rateOnOwner();
		assertEquals("the count goes when the member is removed", 1,
				rate.size());
		assertArrayEquals(second.pub, rate.getList(0).getRaw(0));

		second.manager.leaveGroup(groupId);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, second.pub));
		assertFalse("the count goes when the member leaves",
				owner.namespace(GroupTrMemberInvites.nsOf(groupId))
						.containsKey(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void switchingAnAdminOffAndOnGivesNoNewDailyCount()
			throws Exception {
		List<InviteTestNet.Node> targets = new ArrayList<>();
		for (int i = 0; i < 11; i++) {
			InviteTestNet.Node n = net.node("Member" + i, 20 + i);
			net.connect(owner, n);
			join(n);
			targets.add(n);
		}
		makeAdmin(admin);
		long start = net.now;
		for (int i = 0; i < 10; i++) {
			admin.manager.requestMemberRemoval(groupId, targets.get(i).pub);
		}
		net.pump();
		for (int i = 0; i < 10; i++) {
			assertFalse(owner.manager.isMember(groupId, targets.get(i).pub));
		}

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, false);
		net.pump();
		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump();
		assertEquals(GroupTrPermissions.GRANT_ADMIN,
				admin.manager.getInviterGrantFlags(groupId, admin.pub));
		InviteTestNet.Node last = targets.get(10);

		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestMemberRemoval(groupId, last.pub));
		assertEquals(10, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		owner.receive(removal(admin, admin, last.pub, epoch(), net.now));
		net.pump();
		assertTrue("the owner's count also went on through off and on",
				owner.manager.isMember(groupId, last.pub));

		net.now = start + GroupTrMemberInvites.DAY_MS;
		admin.manager.requestMemberRemoval(groupId, last.pub);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, last.pub));
	}

	@Test
	public void staleCountsAreSweptWhenTheDatabaseOpens() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertTrue(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_ADMIN_RATE));

		net.now += GroupTrMemberInvites.DAY_MS - 1L;
		owner.restart();
		assertTrue(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_ADMIN_RATE));
		net.now += 1L;
		owner.restart();

		assertFalse(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void switchingAnAdminOffAndOnDoesNotBringBackAnOldRequest()
			throws Exception {
		makeAdmin(admin);
		net.now += 1000L;
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(1, net.heldPackets().size());

		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, false);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		net.now += 1000L;
		owner.manager.setInviterGrant(groupId, admin.pub, true);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(GroupTrPermissions.GRANT_ADMIN,
				admin.manager.getInviterGrantFlags(groupId, admin.pub));
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());

		net.release();
		assertTrue("a request from before the right was given again is"
				+ " refused", owner.manager.isMember(groupId, other.pub));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));

		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void aRenewalDoesNotMoveTheTimeTheRightWasGiven()
			throws Exception {
		makeAdmin(admin);
		String key = GroupTrMemberInvites.K_GRANT_SINCE_PREFIX
				+ toHexString(admin.pub);
		String given = owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(key);
		assertEquals(net.now + ":" + net.now, given);
		int sent = sentOfType(owner, MessageTypes.GROUP_INVITER_GRANT).size();
		net.now += GroupTrMemberInvites.PERMISSIONS_REFRESH_MS + 1L;

		owner.manager.sendGroupPost(groupId, new byte[] {1}, 0L);
		net.pump();

		assertEquals(sent + 1, sentOfType(owner,
				MessageTypes.GROUP_INVITER_GRANT).size());
		assertEquals(given, owner.namespace(GroupTrMemberInvites.nsOf(
				groupId)).get(key));
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS));
		net.pump();
		assertFalse("a request older than the renewal still counts",
				owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void eachRightHasItsOwnTime() throws Exception {
		giveAddOnly(admin);
		long first = net.now;
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_GRANT_SINCE_PREFIX
						+ toHexString(admin.pub)));
		net.now += 5000L;
		owner.receive(removal(admin, admin, other.pub, epoch(), first));

		makeAdmin(admin);

		assertEquals(net.now + ":" + net.now,
				owner.namespace(GroupTrMemberInvites.nsOf(groupId))
						.get(GroupTrMemberInvites.K_GRANT_SINCE_PREFIX
								+ toHexString(admin.pub)));
		owner.receive(removal(admin, admin, other.pub, epoch(), first));
		owner.receive(removal(admin, admin, other.pub, epoch(),
				net.now - 1L));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, other.pub));
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void theTimeGoesWithTheMember() throws Exception {
		makeAdmin(admin);
		String key = GroupTrMemberInvites.K_GRANT_SINCE_PREFIX
				+ toHexString(admin.pub);
		assertTrue(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(key));

		owner.manager.removeMember(groupId, admin.pub);
		net.pump();

		assertFalse(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(key));
	}

	@Test
	public void aRequestIsNeverDatedBeforeTheGrantItUses() throws Exception {
		makeAdmin(admin);
		long granted = net.now;
		admin.clockOverride = granted - 3_600_000L;

		admin.manager.requestMemberRemoval(groupId, other.pub);

		BdfList body = sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.get(0).body;
		assertEquals(granted, body.getLong(5).longValue());
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void theAdminsPhoneStopsAtTenRemovalRequestsInADay()
			throws Exception {
		List<InviteTestNet.Node> targets = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			InviteTestNet.Node n = net.node("Member" + i, 80 + i);
			net.connect(owner, n);
			join(n);
			targets.add(n);
		}
		makeAdmin(admin);
		long start = net.now;
		admin.manager.requestMemberRemoval(groupId, targets.get(0).pub);
		net.pump();
		net.now = start + 3_600_000L;
		for (int i = 1; i < 10; i++) {
			admin.manager.requestMemberRemoval(groupId, targets.get(i).pub);
		}

		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestMemberRemoval(groupId,
						targets.get(10).pub));
		assertEquals(10, sentOfType(admin, MessageTypes.GROUP_ADMIN_REQUEST)
				.size());
		assertEquals(9, admin.manager.getPendingRemovalRequests(groupId)
				.size());
		assertFalse(admin.manager.getPendingRemovalRequests(groupId)
				.contains(toHexString(targets.get(10).pub)));
		net.pump();
		for (int i = 0; i < 10; i++) {
			assertFalse("the owner acts on every request the admin's phone"
					+ " let through", owner.manager.isMember(groupId,
					targets.get(i).pub));
		}

		net.now = start + GroupTrMemberInvites.DAY_MS - 1L;
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestMemberRemoval(groupId,
						targets.get(10).pub));
		net.now += 1L;
		admin.manager.requestMemberRemoval(groupId, targets.get(10).pub);
		assertReason(GroupTrAuthException.Reason.ADMIN_REQUEST_LIMIT,
				() -> admin.manager.requestMemberRemoval(groupId,
						targets.get(11).pub));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, targets.get(10).pub));
		assertTrue(owner.manager.isMember(groupId, targets.get(11).pub));
	}

	@Test
	public void theAdminsOwnCountsAreSweptWhenTheDatabaseOpens()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		String sent = GroupTrMemberInvites.K_REQ_SENT_PREFIX + 1L;
		String note = GroupTrMemberInvites.K_REQ_REMOVE_PREFIX
				+ toHexString(other.pub);
		assertEquals(String.valueOf(net.now), admin.namespace(
				GroupTrMemberInvites.nsOf(groupId)).get(sent));

		net.now += GroupTrMemberInvites.DAY_MS;
		admin.restart();
		assertFalse(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(sent));
		assertTrue(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(note));

		net.now += GroupTrMemberInvites.ADMIN_REQUEST_WINDOW_MS;
		admin.restart();
		assertFalse("the note is swept without a screen being opened",
				admin.namespace(GroupTrMemberInvites.nsOf(groupId))
						.containsKey(note));
		assertEquals("the screen still says that a request lapsed", 1,
				admin.manager.clearExpiredAdminRequests(groupId));
		assertEquals(0, admin.manager.clearExpiredAdminRequests(groupId));
	}

	@Test
	public void aGrantPlantedForSomeoneWhoIsNotAMemberGivesNothing()
			throws Exception {
		InviteTestNet.Node stranger = net.node("Zed", 9);
		net.connect(owner, stranger);
		long ts = net.now;
		byte[] sig = InviteTestNet.sign(owner,
				GroupTrMemberInvites.LABEL_INVITER_GRANT,
				GroupTrMemberInvites.grantSignedInput(groupId, stranger.pub,
						GroupTrPermissions.GRANT_ADMIN, ts));
		Settings stored = new Settings();
		stored.put(GroupTrMemberInvites.K_GRANT_PREFIX
				+ toHexString(stranger.pub), toHexString(InviteTestNet.encode(
				BdfList.of(GroupTrPermissions.GRANT_ADMIN, ts, sig))));
		owner.settings.computeIfAbsent(GroupTrMemberInvites.nsOf(groupId),
				k -> new Settings()).putAll(stored);

		owner.receive(removal(stranger, stranger, other.pub, epoch(),
				net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void aRequestForAnEpochBelowZeroIsDropped() throws Exception {
		makeAdmin(admin);

		owner.receive(removal(admin, admin, other.pub, -1L, net.now));
		owner.receive(removal(admin, admin, other.pub, Long.MIN_VALUE,
				net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));
	}

	@Test
	public void aRequestIsDroppedWhenTheGroupCannotCountFurther()
			throws Exception {
		makeAdmin(admin);
		String ns = GroupTrConstants.SETTINGS_NS_PREFIX
				+ toHexString(groupId);
		owner.settings.get(ns).putLong(GroupTrConstants.S_EPOCH,
				Integer.MAX_VALUE - 1);
		owner.restart();
		assertEquals(Integer.MAX_VALUE - 1L, epoch());

		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();
		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertNull(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE));

		owner.settings.get(ns).putLong(GroupTrConstants.S_EPOCH,
				Integer.MAX_VALUE - 2);
		owner.restart();
		owner.receive(removal(admin, admin, other.pub, epoch(), net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
	}

	@Test
	public void losingOnlyTheTimerRightDropsOnlyTheTimerNote()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		admin.manager.requestGroupTimer(groupId, 3_600_000L);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		net.now += 1000L;

		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS
				| GroupTrPermissions.GRANT_MAY_REMOVE_MEMBERS);

		assertNull(admin.manager.getPendingTimerRequest(groupId));
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());
		assertTrue("the count of sent requests stays",
				admin.namespace(GroupTrMemberInvites.nsOf(groupId))
						.containsKey(GroupTrMemberInvites.K_REQ_SENT_PREFIX
								+ 2L));
		assertTrue(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_REQ_SENT_PREFIX + 1L));
	}

	@Test
	public void losingOnlyTheRemovalRightDropsOnlyTheRemovalNotes()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		admin.manager.requestGroupTimer(groupId, 3_600_000L);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		net.now += 1000L;

		giveGrant(admin, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS
				| GroupTrPermissions.GRANT_MAY_SET_TIMER);

		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		assertEquals(Long.valueOf(3_600_000L),
				admin.manager.getPendingTimerRequest(groupId));
		assertTrue("the count of sent requests stays",
				admin.namespace(GroupTrMemberInvites.nsOf(groupId))
						.containsKey(GroupTrMemberInvites.K_REQ_SENT_PREFIX
								+ 1L));
		assertTrue(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_REQ_SENT_PREFIX + 2L));
	}

	@Test
	public void theNoteGoesWhenTheMemberLeavesByItself() throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());

		other.manager.leaveGroup(groupId);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		assertFalse(admin.manager.isMember(groupId, other.pub));
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
		assertFalse(admin.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_REQ_REMOVE_PREFIX
						+ toHexString(other.pub)));
	}

	@Test
	public void theNoteGoesWhenAMemberListShowsTheMemberIsGone()
			throws Exception {
		makeAdmin(admin);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST);

		owner.manager.removeMember(groupId, other.pub);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST
				|| p.to == admin);
		assertTrue("the admin missed the removal record",
				admin.manager.isMember(groupId, other.pub));
		assertEquals(1, admin.manager.getPendingRemovalRequests(groupId)
				.size());

		owner.manager.sendMemberListSnapshot(groupId);
		net.pump(p -> p.type() == MessageTypes.GROUP_ADMIN_REQUEST
				|| (p.to == admin
				&& p.type() != MessageTypes.GROUP_MEMBER_LIST_SNAPSHOT));

		assertFalse(admin.manager.isMember(groupId, other.pub));
		assertTrue(admin.manager.getPendingRemovalRequests(groupId)
				.isEmpty());
	}

	private long epoch() throws Exception {
		return owner.manager.getEpoch(groupId);
	}

	private BdfList rateOnOwner() throws Exception {
		return InviteTestNet.decode(fromHexString(owner.namespace(
				GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE)));
	}

	private void giveAddOnly(InviteTestNet.Node n) throws Exception {
		giveGrant(n, GroupTrPermissions.GRANT_MAY_ADD_MEMBERS);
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
		assertEquals(flags, owner.manager.getInviterGrantFlags(groupId,
				n.pub));
	}

	private InviteTestNet.Packet removal(InviteTestNet.Node sender,
			InviteTestNet.Node signer, byte[] target, long epoch, long ts) {
		byte[] sig = InviteTestNet.sign(signer,
				GroupTrMemberInvites.LABEL_ADMIN_REQUEST,
				GroupTrMemberInvites.removalRequestSignedInput(groupId,
						sender.pub, target, epoch, ts));
		return net.packet(sender, owner, BdfList.of(
				(long) MessageTypes.GROUP_ADMIN_REQUEST, groupId, 1L, target,
				epoch, ts, sig));
	}

	private void join(InviteTestNet.Node n) throws Exception {
		owner.manager.inviteContactToGroup(groupId, owner.contactIdOf(n),
				n.pub, n.name);
		net.pump();
		n.manager.acceptInvite(groupId);
		net.pump();
		assertTrue(owner.manager.isMember(groupId, n.pub));
	}

	interface Call {
		void run() throws Exception;
	}

	static void assertReason(GroupTrAuthException.Reason reason, Call c)
			throws Exception {
		try {
			c.run();
			fail("the call was not refused");
		} catch (GroupTrAuthException e) {
			assertEquals(reason, e.getReason());
		}
	}

	static List<InviteTestNet.Packet> sentOfType(InviteTestNet.Node n,
			int type) {
		List<InviteTestNet.Packet> out = new ArrayList<>();
		for (InviteTestNet.Packet p : n.sent()) {
			if (p.type() == type) out.add(p);
		}
		return out;
	}
}
