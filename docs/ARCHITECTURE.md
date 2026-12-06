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
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true -PayuFossVariant=release
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a
```

Never modify any of the 28 upstream git submodules directly; submodule bumps come exclusively through `upstream-master` merges.

### Automated Upstream Sync Check

`.github/workflows/upstream-sync-check.yml` runs weekly (`cron: "0 4 * * 1"`) and supports manual `workflow_dispatch` (with a `create_issue` boolean toggle for dry-runs):

- Compares local `APP_VERSION_NAME` / `APP_VERSION_CODE` in `gradle.properties` against `TelegramMessenger/Telegram-Android@master` and inspects the latest upstream commit via the GitHub API.
- Publishes a version-comparison table to `$GITHUB_STEP_SUMMARY`.
- When upstream advances (`APP_VERSION_CODE` increases or `APP_VERSION_NAME` changes), lazily creates the `upstream-sync` label, computes the current modified `:TMessagesProj` touchpoint list (`git diff --name-only --diff-filter=M origin/upstream-master...HEAD -- TMessagesProj/`), and opens or updates a single deduplicated tracking issue with the merge checklist.

---

## 2. Module Boundaries & Feature Architecture

```text
+-----------------------------------------------------------------------+
|  :TMessagesProj_AppAyu  (com.android.application)                     |
|  Standard: one.ayugram.android (.beta in debug)                       |
|  Strict FOSS (-PayuFoss=true): one.ayugram.android.foss (.beta)       |
|  - AyuApplicationLoader, FossPushProvider                             |
|  - Conditional google-services plugin (blocked when ayuFoss=true)     |
|  - src/foss/AndroidManifest.xml overlay + verifyAyuFossManifest gate  |
|  - API credential & release signing wiring, branded strings & auth    |
+-----------------------------------+-----------------------------------+
                                    | implementation
                                    v
+-----------------------------------------------------------------------+
|  :TMessagesProj  (com.android.library)                                |
|  Upstream Telegram-Android 13.4.4 engine + isolated one.ayugram.*:    |
|  - api project(':AyuCore')                                            |
|  - one.ayugram.{AyuConfig, AyuSecrets, AyuInfra}                      |
|  - one.ayugram.data     : isolated ayu_data.db v2 (zero cache4 edits) |
|  - one.ayugram.ghost    : Ghost Mode controller & network/story hooks |
|  - one.ayugram.filters  : Strategy B regex filters & ShadowBan        |
|  - one.ayugram.translator: multi-provider translator bridge           |
|  - one.ayugram.polish   : Streamer Mode & App Icon bridge             |
|  - one.ayugram.ui       : native 13.4.4 Liquid Glass settings/sheets  |
|  - Trilingual ayu_strings.xml (values / values-zh / values-ru)        |
|  - values/ayu_config.xml (@string/ayu_account_type)                   |
+-----------------------------------+-----------------------------------+
                                    | api
                                    v
+-----------------------------------------------------------------------+
|  :AyuCore  (org.jetbrains.kotlin.jvm, Java/Kotlin 17)                 |
|  Package: one.ayugram.core (ZERO Android SDK or :TMessagesProj deps)  |
|  - Ghost & History: AyuGhostConfig, AyuGhostPolicy, AyuHistoryPolicy  |
|  - Filters, Translation, URLs & Backups: AyuFilterEngine,             |
|    AyuTranslator, AyuUrlHygiene, AyuBackupCodec, AyuFilterBackupCodec |
|  - Chat QoL & Polish: AyuPolishPolicy (Peer IDs, Zalgo, dangerous     |
|    auto-downloads, phone masking, launcher icon normalization)        |
|  - AyuSettingsModel + JUnit tests & docs/core-spec/ golden vectors    |
+-----------------------------------------------------------------------+
```

### Feature Overview

- **Ghost Mode, Anti-Recall & Edit History**:
  - Granular Ghost Mode toggles (`sendReadMessages`, `sendReadStories`, `sendOnlinePackets`, `sendUploadProgress`, `sendOfflinePacketAfterOnline`, `markReadAfterSend`, `useScheduledMessages`, per-dialog/global policy) via `AyuGhostController` and surgical network/send/story hooks.
  - Local Anti-Recall (retaining deleted messages in chats & dedicated `AyuDeletedMessagesActivity` viewer) and Edit History (`AyuEditHistorySheet`) persisted in an isolated SQLite database (`ayu_data.db`) with zero schema modifications to Telegram's `cache4.db`.
- **Regex Filters, Multi-Provider Translator, URL Hygiene & SAF Backups**:
  - Strategy B regex message filtering (`AyuFilterEngine` + `AyuFilterController`, persisted in `ayu_data.db` v2) with ShadowBan, collapsed `AyuFilteredMessageCell`, notification suppression, and per-dialog/global rules.
  - Multi-provider translation (`AyuTranslator` + `AyuTranslateBridge`): OpenAI-compatible LLM, DeepL, Google, and Yandex backends with optional keep-original rendering and Android Keystore-backed `AyuSecrets`.
  - URL Hygiene (`AyuUrlHygiene`): tracking parameter stripping and preview link rewrites across browser and message links.
  - Storage Access Framework (SAF) import/export (`AyuBackupSettingsActivity`) for settings JSON v1 (recursively stripping secrets) and filter backups JSON v2.
- **Streamer Mode, App Icons, Chat QoL, Trilingual UI & Strict FOSS**:
  - **Streamer Mode** (`AyuStreamerController`): quick toggle in `DialogsActivity`, `FLAG_SECURE` screenshot/screen-recording block, phone number masking across Settings/Profile/UserInfo, and notification preview redaction.
  - **App Icon Switcher** (`AyuAppIconBridge`): bi-directional sync between `AyuConfig.appIcon` and Telegram's 6 launcher aliases (`default`, `vintage`, `aqua`, `premium`, `turbo`, `nox`) with non-flickering cold-start reconciliation.
  - **Chat & Feed QoL** (`AyuPolishPolicy` + `AyuAppearanceSettingsActivity`): disable sponsored ads, disable stories, Peer/Topic ID display (Telegram API & Bot API formats with tap-to-copy), seconds in timestamps, forwarded original dates, disable greeting sticker, UTF-16 length-preserving Zalgo/bidi filter, folder/tab counter & launcher badge hiding, and dangerous auto-download blocking (20 executable/script/package extensions + spoofed MIME & trailing bidi/dot defense).
  - **Trilingual Localization**: 100% key-parity English (`values/ayu_strings.xml`), Simplified Chinese (`values-zh/ayu_strings.xml`), and Russian (`values-ru/ayu_strings.xml`) merged into Telegram's binary localization pipeline via `TelegramStringsTask`.
  - **Strict FOSS Variant & Upstream Automation**: `-PayuFoss=true` manifest stripping, runtime GMS hardening, `verifyAyuFossManifest` verification gate, and weekly `upstream-sync-check.yml`.

### Design Invariants

1. **Zero Upstream App Module Edits**: `TMessagesProj_App`, `TMessagesProj_AppStandalone`, `TMessagesProj_AppHuawei`, `TMessagesProj_AppHockeyApp`, and `TMessagesProj_AppTests` are never modified.
2. **Pure-JVM Core**: `:AyuCore` compiles and tests without an Android device, emulator, or NDK (~10 seconds locally, ~1 minute in CI). All cross-platform behavior changes must update `docs/core-spec/` and pass every golden vector.
3. **Minimal `:TMessagesProj` Footprint**: Every change inside `:TMessagesProj` is isolated to dedicated `one.ayugram.*` packages, `ayu_strings.xml` / `ayu_config.xml`, or tiny `// AyuGram`-marked surgical hooks so upstream merges stay low-conflict.

---

## 3. Co-Installability with Official Telegram

Android blocks side-by-side installation or breaks AccountManager sync when packages collide on application ID, signature permissions, ContentProvider authorities, or authenticator `accountType`. `:TMessagesProj_AppAyu` isolates all four across both Standard and Strict FOSS variants:

| Surface | Official Telegram | AyuGram Release | AyuGram Debug | AyuGram FOSS Release | AyuGram FOSS Debug |
| --- | --- | --- | --- | --- | --- |
| `applicationId` | `org.telegram.messenger` | `one.ayugram.android` | `one.ayugram.android.beta` | `one.ayugram.android.foss` | `one.ayugram.android.foss.beta` |
| `ayu_account_type` (`auth.xml`, `sync_contacts.xml`, `auth_menu.xml`, `ContactsController`) | `org.telegram.messenger` | `one.ayugram.android` | `one.ayugram.android.beta` | `one.ayugram.android.foss` | `one.ayugram.android.foss.beta` |
| ContentProviders (`FileProvider`, `NotificationImageProvider`, `CallNotificationSoundProvider`) | `${applicationId}.*` | `one.ayugram.android.*` | `one.ayugram.android.beta.*` | `one.ayugram.android.foss.*` | `one.ayugram.android.foss.beta.*` |
| Custom Signature Permission | `${applicationId}.permission.MAPS_RECEIVE` | `one.ayugram.android.permission.MAPS_RECEIVE` | `one.ayugram.android.beta.permission.MAPS_RECEIVE` | _(stripped)_ | _(stripped)_ |

`ayu_account_type` lives in `TMessagesProj/src/main/res/values/ayu_config.xml` (outside both `strings.xml` and `ayu_strings.xml`) and is overridden dynamically via `resValue` in `:TMessagesProj_AppAyu`, so `TelegramStringsTask` never adds it to `tools:discard` and Android's `AccountManager` can always resolve it from `resources.arsc`.

---

## 4. Push Notifications, Strict FOSS Mode & Fork Safety Flags

### Standard Variant (Default)

- **No `google-services.json` required**: `TMessagesProj_AppAyu/build.gradle` applies `com.google.gms.google-services` only when `!ayuFoss && file("google-services.json").exists()`.
- **FOSS fallback**: When absent (or when Google Play Services is unavailable on device), `AyuApplicationLoader.onCreatePushProvider()` returns `FossPushProvider.INSTANCE` (`hasServices() == false`), keeping Telegram's built-in `NotificationsService` active.

### Strict FOSS Variant (`-PayuFoss=true` or `AYU_FOSS=true`)

- **Plugin & BuildConfig Hardening**: Unconditionally blocks `com.google.gms.google-services` even if `google-services.json` exists locally, sets `BuildConfig.AYU_STRICT_FOSS = true` and `BuildConfig.AYU_HAS_GOOGLE_SERVICES = false`, switches `applicationId` and `ayu_account_type` to `one.ayugram.android.foss` (`.beta` in debug), and names APKs `AyuGram-<ver>-foss-<abi>-<buildType>.apk`.
- **Manifest Overlay (`TMessagesProj_AppAyu/src/foss/AndroidManifest.xml`)**: Attached to `sourceSets.afat.manifest.srcFile` only when `ayuFoss == true` (keeping the `afat` `minApi` flavor 100% compatible with `TelegramBuildAppPlugin.kt`). Uses `tools:node="remove"` to strip auto-initializing Firebase/MLKit providers (`FirebaseInitProvider`, `MlKitInitProvider`), FCM/GCM push services/receivers, Firebase ComponentDiscovery, GMS Measurement/Analytics, DataTransport, Play Billing, Play Core, Cast/Sign-In/Credentials-PlayServices components, proprietary permissions (`c2dm.permission.RECEIVE`, `READ_GSERVICES`, `com.android.vending.BILLING`), and proprietary meta-data (including `com.google.mlkit.vision.DEPENDENCIES` inside `LaunchActivity`), while preserving all AyuGram authenticators, providers, and launcher icon aliases.
- **Runtime Hardening (`AyuApplicationLoader`)**:
  - Always sets `BuildVars.IS_BILLING_UNAVAILABLE = true`, `BuildVars.SUPPORTS_PASSKEYS = false`, `BuildVars.SUPPORTS_FPNV = false`, `BuildVars.CHECK_UPDATES = false`, and injects `BuildVars.APP_ID` / `BuildVars.APP_HASH` from `TG_API_ID` / `TG_API_HASH` (Release builds fail fast in `verifyAyuReleaseCredentials` if unset).
  - When `BuildConfig.AYU_STRICT_FOSS` is `true`, also clears `BuildVars.SAFETYNET_KEY = ""` and `BuildVars.GOOGLE_AUTH_CLIENT_ID = ""`, and short-circuits `onCreatePushProvider()` directly to `FossPushProvider.INSTANCE` without touching `GooglePushListenerServiceProvider`.
  - Upstream MLKit Subject Segmentation calls are wrapped with `try/catch` guards so removing `MlKitInitProvider` never crashes sticker cutout flows.
- **Automated Verification Gate (`verifyAyuFossManifest`)**: Pure-JVM Gradle task (`XmlSlurper`, no NDK/CMake required) asserting `ayuFoss == true`, absence of the `google-services` plugin, exact `one.ayugram.android.foss(.beta)` package & `ayu_account_type`, zero forbidden providers/components/permissions/meta-data in the merged manifest, and survival of required AyuGram services/providers/launcher aliases.

---

## 5. Local & CI Build Commands

Always use **JDK 17** (`JAVA_HOME` set to JDK 17):

```bash
# Pure-JVM core unit tests + golden vectors
./gradlew :AyuCore:test

# Fast Strict FOSS manifest verification gate (debug & release, no NDK needed)
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true -PayuFossVariant=release

# Fast single-ABI debug APK (default arm64-v8a)
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a

# Fast single-ABI Strict FOSS debug APK (one.ayugram.android.foss.beta)
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuFoss=true -PayuAbis=arm64-v8a

# Signed multi-ABI + universal release APKs (add -PayuFoss=true for Strict FOSS)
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
| `ayuFoss` / `AYU_FOSS` | Optional (default `false`) | Set `true` to build the Strict FOSS variant (`one.ayugram.android.foss`, stripped manifest, `-foss-` APK names) |
| `ayuFossVariant` | Optional (default `debug`) | Build type verified by `verifyAyuFossManifest` (`debug` or `release`) |
| `ayuAbis` / `AYU_ABIS` | Optional (default `arm64-v8a` in `:TMessagesProj_AppAyu`) | Comma-separated ABI list compiled by CMake and packaged (`-PayuAbis`, env, or `local.properties`) |
| `ayuSplitAbis` | Optional (default `false`) | Set `true` to generate per-ABI split APKs plus a universal APK |
| `ayuRequireSigning` | Optional (default `false`) | Set `true` to fail fast if Release signing credentials are missing |
| `AYU_KEYSTORE_PATH` | Signed Release | Path to release `.keystore` / `.jks` |
| `AYU_KEYSTORE_PASSWORD` | Signed Release | Keystore password |
| `AYU_KEY_ALIAS` | Signed Release | Key alias |
| `AYU_KEY_PASSWORD` | Signed Release | Key password |

### GitHub Actions Workflows

- **`.github/workflows/ci.yml`**: Runs pure-JVM `:AyuCore:test` (`ayu-core-test`), fast Strict FOSS manifest verification for debug & release (`verify-foss-manifest`), and conditional arm64 APK assembly on app/native PR changes (`build-apk-arm64`).
- **`.github/workflows/release.yml`**: Builds and signs split + universal Standard Release APKs and (by default, controllable via `build_foss`) Strict FOSS Release APKs (`-PayuFoss=true`), verifies all APKs with `aapt2` and `apksigner`, generates `SHA256SUMS.txt`, and publishes GitHub Releases on `v*` tags.
- **`.github/workflows/upstream-sync-check.yml`**: Weekly check against `TelegramMessenger/Telegram-Android@master` with step summary report and deduplicated `upstream-sync` issue creation.
