package org.zerionproject.app.grouptr;

interface GroupTrConstants {

	String CLIENT_ID = "org.zerionproject.grouptr";
	int MAJOR_VERSION = 0;

	String GROUP_ID_LABEL = "org.zerionproject.core/GROUP_ID";
	int FORMAT_VERSION = 1;
	int KEYED_FORMAT_VERSION = 2;

	String SIGNING_LABEL_GROUP_MEMBERSHIP =
			"org.zerionproject/GROUP_MEMBERSHIP";
	String SIGNING_LABEL_GROUP_EPOCH_COMMIT =
			"org.zerionproject/GROUP_EPOCH_COMMIT";

	String SIGNING_LABEL_GROUP_SETTINGS =
			"org.zerionproject/GROUP_SETTINGS";

	String SIGNING_LABEL_GROUP_POST_DELETE =
			"org.zerionproject/GROUP_POST_DELETE";

	String SIGNING_LABEL_GROUPTR_INVITE_OFFER =
			"org.zerionproject/GROUPTR_INVITE_OFFER";
	String SIGNING_LABEL_GROUPTR_INVITE_ACCEPT =
			"org.zerionproject/GROUPTR_INVITE_ACCEPT";
	String SIGNING_LABEL_GROUPTR_INVITE_DECLINE =
			"org.zerionproject/GROUPTR_INVITE_DECLINE";

	String SIGNING_LABEL_GROUP_PIN = "org.zerionproject/GROUP_PIN";
	String SIGNING_LABEL_GROUP_MEMBER_KEYS =
			"org.zerionproject/GROUP_MEMBER_KEYS";
	String GROUP_MEMBER_KEYS_ML_DSA_LABEL =
			"org.zerionproject/GROUP_MEMBER_KEYS_ML_DSA";
	String GROUP_RELAY_SEEN_LABEL = "org.zerionproject/GROUP_RELAY_SEEN";
	byte GROUP_MEMBER_KEYS_DOMAIN = (byte) 0x0E;

	String SETTINGS_NS_PREFIX = "grouptr.g.";
	String MSG_KEY_GROUP_ACCEPTED_AT = "groupAcceptedAt";
	String MSG_KEY_GROUP_BODY_KIND = "groupBodyKind";
	String MSG_KEY_GROUP_NEVER_SENT = "groupNeverSent";
	String SETTINGS_NS_INDEX = "grouptr.index";
	String SETTINGS_NS_LOCAL_PREFIX = "grouptr.local.";
	String S_SCREENSHOT_BLOCKED = "screenshotBlocked";

	String S_NAME = "name";
	String S_SALT = "salt";
	String S_CREATOR_PUBKEY = "creatorPubKey";
	String S_CREATOR_NAME = "creatorName";
	String S_CREATED = "created";
	String S_EPOCH = "epoch";
	String S_DISSOLVED = "dissolved";
	String S_MEMBERS = "members";
	String S_DEFAULT_TTL = "defaultAutoDeleteTimerMs";
	String S_STEALTH_NAME = "stealthName";
	String S_REMOVED = "removed";
	String S_SETTINGS_TIMESTAMP = "settingsTimestamp";
	String S_SETTINGS_SIG = "settingsSig";
	String S_SETTINGS_SENT_TO = "settingsSentTo";
	String S_SETTINGS_CONFIRMED = "settingsConfirmed";
	String S_SETTINGS_PENDING = "settingsPending";
	String S_PINNED_POST_ID = "pinnedPostId";
	String S_PINNED_TIMESTAMP = "pinnedTimestamp";

	String SETTINGS_NS_INVITES_SENT = "grouptr.invites_sent";
	String SETTINGS_NS_OFFERS_PENDING = "grouptr.offers_pending";

	String S_GROUP_IDS = "groupIds";

	int GROUP_SALT_LENGTH = 32;
	int MAX_GROUP_NAME_LENGTH =
			org.zerionproject.app.api.grouptr.GroupTrLimits
					.MAX_GROUP_NAME_LENGTH;
	int MAX_MEMBER_NAME_LENGTH =
			org.zerionproject.app.api.grouptr.GroupTrLimits
					.MAX_MEMBER_NAME_LENGTH;
	int MAX_GROUP_MEMBERS = 256;
}
