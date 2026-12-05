# AyuGram for Android

English | [中文](#中文说明)

AyuGram for Android is an open-source, privacy-focused Telegram client built directly on top of official **Telegram-Android `13.4.4` (`7407`)**, aligned with the cross-platform AyuGram core specification shared across Desktop, Android, and iOS.

## Highlights

- **Clean Upstream Base**: Tracked directly against official Telegram-Android (`upstream-master` mirror -> `main` merge workflow).
- **Cross-Platform Core (`:AyuCore`)**: Pure-JVM Kotlin/Java 17 library (`one.ayugram.core`) with zero dependency on `:TMessagesProj`, verified by golden test vectors in [`docs/core-spec/`](docs/core-spec/).
- **100% Co-Installable**: Isolated application module (`:TMessagesProj_AppAyu`) with package ID `one.ayugram.android` (`.beta` for debug), isolated `accountType`, and isolated ContentProvider authorities — installs side-by-side with official `org.telegram.messenger`.
- **FOSS-Friendly Push**: Builds out of the box without `google-services.json` using `FossPushProvider` (activating Telegram's built-in `NotificationsService`). Automatically enables FCM if a local `TMessagesProj_AppAyu/google-services.json` is supplied.

## Repository Layout

- `AyuCore/` — Pure-JVM core domain logic (Ghost Mode predicate, Settings backup codec with recursive secret stripping, URL Hygiene, Filter Backup v2 codec) + JUnit golden-vector tests.
- `TMessagesProj/` — Upstream Telegram-Android library with minimal, surgical AyuGram hooks and `one.ayugram.*` bridge skeleton.
- `TMessagesProj_AppAyu/` — Isolated AyuGram Android application module (`one.ayugram.android`).
- `docs/core-spec/` — Canonical cross-platform schemas, rules, and `golden-vectors.v1.json`.
- `docs/ARCHITECTURE.md` — Module boundaries, upstream sync policy, co-installability design, and build configuration.

## Local Build & Test

### Prerequisites

- **JDK 17** (`JAVA_HOME` pointing to JDK 17)
- **Android SDK 36**, **Build-Tools 36.0.0**, **NDK 27.2.12479018**, **CMake 3.22.1**
- All upstream git submodules initialized:
  ```bash
  git submodule sync --recursive
  git submodule update --init --recursive --depth 1
  ```

### Run Pure-JVM Core Tests (~10s)

```bash
./gradlew :AyuCore:test
```

### Build Debug APK (`arm64-v8a`)

```bash
./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a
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

./gradlew :TMessagesProj_AppAyu:assembleAfatRelease \
  -PayuAbis=arm64-v8a,armeabi-v7a \
  -PayuSplitAbis=true \
  -PayuRequireSigning=true
```

---

## 中文说明

AyuGram for Android 是基于官方 **Telegram-Android `13.4.4` (`7407`)** 构建的开源隐私增强客户端，并与 AyuGram Desktop / iOS 共享统一的跨平台核心规范（`docs/core-spec/`）。

### 核心特性

- **干净的上游同步架构**：通过 `upstream-master`（未修改的官方上游镜像）-> `main` 合并策略保持与上游同步。
- **纯 JVM 核心模块（`:AyuCore`）**：零 Android / `:TMessagesProj` 依赖的 Kotlin/Java 17 库（包名 `one.ayugram.core`），所有规则均通过 [`docs/core-spec/golden-vectors.v1.json`](docs/core-spec/golden-vectors.v1.json) 黄金测试向量验证。
- **完全支持与官方客户端共存**：独立应用模块 `:TMessagesProj_AppAyu` 使用 `one.ayugram.android`（Debug 为 `one.ayugram.android.beta`），并参数化隔离了系统 `accountType` 与所有 `ContentProvider` 权限，可与官方 `org.telegram.messenger` 同时安装。
- **免 GMS / FOSS 开箱构建**：无需 `google-services.json` 即可编译运行，自动启用 `FossPushProvider`（使用 Telegram 内置 `NotificationsService` 长连接推送）；若本地放入自有的 `TMessagesProj_AppAyu/google-services.json` 则自动启用 FCM。

### 本地编译与测试

1. 确保已安装 **JDK 17**、**Android SDK 36**、**Build-Tools 36.0.0**、**NDK 27.2.12479018** 和 **CMake 3.22.1**，并初始化子模块：
   ```bash
   git submodule sync --recursive
   git submodule update --init --recursive --depth 1
   ```
2. 运行 `:AyuCore` 单元测试与黄金测试向量：
   ```bash
   ./gradlew :AyuCore:test
   ```
3. 编译 `arm64-v8a` Debug 安装包：
   ```bash
   ./gradlew :TMessagesProj_AppAyu:assembleAfatDebug -PayuAbis=arm64-v8a
   ```
4. 编译签名 Release 分包（`arm64-v8a` / `armeabi-v7a` / `universal`）：
   设置环境变量 `TG_API_ID`、`TG_API_HASH`、`AYU_KEYSTORE_PATH`、`AYU_KEYSTORE_PASSWORD`、`AYU_KEY_ALIAS`、`AYU_KEY_PASSWORD` 后执行：
   ```bash
   ./gradlew :TMessagesProj_AppAyu:assembleAfatRelease \
     -PayuAbis=arm64-v8a,armeabi-v7a \
     -PayuSplitAbis=true \
     -PayuRequireSigning=true
   ```

详细架构与分支同步策略请参阅 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

## License

Licensed under **GNU General Public License v2.0 or later** (matching upstream Telegram for Android). See [LICENSE](LICENSE).
