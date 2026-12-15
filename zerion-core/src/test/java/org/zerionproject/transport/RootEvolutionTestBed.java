package org.zerionproject.transport;

import org.zerionproject.core.api.FormatException;
import org.zerionproject.core.api.connection.ConnectionRegistry;
import org.zerionproject.core.api.connection.InterruptibleConnection;
import org.zerionproject.core.api.contact.ContactId;
import org.zerionproject.core.api.contact.PendingContactId;
import org.zerionproject.core.api.crypto.CryptoComponent;
import org.zerionproject.core.api.crypto.SecretKey;
import org.zerionproject.core.api.crypto.pcs.MlKemProvider;
import org.zerionproject.core.api.crypto.pcs.Mode3FullRatchet;
import org.zerionproject.core.api.crypto.pcs.PcsRatchet;
import org.zerionproject.core.api.plugin.TorConstants;
import org.zerionproject.core.api.plugin.TransportId;
import org.zerionproject.core.api.settings.Settings;
import org.zerionproject.core.api.sync.Priority;
import org.zerionproject.core.crypto.AuthenticatedCipher;
import org.zerionproject.core.crypto.XSalsa20Poly1305AuthenticatedCipher;
import org.zerionproject.core.test.PermissiveOnionClientAuth;
import org.zerionproject.core.test.TestSecureRandomProvider;
import org.zerionproject.crypto.ZwfTagRecogniser;
import org.zerionproject.message.ZmmConstants;
import org.zerionproject.message.ZmmRecord;
import org.zerionproject.sync.ZppConnectionRegistry;
import org.zerionproject.sync.ZppConnectionRunnerImpl;
import org.zerionproject.sync.ZppRecordSink;
import org.zerionproject.sync.ZppSendScheduler;
import org.zerionproject.wire.StreamCounterStore;
import org.zerionproject.wire.ZwfStreamCounter;

import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import javax.annotation.Nullable;

import static org.zerionproject.wire.ZwfConstants.REPLAY_WINDOW_SIZE;

final class RootEvolutionTestBed {

	final CryptoComponent crypto;
	final PcsRatchet ratchet;
	final Mode3FullRatchet mode3FullRatchet;
	final MlKemProvider mlKem;
	final ZwfSessionFactory sessionFactory;
	final AtomicLong clock = new AtomicLong(1_000_000_000L);

	RootEvolutionTestBed() throws Exception {
		Class<?> cryptoImplClass = Class.forName(
				"org.zerionproject.core.crypto.CryptoComponentImpl");
		Constructor<?> cc = cryptoImplClass.getDeclaredConstructor(
				Class.forName(
						"org.zerionproject.core.api.system.SecureRandomProvider"),
				Class.forName(
						"org.zerionproject.core.crypto.PasswordBasedKdf"));
		cc.setAccessible(true);
		crypto = (CryptoComponent) cc.newInstance(
				new TestSecureRandomProvider(), null);
		Class<?> ratchetClass = Class.forName(
				"org.zerionproject.core.crypto.pcs.PcsRatchetImpl");
		Constructor<?> rc = ratchetClass.getDeclaredConstructors()[0];
		rc.setAccessible(true);
		Object[] ratchetArgs = new Object[rc.getParameterCount()];
		ratchetArgs[0] = crypto;
		ratchet = (PcsRatchet) rc.newInstance(ratchetArgs);
		Class<?> providerImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.MlKemProviderImpl");
		Constructor<?> providerCtor = providerImpl.getDeclaredConstructor(
				java.security.SecureRandom.class);
		providerCtor.setAccessible(true);
		mlKem = (MlKemProvider) providerCtor.newInstance(
				crypto.getSecureRandom());
		Class<?> m3fImpl = Class.forName(
				"org.zerionproject.core.crypto.pcs.Mode3FullRatchetImpl");
		Constructor<?> m3fCtor = m3fImpl.getDeclaredConstructor(
				CryptoComponent.class, MlKemProvider.class);
		m3fCtor.setAccessible(true);
		mode3FullRatchet = (Mode3FullRatchet) m3fCtor.newInstance(crypto,
				mlKem);
		sessionFactory = new ZwfSessionFactory(crypto, mode3FullRatchet);
	}

	SecretKey randomKey() {
		byte[] b = new byte[SecretKey.LENGTH];
		crypto.getSecureRandom().nextBytes(b);
		return new SecretKey(b);
	}

	void passTime() {
		clock.addAndGet(RootEvolutionManager.MIN_EVOLUTION_INTERVAL_MS + 1);
	}

	static final class MemRootKeyStore extends RootKeyStore {

		private final Map<Integer, long[]> epochs = new HashMap<>();
		private final Map<Integer, byte[]> current = new HashMap<>();
		private final Map<Integer, byte[]> pending = new HashMap<>();
		private final Map<Integer, byte[]> pendingConfirmKeys =
				new HashMap<>();
		private final Map<Integer, byte[]> pendingIdKeys = new HashMap<>();
		private final Map<Integer, Boolean> confirmed = new HashMap<>();
		private final java.util.Set<Integer> removed =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		volatile boolean paused = false;
		final AtomicInteger pendingStores = new AtomicInteger();

		@SuppressWarnings("ConstantConditions")
		MemRootKeyStore() {
			super(null);
		}

		synchronized void put(ContactId c, ContactRootKeys keys) {
			removed.remove(c.getInt());
			epochs.put(c.getInt(), new long[] {keys.getEpoch()});
			current.put(c.getInt(), keys.getCurrent().getBytes().clone());
			SecretKey p = keys.getPending();
			if (p == null) pending.remove(c.getInt());
			else pending.put(c.getInt(), p.getBytes().clone());
			SecretKey pc = keys.getPendingConfirmKey();
			if (pc == null) pendingConfirmKeys.remove(c.getInt());
			else pendingConfirmKeys.put(c.getInt(), pc.getBytes().clone());
			SecretKey pi = keys.getPendingIdKey();
			if (pi == null) pendingIdKeys.remove(c.getInt());
			else pendingIdKeys.put(c.getInt(), pi.getBytes().clone());
			confirmed.put(c.getInt(), keys.isPendingConfirmed());
		}

		synchronized void remove(ContactId c) {
			int id = c.getInt();
			epochs.remove(id);
			current.remove(id);
			pending.remove(id);
			pendingConfirmKeys.remove(id);
			pendingIdKeys.remove(id);
			confirmed.remove(id);
			outOfSync.remove(id);
			enforcing.remove(id);
			evolving.remove(id);
			evolvedAt.remove(id);
			stalls.remove(id);
			notRenewing.remove(id);
			updateRequired.remove(id);
			progressSettings.remove(id);
			ratchetStalled.remove(id);
			removed.add(id);
		}

		private final Map<Integer, Settings> progressSettings =
				new java.util.concurrent.ConcurrentHashMap<>();
		private final java.util.Set<Integer> ratchetStalled =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		final AtomicInteger ratchetStalledRaised = new AtomicInteger();

		@Override
		public synchronized KeyProgress progress(ContactId c) {
			int id = c.getInt();
			Settings s = new Settings();
			Settings saved = progressSettings.get(id);
			if (saved != null) s.putAll(saved);
			s.putLong(EVOLVED_AT_KEY_PREFIX + id, evolvedAt(c));
			long[] st = stalls(c);
			s.putInt(STALLS_KEY_PREFIX + id, (int) st[0]);
			s.putLong(STALLED_SINCE_KEY_PREFIX + id, st[1]);
			s.putBoolean(OUT_OF_SYNC_KEY_PREFIX + id, isOutOfSync(c));
			s.putBoolean(NOT_RENEWING_KEY_PREFIX + id, isNotRenewing(c));
			s.putBoolean(KeyProgress.RATCHET_STALLED_KEY_PREFIX + id,
					isRatchetStalled(c));
			return KeyProgress.read(s, id);
		}

		final Map<Integer, Long> generations =
				new java.util.concurrent.ConcurrentHashMap<>();

		@Override
		public long progressGeneration(ContactId c) {
			Long g = generations.get(c.getInt());
			return g == null ? 0 : g;
		}

		synchronized void forgetProgress(ContactId c) {
			progressSettings.remove(c.getInt());
			ratchetStalled.remove(c.getInt());
			notRenewing.remove(c.getInt());
			generations.put(c.getInt(), progressGeneration(c) + 1);
		}

		@Override
		@Nullable
		synchronized KeyProgress.Change updateProgress(ContactId c,
				long generation,
				java.util.function.UnaryOperator<KeyProgress> step) {
			if (removed.contains(c.getInt())) return null;
			if (generation != KeyProgress.ANY_GENERATION
					&& generation != progressGeneration(c)) {
				return null;
			}
			KeyProgress p = progress(c);
			KeyProgress next = step.apply(p);
			Settings s = new Settings();
			next.writeProgress(s, c.getInt());
			progressSettings.put(c.getInt(), s);
			if (next.isNotRenewing() != p.isNotRenewing()) {
				markNotRenewing(c, next.isNotRenewing());
			}
			if (next.isRatchetStalled() != p.isRatchetStalled()) {
				markRatchetStalled(c, next.isRatchetStalled());
			}
			return new KeyProgress.Change(p, next);
		}

		void markRatchetStalled(ContactId c, boolean flag) {
			if (flag) {
				if (ratchetStalled.add(c.getInt())) {
					ratchetStalledRaised.incrementAndGet();
				}
			} else {
				ratchetStalled.remove(c.getInt());
			}
		}

		@Override
		public boolean isRatchetStalled(ContactId c) {
			return ratchetStalled.contains(c.getInt());
		}

		@Override
		public boolean hasContact(ContactId c) {
			return !removed.contains(c.getInt());
		}

		@Override
		@Nullable
		public synchronized ContactRootKeys load(ContactId c) {
			long[] e = epochs.get(c.getInt());
			if (e == null) return null;
			byte[] p = pending.get(c.getInt());
			byte[] pc = p == null ? null : pendingConfirmKeys.get(c.getInt());
			byte[] pi = p == null ? null : pendingIdKeys.get(c.getInt());
			return new ContactRootKeys(e[0],
					new SecretKey(current.get(c.getInt()).clone()),
					p == null ? null : new SecretKey(p.clone()),
					pc == null ? null : new SecretKey(pc.clone()),
					pi == null ? null : new SecretKey(pi.clone()),
					Boolean.TRUE.equals(confirmed.get(c.getInt())));
		}

		@Override
		public boolean storePending(ContactId c, long fromEpoch,
				SecretKey key, @Nullable SecretKey confirmKey,
				@Nullable SecretKey idKey, boolean conf) {
			if ((confirmKey == null) != (idKey == null)) {
				throw new IllegalArgumentException();
			}
			synchronized (this) {
				long[] e = epochs.get(c.getInt());
				if (e == null || e[0] != fromEpoch) return false;
				pending.put(c.getInt(), key.getBytes().clone());
				if (confirmKey == null) pendingConfirmKeys.remove(c.getInt());
				else pendingConfirmKeys.put(c.getInt(),
						confirmKey.getBytes().clone());
				if (idKey == null) pendingIdKeys.remove(c.getInt());
				else pendingIdKeys.put(c.getInt(), idKey.getBytes().clone());
				confirmed.put(c.getInt(), conf);
				pendingStores.incrementAndGet();
			}
			notifyChanged(c);
			return true;
		}

		@Override
		public boolean discardPending(ContactId c, long fromEpoch) {
			synchronized (this) {
				long[] e = epochs.get(c.getInt());
				if (e == null || e[0] != fromEpoch) return false;
				if (pending.remove(c.getInt()) == null) return false;
				pendingConfirmKeys.remove(c.getInt());
				pendingIdKeys.remove(c.getInt());
				confirmed.put(c.getInt(), false);
			}
			notifyChanged(c);
			return true;
		}

		@Override
		public boolean promote(ContactId c, long fromEpoch) {
			synchronized (this) {
				long[] e = epochs.get(c.getInt());
				if (e == null || e[0] != fromEpoch) return false;
				byte[] p = pending.remove(c.getInt());
				if (p == null) return false;
				pendingConfirmKeys.remove(c.getInt());
				pendingIdKeys.remove(c.getInt());
				e[0] = fromEpoch + 1;
				current.put(c.getInt(), p);
				confirmed.put(c.getInt(), false);
			}
			notifyChanged(c);
			return true;
		}

		@Override
		public boolean isPaused(long now) {
			return paused;
		}

		private final java.util.Set<Integer> outOfSync =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		private final java.util.Set<Integer> enforcing =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		private final Map<Integer, Long> evolvedAt =
				new java.util.concurrent.ConcurrentHashMap<>();

		@Override
		public boolean peerEnforces(ContactId c) {
			return enforcing.contains(c.getInt());
		}

		@Override
		public boolean peerRecordedAsEnforcing(ContactId c) {
			return enforcing.contains(c.getInt());
		}

		@Override
		public void setPeerEnforces(ContactId c, boolean enforces) {
			if (enforces) enforcing.add(c.getInt());
			else enforcing.remove(c.getInt());
		}

		private final java.util.Set<Integer> evolving =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		volatile boolean snapshotting = false;

		@Override
		public boolean peerEvolves(ContactId c) {
			return evolving.contains(c.getInt());
		}

		@Override
		public void setPeerEvolves(ContactId c) {
			evolving.add(c.getInt());
		}

		@Override
		public boolean isSnapshotting() {
			return snapshotting;
		}

		@Override
		public long evolvedAt(ContactId c) {
			Long at = evolvedAt.get(c.getInt());
			return at == null ? 0 : at;
		}

		@Override
		public void markOutOfSync(ContactId c, boolean flag) {
			if (flag) outOfSync.add(c.getInt());
			else outOfSync.remove(c.getInt());
		}

		@Override
		public boolean isOutOfSync(ContactId c) {
			return outOfSync.contains(c.getInt());
		}

		private final Map<Integer, long[]> stalls =
				new java.util.concurrent.ConcurrentHashMap<>();
		private final java.util.Set<Integer> notRenewing =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		final AtomicInteger notRenewingRaised = new AtomicInteger();

		@Override
		public long[] stalls(ContactId c) {
			long[] s = stalls.get(c.getInt());
			return s == null ? new long[] {0, 0} : s.clone();
		}

		@Override
		public void setStalls(ContactId c, int count, long since) {
			stalls.put(c.getInt(), new long[] {count, since});
		}

		@Override
		public void markNotRenewing(ContactId c, boolean flag) {
			if (flag) {
				notRenewingRaised.incrementAndGet();
				notRenewing.add(c.getInt());
			} else {
				notRenewing.remove(c.getInt());
			}
		}

		@Override
		public boolean isNotRenewing(ContactId c) {
			return notRenewing.contains(c.getInt());
		}

		private final java.util.Set<Integer> updateRequired =
				java.util.concurrent.ConcurrentHashMap.newKeySet();
		final AtomicInteger updateRequiredRaised = new AtomicInteger();

		@Override
		public void markUpdateRequired(ContactId c, boolean flag) {
			if (flag) {
				if (updateRequired.add(c.getInt())) {
					updateRequiredRaised.incrementAndGet();
				}
			} else {
				updateRequired.remove(c.getInt());
			}
		}

		@Override
		public boolean isUpdateRequired(ContactId c) {
			return updateRequired.contains(c.getInt());
		}

		@Override
		public void renewed(ContactId c, long at) {
			evolvedAt.put(c.getInt(), at);
			stalls.remove(c.getInt());
			notRenewing.remove(c.getInt());
			outOfSync.remove(c.getInt());
		}
	}

	static final class Cut {
		final String device;
		final byte kind;
		volatile boolean fired = false;

		Cut(String device, byte kind) {
			this.device = device;
			this.kind = kind;
		}
	}

	static final class Hold {
		final byte kind;
		volatile boolean caught = false;
		@Nullable
		private volatile Runnable deliver;

		Hold(byte kind) {
			this.kind = kind;
		}

		void release() {
			Runnable d = deliver;
			deliver = null;
			if (d != null) d.run();
		}
	}

	static final class Gate {
		final byte kind;
		final java.util.concurrent.CountDownLatch reached =
				new java.util.concurrent.CountDownLatch(1);
		final java.util.concurrent.CountDownLatch open =
				new java.util.concurrent.CountDownLatch(1);

		Gate(byte kind) {
			this.kind = kind;
		}

		boolean awaitReached(long ms) throws InterruptedException {
			return reached.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS);
		}
	}

	final class Device {

		final String name;
		final int peerId;
		final boolean alice;
		final MemRootKeyStore store = new MemRootKeyStore();
		final ZwfStreamCounter counter;
		final ZwfTagRecogniser recogniser;
		final List<String> received =
				Collections.synchronizedList(new ArrayList<>());
		final AtomicInteger connections = new AtomicInteger();
		final AtomicInteger authenticatedStreams = new AtomicInteger();
		@Nullable
		volatile Cut cut;
		@Nullable
		volatile Runnable cutAction;
		@Nullable
		volatile Hold hold;
		volatile byte withheld = 0;
		@Nullable
		volatile java.util.function.UnaryOperator<byte[]> rewrite;
		@Nullable
		volatile Gate gate;
		final List<Byte> receivedKinds =
				Collections.synchronizedList(new ArrayList<>());
		final List<Byte> handledKinds =
				Collections.synchronizedList(new ArrayList<>());
		final List<byte[]> receivedRecords =
				Collections.synchronizedList(new ArrayList<>());
		final ZtpConnectionHandlerImpl handler;
		final Provider provider;
		@Nullable
		final RootEvolutionManager evolutions;

		Device(String name, int peerId, boolean alice, ContactRootKeys keys,
				boolean evolves) {
			this(name, peerId, alice, keys, evolves, null);
		}

		Device(String name, int peerId, boolean alice, ContactRootKeys keys,
				boolean evolves, @Nullable RootEvolutionManager manager) {
			this(name, peerId, alice, keys, evolves, manager, null);
		}

		Device(String name, int peerId, boolean alice, ContactRootKeys keys,
				boolean evolves, @Nullable RootEvolutionManager manager,
				@Nullable RootEvolutionManager.PeerIdentity identity) {
			this.name = name;
			this.peerId = peerId;
			this.alice = alice;
			store.put(new ContactId(peerId), keys);
			counter = new ZwfStreamCounter(new MemCounterStore());
			recogniser = new ZwfTagRecogniser(crypto, REPLAY_WINDOW_SIZE);
			provider = new Provider();
			store.addListener(provider);
			provider.register();
			ZtpConnectionEstablisher establisher = new ZtpConnectionEstablisher(
					crypto, ratchet, mode3FullRatchet, sessionFactory, counter,
					cipherFactory());
			evolutions = manager != null ? manager
					: evolves ? new CuttingManager(this, identity) : null;
			handler = new ZtpConnectionHandlerImpl(establisher, provider,
					new ZppConnectionRunnerImpl(new Sink(), new Registry(), 5),
					noOpConnectionRegistry(), new PermissiveOnionClientAuth(),
					evolutions);
		}

		ContactRootKeys keys() {
			ContactRootKeys k = store.load(new ContactId(peerId));
			if (k == null) throw new AssertionError();
			return k;
		}

		void resetKeys(ContactRootKeys keys) {
			store.put(new ContactId(peerId), keys);
			provider.register();
		}

		final class Provider implements ZtpSessionProvider,
				RootKeyStore.Listener {

			void register() {
				ContactRootKeys keys = store.load(new ContactId(peerId));
				if (keys == null) {
					recogniser.remove(peerId);
					return;
				}
				Map<Long, SecretKey> tagKeys = new LinkedHashMap<>();
				for (long e : new long[] {keys.getEpoch(),
						keys.getPendingEpoch()}) {
					SecretKey root = keys.getKey(e);
					if (root != null) {
						tagKeys.put(e,
								sessionFactory.deriveRecvTagKey(root, e, alice));
					}
				}
				recogniser.register(peerId, tagKeys,
						counter.currentRecvHighWater(peerId));
			}

			@Override
			public void rootKeysChanged(ContactId c) {
				register();
			}

			@Override
			public int recogniseIncoming(byte[] tag) {
				ZwfTagRecogniser.Match m = recogniser.recognise(tag);
				return m == null ? -1 : m.contactId;
			}

			@Override
			@Nullable
			public StoredContactSession getStoredSession(int contactId) {
				ContactRootKeys keys = store.load(new ContactId(contactId));
				if (keys == null) return null;
				return new StoredContactSession(keys, alice,
						counter.generation(contactId));
			}

			@Override
			public void sessionClosed(int contactId) {
				recogniser.advanceTo(contactId,
						counter.currentRecvHighWater(contactId));
			}
		}

		final class Registry implements ZppConnectionRegistry {
			@Override
			public void onConnectionOpened(int contactId,
					ZppSendScheduler scheduler, int maxRecordBytes) {
				int n = connections.incrementAndGet();
				scheduler.enqueueRecord(ZmmRecord.encode(
						ZmmConstants.TYPE_SYNC, (name + "-" + n)
								.getBytes(StandardCharsets.UTF_8)), true);
			}

			@Override
			public void onConnectionClosed(int contactId,
					ZppSendScheduler scheduler) {
			}
		}

		final class Sink implements ZppRecordSink {
			@Override
			public void deliver(int contactId, long sessionId, int type,
					byte[] payload) {
				if (type == ZmmConstants.TYPE_SYNC) {
					received.add(new String(payload, StandardCharsets.UTF_8));
				}
			}

			@Override
			public void onDisconnected(int contactId, long sessionId) {
			}
		}
	}

	final class CuttingManager extends RootEvolutionManager {

		private final Device device;

		CuttingManager(Device device) {
			this(device, null);
		}

		CuttingManager(Device device,
				@Nullable RootEvolutionManager.PeerIdentity identity) {
			super(device.store, crypto, mlKem, clock::get,
					identity != null ? identity : noIdentity());
			this.device = device;
		}

		@Override
		public ZwfControlHandler newEvolution(ContactId c, boolean alice) {
			ZwfControlHandler inner = super.newEvolution(c, alice);
			return new ZwfControlHandler() {
				@Override
				public void start(Sender sender) {
					inner.start(new Sender() {
						@Override
						public void send(byte[] sent) {
							byte[] payload = rewritten(sent);
							if (payload[1] == device.withheld) return;
							Cut cut = device.cut;
							if (cut != null && !cut.fired
									&& payload[1] == cut.kind) {
								cut.fired = true;
								Runnable a = device.cutAction;
								if (a != null) a.run();
								return;
							}
							Hold hold = device.hold;
							if (hold != null && !hold.caught
									&& payload[1] == hold.kind) {
								hold.caught = true;
								hold.deliver = () -> sender.send(payload);
								return;
							}
							sender.send(payload);
						}

						@Override
						public void sendWhenDue(Supplier<byte[]> builder) {
							sender.sendWhenDue(() -> {
								byte[] built = builder.get();
								if (built == null) return null;
								byte[] payload = rewritten(built);
								if (payload[1] == device.withheld) return null;
								Cut cut = device.cut;
								if (cut != null && !cut.fired
										&& payload[1] == cut.kind) {
									cut.fired = true;
									Runnable a = device.cutAction;
									if (a != null) a.run();
									return null;
								}
								Hold hold = device.hold;
								if (hold != null && !hold.caught
										&& payload[1] == hold.kind) {
									hold.caught = true;
									return null;
								}
								return payload;
							});
						}

						@Override
						public void close() {
							sender.close();
						}

						@Override
						public void released() {
							sender.released();
						}
					});
				}

				@Override
				public boolean holdsUserRecords() {
					return inner.holdsUserRecords();
				}

				@Override
				public boolean acceptsUserRecords() {
					return inner.acceptsUserRecords();
				}

				@Override
				public void onRecord(byte[] payload) {
					if (payload.length > 1) {
						device.receivedKinds.add(payload[1]);
						device.receivedRecords.add(payload.clone());
						Gate g = device.gate;
						if (g != null && payload[1] == g.kind) {
							g.reached.countDown();
							try {
								g.open.await();
							} catch (InterruptedException e) {
								Thread.currentThread().interrupt();
							}
						}
					}
					inner.onRecord(payload);
					if (payload.length > 1) device.handledKinds.add(payload[1]);
				}

				@Override
				public void onPeerStreamAuthenticated(long epoch) {
					inner.onPeerStreamAuthenticated(epoch);
					device.authenticatedStreams.incrementAndGet();
				}

				@Override
				public void closingAsRedundant() {
					inner.closingAsRedundant();
				}

				@Override
				public void onFrameAccepted(boolean underOlderKey,
						boolean ownStepAcknowledged, long framesSentAhead,
						boolean atKeyPairLimit) {
					inner.onFrameAccepted(underOlderKey, ownStepAcknowledged,
							framesSentAhead, atKeyPairLimit);
				}

				@Override
				public void onPeerKeyAdopted() {
					inner.onPeerKeyAdopted();
				}

				@Override
				public void close() {
					inner.close();
				}
			};
		}

		private byte[] rewritten(byte[] payload) {
			java.util.function.UnaryOperator<byte[]> r = device.rewrite;
			return r == null ? payload : r.apply(payload.clone());
		}
	}

	static final class ReplayingManager extends RootEvolutionManager {

		volatile long epoch = 0;

		ReplayingManager(RootEvolutionTestBed bed) {
			super(new MemRootKeyStore(), bed.crypto, bed.mlKem, bed.clock::get);
		}

		@Override
		public ZwfControlHandler newEvolution(ContactId c, boolean alice) {
			return new ZwfControlHandler() {
				@Override
				public void start(Sender sender) {
					sender.send(RootEvolutionRecord.hello(epoch,
							new byte[RootEvolutionRecord.MAC_LENGTH],
							RootEvolutionRecord.FLAG_SEPARATED_EVOLUTION));
				}

				@Override
				public void onRecord(byte[] payload) {
				}

				@Override
				public void onPeerStreamAuthenticated(long epoch) {
				}

				@Override
				public void close() {
				}
			};
		}
	}

	static RootEvolutionManager.PeerIdentity noIdentity() {
		return new RootEvolutionManager.PeerIdentity() {
			@Override
			public boolean knowsPeerKey(ContactId c) {
				return true;
			}

			@Override
			@Nullable
			public byte[][] ownKeyAndSignature() {
				return null;
			}

			@Override
			public void learnPeerKey(ContactId c, byte[] mlDsaKey,
					byte[] signature) {
			}
		};
	}

	static final class Outcome {
		@Nullable
		volatile Throwable dialerError;
		@Nullable
		volatile Throwable acceptorError;
		volatile boolean acceptorSawData;
	}

	final class Live {
		final Device dialer;
		final Device acceptor;
		final Outcome outcome = new Outcome();
		private final Runnable close;
		private final Thread d;
		private final Thread a;

		Live(Device dialer, Device acceptor) throws IOException {
			this.dialer = dialer;
			this.acceptor = acceptor;
			PipedOutputStream dialerOut = new PipedOutputStream();
			PipedInputStream acceptorIn =
					new PipedInputStream(dialerOut, 1 << 20);
			PipedOutputStream acceptorOut = new PipedOutputStream();
			PipedInputStream dialerIn =
					new PipedInputStream(acceptorOut, 1 << 20);
			close = () -> {
				closeQuietly(dialerOut);
				closeQuietly(acceptorOut);
				closeQuietly(dialerIn);
				closeQuietly(acceptorIn);
			};
			d = new Thread(() -> {
				try {
					dialer.handler.handleOutgoing(TorConstants.ID,
							dialer.peerId, dialerIn, flushing(dialerOut));
				} catch (Throwable t) {
					outcome.dialerError = t;
				}
			});
			a = new Thread(() -> {
				try {
					acceptor.handler.handleIncoming(TorConstants.ID,
							acceptorIn, flushing(acceptorOut));
				} catch (Throwable t) {
					outcome.acceptorError = t;
				}
			});
			d.start();
			a.start();
		}

		boolean isOpen() {
			return d.isAlive() && a.isAlive();
		}

		boolean await(BooleanSupplier done, long ms)
				throws InterruptedException {
			long deadline = System.currentTimeMillis() + ms;
			while (System.currentTimeMillis() < deadline && isOpen()) {
				if (done.getAsBoolean()) return true;
				Thread.sleep(10);
			}
			return done.getAsBoolean();
		}

		void close() throws InterruptedException {
			close.run();
			d.join(10_000);
			a.join(10_000);
			if (d.isAlive() || a.isAlive()) throw new AssertionError("hung");
		}
	}

	Outcome connect(Device dialer, Device acceptor, BooleanSupplier done)
			throws Exception {
		PipedOutputStream dialerOut = new PipedOutputStream();
		PipedInputStream acceptorIn = new PipedInputStream(dialerOut, 1 << 20);
		PipedOutputStream acceptorOut = new PipedOutputStream();
		PipedInputStream dialerIn = new PipedInputStream(acceptorOut, 1 << 20);
		Runnable close = () -> {
			closeQuietly(dialerOut);
			closeQuietly(acceptorOut);
			closeQuietly(dialerIn);
			closeQuietly(acceptorIn);
		};
		dialer.cutAction = close;
		acceptor.cutAction = close;
		Outcome o = new Outcome();
		Thread d = new Thread(() -> {
			try {
				dialer.handler.handleOutgoing(TorConstants.ID, dialer.peerId,
						dialerIn, flushing(dialerOut));
			} catch (Throwable t) {
				o.dialerError = t;
			}
		});
		Thread a = new Thread(() -> {
			try {
				acceptor.handler.handleIncoming(TorConstants.ID, acceptorIn,
						flushing(acceptorOut));
			} catch (Throwable t) {
				o.acceptorError = t;
			}
		});
		d.start();
		a.start();
		long deadline = System.currentTimeMillis() + 20_000;
		while (System.currentTimeMillis() < deadline && d.isAlive()
				&& a.isAlive() && !done.getAsBoolean()) {
			Thread.sleep(10);
		}
		Thread.sleep(50);
		close.run();
		d.join(10_000);
		a.join(10_000);
		if (d.isAlive() || a.isAlive()) throw new AssertionError("hung");
		return o;
	}

	void parallel(Device dialer, Device acceptor) throws Exception {
		int dBefore = dialer.received.size();
		int aBefore = acceptor.received.size();
		long epochBefore = Math.max(dialer.keys().getEpoch(),
				acceptor.keys().getEpoch());
		AtomicLong markersAt = new AtomicLong(0);
		BooleanSupplier done = () -> {
			boolean markers = dialer.received.size() >= dBefore + 2
					&& acceptor.received.size() >= aBefore + 2;
			if (!markers) return false;
			long now = System.currentTimeMillis();
			markersAt.compareAndSet(0, now);
			if (settled(dialer, acceptor, epochBefore)) return true;
			return now - markersAt.get() > 1_500;
		};
		Throwable[] errors = new Throwable[2];
		Thread first = new Thread(() -> {
			try {
				connect(dialer, acceptor, done);
			} catch (Throwable t) {
				errors[0] = t;
			}
		});
		Thread second = new Thread(() -> {
			try {
				connect(dialer, acceptor, done);
			} catch (Throwable t) {
				errors[1] = t;
			}
		});
		first.start();
		second.start();
		first.join(30_000);
		second.join(30_000);
		if (errors[0] != null) throw new AssertionError(errors[0]);
		if (errors[1] != null) throw new AssertionError(errors[1]);
	}

	void glare(Device x, Device y) throws Exception {
		int xBefore = x.received.size();
		int yBefore = y.received.size();
		long epochBefore = Math.max(x.keys().getEpoch(), y.keys().getEpoch());
		BooleanSupplier done = () -> x.received.size() >= xBefore + 2
				&& y.received.size() >= yBefore + 2
				&& settled(x, y, epochBefore);
		Throwable[] errors = new Throwable[2];
		Thread first = new Thread(() -> {
			try {
				connect(x, y, done);
			} catch (Throwable t) {
				errors[0] = t;
			}
		});
		Thread second = new Thread(() -> {
			try {
				connect(y, x, done);
			} catch (Throwable t) {
				errors[1] = t;
			}
		});
		first.start();
		second.start();
		first.join(30_000);
		second.join(30_000);
		if (errors[0] != null) throw new AssertionError(errors[0]);
		if (errors[1] != null) throw new AssertionError(errors[1]);
	}

	boolean exchange(Device dialer, Device acceptor) throws Exception {
		int dBefore = dialer.received.size();
		int aBefore = acceptor.received.size();
		long epochBefore = Math.max(dialer.keys().getEpoch(),
				acceptor.keys().getEpoch());
		AtomicLong markersAt = new AtomicLong(0);
		connect(dialer, acceptor, () -> {
			boolean markers = dialer.received.size() > dBefore
					&& acceptor.received.size() > aBefore;
			if (!markers) return false;
			long now = System.currentTimeMillis();
			markersAt.compareAndSet(0, now);
			if (settled(dialer, acceptor, epochBefore)) return true;
			return now - markersAt.get() > 1_500;
		});
		return dialer.received.size() > dBefore
				&& acceptor.received.size() > aBefore;
	}

	static boolean settled(Device x, Device y, long afterEpoch) {
		ContactRootKeys kx = x.keys();
		ContactRootKeys ky = y.keys();
		return kx.getPending() == null && ky.getPending() == null
				&& kx.getEpoch() == ky.getEpoch()
				&& kx.getEpoch() > afterEpoch;
	}

	static boolean sameRoot(Device x, Device y) {
		ContactRootKeys kx = x.keys();
		ContactRootKeys ky = y.keys();
		return kx.getEpoch() == ky.getEpoch() && kx.getPending() == null
				&& ky.getPending() == null && java.util.Arrays.equals(
				kx.getCurrent().getBytes(), ky.getCurrent().getBytes());
	}

	static boolean isFormatException(@Nullable Throwable t) {
		return t instanceof FormatException;
	}

	private static Supplier<AuthenticatedCipher> cipherFactory() {
		return XSalsa20Poly1305AuthenticatedCipher::new;
	}

	private static java.io.OutputStream flushing(java.io.OutputStream out) {
		return new java.io.FilterOutputStream(out) {
			@Override
			public void write(byte[] b, int off, int len) throws IOException {
				out.write(b, off, len);
				out.flush();
			}
		};
	}

	private static void closeQuietly(java.io.Closeable c) {
		try {
			c.close();
		} catch (IOException ignored) {
		}
	}

	static final class MemCounterStore implements StreamCounterStore {
		private final Map<Long, Long> m = new HashMap<>();

		@Override
		public synchronized long loadHighWater(int c, int d) {
			Long v = m.get((((long) c) << 1) | (d & 1L));
			return v == null ? 0 : v;
		}

		@Override
		public synchronized void storeHighWater(int c, int d, long hw) {
			m.put((((long) c) << 1) | (d & 1L), hw);
		}
	}

	static ConnectionRegistry noOpConnectionRegistry() {
		return new ConnectionRegistry() {
			@Override
			public void registerIncomingConnection(ContactId c, TransportId t,
					InterruptibleConnection conn) {
			}

			@Override
			public void registerOutgoingConnection(ContactId c, TransportId t,
					InterruptibleConnection conn, Priority priority) {
			}

			@Override
			public void unregisterConnection(ContactId c, TransportId t,
					InterruptibleConnection conn, boolean incoming,
					boolean exception) {
			}

			@Override
			public void setPriority(ContactId c, TransportId t,
					InterruptibleConnection conn, Priority priority) {
			}

			@Override
			public Collection<ContactId> getConnectedContacts(TransportId t) {
				return Collections.emptyList();
			}

			@Override
			public Collection<ContactId> getConnectedOrBetterContacts(
					TransportId t) {
				return Collections.emptyList();
			}

			@Override
			public boolean isConnected(ContactId c, TransportId t) {
				return false;
			}

			@Override
			public boolean isConnected(ContactId c) {
				return false;
			}

			@Override
			public boolean registerConnection(PendingContactId p) {
				return true;
			}

			@Override
			public void unregisterConnection(PendingContactId p,
					boolean success) {
			}
		};
	}
}
