package org.zerionproject.transport;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.tor.TorWrapper;
import org.zerionproject.tor.TorWrapper.HiddenServiceProperties;
import org.zerionproject.tor.TorWakePolicy;
import org.zerionproject.tor.TorWrapper.Observer;
import org.zerionproject.tor.TorWrapper.TorState;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.Pair;
import org.zerionproject.core.api.data.BdfList;
import org.zerionproject.core.api.keyagreement.KeyAgreementListener;
import org.zerionproject.core.api.plugin.ConnectionHandler;
import org.zerionproject.core.api.plugin.OnionTargetListener;
import org.zerionproject.core.api.plugin.Plugin;
import org.zerionproject.core.api.plugin.PluginCallback;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.event.Event;
import org.zerionproject.core.api.event.EventBus;
import org.zerionproject.core.api.event.EventListener;
import org.zerionproject.core.api.plugin.event.TorBootstrapEvent;
import org.zerionproject.core.api.plugin.TorClockSkewStatus;
import org.zerionproject.core.api.plugin.event.TorClockSkewEvent;
import org.zerionproject.core.api.plugin.event.TorOnionPublishedEvent;
import org.zerionproject.core.api.plugin.PluginException;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.plugin.duplex.AbstractDuplexTransportConnection;
import org.zerionproject.core.api.plugin.duplex.DuplexPlugin;
import org.zerionproject.core.api.plugin.duplex.DuplexTransportConnection;
import org.zerionproject.core.api.properties.TransportProperties;
import org.zerionproject.core.api.rendezvous.KeyMaterialSource;
import org.zerionproject.core.api.rendezvous.RendezvousEndpoint;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.settings.event.SettingsUpdatedEvent;
import org.zerionproject.core.api.system.TaskScheduler;
import org.zerionproject.core.plugin.tor.B4OnionRotation;
import org.zerionproject.core.plugin.tor.ChannelOnionAdapter;
import org.zerionproject.core.plugin.tor.TorRendezvousCrypto;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.util.Collection;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

import javax.annotation.Nullable;
import javax.net.SocketFactory;

import static org.zerionproject.core.api.plugin.Plugin.State.ACTIVE;
import static org.zerionproject.core.api.plugin.Plugin.State.ENABLING;
import static org.zerionproject.core.api.plugin.Plugin.State.INACTIVE;
import static org.zerionproject.core.api.plugin.Plugin.State.STARTING_STOPPING;
import static org.zerionproject.core.api.plugin.TorConstants.HS_PRIVATE_KEY_V3;
import static org.zerionproject.core.api.plugin.TorConstants.PREF_ACCOUNT_MOVED;
import static org.zerionproject.core.api.plugin.TorConstants.PROP_ONION_V3;
import static org.zerionproject.core.plugin.tor.TorRendezvousCrypto.SEED_BYTES;
import static java.util.concurrent.TimeUnit.MILLISECONDS;
import static org.zerionproject.transport.EntryRelayHealth.UNANSWERED_MS;
import static org.zerionproject.core.util.IoUtils.tryToClose;

@NotNullByDefault
class ZtpDuplexPlugin implements DuplexPlugin, ChannelOnionAdapter,
		org.zerionproject.core.plugin.tor.InboxOnionAdapter,
		TorClockSkewStatus,
		org.zerionproject.core.api.plugin.TorEntryRelayStatus {

	static final int MAX_LATENCY = 30 * 1000;
	static final int MAX_IDLE_TIME = 30 * 1000;
	private static final int SOCKET_TIMEOUT_MS = 60 * 1000;
	private static final int REMOTE_ONION_PORT = 80;
	private static final Pattern ONION_V3 = Pattern.compile("[a-z2-7]{56}");

	private final Executor ioExecutor;
	private final Executor wakefulIoExecutor;
	private final TaskScheduler taskScheduler;
	private final SocketFactory socketFactory;
	private final TorWrapper tor;
	private final ZtpTorTransport transport;
	private final ZtpPoller poller;
	private final TorRendezvousCrypto torRendezvousCrypto;
	private final PluginCallback callback;
	private final B4OnionRotation b4OnionRotation;
	private final EventBus eventBus;
	private final TorOnionServiceControl onionServiceControl;
	private final java.util.Set<String> powInboxes =
			java.util.concurrent.ConcurrentHashMap.newKeySet();
	private final org.zerionproject.core.plugin.tor.auth
			.OnionClientAuthManagerImpl onionClientAuth;
	private final AtomicBoolean used = new AtomicBoolean(false);

	@Nullable
	private volatile State lastReportedState = null;
	private final ClockSkewTracker clockSkew = new ClockSkewTracker();
	private final EntryRelayHealth entryRelay =
			new EntryRelayHealth(this::reportEntryRelay);
	private volatile LongSupplier clock =
			() -> System.nanoTime() / 1_000_000L;
	@Nullable
	private final org.zerionproject.sync.ZppPacingPolicy pacingPolicy;
	@Nullable
	private final TorWakePolicy wakePolicy;
	final EventListener torSettingsListener = e -> {
		if (isTorSettingsChange(e)) {
			entryRelay.clear();
			Settings settings = ((SettingsUpdatedEvent) e).getSettings();
			applyCoverTraffic(settings);
			applyKeepAwake(settings);
			applyLinkKeeping(settings);
		}
	};

	ZtpDuplexPlugin(Executor ioExecutor, Executor wakefulIoExecutor,
			TaskScheduler taskScheduler, SocketFactory socketFactory,
			TorWrapper tor,
			ZtpTorTransport transport, ZtpPoller poller,
			TorRendezvousCrypto torRendezvousCrypto, PluginCallback callback,
			B4OnionRotation b4OnionRotation, EventBus eventBus,
			TorOnionServiceControl onionServiceControl,
			org.zerionproject.core.plugin.tor.auth.OnionClientAuthManagerImpl
					onionClientAuth) {
		this(ioExecutor, wakefulIoExecutor, taskScheduler, socketFactory, tor,
				transport, poller, torRendezvousCrypto, callback,
				b4OnionRotation, eventBus, onionServiceControl,
				onionClientAuth, null);
	}

	ZtpDuplexPlugin(Executor ioExecutor, Executor wakefulIoExecutor,
			TaskScheduler taskScheduler, SocketFactory socketFactory,
			TorWrapper tor,
			ZtpTorTransport transport, ZtpPoller poller,
			TorRendezvousCrypto torRendezvousCrypto, PluginCallback callback,
			B4OnionRotation b4OnionRotation, EventBus eventBus,
			TorOnionServiceControl onionServiceControl,
			org.zerionproject.core.plugin.tor.auth.OnionClientAuthManagerImpl
					onionClientAuth,
			@Nullable org.zerionproject.sync.ZppPacingPolicy pacingPolicy) {
		this(ioExecutor, wakefulIoExecutor, taskScheduler, socketFactory, tor,
				transport, poller, torRendezvousCrypto, callback,
				b4OnionRotation, eventBus, onionServiceControl,
				onionClientAuth, pacingPolicy, null);
	}

	ZtpDuplexPlugin(Executor ioExecutor, Executor wakefulIoExecutor,
			TaskScheduler taskScheduler, SocketFactory socketFactory,
			TorWrapper tor,
			ZtpTorTransport transport, ZtpPoller poller,
			TorRendezvousCrypto torRendezvousCrypto, PluginCallback callback,
			B4OnionRotation b4OnionRotation, EventBus eventBus,
			TorOnionServiceControl onionServiceControl,
			org.zerionproject.core.plugin.tor.auth.OnionClientAuthManagerImpl
					onionClientAuth,
			@Nullable org.zerionproject.sync.ZppPacingPolicy pacingPolicy,
			@Nullable TorWakePolicy wakePolicy) {
		this.pacingPolicy = pacingPolicy;
		this.wakePolicy = wakePolicy;
		this.eventBus = eventBus;
		this.onionServiceControl = onionServiceControl;
		this.onionClientAuth = onionClientAuth;
		this.ioExecutor = ioExecutor;
		this.wakefulIoExecutor = wakefulIoExecutor;
		this.taskScheduler = taskScheduler;
		this.socketFactory = socketFactory;
		this.tor = tor;
		this.transport = transport;
		this.poller = poller;
		this.torRendezvousCrypto = torRendezvousCrypto;
		this.callback = callback;
		this.b4OnionRotation = b4OnionRotation;
		tor.setObserver(new Observer() {

			@Override
			public void onState(TorState torState) {
				transport.onTorState(torState);
				State s = mapState(torState);
				if (s != lastReportedState) {
					lastReportedState = s;
					callback.pluginStateChanged(s);
					if (s == ACTIVE) poller.pollNow();
				}
			}

			@Override
			public void onBootstrapPercentage(int percentage) {
				if (percentage >= 100) clockSkew.clear();
				entryRelay.onBootstrap(percentage);
				eventBus.broadcast(new TorBootstrapEvent(percentage));
			}

			@Override
			public void onHsDescriptorUpload(String onion) {
				entryRelay.onAnswer(clock.getAsLong());
				if (!transport.publishedOnions().contains(onion)) return;
				clockSkew.clear();
				eventBus.broadcast(new TorOnionPublishedEvent(onion));
				ioExecutor.execute(() ->
						b4OnionRotation.onDescriptorUploaded(onion));
			}

			@Override
			public void onClockSkewDetected(long skewSeconds) {
				clockSkew.onSkew(skewSeconds);
				eventBus.broadcast(new TorClockSkewEvent(skewSeconds));
			}

			@Override
			public void onEntryRelayFailing() {
				entryRelay.onWarning(clock.getAsLong());
			}

			@Override
			public void onHsDirectoryRequest() {
				if (entryRelay.onRequest(clock.getAsLong())) {
					scheduleEntryRelayCheck();
				}
			}

			@Override
			public void onHsDirectoryAnswer() {
				entryRelay.onAnswer(clock.getAsLong());
			}

			@Override
			public void onRelayConnection(String fingerprint,
					boolean connected) {
				transport.onRelayConnection(fingerprint, connected);
			}
		});
	}

	private void scheduleEntryRelayCheck() {
		taskScheduler.schedule(
				() -> entryRelay.onRecheck(clock.getAsLong()),
				ioExecutor, UNANSWERED_MS, MILLISECONDS);
	}

	void setClock(LongSupplier clock) {
		this.clock = clock;
	}

	private static State mapState(TorState torState) {
		if (torState == TorState.NOT_STARTED ||
				torState == TorState.STARTING ||
				torState == TorState.STARTED ||
				torState == TorState.STOPPING ||
				torState == TorState.STOPPED) {
			return STARTING_STOPPING;
		}
		if (torState == TorState.CONNECTING) return ENABLING;
		if (torState == TorState.CONNECTED) return ACTIVE;
		return INACTIVE;
	}

	@Override
	public TransportId getId() {
		return TorConstants.ID;
	}

	@Override
	public long getMaxLatency() {
		return MAX_LATENCY;
	}

	@Override
	public int getMaxIdleTime() {
		return MAX_IDLE_TIME;
	}

	@Override
	public void start() throws PluginException {
		if (used.getAndSet(true)) throw new IllegalStateException();
		Settings settings = callback.getSettings();
		if (settings.getBoolean(PREF_ACCOUNT_MOVED, false)) {
			throw new PluginException();
		}
		applyCoverTraffic(settings);
		applyKeepAwake(settings);
		applyLinkKeeping(settings);
		@Nullable String privateKey = settings.get(HS_PRIVATE_KEY_V3);
		HiddenServiceProperties hs;
		try {
			hs = transport.start(privateKey);
		} catch (IOException e) {
			throw new PluginException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new PluginException();
		}
		if (privateKey == null) {
			Settings updated = new Settings();
			updated.put(HS_PRIVATE_KEY_V3, hs.privKey);
			callback.mergeSettings(updated);
		}
		TransportProperties props = new TransportProperties();
		props.put(PROP_ONION_V3, hs.onion);
		props.put(org.zerionproject.core.api.plugin.TorConstants
				.PROP_ONION_AUTH_SUPPORTED, String.valueOf(
				org.zerionproject.core.plugin.tor.auth.OnionAuthRecords
						.PROTOCOL_VERSION));
		callback.mergeLocalProperties(props);
		transport.setDialListener((contactId, onion) -> onionClientAuth
				.dialSucceeded(new ContactId(contactId), onion));
		transport.setTorReconfiguredListener(
				onionClientAuth::refeedCredentials);
		String authorizedTarget = transport.getAuthorizedTarget();
		org.zerionproject.core.plugin.tor.auth.OnionClientAuthManagerImpl
				.ProbeDialer dialer = new org.zerionproject.core.plugin.tor
				.auth.OnionClientAuthManagerImpl.ProbeDialer() {
			@Override
			public void dial(ContactId c) {
				poller.dialNow(c.getInt());
			}

			@Override
			public void repair(ContactId c) {
				if (onionClientAuth.getDialOnion(c) != null) {
					poller.dialFromEitherSide(c.getInt());
				}
			}

			@Override
			public void repairOpen(ContactId c) {
				if (onionClientAuth.getDialOnion(c) != null) {
					poller.dialOpenFromEitherSide(c.getInt());
				}
			}
		};
		onionClientAuth.attachTor(onionServiceControl, authorizedTarget,
				dialer);
		transport.setTorRestartedListener(() -> onionClientAuth.attachTor(
				onionServiceControl, authorizedTarget, dialer));
		String startupOnion = hs.onion;
		b4OnionRotation.bindAdapter(new B4OnionRotation.B4TorAdapter() {
			@Override
			public HiddenServiceProperties publishHiddenService(
					@Nullable String privKey) throws IOException {
				return transport.publishDedicatedService(privKey);
			}

			@Override
			public boolean isPublished(String onion) {
				return transport.publishedOnions().contains(onion);
			}

			@Override
			public String getStartupOnion() {
				return startupOnion;
			}

			@Override
			public void removeHiddenService(String onion) throws IOException {
				transport.removeHiddenService(onion);
			}

			@Override
			public void updateTorCurrentPrivKey(String newPrivKey) {
				Settings updated = new Settings();
				updated.put(HS_PRIVATE_KEY_V3, newPrivKey);
				callback.mergeSettings(updated);
			}

			@Override
			public void mergeTorLocalProperties(TransportProperties p) {
				callback.mergeLocalProperties(p);
			}

			@Override
			public boolean acceptsOpenInbound(ContactId c) {
				return onionClientAuth.acceptsInbound(c, false);
			}
		});
		try {
			b4OnionRotation.republishPendingOnion();
		} catch (DbException | RuntimeException ignored) {
		}
		b4OnionRotation.startPeriodicEvaluation();
		eventBus.addListener(torSettingsListener);
		poller.start();
	}

	@Override
	public void stop() throws PluginException {
		eventBus.removeListener(torSettingsListener);
		clockSkew.clear();
		entryRelay.clear();
		onionClientAuth.detachTor();
		transport.setTorRestartedListener(null);
		transport.setTorReconfiguredListener(null);
		transport.setDialListener(null);
		b4OnionRotation.shutdown();
		poller.stop();
		try {
			transport.stop();
		} catch (IOException e) {
			throw new PluginException(e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new PluginException();
		}
	}

	@Override
	public long getCurrentClockSkewSeconds() {
		return clockSkew.current();
	}

	@Override
	public boolean isEntryRelayFailing() {
		return entryRelay.isFailing();
	}

	@Override
	public boolean isUsingBridges() {
		return transport.isUsingBridges();
	}

	private void applyCoverTraffic(Settings settings) {
		boolean cover = settings.getBoolean(
				TorConstants.PREF_TOR_COVER_TRAFFIC,
				TorConstants.DEFAULT_PREF_TOR_COVER_TRAFFIC);
		org.zerionproject.sync.ZppPacingPolicy policy = pacingPolicy;
		if (policy != null) policy.setCoverTraffic(cover);
		transport.setReducedConnectionPadding(!cover);
	}

	private void applyLinkKeeping(Settings settings) {
		poller.setLinkKeepingMode(LinkKeepingPolicy.modeOf(settings));
	}

	private void applyKeepAwake(Settings settings) {
		TorWakePolicy policy = wakePolicy;
		if (policy != null) policy.setKeepAwake(wantsKeepAwake(settings));
	}

	static boolean wantsKeepAwake(Settings settings) {
		return settings.getBoolean(TorConstants.PREF_TOR_KEEP_AWAKE,
				TorConstants.DEFAULT_PREF_TOR_KEEP_AWAKE);
	}

	static boolean isTorSettingsChange(Event e) {
		return e instanceof SettingsUpdatedEvent
				&& TorConstants.ID.getString().equals(
				((SettingsUpdatedEvent) e).getNamespace());
	}

	private void reportEntryRelay(boolean failing) {
		eventBus.broadcast(new org.zerionproject.core.api.plugin.event
				.TorEntryRelayEvent(failing));
	}

	@Override
	public State getState() {
		return mapState(tor.getTorState());
	}

	@Override
	public int getReasonsDisabled() {
		return 0;
	}

	@Override
	public boolean shouldPoll() {
		return false;
	}

	@Override
	public int getPollingInterval() {
		return MAX_LATENCY;
	}

	@Override
	public void poll(Collection<Pair<TransportProperties, ConnectionHandler>>
			properties) {
		if (getState() != ACTIVE) return;
		for (Pair<TransportProperties, ConnectionHandler> p : properties) {
			wakefulIoExecutor.execute(() -> {
				DuplexTransportConnection d = createConnection(p.getFirst());
				if (d != null) p.getSecond().handleConnection(d);
			});
		}
	}

	@Override
	@Nullable
	public DuplexTransportConnection createConnection(TransportProperties p) {
		if (getState() != ACTIVE) return null;
		String onion = p.get(PROP_ONION_V3);
		if (onion == null || !ONION_V3.matcher(onion).matches()) return null;
		try {
			Socket s = socketFactory.createSocket(onion + ".onion",
					REMOTE_ONION_PORT);
			configureSocket(s);
			return new ZtpTransportConnection(this, s);
		} catch (IOException e) {
			return null;
		}
	}

	@Override
	public boolean supportsKeyAgreement() {
		return false;
	}

	@Override
	public KeyAgreementListener createKeyAgreementListener(
			byte[] localCommitment) {
		throw new UnsupportedOperationException();
	}

	@Override
	public DuplexTransportConnection createKeyAgreementConnection(
			byte[] remoteCommitment, BdfList descriptor) {
		throw new UnsupportedOperationException();
	}

	@Override
	public boolean supportsRendezvous() {
		return true;
	}

	@Override
	@Nullable
	public RendezvousEndpoint createRendezvousEndpoint(KeyMaterialSource k,
			boolean alice, ConnectionHandler incoming) {
		byte[] aliceSeed = k.getKeyMaterial(SEED_BYTES);
		byte[] bobSeed = k.getKeyMaterial(SEED_BYTES);
		byte[] localSeed = alice ? aliceSeed : bobSeed;
		byte[] remoteSeed = alice ? bobSeed : aliceSeed;
		String blob = torRendezvousCrypto.getPrivateKeyBlob(localSeed);
		String localOnion = torRendezvousCrypto.getOnion(localSeed);
		String remoteOnion = torRendezvousCrypto.getOnion(remoteSeed);
		TransportProperties remoteProperties = new TransportProperties();
		remoteProperties.put(PROP_ONION_V3, remoteOnion);
		try {
			OnionTargetListener ss = transport.openServiceListener();
			try {
				transport.publishHiddenService(ss.getTorTarget(),
						REMOTE_ONION_PORT, blob);
			} catch (IOException | RuntimeException e) {
				tryToClose(ss);
				return null;
			}
			ioExecutor.execute(() -> {
				while (true) {
					Socket s;
					try {
						s = ss.accept();
					} catch (IOException e) {
						return;
					}
					try {
						configureSocket(s);
						incoming.handleConnection(
								new ZtpTransportConnection(this, s));
					} catch (IOException e) {
						tryToClose(s);
					}
				}
			});
			return new RendezvousEndpoint() {

				@Override
				public TransportProperties getRemoteTransportProperties() {
					return remoteProperties;
				}

				@Override
				public void close() throws IOException {
					try {
						transport.removeHiddenService(localOnion);
					} finally {
						tryToClose(ss);
					}
				}
			};
		} catch (IOException e) {
			return null;
		}
	}

	@Override
	@Nullable
	public RendezvousEndpoint createDialOnlyRendezvousEndpoint(
			KeyMaterialSource k, boolean alice) {
		byte[] aliceSeed = k.getKeyMaterial(SEED_BYTES);
		byte[] bobSeed = k.getKeyMaterial(SEED_BYTES);
		byte[] remoteSeed = alice ? bobSeed : aliceSeed;
		String remoteOnion = torRendezvousCrypto.getOnion(remoteSeed);
		java.util.Arrays.fill(aliceSeed, (byte) 0);
		java.util.Arrays.fill(bobSeed, (byte) 0);
		TransportProperties remoteProperties = new TransportProperties();
		remoteProperties.put(PROP_ONION_V3, remoteOnion);
		return new RendezvousEndpoint() {

			@Override
			public TransportProperties getRemoteTransportProperties() {
				return remoteProperties;
			}

			@Override
			public void close() {
			}
		};
	}

	@Override
	public ChannelOnionHandle publishChannelOnion(String target,
			@Nullable String privateKey) throws IOException {
		HiddenServiceProperties hs = transport.publishHiddenService(target,
				REMOTE_ONION_PORT, privateKey);
		return new ChannelOnionHandle(hs.onion, hs.privKey);
	}

	@Override
	public OnionTargetListener openOnionTarget() throws IOException {
		return transport.openServiceListener();
	}

	@Override
	public void removeChannelOnion(String onion) throws IOException {
		transport.removeHiddenService(onion);
	}

	@Override
	public boolean isConnected() {
		return getState() == ACTIVE;
	}

	@Override
	public String publishInboxOnion(String target, String privateKeyBlob,
			byte[] clientAuthPublicKey) throws IOException {
		if (getState() != ACTIVE) throw new IOException("Tor not connected");
		TorOnionServiceControl.InboxPublished p =
				onionServiceControl.publishInbox(privateKeyBlob, target,
						REMOTE_ONION_PORT, clientAuthPublicKey);
		if (p.powProtected) powInboxes.add(p.onion);
		else powInboxes.remove(p.onion);
		return p.onion;
	}

	@Override
	public void removeInboxOnion(String onion) throws IOException {
		powInboxes.remove(onion);
		onionServiceControl.remove(onion);
	}

	@Override
	public boolean isInboxPowProtected(String onion) {
		return powInboxes.contains(onion);
	}

	@Override
	public Socket connectToInbox(String onion, byte[] clientAuthPrivateKey)
			throws IOException {
		if (getState() != ACTIVE) throw new IOException("Tor not connected");
		if (!ONION_V3.matcher(onion).matches()) {
			throw new IOException("Not an onion");
		}
		onionServiceControl.addClientKey(onion, clientAuthPrivateKey);
		Socket s = socketFactory.createSocket(onion + ".onion",
				REMOTE_ONION_PORT);
		configureSocket(s);
		return s;
	}

	@Override
	public void forgetInboxClientKey(String onion) throws IOException {
		onionServiceControl.removeClientKey(onion);
	}

	private static void configureSocket(Socket s) throws IOException {
		s.setSoTimeout(SOCKET_TIMEOUT_MS);
		try {
			s.setTcpNoDelay(true);
		} catch (java.net.SocketException ignored) {
		}
	}

	private static class ZtpTransportConnection
			extends AbstractDuplexTransportConnection {

		private final Socket socket;

		private ZtpTransportConnection(Plugin plugin, Socket socket) {
			super(plugin);
			this.socket = socket;
		}

		@Override
		protected InputStream getInputStream() throws IOException {
			return org.zerionproject.core.util.IoUtils.getInputStream(socket);
		}

		@Override
		protected OutputStream getOutputStream() throws IOException {
			return org.zerionproject.core.util.IoUtils.getOutputStream(socket);
		}

		@Override
		protected void closeConnection(boolean exception) throws IOException {
			socket.close();
		}
	}
}
