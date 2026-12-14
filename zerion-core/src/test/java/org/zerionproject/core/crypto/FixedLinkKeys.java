package org.zerionproject.core.crypto;

import org.zerionproject.core.crypto.async.AsyncMeshDelivery;

import java.util.Arrays;

import javax.annotation.Nullable;

public final class FixedLinkKeys implements AsyncMeshDelivery.SenderLinkKeys {

	@Nullable
	private final byte[] peer;
	private final byte[] key;

	private FixedLinkKeys(@Nullable byte[] peer, byte[] key) {
		this.peer = peer;
		this.key = key;
	}

	public static FixedLinkKeys forAnyPeer(byte[] key) {
		return new FixedLinkKeys(null, key);
	}

	public static FixedLinkKeys forPeer(byte[] peer, byte[] key) {
		return new FixedLinkKeys(peer, key);
	}

	public static byte[] testKey() {
		byte[] key = new byte[32];
		Arrays.fill(key, (byte) 0x5A);
		return key;
	}

	@Override
	@Nullable
	public byte[] linkKeyFor(byte[] peerIdentitySigPub) {
		if (peer != null && !Arrays.equals(peer, peerIdentitySigPub)) {
			return null;
		}
		return key.clone();
	}

	@Override
	@Nullable
	public byte[] sendingLinkKeyFor(byte[] peerIdentitySigPub) {
		return linkKeyFor(peerIdentitySigPub);
	}
}
