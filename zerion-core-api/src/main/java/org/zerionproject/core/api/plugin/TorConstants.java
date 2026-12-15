package org.zerionproject.core.api.plugin;

import static java.util.concurrent.TimeUnit.SECONDS;

public interface TorConstants {

	TransportId ID = new TransportId("org.zerionproject.core.tor");
	String PROP_ONION_V3 = "onion3";

	String PROP_ONION_AUTH_SUPPORTED = "onion3auth";
	int DEFAULT_SOCKS_PORT = 59060;
	int DEFAULT_CONTROL_PORT = 59061;
	int MIN_DYNAMIC_PORT = 59100;
	int MAX_DYNAMIC_PORT = 59199;

	int CONNECT_TO_PROXY_TIMEOUT = (int) SECONDS.toMillis(5);
	int EXTRA_CONNECT_TIMEOUT = (int) SECONDS.toMillis(60);
	int FAST_CONNECT_TIMEOUT = (int) SECONDS.toMillis(40);
	int EXTRA_SOCKET_TIMEOUT = (int) SECONDS.toMillis(30);
	String PREF_TOR_NETWORK = "network2";
	String PREF_TOR_PORT = "port";
	String PREF_TOR_CUSTOM_BRIDGES = "customBridges";
	String PREF_TOR_HELPER_TRANSPORTS = "helperTransports";
	String PREF_TOR_HELPER_TRANSPORTS_COUNTRY = "helperTransportsCountry";
	String PREF_TOR_DEBUG_COUNTRY = "debugCountry";
	String PREF_TOR_COVER_TRAFFIC = "coverTraffic";
	boolean DEFAULT_PREF_TOR_COVER_TRAFFIC = false;
	String PREF_TOR_KEEP_AWAKE = "keepAwake";
	boolean DEFAULT_PREF_TOR_KEEP_AWAKE = false;
	String PREF_TOR_KEEP_LINKS = "keepLinks";
	int KEEP_LINKS_EVERYONE = 0;
	int KEEP_LINKS_FAVOURITES = 1;
	int KEEP_LINKS_NO_ONE = 2;
	int DEFAULT_PREF_TOR_KEEP_LINKS = KEEP_LINKS_EVERYONE;
	int HELPER_TRANSPORTS_ASK = 0;
	int HELPER_TRANSPORTS_USE = 1;
	int HELPER_TRANSPORTS_OFF = 2;
	String HS_PRIVATE_KEY_V3 = "onionPrivKey3";

	String PREF_ACCOUNT_MOVED = "accountMoved";
	int PREF_TOR_NETWORK_AUTOMATIC = 0;
	int PREF_TOR_NETWORK_WITHOUT_BRIDGES = 1;
	int PREF_TOR_NETWORK_WITH_BRIDGES = 2;
	boolean DEFAULT_PREF_PLUGIN_ENABLE = true;
	int DEFAULT_PREF_TOR_NETWORK = PREF_TOR_NETWORK_AUTOMATIC;

	int REASON_BATTERY = 2;

	int REASON_MOBILE_DATA = 4;

	int REASON_COUNTRY_BLOCKED = 8;
}
