package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSourcePool {

	public static final long RETURN_AFTER_MS = 180_000;
	public static final int STANDBYS = 2;
	public static final int MAX_SEND_NODES = 3;

	private EthSourcePool() {
	}

	static EthEndpointConfig.ReadPlan plan(EthEndpointConfig cfg,
			EthEndpointConfig.Health h) {
		if (cfg.blocked) return EthEndpointConfig.ReadPlan.incomplete(false);
		List<EthEndpoint> sends = cfg.sendCandidates();
		if (cfg.hasOwnNode()) {
			EthEndpoint own = cfg.ownNodeEndpoint();
			if (own == null || wrongChain(h, own)) {
				return EthEndpointConfig.ReadPlan.incomplete(true);
			}
			if (!cfg.ownCrossCheck) {
				remember(h, own, null);
				return EthEndpointConfig.ReadPlan.ownAlone(own, sends);
			}
			EthEndpoint partner = partner(own, cfg.publicReadCandidates(), h);
			if (partner == null) {
				return EthEndpointConfig.ReadPlan.incomplete(true);
			}
			remember(h, own, partner);
			return EthEndpointConfig.ReadPlan.pair(own, partner, true, sends);
		}
		List<EthEndpoint> candidates = cfg.publicReadCandidates();
		EthEndpoint[] pair = choose(candidates, h);
		if (pair == null) return EthEndpointConfig.ReadPlan.incomplete(false);
		remember(h, pair[0], pair[1]);
		return EthEndpointConfig.ReadPlan.pair(pair[0], pair[1], false, sends);
	}

	private static void remember(EthEndpointConfig.Health h, EthEndpoint a,
			@Nullable EthEndpoint b) {
		List<String> ids = new ArrayList<>();
		ids.add(a.id());
		if (b != null) ids.add(b.id());
		h.use(ids);
	}

	private static boolean wrongChain(EthEndpointConfig.Health h,
			EthEndpoint e) {
		return h.state(e) == EthEndpointConfig.Health.State.WRONG_CHAIN;
	}

	private static boolean seenWorking(EthEndpointConfig.Health h,
			EthEndpoint e) {
		return h.state(e) == EthEndpointConfig.Health.State.OK;
	}

	@Nullable
	private static EthEndpoint find(List<EthEndpoint> candidates, String id) {
		for (EthEndpoint e : candidates) {
			if (e.id().equals(id)) return e;
		}
		return null;
	}

	@Nullable
	private static EthEndpoint partner(EthEndpoint own,
			List<EthEndpoint> candidates, EthEndpointConfig.Health h) {
		List<String> current = h.inUse();
		if (current.size() == 2 && current.get(0).equals(own.id())) {
			EthEndpoint kept = find(candidates, current.get(1));
			if (kept != null && h.usable(kept)
					&& EthEndpointConfig.pairable(own, kept)) {
				EthEndpoint better = stable(h) ? higher(candidates, h, kept,
						own) : null;
				return better != null ? better : kept;
			}
		}
		return replacement(candidates, h, own);
	}

	@Nullable
	private static EthEndpoint[] choose(List<EthEndpoint> candidates,
			EthEndpointConfig.Health h) {
		List<String> current = h.inUse();
		EthEndpoint x = current.size() == 2 ? find(candidates, current.get(0))
				: null;
		EthEndpoint y = current.size() == 2 ? find(candidates, current.get(1))
				: null;
		boolean xFine = x != null && h.usable(x);
		boolean yFine = y != null && h.usable(y);
		if (x != null && y != null && xFine && yFine
				&& EthEndpointConfig.pairable(x, y)) {
			if (stable(h)) {
				EthEndpoint lower = candidates.indexOf(x) > candidates.indexOf(y)
						? x : y;
				EthEndpoint other = lower == x ? y : x;
				EthEndpoint better = higher(candidates, h, lower, other);
				if (better == null) {
					better = higher(candidates, h, other, lower);
					if (better != null) return ordered(candidates, better, lower);
				} else {
					return ordered(candidates, better, other);
				}
			}
			return ordered(candidates, x, y);
		}
		if (xFine != yFine) {
			EthEndpoint keep = xFine ? x : y;
			if (keep != null) {
				EthEndpoint next = replacement(candidates, h, keep);
				if (next != null) return ordered(candidates, keep, next);
			}
		}
		List<EthEndpoint> wide = new ArrayList<>();
		List<EthEndpoint> unchecked = new ArrayList<>();
		List<EthEndpoint> resting = new ArrayList<>();
		for (EthEndpoint e : candidates) {
			if (seenWorking(h, e)) {
				wide.add(e);
			} else if (h.usable(e)) {
				unchecked.add(e);
			} else if (h.resting(e)) {
				resting.add(e);
			}
		}
		wide.addAll(unchecked);
		EthEndpoint[] fresh = firstPair(wide);
		if (fresh != null) return ordered(candidates, fresh[0], fresh[1]);
		soonestFirst(resting, h);
		wide.addAll(resting);
		EthEndpoint[] tried = firstPair(wide);
		return tried == null ? null : ordered(candidates, tried[0], tried[1]);
	}

	private static boolean stable(EthEndpointConfig.Health h) {
		long since = h.inUseSince();
		long now = h.now();
		return now >= since && now - since >= RETURN_AFTER_MS;
	}

	@Nullable
	private static EthEndpoint higher(List<EthEndpoint> candidates,
			EthEndpointConfig.Health h, EthEndpoint replaced,
			EthEndpoint other) {
		int rank = candidates.indexOf(replaced);
		for (int i = 0; i < rank; i++) {
			EthEndpoint c = candidates.get(i);
			if (c.id().equals(other.id()) || !seenWorking(h, c)) continue;
			if (EthEndpointConfig.pairable(c, other)) return c;
		}
		return null;
	}

	@Nullable
	private static EthEndpoint replacement(List<EthEndpoint> candidates,
			EthEndpointConfig.Health h, EthEndpoint keep) {
		EthEndpoint unchecked = null;
		List<EthEndpoint> resting = new ArrayList<>();
		for (EthEndpoint c : candidates) {
			if (c.id().equals(keep.id())
					|| !EthEndpointConfig.pairable(keep, c)) {
				continue;
			}
			if (seenWorking(h, c)) return c;
			if (h.usable(c)) {
				if (unchecked == null) unchecked = c;
			} else if (h.resting(c)) {
				resting.add(c);
			}
		}
		if (unchecked != null) return unchecked;
		soonestFirst(resting, h);
		return resting.isEmpty() ? null : resting.get(0);
	}

	@Nullable
	private static EthEndpoint[] firstPair(List<EthEndpoint> list) {
		for (int i = 0; i < list.size(); i++) {
			for (int j = i + 1; j < list.size(); j++) {
				if (EthEndpointConfig.pairable(list.get(i), list.get(j))) {
					return new EthEndpoint[] {list.get(i), list.get(j)};
				}
			}
		}
		return null;
	}

	private static EthEndpoint[] ordered(List<EthEndpoint> candidates,
			EthEndpoint a, EthEndpoint b) {
		return candidates.indexOf(a) <= candidates.indexOf(b)
				? new EthEndpoint[] {a, b} : new EthEndpoint[] {b, a};
	}

	private static void soonestFirst(List<EthEndpoint> resting,
			EthEndpointConfig.Health h) {
		Collections.sort(resting, (p, q) -> Long.compare(h.restEndsAt(p),
				h.restEndsAt(q)));
	}

	static List<EthEndpoint> standbysDue(EthEndpointConfig cfg,
			EthEndpointConfig.Health h, EthEndpointConfig.ReadPlan plan) {
		List<EthEndpoint> due = new ArrayList<>();
		if (cfg.blocked || plan.trustedAlone || !plan.complete()) return due;
		int seen = 0;
		for (EthEndpoint c : cfg.publicReadCandidates()) {
			if (seen >= STANDBYS) break;
			if (plan.holds(c) || !h.usable(c) || !pairsWithOne(plan, c)) {
				continue;
			}
			seen++;
			if (h.claimCheck(c)) due.add(c);
		}
		return due;
	}

	private static boolean pairsWithOne(EthEndpointConfig.ReadPlan plan,
			EthEndpoint c) {
		for (EthEndpoint e : plan.sources) {
			if (EthEndpointConfig.pairable(e, c)) return true;
		}
		return false;
	}

	public static List<EthEndpoint> eligibleSends(EthEndpointConfig cfg,
			EthEndpointConfig.Health h, List<EthEndpoint> keptApart) {
		List<EthEndpoint> out = new ArrayList<>();
		if (cfg.blocked) return out;
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
		List<EthEndpoint> reads = new ArrayList<>();
		if (plan.complete()) {
			reads.addAll(plan.sources);
		} else {
			EthEndpoint own = cfg.ownNodeEndpoint();
			if (own != null) reads.add(own);
			if (own == null || cfg.ownCrossCheck) {
				reads.addAll(cfg.publicReadCandidates());
			}
		}
		if (reads.isEmpty()) return out;
		boolean typed = cfg.ownSendNode();
		for (EthEndpoint send : cfg.sendCandidates()) {
			if (sharesOperator(send, reads)) continue;
			if (!typed && (sharesOperator(send, keptApart)
					|| h.operatorServedARead(send))) {
				continue;
			}
			out.add(send);
		}
		return out;
	}

	private static boolean sharesOperator(EthEndpoint e,
			List<EthEndpoint> others) {
		for (EthEndpoint o : others) {
			if (o.sameOperator(e)) return true;
		}
		return false;
	}

	public static List<EthEndpoint> sendOrder(List<EthEndpoint> eligible,
			EthEndpointConfig.Health h) {
		List<EthEndpoint> out = new ArrayList<>();
		List<EthEndpoint> resting = new ArrayList<>();
		for (EthEndpoint e : eligible) {
			if (h.usable(e)) {
				out.add(e);
			} else if (h.resting(e)) {
				resting.add(e);
			}
		}
		soonestFirst(resting, h);
		out.addAll(resting);
		return out;
	}

	public static EthNodeStatus status(EthEndpointConfig cfg,
			EthEndpointConfig.Health h, List<EthEndpoint> keptApart) {
		List<EthNodeStatus.Line> reads = new ArrayList<>();
		if (cfg.blocked) {
			return new EthNodeStatus(reads, null, 0, 0, false, false, false);
		}
		EthEndpointConfig.ReadPlan plan = cfg.readPlan(h);
		for (EthEndpoint e : plan.sources) {
			reads.add(new EthNodeStatus.Line(e, h.state(e)));
		}
		List<EthEndpoint> order = sendOrder(eligibleSends(cfg, h, keptApart),
				h);
		EthNodeStatus.Line send = order.isEmpty() ? null
				: new EthNodeStatus.Line(order.get(0), h.state(order.get(0)));
		int answering = 0;
		int checked = 0;
		List<EthEndpoint> builtIn = EthEndpointConfig.defaultReads();
		for (EthEndpoint e : builtIn) {
			EthEndpointConfig.Health.State s = h.state(e);
			if (s == EthEndpointConfig.Health.State.OK) answering++;
			if (s != EthEndpointConfig.Health.State.UNCHECKED) checked++;
		}
		return new EthNodeStatus(reads, send, answering, builtIn.size(),
				checked == builtIn.size(), plan.ownNode, plan.trustedAlone);
	}

	public static List<EthEndpoint> probesDue(EthEndpointConfig cfg,
			EthEndpointConfig.Health h, List<EthEndpoint> keptApart) {
		List<EthEndpoint> due = new ArrayList<>();
		if (cfg.blocked) return due;
		List<EthEndpoint> all = new ArrayList<>();
		EthEndpoint own = cfg.ownNodeEndpoint();
		if (own != null) all.add(own);
		if (own == null || cfg.ownCrossCheck) {
			all.addAll(cfg.publicReadCandidates());
		}
		List<EthEndpoint> order = sendOrder(eligibleSends(cfg, h, keptApart),
				h);
		if (!order.isEmpty()) all.add(order.get(0));
		for (EthEndpoint e : all) {
			if (wrongChain(h, e) || h.resting(e)) continue;
			if (h.claimCheck(e)) due.add(e);
		}
		return due;
	}
}
