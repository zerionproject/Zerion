package com.professor.zerion.android.vault.wallet.swap;

import org.briarproject.nullsafety.NotNullByDefault;

import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nullable;

@NotNullByDefault
public final class ThorName {

	private static final Pattern NAME = Pattern.compile("^[a-z0-9+_.-]{1,30}$");
	private static final Pattern OWNER = Pattern.compile("^[a-z0-9]{1,90}$");

	public final String name;
	public final String owner;
	public final long expiry;

	ThorName(String name, String owner, long expiry) {
		this.name = name;
		this.owner = owner;
		this.expiry = expiry;
	}

	static boolean valid(String name) {
		return NAME.matcher(name).matches();
	}

	public static ThorName parse(@Nullable String json) throws SwapException {
		Map<String, Object> m = ThorJson.obj(ThorJson.root(json));
		String name = ThorJson.str(m, "name");
		String owner = ThorJson.str(m, "owner");
		if (!valid(name) || !OWNER.matcher(owner).matches()) {
			throw ThorJson.malformed();
		}
		return new ThorName(name, owner,
				ThorJson.uintLong(m, "expire_block_height"));
	}

	@Override
	public boolean equals(@Nullable Object o) {
		if (!(o instanceof ThorName)) return false;
		ThorName n = (ThorName) o;
		return name.equals(n.name) && owner.equals(n.owner)
				&& expiry == n.expiry;
	}

	@Override
	public int hashCode() {
		return (name.hashCode() * 31 + owner.hashCode()) * 31
				+ Long.hashCode(expiry);
	}
}
