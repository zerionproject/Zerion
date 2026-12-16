package org.zerionproject.app.channel;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.channel.ChannelConstants;

@NotNullByDefault
final class ChannelManifestLimits {

	private ChannelManifestLimits() {
	}

	static boolean fits(String name, String description) {
		return name.length() <= ChannelConstants.MAX_CHANNEL_NAME_CHARS
				&& description.length()
				<= ChannelConstants.MAX_CHANNEL_DESCRIPTION_CHARS;
	}
}
