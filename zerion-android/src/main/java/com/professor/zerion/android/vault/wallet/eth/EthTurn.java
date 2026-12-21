package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthTurn {

	interface Holder {
		void someoneWaits(boolean user);
	}

	private enum Kind {
		USER,
		CALLER,
		BACKGROUND
	}

	private final Object monitor = new Object();
	@Nullable
	private Thread owner;
	private int depth;
	private int users;
	private int callers;
	@Nullable
	private Holder holder;
	private volatile boolean userWaits;
	private volatile boolean anyoneWaits;

	void enterUser() {
		enter(Kind.USER);
	}

	void enterCaller() {
		enter(Kind.CALLER);
	}

	void enterBackground() {
		enter(Kind.BACKGROUND);
	}

	boolean userWaits() {
		return userWaits;
	}

	boolean anyoneWaits() {
		return anyoneWaits;
	}

	void hold(Holder h) {
		synchronized (monitor) {
			if (owner != Thread.currentThread()) {
				throw new IllegalStateException("turn");
			}
			holder = h;
			monitor.notifyAll();
		}
	}

	boolean heldBy(Holder h) {
		synchronized (monitor) {
			return holder == h;
		}
	}

	private boolean mustWait(Kind kind) {
		if (owner != null) return true;
		if (kind == Kind.BACKGROUND) return users + callers > 0;
		return kind == Kind.CALLER && users > 0;
	}

	private void count(Kind kind, int by) {
		if (kind == Kind.USER) users += by;
		else if (kind == Kind.CALLER) callers += by;
		userWaits = users > 0;
		anyoneWaits = users + callers > 0;
	}

	private void enter(Kind kind) {
		Thread me = Thread.currentThread();
		boolean interrupted = false;
		boolean counted = false;
		Holder told = null;
		try {
			while (true) {
				Holder tell = null;
				synchronized (monitor) {
					if (owner == me) {
						depth++;
						return;
					}
					if (!counted) {
						count(kind, 1);
						counted = true;
					}
					while (mustWait(kind)) {
						Holder h = kind == Kind.BACKGROUND ? null : holder;
						if (h != null && h != told) {
							tell = h;
							break;
						}
						try {
							monitor.wait();
						} catch (InterruptedException e) {
							interrupted = true;
						}
					}
					if (tell == null) {
						count(kind, -1);
						counted = false;
						owner = me;
						depth = 1;
						return;
					}
				}
				told = tell;
				try {
					tell.someoneWaits(kind == Kind.USER);
				} catch (RuntimeException ignored) {
				}
			}
		} finally {
			if (counted) {
				synchronized (monitor) {
					count(kind, -1);
				}
			}
			if (interrupted) me.interrupt();
		}
	}

	void exit() {
		synchronized (monitor) {
			if (owner != Thread.currentThread()) {
				throw new IllegalStateException("turn");
			}
			if (--depth > 0) return;
			owner = null;
			holder = null;
			monitor.notifyAll();
		}
	}
}
