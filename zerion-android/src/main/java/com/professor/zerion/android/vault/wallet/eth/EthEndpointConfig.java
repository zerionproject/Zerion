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

	public EthEndpointConfig(String readA, String readB, String send,
			String ownNode, boolean ownCrossCheck) {
		this.readA = readA.trim();
		this.readB = readB.trim();
		this.send = send.trim();
		this.ownNode = ownNode.trim();
		this.ownCrossCheck = ownCrossCheck;
	}

	public static EthEndpointConfig defaults() {
		return new EthEndpointConfig("", "", "", "", false);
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
		return (readA.isEmpty() || validReadEntry(readA))
				&& (readB.isEmpty() || validReadEntry(readB))
				&& (send.isEmpty() || validSendEntry(send))
				&& (ownNode.isEmpty() || validOwnNode(ownNode));
	}

	public boolean hasOwnNode() {
		return !ownNode.isEmpty();
	}

	@Nullable
	public EthEndpoint readAEndpoint() {
		if (readA.isEmpty()) {
			return EthEndpoint.parse(DEFAULT_READ_A, EthEndpoint.Role.READ,
					EthEndpoint.Source.DEFAULT, LOGS_RANGE_READ_A);
		}
		return EthEndpoint.tryParse(readA, EthEndpoint.Role.READ,
				EthEndpoint.Source.USER, EthEndpoint.LOGS_RANGE_UNKNOWN);
	}

	@Nullable
	public EthEndpoint readBEndpoint() {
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
		if (send.isEmpty()) {
			return EthEndpoint.parse(DEFAULT_SEND, EthEndpoint.Role.SEND,
					EthEndpoint.Source.DEFAULT, 0);
		}
		return EthEndpoint.tryParse(send, EthEndpoint.Role.SEND,
				EthEndpoint.Source.USER, 0);
	}

	@Nullable
	public EthEndpoint ownNodeEndpoint() {
		if (ownNode.isEmpty()) return null;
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
		if (hasOwnNode()) {
			EthEndpoint own = ownNodeEndpoint();
			if (own == null || !health.usable(own)) {
				return ReadPlan.incomplete(true);
			}
			if (!ownCrossCheck) return ReadPlan.ownAlone(own);
			for (EthEndpoint c : publicReadCandidates()) {
				if (health.usable(c) && !c.sameOperator(own)) {
					return ReadPlan.pair(own, c, true);
				}
			}
			return ReadPlan.incomplete(true);
		}
		List<EthEndpoint> candidates = publicReadCandidates();
		EthEndpoint first = null;
		for (EthEndpoint c : candidates) {
			if (!health.usable(c)) continue;
			if (first == null) {
				first = c;
			} else if (!c.sameOperator(first)) {
				return ReadPlan.pair(first, c, false);
			}
		}
		return ReadPlan.incomplete(false);
	}

	public static EthEndpointConfig load(XmrStore store) {
		try {
			synchronized (store.settingsMonitor()) {
				String json = store.readSettings();
				if (json == null) return defaults();
				JSONObject eth = new JSONObject(json)
						.optJSONObject(SETTINGS_ROOT);
				if (eth == null) return defaults();
				JSONObject n = eth.optJSONObject(SETTINGS_KEY);
				if (n == null) return defaults();
				return new EthEndpointConfig(n.optString("readA", ""),
						n.optString("readB", ""), n.optString("send", ""),
						n.optString("own", ""),
						n.optBoolean("ownCrossCheck", false));
			}
		} catch (Exception e) {
			return defaults();
		}
	}

	public void save(XmrStore store) throws Exception {
		if (!isValid()) throw new IllegalArgumentException("invalid entry");
		synchronized (store.settingsMonitor()) {
			String json = store.readSettings();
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
			store.writeSettings(root.toString());
		}
	}

	@NotNullByDefault
	public static final class ReadPlan {

		public final List<EthEndpoint> sources;
		public final boolean ownNode;
		public final boolean trustedAlone;

		private ReadPlan(List<EthEndpoint> sources, boolean ownNode,
				boolean trustedAlone) {
			this.sources = Collections.unmodifiableList(sources);
			this.ownNode = ownNode;
			this.trustedAlone = trustedAlone;
		}

		static ReadPlan incomplete(boolean ownNode) {
			return new ReadPlan(new ArrayList<>(), ownNode, false);
		}

		static ReadPlan ownAlone(EthEndpoint own) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(own);
			return new ReadPlan(l, true, true);
		}

		static ReadPlan pair(EthEndpoint a, EthEndpoint b, boolean ownNode) {
			List<EthEndpoint> l = new ArrayList<>();
			l.add(a);
			l.add(b);
			return new ReadPlan(l, ownNode, false);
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
