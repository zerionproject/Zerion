package com.professor.zerion.android.vault.wallet.eth;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.WalletCoin;
import com.professor.zerion.android.vault.wallet.xmr.VaultGate;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

final class EthFixture {

	static final EthAddress OWN =
			EthAddress.parse("0x9858EfFD232B4033E47d90003D41EC34EcaEda94");
	static final EthAddress DEST =
			EthAddress.parse("0x5aAeb6053F3E94C9b9A09f33669435E7Ef1BeAed");
	static final EthAddress OTHER =
			EthAddress.parse("0xfB6916095ca1df60bB79Ce92cE3Ea74c37c5d359");
	static final BigInteger ETH = new BigInteger("1000000000000000000");

	static final class Vault implements VaultGate {

		volatile boolean unlocked = true;
		volatile long generation = 7;
		final List<Runnable> listeners = new ArrayList<>();

		@Override
		public boolean isUnlocked() {
			return unlocked;
		}

		@Override
		public boolean isLockedNow() {
			return !unlocked;
		}

		@Override
		public long getLockGeneration() {
			return generation;
		}

		@Override
		public void addLockListener(Runnable listener) {
			listeners.add(listener);
		}

		@Override
		public void removeLockListener(Runnable listener) {
			listeners.remove(listener);
		}

		void lock() {
			unlocked = false;
			generation++;
			for (Runnable r : listeners) r.run();
		}
	}

	static final class Guard implements EthSendGate.Guard {

		volatile long epoch = 3;
		volatile boolean valid = true;
		@Nullable
		volatile String wallet;

		@Override
		public long sessionEpoch() {
			return epoch;
		}

		@Override
		public boolean sessionValid() {
			return valid;
		}

		@Nullable
		@Override
		public String currentWalletId() {
			return wallet;
		}
	}

	final EthFakeStore store = new EthFakeStore();
	final FakeChainSource source = new FakeChainSource();
	final EthJournalStore journals = new EthJournalStore(store);
	final Vault vault = new Vault();
	final Guard guard = new Guard();
	final AtomicLong monotonic = new AtomicLong(10_000);
	final AtomicLong wall = new AtomicLong(1_765_800_000_000L);
	final String walletId;
	final EthSendGate gate;
	final EthWallet wallet;

	EthFixture() {
		this(null);
	}

	EthFixture(@Nullable String password) {
		walletId = store.addWallet(WalletCoin.ETH, EthFakeStore.WORDS,
				password);
		guard.wallet = walletId;
		gate = new EthSendGate(store::loadMnemonicChars, guard,
				monotonic::get, vault, false, 30_000);
		wallet = new EthWallet(walletId, OWN, source, journals, null,
				BigInteger.valueOf(500), wall::get);
		source.tokensOk();
		source.balances.put(OWN, ETH);
	}

	EthJournal journal() {
		return journals.read(walletId).journal;
	}

	EthWallet.SendRequest eth(BigInteger amount) {
		return new EthWallet.SendRequest(WalletBalanceCache.Asset.ETH,
				DEST.toChecksumString(), amount, false, false, null, false);
	}

	EthWallet.SendRequest token(WalletBalanceCache.Asset asset,
			BigInteger amount) {
		return new EthWallet.SendRequest(asset, DEST.toChecksumString(),
				amount, false, false, null, false);
	}

	EthSendPlan prepareEth() throws EthWalletException {
		return wallet.prepare(eth(ETH.divide(BigInteger.TEN)), null, "USD");
	}

	EthWallet.SendResult sendEth() throws EthWalletException {
		EthSendPlan plan = prepareEth();
		EthSendGate.Authorization auth = gate.authorize(plan, null);
		return wallet.send(gate, auth, plan);
	}
}
