# AyuGram for Android

English | [中文](#中文说明)

AyuGram for Android is an open-source, privacy-focused Telegram client built directly on top of official **Telegram-Android `13.4.4` (`7407`)**, aligned with the cross-platform AyuGram core specification shared across Desktop, Android, and iOS.

## Highlights

### Architecture & Distribution
- **Clean Upstream Base**: Tracked directly against official Telegram-Android (`upstream-master` -> `main` merge workflow) with automated weekly drift detection (`.github/workflows/upstream-sync-check.yml`).
- **Cross-Platform Core (`:AyuCore`)**: Pure-JVM Kotlin/Java 17 library (`one.ayugram.core`) with zero dependency on `:TMessagesProj`, verified by unit tests and golden vectors in [`docs/core-spec/`](docs/core-spec/).
- **100% Co-Installable**: Isolated application module (`:TMessagesProj_AppAyu`) with dedicated `applicationId`, `ayu_account_type`, and ContentProvider authorities — installs side-by-side with official `org.telegram.messenger`.
- **Standard & Strict FOSS Variants**: Builds out of the box without `google-services.json` using `FossPushProvider` (Telegram's built-in `NotificationsService`). Pass `-PayuFoss=true` to produce the hardened **Strict FOSS** variant (`one.ayugram.android.foss`) with all Firebase/GMS/FCM/MLKit/Analytics/DataTransport/Billing manifest entries stripped and verified by the `verifyAyuFossManifest` Gradle gate.

### Privacy & Utility Features (M1 – M3)
- **Ghost Mode, Anti-Recall & Edit History (M1)**: Granular Ghost Mode controls (read receipts, story views, online/offline packets, typing/upload status, read-after-send, scheduled messages), local Anti-Recall with deleted-message viewer, and full Edit History backed by an isolated `ayu_data.db` (zero changes to Telegram's `cache4.db`).
- **Regex Filters, Translator, URL Hygiene & Backups (M2)**:
  - Strategy B regex message filtering & ShadowBan with collapsed message placeholders and notification suppression.
  - Multi-provider message translation (**OpenAI-compatible LLM**, **DeepL**, **Google**, **Yandex**) with keep-original display and Android Keystore-encrypted API keys.
  - Automatic URL tracking parameter stripping & preview link rewrites.
  - Storage Access Framework (SAF) import/export for Settings (v1 JSON, secrets automatically stripped) and Filters (v2 JSON).
- **Streamer Mode, App Icons, Chat QoL & Trilingual UI (M3)**:
  - **Streamer Mode**: one-tap drawer/header toggle, `FLAG_SECURE` screenshot/screen-recording block, masked phone numbers, and hidden notification previews.
  - **App Icon Switcher**: 6 built-in launcher icons (`Default`, `Vintage`, `Aqua`, `Premium`, `Turbo`, `Nox`) synced cleanly with backup/restore.
  - **Chat & Feed QoL**: disable sponsored ads, disable stories, Peer/Topic ID display (Telegram API & Bot API formats with tap-to-copy), seconds in timestamps, forwarded original dates, disable greeting sticker, Zalgo/bidi text filter, hide folder/tab counters & launcher badge, and dangerous auto-download blocking (`.apk`, `.exe`, scripts, spoofed names/MIMEs).
  - **Trilingual Localization**: Complete English, Simplified Chinese (`zh`), and Russian (`ru`) UI strings.

## Repository Layout

- `AyuCore/` — Pure-JVM core domain logic (Ghost Mode, History, Regex Filters, Translator, URL Hygiene, Polish/QoL policies, Settings/Filter backup codecs) + JUnit golden-vector tests.
- `TMessagesProj/` — Upstream Telegram-Android library with isolated `one.ayugram.*` controllers/UI, trilingual `ayu_strings.xml`, and minimal `// AyuGram` surgical hooks.
- `TMessagesProj_AppAyu/` — Isolated AyuGram Android application module (`one.ayugram.android` / Strict FOSS `one.ayugram.android.foss` + `src/foss/AndroidManifest.xml` overlay).
- `.github/workflows/` — CI (`ayu-core-test`, `verify-foss-manifest`, conditional APK build), Release (Standard + Strict FOSS signed APKs), and weekly Upstream Sync Check.
- `docs/core-spec/` — Canonical cross-platform schemas, rules, and `golden-vectors.v1.json`.
- `docs/ARCHITECTURE.md` — Module boundaries, upstream sync policy, co-installability matrix, Strict FOSS design, and build configuration.

## Local Build & Test

### Prerequisites

- **JDK 17** (`JAVA_HOME` pointing to JDK 17)
- **Android SDK 36**, **Build-Tools 36.0.0**, **NDK 27.2.12479018**, **CMake 3.22.1**
- All upstream git submodules initialized:
  ```bash
  git submodule sync --recursive
  git submodule update --init --recursive --depth 1
  ```

### Run Pure-JVM Core Tests & Strict FOSS Manifest Gate (Fast, No NDK Required)

```bash
./gradlew :AyuCore:test
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true
./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true -PayuFossVariant=release
```

### Build Debug APK (`arm64-v8a`)

```bash
# Standard debug APK (one.ayugram.android.beta)
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a

# Strict FOSS debug APK (one.ayugram.android.foss.beta)
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuFoss=true -PayuAbis=arm64-v8a
```

Debug builds work without custom API credentials (you may optionally pass `-PTG_API_ID=... -PTG_API_HASH=...` or set `TG_API_ID` / `TG_API_HASH` environment variables).

### Build Signed Release APKs (`arm64-v8a`, `armeabi-v7a`, `universal`)

```bash
export TG_API_ID=123456
export TG_API_HASH=0123456789abcdef0123456789abcdef
export AYU_KEYSTORE_PATH=/path/to/release.keystore
export AYU_KEYSTORE_PASSWORD=...
export AYU_KEY_ALIAS=...
export AYU_KEY_PASSWORD=...

# Standard release APKs (add -PayuFoss=true for Strict FOSS release APKs)
./gradlew :TMessagesProj_AppAyu:assembleAfatRelease \
  -PayuAbis=arm64-v8a,armeabi-v7a \
  -PayuSplitAbis=true \
  -PayuRequireSigning=true
```

---

## 中文说明

AyuGram for Android 是基于官方 **Telegram-Android `13.4.4` (`7407`)** 构建的开源隐私增强客户端，并与 AyuGram Desktop / iOS 共享统一的跨平台核心规范（`docs/core-spec/`）。

### 核心特性

- **干净的上游同步架构**：采用 `upstream-master`（未修改官方镜像）-> `main` 合并策略，并配备每周自动运行的 `.github/workflows/upstream-sync-check.yml` 上游版本追踪工作流。
- **纯 JVM 核心模块（`:AyuCore`）**：零 Android / `:TMessagesProj` 依赖的 Kotlin/Java 17 库（`one.ayugram.core`），所有规则均通过单元测试与 [`docs/core-spec/golden-vectors.v1.json`](docs/core-spec/golden-vectors.v1.json) 黄金测试向量校验。
- **完全共存与 Strict FOSS 构建**：独立应用模块 `:TMessagesProj_AppAyu` 隔离了包名、`accountType` 与 `ContentProvider`，可与官方客户端同时安装；默认无需 `google-services.json` 即可使用内置长连接推送，传入 `-PayuFoss=true` 还可构建 **Strict FOSS** 变体（`one.ayugram.android.foss`），彻底剥离 Firebase/GMS/FCM/MLKit/Analytics/DataTransport/Billing 清单项并通过 `verifyAyuFossManifest` 门禁验证。
- **幽灵模式、防撤回与编辑历史（M1）**：细粒度幽灵模式控制（已读回执、动态已读、在线/离线包、输入状态、发送后标记已读、定时发送）、本地防撤回与已删除消息查看器、完整消息编辑历史，所有数据保存在独立 `ayu_data.db`（零修改 Telegram `cache4.db`）。
- **正则过滤、多引擎翻译、链接净化与备份（M2）**：支持正则消息过滤与 ShadowBan；内置 **OpenAI 兼容 LLM / DeepL / Google / Yandex** 多引擎翻译（支持保留原文与 Android Keystore 密钥加密）；自动清理链接追踪参数与预览重写；支持通过系统 SAF 导入/导出设置备份（v1 JSON，自动剔除密钥）和过滤规则备份（v2 JSON）。
- **直播模式、应用图标、聊天体验增强与三语支持（M3）**：
  - **直播模式（Streamer Mode）**：一键快捷开关、窗口防截屏/录屏（`FLAG_SECURE`）、手机号脱敏及通知预览隐藏。
  - **应用图标切换**：支持 6 款内置桌面图标（`Default`、`Vintage`、`Aqua`、`Premium`、`Turbo`、`Nox`）并与配置备份同步。
  - **聊天与信息流增强**：隐藏赞助广告、关闭动态（Stories）、显示 Peer/Topic ID（支持 Telegram API / Bot API 格式与点击复制）、时间戳精确到秒、显示转发消息原始时间、隐藏问候贴纸、Zalgo/双向控制符过滤、隐藏文件夹与桌面角标计数、拦截危险文件自动下载（`.apk` / `.exe` / 脚本与伪装文件名/MIME）。
  - **三语完整本地化**：完整支持英文（EN）、简体中文（ZH）与俄语（RU）。

### 本地编译与测试

1. 确保已安装 **JDK 17**、**Android SDK 36**、**Build-Tools 36.0.0**、**NDK 27.2.12479018** 和 **CMake 3.22.1**，并初始化子模块：
   ```bash
   git submodule sync --recursive
   git submodule update --init --recursive --depth 1
   ```
2. 运行 `:AyuCore` 单元测试与 Strict FOSS 清单门禁校验（无需 NDK）：
   ```bash
   ./gradlew :AyuCore:test
   ./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true
   ./gradlew :TMessagesProj_AppAyu:verifyAyuFossManifest -PayuFoss=true -PayuFossVariant=release
   ```
3. 编译 `arm64-v8a` Debug 安装包（附加 `-PayuFoss=true` 可编译 Strict FOSS 变体）：
   ```bash
   ./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a
   ./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuFoss=true -PayuAbis=arm64-v8a
   ```
4. 编译签名 Release 分包（`arm64-v8a` / `armeabi-v7a` / `universal`）：
   设置环境变量 `TG_API_ID`、`TG_API_HASH`、`AYU_KEYSTORE_PATH`、`AYU_KEYSTORE_PASSWORD`、`AYU_KEY_ALIAS`、`AYU_KEY_PASSWORD` 后执行（附加 `-PayuFoss=true` 构建 Strict FOSS 正式包）：
   ```bash
   ./gradlew :TMessagesProj_AppAyu:assembleAfatRelease \
     -PayuAbis=arm64-v8a,armeabi-v7a \
     -PayuSplitAbis=true \
     -PayuRequireSigning=true
   ```

详细架构、Strict FOSS 设计与分支同步策略请参阅 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

## License

Licensed under **GNU General Public License v2.0 or later** (matching upstream Telegram for Android). See [LICENSE](LICENSE).
