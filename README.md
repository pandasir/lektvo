# Lektvo

纯本地 Android TXT 小说阅读器。当前处于 `openspec/changes/local-txt-reader` 的实施阶段。

## 环境

| 组件 | 版本 / 位置 | 说明 |
|---|---|---|
| JDK | 21（`/opt/homebrew/opt/openjdk@21`） | 由 `gradle.properties` 的 `org.gradle.java.home` 固定，不依赖 shell 的 `JAVA_HOME` |
| Android SDK | `/opt/homebrew/share/android-commandlinetools` | 由 `local.properties` 的 `sdk.dir` 指定（该文件不入库） |
| Gradle | 8.14.3（wrapper） | 无需全局安装 |
| AGP / Kotlin | 8.7.3 / 2.1.0 | |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 | 本机仅安装 platform 35；升级 targetSdk 时需同步安装对应平台 |

首次准备：

```bash
brew install openjdk@21 android-commandlinetools
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
printf 'sdk.dir=%s\n' "$(brew --prefix)/share/android-commandlinetools" > local.properties
```

## 命令

```bash
./gradlew assembleDebug          # 产物：app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # JVM 单元测试（domain 层逻辑都在这里验证）
./gradlew installDebug           # 安装到已连接的设备/模拟器
./gradlew lint                   # Android Lint
```

## 目录约定

```
app/src/main/java/com/lektvo/reader/
  data/        Room、文件读写、DataStore（实现细节层）
  domain/      纯 Kotlin：模型、编码识别、分章扫描、分页测量、ChapterContentSource
  ui/          Compose 界面：bookshelf / import / reader / common
```

**依赖方向是单向的**：`ui -> domain`、`data -> domain`，`domain` 不依赖任何一层。

`domain` 包禁止出现以下 import（由 `DomainBoundaryTest` 强制）：

- `androidx.compose.*`、`androidx.room.*`、`androidx.datastore.*`、`androidx.navigation.*`、`androidx.activity.*`

`domain` 允许使用 `android.text`（分页测量需要 `StaticLayout`）与 `java.*`、`kotlin.*`。

## 相关文档

- 变更说明与任务：`openspec/changes/local-txt-reader/`
- 设计与技术决策：`openspec/changes/local-txt-reader/design.md`
- 行为契约：`openspec/changes/local-txt-reader/specs/*/spec.md`