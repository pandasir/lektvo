# Lektvo

本地优先的 Android 小说阅读器（Kotlin · Jetpack Compose · Material 3）。

默认**纯本地离线**运行，专注大体积中文 TXT 的流式解析与排版阅读；导入第三方 [Legado](https://github.com/gedoor/legado) 书源或订阅源后，才按需联网抓取，并以 **Cache-First** 方式复用同一套分页与阅读体验。应用不内置任何书源，也不代理任何站点。

## 核心特性

### 本地 TXT 阅读
- **安全导入与去重**：通过系统文件选择器复制到应用私有目录，不修改原文件；按文件内容哈希去重。
- **自动编码识别**：覆盖 `UTF-8`、`UTF-8 BOM`、`UTF-16LE`、`UTF-16BE`、`GBK`、`GB18030`，低置信度时提示并支持手动切换编码重建目录。
- **流式分章索引**：流式扫描仅持久化章名与字节偏移，支持百 MB 级 TXT 按需读取正文，不将全书载入内存。

### 沉浸式分页与书架
- **可复现精准分页**：基于 `StaticLayout` 切页，支持首屏前缀快速出页与后台全章分页；字号、行距、段距、页边距、首行缩进、主题配色或窗口尺寸变化时自动重排并锚定当前字符位置。
- **多种翻页方式**：覆盖、滑动、上下滚动三种模式，支持点击分区与音量键翻页。
- **统一书架管理**：宫格 / 列表视图切换、按阅读状态筛选与排序、本地搜索、首字占位封面、元信息编辑；本地书与网络书统一管理。

### Legado 书源与订阅源
- **多入口导入**：支持接管 `legado://import/bookSource` 与 `legado://import/rssSource` 链接，以及粘贴 JSON、粘贴链接、选择本地文件导入；流式 JSON 解码可处理大体积源包，按 URL 自动去重。
- **纯 Kotlin 规则引擎**：支持 CSS 选择器（Jsoup）、正则管道（`##匹配##替换`）、URL 模板、`&&` / `||` 组合与最小 JSONPath（`$.a.b`）；**刻意不内置 JS 引擎**，含 `<js>` / `@js:` 的源会自动标记并按可剥离规则降级提示。
- **Cache-First 网络阅读**：搜索 → 详情 → 目录 → 正文四段抓取，正文优先读本地缓存、未命中再联网落盘，支持整本批量缓存；阅读进度以章节 URL 为锚点，目录更新后自动重映射。
- **订阅源阅读**：支持分类与文章列表抓取，有正文规则时抽正文阅读，否则通过内置 WebView 打开。

## 技术栈与架构

- **UI**：Jetpack Compose · Material 3 · Navigation Compose
- **持久化**：Room（含 AutoMigration 与入库 schema）· DataStore Preferences
- **网络与解析**：OkHttp · Jsoup · `kotlinx-serialization-json`

```text
app/src/main/java/com/lektvo/reader/
├── domain/        纯 Kotlin 领域层（模型、编码识别、分章扫描、分页测量、规则解析与 AST）
│   ├── chapter/
│   ├── encoding/
│   ├── import/
│   ├── model/
│   ├── reader/
│   └── source/
├── data/          数据与实现细节层（Room、文件读写、DataStore、HTTP 抓取、HTML 求值、缓存）
│   ├── db/
│   ├── importer/
│   └── source/
└── ui/            Compose 界面层
    ├── bookshelf/
    ├── common/
    ├── import/
    ├── navigation/
    ├── reader/
    ├── rss/
    ├── settings/
    └── source/
```

**单向依赖纪律**：`ui -> domain`、`data -> domain`，`domain` 不依赖任何 UI 或持久化框架（由 `DomainBoundaryTest` 强制校验）：

- `domain` 禁止 import：`androidx.compose.*`、`androidx.room.*`、`androidx.datastore.*`、`androidx.navigation.*`、`androidx.activity.*`
- `domain` 允许使用：`android.text`（分页测量依赖 `StaticLayout`）以及 `java.*`、`kotlin.*`

## 开发环境

| 组件 | 版本 / 位置 | 说明 |
|---|---|---|
| JDK | 21（`/opt/homebrew/opt/openjdk@21`） | 由 `gradle.properties` 的 `org.gradle.java.home` 固定，不依赖 shell 的 `JAVA_HOME` |
| Android SDK | `/opt/homebrew/share/android-commandlinetools` | 由 `local.properties` 的 `sdk.dir` 指定（该文件不入库） |
| Gradle | 8.14.3（wrapper） | 无需全局安装 |
| AGP / Kotlin | 8.7.3 / 2.1.0 | |
| compileSdk / targetSdk / minSdk | 35 / 35 / 26 | 升级 `targetSdk` 时需同步安装对应 Android 平台 |

首次准备（macOS / Homebrew）：

```bash
brew install openjdk@21 android-commandlinetools
sdkmanager "platform-tools" "platforms;android-35" "build-tools;35.0.0"
printf 'sdk.dir=%s\n' "$(brew --prefix)/share/android-commandlinetools" > local.properties
```

## 常用命令

```bash
./gradlew assembleDebug          # 构建 Debug APK（app/build/outputs/apk/debug/app-debug.apk）
./gradlew testDebugUnitTest      # 运行 JVM 单元测试（domain 规则、分页、导入、迁移、引擎等）
./gradlew installDebug           # 安装到已连接的设备或模拟器
./gradlew lint                   # Android Lint 检查
```

### 安装到手机用 lean 包

`lean` = release 的 R8 优化 + debug 签名，与 debug 包同 `applicationId`、同签名，可直接覆盖安装并保留数据。

```bash
./gradlew assembleLean           # 产物：app/build/outputs/apk/lean/app-lean.apk
adb install -r app/build/outputs/apk/lean/app-lean.apk
```

debug 包没做任何裁剪：仅 `material-icons-extended` 就带进约 45 MB dex，设备上会以几十 MB 的 app vdex 计入进程内存（实测书架 120 MB vs lean 包 69 MB）。所以日常装机走 lean，需要断点/`run-as` 提数据或 Compose 预览时再临时装 debug。

## 规范与文档

本项目采用 OpenSpec 驱动开发，核心能力的行为契约与实测记录均随库维护：

- **能力规范（Specs）**：[`openspec/specs/`](openspec/specs/)
  - 本地阅读：`txt-import` · `reader-pagination` · `reading-progress` · `bookshelf`
  - 书源与订阅：`legado-import` · `book-source` · `rss-source`
- **技术与实测文档**：[`docs/`](docs/)
  - 书源规则支持范围与实测：[`docs/legado-sources.md`](docs/legado-sources.md)
  - 编码识别说明：[`docs/encoding-notes.md`](docs/encoding-notes.md)
  - 分章规则说明：[`docs/chapter-rules.md`](docs/chapter-rules.md)
  - 书架性能实测：[`docs/bookshelf-perf.md`](docs/bookshelf-perf.md)
  - 验收与真机清单：[`docs/acceptance.md`](docs/acceptance.md) · [`docs/legado-acceptance.md`](docs/legado-acceptance.md)
