package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.WalletBalanceCache;
import com.professor.zerion.android.vault.wallet.eth.EthAddress;
import com.professor.zerion.android.vault.wallet.eth.EthEndpoint;
import com.professor.zerion.android.vault.wallet.eth.EthEndpointConfig;
import com.professor.zerion.android.vault.wallet.eth.EthSendGate;
import com.professor.zerion.android.vault.wallet.eth.EthSendPlan;
import com.professor.zerion.android.vault.wallet.eth.EthSwapRig;
import com.professor.zerion.android.vault.wallet.eth.EthWallet;
import com.professor.zerion.android.vault.wallet.eth.EthWalletException;
import com.professor.zerion.android.vault.wallet.eth.Keccak;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

public final class ThorSwapTestKit {

	public static final String TARGET = "target";
	public static final char[] CREDENTIAL = {'2', '4', '6', '8'};

	public final EthSwapRig rig = new EthSwapRig();
	public final ThorSwapService service;
	public final Map<String, Set<WalletBalanceCache.Asset>> hidden =
			new HashMap<>();
	public final Map<String, EthAddress> stored = new HashMap<>();
	private final List<Runnable> sectionListeners = new ArrayList<>();
	private final ThorFake net = new ThorFake();
	private final AtomicLong mono = new AtomicLong(50_000L);

	public ThorSwapTestKit() throws Exception {
		byte[] code = {0x60, (byte) 0x80, 0x60, 0x40};
		rig.setCode(EthSwapRig.ROUTER, code);
		long wall = System.currentTimeMillis();
		rig.setWallMs(wall);
		net.a.expiry = wall / 1000L + 900L;
		net.b.expiry = wall / 1000L + 900L;
		service = new ThorSwapService(wallets(), rig.store(), rig.vault(), net,
				() -> wall, mono::get, ms -> {
				}, Keccak.hash(code), false);
		new ThorEndpoints(true, ThorFake.A, ThorFake.B).save(rig.store());
	}

	public ThorSwapService.Request ethToUsdt() throws Exception {
		return new ThorSwapService.Request(rig.walletId(), ThorAsset.ETH,
				new BigInteger("100000000000000000"), TARGET, ThorAsset.USDT, 100)
				.withChecked(checked(TARGET));
	}

	public ThorSwapService.CheckedWallet checked(String walletId)
			throws Exception {
		return service.checkWallet(walletId, ThorTestWallets.password());
	}

	public ThorSwapTestKit usdc() {
		net.pool(ThorAsset.USDC.pool(), "100000000000000", "100000000");
		return this;
	}

	public ThorSwapTestKit wide() {
		net.wide();
		return this;
	}

	public ThorSwapService.Request ethToOutside(String pool, String address) {
		return ThorSwapService.Request.outside(rig.walletId(), ThorAsset.ETH,
				new BigInteger("100000000000000000"), SwapAsset.parse(pool),
				100, address);
	}

	public static final String BTC_WALLET = "btc-wallet";

	public ThorSwapService.BitcoinRequest bitcoinToOutside(String pool,
			String address) {
		return new ThorSwapService.BitcoinRequest(BTC_WALLET, 1_000_000L,
				rig.walletId(), SwapAsset.parse(pool), 100, address);
	}

	public void decimals(String pool, int a, int b) {
		net.a.poolDecimals.put(pool, a);
		net.b.poolDecimals.put(pool, b);
	}

	public void expected(String a, String b) {
		net.a.expectedOut = new BigInteger(a);
		net.b.expectedOut = new BigInteger(b);
	}

	public void nameGone() {
		net.a.nameOwner = null;
	}

	public void unreachable() {
		net.offline = true;
	}

	public void moveOn() {
		net.a.height++;
		net.b.height++;
		mono.addAndGet(1_000L);
	}

	public int requests() {
		return net.urls.size();
	}

	public List<String> asked() {
		return new ArrayList<>(net.urls);
	}

	public List<String> tags() {
		return new ArrayList<>(net.tags);
	}

	public void refuseQuotes() {
		net.a.refuseQuotes = true;
		net.b.refuseQuotes = true;
	}

	public void oneSourceDown() {
		net.b.quotesDown = true;
	}

	public void refuseWith(@Nullable String first, @Nullable String second) {
		net.a.refuseQuotes = first != null;
		net.a.refusalBody = first != null ? first : ThorFake.REFUSAL;
		net.b.refuseQuotes = second != null;
		net.b.refusalBody = second != null ? second : ThorFake.REFUSAL;
	}

	public void refuseNamedQuotes(boolean first, boolean second) {
		net.a.refuseNamedQuotes = first;
		net.b.refuseNamedQuotes = second;
	}

	public void closeSection() {
		for (Runnable r : new ArrayList<>(sectionListeners)) r.run();
	}

	private final EthEndpoint sendNode = EthEndpoint.tryParse(
			EthEndpointConfig.DEFAULT_SEND, EthEndpoint.Role.SEND,
			EthEndpoint.Source.DEFAULT, 0);

	private ThorSwapService.Wallets wallets() {
		return new ThorSwapService.Wallets() {
			@Override
			public boolean sectionOpen() {
				return rig.vault().isUnlocked();
			}

			@Override
			public EthAddress storedAddress(String walletId)
					throws EthWalletException {
				EthAddress other = stored.get(walletId);
				if (other != null) return other;
				if (walletId.equals(rig.walletId())) return EthSwapRig.OWN;
				if (walletId.equals(TARGET)) return EthSwapRig.DEST;
				throw new EthWalletException(
						EthWalletException.Reason.SESSION_INVALIDATED);
			}

			@Override
			public EthAddress receiveAddress(String walletId)
					throws EthWalletException {
				return ThorTestWallets.receive(walletId, rig.walletId());
			}

			@Override
			public EthAddress checkedAddress(String walletId,
					@Nullable char[] password) throws EthWalletException {
				return ThorTestWallets.checked(storedAddress(walletId), password);
			}

			@Nullable
			@Override
			public EthEndpoint sendEndpoint(String walletId) {
				return sendNode;
			}

			@Override
			public byte[] code(String walletId, EthAddress address)
					throws EthWalletException {
				return rig.code(address);
			}

			@Override
			public EthSendPlan prepareRouterDeposit(String walletId,
					EthWallet.RouterDeposit deposit) throws EthWalletException {
				return rig.prepareRouterDeposit(deposit);
			}

			@Override
			public EthSendGate.Authorization authorize(EthSendPlan plan,
					char[] credential, @Nullable char[] walletPassword)
					throws EthWalletException {
				if (!Arrays.equals(credential, CREDENTIAL)) {
					throw new EthWalletException(
							EthWalletException.Reason.WRONG_PASSWORD);
				}
				return rig.authorize(plan);
			}

			@Override
			public EthWallet.SendResult send(EthSendGate.Authorization auth,
					EthSendPlan plan) throws EthWalletException {
				return rig.send(auth, plan);
			}

			@Override
			public void dropAuthorization() {
				rig.dropAuthorization();
			}

			@Override
			public Set<WalletBalanceCache.Asset> hiddenTokens(String walletId) {
				Set<WalletBalanceCache.Asset> h = hidden.get(walletId);
				return h == null ? EnumSet.noneOf(WalletBalanceCache.Asset.class)
						: h;
			}

			@Override
			public void addSectionClosedListener(Runnable listener) {
				sectionListeners.add(listener);
			}

			@Override
			public void removeSectionClosedListener(Runnable listener) {
				sectionListeners.remove(listener);
			}
		};
	}
}
