package org.zerionproject.transport;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.lifecycle.Service;
import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;
import javax.annotation.concurrent.ThreadSafe;
import javax.inject.Inject;

@ThreadSafe
@NotNullByDefault
public class TrafficMeterImpl implements TrafficMeter, Service {

	static final int MAX_HOURS = 24 * 31;
	static final int MAX_CONTACT_ID = 1 << 20;

	private final LongSupplier clock;
	@Nullable
	private volatile Session session;

	@Inject
	public TrafficMeterImpl() {
		this(System::currentTimeMillis);
	}

	TrafficMeterImpl(LongSupplier clock) {
		this.clock = clock;
	}

	@Override
	public void startService() {
		session = new Session(clock, clock.getAsLong());
	}

	@Override
	public void stopService() {
		session = null;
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
		long now = clock.getAsLong();
		int hours = s.hour(now) + 1;
		long[] sent = new long[hours];
		long[] received = new long[hours];
		for (int i = 0; i < hours; i++) {
			sent[i] = s.hourlySent.get(i);
			received[i] = s.hourlyReceived.get(i);
		}
		List<ContactTraffic> contacts = new ArrayList<>();
		for (ContactCounter c : s.byId) {
			if (c == null) continue;
			long out = c.sent.get();
			long in = c.received.get();
			if (out + in > 0) contacts.add(new ContactTraffic(c.id, out, in));
		}
		return new Snapshot(s.startedAt, now, s.sent.get(), s.received.get(),
				sent, received, contacts);
	}

	private static final class Session {

		private final LongSupplier clock;
		private final long startedAt;
		private final AtomicLong sent = new AtomicLong();
		private final AtomicLong received = new AtomicLong();
		private final AtomicLongArray hourlySent =
				new AtomicLongArray(MAX_HOURS);
		private final AtomicLongArray hourlyReceived =
				new AtomicLongArray(MAX_HOURS);
		private volatile ContactCounter[] byId = new ContactCounter[0];

		private Session(LongSupplier clock, long startedAt) {
			this.clock = clock;
			this.startedAt = startedAt;
		}

		private int hour(long now) {
			long elapsed = now - startedAt;
			if (elapsed <= 0) return 0;
			long hour = elapsed / HOUR_MS;
			return hour >= MAX_HOURS ? MAX_HOURS - 1 : (int) hour;
		}

		private int currentHour() {
			return hour(clock.getAsLong());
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
	}

	private static final class ContactCounter implements Counter {

		private final Session session;
		private final int id;
		private final AtomicLong sent = new AtomicLong();
		private final AtomicLong received = new AtomicLong();

		private ContactCounter(Session session, int id) {
			this.session = session;
			this.id = id;
		}

		@Override
		public void sent(long bytes) {
			if (bytes <= 0) return;
			sent.addAndGet(bytes);
			session.sent.addAndGet(bytes);
			session.hourlySent.addAndGet(session.currentHour(), bytes);
		}

		@Override
		public void received(long bytes) {
			if (bytes <= 0) return;
			received.addAndGet(bytes);
			session.received.addAndGet(bytes);
			session.hourlyReceived.addAndGet(session.currentHour(), bytes);
		}
	}
}
