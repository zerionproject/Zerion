package org.zerionproject.transport;

import org.zerionproject.core.api.Cancellable;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.identity.Author;
import org.zerionproject.core.api.identity.AuthorId;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.plugin.event.ContactConnectedEvent;
import org.zerionproject.core.api.plugin.event.ContactDisconnectedEvent;
import org.zerionproject.core.api.properties.TransportProperties;
import org.zerionproject.core.api.properties.TransportPropertyManager;
import org.zerionproject.core.api.sync.Group;
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.event.GroupVisibilityUpdatedEvent;
import org.zerionproject.core.api.sync.event.MessageSharedEvent;
import org.zerionproject.core.api.sync.event.MessageToAckEvent;
import org.zerionproject.core.api.system.TaskScheduler;
import org.zerionproject.core.test.TestUtils;
import org.jmock.Expectations;
import org.jmock.Mockery;
import org.jmock.api.Invocation;
import org.jmock.lib.action.CustomAction;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_EVERYONE;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_FAVOURITES;
import static org.zerionproject.core.api.plugin.TorConstants.KEEP_LINKS_NO_ONE;

public class ZtpPollerLinkKeepingTest {

	private static final TransportId ID = new TransportId("t");
	private static final String KEY = "onion3";
	private static final ContactId FIRST = new ContactId(1);
	private static final ContactId SECOND = new ContactId(2);
	private static final long AFTER_BACKOFF =
			ZtpPoller.MAX_BACKOFF_MS + ZtpPoller.MAX_BACKOFF_MS / 4;
	private static final long HEAD_START =
			ZtpPoller.REACH_OUT_DELAY_MS + ZtpPoller.REACH_OUT_JITTER_MS;

	private static final class ManualScheduler implements TaskScheduler {
		final AtomicReference<Runnable> next = new AtomicReference<>();

		@Override
		public Cancellable schedule(Runnable task, Executor executor,
				long delay, TimeUnit unit) {
			next.set(task);
			return () -> {
			};
		}

		@Override
		public Cancellable scheduleWithFixedDelay(Runnable task,
				Executor executor, long delay, long interval,
				TimeUnit unit) {
			next.set(task);
			return () -> {
			};
		}

		void runSweep() {
			Runnable r = next.getAndSet(null);
			if (r != null) r.run();
		}
	}

	private static final class NoEvents implements EventBus {
		public void addListener(EventListener l) {
		}

		public void removeListener(EventListener l) {
		}

		public void broadcast(Event e) {
		}
	}

	private final List<Integer> dials =
			Collections.synchronizedList(new ArrayList<>());
	private final Set<Integer> connected = ConcurrentHashMap.newKeySet();
	private final Set<Integer> pending = ConcurrentHashMap.newKeySet();
	private final Set<Integer> favourites = ConcurrentHashMap.newKeySet();
	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private final ManualScheduler scheduler = new ManualScheduler();
	private final AtomicInteger contactReads = new AtomicInteger();
	private final AtomicInteger pendingChecks = new AtomicInteger();
	private final AtomicInteger refreshes = new AtomicInteger();
	private LinkKeepingPolicy policy;
	private final List<Runnable> queued =
			Collections.synchronizedList(new ArrayList<>());
	private final OverlayTransport transport = new OverlayTransport() {
		@Override
		public TransportId getTransportId() {
			return ID;
		}

		@Override
		public String getAddressPropertyKey() {
			return KEY;
		}

		@Override
		public DialResult dial(int contactId, String peerAddress,
				boolean fast) {
			dials.add(contactId);
			return new DialResult(false, DIAL_NOT_CONNECTED);
		}

		@Override
		public void refreshPeerDescriptors() {
			refreshes.incrementAndGet();
		}

		@Override
		public void setNetworkEnabled(boolean enabled) {
		}
	};

	private static Contact contact(ContactId id, boolean weDial) {
		byte[] low = new byte[org.zerionproject.core.api.UniqueId.LENGTH];
		byte[] high = new byte[org.zerionproject.core.api.UniqueId.LENGTH];
		Arrays.fill(high, (byte) 0xFF);
		byte[] ours = weDial ? low : high;
		byte[] theirs = weDial ? high : low;
		return TestUtils.getContact(id, new Author(new AuthorId(theirs),
						Author.FORMAT_VERSION, "them",
						TestUtils.getAuthor().getPublicKey()),
				new AuthorId(ours), true);
	}

	private ZtpPoller poller(boolean weDial, int mode, boolean withPolicy)
			throws Exception {
		return poller(weDial, mode, withPolicy, Runnable::run);
	}

	private void runQueued() {
		while (!queued.isEmpty()) queued.remove(0).run();
	}

	private ZtpPoller poller(boolean weDial, int mode, boolean withPolicy,
			Executor executor) throws Exception {
		Mockery context = new Mockery();
		ContactManager contactManager = context.mock(ContactManager.class);
		TransportPropertyManager tpm =
				context.mock(TransportPropertyManager.class);
		Map<ContactId, Contact> contacts = new HashMap<>();
		contacts.put(FIRST, contact(FIRST, weDial));
		contacts.put(SECOND, contact(SECOND, weDial));
		TransportProperties theirProperties = new TransportProperties();
		theirProperties.put(KEY, "bbbb");
		context.checking(new Expectations() {{
			allowing(contactManager).getContacts();
			will(returnValue(Arrays.asList(contacts.get(FIRST),
					contacts.get(SECOND))));
			allowing(contactManager).getContact(FIRST);
			will(counted(contacts.get(FIRST)));
			allowing(contactManager).getContact(SECOND);
			will(counted(contacts.get(SECOND)));
			allowing(tpm).getRemoteProperties(
					with(any(ContactId.class)), with(any(TransportId.class)));
			will(returnValue(theirProperties));
		}});
		ZtpPoller poller = new ZtpPoller(executor, scheduler,
				contactManager, tpm, new NoEvents(), transport);
		poller.clock = now::get;
		poller.setConnectedCheck(connected::contains);
		if (withPolicy) {
			policy = new LinkKeepingPolicy(id -> {
				pendingChecks.incrementAndGet();
				return pending.contains(id);
			});
			policy.clock = now::get;
			policy.jitter = () -> 0;
			policy.setFavourites(c -> favourites.contains(c.getInt()));
			poller.setLinkKeeping(policy);
			poller.setLinkKeepingMode(mode);
		}
		poller.start();
		return poller;
	}

	private CustomAction counted(Contact c) {
		return new CustomAction("read contact") {
			@Override
			public Object invoke(Invocation invocation) {
				contactReads.incrementAndGet();
				return c;
			}
		};
	}

	private int dialsTo(ContactId c) {
		int n = 0;
		synchronized (dials) {
			for (int id : dials) if (id == c.getInt()) n++;
		}
		return n;
	}

	private static MessageSharedEvent sharedWith(ContactId c) {
		Map<ContactId, Boolean> visibility = new HashMap<>();
		visibility.put(c, true);
		return new MessageSharedEvent(new MessageId(TestUtils.getRandomId()),
				new GroupId(TestUtils.getRandomId()), visibility);
	}

	@Test
	public void withoutAPolicyEveryContactIsDialed() throws Exception {
		poller(true, KEEP_LINKS_EVERYONE, false);
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(1, dialsTo(SECOND));
	}

	@Test
	public void everyoneIsTheDefaultAndChangesNothing() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_EVERYONE, true);
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(1, dialsTo(SECOND));
		poller.eventOccurred(new ContactConnectedEvent(FIRST));
		now.addAndGet(ZtpPoller.MIN_CONNECTED_MS);
		poller.eventOccurred(new ContactDisconnectedEvent(FIRST));
		assertEquals("a dropped link is redialed at once", 2,
				dialsTo(FIRST));
	}

	@Test
	public void noOneKeepsNoStandingLink() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		scheduler.runSweep();
		poller.pollNow();
		now.addAndGet(AFTER_BACKOFF);
		scheduler.runSweep();
		assertEquals(0, dials.size());
		poller.eventOccurred(new ContactConnectedEvent(FIRST));
		now.addAndGet(ZtpPoller.MIN_CONNECTED_MS);
		poller.eventOccurred(new ContactDisconnectedEvent(FIRST));
		assertEquals("a link the contact opened is not redialed", 0,
				dials.size());
	}

	@Test
	public void favouritesKeepOnlyTheFavouriteLinks() throws Exception {
		favourites.add(FIRST.getInt());
		poller(true, KEEP_LINKS_FAVOURITES, true);
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(0, dialsTo(SECOND));
		now.addAndGet(AFTER_BACKOFF);
		scheduler.runSweep();
		assertEquals(2, dialsTo(FIRST));
		assertEquals(0, dialsTo(SECOND));
	}

	@Test
	public void aNewMessageToAContactNotKeptIsDialedAndRetried()
			throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		scheduler.runSweep();
		assertEquals(0, dials.size());
		pending.add(SECOND.getInt());
		poller.eventOccurred(sharedWith(SECOND));
		assertEquals("the message opens a link at once", 1,
				dialsTo(SECOND));
		now.addAndGet(AFTER_BACKOFF);
		scheduler.runSweep();
		assertEquals("an undelivered message keeps being retried", 2,
				dialsTo(SECOND));
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		scheduler.runSweep();
		assertEquals(3, dialsTo(SECOND));
		assertEquals(0, dialsTo(FIRST));

		pending.remove(SECOND.getInt());
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS + AFTER_BACKOFF);
		scheduler.runSweep();
		assertEquals("once delivered the contact is no longer dialed", 3,
				dialsTo(SECOND));
	}

	@Test
	public void anUnacknowledgedMessageFoundLaterIsDialed() throws Exception {
		poller(true, KEEP_LINKS_NO_ONE, true);
		pending.add(FIRST.getInt());
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(0, dialsTo(SECOND));
	}

	@Test
	public void theOtherSideReachesOutForItsOwnMessage() throws Exception {
		ZtpPoller poller = poller(false, KEEP_LINKS_NO_ONE, true);
		pending.add(SECOND.getInt());
		poller.eventOccurred(new MessageToAckEvent(SECOND));
		assertEquals(0, dials.size());
		now.addAndGet(HEAD_START);
		scheduler.runSweep();
		assertEquals("the side that does not dial first still connects", 1,
				dialsTo(SECOND));
		assertEquals(0, dialsTo(FIRST));
	}

	@Test
	public void aKeptContactThatDialsUsIsReachedAsBefore() throws Exception {
		favourites.add(FIRST.getInt());
		ZtpPoller poller = poller(false, KEEP_LINKS_FAVOURITES, true);
		poller.pollNow();
		now.addAndGet(HEAD_START);
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(0, dialsTo(SECOND));
	}

	@Test
	public void aLinkOpenedByAContactNotKeptStaysOpen() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		connected.add(SECOND.getInt());
		poller.eventOccurred(new ContactConnectedEvent(SECOND));
		pending.add(SECOND.getInt());
		poller.eventOccurred(sharedWith(SECOND));
		scheduler.runSweep();
		assertEquals("the open link carries the message, no new dial", 0,
				dialsTo(SECOND));
	}

	@Test
	public void aModeChangePollsAtOnceAndClearsOldBackoff() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_EVERYONE, true);
		scheduler.runSweep();
		assertEquals(1, dialsTo(FIRST));
		assertEquals(1, dialsTo(SECOND));
		poller.setLinkKeepingMode(KEEP_LINKS_NO_ONE);
		assertEquals(2, dials.size());
		poller.setLinkKeepingMode(KEEP_LINKS_EVERYONE);
		assertEquals("contacts that become kept are dialed without waiting",
				2, dialsTo(FIRST));
		assertEquals(2, dialsTo(SECOND));
	}

	@Test
	public void theSameModeAgainDoesNotPoll() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_EVERYONE, true);
		poller.setLinkKeepingMode(KEEP_LINKS_EVERYONE);
		assertEquals(0, dials.size());
	}

	@Test
	public void sharingAGroupAgainDialsTheContactsNotKept() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		pending.add(SECOND.getInt());
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.INVISIBLE, Collections.singletonList(SECOND)));
		assertEquals(0, dials.size());
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Collections.singletonList(SECOND)));
		assertEquals(1, dialsTo(SECOND));
		assertEquals(0, dialsTo(FIRST));
	}

	@Test
	public void underEveryoneSharingAGroupChangesNothing() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_EVERYONE, true);
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Collections.singletonList(SECOND)));
		assertEquals(0, dials.size());
	}

	@Test
	public void aStaleReachOutDoesNotBlockAFreshOne() throws Exception {
		ZtpPoller poller = poller(false, KEEP_LINKS_NO_ONE, true);
		pending.add(SECOND.getInt());
		poller.eventOccurred(new MessageToAckEvent(SECOND));
		now.addAndGet(ZtpPoller.REACH_OUT_WINDOW_MS + 1);
		poller.eventOccurred(new MessageToAckEvent(SECOND));
		now.addAndGet(HEAD_START);
		scheduler.runSweep();
		assertEquals(1, dialsTo(SECOND));
	}

	@Test
	public void eventsDoNotReadTheDatabaseOnTheEventThread()
			throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true,
				queued::add);
		pendingChecks.set(0);
		contactReads.set(0);
		poller.eventOccurred(new ContactConnectedEvent(FIRST));
		now.addAndGet(ZtpPoller.MIN_CONNECTED_MS);
		poller.eventOccurred(new ContactDisconnectedEvent(FIRST));
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Collections.singletonList(SECOND)));
		assertEquals(0, pendingChecks.get());
		assertEquals(0, contactReads.get());
		runQueued();
		assertTrue(pendingChecks.get() > 0);
	}

	@Test
	public void aConnectedContactQueuesNoWorkForANewMessage()
			throws Exception {
		ZtpPoller poller = poller(false, KEEP_LINKS_NO_ONE, true,
				queued::add);
		connected.add(SECOND.getInt());
		poller.eventOccurred(new MessageToAckEvent(SECOND));
		poller.eventOccurred(sharedWith(SECOND));
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Collections.singletonList(SECOND)));
		assertTrue(queued.isEmpty());
	}

	@Test
	public void repeatedMessagesQueueOneTaskPerContact() throws Exception {
		ZtpPoller poller = poller(false, KEEP_LINKS_NO_ONE, true,
				queued::add);
		for (int i = 0; i < 5; i++) {
			poller.eventOccurred(new MessageToAckEvent(SECOND));
			poller.eventOccurred(new GroupVisibilityUpdatedEvent(
					Group.Visibility.SHARED,
					Collections.singletonList(SECOND)));
		}
		assertEquals(2, queued.size());
		runQueued();
		poller.eventOccurred(new MessageToAckEvent(SECOND));
		assertTrue("an open reach out window needs no new task",
				queued.isEmpty());
	}

	@Test
	public void sharingAGroupAgainDoesNotDialWhenNothingWaits()
			throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Arrays.asList(FIRST, SECOND)));
		assertEquals(0, dials.size());
		assertEquals(2, pendingChecks.get());
		pending.add(FIRST.getInt());
		poller.eventOccurred(new GroupVisibilityUpdatedEvent(
				Group.Visibility.SHARED, Arrays.asList(FIRST, SECOND)));
		assertEquals(1, dialsTo(FIRST));
		assertEquals(0, dialsTo(SECOND));
	}

	private void dropAfterIdleClose(ZtpPoller poller, boolean closedIdle) {
		IdleLinkCloser idle = new IdleLinkCloser(policy);
		idle.clock = now::get;
		poller.setIdleLinks(idle);
		poller.eventOccurred(new ContactConnectedEvent(FIRST));
		IdleLinkCloser.Link link = idle.dialedLinkOpened(FIRST.getInt(),
				new org.zerionproject.core.api.connection
						.InterruptibleConnection() {
					@Override
					public void interruptOutgoingSession() {
					}

					@Override
					public void forceClose() {
					}
				});
		now.addAndGet(IdleLinkCloser.IDLE_CLOSE_MS);
		if (closedIdle) idle.sweep();
		idle.dialedLinkClosed(link);
		poller.eventOccurred(new ContactDisconnectedEvent(FIRST));
		pending.add(FIRST.getInt());
		poller.eventOccurred(new MessageToAckEvent(FIRST));
		for (int i = 0; i < 3; i++) {
			now.addAndGet(AFTER_BACKOFF);
			scheduler.runSweep();
		}
	}

	@Test
	public void anIdleCloseIsNotTreatedAsADrop() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		dropAfterIdleClose(poller, true);
		assertTrue(dialsTo(FIRST) >= ZtpPoller.REFRESH_AFTER_FAILURES);
		assertEquals("no descriptor refresh after closing a quiet link", 0,
				refreshes.get());
	}

	@Test
	public void aRealDropStillRefreshesAfterFailedDials() throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		dropAfterIdleClose(poller, false);
		assertTrue(dialsTo(FIRST) >= ZtpPoller.REFRESH_AFTER_FAILURES);
		assertTrue(refreshes.get() > 0);
	}

	@Test
	public void theSweepClosesIdleDialedLinksOnlyWhenNotKept()
			throws Exception {
		ZtpPoller poller = poller(true, KEEP_LINKS_NO_ONE, true);
		LinkKeepingPolicy policy = new LinkKeepingPolicy(pending::contains);
		policy.clock = now::get;
		policy.jitter = () -> 0;
		policy.setMode(KEEP_LINKS_NO_ONE);
		IdleLinkCloser idle = new IdleLinkCloser(policy);
		idle.clock = now::get;
		poller.setLinkKeeping(policy);
		poller.setIdleLinks(idle);
		int[] closed = new int[1];
		idle.dialedLinkOpened(FIRST.getInt(),
				new org.zerionproject.core.api.connection
						.InterruptibleConnection() {
					@Override
					public void interruptOutgoingSession() {
					}

					@Override
					public void forceClose() {
						closed[0]++;
					}
				});
		now.addAndGet(IdleLinkCloser.IDLE_CLOSE_MS);
		policy.notePending(FIRST.getInt());
		pending.add(FIRST.getInt());
		scheduler.runSweep();
		assertEquals("pending data keeps the link", 0, closed[0]);
		pending.remove(FIRST.getInt());
		now.addAndGet(LinkKeepingPolicy.PENDING_RECHECK_MS);
		scheduler.runSweep();
		assertEquals(1, closed[0]);
	}
}
