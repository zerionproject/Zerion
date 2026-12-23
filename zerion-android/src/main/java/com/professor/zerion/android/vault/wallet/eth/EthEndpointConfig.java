package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthEndpointConfig {

	public static final String DEFAULT_READ_A =
			"https://ethereum-rpc.publicnode.com";
	public static final String DEFAULT_READ_B =
			"https://public-eth.nownodes.io";
	public static final String DEFAULT_ONION_READ =
			"http://7ikxpzt676bjj3vvgdfafryn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion";
	public static final String DEFAULT_SEND = "https://rpc.flashbots.net/fast";

	public static final List<String> DEFAULT_READS =
			Collections.unmodifiableList(Arrays.asList(DEFAULT_READ_A,
					DEFAULT_READ_B, "https://ethereum-rpc.polkachu.com",
					"https://ethereum-json-rpc.stakely.io",
					"https://eth.blockrazor.xyz", DEFAULT_ONION_READ));
	static final int[] DEFAULT_READ_RANGES = {2000, 2000, 2000, 1000, 25,
			100};
	public static final List<String> DEFAULT_SENDS =
			Collections.unmodifiableList(Arrays.asList(DEFAULT_SEND,
					"https://rpc.mevblocker.io",
					"https://eth.rpc.blxrbdn.com"));

	static final String SETTINGS_ROOT = "eth";
	static final String SETTINGS_KEY = "_nodes";

	public final String readA;
	public final String readB;
	public final String send;
	public final String ownNode;
	public final boolean ownCrossCheck;
	public final boolean blocked;

	public EthEndpointConfig(String readA, String readB, String send,
			String ownNode, boolean ownCrossCheck) {
		this(readA, readB, send, ownNode, ownCrossCheck, false);
	}

	private EthEndpointConfig(String readA, String readB, String send,
			String ownNode, boolean ownCrossCheck, boolean blocked) {
		this.readA = readA.trim();
		this.readB = readB.trim();
		this.send = send.trim();
		this.ownNode = ownNode.trim();
		this.ownCrossCheck = ownCrossCheck;
		this.blocked = blocked;
	}

	public static EthEndpointConfig defaults() {
		return new EthEndpointConfig("", "", "", "", false);
	}

	public static EthEndpointConfig blockedUntilConfirmed() {
		return new EthEndpointConfig("", "", "", "", false, true);
	}

	public EthEndpointConfig withReadA(String url) {
		return new EthEndpointConfig(url, readB, send, ownNode, ownCrossCheck);
	}

	public EthEndpointConfig withReadB(String url) {
		return new EthEndpointConfig(readA, url, send, ownNode, ownCrossCheck);
	}

	public EthEndpointConfig withSend(String url) {
		return new EthEndpointConfig(readA, readB, url, ownNode, ownCrossCheck);
	}

	public EthEndpointConfig withOwnNode(String url, boolean crossCheck) {
		return new EthEndpointConfig(readA, readB, send, url, crossCheck);
	}

	public static boolean validReadEntry(String url) {
		return EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN) != null;
	}

	public static boolean validSendEntry(String url) {
		return EthEndpoint.tryParse(url, EthEndpoint.Role.SEND,
				EthEndpoint.Source.USER, 0) != null;
	}

	public static boolean validOwnNode(String url) {
		return EthEndpoint.tryParse(url, EthEndpoint.Role.READ,
				EthEndpoint.Source.OWN_NODE, EthEndpoint.LOGS_RANGE_OWN_NODE)
				!= null;
	}

	public boolean isValid() {
		return !blocked && (readA.isEmpty() || validReadEntry(readA))
				&& (readB.isEmpty() || validReadEntry(readB))
				&& (send.isEmpty() || validSendEntry(send))
				&& (ownNode.isEmpty() || validOwnNode(ownNode));
	}

	public boolean hasOwnNode() {
		return !ownNode.isEmpty();
	}

	private static final class Parsed {

		static final List<EthEndpoint> READS = reads();
		static final List<EthEndpoint> SENDS = sends();

		private static List<EthEndpoint> reads() {
			List<EthEndpoint> out = new ArrayList<>();
			for (int i = 0; i < DEFAULT_READS.size(); i++) {
				out.add(EthEndpoint.parse(DEFAULT_READS.get(i),
						EthEndpoint.Role.READ, EthEndpoint.Source.DEFAULT,
						DEFAULT_READ_RANGES[i]));
			}
			return Collections.unmodifiableList(out);
		}

		private static List<EthEndpoint> sends() {
			List<EthEndpoint> out = new ArrayList<>();
			for (String url : DEFAULT_SENDS) {
				out.add(EthEndpoint.parse(url, EthEndpoint.Role.SEND,
						EthEndpoint.Source.DEFAULT, 0));
			}
			return Collections.unmodifiableList(out);
		}
	}

	public static List<EthEndpoint> defaultReads() {
		return Parsed.READS;
	}

	public static List<EthEndpoint> defaultSends() {
		return Parsed.SENDS;
	}

	@Nullable
	public EthEndpoint readAEndpoint() {
		if (blocked) return null;
		if (readA.isEmpty()) return defaultReads().get(0);
		return EthEndpoint.tryParse(readA, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	@Nullable
	public EthEndpoint readBEndpoint() {
		if (blocked) return null;
		if (readB.isEmpty()) return defaultReads().get(1);
		return EthEndpoint.tryParse(readB, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	@Nullable
	public EthEndpoint sendEndpoint() {
		List<EthEndpoint> sends = sendCandidates();
		return sends.isEmpty() ? null : sends.get(0);
	}

	public boolean ownSendNode() {
		return !blocked && !send.isEmpty();
	}

	public List<EthEndpoint> sendCandidates() {
		List<EthEndpoint> out = new ArrayList<>();
		if (blocked) return out;
		if (send.isEmpty()) return defaultSends();
		EthEndpoint typed = EthEndpoint.tryParse(send, EthEndpoint.Role.SEND,
				EthEndpoint.Source.USER, 0);
		if (typed != null) out.add(typed);
		return out;
	}

	@Nullable
	public EthEndpoint ownNodeEndpoint() {
		if (blocked || ownNode.isEmpty()) return null;
		return EthEndpoint.tryParse(ownNode, EthEndpoint.Role.READ,
				EthEndpoint.Source.OWN_NODE, EthEndpoint.LOGS_RANGE_OWN_NODE);
	}

	public List<EthEndpoint> publicReadCandidates() {
		List<EthEndpoint> out = new ArrayList<>();
		if (blocked) return out;
		for (String typed : new String[] {readA, readB}) {
			if (typed.isEmpty()) continue;
			EthEndpoint e = EthEndpoint.tryParse(typed, EthEndpoint.Role.READ,
					EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
			if (e == null) return new ArrayList<>();
			if (!holds(out, e)) out.add(e);
		}
		for (EthEndpoint d : defaultReads()) {
			if (!holds(out, d)) out.add(d);
		}
		return out;
	}

	private static boolean holds(List<EthEndpoint> list, EthEndpoint e) {
		for (EthEndpoint x : list) {
			if (x.url.equals(e.url)) return true;
		}
		return false;
	}

	public ReadPlan readPlan(Health health) {
		return EthSourcePool.plan(this, health);
	}

	public static boolean pairable(EthEndpoint a, EthEndpoint b) {
		return !a.sameOperator(b) && !(a.userEntered() && b.userEntered());
	}

	public static EthEndpointConfig load(XmrStore store) {
		try {
			synchronized (store.settingsMonitor()) {
				String json = EthQuiet.read(store);
				if (json == null) return defaults();
				JSONObject root = new JSONObject(json);
				if (!root.has(SETTINGS_ROOT)) return defaults();
				Object eth = root.get(SETTINGS_ROOT);
				if (!(eth instanceof JSONObject)) return blockedUntilConfirmed();
				JSONObject e = (JSONObject) eth;
				if (!e.has(SETTINGS_KEY)) return defaults();
				Object nodes = e.get(SETTINGS_KEY);
				if (!(nodes instanceof JSONObject)) {
					return blockedUntilConfirmed();
				}
				JSONObject n = (JSONObject) nodes;
				EthEndpointConfig cfg = new EthEndpointConfig(
						stringField(n, "readA"), stringField(n, "readB"),
						stringField(n, "send"), stringField(n, "own"),
						booleanField(n, "ownCrossCheck"));
				return cfg.isValid() ? cfg : blockedUntilConfirmed();
			}
		} catch (Exception e) {
			return blockedUntilConfirmed();
		}
	}

	private static String stringField(JSONObject n, String key)
			throws Exception {
		if (!n.has(key)) return "";
		Object v = n.get(key);
		if (!(v instanceof String)) throw new IllegalArgumentException(key);
		return (String) v;
	}

	private static boolean booleanField(JSONObject n, String key)
			throws Exception {
		if (!n.has(key)) return false;
		Object v = n.get(key);
		if (!(v instanceof Boolean)) throw new IllegalArgumentException(key);
		return (Boolean) v;
	}

	public void save(XmrStore store) throws Exception {
		if (!isValid()) throw new IllegalArgumentException("invalid entry");
		synchronized (store.settingsMonitor()) {
			String json = EthQuiet.read(store);
			JSONObject root = json == null ? new JSONObject()
					: new JSONObject(json);
			JSONObject eth = root.optJSONObject(SETTINGS_ROOT);
			if (eth == null) eth = new JSONObject();
			JSONObject n = new JSONObject();
			n.put("readA", readA);
			n.put("readB", readB);
			n.put("send", send);
			n.put("own", ownNode);
			n.put("ownCrossCheck", ownCrossCheck);
			eth.put(SETTINGS_KEY, n);
			root.put(SETTINGS_ROOT, eth);
			EthQuiet.write(store, root.toString());
		}
	}

	@NotNullByDefault
	public static final class ReadPlan {

		public final List<EthEndpoint> sources;
		public final boolean ownNode;
		public final boolean trustedAlone;
		public final boolean sendOperatorDistinct;

		private ReadPlan(List<EthEndpoint> sources, boolean ownNode,
				boolean trustedAlone, List<EthEndpoint> sends) {
			this.sources = Collections.unmodifiableList(sources);
			this.ownNode = ownNode;
			this.trustedAlone = trustedAlone;
			this.sendOperatorDistinct = !sources.isEmpty()
					&& !distinctSends(sends).isEmpty();
		}

		static ReadPlan incomplete(boolean ownNode) {
			return new ReadPlan(new ArrayList<>(), ownNode, false,
					new ArrayList<>());
		}

		static ReadPlan ownAlone(EthEndpoint own, List<EthEndpoint> sends) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(own);
			return new ReadPlan(l, true, true, sends);
		}

		static ReadPlan pair(EthEndpoint a, EthEndpoint b, boolean ownNode,
				List<EthEndpoint> sends) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(a);
			l.add(b);
			return new ReadPlan(l, ownNode, false, sends);
		}

		public boolean complete() {
			return trustedAlone ? sources.size() == 1 : sources.size() == 2;
		}

		public int logsChunk() {
			int min = Integer.MAX_VALUE;
			for (EthEndpoint e : sources) min = Math.min(min, e.logsBlockRange);
			return sources.isEmpty() ? 0 : min;
		}

		public List<EthEndpoint> distinctSends(List<EthEndpoint> sends) {
			List<EthEndpoint> out = new ArrayList<>();
			for (EthEndpoint send : sends) {
				boolean distinct = true;
				for (EthEndpoint e : sources) {
					if (e.sameOperator(send)) distinct = false;
				}
				if (distinct) out.add(send);
			}
			return out;
		}

		public boolean holds(EthEndpoint e) {
			for (EthEndpoint x : sources) {
				if (x.id().equals(e.id())) return true;
			}
			return false;
		}
	}

	@NotNullByDefault
	public static final class Health {

		public enum State { UNCHECKED, OK, UNREACHABLE, WRONG_CHAIN }

		public static final long STANDBY_EVERY_MS = 300_000;
		static final long[] REST_MS = {30_000, 60_000, 120_000, 300_000,
				600_000};
		static final long LIMITED_REST_MS = 60_000;
		static final long CIRCUIT_EVERY_MS = 10_000;
		static final int ANSWERS_TO_FORGET = 10;
		static final int DISAGREEMENTS_TO_REST = 3;
		static final long DISAGREEMENTS_APART_MS = 10_000;
		static final long DISAGREEMENTS_FORGOTTEN_MS = 600_000;
		private static final long NEVER = Long.MIN_VALUE / 2;

		private static final class Entry {

			private boolean verified;
			private boolean wrongChain;
			private int streak;
			private int answers;
			private long restUntil = NEVER;
			private long failedAt = NEVER;
			private long answeredAt = NEVER;
			private long checkedAt = NEVER;
		}

		private static final class Circuit {

			private long generation;
			private long bumpedAt = NEVER;
			private boolean owed;

			Circuit(long generation) {
				this.generation = generation;
			}
		}

		private final LongSupplier clock;
		private final long baseGeneration;
		private final Map<String, Entry> entries = new HashMap<>();
		private final Map<String, Circuit> circuits = new HashMap<>();
		private final List<EthEndpoint> served = new ArrayList<>();
		private List<String> inUse = Collections.emptyList();
		private long inUseSince;
		private long failures;
		private List<String> disputed = Collections.emptyList();
		private int disputes;
		private long disputedAt = NEVER;
		private List<String> settled = Collections.emptyList();
		private String settledKept = "";
		private long settledAt = NEVER;
		private volatile boolean retired;

		public Health() {
			this(() -> System.nanoTime() / 1_000_000L);
		}

		public Health(LongSupplier clock) {
			this(clock, 0);
		}

		private Health(LongSupplier clock, long baseGeneration) {
			this.clock = clock;
			this.baseGeneration = baseGeneration;
		}

		public Health successor() {
			return new Health(clock, EthTorIsolation.nextGeneration());
		}

		public Health successorInTheSameSession() {
			Health next = successor();
			synchronized (this) {
				next.served.addAll(served);
			}
			return next;
		}

		public synchronized void servedARead(EthEndpoint e) {
			for (EthEndpoint known : served) {
				if (known.sameOperator(e)) return;
			}
			served.add(e);
		}

		public synchronized boolean operatorServedARead(EthEndpoint e) {
			for (EthEndpoint known : served) {
				if (known.sameOperator(e)) return true;
			}
			return false;
		}

		public void retire() {
			retired = true;
		}

		public boolean retired() {
			return retired;
		}

		public long now() {
			return clock.getAsLong();
		}

		public LongSupplier clock() {
			return clock;
		}

		private Entry entry(EthEndpoint e) {
			Entry en = entries.get(e.id());
			if (en == null) {
				en = new Entry();
				entries.put(e.id(), en);
			}
			return en;
		}

		public synchronized State state(EthEndpoint e) {
			Entry en = entries.get(e.id());
			if (en == null) return State.UNCHECKED;
			if (en.wrongChain) return State.WRONG_CHAIN;
			if (en.restUntil > now()) return State.UNREACHABLE;
			return en.verified ? State.OK : State.UNCHECKED;
		}

		public synchronized boolean usable(EthEndpoint e) {
			Entry en = entries.get(e.id());
			return en == null || (!en.wrongChain && en.restUntil <= now());
		}

		public synchronized boolean resting(EthEndpoint e) {
			Entry en = entries.get(e.id());
			return en != null && !en.wrongChain && en.restUntil > now();
		}

		public synchronized long restEndsAt(EthEndpoint e) {
			Entry en = entries.get(e.id());
			return en == null ? NEVER : en.restUntil;
		}

		public synchronized int failuresInARow(EthEndpoint e) {
			Entry en = entries.get(e.id());
			return en == null ? 0 : en.streak;
		}

		public synchronized void markOk(EthEndpoint e) {
			Entry en = entry(e);
			if (en.wrongChain) return;
			long now = now();
			en.verified = true;
			en.restUntil = NEVER;
			en.answeredAt = now;
			en.checkedAt = now;
		}

		public synchronized void markAnswered(EthEndpoint e) {
			Entry en = entries.get(e.id());
			if (en == null || en.wrongChain) return;
			if (en.answers < ANSWERS_TO_FORGET) en.answers++;
			if (en.answers >= ANSWERS_TO_FORGET) en.streak = 0;
			en.answeredAt = now();
		}

		static boolean withoutStandIn(EthEndpoint e) {
			return e.source == EthEndpoint.Source.OWN_NODE
					|| (e.source == EthEndpoint.Source.USER
					&& e.role == EthEndpoint.Role.SEND);
		}

		public void markUnreachable(EthEndpoint e) {
			failed(e, false, now());
		}

		public void markLimited(EthEndpoint e) {
			failed(e, true, now());
		}

		public synchronized void failed(EthEndpoint e, boolean limited,
				long startedAt) {
			Entry en = entry(e);
			if (en.wrongChain || startedAt < en.failedAt) return;
			long now = now();
			en.answers = 0;
			en.streak = Math.min(en.streak + 1, REST_MS.length);
			long rest = REST_MS[en.streak - 1];
			if (limited) rest = Math.max(rest, LIMITED_REST_MS);
			if (withoutStandIn(e)) rest = Math.min(rest, REST_MS[0]);
			en.restUntil = now + rest;
			en.failedAt = now;
			en.verified = false;
			failures++;
		}

		public void note(EthEndpoint e, EthRpc.RpcException failure,
				long startedAt, boolean anyFailure) {
			if (failure.sourceFailed()) {
				failed(e, failure.limited(), startedAt);
			} else if (anyFailure && failure.kind
					!= EthRpc.RpcException.Kind.TRANSPORT) {
				failed(e, false, startedAt);
			}
		}

		public synchronized void disagreed(EthEndpoint higher,
				EthEndpoint lower) {
			long now = now();
			List<String> pair = Arrays.asList(higher.id(), lower.id());
			boolean running = pair.equals(disputed) && disputedAt != NEVER
					&& now >= disputedAt
					&& now - disputedAt <= DISAGREEMENTS_FORGOTTEN_MS;
			if (!running) {
				disputed = pair;
				disputes = 1;
				disputedAt = now;
				return;
			}
			if (now - disputedAt < DISAGREEMENTS_APART_MS) return;
			disputes++;
			disputedAt = now;
			if (disputes < DISAGREEMENTS_TO_REST) return;
			boolean follows = settledAt != NEVER && now >= settledAt
					&& now - settledAt <= DISAGREEMENTS_FORGOTTEN_MS
					&& !pair.equals(settled);
			EthEndpoint rest = follows && higher.id().equals(settledKept)
					? higher : lower;
			settled = pair;
			settledKept = rest == lower ? higher.id() : lower.id();
			settledAt = now;
			disputed = Collections.emptyList();
			disputes = 0;
			disputedAt = NEVER;
			failed(rest, false, now);
		}

		public synchronized void markWrongChain(EthEndpoint e) {
			entry(e).wrongChain = true;
		}

		public synchronized long failureCount() {
			return failures;
		}

		public synchronized boolean answeredWithin(EthEndpoint e, long ms) {
			Entry en = entries.get(e.id());
			if (en == null || en.wrongChain || !en.verified) return false;
			long now = now();
			return en.restUntil <= now && en.answeredAt != NEVER
					&& now - en.answeredAt <= ms;
		}

		public synchronized boolean claimCheck(EthEndpoint e) {
			Entry en = entry(e);
			long now = now();
			if (recent(en.checkedAt, now)) return false;
			if (en.verified && en.restUntil <= now
					&& recent(en.answeredAt, now)) {
				return false;
			}
			en.checkedAt = now;
			return true;
		}

		private static boolean recent(long at, long now) {
			return at != NEVER && now >= at && now - at < STANDBY_EVERY_MS;
		}

		public synchronized List<String> inUse() {
			return inUse;
		}

		public synchronized long inUseSince() {
			return inUseSince;
		}

		public synchronized void use(List<String> ids) {
			if (inUse.equals(ids)) return;
			inUse = Collections.unmodifiableList(new ArrayList<>(ids));
			inUseSince = now();
		}

		public State check(EthRpc.Transport transport, EthEndpoint e) {
			return check(transport, e, Long.MAX_VALUE);
		}

		public State check(EthRpc.Transport transport, EthEndpoint e,
				long deadline) {
			long started = now();
			synchronized (this) {
				entry(e).checkedAt = started;
			}
			EthRpc rpc = new EthRpc(transport, e, EthTorIsolation.ephemeral())
					.once().until(clock, deadline);
			try {
				long chain = rpc.chainId();
				if (chain != EthTx.MAINNET_CHAIN_ID) {
					markWrongChain(e);
				} else {
					markOk(e);
				}
			} catch (EthRpc.RpcException ex) {
				note(e, ex, started, true);
			}
			return state(e);
		}

		public EthRpc.Lane lane(String walletId, String purpose,
				EthEndpoint e) {
			String key = purpose + "\n" + walletId + "\n" + e.id();
			return new EthRpc.Lane() {
				@Override
				public String tag() {
					long generation;
					synchronized (Health.this) {
						Circuit c = circuits.get(key);
						if (c != null && c.owed
								&& !recentlyRenewed(c, now())) {
							c.generation = EthTorIsolation.nextGeneration();
							c.bumpedAt = now();
							c.owed = false;
						}
						generation = c == null ? baseGeneration : c.generation;
					}
					return EthTorIsolation.tag(walletId, purpose, e.id(),
							generation);
				}

				@Override
				public void stalled() {
					synchronized (Health.this) {
						Circuit c = circuits.get(key);
						if (c == null) {
							c = new Circuit(baseGeneration);
							circuits.put(key, c);
						}
						long now = now();
						if (recentlyRenewed(c, now)) {
							c.owed = true;
							return;
						}
						c.generation = EthTorIsolation.nextGeneration();
						c.bumpedAt = now;
						c.owed = false;
					}
				}
			};
		}

		private static boolean recentlyRenewed(Circuit c, long now) {
			return c.bumpedAt != NEVER && now >= c.bumpedAt
					&& now - c.bumpedAt < CIRCUIT_EVERY_MS;
		}
	}
}
