package com.professor.zerion.android.vault.wallet;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class PriceGuard {

	public static final long RECENT_MS = 24L * 60L * 60L * 1000L;
	public static final long CONFIRM_AFTER_MS = 10L * 60L * 1000L;
	public static final double JUMP_SHARE = 0.30;
	public static final double CONFIRM_SHARE = 0.05;

	private static final int MAX_ENTRIES = 16;
	private static final Pattern KEY = Pattern.compile("^[A-Z]{3,5}$");

	private static final class Entry {

		private double accepted;
		private long acceptedAt;
		private double candidate;
		private long candidateAt;
	}

	private final Map<String, Entry> entries = new LinkedHashMap<>();

	private PriceGuard() {
	}

	public static PriceGuard parse(@Nullable String text) {
		PriceGuard g = new PriceGuard();
		if (text == null || text.isEmpty()) return g;
		for (String part : text.split(";", -1)) {
			String[] f = part.split(",", -1);
			if (f.length != 5 || !KEY.matcher(f[0]).matches()
					|| g.entries.size() >= MAX_ENTRIES) {
				continue;
			}
			try {
				Entry e = new Entry();
				e.accepted = Double.parseDouble(f[1]);
				e.acceptedAt = Long.parseLong(f[2]);
				e.candidate = Double.parseDouble(f[3]);
				e.candidateAt = Long.parseLong(f[4]);
				if (!usable(e.accepted) || e.acceptedAt <= 0) continue;
				if (!usable(e.candidate) || e.candidateAt <= 0) {
					e.candidate = 0;
					e.candidateAt = 0;
				}
				g.entries.put(f[0], e);
			} catch (NumberFormatException malformed) {
				continue;
			}
		}
		return g;
	}

	public String serialize() {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Entry> en : entries.entrySet()) {
			Entry e = en.getValue();
			if (sb.length() > 0) sb.append(';');
			sb.append(en.getKey()).append(',').append(e.accepted).append(',')
					.append(e.acceptedAt).append(',').append(e.candidate)
					.append(',').append(e.candidateAt);
		}
		return sb.toString();
	}

	public void seed(String key, double price, long at) {
		if (entries.containsKey(key) || !KEY.matcher(key).matches()
				|| !usable(price) || at <= 0
				|| entries.size() >= MAX_ENTRIES) {
			return;
		}
		Entry e = new Entry();
		e.accepted = price;
		e.acceptedAt = at;
		entries.put(key, e);
	}

	public boolean offer(String key, double price, long now) {
		if (!KEY.matcher(key).matches() || !usable(price) || now <= 0) {
			return false;
		}
		Entry e = entries.get(key);
		if (e == null) {
			if (entries.size() >= MAX_ENTRIES) return false;
			e = new Entry();
			entries.put(key, e);
			return accept(e, price, now);
		}
		boolean recent = now < e.acceptedAt || now - e.acceptedAt < RECENT_MS;
		if (!recent || within(price, e.accepted, JUMP_SHARE)) {
			return accept(e, price, now);
		}
		if (e.candidate > 0 && within(price, e.candidate, CONFIRM_SHARE)) {
			if (now < e.candidateAt) {
				e.candidateAt = now;
				return false;
			}
			if (now - e.candidateAt >= CONFIRM_AFTER_MS) {
				return accept(e, price, now);
			}
			return false;
		}
		e.candidate = price;
		e.candidateAt = now;
		return false;
	}

	private static boolean accept(Entry e, double price, long now) {
		e.accepted = price;
		e.acceptedAt = now;
		e.candidate = 0;
		e.candidateAt = 0;
		return true;
	}

	private static boolean within(double price, double reference,
			double share) {
		return Math.abs(price - reference) <= reference * share;
	}

	private static boolean usable(double price) {
		return price > 0 && !Double.isNaN(price) && !Double.isInfinite(price);
	}
}
