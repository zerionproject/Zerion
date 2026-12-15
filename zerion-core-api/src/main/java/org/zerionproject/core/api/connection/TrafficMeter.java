package org.zerionproject.core.api.connection;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;
import javax.annotation.concurrent.Immutable;

@NotNullByDefault
public interface TrafficMeter {

	long HOUR_MS = 60L * 60L * 1000L;

	interface Counter {

		void sent(long bytes);

		void received(long bytes);
	}

	Counter NO_COUNT = new Counter() {
		@Override
		public void sent(long bytes) {
		}

		@Override
		public void received(long bytes) {
		}
	};

	TrafficMeter NONE = new TrafficMeter() {
		@Override
		public Counter forContact(int contactId) {
			return NO_COUNT;
		}

		@Override
		@Nullable
		public Snapshot snapshot() {
			return null;
		}
	};

	Counter forContact(int contactId);

	@Nullable
	Snapshot snapshot();

	@Immutable
	final class ContactTraffic {

		private final int contactId;
		private final long sent;
		private final long received;

		public ContactTraffic(int contactId, long sent, long received) {
			this.contactId = contactId;
			this.sent = sent;
			this.received = received;
		}

		public int getContactId() {
			return contactId;
		}

		public long getSent() {
			return sent;
		}

		public long getReceived() {
			return received;
		}

		public long getTotal() {
			return sent + received;
		}
	}

	@Immutable
	final class Snapshot {

		private final long startedAt;
		private final long takenAt;
		private final long sent;
		private final long received;
		private final long[] hourlySent;
		private final long[] hourlyReceived;
		private final List<ContactTraffic> contacts;

		public Snapshot(long startedAt, long takenAt, long sent, long received,
				long[] hourlySent, long[] hourlyReceived,
				List<ContactTraffic> contacts) {
			this.startedAt = startedAt;
			this.takenAt = takenAt;
			this.sent = sent;
			this.received = received;
			this.hourlySent = hourlySent.clone();
			this.hourlyReceived = hourlyReceived.clone();
			this.contacts = Collections.unmodifiableList(contacts);
		}

		public long getStartedAt() {
			return startedAt;
		}

		public long getTakenAt() {
			return takenAt;
		}

		public long getSent() {
			return sent;
		}

		public long getReceived() {
			return received;
		}

		public long getTotal() {
			return sent + received;
		}

		public int getHours() {
			return hourlySent.length;
		}

		public long getHourTotal(int hour) {
			return hourlySent[hour] + hourlyReceived[hour];
		}

		public List<ContactTraffic> getContacts() {
			return contacts;
		}
	}
}
