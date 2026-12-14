package com.professor.zerion.android.channel;

import org.zerionproject.core.util.StringUtils;
import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class ChannelAvatars {

	private ChannelAvatars() {
	}

	static String key(byte[] channelId) {
		return "channel:" + StringUtils.toHexString(channelId);
	}

	static String person(byte[] ed25519PubKey) {
		return StringUtils.toHexString(ed25519PubKey)
				.toLowerCase(java.util.Locale.ROOT);
	}
}
