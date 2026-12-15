package org.zerionproject.transport;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.contact.event.ContactRemovedEvent;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.lifecycle.Service;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;

@ThreadSafe
@NotNullByDefault
public class TrafficMeterImpl implements TrafficMeter, Service, EventListener {

	static final int HOURS_PER_DAY = 24;
	static final int MAX_DAYS = 31;
	static final int MAX_HOURS = HOURS_PER_DAY * MAX_DAYS;
	static final int MAX_CONTACT_ID = 1 << 20;

	private final LongSupplier wallClock;
	private final LongSupplier monotonicClock;
	@Nullable
	private volatile Session session;

	@Inject
	public TrafficMeterImpl() {
		this(System::currentTimeMillis, () -> System.nanoTime() / 1_000_000L);
	}

	TrafficMeterImpl(LongSupplier wallClock, LongSupplier monotonicClock) {
		this.wallClock = wallClock;
		this.monotonicClock = monotonicClock;
	}

	@Override
	public void startService() {
		session = new Session(monotonicClock, wallClock.getAsLong(),
				monotonicClock.getAsLong());
	}

	@Override
	public void stopService() {
		session = null;
	}

	@Override
	public void eventOccurred(Event e) {
		if (e instanceof ContactRemovedEvent) {
			Session s = session;
			if (s != null) {
				s.remove(((ContactRemovedEvent) e).getContactId().getInt());
			}
		}
	}

	@Override
	public Counter forContact(int contactId) {
		Session s = session;
		if (s == null || contactId < 0 || contactId >= MAX_CONTACT_ID) {
			return NO_COUNT;
		}
		return s.counter(contactId);
	}

	@Override
	@Nullable
	public Snapshot snapshot() {
		Session s = session;
		if (s == null) return null;
		int hours = s.currentHour() + 1;
		long[] sent = new long[hours];
		long[] received = new long[hours];
		long totalSent = 0;
		long totalReceived = 0;
		List<ContactTraffic> contacts = new ArrayList<>();
		for (ContactCounter c : s.byId) {
			if (c == null) continue;
			long out = 0;
			long in = 0;
			for (int day = 0; day < MAX_DAYS; day++) {
				AtomicLongArray d = c.days.get(day);
				if (d == null) continue;
				for (int h = 0; h < HOURS_PER_DAY; h++) {
					int hour = day * HOURS_PER_DAY + h;
					long o = d.get(2 * h);
					long i = d.get(2 * h + 1);
					out += o;
					in += i;
					int slot = Math.min(hour, hours - 1);
					sent[slot] += o;
					received[slot] += i;
				}
			}
			if (out + in > 0) contacts.add(new ContactTraffic(c.id, out, in));
			totalSent += out;
			totalReceived += in;
		}
		long takenAt = s.startedAt + s.elapsed();
		return new Snapshot(s.startedAt, takenAt, totalSent, totalReceived,
				sent, received, contacts);
	}

	private static final class Session {

		private final LongSupplier clock;
		private final long startedAt;
		private final long startedMono;
		private volatile ContactCounter[] byId = new ContactCounter[0];

		private Session(LongSupplier clock, long startedAt, long startedMono) {
			this.clock = clock;
			this.startedAt = startedAt;
			this.startedMono = startedMono;
		}

		private long elapsed() {
			long elapsed = clock.getAsLong() - startedMono;
			return elapsed <= 0 ? 0 : elapsed;
		}

		private int currentHour() {
			long hour = elapsed() / HOUR_MS;
			return hour >= MAX_HOURS ? MAX_HOURS - 1 : (int) hour;
		}

		private ContactCounter counter(int contactId) {
			ContactCounter[] all = byId;
			if (contactId < all.length) {
				ContactCounter c = all[contactId];
				if (c != null) return c;
			}
			synchronized (this) {
				all = byId;
				if (contactId < all.length && all[contactId] != null) {
					return all[contactId];
				}
				ContactCounter[] grown = Arrays.copyOf(all,
						Math.max(contactId + 1, all.length * 2));
				ContactCounter c = new ContactCounter(this, contactId);
				grown[contactId] = c;
				byId = grown;
				return c;
			}
		}

		private void remove(int contactId) {
			synchronized (this) {
				ContactCounter[] all = byId;
				if (contactId < 0 || contactId >= all.length
						|| all[contactId] == null) {
					return;
				}
				ContactCounter[] copy = all.clone();
				copy[contactId] = null;
				byId = copy;
			}
		}
	}

	private static final class ContactCounter implements Counter {

		private final Session session;
		private final int id;
		private final AtomicReferenceArray<AtomicLongArray> days =
				new AtomicReferenceArray<>(MAX_DAYS);

		private ContactCounter(Session session, int id) {
			this.session = session;
			this.id = id;
		}

		@Override
		public void sent(long bytes) {
			if (bytes > 0) add(0, bytes);
		}

		@Override
		public void received(long bytes) {
			if (bytes > 0) add(1, bytes);
		}

		private void add(int direction, long bytes) {
			int hour = session.currentHour();
			int day = hour / HOURS_PER_DAY;
			AtomicLongArray d = days.get(day);
			if (d == null) {
				days.compareAndSet(day, null,
						new AtomicLongArray(2 * HOURS_PER_DAY));
				d = days.get(day);
			}
			d.addAndGet(2 * (hour % HOURS_PER_DAY) + direction, bytes);
		}
	}
}
