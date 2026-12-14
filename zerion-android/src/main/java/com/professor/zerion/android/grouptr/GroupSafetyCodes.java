package com.professor.zerion.android.grouptr;

import android.content.Context;

import com.professor.zerion.R;
import com.professor.zerion.android.contact.identity.IdentityDisplay;
import com.professor.zerion.android.security.SecureAlertDialogBuilder;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.grouptr.GroupTrManager;
import org.zerionproject.app.api.grouptr.GroupTrMember;
import org.zerionproject.app.api.grouptr.GroupTrState;
import org.zerionproject.core.api.contact.Contact;
import org.zerionproject.core.api.contact.ContactManager;
import org.zerionproject.core.api.db.DbException;
import org.zerionproject.core.api.identity.IdentityManager;
import org.zerionproject.core.util.StringUtils;

import java.util.HashMap;
import java.util.Map;

import javax.annotation.Nullable;

@NotNullByDefault
final class GroupSafetyCodes {

	private GroupSafetyCodes() {
	}

	static Map<String, byte[]> mlDsaKeys(GroupTrState s,
			GroupTrManager groups, ContactManager contacts,
			IdentityManager identity, @Nullable byte[] localPub)
			throws DbException {
		Map<String, byte[]> keys = new HashMap<>();
		for (GroupTrMember m : s.getMembers()) {
			byte[] key = m.getMlDsaPubKey();
			if (key != null && key.length > 0) {
				keys.put(StringUtils.toHexString(m.getPubKey()), key);
			}
		}
		if (s.usesGroupKeys()) {
			Map<String, byte[]> held =
					groups.getMemberMlDsaKeys(s.getGroupId());
			if (held != null) keys.putAll(held);
			return keys;
		}
		for (Contact c : contacts.getContacts()) {
			byte[] key = c.getMlDsaSigPublicKey();
			if (key != null) {
				keys.put(StringUtils.toHexString(c.getAuthor()
						.getPublicKey().getEncoded()), key);
			}
		}
		byte[] own = identity.getLocalMlDsaSigPublicKey();
		if (localPub != null && own != null) {
			keys.put(StringUtils.toHexString(localPub), own);
		}
		return keys;
	}

	static boolean listed(boolean groupKeys, boolean own) {
		return groupKeys || !own;
	}

	static void show(Context ctx, boolean groupKeys, boolean own,
			byte[] memberKey, @Nullable byte[] mlDsa, String name) {
		String code = IdentityDisplay.lines(memberKey, mlDsa,
				ctx.getString(R.string.identity_fingerprint_hybrid_format),
				ctx.getString(R.string.identity_fingerprint_classical_format));
		int title = groupKeys && own
				? R.string.grouptr_my_safety_code_in_group
				: R.string.grouptr_member_safety_code;
		String message;
		if (groupKeys && own) {
			message = ctx.getString(R.string.grouptr_my_safety_code_message,
					code);
		} else if (groupKeys) {
			message = ctx.getString(
					R.string.grouptr_member_safety_code_group_message,
					name, code);
		} else {
			message = ctx.getString(
					R.string.grouptr_member_safety_code_message, name, code);
		}
		new SecureAlertDialogBuilder(ctx, R.style.ZerionDialogTheme)
				.setTitle(title)
				.setMessage(message)
				.setPositiveButton(android.R.string.ok, null)
				.show();
	}
}
