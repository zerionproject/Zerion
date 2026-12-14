package com.professor.zerion.android.settings;

import android.content.Context;
import android.widget.Toast;

import com.professor.zerion.R;
import com.professor.zerion.android.util.SecureClipboard;

import org.briarproject.nullsafety.NotNullByDefault;

@NotNullByDefault
final class SettingsLinks {

	static final String WEBSITE = "https://zerion.chat";
	static final String SOURCE_CODE = "https://github.com/zerionproject";
	static final String PRIVACY_POLICY =
			"https://zerion.chat/privacy-policy.html";
	static final String SECURITY_REVIEWS =
			"https://github.com/zerionproject/Zerion/tree/master/docs/audits";
	static final String REPORT_FORM =
			"https://github.com/zerionproject/Zerion/security/advisories/new";
	static final String REPORT_EMAIL = "support@zerion.chat";

	private static final String CLIP_LABEL = "Zerion URL";

	private SettingsLinks() {
	}

	static String shown(String url) {
		String s = url;
		int scheme = s.indexOf("://");
		if (scheme >= 0) s = s.substring(scheme + 3);
		if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
		return s;
	}

	static void copyForTorBrowser(Context context, String url) {
		SecureClipboard.copy(context, CLIP_LABEL, url);
		Toast.makeText(context,
				R.string.zerion_url_copied_open_in_tor_browser,
				Toast.LENGTH_LONG).show();
	}
}
