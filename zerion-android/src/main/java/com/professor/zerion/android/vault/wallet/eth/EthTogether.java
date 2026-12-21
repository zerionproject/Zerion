package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@NotNullByDefault
public final class EthTogether {

	public static final int MAX_QUESTIONS = 4;
	static final int MAX_THREADS = 16;
	private static final long IDLE_SECONDS = 30;
	private static final int LATER_QUEUE = 8;

	public interface Runner {
		void run(List<Runnable> tasks);
	}

	public static final Runner INLINE = tasks -> {
		for (Runnable r : tasks) r.run();
	};

	public interface Later {
		void run(Runnable task);
	}

	public static final Later NOT_LATER = task -> {
	};

	private static final class Holder {
		static final Runner THREADS = threads(MAX_THREADS);
	}

	private static final class LaterHolder {
		static final Later ONE = oneLater();
	}

	public static Later later() {
		return LaterHolder.ONE;
	}

	private static Later oneLater() {
		ThreadPoolExecutor e = new ThreadPoolExecutor(0, 1, IDLE_SECONDS,
				TimeUnit.SECONDS, new ArrayBlockingQueue<>(LATER_QUEUE),
				r -> {
					Thread t = new Thread(r, "EthStandby");
					t.setDaemon(true);
					return t;
				}, new ThreadPoolExecutor.DiscardPolicy());
		return task -> e.execute(() -> {
			try {
				task.run();
			} catch (RuntimeException ignored) {
			}
		});
	}

	private EthTogether() {
	}

	public static Runner threads() {
		return Holder.THREADS;
	}

	static Runner threads(int most) {
		return new Threads(pool(most));
	}

	private static ExecutorService pool(int most) {
		ThreadPoolExecutor e = new ThreadPoolExecutor(0, most,
				IDLE_SECONDS, TimeUnit.SECONDS, new SynchronousQueue<>(),
				r -> {
					Thread t = new Thread(r, "EthRead");
					t.setDaemon(true);
					return t;
				}, new ThreadPoolExecutor.CallerRunsPolicy());
		return e;
	}

	private static final class Threads implements Runner {

		private final ExecutorService pool;

		Threads(ExecutorService pool) {
			this.pool = pool;
		}

		@Override
		public void run(List<Runnable> tasks) {
			int n = tasks.size();
			if (n == 0) return;
			List<Future<?>> started = new ArrayList<>();
			for (int i = 0; i < n - 1; i++) {
				started.add(pool.submit(tasks.get(i)));
			}
			RuntimeException failed = null;
			Error fatal = null;
			try {
				tasks.get(n - 1).run();
			} catch (RuntimeException e) {
				failed = e;
			} catch (Error e) {
				fatal = e;
			}
			boolean interrupted = false;
			for (Future<?> f : started) {
				while (true) {
					try {
						f.get();
						break;
					} catch (InterruptedException e) {
						interrupted = true;
					} catch (ExecutionException e) {
						Throwable cause = e.getCause();
						if (cause instanceof Error) {
							if (fatal == null) fatal = (Error) cause;
						} else if (failed == null) {
							failed = cause instanceof RuntimeException
									? (RuntimeException) cause
									: new IllegalStateException("task");
						}
						break;
					}
				}
			}
			if (interrupted) Thread.currentThread().interrupt();
			if (fatal != null) throw fatal;
			if (failed != null) throw failed;
		}
	}
}
