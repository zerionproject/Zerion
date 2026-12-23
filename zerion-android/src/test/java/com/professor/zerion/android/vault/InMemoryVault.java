package com.professor.zerion.android.vault;

import com.professor.zerion.android.vault.model.VaultItem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

import javax.annotation.Nullable;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public final class InMemoryVault {

	public final VaultManager manager = mock(VaultManager.class);
	public volatile boolean unlocked = true;
	public volatile long lockGeneration = 1;
	public final List<Runnable> lockListeners =
			new java.util.concurrent.CopyOnWriteArrayList<>();
	public final java.util.Queue<Exception> deleteFailures =
			new java.util.concurrent.ConcurrentLinkedQueue<>();
	public volatile long lastActivityTime;
	public volatile boolean writesFail;
	public volatile boolean listFails;
	public volatile Runnable duringPasswordTry;
	private final java.util.concurrent.atomic.AtomicLong activityClock =
			new java.util.concurrent.atomic.AtomicLong(5_000L);

	private final Map<String, VaultItem> items = new LinkedHashMap<>();
	private final Map<String, byte[]> contents = new HashMap<>();
	private final Map<String, char[]> passwords = new HashMap<>();
	private long clock = 1_000_000L;

	public InMemoryVault() throws Exception {
		when(manager.vaultExists()).thenReturn(true);
		when(manager.isUnlocked()).thenAnswer(a -> unlocked);
		when(manager.getLockGeneration()).thenAnswer(a -> lockGeneration);
		when(manager.isLockedNow()).thenAnswer(a -> !unlocked);
		doAnswer(a -> {
			lockListeners.add(a.getArgument(0));
			return null;
		}).when(manager).addLockListener(any());
		doAnswer(a -> {
			lockListeners.remove((Runnable) a.getArgument(0));
			return null;
		}).when(manager).removeLockListener(any());
		when(manager.listItems()).thenAnswer(a -> {
			if (listFails) {
				throw new SecurityException(VaultManager.UNLOCK_FIRST);
			}
			touch();
			return list();
		});
		when(manager.addItem(any(), anyString(), any())).thenAnswer(a ->
				add(a.getArgument(0), a.getArgument(1), a.getArgument(2),
						null));
		when(manager.addMediaItem(any(), anyString(), any(), any()))
				.thenAnswer(a -> add(a.getArgument(0), a.getArgument(1),
						a.getArgument(2), null));
		when(manager.addItemWithPassword(any(), anyString(), any(), any()))
				.thenAnswer(a -> add(a.getArgument(0), a.getArgument(1),
						a.getArgument(2), a.getArgument(3)));
		when(manager.addMediaItemWithPassword(any(), anyString(), any(),
				any(), any())).thenAnswer(a -> add(a.getArgument(0),
				a.getArgument(1), a.getArgument(2), a.getArgument(4)));
		when(manager.getItemContent(anyString())).thenAnswer(a ->
				content(a.getArgument(0), null, false));
		when(manager.loadDocumentContentSecure(anyString())).thenAnswer(a ->
				content(a.getArgument(0), null, false));
		when(manager.getItemContentWithPassword(anyString(), any()))
				.thenAnswer(a -> content(a.getArgument(0),
						a.getArgument(1), true));
		when(manager.itemHasExtraPassword(anyString())).thenAnswer(a ->
				hasPassword(a.getArgument(0)));
		doAnswer(a -> {
			Exception failure = deleteFailures.poll();
			if (failure != null) throw failure;
			remove(a.getArgument(0));
			return null;
		}).when(manager).deleteItem(anyString());
		when(manager.withoutActivityRefresh(any())).thenAnswer(a -> {
			long saved = lastActivityTime;
			try {
				return ((Callable<?>) a.getArgument(0)).call();
			} finally {
				lastActivityTime = saved;
			}
		});
	}

	private void touch() {
		lastActivityTime = activityClock.incrementAndGet();
	}

	public void runLockListeners() {
		for (Runnable r : lockListeners) r.run();
	}

	public synchronized List<VaultItem> list() {
		return new ArrayList<>(items.values());
	}

	@Nullable
	public synchronized VaultItem named(String name) {
		for (VaultItem i : items.values()) {
			if (i.name.equals(name)) return i;
		}
		return null;
	}

	public synchronized byte[] raw(String id) {
		return contents.get(id).clone();
	}

	public synchronized int size() {
		return items.size();
	}

	private synchronized VaultItem add(VaultItem.ItemType type, String name,
			byte[] content, @Nullable char[] password) {
		if (writesFail) {
			throw new SecurityException(VaultManager.UNLOCK_FIRST);
		}
		touch();
		VaultItem created = password == null
				? VaultItem.createNew(type, name, content.length, new byte[0],
						new byte[0])
				: VaultItem.createNewWithPassword(type, name, content.length,
						new byte[0], new byte[0], new byte[16], 1, 1, 1);
		long at = ++clock;
		VaultItem item = new VaultItem(created.id, created.type, created.name,
				at, at, created.size, created.thumbnailKey,
				created.hasExtraPassword, created.extraPasswordSalt,
				created.extraPasswordMemoryKb, created.extraPasswordIterations,
				created.extraPasswordParallelism, created.encryptedKey,
				created.nonce, created.version);
		items.put(item.id, item);
		contents.put(item.id, content.clone());
		if (password != null) passwords.put(item.id, password.clone());
		return item;
	}

	private synchronized byte[] content(String id, @Nullable char[] password,
			boolean withPassword) {
		touch();
		byte[] c = contents.get(id);
		if (c == null) throw new IllegalArgumentException("no item " + id);
		char[] expected = passwords.get(id);
		Runnable during = duringPasswordTry;
		if (withPassword && during != null) during.run();
		if (withPassword && (expected == null
				|| !Arrays.equals(expected, password))) {
			throw new VaultManager.WrongItemPasswordException();
		}
		return c.clone();
	}

	private synchronized boolean hasPassword(String id) {
		touch();
		return passwords.containsKey(id);
	}

	private synchronized void remove(String id) {
		if (writesFail) {
			throw new SecurityException(VaultManager.UNLOCK_FIRST);
		}
		touch();
		items.remove(id);
		contents.remove(id);
		passwords.remove(id);
	}
}
