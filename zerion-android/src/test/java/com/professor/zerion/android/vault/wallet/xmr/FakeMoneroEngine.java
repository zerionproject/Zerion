package com.professor.zerion.android.vault.wallet.xmr;

import androidx.annotation.Nullable;

public final class FakeMoneroEngine implements MoneroEngine {

	static final String FAKE_SEED =
			"aabbcc ddeeff gghhii jjkkll mmnnoo ppqqrr ssttuu vvwwxx yyzzaa "
					+ "bbccdd eeffgg hhiijj kkllmm nnoopp qqrrss ttuuvv wwxxyy "
					+ "zzaabb ccddee ffgghh iijjkk llmmnn ooppqq rrsstt uuvvww";

	boolean available = true;
	boolean createFails = false;
	@Nullable
	volatile String primaryAddress;
	@Nullable
	volatile Runnable onPrimaryAddress;
	@Nullable
	volatile java.util.concurrent.CountDownLatch restoreGate;
	@Nullable
	volatile String lastRestoreSeed;
	@Nullable
	volatile char[] lastRestoreSeedArray;
	public final java.util.concurrent.atomic.AtomicInteger restoreCalls =
			new java.util.concurrent.atomic.AtomicInteger();
	@Nullable
	volatile Runnable onBackgroundHistory;
	int restoreStatusForBadSeed = 1;
	int openCount = 0;
	int closeCount = 0;

	@Override
	public boolean isAvailable() {
		return available;
	}

	@Nullable
	@Override
	public Session create(String path, char[] password, String language) {
		if (!available || createFails) return null;
		touch(path);
		touch(path + ".keys");
		return new FakeSession(0, path, false);
	}

	@Nullable
	@Override
	public Session restore(String path, char[] password, char[] seed,
			long restoreHeight, char[] seedOffset) {
		if (!available) return null;
		restoreCalls.incrementAndGet();
		viewFileDamaged = false;
		java.util.concurrent.CountDownLatch gate = restoreGate;
		if (gate != null) {
			boolean interrupted = false;
			while (true) {
				try {
					gate.await();
					break;
				} catch (InterruptedException e) {
					interrupted = true;
				}
			}
			if (interrupted) Thread.currentThread().interrupt();
		}
		lastRestoreSeedArray = seed;
		lastRestoreSeed = new String(seed);
		String s = new String(seed).trim();
		boolean valid = s.split("\\s+").length == 25;
		openCount++;
		if (valid) {
			touch(path);
			touch(path + ".keys");
		}
		return new FakeSession(valid ? 0 : restoreStatusForBadSeed, path, false);
	}

	@Nullable
	public volatile FakeSession lastBackgroundOpened;
	@Nullable
	public volatile FakeSession lastSpendOpened;

	public volatile boolean viewFileDamaged = false;
	@Nullable
	public volatile Runnable onBackgroundOpen;
	public volatile long daemonHeightForNewSessions = 0;
	public volatile long spendBlockchainHeightForNewSessions = 3_750_000L;
	final java.util.Map<String, java.util.List<XmrTxInfo>> storedOutgoing =
			new java.util.concurrent.ConcurrentHashMap<>();
	public volatile boolean storeSkipsBackgroundCache = false;
	@Nullable
	public volatile java.util.List<XmrTxInfo> spendOutgoingForNewSessions;

	@Nullable
	@Override
	public Session open(String path, char[] password) {
		if (!available) return null;
		openCount++;
		boolean bg = path.endsWith(".background");
		if (bg && viewFileDamaged) return new FakeSession(1, path, true);
		Runnable opened = onBackgroundOpen;
		if (bg && opened != null) opened.run();
		FakeSession s = new FakeSession(0, path, bg);
		s.daemonHeightValue = daemonHeightForNewSessions;
		if (!bg) s.blockchainHeightValue = spendBlockchainHeightForNewSessions;
		if (!bg) s.unlockedValue = unlockedForNewSpendSessions;
		java.util.List<XmrTxInfo> spent = spendOutgoingForNewSessions;
		if (!bg && spent != null) s.outgoing = new java.util.ArrayList<>(spent);
		java.util.List<XmrTxInfo> written = storedOutgoing.get(s.walletBase());
		if (bg && written != null) s.outgoing = new java.util.ArrayList<>(written);
		if (bg) lastBackgroundOpened = s;
		else lastSpendOpened = s;
		return s;
	}

	private static void touch(String path) {
		try {
			java.io.File f = new java.io.File(path);
			if (!f.isAbsolute()) return;
			java.io.File parent = f.getParentFile();
			if (parent != null) parent.mkdirs();
			if (!f.exists()) {
				new java.io.FileOutputStream(f).close();
			}
		} catch (Exception ignored) {
		}
	}

	@Override
	public boolean validateAddress(String address) {
		return available && (address.startsWith("4") || address.startsWith("8"))
				&& address.length() > 90;
	}

	@Override
	public AddressKind addressKind(String address) {
		if (!validateAddress(address)) return AddressKind.INVALID;
		if (address.length() > 100) return AddressKind.INTEGRATED;
		return address.startsWith("8") ? AddressKind.SUBADDRESS
				: AddressKind.STANDARD;
	}

	public static final class FakePrepared implements Prepared {
		public java.util.List<String> ids = new java.util.ArrayList<>();
		public long fee, amount, dust, count, change;
		public int status;
		public String error = "fake";
		public boolean disposed;
		public int commits;
		public boolean commitResult = true;
		public boolean commitThrows = false;
		public int inspections;
		@Nullable
		FakeSession owner;
		@Nullable
		public Runnable onInspect;

		private void inspected() {
			inspections++;
			if (onInspect != null) onInspect.run();
		}

		@Override
		public int status() {
			return disposed ? -1 : status;
		}

		@Nullable
		@Override
		public String errorString() {
			return status == 0 ? "" : error;
		}

		@Override
		public long feeAtomic() {
			inspected();
			return disposed ? -1 : fee;
		}

		@Override
		public long amountAtomic() {
			inspected();
			return disposed ? -1 : amount;
		}

		@Override
		public String txId() {
			return disposed || ids.isEmpty() ? "" : ids.get(0);
		}

		@Override
		public java.util.List<String> txIds() {
			inspected();
			return disposed ? new java.util.ArrayList<>()
					: new java.util.ArrayList<>(ids);
		}

		@Override
		public long txCount() {
			inspected();
			return disposed ? NativeMonero.LONG_ERR : count;
		}

		@Override
		public long dustAtomic() {
			inspected();
			return disposed ? NativeMonero.LONG_ERR : dust;
		}

		@Override
		public long changeAtomic() {
			return disposed ? NativeMonero.LONG_ERR : change;
		}

		@Override
		public boolean commit() {
			if (disposed) return false;
			commits++;
			if (commitThrows) throw new IllegalStateException("circuit dropped");
			if (commitResult && owner != null) {
				for (String id : ids) {
					owner.outgoing.add(XmrTxInfo.parse(id + ",1," + amount + ","
							+ fee + ",3750000,1700000500,0,0,0,0"));
				}
			}
			return commitResult;
		}

		@Override
		public boolean isDisposed() {
			return disposed;
		}

		public int closes;

		@Override
		public void close() {
			disposed = true;
			closes++;
		}
	}

	volatile boolean refreshIdle = true;
	volatile boolean failSpendInit = false;
	@Nullable
	public volatile Prepared preparedForNewSessions;
	public volatile long unlockedForNewSpendSessions = 0;
	@Nullable
	public volatile java.util.function.LongFunction<Prepared> preparer;
	public final java.util.List<Prepared> handedOut =
			java.util.Collections.synchronizedList(new java.util.ArrayList<>());
	public final java.util.List<Long> preparedAmounts =
			java.util.Collections.synchronizedList(new java.util.ArrayList<>());
	@Nullable
	volatile long[] lookupCodes;

	private java.util.List<XmrTxLookup> fakeLookup(java.util.List<String> ids) {
		return XmrTxLookup.decode(ids, lookupCodes);
	}

	final class FakeSession implements Session {
		private final int status;
		private final String basePath;
		private final boolean background;
		boolean closed = false;
		int subaddresses = 1;

		FakeSession(int status) {
			this(status, "", false);
		}

		FakeSession(int status, String basePath, boolean background) {
			this.status = status;
			this.basePath = basePath;
			this.background = background;
		}

		private String walletBase() {
			return basePath.endsWith(".background")
					? basePath.substring(0, basePath.length() - ".background"
							.length())
					: basePath;
		}

		@Override
		public int status() {
			return status;
		}

		@Nullable
		@Override
		public String errorString() {
			return status == 0 ? "" : "fake error";
		}

		@Override
		public char[] seed(char[] seedOffset) {
			return background ? new char[0] : FAKE_SEED.toCharArray();
		}

		@Override
		public String address(long account, long subaddress) {
			Runnable asked = onPrimaryAddress;
			if (asked != null && account == 0 && subaddress == 0) {
				asked.run();
			}
			String fixed = primaryAddress;
			if (fixed != null && account == 0 && subaddress == 0) {
				return fixed;
			}
			String h = Integer.toHexString(walletBase().hashCode());
			StringBuilder sb = new StringBuilder();
			sb.append(subaddress == 0 ? "4" : "8").append(account)
					.append(subaddress).append(h);
			while (sb.length() < 95) sb.append('0');
			return sb.toString();
		}

		@Override
		public void addSubaddress(long account, String label) {
			subaddresses++;
		}

		@Override
		public long numSubaddresses(long account) {
			return subaddresses;
		}

		@Nullable
		public String lastProxy;
		public boolean lastTrusted;
		public volatile long daemonHeightValue = 0;
		public volatile long refreshFromHeight = -1;
		public final java.util.concurrent.atomic.AtomicInteger pauseCalls =
				new java.util.concurrent.atomic.AtomicInteger();
		public final java.util.concurrent.atomic.AtomicInteger startCalls =
				new java.util.concurrent.atomic.AtomicInteger();
		public final java.util.concurrent.atomic.AtomicInteger interruptCalls =
				new java.util.concurrent.atomic.AtomicInteger();
		public final java.util.concurrent.atomic.AtomicInteger rescanCalls =
				new java.util.concurrent.atomic.AtomicInteger();
		public final java.util.List<String> refreshLog =
				java.util.Collections.synchronizedList(
						new java.util.ArrayList<>());
		public volatile java.util.List<XmrTxInfo> outgoing =
				new java.util.ArrayList<>();
		@Override
		public void setRecoveringFromSeed(boolean recovering) {
			if (recovering) refreshLog.add("recovering");
		}

		@Override
		public boolean init(String d, String p, boolean t) {
			refreshLog.add("init");
			lastProxy = p;
			lastTrusted = t;
			return background || !failSpendInit;
		}

		@Override
		public void setRefreshFromHeight(long height) {
			refreshFromHeight = height;
		}

		@Override
		public boolean refresh() {
			return true;
		}

		@Override
		public void setAutoRefreshInterval(int millis) {
		}

		@Override
		public void startRefresh() {
			refreshLog.add("start");
			startCalls.incrementAndGet();
		}

		@Override
		public void pauseRefresh() {
			refreshLog.add("pause");
			pauseCalls.incrementAndGet();
		}

		@Override
		public void interruptRefresh() {
			refreshLog.add("interrupt");
			interruptCalls.incrementAndGet();
		}

		@Override
		public boolean rescanBlockchain() {
			refreshLog.add("rescan@" + refreshFromHeight);
			rescanCalls.incrementAndGet();
			return true;
		}

		@Override
		public boolean trustedDaemon() {
			return lastTrusted;
		}

		public volatile long blockchainHeightValue = 0;

		@Override
		public long blockchainHeight() {
			return blockchainHeightValue;
		}

		@Override
		public long daemonHeight() {
			return daemonHeightValue;
		}

		@Override
		public boolean isSynchronized() {
			return false;
		}

		@Override
		public void stopRefresh() {
		}

		@Override
		public int connectionStatus() {
			return 1;
		}

		@Override
		public long balance(long account) {
			return 0;
		}

		public volatile long unlockedValue = 0;

		@Override
		public long unlockedBalance(long account) {
			return unlockedValue;
		}

		@Override
		public java.util.List<XmrTxInfo> history() {
			Runnable hook = background ? onBackgroundHistory : null;
			if (hook != null) {
				onBackgroundHistory = null;
				hook.run();
			}
			return new java.util.ArrayList<>(outgoing);
		}

		@Nullable
		public Prepared nextPrepared;
		public int prepareCalls;

		@Nullable
		@Override
		public Prepared prepare(String a, long amt, int pri, long acc) {
			Prepared p = prepareTrial(a, amt, pri, acc);
			if (p != null && p.status() != 0) {
				p.close();
				return null;
			}
			return p;
		}

		@Nullable
		@Override
		public Prepared prepareTrial(String a, long amt, int pri, long acc) {
			prepareCalls++;
			if (closed) return null;
			java.util.function.LongFunction<Prepared> make = preparer;
			Prepared p = make != null ? make.apply(amt)
					: nextPrepared != null ? nextPrepared
					: preparedForNewSessions;
			if (p instanceof FakePrepared) ((FakePrepared) p).owner = this;
			preparedAmounts.add(amt);
			if (p != null) handedOut.add(p);
			return p;
		}

		@Override
		public boolean waitRefreshIdle(long timeoutMs) {
			return !closed && refreshIdle;
		}

		@Override
		public java.util.List<XmrTxLookup> lookupTxs(
				java.util.List<String> txids, long timeoutMs) {
			return fakeLookup(txids);
		}

		public volatile int storeCalls = 0;

		@Override
		public boolean store(String path) {
			storeCalls++;
			touch(path);
			touch(path + ".keys");
			if (!background && !storeSkipsBackgroundCache) {
				storedOutgoing.put(walletBase(),
						new java.util.ArrayList<>(outgoing));
			}
			return true;
		}

		boolean backgroundSyncing = false;

		@Override
		public boolean setupBackgroundSync(char[] walletPassword,
				char[] backgroundPassword) {
			touch(walletBase() + ".background");
			touch(walletBase() + ".background.keys");
			return true;
		}

		@Override
		public boolean startBackgroundSync() {
			backgroundSyncing = true;
			return true;
		}

		@Override
		public boolean stopBackgroundSync(char[] walletPassword) {
			backgroundSyncing = false;
			return true;
		}

		@Override
		public boolean isBackgroundSyncing() {
			return backgroundSyncing;
		}

		@Override
		public boolean isBackgroundWallet() {
			return background;
		}

		@Override
		public int backgroundSyncType() {
			return 2;
		}

		@Override
		public boolean setPassword(char[] password) {
			return true;
		}

		public boolean persistFails = false;

		@Override
		public boolean closePersisting() {
			closed = true;
			closeCount++;
			return !persistFails;
		}

		@Override
		public void close() {
			closed = true;
			closeCount++;
		}
	}
}
