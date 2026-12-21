package com.professor.zerion.android.vault.ui;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.professor.zerion.R;
import com.professor.zerion.android.vault.wallet.swap.SwapAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorAsset;
import com.professor.zerion.android.vault.wallet.swap.ThorSwapService;

import org.briarproject.nullsafety.MethodsNotNullByDefault;
import org.briarproject.nullsafety.ParametersNotNullByDefault;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

@MethodsNotNullByDefault
@ParametersNotNullByDefault
final class EthSwapPreviewer {

	static final long DELAY_MS = 700L;
	static final long REFRESH_MS = 30_000L;
	static final long NONE = EthSwapScreens.NO_REQUEST;
	static final int RATE_DIGITS = 6;

	enum State {
		IDLE,
		WAITING,
		READY,
		FAILED
	}

	interface Clock {
		void later(Runnable task, long delayMs);

		void forget(Runnable task);
	}

	interface Source {
		long ask(Key key);

		default boolean inFront() {
			return true;
		}
	}

	static final class Key {

		final ThorAsset from;
		final SwapAsset to;
		final BigInteger amount;

		Key(ThorAsset from, SwapAsset to, BigInteger amount) {
			this.from = from;
			this.to = to;
			this.amount = amount;
		}

		boolean answers(ThorSwapService.Preview p) {
			return p.from == from && p.to.equals(to)
					&& p.amountNative.equals(amount);
		}

		@Override
		public boolean equals(@Nullable Object o) {
			if (!(o instanceof Key)) return false;
			Key k = (Key) o;
			return from == k.from && to.equals(k.to)
					&& amount.equals(k.amount);
		}

		@Override
		public int hashCode() {
			return (from.hashCode() * 31 + to.hashCode()) * 31
					+ amount.hashCode();
		}
	}

	private final Clock clock;
	private final Source source;
	private final Runnable changed;
	private State state = State.IDLE;
	@Nullable
	private Key key;
	@Nullable
	private Runnable due;
	@Nullable
	private Runnable again;
	private boolean owed;
	private long ticket = NONE;
	@Nullable
	private ThorSwapService.Preview answer;
	@StringRes
	private int error;
	private boolean closed;

	EthSwapPreviewer(Clock clock, Source source, Runnable changed) {
		this.clock = clock;
		this.source = source;
		this.changed = changed;
	}

	State state() {
		return state;
	}

	@Nullable
	ThorSwapService.Preview answer() {
		return state == State.READY ? answer : null;
	}

	@StringRes
	int error() {
		return state == State.FAILED ? error : 0;
	}

	void want(@Nullable Key next) {
		if (closed) return;
		if (next == null) {
			if (key == null && state == State.IDLE) return;
			drop();
			state = State.IDLE;
			changed.run();
			return;
		}
		if (next.equals(key)) return;
		drop();
		schedule(next);
	}

	void retry() {
		Key k = key;
		if (closed || k == null || state != State.FAILED) return;
		drop();
		schedule(k);
	}

	private void schedule(Key next) {
		key = next;
		state = State.WAITING;
		Runnable task = new Runnable() {
			@Override
			public void run() {
				if (due != this) return;
				due = null;
				if (closed || !next.equals(key)) return;
				long asked = source.ask(next);
				if (closed || !next.equals(key)) return;
				if (asked == NONE) {
					state = State.IDLE;
					changed.run();
					return;
				}
				ticket = asked;
			}
		};
		due = task;
		clock.later(task, DELAY_MS);
		changed.run();
	}

	private void planRefresh() {
		Runnable old = again;
		if (old != null) clock.forget(old);
		Runnable task = new Runnable() {
			@Override
			public void run() {
				if (again != this) return;
				again = null;
				if (closed || key == null || ticket != NONE) return;
				if (!source.inFront()) {
					owed = true;
					return;
				}
				askAgain(false);
			}
		};
		again = task;
		clock.later(task, REFRESH_MS);
	}

	private void askAgain(boolean late) {
		Key k = key;
		if (k == null) return;
		owed = false;
		long asked = source.ask(k);
		if (closed || !k.equals(key)) return;
		if (asked == NONE) {
			drop();
			state = State.IDLE;
			changed.run();
			return;
		}
		ticket = asked;
		if (late && state != State.WAITING) {
			answer = null;
			error = 0;
			state = State.WAITING;
			changed.run();
		}
	}

	void cameToFront() {
		if (closed || !owed || key == null || ticket != NONE
				|| !source.inFront()) {
			return;
		}
		askAgain(true);
	}

	boolean refreshOwed() {
		return owed;
	}

	private void drop() {
		Runnable d = due;
		due = null;
		if (d != null) clock.forget(d);
		Runnable r = again;
		again = null;
		if (r != null) clock.forget(r);
		owed = false;
		key = null;
		ticket = NONE;
		answer = null;
		error = 0;
	}

	boolean answered(long asked, @Nullable ThorSwapService.Preview p,
			@StringRes int message) {
		Key k = key;
		if (closed || k == null || ticket == NONE || asked != ticket) {
			return false;
		}
		ticket = NONE;
		if (p != null && k.answers(p)) {
			answer = p;
			error = 0;
			state = State.READY;
		} else {
			answer = null;
			error = message == 0 ? R.string.eth_error_generic : message;
			state = State.FAILED;
		}
		changed.run();
		planRefresh();
		return true;
	}

	void close() {
		if (closed) return;
		closed = true;
		drop();
		state = State.IDLE;
	}

	@Nullable
	static BigInteger shownMinimum(ThorSwapService.Preview p) {
		if (!p.belowMinimum() || !p.minimumKnown()) return null;
		BigInteger shown = p.from.fromThorFloor(p.recommendedMin1e8);
		if (p.from.to1e8(shown).compareTo(p.recommendedMin1e8) < 0) {
			shown = shown.add(BigInteger.ONE);
		}
		return shown.signum() > 0 ? shown : null;
	}

	static String rate(BigInteger paid1e8, BigInteger out1e8) {
		if (paid1e8.signum() <= 0 || out1e8.signum() <= 0) return "0";
		BigDecimal r = new BigDecimal(out1e8).divide(new BigDecimal(paid1e8),
				new MathContext(RATE_DIGITS, RoundingMode.DOWN));
		if (r.signum() == 0) return "0";
		return r.stripTrailingZeros().toPlainString();
	}

	static long minutes(long seconds) {
		return seconds <= 0 ? 0 : (seconds + 59L) / 60L;
	}

	@Nullable
	static BigDecimal value(ThorSwapService.Preview p,
			@Nullable BigDecimal receivePrice, @Nullable BigDecimal payPrice) {
		BigDecimal out = new BigDecimal(p.expectedOut1e8,
				ThorAsset.THOR_DECIMALS);
		if (receivePrice != null && receivePrice.signum() > 0) {
			return out.multiply(receivePrice);
		}
		if (payPrice == null || payPrice.signum() <= 0
				|| p.feeTotal1e8.signum() <= 0
				|| p.expectedOut1e8.signum() <= 0) {
			return null;
		}
		BigDecimal paid = new BigDecimal(p.amount1e8, ThorAsset.THOR_DECIMALS)
				.multiply(payPrice);
		return paid.multiply(new BigDecimal(p.expectedOut1e8)).divide(
				new BigDecimal(p.expectedOut1e8.add(p.feeTotal1e8)),
				MathContext.DECIMAL64);
	}
}
