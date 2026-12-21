package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletStore;
import com.professor.zerion.android.vault.wallet.btc.BtcWalletSettings;
import com.professor.zerion.android.vault.wallet.btc.WalletCredential;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.LongSupplier;

public final class EthUiProbe {

	private EthUiProbe() {
	}

	public static final class Polls implements EthWalletManager.Scheduler {

		private final List<Runnable> tasks = new ArrayList<>();
		private final List<Long> delays = new ArrayList<>();
		private final List<Boolean> cancelled = new ArrayList<>();

		@Override
		public synchronized EthWalletManager.Cancellable schedule(
				Runnable task, long delayMs) {
			int i = tasks.size();
			tasks.add(task);
			delays.add(delayMs);
			cancelled.add(false);
			return () -> {
				synchronized (Polls.this) {
					cancelled.set(i, true);
				}
			};
		}

		public synchronized int size() {
			return tasks.size();
		}

		public synchronized long delay(int i) {
			return delays.get(i);
		}

		public synchronized boolean cancelled(int i) {
			return cancelled.get(i);
		}

		public void run(int i) {
			Runnable task;
			synchronized (this) {
				task = cancelled.get(i) ? null : tasks.get(i);
			}
			if (task != null) task.run();
		}
	}

	public static final class Net {

		private final EthEndpointConfig cfg = EthEndpointConfig.defaults();
		private final EthNetFake.Node a = node();
		private final EthNetFake.Node b = node();
		private final EthNetFake fake = new EthNetFake()
				.on(cfg.readAEndpoint().url, a)
				.on(cfg.readBEndpoint().url, b);

		private static EthNetFake.Node node() {
			EthNetFake.Node n = new EthNetFake.Node();
			n.code = "0x6060";
			n.answer(EthTokens.DAI.contract, Erc20Calls.decimals(),
					FakeChainSource.word(18));
			n.answer(EthTokens.DAI.contract, Erc20Calls.symbol(),
					FakeChainSource.string("DAI"));
			n.answer(EthTokens.USDT.contract, Erc20Calls.decimals(),
					FakeChainSource.word(6));
			n.answer(EthTokens.USDT.contract, Erc20Calls.symbol(),
					FakeChainSource.string("USDT"));
			return n;
		}

		public void balance(BigInteger wei) {
			a.balance = wei;
			b.balance = wei;
		}

		public void head(long number) {
			a.head = number;
			b.head = number;
		}

		public void blockTimes(long first, long second) {
			a.blockTimestamp = first;
			b.blockTimestamp = second;
		}

		public int requests() {
			synchronized (fake) {
				return fake.calls.size();
			}
		}
	}

	public static EthWalletManager manager(VaultGate vault, WalletStore store,
			Net net, Polls polls, LongSupplier wall) {
		return new EthWalletManager(vault, store,
				WalletCredential.forSection(new BtcWalletSettings(store), wall,
						EthSettings.SECTION),
				new WalletCredential(new BtcWalletSettings(store), wall),
				new WalletBalanceCache(store, vault::isUnlocked), net.fake,
				(url, body, tag, max) -> new EthRpc.Posted(false, null),
				(url, tag) -> null, polls, wall, wall, bound -> bound / 2);
	}

	public static boolean storeLastRead(WalletStore store, String walletId,
			Map<WalletBalanceCache.Asset, EthHistory.Reading> read) {
		EthJournalStore journals = new EthJournalStore(store);
		EthHistory stored = journals.readHistory(walletId);
		if (stored == null) return false;
		Set<WalletBalanceCache.Asset> shown =
				EnumSet.noneOf(WalletBalanceCache.Asset.class);
		for (EthTokens.Token t : EthTokens.enabled()) shown.add(t.asset);
		return journals.writeHistory(walletId, EthIncoming.reconcile(
				stored.withReadings(read), EthJournal.empty(), shown));
	}

	public static EthWallet.SendResult result(EthJournal.State state) {
		return new EthWallet.SendResult(
				Collections.singletonList(new byte[32]),
				Collections.singletonList(state));
	}

	public static EthWallet.HistoryRow received(WalletBalanceCache.Asset asset,
			BigInteger amount, boolean confirming) {
		return new EthWallet.HistoryRow(EthWallet.HistoryRow.Direction.IN,
				asset, amount, null, new byte[32], null,
				EthJournal.Outcome.SUCCEEDED, BigInteger.TEN, BigInteger.TEN,
				EthPoisonGuard.Row.SHOWN, false, false, 0, confirming);
	}

	public static EthWallet.SendResult result(List<byte[]> hashes,
			List<EthJournal.State> states) {
		return new EthWallet.SendResult(new ArrayList<>(hashes),
				new ArrayList<>(states));
	}

	public static final class Row {

		private EthWallet.HistoryRow.Direction direction =
				EthWallet.HistoryRow.Direction.IN;
		private WalletBalanceCache.Asset asset = WalletBalanceCache.Asset.ETH;
		private BigInteger amount = BigInteger.ONE;
		private EthAddress counterparty;
		private byte[] hash;
		private EthJournal.State state;
		private EthJournal.Outcome outcome = EthJournal.Outcome.SUCCEEDED;
		private BigInteger block;
		private BigInteger fromBlock;
		private boolean stuck;
		private boolean replaceable;
		private long createdAt;
		private boolean confirming;
		private boolean provisional;
		private BigInteger feePaid;
		private BigInteger feeCap;
		private BigInteger head;
		private long blockTime;
		private long logIndex = -1L;
		private EthJournal.Kind kind;
		private EthPoisonGuard.Row visibility = EthPoisonGuard.Row.SHOWN;

		public Row visibility(EthPoisonGuard.Row v) {
			visibility = v;
			return this;
		}

		public Row kind(EthJournal.Kind k) {
			kind = k;
			return this;
		}

		public Row logIndex(long index) {
			logIndex = index;
			return this;
		}

		public Row direction(EthWallet.HistoryRow.Direction d) {
			direction = d;
			return this;
		}

		public Row asset(WalletBalanceCache.Asset a) {
			asset = a;
			return this;
		}

		public Row amount(BigInteger a) {
			amount = a;
			return this;
		}

		public Row counterparty(EthAddress a) {
			counterparty = a;
			return this;
		}

		public Row hash(byte[] h) {
			hash = h;
			return this;
		}

		public Row state(EthJournal.State s) {
			state = s;
			return this;
		}

		public Row outcome(EthJournal.Outcome o) {
			outcome = o;
			return this;
		}

		public Row blocks(long from, long to) {
			fromBlock = BigInteger.valueOf(from);
			block = BigInteger.valueOf(to);
			return this;
		}

		public Row block(long number) {
			fromBlock = null;
			block = BigInteger.valueOf(number);
			return this;
		}

		public Row stuck() {
			stuck = true;
			return this;
		}

		public Row replaceable() {
			replaceable = true;
			return this;
		}

		public Row createdAt(long ms) {
			createdAt = ms;
			return this;
		}

		public Row confirming() {
			confirming = true;
			return this;
		}

		public Row provisional() {
			provisional = true;
			return this;
		}

		public Row feePaid(BigInteger wei) {
			feePaid = wei;
			return this;
		}

		public Row feeCap(BigInteger wei) {
			feeCap = wei;
			return this;
		}

		public Row head(long number) {
			head = BigInteger.valueOf(number);
			return this;
		}

		public Row blockTime(long seconds) {
			blockTime = seconds;
			return this;
		}

		public EthWallet.HistoryRow build() {
			return new EthWallet.HistoryRow(direction, asset, amount,
					counterparty, hash, state, outcome, block, fromBlock,
					visibility, stuck, replaceable, createdAt,
					confirming, provisional, feePaid, feeCap, head, blockTime,
					logIndex).as(kind);
		}
	}

	public static EthBalances balances(
			Map<WalletBalanceCache.Asset, BigInteger> amounts) {
		return new EthBalances(amounts, Collections.emptySet(), BigInteger.ONE,
				1L);
	}
}
