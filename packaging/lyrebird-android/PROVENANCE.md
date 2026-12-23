# lyrebird for Android build - provenance & reproducibility

This is the supply-chain record for the lyrebird executable the app ships,
`liblyrebird.so`, one per shipped ABI. lyrebird is the pluggable-transport
program Tor starts when the configured bridges use obfs4, meek, snowflake or
webtunnel; every byte the app sends through such a bridge passes through it.
It is built from the signed upstream release with the official Go
toolchain and the Android NDK, both verified by hash, and with exactly the Go
modules the release's `go.sum` names. The result is verified by hash by the
build before packaging and by the app before every Tor start, against the
same pin file as Tor. No prebuilt lyrebird binary is used.

## Why the build moved in tree

Up to 3.0.17 the app took lyrebird 0.6.2 from the Briar Project's published
`org.briarproject:lyrebird-android` artifact, built by that project's
go-reproducer with Go 1.22.12. Go 1.22 stopped receiving security fixes when
Go 1.24 was released (the Go project supports the two newest major releases),
and lyrebird 0.10.2, the current upstream release, declares `go 1.26.10` in its
`go.mod`, so it cannot be built with that toolchain at all. The build now runs
from this directory with the current Go 1.26 point release.

What changed upstream between 0.6.2 and 0.10.0 (lyrebird's ChangeLog): webtunnel
gained certificate chain pinning, several server names, uTLS by default and the
`sni-imitation` option (0.7.0); meek gained several url and front pairs per
bridge line through the `targets` argument (0.8.0); the chrome120 uTLS
imitation profile was fixed (0.8.1); the proxy configuration of snowflake was
fixed (0.9.0); the snowflake library moved to 2.15.3 (0.10.0), which also raised
its pion DTLS and STUN modules to 3.1.5 and 3.1.6, closing panics a hostile
snowflake peer or STUN server could trigger in 3.1.2 and 3.1.1 (CVE-2026-54908,
CVE-2026-54909), klauspost/compress to 1.19.2 (CVE-2026-63209) and brotli to
1.2.2. golang.org/x/net stayed at 0.59.0 in 0.10.0, which left the HTTP/2
client CPU exhaustion of CVE-2026-78669, reachable only from a hostile meek or
webtunnel bridge, open until 0.10.1. The bridge lines the app bundles use none of the new arguments;
`BundledBridgeSourcesTest` checks every bundled line against the arguments the
pinned lyrebird parses and fails when a line needs a newer one, for example
meek `targets` with a lyrebird older than 0.8.0.

0.10.1 (2026-12-01) and 0.10.2 (2026-12-17) change no code of lyrebird itself:
between 0.10.0 and 0.10.2 only `go.mod`, `go.sum`, the ChangeLog and
upstream's compatibility patch for an old Go differ. They raise linked
modules, 0.10.1 to the first and 0.10.2 to the second version named here:

- the snowflake library from 2.15.3 to 2.15.4 and 2.15.5, whose own changes
  are on the bridge and broker side;
- pion/dtls from 3.1.5 to 3.1.13 and 3.1.14. 3.1.13 closes a confusion of
  signature schemes in the handshake that lets a peer be impersonated
  (CVE-2026-135388) and three ways for a peer to use up memory or processor
  time during a handshake (CVE-2026-135391, CVE-2026-135392,
  CVE-2026-135393); 3.1.14 closes two bypasses of client authentication
  through the session cache (CVE-2026-135389, CVE-2026-135390). DTLS is the
  layer between the app and a volunteer snowflake proxy; Tor authenticates
  the bridge itself inside that connection;
- golang.org/x/net from 0.59.0 to 0.62.0 and 0.64.0, which closes
  CVE-2026-78669 and a second finding in the HTTP/2 client, which accepted
  malformed framing headers (CVE-2026-78660); the other advisories fixed on
  the way are in HTTP/2 servers, in the html package, in IDNA processing
  (CVE-2026-97044) and in the reverse proxy;
- klauspost/compress from 1.19.2 to 1.20.2 (a panic in zstd on a crafted
  frame, CVE-2026-116591) and brotli from 1.2.2 to 1.2.7 (excessive memory
  allocation on a crafted stream, CVE-2026-111497), both in 0.10.1;
- golang.org/x/crypto from 0.57.0 to 0.59.0 and 0.60.0, x/sys from 0.48.0 to
  0.50.0, x/text from 0.42.0 to 0.44.0, and the AWS SDK modules;
- pion/transport/v5 5.0.0 is linked in addition to v4, so each executable now
  links 62 modules instead of 61.

Go 1.26.12 (2026-12-08) has security fixes in mime, mime/multipart and
net/http (CVE-2026-97044, CVE-2026-97047, CVE-2026-97048, CVE-2026-97049,
CVE-2026-97053; the last one pooled an HTTP/2 connection made through an HTTPS
proxy under the name of the target). The advisories named for 0.10.1, 0.10.2
and Go 1.26.12 are the ones the OSV database listed on 2026-12-23 for the
earlier versions; it
listed none for pion/dtls 3.1.14, x/net 0.64.0, x/crypto 0.60.0, compress
1.20.2, brotli 1.2.7 or the Go 1.26.12 standard library.

## What is built

- `liblyrebird.so` for `arm64-v8a` and `armeabi-v7a`: the lyrebird client
  (`./cmd/lyrebird`), with cgo, as a position-independent executable for
  Android API 21, stripped of symbols and debug information, with a 16 KB
  maximum page size. It reports version `0.10.2` to Tor.
- The executable is a Go program and statically links the Go runtime and
  standard library and the Go modules listed in `out/<abi>/liblyrebird.so.buildinfo`
  (the output of `go version -m`); their licences are recorded in NOTICE.md.

## Pins

| Component | Pin |
|---|---|
| lyrebird | tag `0.10.2`, commit `0b5d00a0abb2ba558b242713be19a96b377a64fd`, from `https://gitlab.torproject.org/tpo/anti-censorship/pluggable-transports/lyrebird.git`. Upstream published 0.10.2 as a tag that is not annotated, which is only a name for a commit and cannot carry a signature; the commit it names carries a good signature (made 2026-12-17) by Cecylia Bocovich (cohosh), primary key `5A618CE840883942BAF1334F009DE379FD9B7B90`, which does not expire, the key that also signed the annotated tags 0.10.0 and 0.10.1. That key is published by the Tor Project's own web key directory for `cohosh@torproject.org` (`https://openpgpkey.torproject.org/.well-known/openpgpkey/torproject.org/hu/rwug38dmktmtmn7c39k3ch7ghyf9h9o1?l=cohosh`, fetched 2026-11-18) and is also in tor-browser-build's `keyring/anti-censorship.gpg`; the key as served by the web key directory, exported armoured and committed as `keys/5A618CE840883942BAF1334F009DE379FD9B7B90.asc` (SHA-256 `3dd605dcb45c1d222b560374db7e432b431195705c25d1d02a334963be71a15f`, pinned in the script), verifies the commit. Up to 3.0.18 the pinned signer was Ruben Pollan (meskio), `07948FFA64160A425BCD27EAC732B1D1C28F4E2F`, who signed 0.9.0; his key file was removed with the pin. The script checks the signature itself on every build with `verify-signed-tag.sh`, which uses gpgv or, where gpgv is not installed, sqv, against that key alone. It accepts an annotated tag that points at the pinned commit and carries a good signature made by that primary key, or a tag that is not annotated when the commit it names is the pinned commit and that commit carries such a signature (its `gpgsig` header, checked over the commit object without that header), and it refuses the checkout in every other case, including an annotated tag without a signature whose commit is signed |
| `go.sum` | the file of that commit, SHA-256 `8edad3cb1b99575a2cd28fa1bbfc34ff5295a8f34de33d3772ad42944e6de5a0` |
| Go | 1.26.12, the official `go1.26.12.linux-amd64.tar.gz`, SHA-256 `625e6b3f7170876645a980a9c5813c1bba8b3182ba2d06f002b8dcbb599b9f1f` as listed at https://go.dev/dl/?mode=json; `GOTOOLCHAIN=local` |
| Go modules | exactly those named by `go.sum`, downloaded from `proxy.golang.org` with `-mod=readonly` (go.mod and go.sum cannot change, a module without a go.sum entry is refused) and checked by `go mod verify`; the build itself runs with `GOPROXY=off`. 62 modules are linked into each executable, and the script refuses an executable whose build information lists a module whose version and hash are not in `go.sum`, or a replaced module |
| Android NDK | r29 (`29.0.14206865`), zip SHA-256 `4abbbcdc842f3d4879206e9695d52709603e52dd68d3c1fff04b3b5e7a308ecf`, the same zip and stamp file as the Tor build; the script refuses to run when its NDK pin differs from `../tor-android/build-tor-android.sh` |
| Android API | 21 (`aarch64-linux-android21-clang`, `armv7a-linux-androideabi21-clang`) |
| Go build | `CGO_ENABLED=1 GOOS=android GOARCH=arm64` (or `GOARCH=arm GOARM=7`), `CGO_CFLAGS=-O2`, `CGO_LDFLAGS=-Wl,-z,max-page-size=16384`, `go build -trimpath -buildvcs=false -buildmode=pie -ldflags "-s -w -checklinkname=0 -X main.lyrebirdVersion=0.10.2" ./cmd/lyrebird` |
| Pins | every pin in this table is a constant in the script; the environment chooses only locations (`ABIS`, `WORK`, `OUT`, `NDK_CACHE`, `ANDROID_NDK_R29`), and an NDK or Go toolchain directory is accepted only with the stamp of a hash this repository's scripts verified, with no override |
| Environment | every Go command runs under `env -i` with a fixed `PATH`, `HOME`, `GOROOT`, `GOPATH`, `GOMODCACHE`, `GOCACHE`, `LC_ALL=C`, `TZ=UTC`, `GOENV=off`, `GOWORK=off`, `GOFLAGS=-mod=readonly -modcacherw` and an empty `GOEXPERIMENT`; only a proxy setting of the host is passed through. The build cache is removed before each run |
| ABIs | arm64-v8a, armeabi-v7a |

`-checklinkname=0`: since Go 1.23 the linker refuses a `go:linkname`
reference into the standard library that the library does not mark as
allowed. `github.com/wlynxg/anet` 0.0.5, which the Pion WebRTC modules behind
snowflake use to list network interfaces on Android, refers to `net.zoneCache`;
without the flag the link fails with `invalid reference to net.zoneCache`
(checked with this script's inputs on 2026-10-18). The flag only lets the
linker accept such references, so the script checks what anet relies on before
it builds: `ipv6ZoneCache` must have exactly the fields `sync.RWMutex`,
`lastFetched time.Time`, `toIndex map[string]int` and `toName map[int]string`,
in that order, in the toolchain's `net/interface.go`, in x/net's
`internal/socket/sys_posix.go` and in anet's `interface_android.go`; the two
originals must declare `zoneCache` of that type, and anet's only `go:linkname`
targets must be `net.zoneCache` and x/net's `internal/socket.zoneCache`. A Go
release that changes the struct stops the build until anet's copy matches
again. In Go 1.26.11, as in 1.26.9, the struct is at `src/net/interface.go` lines 182 to 187,
the same fields as anet 0.0.5's copy at lines 157 to 162; the build of
2026-12-23 found the same fields in Go 1.26.12, x/net 0.64.0 and anet 0.0.5.

The script asserts the commit after checkout, records the tag, commit, Go
release, NDK revision and `go.sum` hash in `out/SOURCES.txt`, the module
verification in `out/go-mod-verify.txt`, the build information of each
executable in `out/<abi>/liblyrebird.so.buildinfo` and its SHA-256 next to it.
It also refuses an output that is not an ELF executable of the ABI's class and
machine with Android's program interpreter (`/system/bin/linker64`,
`/system/bin/linker`), that still carries a symbol table or debug sections, or,
on arm64, whose loadable segments are not aligned to 16 KB.

After the build it writes `out/licenses.txt`: the licence and notice files of
lyrebird, of the Go standard library and runtime and of every linked module,
each taken from the module root and from every directory between the root and
a package the build links, read from the pinned sources, each distinct text
once after the list of the files that carry it. The script stops unless every
module in the build information has at least one such file and, for a build of
both ABIs inside the repository, unless the result equals the committed
`docs/licenses/lyrebird-modules.txt`, which NOTICE.md refers to.

## Recorded hashes

| File | SHA-256 | Size |
|---|---|---|
| `out/arm64-v8a/liblyrebird.so` | `d2d3f8c8f2c3b478cc85ddbeebd5fde57d4d931a813c490eedb1fc3c8d1b1149` | 18789960 bytes |
| `out/armeabi-v7a/liblyrebird.so` | `43c0b38b13d7026f0853f4edf3e71bca0be3cd45d33f8239a5a4dd6090f4f3a0` | 17939184 bytes |

The same values are the lyrebird pins in
`zerion-core-android/src/main/resources/org/zerionproject/tor/binaries.sha256`,
which the Gradle gate `verifyTorNativeArtifacts` checks before the files are
merged and the app checks before every Tor start, and in `TorBinaryPinsTest`.
A change of any pin above has to be accompanied by a rebuild in two
environments and an update of all three places.

## Verification

- Two environments (2026-12-23, lyrebird 0.10.2 with Go 1.26.12): the hashes
  above came out byte for byte the same in the Briar reproducer image
  (`zerion/tor-reproducer-android`, as root) and in F-Droid's
  `buildserver-trixie` image as the `vagrant` user after the recipe's `sudo`
  lines, the two images named in `../tor-android/PROVENANCE.md`, each
  running the recipe's line `../tor-android/fdroid-build.sh` from its own
  copy of the packaging directory with its own output directory and an
  empty toolchain directory, module cache and build cache. In both the
  checkout was the pinned commit and its signature verified with the pinned
  key (sqv in the reproducer image, gpgv in the F-Droid image), the Go
  archive matched its SHA-256, `go mod verify` verified all modules, the
  `ipv6ZoneCache` check passed, each executable lists `go1.26.12` and 62
  modules, each matching the commit's `go.sum`, and the build information
  and the licence texts were the same in both; those texts are now
  `docs/licenses/lyrebird-modules.txt`. The Tor build that runs first in
  the same line gave the Tor hashes pinned in `../tor-android/PROVENANCE.md`
  in both environments.
- Two environments (2026-11-18, lyrebird 0.10.0 with Go 1.26.11, shipped in
  3.0.19): `9de80888ad67dfc30b8a0494e24f796a86fa7b3f589fb0bcdaef980ad6356ea1`
  (arm64-v8a, 18322728 bytes) and
  `fbc7865b52623bcfc3efe670c0a56797067bcfe33c788b972e93a5e82d897be0`
  (armeabi-v7a, 17500544 bytes) came out byte for byte the same in the Briar reproducer image and in
  F-Droid's `buildserver-trixie` image as the `vagrant` user, each running
  `fdroid-build.sh` from an empty toolchain directory, module cache and build
  cache; the tag verified with the new pinned key in both (gpgv in the F-Droid
  image, sqv in the reproducer image), the Go archive matched its SHA-256 and
  every linked module matched the tag's `go.sum`.
- Two environments (2026-11-18, earlier the same day, lyrebird 0.9.0 rebuilt
  with Go 1.26.11, superseded by the 0.10.0 build above): `78d489321c56f9bd55a609b47f568f4089d0dafe020fc30d77872db6a0f27179`
  (arm64-v8a) and `4a5ff39e4f0302034111ced36939a019806b6db7e92f28ae59a7eff39b51af31` (armeabi-v7a) came out byte for byte the same in the Briar reproducer image
  and in F-Droid's `buildserver-trixie` image as the `vagrant` user, run as
  the second step of `../tor-android/fdroid-build.sh` in both; the Go
  archive matched the pinned SHA-256 in both, the tag verified with the
  pinned key (sqv), the `go.sum` hash was unchanged and `go version -m`
  reports `go1.26.11`. The `ipv6ZoneCache` struct is unchanged between Go
  1.26.9 and 1.26.11, so the linkname check passed without a change to the
  pinned fields.
Each run started from an empty Go toolchain directory, module cache and build
cache. The runs of 2026-10-18 used the first revision of the script, which had
the same pins, environment and build commands but not the signature check,
the ipv6ZoneCache check or the licence texts, and read the pins from
overridable variables; the run of 2026-10-19 used the current revision.

- Three environments, byte-identical results: both executables and their build
  information were the same in all three.
  - `debian:trixie-slim` with `ca-certificates curl git unzip` added, as root,
    with `WORK=/build/lyrebird`.
  - `registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie` with no
    package added, as the build user `vagrant`, from an F-Droid style checkout
    (`/home/vagrant/build/com.professor.zerion`, run from `zerion-android/` as
    `NDK_CACHE=/build ../packaging/lyrebird-android/fdroid-build.sh`), with
    NDK r29 downloaded and verified inside the image.
  - A Debian trixie image without curl (the script fell back to wget), as
    root, with the scripts copied to another directory,
    `WORK=/var/tmp/elsewhere/work-dir`, and `GOFLAGS=-mod=mod`,
    `CGO_CFLAGS=-g`, `GOARM64=v8.5`, `GOEXPERIMENT=boringcrypto` and
    `GOPROXY=direct` exported by the caller; none of them reached the build.
  The first and the third used one NDK r29 directory that the third had
  downloaded and verified (same stamp); the second downloaded its own.
- The recipe's entry point: in the F-Droid image, as `vagrant`, from
  `zerion-android/`, `../packaging/tor-android/fdroid-build.sh` with the Tor
  build replaced by a stub ran this build after it, with the first revision
  and the shared NDK r29 directory, and installed the same two
  executables into `out/`.
- Current revision (2026-10-19): in the F-Droid image, as `vagrant`, from an
  F-Droid style checkout, with the shared NDK r29 directory, `fdroid-build.sh`
  verified the tag signature with
  gpgv, found the same ipv6ZoneCache fields in Go 1.26.9, x/net 0.59.0 and
  anet 0.0.5, rebuilt both executables with the recorded hashes and wrote the
  licence texts for 61 modules; a second run with that text in place as
  `docs/licenses/lyrebird-modules.txt` found it equal.
- Signature check (`verify-signed-tag.sh`, 2026-10-19), with gpgv in the F-Droid
  image and with sqv in `debian:trixie-slim`, which has no gpgv: the pinned tag
  verifies; a wrong commit, a wrong fingerprint, a tag object with a changed
  tagger date and a different key are each refused; with the clock moved to
  2028 and to 2035 by faketime, after the key's expiry, the tag still verifies
  (gpgv reports `EXPKEYSIG` with `VALIDSIG` for the pinned key).
- Signature check for a tag that is not annotated (2026-12-23), with gpgv in
  the F-Droid image and with sqv in the reproducer image, the same results in
  both. Accepted: the annotated tags 0.10.0 and 0.10.1 at their commits, the
  tag 0.10.2 at the pinned commit from a deeper clone, and the same from a
  fresh shallow clone as the build makes it. Refused: the tag 0.10.2 with
  another commit expected, with another fingerprint expected and with another
  key file; a tag on a copy of the pinned commit without its signature, with
  a changed message, with another tree, with a second signature header, and
  with the signature text moved into the message; an annotated tag without a
  signature on the signed commit; an annotated tag with another commit
  expected, with another key file and with a changed tagger date; a tag that
  names a tree; and a tag that does not exist.
- Build information (`go version -m`, in `out/<abi>/liblyrebird.so.buildinfo`):
  `go1.26.12`, `-buildmode=pie`, `-compiler=gc`, `-trimpath=true`,
  `CGO_ENABLED=1`, `GOOS=android`, `GOARCH=arm64 GOARM64=v8.0` or
  `GOARCH=arm GOARM=7`, and 62 modules, each with the version and hash its
  `go.sum` line gives, none replaced. With `-trimpath` the go command does not
  record `-ldflags` or the `CGO_` flags, because they could name host paths.
- Checksum database (2026-12-23, for the `go.sum` of 0.10.2): every line of
  the pinned `go.sum` (270 lines for 195 module versions, 75 with a module
  hash and 120 with only a go.mod hash) was checked against
  `sum.golang.org`. Each module version was requested outside any module
  with the hash-verified Go 1.26.12 and an empty module cache, where no
  `go.sum` applies, so the go command verified it against the checksum
  database, and the hash it reported, or for a go.mod line the hash of the
  go.mod file it verified, equals the `go.sum` line: 270 of 270 lines
  matched. The same check for an earlier pin covered 269 lines for 194
  module versions, all matching.
- Toolchain proof: the same NDK r29 zip and the official Go 1.22.12 archive
  (`go1.22.12.linux-amd64.tar.gz`, SHA-256
  `4fa4f869b0f7fc6bb1eb2660e74657fbf04cdd290b5aef905585c86051b34d43`), used
  with the paths and flags of the publisher's go-reproducer for lyrebird 0.6.2
  (Go at `/tmp/go`, `GOPATH=/tmp/go-path`, the source at `/tmp/lyrebird` at
  commit `a74149c066d0269326bd49900218744f4d0890fb`, `go build -buildmode=pie
  -ldflags "-w -s -extldflags=-pie -X main.lyrebirdVersion=0.6.2" -asmflags
  -trimpath`), reproduced the executables of the jar the app shipped up to
  3.0.17 byte for byte: `34e258346e12648b7206941cd4af790ad61ca4c663e47426f3631ee98870dc5c`
  (arm64-v8a) and `ec54b954399a75cddbc76862fbd887d91714531e21be03795708483809a2e7ed`
  (armeabi-v7a), the values the pin file held until this change.
- Runtime: on 2026-10-19 the 0.9.0 executable from this build ran next to Tor
  on the Android 15 phone with the built in obfs4 bridges; the app
  bootstrapped and stayed Online through them. Snowflake, meek and webtunnel
  were not yet exercised on a phone. The checks still to run are a direct
  Tor bootstrap without bridges, each bundled default obfs4 line on its own,
  the snowflake lines after consent, the meek line, a pasted webtunnel line and
  a pasted plain line, a mixed set of transports served by one lyrebird
  process, network changes while connected through a bridge, and messaging
  between two phones over obfs4.

## How to rebuild

On any x86_64 Debian host, or in a container of `debian:trixie` or
`registry.gitlab.com/fdroid/fdroidserver:buildserver-trixie`, with
`ca-certificates curl git tar gzip unzip` (wget instead of curl works too) and
gpgv or sqv, one of which every Debian system has because apt depends on it:

    ./build-lyrebird-android.sh

writes `out/<abi>/liblyrebird.so`, `out/SOURCES.txt` and the build
information. `fdroid-build.sh` is the same build with the F-Droid defaults;
`../tor-android/fdroid-build.sh`, the recipe's Tor step, runs it after the Tor
build with the same `NDK_CACHE`, so the NDK r29 that step verified is used
again and the recipe needs no line of its own. The Gradle build copies the two
executables from `out/` into its own directory and verifies them; nothing is
read from the source tree at run time.
