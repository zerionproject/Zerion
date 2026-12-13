# Multi-Profile - Android design + iOS parity handoff

iOS parity for the SimpleX-style multi-profile feature shipped on Android (originally landed for v1.6; current as of v2.0.x) in commits `ebf1c01` (phase 1), `2c043c1` (phase 2), `46475b7` (phases 3 to 5). The isolation described below (no enumeration inside a session, per-profile vault, wallets, stickers and settings, password-collision refusal) is in 3.0.15; 3.0.14 and earlier listed every profile by name in Settings, Profiles and shared the vault, wallet files, stickers and per-contact settings across profiles. iOS has not been changed for 3.0.15.

## Design choices (decided with user, must match on iOS)

1. **Password-only hidden profiles.** No screen, before or after sign-in, shows another profile's name, identifier or a count of profiles. The user types one password; the app tries each stored profile in turn until one decrypts. A hidden profile is reached only by entering its own password.
2. **Restart-on-switch.** Switching profile is a clean logout + relaunch - services stop, DB closes, process exits, fresh launch picks the new profile via password match. One process serves one profile: once a profile's session has started, no other profile can be made active in that process (`ProfileManager.startSession`, `setActiveProfileId`).
3. **Everything a profile keeps is the profile's.** The database, its key, its settings outside the database, its vault, its wallet files, its stickers and its channel blobs all live in the profile's directory and are reached only through its session. Deleting a profile deletes them.
4. **Secure wipe on delete.** Deleted profile data is overwritten with zeros + fsync'd before unlink (same pattern we use for voice/video cache).

## On-disk layout

```
<app private files dir>/
  profiles/
    <profile-id>/
      db/        <- SQLCipher DB for this profile
      key/
        db.key, db.key.bak, db.key.state   <- password-encrypted SecretKey (the DB key)
        display_name                        <- sealed with the device metadata key
        pending_identity_name               <- only until first sign-in to a freshly-created profile
      settings/
        profile.prefs  <- the profile's own settings, AES-GCM under a key derived from the DB key
      vault/           <- the profile's vault
      vault.legacy     <- present when the vault came from the device-wide location of an earlier version
      wallet/xmr/      <- the profile's Monero wallet files
      stickers/        <- the profile's stickers
      channel-blobs/   <- the profile's channel attachments
    <profile-id>/
      ...
    <filler-id>/       <- from 3.0.20: fillers, so that profiles/ holds eight folders (see "Fixed number of folders")
      db/              <- empty
      key/
        db.key, db.key.bak, db.key.state    <- same length and header as a profile's; no password opens them
        display_name, pending_identity_name <- the filler mark, sealed with the device metadata key
  tor/               <- Tor's data directory (public directory cache; the guard state file only while Tor runs), one for the device
  login.lockout      <- global failed-attempt counter (NOT scoped per profile)
  password.check.lockout  <- counter of candidate-password checks (profile creation, import, password change), see below
  last_active_profile     <- the last-used profile, sealed; forgotten when that profile is deleted
<no-backup dir>/
  vault/, xmr/       <- device-wide vault and wallet files of earlier versions, until they move (below)
  vault.claim        <- which profile proved it owns the device-wide vault (transitional)
```

Per-profile keys are independent: each has its own Argon2id salt (baked into the ciphertext blob) and its own SecretKey, so compromise of one profile's password cannot decrypt another.

Device-level state that stays shared, by design: Tor's data directory and its guard state (one guard set per device, so a network observer does not see a second set appear when a second profile signs in; between sessions the guard state is one value kept encrypted under a device keystore key in the device's encrypted preferences (`DeviceTorStateStore`), not in a profile's database, and it is plaintext only while Tor runs or after Tor was killed; Tor's public directory cache stays on disk; each profile's onion keys stay in its own database), the two throttles, and the settings that act before sign-in or protect the device as a whole: theme, language, text sizes, accent and bubble colour, screenshot protection, hardened mode, USB panic, panic responder, duress password, erase after failed sign-ins, the decoy screen, the app icon, the background connection mode and the sign-in reminder. These stay shared because they are read before any profile has signed in (the sign-in and decoy screens, the app icon, the panic responders) or because they protect the device rather than a conversation, and a profile's own copy would have nothing to be sealed under until that profile signs in. None of these names or counts a profile. The call, typing-indicator, quick-reply and default disappearing-message toggles concern a profile's conversations and are per profile (`@ProfilePrefs`) since 3.0.15; the values an earlier version kept for the device go to the profile that owns the device data.

## Login flow (must match on iOS)

```
On signIn(password):
    if lockoutActive: throw INVALID_CIPHERTEXT (no detail)
    profileIds = sortedListOf(profiles/*) without fillers (3.0.20: a folder whose mark authenticates), last-used profile first
    if profileIds.isEmpty: recordFailedAttempt; throw INVALID_CIPHERTEXT
    for id in profileIds:                  <- every profile, even after a match
        setActiveProfileId(id)
        hex = read profiles/<id>/key/db.key (or .bak, when the key state vouches for it)
        if hex == null: continue
        try decryptWithPassword(hex, password); remember the first match
    repeat the derivation until it has run at least 2 times (counting derivations actually performed, not profiles tried)
    if matched:
        setActiveProfileId(matched); materialise the pending identity; setDatabaseKey
        startSession(matched)              <- binds settings, vault, wallets, stickers
        resetLockout(); return
    restoreActiveProfileId(previous)
    if the last-used profile's key files are damaged: throw KEY_FILES_DAMAGED (no attempt recorded)
    recordFailedAttempt()
    throw INVALID_CIPHERTEXT
```

Points worth re-reading:
- **Lockout is global**, kept in `<filesDir>/login.lockout`, NOT inside any profile dir. This prevents an attacker resetting the counter by targeting different profiles in turn.
- **The work does not depend on which profile matched, and not on whether a hidden profile exists.** Every profile is tried, and the derivation runs at least twice on every device. Before 3.0.15 the minimum applied only once a second profile had ever existed (a `.multi` marker), so a device that never had one signed in faster; the marker is removed on upgrade. A device with three or more profiles still takes longer. The padding counts derivations actually performed: a profile whose key files are damaged derives nothing and is padded for, and a profile whose key state vouches for its backup costs two derivations (an interrupted write; the next successful sign-in realigns the files). Whether a failed sign-in reports damaged key files, and whether it counts toward the lockout, depends on the last-used profile alone, as it would on a device with one profile.
- **No success signal indicates *which* profile matched** to anyone observing the screen - the UI just opens the home view of "the" profile.
- **Pending-identity materialisation** lets profile creation happen at the moment the user submits the create-profile dialog (no DB open required at that point), and defers the actual identity write to the first sign-in into the new profile, where the DB *is* open.

## Create profile (no in-process restart needed)

```
Settings, Profiles, Create: name + password (twice), then the signed-in profile's password (AccountPasswordGate)
scheduleProfileCreation(displayName, password):
    refuse while sign-in is locked out
    count one password check; refuse while the checks are locked out (LOCKED_OUT, no derivation)
    if password opens any existing profile's key: refuse (PASSWORD_UNAVAILABLE)
    remove one filler, if there is one (3.0.20; the count never refuses a creation)
    newId = UUID
    create profiles/<newId>/ with db/, key/
    freshKey = generateSecretKey()
    write encryptWithPassword(freshKey, password) into profiles/<newId>/key/ (the active profile is not changed)
    write displayName into profiles/<newId>/key/pending_identity_name and display_name
    queue the top-up on the I/O executor (3.0.20): it adds fillers until profiles/ holds eight folders again, also when the creation failed
    return newId
```

`scheduleProfileCreation` runs while the user is signed in to the previous profile. It does NOT touch the current DB or services, and it never makes the new profile active, so the running session keeps resolving its own database and key.

**Password collisions.** Two profiles never share a password, since a sign-in could then reach only one of them. The check is applied to profile creation, to a password change (against every profile but the signed-in one, after the current password has been verified) and to a backup import or transfer received in a session (`importProfile`). It opens every profile's key files with the password, whatever the outcome, through the same derivation, padded to the same minimum, without repairing or changing any file and without making another profile active, so it tells the user exactly what signing in with that password would tell them (that the password opens a profile), at the same cost. The refusal says "This password cannot be used" (an import says "Import failed"), without naming or counting anything.

It is nevertheless a guess at every profile's password by whoever holds the unlocked phone, so two things limit it. Every entry point asks for the signed-in profile's password first (`AccountPasswordGate`: Create profile, the Change password screen, and the export, import, transfer-send and transfer-receive cards of Settings, Backup whenever a session exists; a transfer received during first-run setup has no session and no profile to guess). And every check counts in a throttle of its own, `password.check.lockout` (`AndroidAccountManager.PASSWORD_CHECK`): three checks per day are free, the fourth and every later one are refused for five minutes, doubling, without any derivation, whatever the outcome of the earlier ones. This throttle is separate from the sign-in throttle, which must keep counting only sign-in failures (the erase-after-failures policy acts on it), and it is not reset by a correct account password or a successful sign-in, since entering the decoy's password is exactly what the holder of the phone can do. It is reset only by a day of quiet or by an erase. A check is also refused while sign-in itself is locked out.

## Switch profile

Just a normal sign-out: `signOut(removeFromRecentApps=true, deleteAccount=false)`. On Android that runs the core `LifecycleManager.stopServices()` → DB close → activity tear-down via the existing exit path. Signing out also removes every notification the profile posted, and a new main process removes any notification a process left behind when it ended without signing out. The user reopens the app and types the target profile's password. There's no special "switch profile" mode - the password-only login already handles it.

iOS parity: present the same logout-and-relaunch path, no "live switch."

## Delete profile

```
Settings, Profiles, Delete, then the signed-in profile's password:
    erase the profile's own vault and its keystore key (a device-wide vault no profile has claimed yet is left alone; a claim this profile made on it is withdrawn)
deleteActiveProfile(expectedId):
    if the active profile is not expectedId: refuse
    if no other profile holds a key (fillers are not counted): write a placeholder profile first
        (a random key sealed under a random password nobody knows)
    else: run the same encryption and discard it, so the deletion takes the same time
    secureWipeRecursive(profiles/<id>/key/)    <- the key files: no password opens the profile from here on
    forget last_active_profile if it names <id>
    caller signs out + relaunches after this returns
next process start (ProfileManager constructor, before any path is resolved):
    secureWipeRecursive every profiles/<dir>/ that holds neither key/db.key nor key/db.key.bak
        (when no profile holds a key, a folder with files in it is kept; from 3.0.20 fillers do not count as a profile here, and a keyless folder with a filler mark is removed)
after that, on the I/O executor (3.0.20):
    remove fillers that are not whole; add fillers until profiles/ holds eight folders
    (only while a folder that is not a filler holds a key file and every mark can be read)
```

The placeholder means the device looks the same after any deletion: an account still exists, so the app opens on the sign-in screen, and one profile directory is there (from 3.0.20 eight folders, once the next start has removed the deleted folder and added a filler). Without it, a coercer who has the decoy deleted could tell from the next screen (sign-in or first-run setup) whether another profile remains. On a device where only the placeholder is left, "Forgot your password?" on the sign-in screen resets the app.

The rest of the profile's directory is wiped by the next process rather than by the session that asked for the deletion: that session is still running, and a write that arrives late in it (a settings `apply()`, a channel blob download) would recreate the directory after the wipe and leave a directory with the deleted profile's ciphertext that every later start kept. Any profile directory without a key file is wiped at start, which also covers a profile whose creation died before its key was written and the empty directories earlier versions created. Until the next start the deleted profile's directory still exists without a key; the relaunch alarm the deletion schedules normally starts that process within a second.

`secureWipeRecursive` on each file: open RandomAccessFile(rw), write zeros up to the file's current length, `fd.sync()`, close + delete. Cap at 200 MB per file (skip the zero-fill for anything larger; the regular delete still runs).

## Moving device-wide data of earlier versions into profiles

Versions up to 3.0.14 kept the vault (`no_backup/vault`), the Monero wallet files (`no_backup/xmr`), stickers (`files/stickers`), per-contact chat settings, pinned contacts, channel drafts and mutes and the vault settings once per device, and resolved the channel blob directory and the Tor directory once at app start, which is always the default profile. On the first sign-in after the update (`ProfileStorage`, `ProfileManager`):

- **Settings, stickers, the old plain chat-settings file:** move into the `default` profile, the account the device had before profiles existed; where that profile no longer exists, into the first profile that signs in. Each entry is copied into the profile's settings unless the profile already holds that key, the settings are made durable, and only then are the device-wide copies removed, so a move cut short loses nothing and completes on the next sign-in. Settings that are device-level by design (above) stay where they are. **When more than one profile holds a key at that moment**, the entries keyed by a contact id (`mute_N`, `vibration_N`, `timer_N`), the pinned contacts and the channel drafts are removed without being copied: both databases number their contacts from 1, so an entry kept for another profile's contact N would apply to this profile's contact N, and a draft would show in this profile's composer for a channel both follow. The vault settings (autolock, clipboard, hide content, sort) and the messaging toggles name no contact and are copied. The sticker set then stays in `files/stickers` and moves with the shared vault when a profile claims it (below); on such a device without a shared vault nothing can claim it, so it is deleted at the owner's first sign-in rather than shown to a profile it may not belong to. Devices that upgrade with a single profile are not affected: everything moves into that profile.
- **Vault and Monero wallet files:** on a device with one profile, they move into it at once (`vault.legacy` marks a vault that keeps the original keystore alias). With several profiles nobody can tell whose vault it was, so it stays where it was and every profile sees it, as before the update, until one profile unlocks it with the vault password **and confirms the move**: after the unlock the vault asks, once per session, whether to move the vault into this profile, warning that it will no longer be visible from any other profile (whoever uses another profile would find the vault empty, which shows that another profile exists). "Keep shared" leaves everything as it is and asks again at a later unlock; "Move here" records the profile in `no_backup/vault.claim`, and the vault, its wallet files and the device-wide sticker set move into it at its next sign-in. From then on the other profiles each get a vault of their own. A claim by a profile that no longer holds a key is ignored and removed; deleting the claiming profile withdraws its claim.
- **Channel blobs:** a profile that opens a channel finds that channel's blobs in its own directory, or moves them there from the default profile's directory (the blob directory names are derived from the profile's own secret, so only the profile that holds the channel finds them).
- **Tor state** moves from `profiles/default/tor` to the device's `tor` directory; empty profile directories that earlier versions created for profiles that did not exist, and the `.multi` marker, are removed.

Every profile's vault has its own Android Keystore key (`zerion_vault_master_key_<tag>`, the tag derived from the profile id; the moved device-wide vault keeps `zerion_vault_master_key`), so erasing one vault never destroys another's key. An erase of the whole account removes every vault key.

## Backward compatibility (single-profile installs)

Legacy installs had `<filesDir>/db/`, `<filesDir>/key/`, `<filesDir>/tor/`. On first launch with the new code, the migration:

1. If `<filesDir>/profiles/` already exists → already migrated, skip.
2. Else, if any of the legacy dirs has contents → atomically `renameTo` each into `<filesDir>/profiles/default/{db,key,tor}/`. If `renameTo` fails (cross-volume on weird Android setups), fall back to recursive copy + delete.
3. Else → fresh install; just create empty `<filesDir>/profiles/`.

iOS should do the equivalent on its own data root and pick a stable "default" profile id (we used the literal string `"default"`).

## Files involved (Android, for reference)

- `zerion-core-android/.../account/ProfileManager.java` - paths (never creating a directory for a profile that does not exist), listing, sessions, legacy migration, secure wipe
- `zerion-core-android/.../account/AndroidAccountManager.java` - multi-profile signIn, scheduleProfileCreation and importProfile with the collision check, changePassword, deleteActiveProfile with the placeholder, pending-identity materialisation, global lockout
- `zerion-core/.../account/AccountManagerImpl.java` - base class; reads key-file paths fresh from `databaseConfig` each call
- `zerion-android/.../profile/ProfileStorage.java` - per-profile settings, vault location, wallet context, stickers, moving device-wide data
- `zerion-android/.../AndroidDatabaseConfig.java` - delegates to ProfileManager on each `getDatabase*Directory()`
- `zerion-android/.../AppModule.java` - provides ProfileManager, the path-aware DatabaseConfig, the device @TorDirectory, the per-profile `@ProfilePrefs`, VaultManager and the wallet context
- `zerion-android/.../settings/ProfilesFragment.java` + `SettingsActivity.requestProfileSignOut()` - Settings UI for create / switch / delete, showing the signed-in profile only

## Fixed number of folders (3.0.20)

Up to 3.0.19 the number of folders under `profiles/` was the number of profiles (plus at most one placeholder). From 3.0.20 the app fills that folder up, so a copy of the phone's storage does not show the number in the folder list.

**Count.** Once an account exists, `profiles/` holds eight folders. When fewer exist, fillers are added up to eight; when more than eight exist, up to the next multiple of four. Creating or importing a profile is never refused because of the count: it first removes one filler, trying the others when one cannot be removed, and then creates the new folder as before. If no filler can be removed, the profile is still created and the total goes up to the next multiple of four. Before any account exists there are no folders, and after an erase there are none. Fillers are added only while a folder that is not a filler holds a key file. Deleting a profile leaves eight folders: the deleted one stays, without its key files, until the next start, which removes it and adds a filler. When the deleted profile was the last one, the placeholder is a ninth folder until that start.

**What a filler is.** A folder named by a random UUID, never `default`, with the files a profile has between its creation and its first sign-in: an empty `db/`, and in `key/` the files `db.key`, `db.key.bak`, `db.key.state`, `display_name` and `pending_identity_name`. The key files have the length of a profile's key files and the header fields a key file written on this device carries (format, strengthener generation, Argon2id cost; the cost is copied from the newest profile key file, or is the default when there is none), a random salt of their own and random bytes where the sealed key would be. No key derivation runs to build one. `db.key` equals `db.key.bak` and `db.key.state` matches, so a filler that is ever tried is refused as a wrong password and never reported as damaged key files. Each filler is built under a new key strengthener key of its own, so the number of strengthener keys in the keystore stays close to the number of key files. It is not always equal: the cleanup of unused strengthener keys runs after a successful sign-in, after a password change and right after a creation or import that removed a filler, so the key of a filler that was removed at a start, or of a filler whose construction stopped half way, stays until then; that cleanup always keeps the newest key; and key files that still name the first, shared key share that one.

**The mark.** A filler is told from a profile by the value in `display_name`, which is also in `pending_identity_name`: three control characters followed by zero to fifteen lowercase letters, sealed like every display name with the device metadata key (`ProfileMetadataCrypto`, a device keystore key). A profile name cannot carry it: when the name given for a first account, a new profile or an imported backup starts with those three characters, its leading control characters are dropped before it is stored (a name with nothing left is refused), and the two places that write name files refuse a value that starts with them.

A folder counts as a filler only when all of this holds: it contains nothing but an empty `db/` folder and a `key/` folder with no other files than the five named above and temporary files of those five names (the name with `.tmp` added, left by a write that did not finish); both name files open under the keystore key and hold the same value; and that value has exactly the shape above. A folder that was written half way counts as a filler with a subset of those files: both name files with any of the key files, or one name file and no key file. A folder with anything more, with a value of another shape, with two different values, with a missing or damaged value, or with a value sealed under a key that no longer exists, is a profile: it is never removed and never left out of sign-in. The files in the folder are checked first and without the keystore, so a profile that holds a database is never read with the keystore key for this. Before every removal the whole check runs again and no earlier answer is used. So a mistake in the handling of marks cannot cost more than a folder that was never opened.

When the keystore key cannot be used at that moment, the app cannot tell. Such a folder is then treated as a profile (it is tried at sign-in and never removed), and while any folder is in that state no filler is added or removed.

**Writes.** A filler is written in this order: the folder, the mark (`pending_identity_name`, then `display_name`), a new strengthener key, then `db.key.bak`, `db.key.state` and `db.key`. Before the strengthener key is made, the generation named in every key file on disk is read, of profiles and fillers alike; when a key file cannot be read, or the strengthener's current generation is below the highest one named, no filler is built. The new generation is used only when its number is above every number named in a key file, and starting a generation never deletes or replaces an entry that the keystore reports under the chosen number: the keystore is asked by alias and by key lookup, and a question that fails counts as an entry. A keystore that reports nothing cannot be told from an empty one, so the check against the key files is the one that holds in that case. The same reading of the key files runs before a key is sealed for a first account, a new profile, an imported profile or a new password: when a key file cannot be read, or the strengthener's current generation is below the highest one named, no new generation is started and the key is sealed under the current one (a keystore key that no key file names may then still be made under that number), and when the current generation is named in a key file but its keystore key cannot be loaded at that moment, nothing is sealed and the operation reports a key strengthener error, so a keystore key that a key file names is never made again. When the current generation is below the highest one named, the keystore listing is read once more before that decision, and the current generation only ever moves up until an erase, so a listing that came back short once does not keep new generations and new fillers off for the rest of the process. Each file is first written under its name with `.tmp` added and then renamed, so a stop or a failed write can leave such a temporary file. A filler is removed in a fixed order: `db.key`, `db.key.bak` and `db.key.state`, each followed by its temporary file, then the temporary files of the two name files, then `pending_identity_name`, then `display_name`, then the empty folders; nothing else is deleted. The mark is written first and deleted last, and the temporary files of the five names are allowed in a filler. So a stop at any point of a removal, or of a creation once `pending_identity_name` is in place, leaves a folder that still counts as a filler, or an empty folder, as long as the mark opens: a filler with a missing file or with a temporary file is not whole, the next start removes it and builds a new one, and the start-up cleanup removes an empty folder. A creation that stops before `pending_identity_name` is in place leaves a folder without a key file that is empty or holds one temporary file; it counts as a profile without a key file, and the start-up cleanup removes it next to a profile that holds a key. Each file is overwritten with zeroes before it is deleted. A stop between the two on a name file, when the key files are already gone, leaves a folder without a key file whose mark no longer opens; it also counts as a profile without a key file and is removed by the start-up cleanup in the same way. When a write fails without a stop, the folder is removed at once, temporary files included. If the mark no longer opens by then (the keystore key was lost), such a folder counts as a profile: with a key file it stays and is tried at sign-in, where no password opens it; without one it is removed by the start-up cleanup next to a profile that holds a key. The strengthener key of a removed filler is dropped by the cleanup of unused strengthener keys, which runs right after a creation or import that removed a filler, after a successful sign-in and after a password change. That cleanup reads the generation from every key file, so the fillers' keys are kept while the fillers exist.

**Where fillers are left out.** The sign-in loop, the password collision check, and every check that means "another profile exists": the sole owner of device-wide data and of the device-wide vault, the holder of the vault claim, and the decision on deletion whether a placeholder is needed. Sign-in padding is unchanged and counts the derivations that ran, so sign-in runs the same number of key derivations with and without fillers. Telling the fillers apart costs up to two keystore reads per filler, once per process for as long as the name files do not change; that time was not measured on a phone. `accountExists` answers whether a folder that is not a filler holds a key file. It answers from the folder contents alone, without the keystore, when a folder with a key file cannot be a filler (it holds a database, or anything else a filler does not hold, or no name file); only when every folder with a key file has the contents of a filler are the marks read. So the start decision is the one of 3.0.19: with a profile that holds a key file the app opens on sign-in; with fillers only, or with fillers next to a profile whose key files are lost, it deletes nothing, adds no filler and asks the user what to do with the data. The check that keeps the keystore keys in place before a first account is created still looks at every folder, fillers included. When it cannot be told whether another folder with a key file is a filler, the move of device-wide data into the signed-in profile and the settlement of the device stickers do nothing and are tried again later, and the profile is not taken for the sole owner of the device-wide vault in that session.

**When it runs.** In the main process only, and always on the I/O executor: after the start-up cleanup, after the first account is created, and after every creation or import of a profile. The creation or import itself only removes one filler and creates the profile. The account lock is taken once per filler and an erase request is checked before each one, so an erase, a sign-in or a check whether an account exists does not wait for more than one filler. When the keystore cannot be used or no strengthener key can be made, nothing is added and the next run tries again.

**Phone locked at start.** What a locked phone changes depends on the key that sealed the marks. A mark written while the phone is unlocked is sealed under the newer metadata key, which from Android 9 can only be used while the phone is unlocked. A mark written while the phone is locked is sealed under the older metadata key, which is not bound to the lock, and is read under that key later without being written again. When the process starts while the phone is locked, marks under the newer key do not open, so the fillers that carry them count as profiles for that pass: no filler is added, no folder that holds a key file is removed, and the app treats the device as one with an account; the next pass with the phone unlocked (the next start, creation or import) does the work. Marks under the older key open while the phone is locked as well. So when no filler exists yet (a first start after the update while the phone is locked), that pass builds the fillers and seals their marks under the older key, and when every filler carries such a mark, a locked start adds and removes fillers as an unlocked one does. Those marks are not protected by the lock.

**When the keystore key is lost.** The marks no longer open, so every filler counts as a profile from then on: it is tried at sign-in, where it fails as a wrong password, and sign-in becomes slower by one derivation per folder. Sign-in still works and nothing is removed or erased.

**Existing data.** No existing folder is renamed, moved or rewritten, and no file is added inside an existing profile folder. The check that tells a filler from a profile only reads: a name that is sealed under the older metadata key is not sealed again by it, so no file content and no modification time changes (a read can update a file's access time, as any read does). The key file format, the Argon2id parameters, the salts, the vault, the wallets and the settings file are unchanged. A placeholder left by a deletion on an earlier version counts as a profile.

**What this does not hide.** It hides the count in the folder list only.
- A folder with data in it (messages, vault items, wallet files, stickers, channel files) stands out by size and content. A profile that was ever signed in to has a database and no `pending_identity_name`, so it can be told from a filler; only profiles that were created and never opened look like fillers.
- File creation times show which folders were made together, and in which order their files were written (a filler's name files are older than its key files; a profile's are newer).
- Two copies taken at different times show which folders changed.
- Code running as the app can use the keystore key and open the marks.
- Vault key aliases exist only for profiles with a vault.
- A phone that ever held more than eight profiles shows a larger total.
- Someone who can write to the app's storage can copy the two sealed name files of a filler into another folder. That folder then counts as a filler only if it also holds nothing but the files of a profile that was never opened, so the most this can cost is a profile that was never opened; such a person can already delete folders.

## Threat-model notes (call these out in iOS code review)

- Inside a session nothing lists, counts or names another profile; the Profiles screen shows the signed-in profile and says how to reach another one without saying whether there is one.
- Wrong-password feedback time scales with profile count (N × Argon2id per failed attempt, at least 2). One or two profiles take the same time; three or more take longer. Fillers (3.0.20) are not tried and add no key derivation.
- Each profile's onion key is independent → contacts in profile A cannot correlate it with profile B's onion. Tor's guard state is one device-wide set shared by the device's profiles, kept encrypted under a device keystore key between sessions.
- Residual, root or forensic access only: the per-profile vault keystore aliases, the encrypted `last_active_profile` hint, the two throttle files and a transitional `vault.claim` are visible to code running as the app or to an image of its data, and up to 3.0.19 so is the number of directories under `profiles/` (one per profile, plus at most one placeholder). They name no profile and hold no content, but they do show that more than one profile exists. From 3.0.20 the directory list holds a fixed number of folders (see "Fixed number of folders"), which hides the count in that list only; the data inside the folders, the file times, the vault aliases and a comparison of two copies still show it. A design that hides the count from such an attacker needs a single opaque container of fixed size and is not implemented.
- Residual, legacy devices: on a device that upgraded with several profiles, the shared vault stays visible to every profile until one of them claims it, and the move it then makes is visible to the others (the warning says so before the move); the shared sticker set is dropped or moves with the vault; contact-keyed settings, pins and drafts of the old installation are lost. A profile whose stored key still uses older KDF parameters or no strengthener costs a different amount per derivation than the padding derivation until its next successful sign-in upgrades it. The padding cannot shorten a sign-in: a profile whose key state vouches for its backup (an interrupted write) costs two derivations until a sign-in realigns its files.
- Residual, in-session password checks: the holder of an unlocked phone who also knows that profile's password gets three candidate-password checks per day through profile creation, import, transfer or password change, each telling whether the candidate opens some profile; the fourth and later ones are refused for five minutes, doubling. Without that password none, since every entry point asks for it first.
- Deleting the active profile while logged in is supported: the key files are shredded at once and the standard signOut path closes services; the rest of the directory is wiped by the next process start, so the database stays intact (and unopenable) until then. If the relaunch does not happen the directory, without any key, waits for the next start.
