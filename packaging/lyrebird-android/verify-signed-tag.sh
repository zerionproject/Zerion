#!/usr/bin/env bash
# Verifies that a tag in a local git clone points at the expected commit and
# that a good OpenPGP signature made by the expected primary key covers it,
# checked against nothing but the given key file. An annotated tag must carry
# that signature itself. A tag that is not annotated, which is only a name for
# a commit, is accepted when the commit it names is the expected one and that
# commit carries the signature. Nothing else is accepted: an annotated tag
# without a signature is refused even when its commit is signed. It uses gpgv when it is
# installed and sqv otherwise; Debian's apt depends on gpgv, or since trixie on
# gpgv or sqv, so every Debian host and F-Droid's build server image has one. gpgv runs with a
# private, temporary home and a keyring holding only that key, so no key or
# trust setting of the host takes part. A signature made while the key was
# valid still verifies after the key expires; a bad signature, a signature by
# any other key, a revoked key, an unsigned tag, an unsigned commit under a tag
# that is not annotated, or a missing verifier fails.
#
# Usage: verify-signed-tag.sh <clone> <tag> <commit> <key.asc> <fingerprint>
set -euo pipefail

[ "$#" -eq 5 ] || { echo "usage: $0 <clone> <tag> <commit> <key.asc> <fingerprint>" >&2; exit 2; }
clone="$1" tag="$2" commit="$3" key="$4" fpr="$5"

die() { echo "verify-signed-tag: $*" >&2; exit 1; }

kind="$(git -C "${clone}" cat-file -t "refs/tags/${tag}" 2> /dev/null || true)"
tmp="$(mktemp -d)"
trap 'rm -rf "${tmp}"' EXIT
case "${kind}" in
	tag)
		what="tag ${tag}"
		git -C "${clone}" cat-file tag "refs/tags/${tag}" > "${tmp}/tag"
		[ "$(sed -n '1s|^object ||p' "${tmp}/tag")" = "${commit}" ] || die "tag ${tag} does not point at ${commit}"
		grep -qx "tag ${tag}" "${tmp}/tag" || die "the tag object of ${tag} names another tag"

		start="$(grep -n -x -m1 -e '-----BEGIN PGP SIGNATURE-----' "${tmp}/tag" | cut -d: -f1 || true)"
		[ -n "${start}" ] || die "tag ${tag} is not signed"
		head -n "$((start - 1))" "${tmp}/tag" > "${tmp}/payload"
		tail -n "+${start}" "${tmp}/tag" > "${tmp}/signature.asc"
		;;
	commit)
		# The signature of a commit is its gpgsig header: the armored
		# signature with one space before every line after the first. What
		# was signed is the commit object without that header.
		what="commit ${commit} of tag ${tag}"
		[ "$(git -C "${clone}" rev-parse --verify -q "refs/tags/${tag}")" = "${commit}" ] || die "tag ${tag} does not point at ${commit}"
		git -C "${clone}" cat-file commit "${commit}" > "${tmp}/commit"
		[ "$(sed '/^$/q' "${tmp}/commit" | grep -c '^gpgsig ')" = 1 ] || die "commit ${commit} of tag ${tag} does not carry exactly one signature"
		awk -v payload="${tmp}/payload" -v signature="${tmp}/signature.asc" '
			body { print > payload; next }
			/^$/ { body = 1; print > payload; next }
			/^gpgsig / { insig = 1; print substr($0, 8) > signature; next }
			insig && /^ / { print substr($0, 2) > signature; next }
			{ insig = 0; print > payload }
		' "${tmp}/commit"
		[ "$(head -n1 "${tmp}/signature.asc")" = "-----BEGIN PGP SIGNATURE-----" ] || die "commit ${commit} of tag ${tag} is not signed with OpenPGP"
		;;
	*)
		die "${tag} is neither an annotated tag nor a tag that names a commit"
		;;
esac

grep -qx -e '-----BEGIN PGP PUBLIC KEY BLOCK-----' "${key}" || die "${key} is not an armored public key"
sed -e '1,/^$/d' -e '/^=/d' -e '/^-----END PGP PUBLIC KEY BLOCK-----$/,$d' "${key}" | base64 -d > "${tmp}/key.gpg"

if command -v gpgv > /dev/null 2>&1; then
	mkdir -m 700 "${tmp}/home"
	LC_ALL=C gpgv --homedir "${tmp}/home" --status-fd 1 --keyring "${tmp}/key.gpg" \
		"${tmp}/signature.asc" "${tmp}/payload" > "${tmp}/status" 2> "${tmp}/log" || true
	if grep -qE '^\[GNUPG:\] (BADSIG|ERRSIG|REVKEYSIG|EXPSIG|NO_PUBKEY) ' "${tmp}/status" \
		|| ! grep -qE '^\[GNUPG:\] (GOODSIG|EXPKEYSIG) ' "${tmp}/status"; then
		die "gpgv did not verify ${what}: $(tr '\n' ' ' < "${tmp}/log")"
	fi
	primary="$(awk '$1 == "[GNUPG:]" && $2 == "VALIDSIG" { print $NF }' "${tmp}/status")"
	[ "${primary}" = "${fpr}" ] || die "${what} is signed by ${primary:-an unknown key}, not by ${fpr}"
	verifier=gpgv
elif command -v sqv > /dev/null 2>&1; then
	LC_ALL=C sqv --keyring "${tmp}/key.gpg" --signature-file "${tmp}/signature.asc" \
		"${tmp}/payload" > "${tmp}/status" 2> "${tmp}/log" \
		|| die "sqv did not verify ${what}: $(tr '\n' ' ' < "${tmp}/log")"
	grep -qix "${fpr}" "${tmp}/status" || die "${what} is signed by $(tr '\n' ' ' < "${tmp}/status"), not by ${fpr}"
	verifier=sqv
else
	die "neither gpgv nor sqv is installed"
fi
if [ "${kind}" = tag ]; then
	echo "verified tag ${tag} at ${commit}: good signature by ${fpr} (${verifier})"
else
	echo "verified commit ${commit} of tag ${tag}: good signature by ${fpr} (${verifier})"
fi
