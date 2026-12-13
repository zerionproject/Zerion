package org.zerionproject.app.grouptr;

import org.zerionproject.app.api.grouptr.GroupTrAdminAction;
import org.zerionproject.app.api.grouptr.GroupTrPermissions;
import org.zerionproject.app.messaging.MessageTypes;
import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.settings.Settings;
import org.junit.Before;
import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.app.grouptr.GroupAdminRemoveRequestTest.sentOfType;
import static org.zerionproject.core.util.StringUtils.fromHexString;
import static org.zerionproject.core.util.StringUtils.toHexString;

public class GroupAdminActionLogTest {

	private static final long HOUR = 3_600_000L;

	private final InviteTestNet net = new InviteTestNet();
	private final InviteTestNet.Node owner = net.node("Carol", 1);
	private final InviteTestNet.Node admin = net.node("Mia", 2);
	private final InviteTestNet.Node other = net.node("Olga", 3);
	private final InviteTestNet.Node second = net.node("Ana", 4);
	private byte[] groupId;

	@Before
	public void setUp() throws Exception {
		net.deliverSettings = true;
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
		makeAdmin(admin);
	}

	@Test
	public void aRemovalTheOwnerActedOnWritesOneEntry() throws Exception {
		assertTrue(owner.manager.getAdminActions(groupId).isEmpty());
		String adminName = nameAtOwner(admin.pub);
		String targetName = nameAtOwner(other.pub);
		net.now += 5000L;

		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		assertFalse(owner.manager.isMember(groupId, other.pub));
		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(1, log.size());
		GroupTrAdminAction a = log.get(0);
		assertEquals(GroupTrAdminAction.Kind.MEMBER_REMOVED, a.getKind());
		assertArrayEquals(admin.pub, a.getAdminPubKey());
		assertEquals(adminName, a.getAdminName());
		assertArrayEquals(other.pub, a.getTargetPubKey());
		assertEquals("the name is the one known when the member was removed",
				targetName, a.getTargetName());
		assertFalse(targetName.isEmpty());
		assertEquals(net.now, a.getTimestamp());
	}

	@Test
	public void aTimerChangeTheOwnerActedOnWritesOneEntry() throws Exception {
		net.now += 5000L;
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump();
		net.now += 5000L;
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(2, log.size());
		assertEquals("the newest entry comes first",
				GroupTrAdminAction.Kind.MEMBER_REMOVED, log.get(0).getKind());
		GroupTrAdminAction a = log.get(1);
		assertEquals(GroupTrAdminAction.Kind.TIMER_SET, a.getKind());
		assertArrayEquals(admin.pub, a.getAdminPubKey());
		assertEquals(nameAtOwner(admin.pub), a.getAdminName());
		assertNull(a.getTargetPubKey());
		assertEquals(HOUR, a.getTimerMs());
		assertEquals(net.now - 5000L, a.getTimestamp());
	}

	@Test
	public void aRefusedRequestWritesNothing() throws Exception {
		long epoch = owner.manager.getEpoch(groupId);
		InviteTestNet.Packet broken = removal(admin, admin, other.pub, epoch,
				net.now);
		broken.body.getRaw(6)[0] ^= 1;
		owner.receive(broken);
		owner.receive(removal(admin, admin, owner.pub, epoch, net.now));
		owner.receive(removal(second, second, other.pub, epoch, net.now));
		owner.receive(removal(admin, admin, other.pub, epoch + 1L, net.now));
		owner.receive(removal(admin, admin, other.pub, epoch, net.now
				- GroupTrMemberInvites.ADMIN_REQUEST_ACCEPT_MS - 1L));
		owner.receive(timer(admin, 59_999L, 0L, net.now));
		owner.receive(timer(admin, HOUR, 5L, net.now));
		net.pump();

		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue(owner.manager.getAdminActions(groupId).isEmpty());
		assertFalse(owner.settings.containsKey(
				GroupTrMemberInvites.adminLogNs(groupId)));
	}

	@Test
	public void aRequestOverTheDailyLimitWritesNothing() throws Exception {
		for (int i = 1; i <= 7; i++) {
			net.now += 1000L;
			owner.receive(timer(admin, i * HOUR, heldSettingsTimestamp(),
					net.now));
			net.pump();
		}

		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(6, log.size());
		assertEquals(6L * HOUR, log.get(0).getTimerMs());
		assertEquals(HOUR, log.get(5).getTimerMs());
	}

	@Test
	public void whatTheOwnerDoesItselfIsNotWritten() throws Exception {
		owner.manager.removeMember(groupId, other.pub);
		owner.manager.setGroupAutoDeleteTimer(groupId, HOUR);
		net.pump();

		assertTrue(owner.manager.getAdminActions(groupId).isEmpty());
		assertFalse(owner.settings.containsKey(
				GroupTrMemberInvites.adminLogNs(groupId)));
	}

	@Test
	public void onlyTheNewestFiftyAreKept() throws Exception {
		for (int i = 1; i <= 55; i++) {
			net.now += GroupTrMemberInvites.DAY_MS;
			owner.receive(timer(admin, (i % 2 == 0 ? 2L : 1L) * HOUR
					+ i * 60_000L, heldSettingsTimestamp(), net.now));
			net.pump();
		}

		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(GroupTrMemberInvites.MAX_ADMIN_LOG_ENTRIES, log.size());
		assertEquals(HOUR + 55L * 60_000L, log.get(0).getTimerMs());
		assertEquals(net.now, log.get(0).getTimestamp());
		assertEquals(2L * HOUR + 6L * 60_000L, log.get(49).getTimerMs());
		for (int i = 1; i < log.size(); i++) {
			assertTrue(log.get(i - 1).getTimestamp()
					> log.get(i).getTimestamp());
		}
	}

	@Test
	public void theListIsOnlyOnTheOwnersDevice() throws Exception {
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		assertEquals(1, owner.manager.getAdminActions(groupId).size());
		for (InviteTestNet.Node n : Arrays.asList(admin, second, other)) {
			assertTrue(n.manager.getAdminActions(groupId).isEmpty());
			assertFalse(n.settings.containsKey(
					GroupTrMemberInvites.adminLogNs(groupId)));
		}
		Settings planted = new Settings();
		planted.put(GroupTrMemberInvites.K_ADMIN_LOG,
				owner.namespace(GroupTrMemberInvites.adminLogNs(groupId))
						.get(GroupTrMemberInvites.K_ADMIN_LOG));
		admin.settings.put(GroupTrMemberInvites.adminLogNs(groupId), planted);
		assertTrue("a device that is not the owner's shows nothing",
				admin.manager.getAdminActions(groupId).isEmpty());
	}

	@Test
	public void nothingAboutTheListLeavesTheDevice() throws Exception {
		owner.manager.removeMember(groupId, second.pub);
		net.pump();
		owner.manager.setGroupAutoDeleteTimer(groupId, 2L * HOUR);
		net.pump();
		Set<Integer> ownActions = new HashSet<>();
		for (InviteTestNet.Packet p : owner.sent()) ownActions.add(p.type());
		int before = owner.sent().size();

		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		admin.manager.requestGroupTimer(groupId, HOUR);
		net.pump();

		assertEquals(2, owner.manager.getAdminActions(groupId).size());
		List<InviteTestNet.Packet> sent = owner.sent();
		assertTrue(sent.size() > before);
		BdfList stored = InviteTestNet.decode(fromHexString(
				owner.namespace(GroupTrMemberInvites.adminLogNs(groupId))
						.get(GroupTrMemberInvites.K_ADMIN_LOG)));
		for (int i = before; i < sent.size(); i++) {
			InviteTestNet.Packet p = sent.get(i);
			assertTrue("the owner sends only the records it also sends for"
					+ " its own changes, type " + p.type(),
					ownActions.contains(p.type()));
			String hex = toHexString(p.bytes);
			for (int j = 0; j < stored.size(); j++) {
				assertFalse(hex.contains(toHexString(InviteTestNet.encode(
						stored.getList(j)))));
			}
		}
		assertTrue(sentOfType(owner, MessageTypes.GROUP_ADMIN_REQUEST)
				.isEmpty());
	}

	@Test
	public void theListGoesWithTheGroup() throws Exception {
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();
		assertTrue(owner.settings.containsKey(
				GroupTrMemberInvites.adminLogNs(groupId)));

		owner.manager.dissolveGroup(groupId);
		net.pump();

		assertFalse(owner.settings.containsKey(
				GroupTrMemberInvites.adminLogNs(groupId)));
		assertTrue(owner.manager.getAdminActions(groupId).isEmpty());
	}

	@Test
	public void aListLeftBehindIsSweptWhenTheDatabaseOpens()
			throws Exception {
		byte[] gone = new byte[32];
		Arrays.fill(gone, (byte) 0x5a);
		Settings left = new Settings();
		left.put(GroupTrMemberInvites.K_ADMIN_LOG, "00");
		owner.settings.put(GroupTrMemberInvites.adminLogNs(gone), left);
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		owner.restart();

		assertFalse(owner.settings.containsKey(
				GroupTrMemberInvites.adminLogNs(gone)));
		assertEquals("the list of a group that is still there stays", 1,
				owner.manager.getAdminActions(groupId).size());
	}

	@Test
	public void theListSurvivesARestart() throws Exception {
		admin.manager.requestMemberRemoval(groupId, other.pub);
		net.pump();

		owner.restart();

		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(1, log.size());
		assertArrayEquals(other.pub, log.get(0).getTargetPubKey());
	}

	@Test
	public void aRemovalThatFailsBeforeItTakesEffectIsNotCountedOrListed()
			throws Exception {
		long epoch = owner.manager.getEpoch(groupId);
		boolean[] failed = {false};
		owner.failSend = body -> {
			try {
				if (body.getLong(0) == MessageTypes.GROUP_MEMBER_REMOVED) {
					failed[0] = true;
					return new DbException();
				}
			} catch (FormatException e) {
				throw new AssertionError(e);
			}
			return null;
		};

		owner.receive(removal(admin, admin, other.pub, epoch, net.now));
		owner.failSend = null;
		net.pump();

		assertTrue(failed[0]);
		assertTrue(owner.manager.isMember(groupId, other.pub));
		assertTrue(owner.manager.getAdminActions(groupId).isEmpty());
		assertFalse(owner.namespace(GroupTrMemberInvites.nsOf(groupId))
				.containsKey(GroupTrMemberInvites.K_ADMIN_RATE));

		owner.receive(removal(admin, admin, other.pub, epoch, net.now));
		net.pump();
		assertFalse(owner.manager.isMember(groupId, other.pub));
		assertEquals(1, owner.manager.getAdminActions(groupId).size());
	}

	@Test
	public void aRemovalThatFailsAfterItTookEffectIsCountedAndListed()
			throws Exception {
		long epoch = owner.manager.getEpoch(groupId);
		boolean[] failed = {false};
		owner.failSend = body -> {
			try {
				if (body.getLong(0)
						== MessageTypes.GROUP_MEMBER_LIST_SNAPSHOT) {
					failed[0] = true;
					return new IllegalStateException();
				}
			} catch (FormatException e) {
				throw new AssertionError(e);
			}
			return null;
		};

		try {
			owner.receive(removal(admin, admin, other.pub, epoch, net.now));
		} catch (IllegalStateException expected) {
			assertTrue(failed[0]);
		}
		owner.failSend = null;
		net.pump();

		assertTrue(failed[0]);
		assertFalse(owner.manager.isMember(groupId, other.pub));
		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(1, log.size());
		assertEquals(GroupTrAdminAction.Kind.MEMBER_REMOVED,
				log.get(0).getKind());
		assertArrayEquals(other.pub, log.get(0).getTargetPubKey());
		BdfList rate = InviteTestNet.decode(fromHexString(owner.namespace(
				GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE)));
		assertEquals(1, rate.size());
		assertEquals(3, rate.getList(0).size());
	}

	@Test
	public void aTimerChangeThatFailsAfterItTookEffectIsCountedAndListed()
			throws Exception {
		boolean[] failed = {false};
		owner.failSend = body -> {
			try {
				if (body.getLong(0) == MessageTypes.GROUP_SETTINGS) {
					failed[0] = true;
					return new DbException();
				}
			} catch (FormatException e) {
				throw new AssertionError(e);
			}
			return null;
		};

		owner.receive(timer(admin, HOUR, heldSettingsTimestamp(), net.now));
		owner.failSend = null;
		net.pump();

		assertTrue(failed[0]);
		assertEquals(HOUR, Math.max(0L, owner.manager.getGroup(groupId)
				.getDefaultAutoDeleteTimerMs()));
		List<GroupTrAdminAction> log = owner.manager.getAdminActions(groupId);
		assertEquals(1, log.size());
		assertEquals(GroupTrAdminAction.Kind.TIMER_SET, log.get(0).getKind());
		assertEquals(HOUR, log.get(0).getTimerMs());
		BdfList rate = InviteTestNet.decode(fromHexString(owner.namespace(
				GroupTrMemberInvites.nsOf(groupId))
				.get(GroupTrMemberInvites.K_ADMIN_RATE)));
		assertEquals(1, rate.size());
		assertEquals(3, rate.getList(0).size());
	}

	private String nameAtOwner(byte[] pub) throws Exception {
		for (org.zerionproject.app.api.grouptr.GroupTrMember m
				: owner.manager.getGroup(groupId).getMembers()) {
			if (Arrays.equals(m.getPubKey(), pub)) return m.getName();
		}
		throw new AssertionError("not listed");
	}

	private long heldSettingsTimestamp() {
		return owner.namespace(GroupTrConstants.SETTINGS_NS_PREFIX
				+ toHexString(groupId)).getLong(
				GroupTrConstants.S_SETTINGS_TIMESTAMP, 0L);
	}

	private void makeAdmin(InviteTestNet.Node n) throws Exception {
		assertEquals(0, owner.manager.setInviterGrant(groupId, n.pub, true));
		net.pump();
		assertEquals(GroupTrPermissions.GRANT_ADMIN,
				n.manager.getInviterGrantFlags(groupId, n.pub));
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

	private InviteTestNet.Packet timer(InviteTestNet.Node sender,
			long timerMs, long base, long ts) {
		byte[] sig = InviteTestNet.sign(sender,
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
