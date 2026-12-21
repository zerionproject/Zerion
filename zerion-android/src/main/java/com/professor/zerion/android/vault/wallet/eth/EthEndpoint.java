package com.professor.zerion.android.vault.wallet.eth;

import org.briarproject.nullsafety.NotNullByDefault;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class EthEndpoint {

	public enum Role { READ, SEND }

	public enum Source { DEFAULT, OWN_NODE, USER }

	public static final int MAX_URL_LENGTH = 512;
	public static final int LOGS_RANGE_UNKNOWN = 100;
	public static final int LOGS_RANGE_OWN_NODE = 2000;

	static final List<String> KEYED_PROVIDER_DOMAINS =
			Collections.unmodifiableList(Arrays.asList("infura.io",
					"alchemy.com", "alchemyapi.io", "quiknode.pro",
					"quicknode.com", "ankr.com", "chainstack.com",
					"getblock.io", "blastapi.io", "etherscan.io",
					"moralis.io", "nodereal.io"));

	public static final String OPERATOR_DRPC = "drpc.org";
	public static final String OPERATOR_PUBLICNODE = "publicnode.com";
	public static final String OPERATOR_MEVBLOCKER = "mevblocker.io";
	public static final String OPERATOR_FLASHBOTS = "flashbots.net";
	public static final String OPERATOR_BLOXROUTE = "blxrbdn.com";

	static final Map<String, String> PINNED_OPERATORS = pinnedOperators();

	private static Map<String, String> pinnedOperators() {
		Map<String, String> m = new HashMap<>();
		m.put("7ikxpzt676bjj3vvgdfafryn3qtyvhf4oscja3wzv6ga2nzo2z3ugoqd.onion",
				OPERATOR_DRPC);
		m.put("protectfbnoqyfgo3t5ouw3c7odp55qqoxnfdd7u24nzz5pkbclbzzyd.onion",
				OPERATOR_FLASHBOTS);
		m.put("drpc.org", OPERATOR_DRPC);
		m.put("drpc.live", OPERATOR_DRPC);
		m.put("publicnode.com", OPERATOR_PUBLICNODE);
		m.put("allnodes.com", OPERATOR_PUBLICNODE);
		m.put("mevblocker.io", OPERATOR_MEVBLOCKER);
		m.put("flashbots.net", OPERATOR_FLASHBOTS);
		m.put("blxrbdn.com", OPERATOR_BLOXROUTE);
		m.put("bloxroute.com", OPERATOR_BLOXROUTE);
		return Collections.unmodifiableMap(m);
	}

	private static final Pattern V3_ONION =
			Pattern.compile("^[a-z2-7]{56}\\.onion$");
	private static final Pattern HOSTNAME = Pattern.compile(
			"^(?=.{1,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)"
					+ "(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)+$");
	private static final Pattern NUMERIC_LAST_LABEL =
			Pattern.compile("(^|\\.)[0-9]+$");
	private static final Pattern PATH =
			Pattern.compile("^(/[A-Za-z0-9._~-]*)*$");

	public final String url;
	public final String host;
	public final int port;
	public final boolean onion;
	public final Role role;
	public final Source source;
	public final int logsBlockRange;

	private EthEndpoint(String url, String host, int port, boolean onion,
			Role role, Source source, int logsBlockRange) {
		this.url = url;
		this.host = host;
		this.port = port;
		this.onion = onion;
		this.role = role;
		this.source = source;
		this.logsBlockRange = logsBlockRange;
	}

	public static EthEndpoint parse(String text, Role role, Source source,
			int logsBlockRange) {
		if (logsBlockRange < 0) throw new IllegalArgumentException("range");
		String s = text.trim();
		if (s.isEmpty() || s.length() > MAX_URL_LENGTH) {
			throw new IllegalArgumentException("length");
		}
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c <= 0x20 || c >= 0x7f) {
				throw new IllegalArgumentException("character");
			}
		}
		URI uri;
		try {
			uri = new URI(s);
		} catch (URISyntaxException e) {
			throw new IllegalArgumentException("syntax");
		}
		if (uri.isOpaque() || uri.getRawUserInfo() != null
				|| uri.getRawQuery() != null || uri.getRawFragment() != null
				|| s.indexOf('@') >= 0 || s.indexOf('?') >= 0
				|| s.indexOf('#') >= 0) {
			throw new IllegalArgumentException("credentials or query");
		}
		String scheme = uri.getScheme();
		if (scheme == null) throw new IllegalArgumentException("scheme");
		scheme = scheme.toLowerCase(Locale.ROOT);
		String rawHost = uri.getHost();
		if (rawHost == null || rawHost.isEmpty()) {
			throw new IllegalArgumentException("host");
		}
		String host = rawHost.toLowerCase(Locale.ROOT);
		boolean onion = V3_ONION.matcher(host).matches();
		if (!onion) {
			if (host.endsWith(".onion")) {
				throw new IllegalArgumentException("onion form");
			}
			if (host.startsWith("[") || host.indexOf(':') >= 0
					|| NUMERIC_LAST_LABEL.matcher(host).find()
					|| !HOSTNAME.matcher(host).matches()
					|| host.equals("localhost")
					|| host.endsWith(".localhost")
					|| host.endsWith(".local")) {
				throw new IllegalArgumentException("host");
			}
			if (isKeyedProvider(host)) {
				throw new IllegalArgumentException("keyed provider");
			}
		}
		if (onion && !scheme.equals("http")) {
			throw new IllegalArgumentException("onion scheme");
		}
		if (!onion && !scheme.equals("https")) {
			throw new IllegalArgumentException("clearnet needs https");
		}
		if (source == Source.OWN_NODE && !onion) {
			throw new IllegalArgumentException("own node must be an onion");
		}
		int port = uri.getPort();
		if (port == -1) port = onion ? 80 : 443;
		if (port < 1 || port > 65535) {
			throw new IllegalArgumentException("port");
		}
		String path = uri.getRawPath();
		if (path == null) path = "";
		if (!PATH.matcher(path).matches() || path.contains("/../")
				|| path.endsWith("/..") || path.contains("/./")
				|| path.endsWith("/.")) {
			throw new IllegalArgumentException("path");
		}
		if (path.isEmpty()) path = "/";
		boolean defaultPort = port == (onion ? 80 : 443);
		String canonical = scheme + "://" + host
				+ (defaultPort ? "" : ":" + port) + path;
		return new EthEndpoint(canonical, host, port, onion, role, source,
				logsBlockRange);
	}

	@Nullable
	public static EthEndpoint tryParse(String text, Role role, Source source,
			int logsBlockRange) {
		try {
			return parse(text, role, source, logsBlockRange);
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	static boolean isKeyedProvider(String host) {
		for (String d : KEYED_PROVIDER_DOMAINS) {
			if (host.equals(d) || host.endsWith("." + d)) return true;
		}
		return false;
	}

	public String id() {
		return url;
	}

	public String operator() {
		String key = registrableDomain();
		String pinned = PINNED_OPERATORS.get(key);
		return pinned == null ? key : pinned;
	}

	public String registrableDomain() {
		if (onion) return host;
		String[] labels = host.split("\\.", -1);
		int n = labels.length;
		return labels[n - 2] + "." + labels[n - 1];
	}

	public boolean userEntered() {
		return source != Source.DEFAULT;
	}

	public boolean sameOperator(EthEndpoint other) {
		return operator().equals(other.operator());
	}

	public boolean allowsLogs() {
		return logsBlockRange > 0;
	}

	public String shortLabel() {
		if (onion) return host.substring(0, 10) + "\u2026.onion";
		return host;
	}

	@Override
	public boolean equals(@Nullable Object o) {
		if (this == o) return true;
		if (!(o instanceof EthEndpoint)) return false;
		EthEndpoint e = (EthEndpoint) o;
		return url.equals(e.url) && role == e.role && source == e.source
				&& logsBlockRange == e.logsBlockRange;
	}

	@Override
	public int hashCode() {
		return (url.hashCode() * 31 + role.hashCode()) * 31
				+ source.hashCode();
	}

	@Override
	public String toString() {
		return url;
	}
}
