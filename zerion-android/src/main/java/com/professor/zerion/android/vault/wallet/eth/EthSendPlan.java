package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthSendPlan {

	public static final BigInteger GWEI = BigInteger.valueOf(1_000_000_000L);
	public static final BigInteger TIP_CAP = GWEI.multiply(BigInteger.valueOf(50));
	public static final BigInteger MAX_FEE_CAP =
			GWEI.multiply(BigInteger.valueOf(500));
	public static final BigInteger TX_FEE_CAP =
			new BigInteger("50000000000000000");
	public static final BigInteger GAS_PLAIN = BigInteger.valueOf(21_000);
	public static final BigInteger GAS_ETH_CONTRACT_CAP =
			BigInteger.valueOf(100_000);
	public static final BigInteger GAS_TOKEN_CAP = BigInteger.valueOf(120_000);
	public static final BigInteger GAS_ROUTER_CAP = BigInteger.valueOf(200_000);
	public static final int MAX_STEPS = 4;

	public enum Purpose {
		ETH_TRANSFER(1),
		TOKEN_TRANSFER(2),
		APPROVE(3),
		ROUTER_DEPOSIT(4),
		SPEED_UP(5),
		CANCEL(6);

		public final int code;

		Purpose(int code) {
			this.code = code;
		}
	}

	public enum Warning {
		FEE_SOURCES_DISAGREE,
		CONTRACT_DESTINATION,
		NO_CHECKSUM,
		HIGH_FEE_RATIO,
		PREVIOUS_PENDING,
		LOOKALIKE_CONFIRMED,
		GOES_BEFORE_EARLIER
	}

	public static final class Step {

		public final EthJournal.Kind kind;
		public final EthTx tx;
		@Nullable
		public final EthTokens.Token token;
		public final EthAddress counterparty;
		public final BigInteger amount;
		public final boolean contractDestination;

		public Step(EthJournal.Kind kind, EthTx tx,
				@Nullable EthTokens.Token token, EthAddress counterparty,
				BigInteger amount, boolean contractDestination) {
			this.kind = kind;
			this.tx = tx;
			this.token = token;
			this.counterparty = counterparty;
			this.amount = amount;
			this.contractDestination = contractDestination;
		}
	}

	private final String walletId;
	private final EthAddress sender;
	private final Purpose purpose;
	private final List<Step> steps;
	@Nullable
	private final byte[] replaces;
	@Nullable
	private final byte[] swapFingerprint;
	@Nullable
	private final BigInteger approvalServes;
	private final Set<Warning> warnings;
	private final BigInteger expectedFee;
	private final BigInteger feeCap;

	private EthSendPlan(String walletId, EthAddress sender, Purpose purpose,
			List<Step> steps, @Nullable byte[] replaces,
			@Nullable byte[] swapFingerprint,
			@Nullable BigInteger approvalServes, Set<Warning> warnings,
			BigInteger expectedFee, BigInteger feeCap) {
		this.walletId = walletId;
		this.sender = sender;
		this.purpose = purpose;
		this.steps = steps;
		this.replaces = replaces;
		this.swapFingerprint = swapFingerprint;
		this.approvalServes = approvalServes;
		this.warnings = warnings;
		this.expectedFee = expectedFee;
		this.feeCap = feeCap;
	}

	public static EthSendPlan create(String walletId, EthAddress sender,
			Purpose purpose, List<Step> steps, @Nullable byte[] replaces,
			@Nullable byte[] swapFingerprint,
			@Nullable BigInteger approvalServes, Set<Warning> warnings,
			BigInteger baseFee) throws EthWalletException {
		if (walletId.isEmpty() || steps.isEmpty()
				|| steps.size() > MAX_STEPS || baseFee.signum() < 0) {
			throw invalid();
		}
		if (replaces != null && replaces.length != Keccak.HASH_LENGTH) {
			throw invalid();
		}
		List<Step> copy = Collections.unmodifiableList(new ArrayList<>(steps));
		checkShape(purpose, copy, replaces, swapFingerprint);
		BigInteger expected = BigInteger.ZERO;
		BigInteger cap = BigInteger.ZERO;
		BigInteger previousNonce = null;
		for (Step s : copy) {
			checkFees(s.tx);
			checkGas(s);
			checkMeaning(s, sender, approvalServes);
			if (previousNonce != null && !s.tx.nonce().equals(
					previousNonce.add(BigInteger.ONE))) {
				throw invalid();
			}
			previousNonce = s.tx.nonce();
			if (purpose == Purpose.APPROVE && (s.amount.signum() != 0
					|| approvalServes == null || approvalServes.signum() != 0)) {
				throw invalid();
			}
			BigInteger perGas = baseFee.add(s.tx.maxPriorityFeePerGas())
					.min(s.tx.maxFeePerGas());
			expected = expected.add(s.tx.gasLimit().multiply(perGas));
			cap = cap.add(s.tx.maxFeeTotal());
		}
		if (purpose == Purpose.ROUTER_DEPOSIT) {
			checkBundle(copy, approvalServes);
		}
		Set<Warning> w = warnings.isEmpty() ? EnumSet.noneOf(Warning.class)
				: EnumSet.copyOf(warnings);
		return new EthSendPlan(walletId, sender, purpose, copy,
				replaces == null ? null : replaces.clone(),
				swapFingerprint == null ? null : swapFingerprint.clone(),
				approvalServes, Collections.unmodifiableSet(w), expected, cap);
	}

	private static void checkShape(Purpose purpose, List<Step> steps,
			@Nullable byte[] replaces, @Nullable byte[] swapFingerprint)
			throws EthWalletException {
		boolean replacement = purpose == Purpose.SPEED_UP
				|| purpose == Purpose.CANCEL;
		if (replacement != (replaces != null)) throw invalid();
		if ((purpose == Purpose.ROUTER_DEPOSIT) != (swapFingerprint != null)) {
			throw invalid();
		}
		EthJournal.Kind first = steps.get(0).kind;
		switch (purpose) {
			case ETH_TRANSFER:
				single(steps, first == EthJournal.Kind.ETH_TRANSFER);
				break;
			case TOKEN_TRANSFER:
				single(steps, first == EthJournal.Kind.TOKEN_TRANSFER);
				break;
			case SPEED_UP:
				single(steps, first == EthJournal.Kind.ETH_TRANSFER
						|| first == EthJournal.Kind.TOKEN_TRANSFER
						|| first == EthJournal.Kind.APPROVE
						|| first == EthJournal.Kind.ROUTER_DEPOSIT);
				break;
			case CANCEL:
				single(steps, first == EthJournal.Kind.CANCEL);
				break;
			case APPROVE:
				for (Step s : steps) {
					if (s.kind != EthJournal.Kind.APPROVE) throw invalid();
				}
				break;
			case ROUTER_DEPOSIT:
				for (int i = 0; i < steps.size(); i++) {
					EthJournal.Kind k = steps.get(i).kind;
					boolean last = i == steps.size() - 1;
					if (last ? k != EthJournal.Kind.ROUTER_DEPOSIT
							: k != EthJournal.Kind.APPROVE) {
						throw invalid();
					}
				}
				break;
			default:
				throw invalid();
		}
	}

	private static void checkBundle(List<Step> steps,
			@Nullable BigInteger approvalServes) throws EthWalletException {
		Step deposit = steps.get(steps.size() - 1);
		Erc20Calls.Deposit d;
		try {
			d = Erc20Calls.decodeDepositWithExpiry(deposit.tx.data());
		} catch (EthDecodeException | IllegalArgumentException e) {
			throw invalid();
		}
		if (approvalServes != null && (d.asset.isZero()
				|| !approvalServes.equals(d.amount))) {
			throw invalid();
		}
		for (int i = 0; i < steps.size() - 1; i++) {
			Step approve = steps.get(i);
			if (d.asset.isZero() || approvalServes == null
					|| approve.token == null
					|| deposit.token != approve.token
					|| !approve.tx.to().equals(d.asset)
					|| !approve.counterparty.equals(deposit.tx.to())) {
				throw invalid();
			}
		}
	}

	private static void single(List<Step> steps, boolean kindOk)
			throws EthWalletException {
		if (steps.size() != 1 || !kindOk) throw invalid();
	}

	static void checkFees(EthTx tx) throws EthWalletException {
		if (tx.chainId() != EthTx.MAINNET_CHAIN_ID) {
			throw new EthWalletException(EthWalletException.Reason.WRONG_CHAIN);
		}
		if (tx.maxPriorityFeePerGas().compareTo(TIP_CAP) > 0
				|| tx.maxFeePerGas().compareTo(MAX_FEE_CAP) > 0
				|| tx.maxFeeTotal().compareTo(TX_FEE_CAP) > 0) {
			throw new EthWalletException(EthWalletException.Reason.FEE_TOO_HIGH);
		}
	}

	public static BigInteger gasCap(EthJournal.Kind kind, boolean contract) {
		switch (kind) {
			case ETH_TRANSFER:
				return contract ? GAS_ETH_CONTRACT_CAP : GAS_PLAIN;
			case TOKEN_TRANSFER:
			case APPROVE:
				return GAS_TOKEN_CAP;
			case ROUTER_DEPOSIT:
				return GAS_ROUTER_CAP;
			default:
				return GAS_PLAIN;
		}
	}

	private static void checkGas(Step s) throws EthWalletException {
		BigInteger gas = s.tx.gasLimit();
		if (gas.compareTo(GAS_PLAIN) < 0) throw invalid();
		boolean exact = (s.kind == EthJournal.Kind.ETH_TRANSFER
				&& !s.contractDestination) || s.kind == EthJournal.Kind.CANCEL;
		if (exact && !gas.equals(GAS_PLAIN)) {
			throw new EthWalletException(EthWalletException.Reason.GAS_TOO_HIGH);
		}
		if (gas.compareTo(gasCap(s.kind, s.contractDestination)) > 0) {
			throw new EthWalletException(EthWalletException.Reason.GAS_TOO_HIGH);
		}
	}

	private static void checkMeaning(Step s, EthAddress sender,
			@Nullable BigInteger approvalServes) throws EthWalletException {
		EthTx tx = s.tx;
		byte[] data = tx.data();
		try {
			switch (s.kind) {
				case ETH_TRANSFER:
					if (s.token != null || !tx.to().equals(s.counterparty)
							|| !tx.value().equals(s.amount)
							|| s.amount.signum() <= 0 || data.length != 0
							|| EthAddressGuard.forbidden(s.counterparty, sender,
							false) != null) {
						throw invalid();
					}
					return;
				case TOKEN_TRANSFER: {
					EthTokens.Token t = enabledToken(s);
					Erc20Calls.Transfer d = Erc20Calls.decodeTransfer(data);
					if (!tx.to().equals(t.contract) || tx.value().signum() != 0
							|| !d.to.equals(s.counterparty)
							|| !d.amount.equals(s.amount)
							|| s.amount.signum() <= 0
							|| EthAddressGuard.forbidden(s.counterparty, sender,
							false) != null) {
						throw invalid();
					}
					return;
				}
				case APPROVE: {
					EthTokens.Token t = enabledToken(s);
					if (approvalServes == null) throw invalid();
					Erc20Calls.Approve d = Erc20Calls.decodeApprove(data,
							approvalServes, t.decimals);
					if (!tx.to().equals(t.contract) || tx.value().signum() != 0
							|| !d.spender.equals(s.counterparty)
							|| !d.amount.equals(s.amount)
							|| !EthAddressGuard.depositRouters()
							.contains(s.counterparty)
							|| s.counterparty.isZero()
							|| s.counterparty.equals(sender)
							|| EthTokens.isPinnedContract(s.counterparty)) {
						throw invalid();
					}
					return;
				}
				case ROUTER_DEPOSIT: {
					Erc20Calls.Deposit d =
							Erc20Calls.decodeDepositWithExpiry(data);
					if (!EthAddressGuard.depositRouters().contains(tx.to())
							|| !d.vault.equals(s.counterparty)
							|| !d.amount.equals(s.amount)) {
						throw invalid();
					}
					if (d.asset.isZero()) {
						if (s.token != null || !tx.value().equals(d.amount)) {
							throw invalid();
						}
					} else {
						EthTokens.Token t = enabledToken(s);
						if (!d.asset.equals(t.contract)
								|| tx.value().signum() != 0) {
							throw invalid();
						}
					}
					return;
				}
				case CANCEL:
					if (s.token != null || !tx.to().equals(sender)
							|| !s.counterparty.equals(sender)
							|| tx.value().signum() != 0
							|| s.amount.signum() != 0 || data.length != 0) {
						throw invalid();
					}
					return;
				default:
					throw invalid();
			}
		} catch (EthDecodeException | IllegalArgumentException e) {
			throw invalid();
		}
	}

	private static EthTokens.Token enabledToken(Step s)
			throws EthWalletException {
		EthTokens.Token t = s.token;
		if (t == null || !t.enabled || EthTokens.byContract(t.contract) != t) {
			throw invalid();
		}
		return t;
	}

	private static EthWalletException invalid() {
		return new EthWalletException(EthWalletException.Reason.INVALID_PLAN);
	}

	public String walletId() {
		return walletId;
	}

	public EthAddress sender() {
		return sender;
	}

	public Purpose purpose() {
		return purpose;
	}

	public List<Step> steps() {
		return steps;
	}

	@Nullable
	public byte[] replaces() {
		return replaces == null ? null : replaces.clone();
	}

	@Nullable
	public byte[] swapFingerprint() {
		return swapFingerprint == null ? null : swapFingerprint.clone();
	}

	@Nullable
	public BigInteger approvalServes() {
		return approvalServes;
	}

	public Set<Warning> warnings() {
		return warnings;
	}

	public BigInteger expectedFee() {
		return expectedFee;
	}

	public BigInteger feeCap() {
		return feeCap;
	}

	public BigInteger firstNonce() {
		return steps.get(0).tx.nonce();
	}
}
