# Rebuilding a published Android APK

This page is for anyone outside the project who wants to check that a
published Zerion APK was built from the source code of its release tag. You
rebuild the APK from the tag on your own Linux machine, in the same build
image F-Droid uses, and compare the result with the published file. Nothing
here needs the project's keys or any account.

The steps run the same scripts the project's continuous integration runs for
every commit (`.github/workflows/build-and-test.yml`, job `release-build`):
`scripts/fdroid-metadata.py` writes the F-Droid metadata for the commit, and
`scripts/fdroid-reference-build.sh` runs `fdroid build --test --on-server` in
F-Droid's build server image. The published APK is the signed output of that
same build ([FDROID.md](FDROID.md)), so the only part you cannot rebuild is
the signature, which needs the release key.

The steps work for `v3.0.19` and later tags. Earlier tags do not carry
`scripts/fdroid-recipe.yml` and the recipe check that goes with it.

## What you need

- A Linux machine on x86-64 (the examples use Debian or Ubuntu package
  names), with a network connection: the build downloads F-Droid's tools,
  the Android SDK and NDK, the Tor, lyrebird and Monero sources, the Go
  toolchain and modules, and every Gradle dependency, each checked against a
  pinned hash ([SUPPLY_CHAIN.md](SUPPLY_CHAIN.md)).
- Docker, able to run containers (as root, or as a user in the `docker`
  group).
- Free disk space for F-Droid's build server image and the build, several
  tens of gigabytes. The project's CI deletes preinstalled toolchains from
  its runner before it pulls the image to make room.
- `git`, `curl`, `python3` with PyYAML, `apksigner` and `apksigcopier`.

On Debian or Ubuntu:

    sudo apt-get update
    sudo apt-get install -y git curl python3 python3-yaml docker.io apksigner apksigcopier

You do not need a JDK, the Android SDK or Gradle on the host: all of that
runs inside the container.

## How long it takes

On GitHub's hosted `ubuntu-latest` runner the whole job, including pulling
the image, took 24 to 27 minutes in the runs of 14 and 15 December 2026. A
slower machine or connection takes longer; the CI job allows up to 330
minutes before it gives up.

## 1. Check out the release tag

Pick the release you want to check. The examples use 3.0.19; replace the
version for another release.

    VERSION=3.0.19
    TAG=v$VERSION
    git clone https://github.com/zerionproject/Zerion.git
    cd Zerion
    git checkout "$TAG"
    COMMIT=$(git rev-parse "$TAG^{commit}")
    echo "$COMMIT"

For 3.0.19 this prints `e9ec7da0fff8bd42a99c1b847e9749affdaf0042`.
[SECURITY.md](../SECURITY.md) explains that a release commit is the commit of
its tag, and the F-Droid entry for the version pins the same full hash (step
2 shows how to see it). Run every later command from this checkout, because
`scripts/fdroid-metadata.py` reads the version from
`zerion-android/build.gradle` in the current directory.

## 2. Write the F-Droid metadata for the tag

This is what CI does in its step "Metadata that builds this commit with
F-Droid's current recipe":

    WORK="$HOME/zerion-rebuild"
    mkdir -p "$WORK/in" "$WORK/out"
    curl -fsSL -o "$WORK/upstream.yml" \
      https://gitlab.com/fdroid/fdroiddata/-/raw/master/metadata/com.professor.zerion.yml
    python3 scripts/fdroid-metadata.py "$WORK/upstream.yml" \
      "$COMMIT" /in/zerion.git "$WORK/in/metadata.yml"
    git clone -q --bare . "$WORK/in/zerion.git"
    cp scripts/fdroid-reference-build.sh "$WORK/in/"
    export VERCODE=$(sed -n -E 's/^\s*versionCode ([0-9]+)$/\1/p' zerion-android/build.gradle)
    echo "$VERCODE"

`fdroid-metadata.py` takes the newest build entry of F-Droid's own metadata
for Zerion, refuses it unless it is, field for field, the recipe pinned in
`scripts/fdroid-recipe.yml` at your tag (version, version code and commit
excepted), and writes a metadata file with that one entry pointed at your
commit and at the bare clone that the container sees as `/in/zerion.git`.
It prints `metadata for 3.0.19 (31900) at <commit>`.

To see the commit F-Droid itself recorded for the version, look at its entry
in the file you downloaded:

    grep -A 2 "versionName: $VERSION" "$WORK/upstream.yml"

The `commit:` line there must equal `$COMMIT`.

If the script stops with "differs from scripts/fdroid-recipe.yml", the newest
F-Droid entry belongs to a later release whose recipe changed. Download the
file from an fdroiddata commit at which the version you rebuild was the
newest entry (the history of `metadata/com.professor.zerion.yml` on
gitlab.com/fdroid/fdroiddata), replace `master` in the URL with that commit
hash, and run the script again. Do not edit the recipe by hand: the point of
the check is that the build uses the reviewed recipe and nothing else.

## 3. Build in F-Droid's build server image

This is what CI does in its step "Release build in F-Droid's build server
image":

    image=registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie
    docker pull -q "$image"
    docker image inspect --format '{{index .RepoDigests 0}}' "$image" | tee "$WORK/out/image.txt"
    docker run --rm -e VERCODE \
      -v "$WORK/in:/in:ro" -v "$WORK/out:/out" \
      "$image" bash /in/fdroid-reference-build.sh

Use `sudo docker ...` if your user is not in the `docker` group.
Inside the container `fdroid-reference-build.sh` fetches fdroidserver and
fdroiddata at the commits pinned in the script and stops unless the checkouts
are exactly those commits, puts the metadata from step 2 in place, runs
`fdroid lint`, and then `fdroid build --test --on-server` for
`com.professor.zerion:$VERCODE`. The build compiles Tor, lyrebird and the
Monero library from pinned source (the two `build:` lines of the recipe) and
runs every Gradle release gate: dependency verification, the native hash
pins, `enforceNoLogs`, `verifyTranslations`, R8 and the wallet regression
tests. A gate that refuses stops the build, and no APK is written.

When it finishes, `$WORK/out` holds (owned by root, because the container
runs as root):

- `com.professor.zerion_<VERCODE>-unsigned.apk`: the rebuilt APK, without a
  signature. The script prints its SHA-256 as its last line.
- `fdroid-build.log`: the full build log.
- `provenance.txt`: the fdroiddata and fdroidserver commits used.
- `image.txt`: the digest of the build image you pulled.

The image tag `buildserver-trixie`, `gradlew-fdroid` and the Debian packages
inside the image follow upstream and are not pinned
([FDROID.md](FDROID.md)); `image.txt` records which image you used.

## 4. Get and check the published APK

    curl -fLO "https://github.com/zerionproject/Zerion/releases/download/$TAG/zerion-$VERSION.apk"
    sha256sum "zerion-$VERSION.apk"
    grep '"sha256"' docs/release-manifest.json
    apksigner verify --print-certs "zerion-$VERSION.apk"

The SHA-256 must equal `apk.sha256` in `docs/release-manifest.json` at the
tag (for 3.0.19,
`c6c430b9ebe35f091a3c074b9b8534085aa68d953455d1ef14f4669e00311f21`), and
`apksigner` must print the release certificate digest
`d7fdb11125890d133ae89d8ba4f4331d9045e21ef01d9899a7cdee6888f704c8` for
signer 1. [RELEASE_VERIFICATION.md](RELEASE_VERIFICATION.md) shows how to
check that certificate and the signed release manifest on their own.

F-Droid publishes the same file: its APK for a version is the signed APK
above, byte for byte (`channels.fdroid.note` in the manifest), so
`https://f-droid.org/repo/com.professor.zerion_<VERCODE>.apk` can be
compared the same way.

An APK installed from Google Play cannot be compared this way: Play installs
APKs that Google generates from the uploaded bundle and signs with Google's
key ([RELEASE_VERIFICATION.md](RELEASE_VERIFICATION.md)).
`scripts/compare-bundle-apk.py` compares a Play bundle with the APK entry by
entry, but needs the bundle file, which is not published.

## 5. Compare

### What is expected to differ

Only the signature. Release APKs are signed with APK signature schemes v2
and v3 and without v1 (`scripts/sign-release.sh`: the minimum Android
version is 10, API 29), so there are no signature files under `META-INF/`.
The v2 and v3 signatures sit in the APK Signing Block, a section of the file
between the last ZIP entry and the central directory. The rebuilt APK has no
such block, so the two files differ in size and in their SHA-256, while every
ZIP entry, its order and its bytes must be the same.

### Byte for byte, with the published signature copied

`apksigcopier` copies the signature of the published APK onto the rebuilt
one. If the rebuild is the same APK, the result is the published file:

    apksigcopier copy "zerion-$VERSION.apk" \
      "$WORK/out/com.professor.zerion_${VERCODE}-unsigned.apk" rebuilt-signed.apk
    apksigner verify rebuilt-signed.apk
    sha256sum rebuilt-signed.apk "zerion-$VERSION.apk"
    cmp rebuilt-signed.apk "zerion-$VERSION.apk" && echo IDENTICAL

`apksigner verify` succeeds only when the copied signature is valid for the
rebuilt contents, and `cmp` prints nothing and the last line prints
`IDENTICAL` when the two files are the same byte for byte. F-Droid's
metadata for Zerion names the published APK (`Binaries`) and the release
certificate (`AllowedAPKSigningKeys`) for its own comparison;
`scripts/fdroid-metadata.py` leaves the `Binaries` line out of the metadata
it writes, so your build never downloads the published file. The
`--page-size 4 --pad-like-apksigner` alignment in the recipe's `postbuild`
step is what makes the unsigned APK line up with what `apksigner` produces.

### Entry by entry, without extra tools

To see which entries differ, if any, compare the two ZIP files with
Python's standard library:

    python3 - "zerion-$VERSION.apk" "$WORK/out/com.professor.zerion_${VERCODE}-unsigned.apk" <<'EOF'
    import sys, zipfile
    a, b = (zipfile.ZipFile(p) for p in sys.argv[1:3])
    na = [i.filename for i in a.infolist()]
    nb = [i.filename for i in b.infolist()]
    sa, sb = set(na), set(nb)
    print("entries:", len(na), len(nb), "same order:", na == nb)
    for n in sorted(sa - sb):
        print("ONLY IN PUBLISHED", n)
    for n in sorted(sb - sa):
        print("ONLY IN REBUILT  ", n)
    diff = sorted(n for n in sa & sb if a.read(n) != b.read(n))
    for n in diff:
        print("DIFFERS          ", n)
    print("differing entries:", len(diff))
    EOF

A matching rebuild prints the same entry count twice, `same order: True`,
no `ONLY IN` or `DIFFERS` lines and `differing entries: 0`. For a closer look
at a difference, `diffoscope` (Debian package `diffoscope`) shows the two
files side by side.

## If something does not match

First rule out the usual causes: a tag other than the published version, a
metadata file written from another fdroiddata entry, or a build that stopped
at a gate (then `fdroid-build.log` ends with the gate's message and no APK is
written).

A difference that remains is a security matter. Report it privately, as
[SECURITY.md](../SECURITY.md) describes: a
[private GitHub security advisory](https://github.com/zerionproject/Zerion/security/advisories/new)
or email to `support@zerion.chat` (a throwaway address over Tor is fine).
Include:

- the tag and `$COMMIT`, and `$VERCODE`;
- `image.txt` and `provenance.txt`;
- the SHA-256 of the published APK, of the rebuilt unsigned APK and of
  `rebuilt-signed.apk`;
- the output of the entry comparison above;
- `fdroid-build.log` (compressed), or say that you can send it.
