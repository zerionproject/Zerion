# Building Zerion for F-Droid (native libraries from source)

Zerion contains no committed prebuilt binaries. Every native library is built
from pinned source, so an F-Droid build can reproduce the whole app. This
document describes how each native component is built.

## Native components

| Library | Loaded as | Source | How it is built |
|---|---|---|---|
| `libzargon2.so` | `zargon2` | `zerion-android/src/main/cpp/` (Argon2 C, vendored) | Gradle `externalNativeBuild` (CMake) — built automatically by the normal Android build. Nothing extra needed. |
| `libzmonero.so` | `zmonero` | `packaging/monero-android/` (JNI wrapper) + **official Monero**, built from pinned source | Built from source per ABI, then placed in `zerion-android/src/main/jniLibs/<abi>/`. See below. |
| `libpayjoin_ffi.so` | (not loaded) | `zerion-android/native/payjoin/` (Rust) | **Excluded from the APK** (`zerion-android/build.gradle` packaging `excludes`). Dormant; not built or shipped. |

The `.so` files are **not** committed (`.gitignore`); the build produces them.
Two Gradle gates enforce integrity on every `assemble*/bundle*`:

- `zerion-android/native/monero/verify-monero-native.gradle` — fails the build
  if a shipped ABI's `libzmonero.so` is missing, and verifies it against the
  per-ABI SHA-256 pinned in `packaging/monero-android/PROVENANCE.md`.
- `zerion-android/native/payjoin/verify-payjoin-native.gradle` — inert unless a
  Payjoin `.so` is present.

## Building `libzmonero.so`

The reproducible build is defined by `packaging/monero-android/Dockerfile` and
`packaging/monero-android/build-monero-android.sh`, and pins:

| Component | Pin |
|---|---|
| Monero | tag `v0.18.5.5`, commit `618450bc6b3c9fc87f82156c9b6153f6af00b814` |
| OpenSSL | `3.5.9` |
| Boost | `1.84.0` |
| libsodium | `1.0.19` |
| Android NDK | r27b (`ndkVersion 27.1.12297006`) |
| Base image | `debian:bookworm-20250630-slim` |

The build compiles Monero's `wallet_api` and its dependencies from source, then
links the small, auditable JNI wrapper (`packaging/monero-android/jni/zmonero.cpp`)
into `libzmonero.so`. No unofficial fork and no prebuilt Monero binary is used.
It runs per ABI (`arm64-v8a`, `armeabi-v7a`); each `.so` is stripped and its
SHA-256 recorded (see PROVENANCE.md).

Local / release build:

```
# for each ABI, build the .so into zerion-android/src/main/jniLibs/<abi>/
#   (see packaging/monero-android/Dockerfile for the exact pinned steps)
# build the Tor executable into packaging/tor-android/out/<abi>/
#   (packaging/tor-android/build-tor-android.sh, see its PROVENANCE.md; the
#   Gradle build refuses to package without it and verifies its hash)
# build the lyrebird executable into packaging/lyrebird-android/out/<abi>/
#   (packaging/lyrebird-android/build-lyrebird-android.sh, see its
#   PROVENANCE.md; the same gate applies)
./gradlew :zerion-android:assembleOfficialRelease -Pfdroid
```

None of these native artifacts is tracked in git; all are build outputs that
the pin gates verify, so a checkout without them cannot produce an APK.

## Notes for the F-Droid recipe

- Build `libzmonero.so` for `arm64-v8a` and `armeabi-v7a` from the pinned
  sources above into `zerion-android/src/main/jniLibs/<abi>/` before the Gradle
  step (a `prebuild`/`build` step replicating the Dockerfile, using F-Droid's
  NDK r27b).
- Build the Tor executable the same way with `packaging/tor-android/fdroid-build.sh`
  (the recipe's second `build:` line). From 3.0.18 that script then builds the
  lyrebird executable with `packaging/lyrebird-android/fdroid-build.sh`, from
  the NDK r29 it verified, so the line stays as it is and needs no Debian
  package beyond what the build image and the Tor build already use (curl, git,
  tar, gzip and unzip, and gpgv or sqv for the release signature; apt depends on
  one of the two, so the build server image carries at least one).
- Then run the reproducible app build: `assembleOfficialRelease -Pfdroid`
  (`gradle.properties` already sets `fdroid=true` and the build refuses any
  other value, so the flag is redundant: every build has static `BuildConfig`
  values and no baseline profile).
- `verify-monero-native.gradle` pins the expected `.so` SHA-256. A from-source
  build that reproduces the pinned bytes passes as-is; if F-Droid's toolchain
  produces a different-but-equivalent binary, update the pinned hashes in that
  gate + PROVENANCE.md to the F-Droid-reproducible values (the source is the
  integrity boundary for the F-Droid build).
- `libzargon2.so` needs nothing extra — Gradle builds it from `src/main/cpp`.
- Gradle dependency verification stays on: `gradle/verification-metadata.xml`
  is NOT removed, so every resolved dependency is checksum- and
  signature-verified and a mismatch fails the build. The native hash gates
  (`verify-monero-native.gradle`, `verify-payjoin-native.gradle`) and the Tor
  binary pin stay enabled too. Nothing is built with a warm cache or with a
  gate disabled to obtain a pass.

## fdroiddata recipe

The recipe below is what the F-Droid build needs on top of the 3.0.3 entry:
the Debian packages the native build uses, a writable `/build` (the build
runs as `vagrant` and the path is part of the reproducible output, because
Monero's logging macros embed source paths), NDK r27b, and a `build:` step
that produces `libzmonero.so` for both ABIs before Gradle runs. `commit` must
be the full forty-character hash of the release commit: the F-Droid maintainers
ask for the hash and not a tag or branch name there, so `commit: v3.0.12`,
`commit: master` and `commit: dev` are all wrong in fdroiddata even though
`UpdateCheckMode: Tags` is what detects the release. The tag is the reference
this project publishes, which is why `docs/release-manifest.json` carries no
commit hash of its own, and the immutable per-release manifest attached to the
GitHub release records the hash the F-Droid entry has to pin.

```yaml
  - versionName: <versionName>
    versionCode: <versionCode>
    commit: <full 40-character hash of the release commit>
    subdir: zerion-android
    sudo:
      - apt-get update
      - apt-get install -y g++ libc-dev cmake pkg-config libtool automake autoconf
        gperf file xz-utils lbzip2 make patch perl
      - mkdir -p /build
      - chown vagrant:vagrant /build
    gradle:
      - official
    srclibs:
      - reproducible-apk-tools@v0.3.0
    build:
      - ANDROID_NDK_HOME=$$NDK$$ ../packaging/monero-android/fdroid-build.sh >
        /tmp/libzmonero-build.log 2>&1 || (tail -n 300 /tmp/libzmonero-build.log; false)
      - NDK_CACHE=/build ../packaging/tor-android/fdroid-build.sh > /tmp/libtor-build.log
        2>&1 || (tail -n 300 /tmp/libtor-build.log; false)
    ndk: r27b
    gradleprops:
      - fdroid
    postbuild:
      - mv $$OUT$$ unaligned.apk
      - $$reproducible-apk-tools$$/zipalign.py --page-size 4 --pad-like-apksigner
        --replace unaligned.apk $$OUT$$
```

Four steps the 3.0.11 entry carried are gone, and one of them would fail a
3.0.12 build rather than merely do nothing:

- The two `prebuild` lines. One deleted a `bramble-java` include that
  `settings.gradle` no longer has. The other rewrote the link order into
  `build-monero-android.sh` and then asserted the rewrite with `grep -q`; the
  script now builds that order itself and compares the set against what is on
  disk, so the rewrite matches nothing and the assertion fails the build.
- `rm: libs/gradle-witness.jar`. The jar is gone from the tree, superseded by
  Gradle dependency verification.
- The `inplace-fix.py` step for the I2P reseed certificates. `i2p-embedded` is a
  `debugImplementation` dependency, so the release APK contains no I2P entry for
  it to fix.
- `submodules: true`. The repository has no submodules.

Gradle dependency verification is on in the recipe from 3.0.15. The newest
entry in fdroiddata, 3.0.19 at its release commit (checked 2026-12-11), has no
`rm:` step for `gradle/verification-metadata.xml`, so F-Droid's build of it
verifies every dependency by checksum and signature, and so does the APK
published here, which is the signed output of that build
(`fdroid build --test`, see the last section). A strict build from an empty
cache passes on Linux (CI job `strict-from-clean-cache`) and the metadata
lists the Linux `aapt2` artifact, so nothing in the buildserver's resolution
is outside the metadata. CI builds the reference APK from the newest
fdroiddata entry and refuses to start when that entry differs, after YAML
decoding and apart from the version and commit, from the recipe pinned in
`scripts/fdroid-recipe.yml`; a recipe change in fdroiddata therefore comes
with a reviewed change to that file (`scripts/fdroid-metadata.py`).

Earlier builds ran without it. The fdroiddata entries for 2.0.1 to 3.0.3
carry `rm: gradle/verification-metadata.xml` and stay in fdroiddata as
history. The entries that follow them there are 3.0.17, 3.0.18 and 3.0.19
(checked 2026-12-15), none of which removes the file, and F-Droid has
published each of the three (`channels.fdroid` in
`docs/release-manifest.json` and that file's history). The recipes behind the
APKs published here for 3.0.12 to 3.0.14 removed the file as well. Those builds used the strictly
locked versions without checksum and signature verification, and their
dependency integrity rested on the locked versions, HTTPS downloads and the
release-time comparison with an independent build that kept the metadata
(`scripts/build-fdroid-apk.sh`, which fails closed without it).

The CI reference build (`scripts/fdroid-reference-build.sh`) runs
fdroidserver and fdroiddata at fixed commits, not at their `master`
branches, so fdroidserver and fdroiddata cannot change without a commit here;
the build image (tag `buildserver-trixie`), `gradlew-fdroid` and the system
packages still follow upstream.
The pins are the commits that produced the 3.0.18 reference build:
fdroiddata `e3d332b139f35112ffe1503ec93606dbfd05ab40` (2026-10-20) and
fdroidserver `0c3166f227d5917c913fa0d66a1ecab3bc7362b8`, which was
fdroidserver's `master` on 2026-10-20. The script fetches each commit by its
hash and stops unless the checkout is exactly that commit, and it writes both
hashes to `provenance.txt` next to the APK. To move to newer commits, read the
current ones with
`git ls-remote https://gitlab.com/fdroid/fdroiddata.git master` and
`git ls-remote https://gitlab.com/fdroid/fdroidserver.git master`, change
`FDROIDDATA_COMMIT` and `FDROIDSERVER_COMMIT` in the script and the two
hashes in this paragraph in one commit, and keep it only when the CI
reference build passes with the new commits. The recipe itself still comes from the newest fdroiddata
entry (`scripts/fdroid-metadata.py`), so CI keeps testing what F-Droid will
build.

Two inputs are still not pinned by the recipe itself: it names
`reproducible-apk-tools` by the tag `v0.3.0`, which resolved to commit
`dc069dc4cddf6ab5162f3ed3be1bc8a14711273f` on 2026-10-10 (the commit
`scripts/build-fdroid-apk.sh` pins), and it installs CMake from the build
image's Debian packages.

The F-Droid build of 3.0.14 failed on the builder at the Monero hash gate:
the `libzmonero.so` the recipe's prebuild produced there did not match the
pinned hash. The gate is meant to fail that way; the cause is that the host
tools of the builder image (trixie: CMake 3.31, gcc 14) differ from the
pinned image the accepted hashes were produced in (bookworm: CMake 3.25.1,
gcc 12), and nothing in the recipe pinned them. The recipe still does not pin
them; the pins are only updated once both environments produce identical
bytes. A pin is never changed to a hash
read from a build log, and the gate is never relaxed for one builder; see
[SUPPLY_CHAIN.md](SUPPLY_CHAIN.md).

`fdroid-build.sh` fetches every dependency archive with a pinned SHA-256 and
clones Monero at the pinned commit. If the F-Droid maintainers prefer declared
inputs, the same archives can be supplied as srclibs; note that git checkouts
of Boost, OpenSSL and libsodium are not byte-identical to the release
tarballs, so the pinned hashes would have to be re-recorded from that build.

The Tor executable is built the same way by `packaging/tor-android/fdroid-build.sh`: the Tor release tag, libevent, OpenSSL and zlib are cloned at pinned commits that the script asserts, NDK r29 is downloaded and verified by hash, and the two `libtor.so` files land in `packaging/tor-android/out/`, where the Gradle build reads them and verifies them against `binaries.sha256` before packaging. The pins, the recorded hashes and the reproduction evidence are in `packaging/tor-android/PROVENANCE.md`.

The lyrebird pluggable-transport executable is built by `packaging/lyrebird-android/fdroid-build.sh`, which the Tor script runs last: lyrebird is cloned at the commit of its release tag, which the script asserts, the signature of the tag, or of the commit when the tag is not an annotated one, is verified against the signer's key committed in `packaging/lyrebird-android/keys/`, the official Go toolchain archive is downloaded and verified by hash, the Go modules are fetched through the Go module proxy and must match the tag's `go.sum`, and the two `liblyrebird.so` files land in `packaging/lyrebird-android/out/`, where the Gradle build reads them and verifies them against the same `binaries.sha256`. The step needs network access to `dl.google.com`, `gitlab.torproject.org` and `proxy.golang.org`, as the Tor step needs it for its sources and the NDK. The pins, the recorded hashes and the reproduction evidence are in `packaging/lyrebird-android/PROVENANCE.md`.

## Reproducibility of the shipped library

The pinned hashes are only meaningful if the shipped `.so` was built by the
committed recipe from a clean tree. 3.0.10 shipped a `libzmonero.so` that had
been relinked against dependency archives cached from an earlier revision of
the build script; a clean run of the committed recipe, in both the pinned
Debian image and F-Droid's own `buildserver-trixie` image, deterministically
produces different bytes, so F-Droid cannot verify 3.0.10 against the
published APK. From 3.0.11 on, the build script refuses a cache that was not
produced by the current script, the hashes in PROVENANCE.md and the Gradle
gate are the clean-build values, and a release must ship exactly those bytes.
To check a candidate before tagging, run the build in
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` and compare.

### What the 3.0.11 build failed on, and what 3.0.12 was measured to do

F-Droid built 3.0.11 and its own log
(`https://f-droid.org/repo/com.professor.zerion_31100.log.gz`) shows
`:zerion-android:verifyMoneroNativeArtifacts` failing: `libzmonero.so` for
arm64-v8a came out as `d8cbdf773a34937796b341e0460330237f25b36b607c4a5d405106b12d1aadce`
where the tag pins `6c59b64b5ae06c1189fdf27c4e5551c6c3f8bad83016c9b6311d0fff5ed0f2a3`,
twice in the same run, so their result was deterministic and simply not ours. The
input that differed was the build clock: OpenSSL writes its build date into
libcrypto unless `SOURCE_DATE_EPOCH` is set, the F-Droid build server sets a
per-commit value, and the script at that tag pinned nothing. It does now.

The 3.0.12 tree was then built in the same image the build server uses,
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` (Debian 13, cmake
3.31.6, gcc 14.2.0, GNU ld 2.44, NDK r27b), invoking what the recipe invokes.
Both libraries came out byte-identical to the pinned hashes, on a different host
distribution from the one that produced them, and the whole recipe path then
completed there, including the gate that failed for 3.0.11.

Comparing that Linux artifact with a Windows build of the same commit, all 1713
APK entries match except `lib/arm64-v8a/libzargon2.so` and
`lib/armeabi-v7a/libzargon2.so`: entry order, `classes.dex`, `resources.arsc`,
`libzmonero.so` and every asset are identical. The Windows copies embed host
source paths in their debug sections while the compiler is the same NDK clang in
both, which is the measurement behind the rule above.

Two further rules follow from the 3.0.11 investigation:

- The Monero archives are linked in the explicit order pinned in
  `build-monero-android.sh`. An unsorted directory enumeration is not
  reproducible across hosts even with identical inputs, because lld lays the
  output out in input order. The 3.0.11 fdroiddata recipe pins the same order
  with a `prebuild` edit of the tagged script; later tags carry it in the
  script itself.
- The release APK that goes on GitHub as the F-Droid reference binary must be
  built on Linux, in F-Droid's build layout, not on a Windows host. The Gradle
  native library `libzargon2.so` keeps debug sections, so a Windows build
  embeds Windows source paths and the Windows-host clang ident string; the
  machine code is identical, but F-Droid compares whole files. The practical
  procedure is to run `fdroid build --test` for the version in the
  `buildserver-trixie` image, sign the resulting unsigned APK with the release
  key, and publish that signed file as the release asset.
