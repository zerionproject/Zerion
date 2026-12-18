package com.professor.zerion.android.vault.wallet.xmr;

import com.professor.zerion.android.vault.ui.Event;

import java.io.File;
import java.nio.file.Files;
import java.util.Collections;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

public final class XmrScreenKit {

	public static final String DESTINATION =
			"42ey1afDFnn4886T7196doS9GPMzexD9gXpsZJDwVjeRVdFCSoHnv7KPbBeGpzJBzHRCAs9UxqeoyFQMYbqSWYTfJJQAWDm";
	private static final String NODE =
			"2chk3x3x2iyreog6y2vhljpraqmwiqdmmafhiiab443t7xyfeadqfuad.onion:18089";
	private static final String SENT =
			"1111111111111111111111111111111111111111111111111111111111111111";

	public final FakeMoneroEngine engine = new FakeMoneroEngine();
	public final XmrWalletManager manager;
	private final ExecutorService thread = Executors.newSingleThreadExecutor();
	private final ExecutorService cryptoThread =
			Executors.newSingleThreadExecutor();
	private final File base;
	@Nullable
	private volatile CountDownLatch held;
	@Nullable
	private volatile CountDownLatch cryptoHeld;

	public XmrScreenKit(VaultGate vault, XmrStore store) throws Exception {
		base = Files.createTempDirectory("xmrscreens").toFile();
		Executor session = task -> thread.execute(() -> {
			CountDownLatch h = held;
			if (h != null) {
				try {
					h.await(60, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
			task.run();
		});
		Executor crypto = task -> {
			CountDownLatch h = cryptoHeld;
			if (h == null) {
				task.run();
				return;
			}
			cryptoThread.execute(() -> {
				try {
					h.await(60, TimeUnit.SECONDS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				task.run();
			});
		};
		manager = new XmrWalletManager(base, vault, store, engine, crypto,
				session);
		manager.bindToSection();
		manager.setTorSocksPort(9050);
		manager.setSyncNodes(Collections.singletonList(
				XmrNode.parse(NODE, XmrNode.Source.VETTED, false)));
	}

	public void hold() {
		held = new CountDownLatch(1);
	}

	public void release() {
		CountDownLatch h = held;
		held = null;
		if (h != null) h.countDown();
	}

	public void holdCrypto() {
		cryptoHeld = new CountDownLatch(1);
	}

	public void releaseCrypto() throws Exception {
		CountDownLatch h = cryptoHeld;
		cryptoHeld = null;
		if (h != null) h.countDown();
		cryptoThread.submit(() -> {
		}).get(60, TimeUnit.SECONDS);
	}

	public boolean seedHeld() throws Exception {
		java.lang.reflect.Field f =
				XmrWalletManager.class.getDeclaredField("pendingSeed");
		f.setAccessible(true);
		return f.get(manager) != null;
	}

	@Nullable
	public String created() {
		Event<String> reveal = manager.getSeedReveal().getValue();
		String id = reveal == null ? null : reveal.getIfNotHandled();
		if (id != null) {
			char[] seed = manager.takePendingSeed(id);
			if (seed != null) java.util.Arrays.fill(seed, '\0');
		}
		return id;
	}

	public FakeMoneroEngine.FakePrepared stageSend() {
		FakeMoneroEngine.FakePrepared p = new FakeMoneroEngine.FakePrepared();
		p.ids.add(SENT);
		p.count = 1;
		p.amount = 1_000_000_000_000L;
		p.fee = 30_000_000L;
		p.dust = 0;
		p.change = 500_000_000L;
		engine.preparedForNewSessions = p;
		return p;
	}

	public void stopSendClock() {
		manager.setSendClock(() -> 1_000_000L);
	}

	@Nullable
	public XmrSendUiState.Kind sendKind() {
		XmrSendUiState st = manager.getSendState().getValue();
		return st == null ? null : st.kind;
	}

	public boolean viewOpenedAfter(@Nullable Object earlier) {
		return engine.lastBackgroundOpened != null
				&& engine.lastBackgroundOpened != earlier;
	}

	@Nullable
	public Object view() {
		return engine.lastBackgroundOpened;
	}

	public void close() {
		release();
		CountDownLatch h = cryptoHeld;
		cryptoHeld = null;
		if (h != null) h.countDown();
		MoneroSectionGuard.onClose(null);
		manager.closeSession();
		thread.shutdownNow();
		cryptoThread.shutdownNow();
		delete(base);
	}

	private static void delete(File f) {
		File[] kids = f.listFiles();
		if (kids != null) for (File k : kids) delete(k);
		f.delete();
	}
}
