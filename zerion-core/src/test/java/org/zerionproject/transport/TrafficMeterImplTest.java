package org.zerionproject.transport;

import org.zerionproject.core.api.connection.TrafficMeter;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

public class TrafficMeterImplTest {

	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private final TrafficMeterImpl meter = new TrafficMeterImpl(now::get);

	@Test
	public void nothingIsCountedBeforeSignIn() {
		assertSame(TrafficMeter.NO_COUNT, meter.forContact(1));
		assertNull(meter.snapshot());
	}

	@Test
	public void bytesAreCountedPerContactAndInTotal() {
		meter.startService();
		meter.forContact(1).sent(100);
		meter.forContact(1).received(40);
		meter.forContact(7).received(5);
		TrafficMeter.Snapshot s = meter.snapshot();
		assertNotNull(s);
		assertEquals(100, s.getSent());
		assertEquals(45, s.getReceived());
		assertEquals(145, s.getTotal());
		assertEquals(2, s.getContacts().size());
		TrafficMeter.ContactTraffic first = s.getContacts().get(0);
		assertEquals(1, first.getContactId());
		assertEquals(100, first.getSent());
		assertEquals(40, first.getReceived());
		assertEquals(7, s.getContacts().get(1).getContactId());
	}

	@Test
	public void theSameContactKeepsOneCounter() {
		meter.startService();
		assertSame(meter.forContact(3), meter.forContact(3));
		assertSame(meter.forContact(300), meter.forContact(300));
	}

	@Test
	public void hoursRunFromSignIn() {
		meter.startService();
		meter.forContact(1).sent(10);
		now.addAndGet(TrafficMeter.HOUR_MS * 2 + 5);
		meter.forContact(1).received(20);
		TrafficMeter.Snapshot s = meter.snapshot();
		assertNotNull(s);
		assertEquals(3, s.getHours());
		assertEquals(10, s.getHourTotal(0));
		assertEquals(0, s.getHourTotal(1));
		assertEquals(20, s.getHourTotal(2));
		assertEquals(s.getStartedAt() + TrafficMeter.HOUR_MS * 2 + 5,
				s.getTakenAt());
	}

	@Test
	public void aLongSessionKeepsCountingInTheLastHour() {
		meter.startService();
		now.addAndGet(TrafficMeter.HOUR_MS * (TrafficMeterImpl.MAX_HOURS + 9));
		meter.forContact(1).sent(8);
		TrafficMeter.Snapshot s = meter.snapshot();
		assertNotNull(s);
		assertEquals(TrafficMeterImpl.MAX_HOURS, s.getHours());
		assertEquals(8, s.getHourTotal(TrafficMeterImpl.MAX_HOURS - 1));
	}

	@Test
	public void signOutClearsEverything() {
		meter.startService();
		TrafficMeter.Counter open = meter.forContact(1);
		open.sent(500);
		meter.stopService();
		assertNull(meter.snapshot());
		open.sent(500);
		meter.startService();
		TrafficMeter.Snapshot s = meter.snapshot();
		assertNotNull(s);
		assertEquals(0, s.getTotal());
		assertTrue(s.getContacts().isEmpty());
	}

	@Test
	public void invalidContactIdsAreNotCounted() {
		meter.startService();
		assertSame(TrafficMeter.NO_COUNT, meter.forContact(-1));
		assertSame(TrafficMeter.NO_COUNT,
				meter.forContact(TrafficMeterImpl.MAX_CONTACT_ID));
	}

	@Test
	public void meteredStreamsCountWhatPassesThrough() throws Exception {
		meter.startService();
		TrafficMeter.Counter c = meter.forContact(2);
		ByteArrayOutputStream sink = new ByteArrayOutputStream();
		OutputStream out = MeteredStreams.out(sink, c);
		out.write(new byte[64], 0, 64);
		out.write(1);
		InputStream in = MeteredStreams.in(
				new ByteArrayInputStream(new byte[30]), c);
		byte[] buf = new byte[20];
		assertEquals(20, in.read(buf, 0, 20));
		assertEquals(0, in.read());
		assertEquals(5, in.skip(5));
		TrafficMeter.Snapshot s = meter.snapshot();
		assertNotNull(s);
		assertEquals(65, s.getSent());
		assertEquals(26, s.getReceived());
		assertEquals(65, sink.size());
	}

	@Test
	public void noMeterLeavesTheStreamsAlone() {
		ByteArrayOutputStream sink = new ByteArrayOutputStream();
		ByteArrayInputStream source = new ByteArrayInputStream(new byte[1]);
		assertSame(sink, MeteredStreams.out(sink, TrafficMeter.NO_COUNT));
		assertSame(source, MeteredStreams.in(source, TrafficMeter.NO_COUNT));
	}
}
