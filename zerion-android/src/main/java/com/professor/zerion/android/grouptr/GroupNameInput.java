package com.professor.zerion.android.grouptr;

import android.text.InputFilter;
import android.widget.EditText;

import com.professor.zerion.R;
import com.professor.zerion.android.util.Utf8ByteLengthFilter;

import org.briarproject.nullsafety.NotNullByDefault;
import org.zerionproject.app.api.grouptr.GroupTrAuthException;
import org.zerionproject.app.api.grouptr.GroupTrIncognitoNames;
import org.zerionproject.app.api.grouptr.GroupTrLimits;

import androidx.annotation.StringRes;

@NotNullByDefault
final class GroupNameInput {

	private GroupNameInput() {
	}

	static void limitGroupName(EditText input) {
		input.setFilters(new InputFilter[] {new Utf8ByteLengthFilter(
				GroupTrLimits.MAX_GROUP_NAME_LENGTH)});
	}

	static void limitAlias(EditText input) {
		input.setFilters(new InputFilter[] {new Utf8ByteLengthFilter(
				GroupTrLimits.MAX_MEMBER_NAME_LENGTH)});
	}

	@StringRes
	static int groupNameProblem(String name) {
		return GroupTrLimits.groupNameFits(name) ? 0 : R.string.name_too_long;
	}

	@StringRes
	static int aliasProblem(String alias) {
		if (alias.isEmpty()) return 0;
		if (!GroupTrLimits.memberNameFits(alias)) return R.string.name_too_long;
		if (GroupTrIncognitoNames.isIncognitoName(alias.trim())) {
			return R.string.grouptr_alias_looks_incognito;
		}
		return 0;
	}

	@StringRes
	static int refusal(GroupTrAuthException e, @StringRes int otherwise) {
		if (e.getReason() == GroupTrAuthException.Reason.NAME_TOO_LONG) {
			return R.string.name_too_long;
		}
		if (e.getReason()
				== GroupTrAuthException.Reason.NAME_LOOKS_INCOGNITO) {
			return R.string.grouptr_alias_looks_incognito;
		}
		return otherwise;
	}
}
