package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;

import org.bouncycastle.util.encoders.Hex;
import org.junit.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nullable;

import static com.professor.zerion.android.vault.wallet.eth.EthFixture.DEST;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.ETH;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OTHER;
import static com.professor.zerion.android.vault.wallet.eth.EthFixture.OWN;

public class EthRandomRowsTest {

	private static final int RUNS = 300;
	private static final long[] MORE = {506, 2278};
	private static final long MIX = 0x9E3779B97F4A7C15L;
	private static final WalletBalanceCache.Asset DAI =
			WalletBalanceCache.Asset.DAI;
	private static final WalletBalanceCache.Asset ETHER =
			WalletBalanceCache.Asset.ETH;
	private static final BigInteger FEE = BigInteger.valueOf(21_000)
			.multiply(FakeChainSource.GWEI.multiply(BigInteger.TEN));
	private static final BigInteger CENT = ETH.divide(BigInteger.valueOf(100));
	private static final long[] TOKEN_AMOUNTS = {30, 30, 20, 50, 7};
	private static final long[] ETH_AMOUNTS = {200, 200, 50, 125, 3};
	private static final EthAddress ROUTER =
			EthAddressGuard.depositRouters().get(0);

	private static BigInteger n(long v) {
		return BigInteger.valueOf(v);
	}

	private static final class Pay {

		final boolean token;
		final BigInteger amount;
		final int tag;
		long block;

		Pay(boolean token, BigInteger amount, int tag, long block) {
			this.token = token;
			this.amount = amount;
			this.tag = tag;
			this.block = block;
		}
	}

	private static final class Own {

		final int tag;
		final long nonce;
		final EthJournal.Kind kind;
		final boolean token;
		final BigInteger value;
		final BigInteger amount;
		long block = -1;
		int status = 1;
		byte fork = 7;

		Own(int tag, long nonce, EthJournal.Kind kind, boolean token,
				BigInteger value, BigInteger amount) {
			this.tag = tag;
			this.nonce = nonce;
			this.kind = kind;
			this.token = token;
			this.value = value;
			this.amount = amount;
		}

		boolean mined() {
			return block >= 0;
		}
	}

	private static final class Failed extends RuntimeException {

		Failed(String message) {
			super(message);
		}
	}

	private static final class Run {

		final long seed;
		final Random rnd;
		final EthFixture f = new EthFixture("pw");
		final boolean restored;
		final boolean harsh;
		@Nullable
		final BigInteger start;
		final BigInteger ethBase;
		final BigInteger daiBase;
		final List<Pay> pays = new ArrayList<>();
		final List<Own> owns = new ArrayList<>();
		EthWallet wallet;
		long head;
		long top;
		long finalized;
		long lastMined;
		long readTop;
		int tags = 1;
		long nonces;
		int step;
		boolean quiet;
		boolean checked;
		int streak;
		String at = "start";

		Run(long seed) throws Exception {
			this.seed = seed;
			rnd = new Random(seed * MIX);
			restored = seed % 2 != 0;
			harsh = seed % 4 >= 2;
			int[] ranges = {5, 100, 1000};
			f.source.logRange = ranges[rnd.nextInt(ranges.length)];
			head = 5000 + rnd.nextInt(1000);
			top = head;
			if (restored) {
				long[] backs = {30, 400, 3000};
				long back = backs[rnd.nextInt(backs.length)];
				if (f.source.logRange == 5 && back > 400) back = 2000;
				start = n(head - back);
				ethBase = ETH.multiply(n(5));
				daiBase = n(100);
				int old = rnd.nextInt(4);
				for (int i = 0; i < old; i++) {
					long span = back - 13;
					pays.add(new Pay(true, tokenAmount(), tags++,
							head - back + (long) (rnd.nextDouble() * span)));
				}
			} else {
				f.journals.writeHistory(f.walletId,
						EthHistory.fresh(BigInteger.ZERO));
				start = null;
				ethBase = BigInteger.ZERO;
				daiBase = BigInteger.ZERO;
				int early = rnd.nextInt(3);
				for (int i = 0; i < early; i++) {
					boolean token = rnd.nextBoolean();
					pays.add(new Pay(token, token ? tokenAmount() : ethAmount(),
							tags++, head - rnd.nextInt(40)));
				}
			}
			wallet = created();
		}

		EthWallet created() {
			return new EthWallet(f.walletId, OWN, f.source, f.journals, null,
					start, f.wall::get);
		}

		EthWallet reopened() {
			FakeChainSource dead = new FakeChainSource();
			dead.failing.add("*");
			dead.failure = EthSourceException.Reason.UNREACHABLE;
			return new EthWallet(f.walletId, OWN, dead, f.journals, null,
					start, f.wall::get);
		}

		BigInteger tokenAmount() {
			return n(TOKEN_AMOUNTS[rnd.nextInt(TOKEN_AMOUNTS.length)]);
		}

		BigInteger ethAmount() {
			return CENT.multiply(n(ETH_AMOUNTS[rnd.nextInt(ETH_AMOUNTS.length)]));
		}

		TreeMap<Long, BigInteger> steps(boolean token) {
			TreeMap<Long, BigInteger> delta = new TreeMap<>();
			delta.put(0L, token ? daiBase : ethBase);
			for (Pay p : pays) {
				if (p.token == token) add(delta, p.block, p.amount);
			}
			for (Own o : owns) {
				if (!o.mined()) continue;
				if (!token) {
					add(delta, o.block, FEE.negate());
					if (o.status == 1) add(delta, o.block, o.value.negate());
				} else if (o.token && o.status == 1) {
					add(delta, o.block, o.amount.negate());
				}
			}
			TreeMap<Long, BigInteger> out = new TreeMap<>();
			BigInteger sum = BigInteger.ZERO;
			for (java.util.Map.Entry<Long, BigInteger> e : delta.entrySet()) {
				sum = sum.add(e.getValue());
				out.put(e.getKey(), sum);
			}
			return out;
		}

		void add(TreeMap<Long, BigInteger> delta, long block, BigInteger v) {
			BigInteger known = delta.get(block);
			delta.put(block, known == null ? v : known.add(v));
		}

		boolean valid() {
			for (boolean token : new boolean[] {false, true}) {
				for (BigInteger v : steps(token).values()) {
					if (v.signum() < 0) return false;
				}
			}
			return true;
		}

		BigInteger held(boolean token) {
			return steps(token).floorEntry(head).getValue();
		}

		List<EthChainSource.Log> moved(Own o) {
			if (!o.token || o.status != 1) return Collections.emptyList();
			EthAddress to = o.kind == EthJournal.Kind.ROUTER_DEPOSIT ? ROUTER
					: DEST;
			return Collections.singletonList(FakeChainSource.transferLog(
					EthTokens.DAI, OWN, to, o.amount, EthJournalTest.hash(o.tag),
					0, o.block));
		}

		void sync() {
			f.source.head = n(head);
			finalized = Math.max(finalized, head - 64);
			f.source.finalized = n(finalized);
			TreeMap<BigInteger, BigInteger> wei = new TreeMap<>();
			for (java.util.Map.Entry<Long, BigInteger> e
					: steps(false).entrySet()) {
				wei.put(n(e.getKey()), e.getValue());
			}
			f.source.balanceSteps.put(OWN, wei);
			f.source.callSteps.clear();
			for (java.util.Map.Entry<Long, BigInteger> e
					: steps(true).entrySet()) {
				f.source.tokenBalanceFrom(EthTokens.DAI, OWN, e.getKey(),
						e.getValue());
			}
			f.source.tokenBalanceFrom(EthTokens.USDT, OWN, 0, BigInteger.ZERO);
			f.source.logs.clear();
			for (Pay p : pays) {
				if (!p.token) continue;
				f.source.logs.add(FakeChainSource.transferLog(EthTokens.DAI,
						OTHER, OWN, p.amount, EthJournalTest.hash(p.tag), 0,
						p.block));
			}
			f.source.receipts.clear();
			Set<Long> used = new HashSet<>();
			for (Own o : owns) {
				if (!o.mined()) continue;
				f.source.logs.addAll(moved(o));
				if (o.block > head) continue;
				used.add(o.nonce);
				f.source.receipt(EthJournalTest.hash(o.tag), o.status, o.block,
						o.fork, moved(o));
			}
			BigInteger consumed = n(used.size());
			f.source.nonces = new EthChainSource.Nonces(consumed, consumed,
					consumed);
		}

		List<Own> waiting() {
			List<Own> out = new ArrayList<>();
			Set<Long> done = new HashSet<>();
			for (Own o : owns) if (o.mined()) done.add(o.nonce);
			for (Own o : owns) if (!done.contains(o.nonce)) out.add(o);
			return out;
		}

		void record(Own o, @Nullable Own replaced) throws Exception {
			EthAddress to;
			WalletBalanceCache.Asset asset = o.token ? DAI : null;
			switch (o.kind) {
				case TOKEN_TRANSFER:
					to = EthTokens.DAI.contract;
					break;
				case ROUTER_DEPOSIT:
					to = ROUTER;
					break;
				case CANCEL:
					to = OWN;
					break;
				default:
					to = DEST;
					break;
			}
			EthTx tx = EthTx.mainnet(n(o.nonce), BigInteger.ONE, BigInteger.TEN,
					n(21_000), to, o.value, new byte[0]);
			EthJournal.Record r = EthJournal.Record.signed(
					EthJournalTest.hash(o.tag), tx, o.kind, asset, DEST,
					o.token ? o.amount : o.value, new byte[] {2, 3, 4},
					replaced == null ? null : EthJournalTest.hash(replaced.tag),
					"0011223344556677", null, 1000).unmined(
					EthJournal.State.SENT, 1001);
			f.journals.writeDurably(f.walletId, f.journal().put(r));
			owns.add(o);
		}

		void send() throws Exception {
			if (waiting().size() >= 3) return;
			int kind = rnd.nextInt(4);
			boolean token = kind == 1 || kind == 3;
			BigInteger have = held(token);
			BigInteger want = token ? tokenAmount().min(n(10 + rnd.nextInt(30)))
					: CENT.multiply(n(1 + rnd.nextInt(60)));
			if (have.compareTo(token ? want : want.add(FEE)) < 0) return;
			if (held(false).compareTo(FEE) < 0) return;
			EthJournal.Kind k = kind == 0 ? EthJournal.Kind.ETH_TRANSFER
					: kind == 1 ? EthJournal.Kind.TOKEN_TRANSFER
					: EthJournal.Kind.ROUTER_DEPOSIT;
			record(new Own(tags++, nonces++, k, token,
					token ? BigInteger.ZERO : want,
					token ? want : BigInteger.ZERO), null);
		}

		void replace() throws Exception {
			List<Own> open = waiting();
			if (open.isEmpty() || open.size() >= 5) return;
			Own o = open.get(rnd.nextInt(open.size()));
			if (rnd.nextBoolean()) {
				record(new Own(tags++, o.nonce, o.kind, o.token, o.value,
						o.amount), o);
			} else {
				record(new Own(tags++, o.nonce, EthJournal.Kind.CANCEL, false,
						BigInteger.ZERO, BigInteger.ZERO), o);
			}
		}

		boolean mine(boolean mayFail) {
			List<Own> open = waiting();
			if (open.isEmpty()) return false;
			long lowest = Long.MAX_VALUE;
			for (Own o : open) lowest = Math.min(lowest, o.nonce);
			List<Own> group = new ArrayList<>();
			for (Own o : open) if (o.nonce == lowest) group.add(o);
			Own o = group.get(rnd.nextInt(group.size()));
			o.block = Math.max(Math.max(lastMined, readTop + 1),
					head - rnd.nextInt(2));
			o.fork = (byte) (7 + rnd.nextInt(3));
			o.status = mayFail && rnd.nextInt(5) == 0 ? 0 : 1;
			if (!valid()) {
				o.status = 0;
				if (!valid()) {
					o.block = -1;
					return false;
				}
			}
			lastMined = o.block;
			return true;
		}

		void receive(boolean token) {
			long block = Math.max(1, Math.max(top - 2, head - rnd.nextInt(3)));
			pays.add(new Pay(token, token ? tokenAmount() : ethAmount(),
					tags++, block));
		}

		void shift() {
			List<Pay> near = new ArrayList<>();
			for (Pay p : pays) if (p.block > top - 3) near.add(p);
			if (near.isEmpty()) return;
			Pay p = near.get(rnd.nextInt(near.size()));
			long old = p.block;
			p.block += 1 + rnd.nextInt(3);
			if (!valid()) p.block = old;
		}

		boolean shiftOwn() {
			Own last = null;
			for (Own o : owns) {
				if (o.mined() && (last == null || o.nonce > last.nonce)) last = o;
			}
			if (last == null || last.block <= top - 3) return false;
			long old = last.block;
			last.block += 1 + rnd.nextInt(harsh ? 8 : 3);
			if (!valid()) {
				last.block = old;
				return false;
			}
			last.fork++;
			lastMined = last.block;
			return true;
		}

		void advance() {
			if (harsh && streak > 0) {
				head += 1 + rnd.nextInt(12);
				top = Math.max(top, head);
				return;
			}
			int roll = rnd.nextInt(100);
			if (roll < 55) head += 1 + rnd.nextInt(3);
			else if (roll < 70) head += 0;
			else if (roll < 82) head += 13 + rnd.nextInt(18);
			else if (roll < 88) head += 65 + rnd.nextInt(140);
			else head = Math.max(head - 1 - rnd.nextInt(3), top - 3);
			top = Math.max(top, head);
		}

		void events() throws Exception {
			advance();
			if (rnd.nextInt(100) < 35) receive(true);
			if (rnd.nextInt(100) < 25) receive(false);
			if (rnd.nextInt(100) < 20) shift();
			if (rnd.nextInt(100) < 25) send();
			if (rnd.nextInt(100) < 10) replace();
			if (rnd.nextInt(100) < 35) mine(true);
			if (rnd.nextInt(100) < (harsh ? 30 : 8) && shiftOwn() && harsh) {
				streak = Math.max(streak, 2 + rnd.nextInt(6));
			}
			if (rnd.nextInt(100) < 5) {
				wallet = created();
				checked = false;
			}
		}

		void cycle(boolean rough) {
			sync();
			boolean read = !rough || rnd.nextInt(6) != 0;
			if (rough && streak == 0 && rnd.nextInt(100) < (harsh ? 30 : 6)) {
				streak = 1 + rnd.nextInt(5);
			}
			boolean stale = rough && streak > 0;
			if (stale) streak--;
			boolean failing = rough && !stale && quiet && rnd.nextInt(6) == 0;
			EthSourceException.Reason[] reasons = {
					EthSourceException.Reason.UNREACHABLE,
					EthSourceException.Reason.DISAGREE,
					EthSourceException.Reason.MALFORMED};
			if (failing) {
				String[] methods = {"logs", "balance", "call", "receipt", "head",
						"code", "nonces", "finalized", "*"};
				String method = methods[rnd.nextInt(methods.length)];
				f.source.failure = checked ? reasons[rnd.nextInt(reasons.length)]
						: EthSourceException.Reason.UNREACHABLE;
				f.source.failing.add(method);
			}
			quiet = !failing;
			boolean fresh = false;
			if (read) {
				wallet.refreshBalances();
				fresh = wallet.refreshedNow();
				if (fresh) readTop = Math.max(readTop, head);
			}
			at = "read";
			bounded(false);
			if (stale) {
				String[] methods = {"receipt", "receipt", "head", "finalized",
						"nonces"};
				String method = methods[rnd.nextInt(methods.length)];
				f.source.failure = checked ? reasons[rnd.nextInt(reasons.length)]
						: EthSourceException.Reason.UNREACHABLE;
				f.source.failing.add(method);
			}
			try {
				wallet.poll(read ? wallet.takeFreshHead() : null);
				if (!failing && !stale) checked = true;
			} catch (EthWalletException e) {
				quiet = quiet && failing;
			}
			f.source.failing.clear();
			at = "poll";
			bounded(fresh && !failing && !stale && head == top && settled());
			f.wall.addAndGet(12_000);
			if (!wallet.unavailableTokens().isEmpty()) {
				throw new Failed("a token was set aside");
			}
		}

		boolean settled() {
			EthHistory h = f.journals.readHistory(f.walletId);
			if (h == null || h.scannedTo == null) return false;
			if (!waiting().isEmpty()) return false;
			EthJournal journal = f.journal();
			for (Own o : owns) {
				if (!o.mined()) continue;
				EthJournal.Record r = journal.find(EthJournalTest.hash(o.tag));
				if (r == null || r.block == null) return false;
				if (r.state != EthJournal.State.CONFIRMED
						&& r.state != EthJournal.State.FINAL
						&& r.state != EthJournal.State.FAILED_ONCHAIN) {
					return false;
				}
				if (r.block.longValue() != o.block
						|| r.block.compareTo(h.scannedTo) > 0) {
					return false;
				}
			}
			return true;
		}

		BigInteger truth(WalletBalanceCache.Asset asset) {
			return arrived(asset, Long.MAX_VALUE);
		}

		BigInteger arrived(WalletBalanceCache.Asset asset, long upTo) {
			BigInteger sum = BigInteger.ZERO;
			for (Pay p : pays) {
				if (p.token != (asset == DAI) || p.block > upTo) continue;
				if (p.token && start != null && n(p.block).compareTo(start) < 0) {
					continue;
				}
				sum = sum.add(p.amount);
			}
			return sum;
		}

		BigInteger listed(EthWallet w, WalletBalanceCache.Asset asset) {
			BigInteger sum = BigInteger.ZERO;
			for (EthWallet.HistoryRow r : w.history()) {
				if (r.direction == EthWallet.HistoryRow.Direction.IN
						&& r.asset == asset) {
					sum = sum.add(r.amount);
				}
			}
			return sum;
		}

		void bounded(boolean strict) {
			EthWallet closed = reopened();
			String of = strict ? " arrived, " : ", ";
			for (WalletBalanceCache.Asset a : new WalletBalanceCache.Asset[] {
					ETHER, DAI}) {
				BigInteger most = strict ? arrived(a, head) : truth(a);
				BigInteger live = listed(wallet, a);
				if (live.compareTo(most) > 0) {
					throw new Failed(a + " lists " + live + " of " + most + of
							+ "live");
				}
				BigInteger stored = listed(closed, a);
				if (stored.compareTo(most) > 0) {
					throw new Failed(a + " lists " + stored + " of " + most + of
							+ "after a reopen");
				}
			}
		}

		void exact(EthWallet w, String who) {
			Set<String> keys = new HashSet<>();
			for (EthWallet.HistoryRow r : w.history()) {
				if (r.direction == EthWallet.HistoryRow.Direction.GAP) {
					throw new Failed("a range was left out " + who);
				}
				if (r.direction != EthWallet.HistoryRow.Direction.IN) continue;
				if (r.provisional || r.confirming) {
					throw new Failed("a row is still open " + who);
				}
				byte[] hash = r.txHash();
				String key = r.asset + ":" + (hash == null ? r.fromBlock + "-"
						+ r.block : Hex.toHexString(hash));
				if (!keys.add(key)) throw new Failed("a row is twice " + who);
			}
			for (WalletBalanceCache.Asset a : new WalletBalanceCache.Asset[] {
					ETHER, DAI}) {
				BigInteger most = truth(a);
				BigInteger got = listed(w, a);
				if (!got.equals(most)) {
					throw new Failed(a + " ends at " + got + " of " + most + " "
							+ who);
				}
			}
		}

		void finish() {
			at = "end";
			if (held(false).compareTo(ETH) < 0) {
				pays.add(new Pay(false, ETH, tags++, Math.max(1, top - 1)));
			}
			while (mine(false)) {
				step++;
			}
			if (!waiting().isEmpty()) throw new Failed("a send could not be mined");
			boolean reached = false;
			for (int i = 0; i < 150 && !reached; i++) {
				step++;
				head += 13 + rnd.nextInt(8);
				top = Math.max(top, head);
				cycle(false);
				EthHistory h = f.journals.readHistory(f.walletId);
				reached = h != null && n(head - 12).equals(h.scannedTo);
			}
			if (!reached) throw new Failed("the scan did not arrive");
			for (int i = 0; i < 8; i++) {
				step++;
				head += 20;
				top = head;
				cycle(false);
			}
			at = "end";
			EthHistory h = f.journals.readHistory(f.walletId);
			if (h == null || !h.pending().isEmpty()) {
				throw new Failed("a stored row is still open");
			}
			exact(wallet, "live");
			exact(reopened(), "after a reopen");
		}

		void run() throws Exception {
			cycle(false);
			checked = true;
			quiet = true;
			int steps = 20 + rnd.nextInt(25);
			for (step = 1; step <= steps; step++) {
				events();
				cycle(true);
			}
			finish();
		}
	}

	private static void run(long seed) {
		Run r = null;
		try {
			r = new Run(seed);
			r.run();
		} catch (Exception | AssertionError e) {
			throw new AssertionError("seed " + seed + " step "
					+ (r == null ? -1 : r.step) + " " + (r == null ? "" : r.at)
					+ ": " + e, e);
		}
	}

	@Test
	public void listedReceiptsNeverExceedWhatArrivedAndEndExact() {
		for (long seed = 1; seed <= RUNS; seed++) run(seed);
		for (long seed : MORE) run(seed);
	}
}
