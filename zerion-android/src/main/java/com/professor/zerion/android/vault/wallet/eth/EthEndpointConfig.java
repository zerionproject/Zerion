package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.xmr.XmrStore;

import org.briarproject.nullsafety.NotNullByDefault;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthEndpointConfig {

	public static final String DEFAULT_READ_A =
			"http://7ikxpzt676bjj3vvgdfafryn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion";
	public static final String DEFAULT_READ_B =
			"https://ethereum-rpc.publicnode.com";
	public static final String DEFAULT_FALLBACK_READ =
			"https://rpc.mevblocker.io";
	public static final String DEFAULT_SEND =
			"http://protectfbnoqyfgo3t5ouw3c7odp55qqoxnfdd7u24nzz5pkbclbzzyd.onion";

	public static final int LOGS_RANGE_READ_A = 100;
	public static final int LOGS_RANGE_READ_B = 2000;
	public static final int LOGS_RANGE_FALLBACK = 2000;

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

	@Nullable
	public EthEndpoint readAEndpoint() {
		if (blocked) return null;
		if (readA.isEmpty()) {
			return EthEndpoint.parse(DEFAULT_READ_A, EthEndpoint.Role.READ,
					EthEndpoint.Source.DEFAULT, LOGS_RANGE_READ_A);
		}
		return EthEndpoint.tryParse(readA, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	@Nullable
	public EthEndpoint readBEndpoint() {
		if (blocked) return null;
		if (readB.isEmpty()) {
			return EthEndpoint.parse(DEFAULT_READ_B, EthEndpoint.Role.READ,
					EthEndpoint.Source.DEFAULT, LOGS_RANGE_READ_B);
		}
		return EthEndpoint.tryParse(readB, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	public EthEndpoint fallbackReadEndpoint() {
		return EthEndpoint.parse(DEFAULT_FALLBACK_READ, EthEndpoint.Role.READ,
				EthEndpoint.Source.DEFAULT, LOGS_RANGE_FALLBACK);
	}

	@Nullable
	public EthEndpoint sendEndpoint() {
		if (blocked) return null;
		if (send.isEmpty()) {
			return EthEndpoint.parse(DEFAULT_SEND, EthEndpoint.Role.SEND,
					EthEndpoint.Source.DEFAULT, 0);
		}
		return EthEndpoint.tryParse(send, EthEndpoint.Role.SEND,
				EthEndpoint.Source.USER, 0);
	}

	@Nullable
	public EthEndpoint ownNodeEndpoint() {
		if (blocked || ownNode.isEmpty()) return null;
		return EthEndpoint.tryParse(ownNode, EthEndpoint.Role.READ,
				EthEndpoint.Source.OWN_NODE, EthEndpoint.LOGS_RANGE_OWN_NODE);
	}

	public List<EthEndpoint> publicReadCandidates() {
		List<EthEndpoint> out = new ArrayList<>();
		EthEndpoint a = readAEndpoint();
		EthEndpoint b = readBEndpoint();
		if (a == null || b == null) return out;
		out.add(a);
		out.add(b);
		EthEndpoint f = fallbackReadEndpoint();
		if (!f.url.equals(a.url) && !f.url.equals(b.url)) out.add(f);
		return out;
	}

	public ReadPlan readPlan(Health health) {
		if (blocked) return ReadPlan.incomplete(false);
		EthEndpoint sendEp = sendEndpoint();
		if (hasOwnNode()) {
			EthEndpoint own = ownNodeEndpoint();
			if (own == null || !health.usable(own)) {
				return ReadPlan.incomplete(true);
			}
			if (!ownCrossCheck) return ReadPlan.ownAlone(own, sendEp);
			for (EthEndpoint c : publicReadCandidates()) {
				if (health.usable(c) && pairable(own, c)) {
					return ReadPlan.pair(own, c, true, sendEp);
				}
			}
			return ReadPlan.incomplete(true);
		}
		List<EthEndpoint> candidates = publicReadCandidates();
		List<EthEndpoint> usable = new ArrayList<>();
		for (EthEndpoint c : candidates) {
			if (health.usable(c)) usable.add(c);
		}
		for (int i = 0; i < usable.size(); i++) {
			for (int j = i + 1; j < usable.size(); j++) {
				if (pairable(usable.get(i), usable.get(j))) {
					return ReadPlan.pair(usable.get(i), usable.get(j), false,
							sendEp);
				}
			}
		}
		return ReadPlan.incomplete(false);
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
				boolean trustedAlone, @Nullable EthEndpoint send) {
			this.sources = Collections.unmodifiableList(sources);
			this.ownNode = ownNode;
			this.trustedAlone = trustedAlone;
			boolean distinct = send != null && !sources.isEmpty();
			if (send != null) {
				for (EthEndpoint e : sources) {
					if (e.sameOperator(send)) distinct = false;
				}
			}
			this.sendOperatorDistinct = distinct;
		}

		static ReadPlan incomplete(boolean ownNode) {
			return new ReadPlan(new ArrayList<>(), ownNode, false, null);
		}

		static ReadPlan ownAlone(EthEndpoint own, @Nullable EthEndpoint send) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(own);
			return new ReadPlan(l, true, true, send);
		}

		static ReadPlan pair(EthEndpoint a, EthEndpoint b, boolean ownNode,
				@Nullable EthEndpoint send) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(a);
			l.add(b);
			return new ReadPlan(l, ownNode, false, send);
		}

		public boolean complete() {
			return trustedAlone ? sources.size() == 1 : sources.size() == 2;
		}

		public int logsChunk() {
			int min = Integer.MAX_VALUE;
			for (EthEndpoint e : sources) min = Math.min(min, e.logsBlockRange);
			return sources.isEmpty() ? 0 : min;
		}
	}

	@NotNullByDefault
	public static final class Health {

		public enum State { UNCHECKED, OK, UNREACHABLE, WRONG_CHAIN }

		private final Map<String, State> states = new HashMap<>();

		public synchronized State state(EthEndpoint e) {
			State s = states.get(e.id());
			return s == null ? State.UNCHECKED : s;
		}

		public synchronized boolean usable(EthEndpoint e) {
			State s = states.get(e.id());
			return s != State.WRONG_CHAIN && s != State.UNREACHABLE;
		}

		public synchronized void markOk(EthEndpoint e) {
			if (states.get(e.id()) == State.WRONG_CHAIN) return;
			states.put(e.id(), State.OK);
		}

		public synchronized void markUnreachable(EthEndpoint e) {
			if (states.get(e.id()) == State.WRONG_CHAIN) return;
			states.put(e.id(), State.UNREACHABLE);
		}

		public synchronized void markWrongChain(EthEndpoint e) {
			states.put(e.id(), State.WRONG_CHAIN);
		}

		public synchronized void retryUnreachable() {
			List<String> retry = new ArrayList<>();
			for (Map.Entry<String, State> en : states.entrySet()) {
				if (en.getValue() == State.UNREACHABLE) retry.add(en.getKey());
			}
			for (String k : retry) states.remove(k);
		}

		public State check(EthRpc.Transport transport, EthEndpoint e) {
			EthRpc rpc = new EthRpc(transport, e, EthTorIsolation.ephemeral());
			try {
				long chain = rpc.chainId();
				if (chain != EthTx.MAINNET_CHAIN_ID) {
					markWrongChain(e);
				} else {
					markOk(e);
				}
			} catch (EthRpc.RpcException ex) {
				markUnreachable(e);
			}
			return state(e);
		}
	}
}
