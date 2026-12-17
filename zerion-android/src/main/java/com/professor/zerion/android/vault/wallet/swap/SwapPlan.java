package com.professor.zerion.android.vault.wallet.swap;

import com.professor.zerion.android.vault.wallet.eth.EthAddress;

import org.briarproject.nullsafety.NotNullByDefault;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import javax.annotation.Nullable;

@NotNullByDefault
public final class SwapPlan {

	public static final int VERSION = 2;
	private static final byte[] DOMAIN =
			"ZERION:SWAP:THOR:v1".getBytes(StandardCharsets.US_ASCII);

	public final ThorAffiliate.Route route;
	public final String fromWalletId;
	public final String toWalletId;
	@Nullable
	public final EthAddress sender;
	public final ThorAsset from;
	public final SwapAsset to;
	public final BigInteger amountNative;
	public final BigInteger amount1e8;
	public final String destination;
	public final String memo;
	public final String vault;
	@Nullable
	public final EthAddress router;
	public final long expiry;
	public final BigInteger limit;
	public final BigInteger lowerExpectedOut;
	public final BigInteger outboundFee;
	public final String endpointA;
	public final String endpointB;
	@Nullable
	public final ThorAffiliate.Fee affiliate;

	public SwapPlan(ThorAffiliate.Route route, String fromWalletId,
			String toWalletId, @Nullable EthAddress sender, ThorAsset from,
			ThorAsset to,
			BigInteger amountNative, BigInteger amount1e8, String destination,
			String memo, String vault, @Nullable EthAddress router, long expiry,
			BigInteger limit, BigInteger lowerExpectedOut,
			BigInteger outboundFee, String endpointA, String endpointB,
			@Nullable ThorAffiliate.Fee affiliate, long nowSec) {
		this(route, fromWalletId, requireWallet(toWalletId), sender, from,
				SwapAsset.of(to), amountNative, amount1e8, destination, memo,
				vault, router, expiry, limit, lowerExpectedOut, outboundFee,
				endpointA, endpointB, affiliate, nowSec);
	}

	private static String requireWallet(String walletId) {
		if (walletId.isEmpty()) throw new IllegalArgumentException("swap plan");
		return walletId;
	}

	public SwapPlan(ThorAffiliate.Route route, String fromWalletId,
			String toWalletId, @Nullable EthAddress sender, ThorAsset from,
			SwapAsset to,
			BigInteger amountNative, BigInteger amount1e8, String destination,
			String memo, String vault, @Nullable EthAddress router, long expiry,
			BigInteger limit, BigInteger lowerExpectedOut,
			BigInteger outboundFee, String endpointA, String endpointB,
			@Nullable ThorAffiliate.Fee affiliate, long nowSec) {
		if (fromWalletId.isEmpty() || to.own == from || destination.isEmpty()
				|| amountNative.signum() <= 0 || amount1e8.signum() <= 0
				|| limit.signum() <= 0 || expiry <= 0 || memo.isEmpty()
				|| vault.isEmpty() || (from.onEthereum() != (router != null))
				|| (from.onEthereum() != (sender != null))
				|| outboundFee.signum() < 0) {
			throw new IllegalArgumentException("swap plan");
		}
		if (expiry <= nowSec
				|| expiry > nowSec + ThorCrossCheck.MAX_EXPIRY_SECONDS) {
			throw new IllegalArgumentException("expiry");
		}
		if (!from.fromThorExact(amount1e8).equals(amountNative)) {
			throw new IllegalArgumentException("amount");
		}
		this.route = route;
		this.fromWalletId = fromWalletId;
		this.toWalletId = toWalletId;
		this.sender = sender;
		this.from = from;
		this.to = to;
		this.amountNative = amountNative;
		this.amount1e8 = amount1e8;
		this.destination = destination;
		this.memo = memo;
		this.vault = vault;
		this.router = router;
		this.expiry = expiry;
		this.limit = limit;
		this.lowerExpectedOut = lowerExpectedOut;
		this.outboundFee = outboundFee;
		this.endpointA = endpointA;
		this.endpointB = endpointB;
		this.affiliate = affiliate;
	}

	public boolean outside() {
		return toWalletId.isEmpty();
	}

	public BigInteger minimumOut() {
		return to.fromThorFloor(worstCaseOut(limit, outboundFee, affiliate));
	}

	static BigInteger worstCaseOut(BigInteger limit, BigInteger outboundFee,
			@Nullable ThorAffiliate.Fee affiliate) {
		if (affiliate == null) return limit;
		BigInteger base = limit.add(outboundFee.shiftLeft(1));
		BigInteger[] qr = base.multiply(BigInteger.valueOf(affiliate.bps))
				.divideAndRemainder(BigInteger.valueOf(ThorMemo.BPS_DENOMINATOR));
		BigInteger share = qr[1].signum() == 0 ? qr[0] : qr[0].add(BigInteger.ONE);
		BigInteger out = limit.subtract(share);
		return out.signum() < 0 ? BigInteger.ZERO : out;
	}

	public BigInteger expectedOut() {
		return to.fromThorFloor(lowerExpectedOut);
	}

	public byte[] fingerprint() {
		ByteArrayOutputStream buf = new ByteArrayOutputStream(512);
		field(buf, DOMAIN);
		u32(buf, VERSION);
		text(buf, route.name());
		text(buf, fromWalletId);
		text(buf, toWalletId);
		EthAddress s = sender;
		field(buf, s == null ? new byte[0] : s.bytes());
		text(buf, from.pool());
		text(buf, to.pool());
		text(buf, amountNative.toString());
		text(buf, amount1e8.toString());
		text(buf, destination);
		field(buf, memo.getBytes(StandardCharsets.US_ASCII));
		text(buf, vault);
		field(buf, router == null ? new byte[0] : router.bytes());
		text(buf, Long.toString(expiry));
		text(buf, limit.toString());
		text(buf, lowerExpectedOut.toString());
		text(buf, outboundFee.toString());
		text(buf, endpointA);
		text(buf, endpointB);
		ThorAffiliate.Fee f = affiliate;
		text(buf, f == null ? "" : f.name);
		u32(buf, f == null ? 0 : f.bps);
		try {
			return MessageDigest.getInstance("SHA-256").digest(buf.toByteArray());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256");
		}
	}

	private static void text(ByteArrayOutputStream buf, String s) {
		field(buf, s.getBytes(StandardCharsets.UTF_8));
	}

	private static void field(ByteArrayOutputStream buf, byte[] value) {
		u32(buf, value.length);
		buf.write(value, 0, value.length);
	}

	private static void u32(ByteArrayOutputStream buf, int v) {
		buf.write((v >>> 24) & 0xff);
		buf.write((v >>> 16) & 0xff);
		buf.write((v >>> 8) & 0xff);
		buf.write(v & 0xff);
	}
}
