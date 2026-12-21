package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.btc.TorJsonClient;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

@NotNullByDefault
final class EthStop {

	private static final ThreadLocal<TorJsonClient.Stop> CURRENT =
			new ThreadLocal<>();

	private EthStop() {
	}

	@Nullable
	static TorJsonClient.Stop current() {
		return CURRENT.get();
	}

	@Nullable
	static TorJsonClient.Stop enter(@Nullable TorJsonClient.Stop stop) {
		TorJsonClient.Stop outer = CURRENT.get();
		if (stop == null) {
			CURRENT.remove();
		} else {
			CURRENT.set(stop);
		}
		return outer;
	}

	static void leave(@Nullable TorJsonClient.Stop outer) {
		if (outer == null) {
			CURRENT.remove();
		} else {
			CURRENT.set(outer);
		}
	}

	static EthTogether.Runner carrying(EthTogether.Runner runner) {
		return tasks -> {
			TorJsonClient.Stop stop = CURRENT.get();
			if (stop == null) {
				runner.run(tasks);
				return;
			}
			List<Runnable> carried = new ArrayList<>();
			for (Runnable task : tasks) {
				carried.add(() -> {
					TorJsonClient.Stop outer = enter(stop);
					try {
						task.run();
					} finally {
						leave(outer);
					}
				});
			}
			runner.run(carried);
		};
	}
}
