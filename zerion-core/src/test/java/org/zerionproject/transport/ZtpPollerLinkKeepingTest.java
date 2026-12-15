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
import org.zerionproject.core.api.sync.GroupId;
import org.zerionproject.core.api.sync.MessageId;
import org.zerionproject.core.api.sync.event.MessageSharedEvent;
import org.zerionproject.core.api.sync.event.MessageToAckEvent;
import org.zerionproject.core.api.system.TaskScheduler;
import org.zerionproject.core.test.TestUtils;
import org.jmock.Expectations;
import org.jmock.Mockery;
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
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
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
			will(returnValue(contacts.get(FIRST)));
			allowing(contactManager).getContact(SECOND);
			will(returnValue(contacts.get(SECOND)));
			allowing(tpm).getRemoteProperties(
					with(any(ContactId.class)), with(any(TransportId.class)));
			will(returnValue(theirProperties));
		}});
		ZtpPoller poller = new ZtpPoller(Runnable::run, scheduler,
				contactManager, tpm, new NoEvents(), transport);
		poller.clock = now::get;
		poller.setConnectedCheck(connected::contains);
		if (withPolicy) {
			LinkKeepingPolicy policy =
					new LinkKeepingPolicy(pending::contains);
			policy.clock = now::get;
			policy.setFavourites(c -> favourites.contains(c.getInt()));
			poller.setLinkKeeping(policy);
			poller.setLinkKeepingMode(mode);
		}
		poller.start();
		return poller;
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
}
