package org.zerionproject.transport;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.zerionproject.core.api.connection.TrafficMeter;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.sync.Priority;
import org.briarproject.nullsafety.NotNullByDefault;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.security.SecureRandom;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import static org.zerionproject.wire.ZwfConstants.TAG_LENGTH;

@NotNullByDefault
public class ZtpConnectionHandlerImpl implements ZtpConnectionHandler {

	private final ZtpConnectionEstablisher establisher;
	private final ZtpSessionProvider sessionProvider;
	private final ZppConnectionRunner connectionRunner;
	private final ConnectionRegistry connectionRegistry;
	private final org.zerionproject.core.api.plugin.OnionClientAuthManager
			inboundPolicy;
	private final SecureRandom random = new SecureRandom();
	@Nullable
	private final RootEvolutionManager evolutions;
	private final TrafficMeter trafficMeter;
	@Nullable
	private final IdleLinkCloser idleLinks;

	private final Map<Integer, TransportSession> liveSessions =
			new ConcurrentHashMap<>();

	public ZtpConnectionHandlerImpl(ZtpConnectionEstablisher establisher,
			ZtpSessionProvider sessionProvider,
			ZppConnectionRunner connectionRunner,
			ConnectionRegistry connectionRegistry,
			org.zerionproject.core.api.plugin.OnionClientAuthManager
					inboundPolicy) {
		this(establisher, sessionProvider, connectionRunner,
				connectionRegistry, inboundPolicy, null);
	}

	public ZtpConnectionHandlerImpl(ZtpConnectionEstablisher establisher,
			ZtpSessionProvider sessionProvider,
			ZppConnectionRunner connectionRunner,
			ConnectionRegistry connectionRegistry,
			org.zerionproject.core.api.plugin.OnionClientAuthManager
					inboundPolicy,
			@Nullable RootEvolutionManager evolutions) {
		this(establisher, sessionProvider, connectionRunner,
				connectionRegistry, inboundPolicy, evolutions,
				TrafficMeter.NONE);
	}

	public ZtpConnectionHandlerImpl(ZtpConnectionEstablisher establisher,
			ZtpSessionProvider sessionProvider,
			ZppConnectionRunner connectionRunner,
			ConnectionRegistry connectionRegistry,
			org.zerionproject.core.api.plugin.OnionClientAuthManager
					inboundPolicy,
			@Nullable RootEvolutionManager evolutions,
			TrafficMeter trafficMeter) {
		this(establisher, sessionProvider, connectionRunner,
				connectionRegistry, inboundPolicy, evolutions, trafficMeter,
				null);
	}

	public ZtpConnectionHandlerImpl(ZtpConnectionEstablisher establisher,
			ZtpSessionProvider sessionProvider,
			ZppConnectionRunner connectionRunner,
			ConnectionRegistry connectionRegistry,
			org.zerionproject.core.api.plugin.OnionClientAuthManager
					inboundPolicy,
			@Nullable RootEvolutionManager evolutions,
			TrafficMeter trafficMeter, @Nullable IdleLinkCloser idleLinks) {
		this.idleLinks = idleLinks;
		this.trafficMeter = trafficMeter;
		this.inboundPolicy = inboundPolicy;
		this.establisher = establisher;
		this.sessionProvider = sessionProvider;
		this.connectionRunner = connectionRunner;
		this.connectionRegistry = connectionRegistry;
		this.evolutions = evolutions;
	}

	static final class SessionConnection implements InterruptibleConnection {

		private final InputStream in;
		private final OutputStream out;
		@Nullable
		private final ZwfControlHandler control;
		private final AtomicBoolean closed = new AtomicBoolean(false);

		SessionConnection(InputStream in, OutputStream out,
				@Nullable ZwfControlHandler control) {
			this.in = in;
			this.out = out;
			this.control = control;
		}

		@Override
		public void interruptOutgoingSession() {
			closeAsRedundant();
		}

		@Override
		public void forceClose() {
			if (!closed.compareAndSet(false, true)) return;
			try {
				in.close();
			} catch (IOException ignored) {
			}
			try {
				out.close();
			} catch (IOException ignored) {
			}
		}

		void closeAsRedundant() {
			if (control != null) control.closingAsRedundant();
			forceClose();
		}
	}

	private static final class TransportSession {
		private final TransportId transportId;
		private int count;
		private int designatedLive = 0;
		private final List<InterruptibleConnection> otherLive =
				new ArrayList<>();

		private TransportSession(TransportId transportId) {
			this.transportId = transportId;
			this.count = 1;
		}
	}

	boolean acquireSession(int contactId, TransportId transportId) {
		return acquireSession(contactId, transportId, true);
	}

	boolean acquireSession(int contactId, TransportId transportId,
			boolean byDesignated) {
		synchronized (liveSessions) {
			TransportSession s = liveSessions.get(contactId);
			if (s == null) {
				liveSessions.put(contactId, new TransportSession(transportId));
				return true;
			}
			if (!s.transportId.equals(transportId) || s.count >= 2) {
				return false;
			}
			if (!byDesignated && s.designatedLive > 0) return false;
			s.count++;
			return true;
		}
	}

	List<InterruptibleConnection> sessionLive(int contactId,
			TransportId transportId, boolean byDesignated,
			InterruptibleConnection conn, AtomicBoolean counted) {
		synchronized (liveSessions) {
			TransportSession s = liveSessions.get(contactId);
			if (s == null || !s.transportId.equals(transportId)) {
				return Collections.emptyList();
			}
			if (byDesignated) {
				s.designatedLive++;
				counted.set(true);
				List<InterruptibleConnection> other =
						new ArrayList<>(s.otherLive);
				s.otherLive.clear();
				return other;
			}
			if (s.designatedLive > 0) return Collections.singletonList(conn);
			s.otherLive.add(conn);
			counted.set(true);
			return Collections.emptyList();
		}
	}

	void sessionLiveClosingRedundant(int contactId, TransportId transportId,
			boolean byDesignated, InterruptibleConnection conn,
			AtomicBoolean counted) {
		for (InterruptibleConnection redundant : sessionLive(contactId,
				transportId, byDesignated, conn, counted)) {
			if (redundant instanceof SessionConnection) {
				((SessionConnection) redundant).closeAsRedundant();
			} else {
				redundant.forceClose();
			}
		}
	}

	void releaseSession(int contactId, TransportId transportId) {
		releaseSession(contactId, transportId, true, false, null);
	}

	void releaseSession(int contactId, TransportId transportId,
			boolean byDesignated, boolean counted,
			@Nullable InterruptibleConnection conn) {
		synchronized (liveSessions) {
			TransportSession s = liveSessions.get(contactId);
			if (s == null || !s.transportId.equals(transportId)) return;
			if (counted) {
				if (byDesignated) s.designatedLive--;
				else s.otherLive.remove(conn);
			}
			if (--s.count <= 0) liveSessions.remove(contactId);
		}
	}

	@Override
	public void handleOutgoing(TransportId transportId, int contactId,
			InputStream in, OutputStream out) throws IOException {
		runOutgoing(transportId, contactId, in, out, new AtomicBoolean(),
				false);
	}

	@Override
	public boolean handleOutgoingSession(TransportId transportId,
			int contactId, InputStream in, OutputStream out) {
		return handleOutgoingSession(transportId, contactId, in, out, false);
	}

	@Override
	public boolean handleOutgoingSession(TransportId transportId,
			int contactId, InputStream in, OutputStream out,
			boolean refusalExpected) {
		AtomicBoolean authenticated = new AtomicBoolean(false);
		try {
			runOutgoing(transportId, contactId, in, out, authenticated,
					refusalExpected);
		} catch (IOException e) {
		}
		return authenticated.get();
	}

	private void runOutgoing(TransportId transportId, int contactId,
			InputStream in, OutputStream out, AtomicBoolean authenticated,
			boolean refusalExpected) throws IOException {
		StoredContactSession stored = sessionProvider.getStoredSession(contactId);
		if (stored == null) throw new FormatException();
		runResumed(transportId, contactId, stored, in, out, false,
				dialEpoch(contactId, stored.getRootKeys()), false, null,
				authenticated, !refusalExpected, readTimeoutControl(in), true);
	}

	private long dialEpoch(int contactId, ContactRootKeys keys) {
		if (evolutions == null) return keys.getSendEpoch();
		return evolutions.dialEpoch(new ContactId(contactId), keys);
	}

	@Override
	public void handleIncoming(TransportId transportId, InputStream in,
			OutputStream out) throws IOException {
		handleIncoming(transportId, in, out, false);
	}

	@Override
	public void handleIncoming(TransportId transportId, InputStream in,
			OutputStream out, boolean viaAuthorizedService)
			throws IOException {
		handleIncoming(transportId, in, out, viaAuthorizedService, null);
	}

	@Override
	public void handleIncoming(TransportId transportId, InputStream in,
			OutputStream out, boolean viaAuthorizedService,
			@Nullable String localOnion) throws IOException {
		BufferedInputStream bufferedIn = new BufferedInputStream(in);
		byte[] tag = peekTag(bufferedIn);
		int contactId = sessionProvider.recogniseIncoming(tag);
		if (contactId < 0) {
			throw new FormatException();
		}
		boolean tor = org.zerionproject.core.api.plugin.TorConstants.ID
				.equals(transportId);
		if (tor) {
			ContactId c = new ContactId(contactId);
			if (!inboundPolicy.acceptsInbound(c, viaAuthorizedService)) {
				throw new FormatException();
			}
		}
		StoredContactSession stored = sessionProvider.getStoredSession(contactId);
		if (stored == null) throw new FormatException();
		ContactRootKeys keys = stored.getRootKeys();
		long epoch = establisher.epochOfTag(contactId, keys, stored.isAlice(),
				tag);
		if (epoch < 0) epoch = keys.getSendEpoch();
		runResumed(transportId, contactId, stored, bufferedIn, out, true,
				epoch, tor && viaAuthorizedService,
				tor && !viaAuthorizedService ? localOnion : null,
				new AtomicBoolean(), true, readTimeoutControl(in), false);
	}

	@Override
	public void handlePaired(TransportId transportId, int contactId,
			boolean incoming, InputStream in, OutputStream out)
			throws IOException {
		StoredContactSession stored = sessionProvider.getStoredSession(contactId);
		if (stored == null) throw new FormatException();
		runResumed(transportId, contactId, stored, in, out, incoming,
				incoming ? stored.getRootKeys().getSendEpoch()
						: dialEpoch(contactId, stored.getRootKeys()), false,
				null, new AtomicBoolean(), true, null, false);
	}

	@Nullable
	private static ZtpReadTimeoutControl readTimeoutControl(InputStream in) {
		return in instanceof ZtpReadTimeoutControl
				? (ZtpReadTimeoutControl) in : null;
	}

	private void runResumed(TransportId transportId, int contactId,
			StoredContactSession stored, InputStream in, OutputStream out,
			boolean incoming, long sendEpoch, boolean viaAuthorizedService,
			@Nullable String inboundOnion, AtomicBoolean authenticated,
			boolean countUnauthenticated,
			@Nullable ZtpReadTimeoutControl readTimeout, boolean dialed)
			throws IOException {
		boolean byDesignated = stored.isAlice() != incoming;
		if (!acquireSession(contactId, transportId, byDesignated)) {
			wipe(stored.getRootKeys());
			return;
		}
		TrafficMeter.Counter traffic = trafficMeter.forContact(contactId);
		in = MeteredStreams.in(in, traffic);
		out = MeteredStreams.out(out, traffic);
		ZwfDuplexConnection connection = null;
		AtomicBoolean registered = new AtomicBoolean(false);
		AtomicBoolean counted = new AtomicBoolean(false);
		InterruptibleConnection[] live = new InterruptibleConnection[1];
		IdleLinkCloser idle = dialed && !incoming
				&& org.zerionproject.core.api.plugin.TorConstants.ID
				.equals(transportId) ? idleLinks : null;
		IdleLinkCloser.Link[] idleLink = new IdleLinkCloser.Link[1];
		try {
			connection = establisher.resume(contactId, stored.getRootKeys(),
					sendEpoch, stored.isAlice(), stored.getGeneration(), in,
					out);
			ContactId c = new ContactId(contactId);
			ZwfControlHandler control = evolutions == null ? null
					: evolutions.newEvolution(c, stored.isAlice());
			InterruptibleConnection ic =
					new SessionConnection(in, out, control);
			live[0] = ic;
			connection.setFirstFrameListener(epoch -> {
				if (viaAuthorizedService) {
					inboundPolicy.inboundViaAuthorizedService(c);
				}
				if (incoming) {
					connectionRegistry.registerIncomingConnection(c,
							transportId, ic);
				} else {
					byte[] nonce = new byte[16];
					random.nextBytes(nonce);
					connectionRegistry.registerOutgoingConnection(c,
							transportId, ic, new Priority(nonce));
				}
				registered.set(true);
				authenticated.set(true);
				sessionProvider.sessionEstablished(contactId,
						incoming ? inboundOnion : null);
				sessionLiveClosingRedundant(contactId, transportId,
						byDesignated, ic, counted);
				if (idle != null) {
					idleLink[0] = idle.dialedLinkOpened(contactId, ic);
				}
			});
			if (control != null) connection.setControlHandler(control);
			boolean exception = false;
			try {
				connectionRunner.run(contactId, connection, readTimeout);
			} catch (IOException e) {
				exception = true;
				throw e;
			} finally {
				IdleLinkCloser.Link opened = idleLink[0];
				if (idle != null && opened != null) {
					idle.dialedLinkClosed(opened);
				}
				if (registered.get()) {
					connectionRegistry.unregisterConnection(c, transportId,
							ic, incoming, exception);
				}
				sessionProvider.sessionClosed(contactId);
			}
		} finally {
			if (connection != null) connection.destroyKeyMaterial();
			wipe(stored.getRootKeys());
			releaseSession(contactId, transportId, byDesignated, counted.get(),
					live[0]);
			if (!incoming && evolutions != null
					&& (registered.get() || countUnauthenticated)) {
				evolutions.dialEnded(new ContactId(contactId),
						registered.get());
			}
		}
	}

	private static void wipe(ContactRootKeys keys) {
		keys.clear();
	}

	private static byte[] peekTag(BufferedInputStream in) throws IOException {
		in.mark(TAG_LENGTH);
		byte[] tag = new byte[TAG_LENGTH];
		int off = 0;
		while (off < TAG_LENGTH) {
			int r = in.read(tag, off, TAG_LENGTH - off);
			if (r == -1) throw new EOFException();
			off += r;
		}
		in.reset();
		return tag;
	}
}
