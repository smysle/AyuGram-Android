# AyuGram-Android Architecture & Engineering Guide

## 1. Branching & Upstream Sync Policy

This repository maintains a strict two-branch model so official Telegram-Android updates remain clean and auditable:

- **`upstream-master`**: Unmodified mirror of `TelegramMessenger/Telegram-Android` (bootstrapped at `7606ec2c4` / Telegram `13.4.4`, version code `7407`). Never commit AyuGram changes to `upstream-master`.
- **`main`**: Primary AyuGram-Android development branch created from `upstream-master`.

### Syncing a New Upstream Release

```bash
git fetch upstream
git checkout upstream-master
git merge --ff-only upstream/master
git push origin upstream-master

git checkout main
git merge upstream-master
# Resolve only the minimal touchpoints in :TMessagesProj, then verify:
./gradlew :AyuCore:test
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a
```

Never modify any of the 28 upstream git submodules directly; submodule bumps come exclusively through `upstream-master` merges.

---

## 2. Module Boundaries

```text
+---------------------------------------------------------------+
|  :TMessagesProj_AppAyu  (com.android.application)             |
|  Package: one.ayugram.android (.beta in debug)                |
|  - AyuApplicationLoader, FossPushProvider                     |
|  - Conditional google-services plugin                         |
|  - API credential & release signing wiring                    |
|  - Branded strings (AyuGram) & isolated auth/sync XML         |
+-------------------------------+-------------------------------+
                                | implementation
                                v
+---------------------------------------------------------------+
|  :TMessagesProj  (com.android.library)                        |
|  Upstream Telegram-Android engine + minimal Ayu hooks:        |
|  - api project(':AyuCore')                                    |
|  - No unconditional google-services plugin                    |
|  - Parameterized @string/ayu_account_type                     |
|  - one.ayugram.{AyuConfig, AyuSecrets, AyuInfra}              |
|  - Separate values/ayu_strings.xml                            |
+-------------------------------+-------------------------------+
                                | api
                                v
+---------------------------------------------------------------+
|  :AyuCore  (org.jetbrains.kotlin.jvm, Java/Kotlin 17)         |
|  Package: one.ayugram.core                                    |
|  ZERO dependency on Android SDK or :TMessagesProj             |
|  - AyuGhostConfig & isGhostModeActive                         |
|  - AyuSettingsModel & AyuBackupCodec (v1, secret stripping)   |
|  - AyuUrlHygiene (tracking strip + preview rewrite rules)     |
|  - AyuFilterBackupCodec (v2 JSON)                             |
|  - JUnit tests against docs/core-spec/golden-vectors.v1.json  |
+---------------------------------------------------------------+
```

### Design Invariants

1. **Zero Upstream App Module Edits**: `TMessagesProj_App`, `TMessagesProj_AppStandalone`, `TMessagesProj_AppHuawei`, `TMessagesProj_AppHockeyApp`, and `TMessagesProj_AppTests` are never modified.
2. **Pure-JVM Core**: `:AyuCore` compiles and tests without an Android device, emulator, or NDK (~10 seconds locally, ~1 minute in CI). All cross-platform behavior changes must update `docs/core-spec/` and pass every golden vector.
3. **Minimal `:TMessagesProj` Footprint**: Every change inside `:TMessagesProj` is isolated to either dedicated `one.ayugram.*` files, `res/values/ayu_strings.xml`, or tiny surgical hooks so upstream merges stay low-conflict.

---

## 3. Co-Installability with Official Telegram

Android blocks side-by-side installation or breaks AccountManager sync when two packages collide on application ID, signature permissions, ContentProvider authorities, or authenticator `accountType`. `:TMessagesProj_AppAyu` isolates all four:

| Surface | Official Telegram | AyuGram Release | AyuGram Debug |
| --- | --- | --- | --- |
| `applicationId` | `org.telegram.messenger` | `one.ayugram.android` | `one.ayugram.android.beta` |
| `ayu_account_type` (`auth.xml`, `sync_contacts.xml`, `auth_menu.xml`, `ContactsController`) | `org.telegram.messenger` | `one.ayugram.android` | `one.ayugram.android.beta` |
| ContentProviders (`FileProvider`, `NotificationImageProvider`, `CallNotificationSoundProvider`) | `${applicationId}.*` | `one.ayugram.android.*` | `one.ayugram.android.beta.*` |
| Custom Signature Permission | `${applicationId}.permission.MAPS_RECEIVE` | `one.ayugram.android.permission.MAPS_RECEIVE` | `one.ayugram.android.beta.permission.MAPS_RECEIVE` |

`ayu_account_type` is intentionally placed in `TMessagesProj/src/main/res/values/ayu_strings.xml` (and overridden via `resValue` in `:TMessagesProj_AppAyu`), outside `strings.xml`, so `TelegramStringsTask` never adds it to `tools:discard` and Android's `AccountManager` can always resolve it from `resources.arsc`.

---

## 4. Push Notifications & Fork Safety Flags

- **No `google-services.json` required**: `TMessagesProj_AppAyu/build.gradle` applies `com.google.gms.google-services` only when `TMessagesProj_AppAyu/google-services.json` exists locally (git-ignored).
- **FOSS fallback**: When absent (or when Google Play Services is unavailable on device), `AyuApplicationLoader.onCreatePushProvider()` returns `FossPushProvider.INSTANCE` (`hasServices() == false`), causing `ApplicationLoader` to skip FCM and keep Telegram's built-in `NotificationsService` active.
- **Fork safety flags**: `AyuApplicationLoader` configures `BuildVars` before `super.onCreate()` without modifying `BuildVars.java`:
  - `BuildVars.IS_BILLING_UNAVAILABLE = true`
  - `BuildVars.SUPPORTS_PASSKEYS = false`
  - `BuildVars.SUPPORTS_FPNV = false`
  - `BuildVars.CHECK_UPDATES = false`
  - `BuildVars.APP_ID` / `BuildVars.APP_HASH` injected from `TG_API_ID` / `TG_API_HASH` (Release builds fail fast in `verifyAyuReleaseCredentials` if unset; Debug builds retain upstream's public fallback when unset).

---

## 5. Local & CI Build Commands

Always use **JDK 17** (`JAVA_HOME` set to JDK 17):

```bash
# Pure-JVM core unit tests + golden vectors
./gradlew :AyuCore:test

# Fast single-ABI debug APK (default arm64-v8a)
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a

# Signed multi-ABI + universal release APKs
./gradlew :TMessagesProj_AppAyu:assembleAfatRelease \
  -PayuAbis=arm64-v8a,armeabi-v7a \
  -PayuSplitAbis=true \
  -PayuRequireSigning=true
```

### Supported Build Properties & Environment Variables

| Name | Required | Description |
| --- | --- | --- |
| `TG_API_ID` | Release only | Telegram API ID (`int`) |
| `TG_API_HASH` | Release only | Telegram API Hash (`String`) |
| `ayuAbis` | Optional (default `arm64-v8a`) | Comma-separated ABI list compiled by CMake and packaged |
| `ayuSplitAbis` | Optional (default `false`) | Set `true` to generate per-ABI split APKs plus a universal APK |
| `ayuRequireSigning` | Optional (default `false`) | Set `true` to fail fast if Release signing credentials are missing |
| `AYU_KEYSTORE_PATH` | Signed Release | Path to release `.keystore` / `.jks` |
| `AYU_KEYSTORE_PASSWORD` | Signed Release | Keystore password |
| `AYU_KEY_ALIAS` | Signed Release | Key alias |
| `AYU_KEY_PASSWORD` | Signed Release | Key password |
